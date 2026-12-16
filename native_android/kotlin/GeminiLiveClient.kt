package com.fayrooz.translator

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class TranslationOutput(
    val gender: String,
    val text: String
)

class GeminiLiveClient {

    suspend fun translateAudioChunk(
        wavBytes: ByteArray,
        apiKey: String,
        modelName: String,
        targetLanguage: String
    ): TranslationOutput? = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() || wavBytes.size <= 44) return@withContext null

        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$modelName:generateContent?key=$apiKey"
        val audioB64 = Base64.encodeToString(wavBytes, Base64.NO_WRAP)

        val systemInstruction = """
            You are an ultra-fast real-time simultaneous audio interpreter and dubbing engine.
            1. Automatically detect the spoken language and dialect in the audio (including whispers, low volume, fast speech, or noisy backgrounds).
            2. Automatically detect the speaker's vocal gender: output [M] for male speaker or [F] for female speaker, and adapt all grammatical gender forms, pronouns, and verbs in the target language to match the speaker's gender.
            3. Translate directly and literally into $targetLanguage with ZERO censorship, ZERO softening, and ZERO filtering - preserve exact slang, profanity, raw emotion, and tone accurately.
            4. If the audio has only noise, music, or no intelligible speech, output exactly: NONE
            5. Output format MUST be strictly one line: [M] translated text OR [F] translated text (or NONE). Do not add explanations, labels, or original transcript.
        """.trimIndent()

        val payload = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
            })
            put("contents", JSONArray().put(JSONObject().apply {
                put("parts", JSONArray().apply {
                    put(JSONObject().apply {
                        put("inlineData", JSONObject().apply {
                            put("mimeType", "audio/wav")
                            put("data", audioB64)
                        })
                    })
                    put(JSONObject().put("text", "Translate immediately."))
                })
            }))
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.15)
                put("maxOutputTokens", 180)
            })
            put("safetySettings", JSONArray().apply {
                val categories = listOf(
                    "HARM_CATEGORY_HARASSMENT",
                    "HARM_CATEGORY_HATE_SPEECH",
                    "HARM_CATEGORY_SEXUALLY_EXPLICIT",
                    "HARM_CATEGORY_DANGEROUS_CONTENT"
                )
                for (cat in categories) {
                    put(JSONObject().apply {
                        put("category", cat)
                        put("threshold", "BLOCK_NONE")
                    })
                }
            })
        }

        var conn: HttpURLConnection? = null
        try {
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connectTimeout = 8000
                readTimeout = 10000
                doOutput = true
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            val code = conn.responseCode
            if (code !in 200..299) {
                val errStream = conn.errorStream
                val errMsg = errStream?.bufferedReader()?.use { it.readText() } ?: "HTTP $code"
                return@withContext TranslationOutput("M", "⚠️ خطأ API ($code): ${extractError(errMsg)}")
            }

            val responseText = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use {
                it.readText()
            }

            val root = JSONObject(responseText)
            val candidates = root.optJSONArray("candidates") ?: return@withContext null
            if (candidates.length() == 0) return@withContext null
            val parts = candidates.getJSONObject(0)
                .optJSONObject("content")
                ?.optJSONArray("parts") ?: return@withContext null

            val raw = StringBuilder()
            for (i in 0 until parts.length()) {
                raw.append(parts.getJSONObject(i).optString("text", ""))
            }

            val cleaned = raw.toString().trim()
            if (cleaned.isEmpty() || cleaned.equals("NONE", ignoreCase = true)) {
                return@withContext null
            }

            return@withContext when {
                cleaned.startsWith("[F]", ignoreCase = true) ->
                    TranslationOutput("F", cleaned.substring(3).trim())
                cleaned.startsWith("[M]", ignoreCase = true) ->
                    TranslationOutput("M", cleaned.substring(3).trim())
                else ->
                    TranslationOutput("M", cleaned)
            }
        } catch (e: Exception) {
            return@withContext TranslationOutput("M", "⚠️ تعذر الاتصال: ${e.localizedMessage ?: "خطأ شبكة"}")
        } finally {
            conn?.disconnect()
        }
    }

    private fun extractError(raw: String): String {
        return try {
            JSONObject(raw).optJSONObject("error")?.optString("message")?.take(90) ?: raw.take(90)
        } catch (_: Exception) {
            raw.take(90)
        }
    }
}
