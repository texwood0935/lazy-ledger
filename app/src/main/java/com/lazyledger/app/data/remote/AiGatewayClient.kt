package com.lazyledger.app.data.remote

import com.lazyledger.app.data.model.AiProvider
import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import com.lazyledger.app.data.model.PaymentChannel
import com.lazyledger.app.data.model.TransactionType
import com.lazyledger.app.domain.CurrencyConverter
import com.lazyledger.app.domain.ParsedExpense
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.math.BigDecimal
import java.net.HttpURLConnection
import java.net.URL

sealed interface AiCallResult {
    data class Success(val text: String, val elapsedMs: Long, val sourceLabel: String) : AiCallResult
    data class Error(val message: String) : AiCallResult
}

/**
 * Zero-dependency HTTP client supporting:
 * 1. Self-hosted Cloud Bridge backed by CLI subscription backends
 * 2. Direct BYOK DeepSeek (OpenAI-compatible)
 * 3. Direct BYOK Gemini (`generativelanguage.googleapis.com`)
 */
class AiGatewayClient {

    suspend fun testConnection(
        provider: AiProvider,
        cloudBridgeUrl: String,
        secret: String
    ): AiCallResult = withContext(Dispatchers.IO) {
        if (secret.isBlank()) {
            return@withContext AiCallResult.Error("尚未填写${if (provider.usesCloudBridge) "云服务器口令" else "API Key"}")
        }
        val t0 = System.currentTimeMillis()
        runCatching {
            when (provider) {
                AiProvider.CLOUD_AGY, AiProvider.CLOUD_CODEX -> {
                    val base = cloudBridgeUrl.trim().trimEnd('/')
                    if (base.isBlank()) {
                        return@runCatching AiCallResult.Error("尚未填写自建服务器地址")
                    }
                    val (code, body) = httpGet("$base/api/v1/health", mapOf("Authorization" to "Bearer $secret"))
                    if (code !in 200..299) {
                        return@runCatching AiCallResult.Error("云服务器返回 HTTP $code：${extractError(body)}")
                    }
                    val json = JSONObject(body)
                    val backends = json.optJSONArray("backends")?.let { arr ->
                        (0 until arr.length()).joinToString(", ") { arr.optString(it) }
                    }.orEmpty()
                    AiCallResult.Success(
                        text = "连接成功！可用后端：$backends",
                        elapsedMs = System.currentTimeMillis() - t0,
                        sourceLabel = provider.shortBadge
                    )
                }

                AiProvider.DEEPSEEK, AiProvider.GEMINI -> {
                    ask(
                        provider = provider,
                        cloudBridgeUrl = cloudBridgeUrl,
                        secret = secret,
                        systemPrompt = "Reply briefly.",
                        userPrompt = "Reply with OK"
                    )
                }
            }
        }.getOrElse { err ->
            AiCallResult.Error("连接失败：${err.message ?: err.javaClass.simpleName}")
        }
    }

    suspend fun ask(
        provider: AiProvider,
        cloudBridgeUrl: String,
        secret: String,
        systemPrompt: String,
        userPrompt: String
    ): AiCallResult = withContext(Dispatchers.IO) {
        if (secret.isBlank()) {
            return@withContext AiCallResult.Error("尚未配置凭证")
        }
        val t0 = System.currentTimeMillis()
        runCatching {
            when (provider) {
                AiProvider.CLOUD_AGY -> callCloudBridge(cloudBridgeUrl, secret, "agy", systemPrompt, userPrompt, t0)
                AiProvider.CLOUD_CODEX -> callCloudBridge(cloudBridgeUrl, secret, "codex", systemPrompt, userPrompt, t0)
                AiProvider.DEEPSEEK -> callDeepSeek(secret, systemPrompt, userPrompt, t0)
                AiProvider.GEMINI -> callGemini(secret, systemPrompt, userPrompt, t0)
            }
        }.getOrElse { err ->
            AiCallResult.Error("请求失败：${err.message ?: err.javaClass.simpleName}")
        }
    }

