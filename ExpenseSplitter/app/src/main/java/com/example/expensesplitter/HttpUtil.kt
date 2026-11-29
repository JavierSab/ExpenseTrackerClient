package com.example.expensesplitter

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class GoogleApiException(val code: Int, message: String) : Exception(message)

/**
 * Shared REST plumbing for Google's JSON APIs (currently only Sheets). Each API client
 * wraps this in its own exception type so callers can keep catching what they already
 * catch (e.g. [SheetsApiException]).
 */
suspend fun googleApiCall(
    method: String,
    url: String,
    accessToken: suspend () -> String,
    body: JSONObject? = null,
): JSONObject {
    val token = accessToken() // may show UI, so obtain it on the main thread
    return withContext(Dispatchers.IO) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val message = runCatching {
                    JSONObject(text).getJSONObject("error").getString("message")
                }.getOrNull() ?: "HTTP $code"
                throw GoogleApiException(code, message)
            }
            if (text.isBlank()) JSONObject() else JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }
}
