package moe.chenxy.fiilpods.f048

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

/**
 * 多模型录音转写与会议摘要客户端（零额外依赖，基于标准 HttpURLConnection）。
 *
 * 支持：
 * - `gemini`：Google Gemini 原生音频多模态（<=18MB 内联 Base64，>18MB Files API 分片上传）
 * - `openai_audio`：OpenAI 兼容单步多模态音频直传（chat/completions + input_audio）
 * - `openai_whisper`：OpenAI 兼容两步模式（audio/transcriptions + chat/completions）
 */
object AiTranscribeClient {

    const val PROVIDER_GEMINI = "gemini"
    const val PROVIDER_OPENAI_AUDIO = "openai_audio"
    const val PROVIDER_OPENAI_WHISPER = "openai_whisper"

    private const val PREFS = "f048_ai_config"
    private const val GEMINI_INLINE_LIMIT = 18 * 1024 * 1024

    val PROVIDER_LABELS = linkedMapOf(
        PROVIDER_GEMINI to "Google Gemini（原生音频）",
        PROVIDER_OPENAI_AUDIO to "OpenAI 兼容（多模态直传）",
        PROVIDER_OPENAI_WHISPER to "OpenAI 兼容（Whisper + LLM）",
    )

    const val DEFAULT_PROMPT =
        "请仔细聆听这段录音，并按以下 Markdown 结构输出中文结果：\n" +
            "1. **核心摘要**：3~5 条要点概括核心内容。\n" +
            "2. **待办与结论**：如有明确行动项或结论请列出；没有则写「无」。\n" +
            "3. **带时间戳逐字稿**：按说话人与大致时间戳（[MM:SS]）整理完整内容。"

    data class Config(
        val provider: String = PROVIDER_GEMINI,
        val geminiApiKey: String = "",
        val geminiBaseUrl: String = "https://generativelanguage.googleapis.com",
        val geminiModel: String = "gemini-2.5-flash",
        val openaiApiKey: String = "",
        val openaiBaseUrl: String = "https://api.openai.com/v1",
        val openaiModel: String = "gpt-4o-audio-preview",
        val whisperApiKey: String = "",
        val whisperBaseUrl: String = "https://api.openai.com/v1",
        val whisperAsrModel: String = "whisper-1",
        val whisperLlmModel: String = "gpt-4o-mini",
        val whisperLlmBaseUrl: String = "",
        val whisperLlmApiKey: String = "",
        val proxyUrl: String = "",
        val prompt: String = DEFAULT_PROMPT,
    )

    fun loadConfig(context: Context): Config {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return Config(
            provider = sp.getString("provider", PROVIDER_GEMINI) ?: PROVIDER_GEMINI,
            geminiApiKey = sp.getString("geminiApiKey", "") ?: "",
            geminiBaseUrl = sp.getString("geminiBaseUrl", "https://generativelanguage.googleapis.com")
                ?: "https://generativelanguage.googleapis.com",
            geminiModel = sp.getString("geminiModel", "gemini-2.5-flash") ?: "gemini-2.5-flash",
            openaiApiKey = sp.getString("openaiApiKey", "") ?: "",
            openaiBaseUrl = sp.getString("openaiBaseUrl", "https://api.openai.com/v1")
                ?: "https://api.openai.com/v1",
            openaiModel = sp.getString("openaiModel", "gpt-4o-audio-preview") ?: "gpt-4o-audio-preview",
            whisperApiKey = sp.getString("whisperApiKey", "") ?: "",
            whisperBaseUrl = sp.getString("whisperBaseUrl", "https://api.openai.com/v1")
                ?: "https://api.openai.com/v1",
            whisperAsrModel = sp.getString("whisperAsrModel", "whisper-1") ?: "whisper-1",
            whisperLlmModel = sp.getString("whisperLlmModel", "gpt-4o-mini") ?: "gpt-4o-mini",
            whisperLlmBaseUrl = sp.getString("whisperLlmBaseUrl", "") ?: "",
            whisperLlmApiKey = sp.getString("whisperLlmApiKey", "") ?: "",
            proxyUrl = sp.getString("proxyUrl", "") ?: "",
            prompt = sp.getString("prompt", DEFAULT_PROMPT) ?: DEFAULT_PROMPT,
        )
    }