    suspend fun parseExpenseWithAi(
        provider: AiProvider,
        cloudBridgeUrl: String,
        secret: String,
        rawText: String,
        defaultCurrency: CurrencyCode
    ): Result<ParsedExpense> = withContext(Dispatchers.IO) {
        val systemPrompt = """
            你是记账文本结构化解析器。只返回一行纯 JSON（不要 Markdown 代码块、不要多余解释）。
            JSON 字段：
            {"type": "EXPENSE" 或 "INCOME", "amount": 数值, "currency": "JPY" 或 "CNY", "merchant": "商户名或对方昵称", "category": "DINING_CONVENIENCE|DRINKS_SNACKS|TRANSIT|DAILY_SHOPPING|ENTERTAINMENT|TRANSFER_REDPACKET|INCOME_REFUND|OTHER", "channel": "PAYPAY|WECHAT_PAY|ALIPAY|CREDIT_CARD|SUICA_PASMO|CASH_MANUAL", "note": "简短备注"}
            默认币种为 ${defaultCurrency.code}；收款/AA回款/退款/收到红包填 INCOME + INCOME_REFUND，支出/发红包/转出填 EXPENSE。
        """.trimIndent()

        when (val res = ask(provider, cloudBridgeUrl, secret, systemPrompt, "请解析这笔消费：$rawText")) {
            is AiCallResult.Error -> Result.failure(IllegalStateException(res.message))
            is AiCallResult.Success -> parseExpenseJson(res.text, rawText, defaultCurrency)
        }
    }

    suspend fun parseScreenshotWithAi(
        provider: AiProvider,
        cloudBridgeUrl: String,
        secret: String,
        imageBase64: String,
        defaultCurrency: CurrencyCode
    ): Result<List<ParsedExpense>> = withContext(Dispatchers.IO) {
        if (secret.isBlank()) {
            return@withContext Result.failure(IllegalStateException("请先到「AI顾问」配置云服务器口令或 Gemini API Key"))
        }
        val t0 = System.currentTimeMillis()
        val callResult = runCatching {
            when (provider) {
                AiProvider.CLOUD_AGY -> callCloudBridgeScreenshot(cloudBridgeUrl, secret, "agy", imageBase64, defaultCurrency, t0)
                AiProvider.CLOUD_CODEX -> callCloudBridgeScreenshot(cloudBridgeUrl, secret, "codex", imageBase64, defaultCurrency, t0)
                AiProvider.GEMINI -> callGeminiScreenshot(secret, imageBase64, defaultCurrency, t0)
                AiProvider.DEEPSEEK -> AiCallResult.Error("DeepSeek 文本模型不支持识图，请在「AI顾问」切换到「云端 agy」或「Gemini」")
            }
        }.getOrElse { err ->
            AiCallResult.Error("截图上传失败：${err.message ?: err.javaClass.simpleName}")
        }

        when (callResult) {
            is AiCallResult.Error -> Result.failure(IllegalStateException(callResult.message))
            is AiCallResult.Success -> parseExpenseListJson(callResult.text, defaultCurrency)
        }
    }

