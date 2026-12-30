package com.lazyledger.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class LiveFxRate(
    val jpyToCny: Double,
    val source: String,
    val fetchedAtEpochMs: Long = System.currentTimeMillis()
)

/**
 * Fetches live JPY -> CNY exchange rate with automatic multi-source fallback:
 * 1. Optional self-hosted bridge `/fx-rate` (when configured by user)
 * 2. open.er-api.com (HTTPS, free, zero key)
 * 3. api.frankfurter.dev (ECB HTTPS, free, zero key)
 */
class ExchangeRateClient {

    suspend fun fetchLatestJpyToCny(cloudBridgeUrl: String? = null): Result<LiveFxRate> =
        withContext(Dispatchers.IO) {
            val attempts = buildList {
                val base = cloudBridgeUrl?.trim()?.trimEnd('/').orEmpty()
                if (base.isNotBlank()) {
                    add("云端汇率中转" to "$base/fx-rate")
                }
                add("open.er-api.com" to "https://open.er-api.com/v6/latest/JPY")
                add("frankfurter.dev" to "https://api.frankfurter.dev/v1/latest?from=JPY&to=CNY")
            }

            var lastError: Throwable? = null
            for ((label, url) in attempts) {
                val parsed = runCatching {
                    val body = httpGet(url)
                    val json = JSONObject(body)
                    val rate = when {
                        json.has("jpy_to_cny") -> json.getDouble("jpy_to_cny")
                        json.has("rates") -> json.getJSONObject("rates").getDouble("CNY")
                        else -> error("Unexpected FX JSON")
                    }
                    require(rate in 0.01..0.25) { "FX rate out of plausible range: $rate" }
                    val sourceName = json.optString("source").takeIf { it.isNotBlank() } ?: label
                    LiveFxRate(jpyToCny = rate, source = sourceName)
                }
                if (parsed.isSuccess) return@withContext parsed
                lastError = parsed.exceptionOrNull()
            }

            Result.failure(lastError ?: IllegalStateException("无法获取实时汇率，请检查网络"))
        }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "LazyLedgerAndroid/1.1")
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = if (stream != null) {
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            } else ""
            if (code !in 200..299) error("HTTP $code: ${text.take(120)}")
            text
        } finally {
            conn.disconnect()
        }
    }
}
