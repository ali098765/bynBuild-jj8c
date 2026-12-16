package com.fayrooz.translator

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {
    private val CHANNEL = "com.fayrooz.translator/native"
    private val REQ_MEDIA_PROJECTION = 1001
    private var pendingConfig: Map<String, Any?>? = null
    private var pendingResult: MethodChannel.Result? = null

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, CHANNEL).setMethodCallHandler { call, result ->
            when (call.method) {
                "hasOverlayPermission" -> {
                    result.success(Settings.canDrawOverlays(this))
                }
                "requestOverlayPermission" -> {
                    if (!Settings.canDrawOverlays(this)) {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                        startActivity(intent)
                    }
                    result.success(true)
                }
                "startLiveTranslation" -> {
                    if (!Settings.canDrawOverlays(this)) {
                        result.error("NO_OVERLAY", "Overlay permission required", null)
                        return@setMethodCallHandler
                    }
                    pendingConfig = call.arguments as? Map<String, Any?>
                    pendingResult = result
                    val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    startActivityForResult(mpm.createScreenCaptureIntent(), REQ_MEDIA_PROJECTION)
                }
                "stopLiveTranslation" -> {
                    val stopIntent = Intent(this, LiveTranslationService::class.java).apply {
                        action = LiveTranslationService.ACTION_STOP
                    }
                    startService(stopIntent)
                    result.success(true)
                }
                "updateLiveConfig" -> {
                    val args = call.arguments as? Map<String, Any?> ?: emptyMap()
                    val updateIntent = Intent(this, LiveTranslationService::class.java).apply {
                        action = LiveTranslationService.ACTION_UPDATE_CONFIG
                        putExtrasFromMap(this, args)
                    }
                    startService(updateIntent)
                    result.success(true)
                }
                "isServiceRunning" -> {
                    result.success(LiveTranslationService.isRunning)
                }
                "setSystemMediaVolume" -> {
                    val vol = (call.argument<Double>("volume") ?: 1.0).toFloat().coerceIn(0f, 1f)
                    val muted = call.argument<Boolean>("muted") ?: false
                    val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    val target = if (muted) 0 else (maxVol * vol).toInt()
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                    result.success(true)
                }
                else -> result.notImplemented()
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_MEDIA_PROJECTION) {
            if (resultCode == Activity.RESULT_OK && data != null) {
                val serviceIntent = Intent(this, LiveTranslationService::class.java).apply {
                    action = LiveTranslationService.ACTION_START
                    putExtra(LiveTranslationService.EXTRA_RESULT_CODE, resultCode)
                    putExtra(LiveTranslationService.EXTRA_RESULT_DATA, data)
                    pendingConfig?.let { putExtrasFromMap(this, it) }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent)
                } else {
                    startService(serviceIntent)
                }
                pendingResult?.success(true)
            } else {
                pendingResult?.error("PROJECTION_DENIED", "System audio capture permission denied", null)
            }
            pendingResult = null
            pendingConfig = null
        }
    }

    private fun putExtrasFromMap(intent: Intent, map: Map<String, Any?>) {
        intent.putExtra("apiKey", map["apiKey"] as? String ?: "")
        intent.putExtra("modelName", map["modelName"] as? String ?: "gemini-2.5-flash")
        intent.putExtra("targetLang", map["targetLang"] as? String ?: "العربية (فصحى معاصرة)")
        intent.putExtra("dubbingEnabled", map["dubbingEnabled"] as? Boolean ?: true)
        intent.putExtra("dubbingVolume", (map["dubbingVolume"] as? Number)?.toFloat() ?: 1.0f)
        intent.putExtra("dubbingMuted", map["dubbingMuted"] as? Boolean ?: false)
        intent.putExtra("systemVolume", (map["systemVolume"] as? Number)?.toFloat() ?: 0.35f)
        intent.putExtra("systemMuted", map["systemMuted"] as? Boolean ?: false)
        intent.putExtra("fontSize", (map["fontSize"] as? Number)?.toFloat() ?: 20f)
        intent.putExtra("maxLines", (map["maxLines"] as? Number)?.toInt() ?: 3)
        intent.putExtra("textColor", (map["textColor"] as? Number)?.toInt() ?: 0xFFFFFFFF.toInt())
        intent.putExtra("bgColor", (map["bgColor"] as? Number)?.toInt() ?: 0xFF0F172A.toInt())
        intent.putExtra("bgOpacity", (map["bgOpacity"] as? Number)?.toFloat() ?: 0.82f)
        intent.putExtra("boxLocked", map["boxLocked"] as? Boolean ?: false)
    }
}