    internal fun parseExpenseListJson(
        modelOutput: String,
        defaultCurrency: CurrencyCode
    ): Result<List<ParsedExpense>> = runCatching {
        val jsonStart = modelOutput.indexOf('{')
        val jsonEnd = modelOutput.lastIndexOf('}')
        require(jsonStart >= 0 && jsonEnd > jsonStart) { "AI 未返回有效 JSON：${modelOutput.take(120)}" }
        val root = JSONObject(modelOutput.substring(jsonStart, jsonEnd + 1))

        if (root.has("items")) {
            val arr = root.getJSONArray("items")
            val result = mutableListOf<ParsedExpense>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseExpenseObject(obj, "截图识别", defaultCurrency)?.let { result.add(it) }
            }
            result
        } else {
            listOfNotNull(parseExpenseObject(root, "截图识别", defaultCurrency))
        }
    }

    private fun parseExpenseObject(
        json: JSONObject,
        rawText: String,
        defaultCurrency: CurrencyCode
    ): ParsedExpense? {
        val amountRaw = json.opt("amount")?.toString()?.replace(",", "") ?: return null
        val amountNum = amountRaw.toBigDecimalOrNull() ?: return null
        if (amountNum <= BigDecimal.ZERO) return null

        val currency = runCatching {
            CurrencyCode.valueOf(json.optString("currency", defaultCurrency.code).uppercase())
        }.getOrDefault(defaultCurrency)

        val txType = runCatching {
            TransactionType.valueOf(json.optString("type", TransactionType.EXPENSE.name).uppercase())
        }.getOrDefault(TransactionType.EXPENSE)

        val category = runCatching {
            ExpenseCategory.valueOf(json.optString("category", ExpenseCategory.OTHER.name).uppercase())
        }.getOrDefault(if (txType == TransactionType.INCOME) ExpenseCategory.INCOME_REFUND else ExpenseCategory.OTHER)

        val channel = runCatching {
            PaymentChannel.valueOf(json.optString("channel", PaymentChannel.CASH_MANUAL.name).uppercase())
        }.getOrDefault(PaymentChannel.CASH_MANUAL)

        val merchant = json.optString("merchant", "").trim().ifBlank { "截图识别记录" }
        val note = json.optString("note", "").trim().ifBlank { "截图 AI 解析" }

        return ParsedExpense(
            amountMinor = CurrencyConverter.majorToMinor(amountNum, currency),
            currency = currency,
            merchant = merchant.take(26),
            category = category,
            channel = channel,
            note = note.take(40),
            rawText = rawText,
            type = txType
        )
    }

    private fun callCloudBridgeScreenshot(
        cloudBridgeUrl: String,
        token: String,
        backend: String,
        imageBase64: String,
        defaultCurrency: CurrencyCode,
        t0: Long
    ): AiCallResult {
        val base = cloudBridgeUrl.trim().trimEnd('/')
        if (base.isBlank()) return AiCallResult.Error("尚未填写自建服务器地址")
        val payload = JSONObject().apply {
            put("backend", backend)
            put("image_base64", imageBase64)
            put("mime_type", "image/jpeg")
            put("default_currency", defaultCurrency.code)
        }
        val (code, body) = httpPost(
            urlStr = "$base/api/v1/parse-screenshot",
            headers = mapOf(
                "Authorization" to "Bearer $token",
                "Content-Type" to "application/json; charset=utf-8"
            ),
            body = payload.toString(),
            readTimeoutMs = 95_000
        )
        if (code !in 200..299) {
            return AiCallResult.Error("云服务器识图返回 HTTP $code：${extractError(body)}")
        }
        val json = JSONObject(body)
        val reply = json.optString("reply", "").trim()
        if (reply.isBlank()) return AiCallResult.Error("云服务器识图返回为空")
        val elapsed = json.optLong("elapsed_ms", System.currentTimeMillis() - t0)
        return AiCallResult.Success(reply, elapsed, "自建云端 · $backend")
    }

    private fun callGeminiScreenshot(
        apiKey: String,
        imageBase64: String,
        defaultCurrency: CurrencyCode,
        t0: Long
    ): AiCallResult {
        val promptText = """
            请识别这张付款截图、小票、转账/红包记录或账单列表中的所有资金流水（包含支出、发红包/转出，以及收款/AA回款/退款/收红包；忽略账户余额）。
            只返回一行纯 JSON（不要 Markdown 代码块或任何多余文字）：
            {"items":[{"type":"EXPENSE","amount":680,"currency":"JPY","merchant":"セブン-イレブン","category":"DINING_CONVENIENCE","channel":"PAYPAY","note":"简短备注"}]}
            规则：type 只能是 EXPENSE（支出/发红包/转出）或 INCOME（收款/AA回款/收红包/退款）；currency 只能是 JPY 或 CNY（默认 ${defaultCurrency.code}）；category 只能是 DINING_CONVENIENCE/DRINKS_SNACKS/TRANSIT/DAILY_SHOPPING/ENTERTAINMENT/TRANSFER_REDPACKET/INCOME_REFUND/OTHER；channel 只能是 PAYPAY/WECHAT_PAY/ALIPAY/CREDIT_CARD/SUICA_PASMO/CASH_MANUAL。无流水则返回 {"items":[]}。
        """.trimIndent()

        val parts = JSONArray().apply {
            put(JSONObject().put("text", promptText))
            put(
                JSONObject().put(
                    "inlineData",
                    JSONObject()
                        .put("mimeType", "image/jpeg")
                        .put("data", imageBase64)
                )
            )
        }
        val payload = JSONObject().put(
            "contents",
            JSONArray().put(JSONObject().put("parts", parts))
        )
        val url = "https://generativelanguage.googleapis.com/v1beta/models/${AiProvider.GEMINI.defaultModel}:generateContent"
        val (code, body) = httpPost(
            urlStr = url,
            headers = mapOf(
                "x-goog-api-key" to apiKey,
                "Content-Type" to "application/json; charset=utf-8"
            ),
            body = payload.toString(),
            readTimeoutMs = 60_000
        )
        if (code !in 200..299) {
            return AiCallResult.Error("Gemini 识图返回 HTTP $code：${extractError(body)}")
        }
        val json = JSONObject(body)
        val reply = json.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?.optJSONObject(0)
            ?.optString("text", "")
            ?.trim()
            .orEmpty()
        if (reply.isBlank()) return AiCallResult.Error("Gemini 识图返回为空")
        return AiCallResult.Success(reply, System.currentTimeMillis() - t0, "Gemini Vision")
    }

    internal fun parseExpenseJson(
        modelOutput: String,
        rawText: String,
        defaultCurrency: CurrencyCode
    ): Result<ParsedExpense> = runCatching {
        val jsonStart = modelOutput.indexOf('{')
        val jsonEnd = modelOutput.lastIndexOf('}')
        require(jsonStart >= 0 && jsonEnd > jsonStart) { "AI 未返回有效 JSON：$modelOutput" }
        val json = JSONObject(modelOutput.substring(jsonStart, jsonEnd + 1))

        val amountNum = BigDecimal(json.get("amount").toString())
        require(amountNum > BigDecimal.ZERO) { "金额必须大于 0" }

        val currency = runCatching {
            CurrencyCode.valueOf(json.optString("currency", defaultCurrency.code).uppercase())
        }.getOrDefault(defaultCurrency)

        val category = runCatching {
            ExpenseCategory.valueOf(json.optString("category", ExpenseCategory.OTHER.name).uppercase())
        }.getOrDefault(ExpenseCategory.OTHER)

        val channel = runCatching {
            PaymentChannel.valueOf(json.optString("channel", PaymentChannel.CASH_MANUAL.name).uppercase())
        }.getOrDefault(PaymentChannel.CASH_MANUAL)

        val merchant = json.optString("merchant", "").trim().ifBlank { "AI 解析消费" }
        val note = json.optString("note", "").trim().ifBlank { "AI 兜底解析" }

        ParsedExpense(
            amountMinor = CurrencyConverter.majorToMinor(amountNum, currency),
            currency = currency,
            merchant = merchant.take(26),
            category = category,
            channel = channel,
            note = note.take(40),
            rawText = rawText
        )
    }

    private fun callCloudBridge(
        cloudBridgeUrl: String,
        token: String,
        backend: String,
        systemPrompt: String,
        userPrompt: String,
        t0: Long
    ): AiCallResult {
        val base = cloudBridgeUrl.trim().trimEnd('/')
        if (base.isBlank()) return AiCallResult.Error("尚未填写自建服务器地址")
        val payload = JSONObject().apply {
            put("backend", backend)
            put("system_prompt", systemPrompt)
            put("prompt", userPrompt)
        }
        val (code, body) = httpPost(
            urlStr = "$base/api/v1/chat",
            headers = mapOf(
                "Authorization" to "Bearer $token",
                "Content-Type" to "application/json; charset=utf-8"
            ),
            body = payload.toString(),
            readTimeoutMs = 95_000
        )
        if (code !in 200..299) {
            return AiCallResult.Error("云服务器返回 HTTP $code：${extractError(body)}")
        }
        val json = JSONObject(body)
        val reply = json.optString("reply", "").trim()
        if (reply.isBlank()) return AiCallResult.Error("云服务器返回内容为空")
        val elapsed = json.optLong("elapsed_ms", System.currentTimeMillis() - t0)
        return AiCallResult.Success(reply, elapsed, "自建云端 · $backend")
    }

    private fun callDeepSeek(
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        t0: Long
    ): AiCallResult {
        val messages = JSONArray().apply {
            if (systemPrompt.isNotBlank()) {
                put(JSONObject().put("role", "system").put("content", systemPrompt))
            }
            put(JSONObject().put("role", "user").put("content", userPrompt))
        }
        val payload = JSONObject().apply {
            put("model", AiProvider.DEEPSEEK.defaultModel)
            put("messages", messages)
            put("temperature", 0.3)
        }
        val (code, body) = httpPost(
            urlStr = "https://api.deepseek.com/chat/completions",
            headers = mapOf(
                "Authorization" to "Bearer $apiKey",
                "Content-Type" to "application/json; charset=utf-8"
            ),
            body = payload.toString(),
            readTimeoutMs = 60_000
        )
        if (code !in 200..299) {
            return AiCallResult.Error("DeepSeek 返回 HTTP $code：${extractError(body)}")
        }
        val json = JSONObject(body)
        val reply = json.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optString("content", "")
            ?.trim()
            .orEmpty()
        if (reply.isBlank()) return AiCallResult.Error("DeepSeek 返回内容为空")
        return AiCallResult.Success(reply, System.currentTimeMillis() - t0, "DeepSeek API")
    }

    private fun callGemini(
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        t0: Long
    ): AiCallResult {
        val contents = JSONArray().put(
            JSONObject().put(
                "parts",
                JSONArray().put(JSONObject().put("text", userPrompt))
            )
        )
        val payload = JSONObject().apply {
            if (systemPrompt.isNotBlank()) {
                put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemPrompt))
                    )
                )
            }
            put("contents", contents)
        }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/${AiProvider.GEMINI.defaultModel}:generateContent"
        val (code, body) = httpPost(
            urlStr = url,
            headers = mapOf(
                "x-goog-api-key" to apiKey,
                "Content-Type" to "application/json; charset=utf-8"
            ),
            body = payload.toString(),
            readTimeoutMs = 60_000
        )
        if (code !in 200..299) {
            return AiCallResult.Error("Gemini 返回 HTTP $code：${extractError(body)}")
        }
        val json = JSONObject(body)
        val reply = json.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?.optJSONObject(0)
            ?.optString("text", "")
            ?.trim()
            .orEmpty()
        if (reply.isBlank()) return AiCallResult.Error("Gemini 返回内容为空")
        return AiCallResult.Success(reply, System.currentTimeMillis() - t0, "Gemini API")
    }

    private fun httpGet(urlStr: String, headers: Map<String, String>): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 15_000
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return readResponse(conn)
    }

    private fun httpPost(
        urlStr: String,
        headers: Map<String, String>,
        body: String,
        readTimeoutMs: Int
    ): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = readTimeoutMs
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        conn.outputStream.use { os ->
            os.write(body.toByteArray(Charsets.UTF_8))
        }
        return readResponse(conn)
    }

    private fun readResponse(conn: HttpURLConnection): Pair<Int, String> {
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = if (stream != null) {
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            } else {
                ""
            }
            code to text
        } finally {
            conn.disconnect()
        }
    }

    private fun extractError(body: String): String {
        if (body.isBlank()) return "无响应体"
        return runCatching {
            val obj = JSONObject(body)
            obj.optString("error").takeIf { it.isNotBlank() }
                ?: obj.optJSONObject("error")?.optString("message").takeIf { !it.isNullOrBlank() }
                ?: body.take(160)
        }.getOrDefault(body.take(160))
    }
}
