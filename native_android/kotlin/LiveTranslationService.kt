package com.fayrooz.translator

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

class LiveTranslationService : Service(), TextToSpeech.OnInitListener {

    companion object {
        const val ACTION_START = "com.fayrooz.translator.START"
        const val ACTION_STOP = "com.fayrooz.translator.STOP"
        const val ACTION_UPDATE_CONFIG = "com.fayrooz.translator.UPDATE_CONFIG"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_RESULT_DATA = "resultData"
        private const val CHANNEL_ID = "fayrooz_live_channel"
        private const val NOTIF_ID = 7071

        @Volatile
        var isRunning: Boolean = false
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var mediaProjection: MediaProjection? = null
    private var captureEngine: AudioCaptureEngine? = null
    private val geminiClient = GeminiLiveClient()
    private var overlayController: OverlaySubtitleController? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private var apiKey: String = ""
    private var modelName: String = "gemini-2.5-flash"
    private var targetLang: String = "العربية (فصحى معاصرة)"
    private var dubbingEnabled: Boolean = true
    private var dubbingVolume: Float = 1.0f
    private var dubbingMuted: Boolean = false
    private var systemVolume: Float = 0.35f
    private var systemMuted: Boolean = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        tts = TextToSpeech(this, this)
        overlayController = OverlaySubtitleController(this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            tts?.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            configureTtsLocale(targetLang)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAllAndSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE_CONFIG -> {
                readConfigFromIntent(intent)
                applySystemAudioVolume()
                configureTtsLocale(targetLang)
                return START_STICKY
            }
            ACTION_START -> {
                readConfigFromIntent(intent)
                startForegroundWithNotification()
                isRunning = true

                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }

                if (resultCode == Activity.RESULT_OK && resultData != null) {
                    val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    mediaProjection = mpm.getMediaProjection(resultCode, resultData)
                }

                applySystemAudioVolume()
                overlayController?.show()
                overlayController?.updateText("...")

                captureEngine = AudioCaptureEngine(mediaProjection) { wavBytes ->
                    val output = geminiClient.translateAudioChunk(
                        wavBytes = wavBytes,
                        apiKey = apiKey,
                        modelName = modelName,
                        targetLanguage = targetLang
                    )
                    if (output != null && output.text.isNotBlank()) {
                        overlayController?.updateText(output.text)
                        if (dubbingEnabled && !dubbingMuted && !output.text.startsWith("⚠️")) {
                            speakDubbing(output.text, output.gender)
                        }
                    }
                }
                captureEngine?.start(serviceScope)
            }
        }
        return START_STICKY
    }

    private fun readConfigFromIntent(intent: Intent) {
        apiKey = intent.getStringExtra("apiKey") ?: apiKey
        modelName = intent.getStringExtra("modelName") ?: modelName
        targetLang = intent.getStringExtra("targetLang") ?: targetLang
        dubbingEnabled = intent.getBooleanExtra("dubbingEnabled", dubbingEnabled)
        dubbingVolume = intent.getFloatExtra("dubbingVolume", dubbingVolume)
        dubbingMuted = intent.getBooleanExtra("dubbingMuted", dubbingMuted)
        systemVolume = intent.getFloatExtra("systemVolume", systemVolume)
        systemMuted = intent.getBooleanExtra("systemMuted", systemMuted)

        val fontSize = intent.getFloatExtra("fontSize", 20f)
        val maxLines = intent.getIntExtra("maxLines", 3)
        val textColor = intent.getIntExtra("textColor", 0xFFFFFFFF.toInt())
        val bgColor = intent.getIntExtra("bgColor", 0xFF0F172A.toInt())
        val bgOpacity = intent.getFloatExtra("bgOpacity", 0.82f)
        val boxLocked = intent.getBooleanExtra("boxLocked", false)

        overlayController?.updateStyle(fontSize, maxLines, textColor, bgColor, bgOpacity, boxLocked)
    }

    private fun applySystemAudioVolume() {
        try {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val target = if (systemMuted) 0 else (maxVol * systemVolume.coerceIn(0f, 1f)).toInt()
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        } catch (_: Exception) {
        }
    }

    private fun configureTtsLocale(langLabel: String) {
        if (!ttsReady) return
        val locale = when {
            langLabel.contains("العربية") -> Locale("ar")
            langLabel.contains("English") || langLabel.contains("الإنجليزية") -> Locale.US
            langLabel.contains("Français") || langLabel.contains("الفرنسية") -> Locale.FRENCH
            langLabel.contains("Español") || langLabel.contains("الإسبانية") -> Locale("es")
            langLabel.contains("Deutsch") || langLabel.contains("الألمانية") -> Locale.GERMAN
            langLabel.contains("Türkçe") || langLabel.contains("التركية") -> Locale("tr")
            langLabel.contains("فارسی") || langLabel.contains("الفارسية") -> Locale("fa")
            langLabel.contains("Русский") || langLabel.contains("الروسية") -> Locale("ru")
            langLabel.contains("日本語") || langLabel.contains("اليابانية") -> Locale.JAPANESE
            langLabel.contains("한국어") || langLabel.contains("الكورية") -> Locale.KOREAN
            else -> Locale("ar")
        }
        tts?.language = locale
    }

    private fun speakDubbing(text: String, gender: String) {
        if (!ttsReady) return
        val pitch = if (gender == "F") 1.18f else 0.88f
        tts?.setPitch(pitch)
        tts?.setSpeechRate(1.12f)

        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, dubbingVolume.coerceIn(0f, 1f))
        }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, "dub_${System.currentTimeMillis()}")
    }

    private fun startForegroundWithNotification() {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingOpen = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, LiveTranslationService::class.java).apply {
            action = ACTION_STOP
        }
        val pendingStop = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }.setContentTitle("Fayrooz - الترجمة والدبلجة الفورية نشطة")
            .setContentText("يلتقط صوت النظام ويترجم لحظيا")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pendingOpen)
            .addAction(
                Notification.Action.Builder(
                    null, "إيقاف", pendingStop
                ).build()
            )
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "خدمة الترجمة الفورية",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun stopAllAndSelf() {
        isRunning = false
        captureEngine?.stop()
        captureEngine = null
        try {
            mediaProjection?.stop()
        } catch (_: Exception) {
        }
        mediaProjection = null
        tts?.stop()
        overlayController?.hide()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopAllAndSelf()
        tts?.shutdown()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
