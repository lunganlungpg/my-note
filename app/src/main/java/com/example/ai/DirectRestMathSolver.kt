package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.math.ContextBitmapRenderer
import com.example.model.GeminiModelOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

private const val TAG = "DirectRestMathSolver"
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

class DirectRestMathSolver {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun solve(
        bitmap: Bitmap,
        apiKey: String,
        model: GeminiModelOption,
    ): MathSolveResult = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return@withContext MathSolveResult.Error("No Gemini API key configured in Settings")
        }

        val base64Png = ContextBitmapRenderer.bitmapToBase64Png(bitmap)
        val endpoint =
            "https://generativelanguage.googleapis.com/v1beta/models/${model.modelId}:generateContent?key=$trimmedKey"

        val payload = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", MathSolverContract.SYSTEM_PROMPT)),
                ),
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put(
                            "parts",
                            JSONArray()
                                .put(
                                    JSONObject().put(
                                        "inline_data",
                                        JSONObject()
                                            .put("mime_type", "image/png")
                                            .put("data", base64Png),
                                    ),
                                )
                                .put(JSONObject().put("text", MathSolverContract.USER_PROMPT)),
                        ),
                ),
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.0)
                    .put("responseMimeType", "application/json"),
            )
        }

        val request = Request.Builder()
            .url(endpoint)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext MathSolveResult.Error(mapHttpError(response.code, body))
                }
                val text = extractCandidateText(body)
                    ?: return@withContext MathSolveResult.Error("Empty response from Gemini API")
                MathSolverContract.parseSolutionJson(text)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            Log.e(TAG, "Gemini REST request timed out", e)
            MathSolveResult.Error("Connection timed out (10s)")
        } catch (e: UnknownHostException) {
            Log.e(TAG, "Offline during Gemini REST request", e)
            MathSolveResult.Error("No internet connection")
        } catch (e: IOException) {
            Log.e(TAG, "Network error during Gemini REST request", e)
            MathSolveResult.Error("Network error — check your connection")
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected Gemini REST error", e)
            MathSolveResult.Error(e.localizedMessage ?: "Failed to solve expression")
        }
    }

    suspend fun testConnection(
        apiKey: String,
        model: GeminiModelOption,
    ): ConnectionTestResult = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return@withContext ConnectionTestResult.Error("Please enter a Gemini API key first.")
        }

        val startMs = System.currentTimeMillis()
        val endpoint =
            "https://generativelanguage.googleapis.com/v1beta/models/${model.modelId}:generateContent?key=$trimmedKey"

        val payload = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", "Reply with 2+2 as a number.")),
                    ),
                ),
            )
            put("generationConfig", JSONObject().put("temperature", 0.0).put("maxOutputTokens", 16))
        }

        val request = Request.Builder()
            .url(endpoint)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val elapsed = System.currentTimeMillis() - startMs
                if (response.isSuccessful) {
                    ConnectionTestResult.Success(modelId = model.modelId, latencyMs = elapsed)
                } else {
                    ConnectionTestResult.Error(mapHttpError(response.code, body))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            ConnectionTestResult.Error("Connection timed out (10s)")
        } catch (e: UnknownHostException) {
            ConnectionTestResult.Error("Offline — no internet connection")
        } catch (e: Exception) {
            ConnectionTestResult.Error(e.localizedMessage ?: "Connection test failed")
        }
    }

    private fun extractCandidateText(rawResponse: String): String? {
        return runCatching {
            val root = JSONObject(rawResponse)
            val candidates = root.optJSONArray("candidates") ?: return null
            if (candidates.length() == 0) return null
            val content = candidates.getJSONObject(0).optJSONObject("content") ?: return null
            val parts = content.optJSONArray("parts") ?: return null
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i)
                val t = part?.optString("text", "")
                if (!t.isNullOrEmpty()) sb.append(t)
            }
            sb.toString().ifBlank { null }
        }.getOrNull()
    }

    private fun mapHttpError(code: Int, body: String): String {
        val apiMsg = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message", "")
        }.getOrNull().orEmpty()

        return when (code) {
            400, 401, 403 -> if (apiMsg.contains("API key", ignoreCase = true)) {
                "Invalid API Key — check Settings"
            } else {
                "API Error ($code): ${apiMsg.ifBlank { "Invalid API Key or request" }}"
            }
            429 -> "Rate limit reached (429) — wait a moment and tap ?"
            500, 503, 504 -> "Gemini service busy ($code) — tap ? to retry"
            else -> "HTTP $code: ${apiMsg.ifBlank { "Request failed" }}"
        }
    }
}
