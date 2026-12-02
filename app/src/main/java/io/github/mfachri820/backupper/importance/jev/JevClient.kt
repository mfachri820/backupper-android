package io.github.mfachri820.backupper.importance.jev

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class JevHttpException(val code: Int, message: String) : IOException(message)

/**
 * Minimal HTTP client for `POST {baseUrl}/v1/systemone` (brief 6.1). The base URL is
 * configurable for gateways. Retries 429/529/5xx and network errors with exponential
 * backoff; never retries 4xx client errors. The API key is only ever put in the
 * Authorization header — never logged.
 */
class JevClient(
    private val http: OkHttpClient,
    baseUrl: String,
    private val apiKey: String,
    private val maxAttempts: Int = 4,
    private val backoffBaseMs: Long = 1_000,
) {
    private val url = baseUrl.trimEnd('/') + "/v1/systemone"
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun ask(body: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        var attempt = 0
        var lastError: IOException? = null
        while (attempt < maxAttempts) {
            attempt++
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $apiKey")
                    .header("Content-Type", "application/json")
                    .post(body.toString().toRequestBody(JSON))
                    .build()
                http.newCall(request).execute().use { response ->
                    val text = response.body.string()
                    when {
                        response.isSuccessful -> return@withContext json.parseToJsonElement(text).jsonObject
                        response.code == 429 || response.code == 529 || response.code >= 500 ->
                            lastError = JevHttpException(response.code, "Jev is busy (${response.code})")
                        else -> throw JevHttpException(response.code, describe(response.code))
                    }
                }
            } catch (e: JevHttpException) {
                if (e.code in 400..499 && e.code != 429) throw e
                lastError = e
            } catch (e: IOException) {
                lastError = e
            }
            if (attempt < maxAttempts) delay(backoffBaseMs * (1L shl (attempt - 1)))
        }
        throw lastError ?: IOException("Jev request failed")
    }

    private fun describe(code: Int): String = when (code) {
        401 -> "The Jev API key was rejected. Check it in Settings."
        413 -> "Request too large"
        422 -> "Jev rejected the request format"
        else -> "Jev error $code"
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.typesafe.ai"
        const val DEFAULT_MODEL = "jev-latest"
        private val JSON = "application/json".toMediaType()

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .build()
    }
}