    fun saveConfig(context: Context, cfg: Config) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("provider", cfg.provider)
            .putString("geminiApiKey", cfg.geminiApiKey)
            .putString("geminiBaseUrl", cfg.geminiBaseUrl)
            .putString("geminiModel", cfg.geminiModel)
            .putString("openaiApiKey", cfg.openaiApiKey)
            .putString("openaiBaseUrl", cfg.openaiBaseUrl)
            .putString("openaiModel", cfg.openaiModel)
            .putString("whisperApiKey", cfg.whisperApiKey)
            .putString("whisperBaseUrl", cfg.whisperBaseUrl)
            .putString("whisperAsrModel", cfg.whisperAsrModel)
            .putString("whisperLlmModel", cfg.whisperLlmModel)
            .putString("whisperLlmBaseUrl", cfg.whisperLlmBaseUrl)
            .putString("whisperLlmApiKey", cfg.whisperLlmApiKey)
            .putString("proxyUrl", cfg.proxyUrl)
            .putString("prompt", cfg.prompt)
            .apply()
    }

    private fun openConn(urlStr: String, proxyUrl: String): HttpURLConnection {
        val url = URL(urlStr)
        val p = proxyUrl.trim()
        val conn = if (p.isNotEmpty()) {
            val uri = URI(if (p.contains("://")) p else "http://$p")
            val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress(uri.host, if (uri.port > 0) uri.port else 7890))
            url.openConnection(proxy) as HttpURLConnection
        } else {
            url.openConnection() as HttpURLConnection
        }
        conn.connectTimeout = 30_000
        conn.readTimeout = 180_000
        return conn
    }

    private fun httpRequest(
        urlStr: String,
        method: String = "POST",
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        proxyUrl: String = "",
    ): Pair<Map<String, String>, String> {
        val conn = openConn(urlStr, proxyUrl)
        conn.requestMethod = method
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        if (body != null) {
            conn.doOutput = true
            conn.outputStream.use { it.write(body) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        val respHeaders = LinkedHashMap<String, String>()
        conn.headerFields?.forEach { (k, v) ->
            if (k != null && !v.isNullOrEmpty()) respHeaders[k.lowercase()] = v[0]
        }
        conn.disconnect()
        if (code !in 200..299) {
            throw RuntimeException("HTTP $code 请求失败：${text.take(400)}")
        }
        return respHeaders to text
    }

    private fun guessMimeAndFmt(file: File): Pair<String, String> = when (file.extension.lowercase()) {
        "ogg", "opus" -> "audio/ogg" to "ogg"
        "wav" -> "audio/wav" to "wav"
        "mp3" -> "audio/mpeg" to "mp3"
        "m4a" -> "audio/mp4" to "m4a"
        else -> "audio/ogg" to "ogg"
    }

    fun transcribeAndSummarize(
        audioFile: File,
        cfg: Config,
        onProgress: (String) -> Unit,
    ): String {
        if (!audioFile.exists()) throw IllegalArgumentException("录音文件不存在：${audioFile.name}")
        return when (cfg.provider) {
            PROVIDER_GEMINI -> runGemini(audioFile, cfg, onProgress)
            PROVIDER_OPENAI_AUDIO -> runOpenAiAudio(audioFile, cfg, onProgress)
            PROVIDER_OPENAI_WHISPER -> runOpenAiWhisper(audioFile, cfg, onProgress)
            else -> throw IllegalArgumentException("不支持的模型引擎：${cfg.provider}")
        }
    }

    private fun runGemini(file: File, cfg: Config, onProgress: (String) -> Unit): String {
        val key = cfg.geminiApiKey.trim()
        if (key.isEmpty()) throw IllegalStateException("请先配置 Gemini API Key")
        val base = cfg.geminiBaseUrl.trim().trimEnd('/').ifEmpty { "https://generativelanguage.googleapis.com" }
        val model = cfg.geminiModel.trim().ifEmpty { "gemini-2.5-flash" }
        val (mime, _) = guessMimeAndFmt(file)
        val raw = file.readBytes()

        val audioPart: JSONObject = if (raw.size <= GEMINI_INLINE_LIMIT) {
            onProgress("正在调用 Gemini ($model) 解析音频 (${raw.size / 1024} KB)…")
            JSONObject().put(
                "inline_data",
                JSONObject()
                    .put("mime_type", mime)
                    .put("data", Base64.encodeToString(raw, Base64.NO_WRAP)),
            )
        } else {
            onProgress("音频较大，正在通过 Gemini Files API 上传…")
            val encKey = URLEncoder.encode(key, "UTF-8")
            val meta = JSONObject().put("file", JSONObject().put("display_name", file.name)).toString().toByteArray()
            val (hdrs, _) = httpRequest(
                "$base/upload/v1beta/files?key=$encKey",
                headers = mapOf(
                    "X-Goog-Upload-Protocol" to "resumable",
                    "X-Goog-Upload-Command" to "start",
                    "X-Goog-Upload-Header-Content-Length" to raw.size.toString(),
                    "X-Goog-Upload-Header-Content-Type" to mime,
                    "Content-Type" to "application/json",
                ),
                body = meta,
                proxyUrl = cfg.proxyUrl,
            )
            val upUrl = hdrs["x-goog-upload-url"] ?: throw RuntimeException("未返回上传地址")
            val (_, upText) = httpRequest(
                upUrl,
                headers = mapOf(
                    "X-Goog-Upload-Offset" to "0",
                    "X-Goog-Upload-Command" to "upload, finalize",
                ),
                body = raw,
                proxyUrl = cfg.proxyUrl,
            )
            val fObj = JSONObject(upText).getJSONObject("file")
            val uri = fObj.getString("uri")
            onProgress("上传完成，正在调用 Gemini ($model) 生成摘要…")
            JSONObject().put("file_data", JSONObject().put("mime_type", mime).put("file_uri", uri))
        }

        val encKey = URLEncoder.encode(key, "UTF-8")
        val encModel = URLEncoder.encode(model, "UTF-8")
        val reqBody = JSONObject().put(
            "contents",
            JSONArray().put(
                JSONObject()
                    .put("role", "user")
                    .put(
                        "parts",
                        JSONArray()
                            .put(JSONObject().put("text", cfg.prompt.ifBlank { DEFAULT_PROMPT }))
                            .put(audioPart),
                    ),
            ),
        ).toString().toByteArray(Charsets.UTF_8)

        val (_, resp) = httpRequest(
            "$base/v1beta/models/$encModel:generateContent?key=$encKey",
            headers = mapOf("Content-Type" to "application/json"),
            body = reqBody,
            proxyUrl = cfg.proxyUrl,
        )
        val candidates = JSONObject(resp).optJSONArray("candidates")
            ?: throw RuntimeException("Gemini 未返回内容：$resp")
        val parts = candidates.getJSONObject(0).getJSONObject("content").getJSONArray("parts")
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val t = parts.getJSONObject(i).optString("text", "")
            if (t.isNotEmpty()) sb.append(t).append("\n")
        }
        return sb.toString().trim()
    }

    private fun runOpenAiAudio(file: File, cfg: Config, onProgress: (String) -> Unit): String {
        val key = cfg.openaiApiKey.trim()
        if (key.isEmpty()) throw IllegalStateException("请先配置 OpenAI 兼容 API Key")
        val base = cfg.openaiBaseUrl.trim().trimEnd('/').ifEmpty { "https://api.openai.com/v1" }
        val model = cfg.openaiModel.trim().ifEmpty { "gpt-4o-audio-preview" }
        val (_, fmt) = guessMimeAndFmt(file)
        val raw = file.readBytes()
        onProgress("正在调用 $model（OpenAI 多模态直传）…")

        val body = JSONObject()
            .put("model", model)
            .put(
                "messages",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put(
                            "content",
                            JSONArray()
                                .put(JSONObject().put("type", "text").put("text", cfg.prompt.ifBlank { DEFAULT_PROMPT }))
                                .put(
                                    JSONObject()
                                        .put("type", "input_audio")
                                        .put(
                                            "input_audio",
                                            JSONObject()
                                                .put("data", Base64.encodeToString(raw, Base64.NO_WRAP))
                                                .put("format", fmt),
                                        ),
                                ),
                        ),
                ),
            ).toString().toByteArray(Charsets.UTF_8)

        val (_, resp) = httpRequest(
            "$base/chat/completions",
            headers = mapOf("Authorization" to "Bearer $key", "Content-Type" to "application/json"),
            body = body,
            proxyUrl = cfg.proxyUrl,
        )
        return parseOpenAiChat(resp)
    }

    private fun runOpenAiWhisper(file: File, cfg: Config, onProgress: (String) -> Unit): String {
        val asrKey = cfg.whisperApiKey.trim().ifEmpty { cfg.openaiApiKey.trim() }
        if (asrKey.isEmpty()) throw IllegalStateException("请先配置 Whisper / OpenAI API Key")
        val asrBase = cfg.whisperBaseUrl.trim().trimEnd('/').ifEmpty { "https://api.openai.com/v1" }
        val asrModel = cfg.whisperAsrModel.trim().ifEmpty { "whisper-1" }
        val (mime, _) = guessMimeAndFmt(file)
        val raw = file.readBytes()

        onProgress("步骤 1/2：正在调用 $asrModel 转写音频…")
        val boundary = "----FiilPodsAndroid${UUID.randomUUID().toString().replace("-", "")}"
        val mp = ByteArrayOutputStream()
        fun addField(name: String, value: String) {
            mp.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray())
        }
        addField("model", asrModel)
        addField("response_format", "json")
        mp.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"${file.name}\"\r\nContent-Type: $mime\r\n\r\n".toByteArray())
        mp.write(raw)
        mp.write("\r\n--$boundary--\r\n".toByteArray())

        val (_, asrResp) = httpRequest(
            "$asrBase/audio/transcriptions",
            headers = mapOf(
                "Authorization" to "Bearer $asrKey",
                "Content-Type" to "multipart/form-data; boundary=$boundary",
            ),
            body = mp.toByteArray(),
            proxyUrl = cfg.proxyUrl,
        )
        val transcript = runCatching { JSONObject(asrResp).optString("text", "") }.getOrDefault(asrResp).trim()
        if (transcript.isEmpty()) throw RuntimeException("ASR 返回为空：$asrResp")

        val llmModel = cfg.whisperLlmModel.trim()
        if (llmModel.isEmpty()) return "## 原始逐字稿 ($asrModel)\n\n$transcript"

        val llmBase = cfg.whisperLlmBaseUrl.trim().trimEnd('/').ifEmpty { asrBase }
        val llmKey = cfg.whisperLlmApiKey.trim().ifEmpty { asrKey }
        onProgress("步骤 2/2：转写完成，正在调用 $llmModel 生成摘要…")
        val chatBody = JSONObject()
            .put("model", llmModel)
            .put(
                "messages",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("content", "请将以下录音转写文本整理为核心摘要、待办结论和可读文稿（Markdown）：\n\n$transcript"),
                ),
            ).toString().toByteArray(Charsets.UTF_8)

        val (_, chatResp) = httpRequest(
            "$llmBase/chat/completions",
            headers = mapOf("Authorization" to "Bearer $llmKey", "Content-Type" to "application/json"),
            body = chatBody,
            proxyUrl = cfg.proxyUrl,
        )
        return "${parseOpenAiChat(chatResp)}\n\n---\n\n### 原始逐字稿 ($asrModel)\n\n$transcript"
    }

    private fun parseOpenAiChat(resp: String): String {
        val choices = JSONObject(resp).optJSONArray("choices")
            ?: throw RuntimeException("模型未返回 choices：$resp")
        return choices.getJSONObject(0).getJSONObject("message").optString("content", "").trim()
    }
}
