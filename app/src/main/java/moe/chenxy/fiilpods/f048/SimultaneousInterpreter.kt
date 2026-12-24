package moe.chenxy.fiilpods.f048

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class InterpretEngine(val label: String, val desc: String) {
    OFFLINE_MLKIT("纯离线同传", "本地语音识别 + ML Kit 离线翻译 + 系统离线语音播报"),
    ONLINE_GEMINI_LIVE("Gemini Live 在线", "WebSocket 双向语音流低延迟直译，支持中英自然口语"),
}

enum class LangPair(
    val label: String,
    val srcMlKit: String,
    val dstMlKit: String,
    val srcAsrTag: String,
    val dstLocale: Locale,
    val srcNameEn: String,
    val dstNameEn: String,
) {
    ZH_TO_EN("中 → 英", TranslateLanguage.CHINESE, TranslateLanguage.ENGLISH, "zh-CN", Locale.US, "Chinese", "English"),
    EN_TO_ZH("英 → 中", TranslateLanguage.ENGLISH, TranslateLanguage.CHINESE, "en-US", Locale.SIMPLIFIED_CHINESE, "English", "Chinese"),
    ZH_TO_JA("中 → 日", TranslateLanguage.CHINESE, TranslateLanguage.JAPANESE, "zh-CN", Locale.JAPAN, "Chinese", "Japanese"),
    JA_TO_ZH("日 → 中", TranslateLanguage.JAPANESE, TranslateLanguage.CHINESE, "ja-JP", Locale.SIMPLIFIED_CHINESE, "Japanese", "Chinese"),
    ZH_TO_KO("中 → 韩", TranslateLanguage.CHINESE, TranslateLanguage.KOREAN, "zh-CN", Locale.KOREA, "Chinese", "Korean"),
    KO_TO_ZH("韩 → 中", TranslateLanguage.KOREAN, TranslateLanguage.CHINESE, "ko-KR", Locale.SIMPLIFIED_CHINESE, "Korean", "Chinese"),
}

data class InterpretEntry(
    val id: String = UUID.randomUUID().toString(),
    val time: String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date()),
    val sourceText: String,
    val translatedText: String,
    val engineTag: String,
)

data class InterpretState(
    val running: Boolean = false,
    val engine: InterpretEngine = InterpretEngine.OFFLINE_MLKIT,
    val langPair: LangPair = LangPair.EN_TO_ZH,
    val statusText: String = "就绪 · 选择语言与引擎后点击开始同声传译",
    val partialSource: String = "",
    val partialTarget: String = "",
    val ttsEnabled: Boolean = true,
    val antiEchoGate: Boolean = true,
    val speakingNow: Boolean = false,
    val micLevel: Float = 0f,
    val downloadedLangs: Set<String> = emptySet(),
    val downloadingModels: Boolean = false,
    val entries: List<InterpretEntry> = emptyList(),
)

/**
 * 双引擎同声传译控制器（开放式耳机防回声半双工门控 + 硬件 AEC）：
 * 1. 纯离线同传：Android SpeechRecognizer (EXTRA_PREFER_OFFLINE) + Google ML Kit On-Device Translation + Android TTS
 * 2. 在线同传：Google Gemini Multimodal Live API (WebSocket 16kHz PCM 输入 -> 24kHz PCM 译文播报 + 双语字幕)
 */
object SimultaneousInterpreter {

    private const val LIVE_MODEL_DEFAULT = "models/gemini-2.5-flash-native-audio-preview-12-2025"

    private val _state = MutableStateFlow(InterpretState())
    val state: StateFlow<InterpretState> = _state.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val isActive = AtomicBoolean(false)
    private val isTtsSpeaking = AtomicBoolean(false)
    private val ttsEndGuardUntilMs = AtomicLong(0L)

    // Offline engine components
    private var speechRecognizer: SpeechRecognizer? = null
    private var usingOnDeviceRecognizer = false
    private var preferOfflineAsr = true
    private var translator: Translator? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var appCtx: Context? = null

    // Online Gemini Live engine components
    private var okHttpClient: OkHttpClient? = null
    private var webSocket: WebSocket? = null
    private var audioRecord: AudioRecord? = null
    private var aec: AcousticEchoCanceler? = null
    private var audioTrack: AudioTrack? = null
    private var recordThread: Thread? = null
    private val liveSrcBuf = StringBuilder()
    private val liveDstBuf = StringBuilder()

    fun hasAudioPermission(context: Context): Boolean =
        context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    fun setEngine(engine: InterpretEngine) {
        if (_state.value.running) stop()
        _state.update { it.copy(engine = engine, statusText = "已切换至：${engine.label}") }
    }

    fun setLangPair(pair: LangPair) {
        val wasRunning = _state.value.running
        val ctx = appCtx
        if (wasRunning) stop()
        _state.update { it.copy(langPair = pair, statusText = "语言方向：${pair.label}") }
        if (wasRunning && ctx != null) start(ctx)
    }

    fun setTtsEnabled(enabled: Boolean) {
        _state.update { it.copy(ttsEnabled = enabled) }
    }

    fun setAntiEchoGate(enabled: Boolean) {
        _state.update { it.copy(antiEchoGate = enabled) }
    }

    fun clearHistory() {
        _state.update { it.copy(entries = emptyList(), partialSource = "", partialTarget = "") }
    }

    /**
     * 查询本机已缓存的 ML Kit 离线翻译语言包（zh/en/ja/ko 等）。
     */
    fun refreshDownloadedModels() {
        runCatching {
            RemoteModelManager.getInstance()
                .getDownloadedModels(TranslateRemoteModel::class.java)
                .addOnSuccessListener { models ->
                    val langs = models.map { it.language }.toSet()
                    _state.update { it.copy(downloadedLangs = langs) }
                }
        }
    }

    /**
     * 显式一键下载当前语种对所需的 ML Kit 离线语言包（首次需联网，每个约 30MB，完成后可断网使用）。
     */
    fun downloadLangPairModels(pair: LangPair = _state.value.langPair) {
        if (_state.value.downloadingModels) return
        _state.update {
            it.copy(
                downloadingModels = true,
                statusText = "正在下载 ${pair.label} ML Kit 离线语言包（约 30MB，请保持联网）…",
            )
        }
        val opts = TranslatorOptions.Builder()
            .setSourceLanguage(pair.srcMlKit)
            .setTargetLanguage(pair.dstMlKit)
            .build()
        val client = runCatching { Translation.getClient(opts) }.getOrElse { e ->
            _state.update {
                it.copy(
                    downloadingModels = false,
                    statusText = "离线翻译引擎初始化失败：${e.message}",
                )
            }
            return
        }
        client.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener {
                client.close()
                refreshDownloadedModels()
                _state.update {
                    it.copy(
                        downloadingModels = false,
                        statusText = "✓ ${pair.label} 离线语言包已下载就绪，可断网纯离线使用！",
                    )
                }
            }
            .addOnFailureListener { e ->
                client.close()
                _state.update {
                    it.copy(
                        downloadingModels = false,
                        statusText = "离线语言包下载失败：${e.message}（若无法直连 Google，请先开启网络代理再下载一次）",
                    )
                }
            }
    }

    fun start(context: Context) {
        appCtx = context.applicationContext
        if (!hasAudioPermission(context)) {
            _state.update { it.copy(running = false, statusText = "缺少麦克风权限，请先授予录音权限") }
            return
        }
        stop()
        isActive.set(true)
        when (_state.value.engine) {
            InterpretEngine.OFFLINE_MLKIT -> startOfflineEngine(context.applicationContext)
            InterpretEngine.ONLINE_GEMINI_LIVE -> startGeminiLiveEngine(context.applicationContext)
        }
    }

    fun stop() {
        isActive.set(false)
        isTtsSpeaking.set(false)
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post {
            runCatching { speechRecognizer?.cancel() }
            runCatching { speechRecognizer?.destroy() }
            speechRecognizer = null
        }
        runCatching { tts?.stop() }
        runCatching { translator?.close() }
        translator = null

        // Stop Gemini Live
        runCatching { webSocket?.close(1000, "stopped") }
        webSocket = null
        runCatching { recordThread?.interrupt() }
        recordThread = null
        runCatching { aec?.release() }
        aec = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        runCatching { audioTrack?.stop() }
        runCatching { audioTrack?.release() }
        audioTrack = null

        _state.update {
            it.copy(
                running = false,
                speakingNow = false,
                partialSource = "",
                partialTarget = "",
                statusText = "已停止同声传译",
            )
        }
    }

    /**
     * 手动文本测试翻译（离线 ML Kit + TTS 播报），便于无麦克风或静音环境快速验证离线语言包。
     */
    fun translateTextManually(context: Context, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        appCtx = context.applicationContext
        ensureTts(context.applicationContext)
        val pair = _state.value.langPair
        _state.update { it.copy(statusText = "正在加载/调用 ML Kit 离线模型 (${pair.label})…") }
        val opts = TranslatorOptions.Builder()
            .setSourceLanguage(pair.srcMlKit)
            .setTargetLanguage(pair.dstMlKit)
            .build()
        val client = runCatching { Translation.getClient(opts) }.getOrElse { e ->
            _state.update { it.copy(statusText = "初始化 ML Kit 失败：${e.message}") }
            return
        }
        client.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener {
                client.translate(trimmed)
                    .addOnSuccessListener { translated ->
                        appendEntry(trimmed, translated, "离线MLKit")
                        _state.update { it.copy(statusText = "离线翻译完成（${pair.label}）") }
                        if (_state.value.ttsEnabled) speakOfflineTts(translated, pair.dstLocale)
                        client.close()
                    }
                    .addOnFailureListener { e ->
                        _state.update { it.copy(statusText = "离线翻译失败：${e.message}") }
                        client.close()
                    }
            }
            .addOnFailureListener { e ->
                _state.update { it.copy(statusText = "离线语言包下载失败（首次需联网下载约 30MB）：${e.message}") }
                client.close()
            }
    }

    // ========================================================================
    // Engine 1: 纯离线同声传译 (SpeechRecognizer Offline + ML Kit + Android TTS)
    // ========================================================================

    private fun startOfflineEngine(ctx: Context) {
        val pair = _state.value.langPair
        _state.update {
            it.copy(
                running = true,
                statusText = "正在检查/准备 ${pair.label} ML Kit 离线翻译包（首次需联网下载约 30MB）…",
            )
        }
        ensureTts(ctx)
        val opts = TranslatorOptions.Builder()
            .setSourceLanguage(pair.srcMlKit)
            .setTargetLanguage(pair.dstMlKit)
            .build()
        val client = runCatching { Translation.getClient(opts) }.getOrElse { e ->
            _state.update { it.copy(running = false, statusText = "初始化 ML Kit 失败：${e.message}") }
            isActive.set(false)
            return
        }
        translator = client
        client.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener {
                if (!isActive.get()) return@addOnSuccessListener
                _state.update { it.copy(statusText = "纯离线同传监听中（${pair.label} · 开放式耳机防回声已启用）") }
                mainHandler.post { launchSpeechRecognizerLoop(ctx) }
            }
            .addOnFailureListener { e ->
                if (!isActive.get()) return@addOnFailureListener
                _state.update {
                    it.copy(
                        running = false,
                        statusText = "离线语言包准备失败：${e.message}（首次使用需联网下载 ML Kit 翻译包）",
                    )
                }
                isActive.set(false)
            }
    }

    private fun ensureTts(ctx: Context) {
        if (tts != null) return
        tts = TextToSpeech(ctx) { status ->
            ttsReady = (status == TextToSpeech.SUCCESS)
            if (ttsReady) {
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        isTtsSpeaking.set(true)
                        _state.update { it.copy(speakingNow = true) }
                    }

                    override fun onDone(utteranceId: String?) {
                        isTtsSpeaking.set(false)
                        ttsEndGuardUntilMs.set(System.currentTimeMillis() + 350L)
                        _state.update { it.copy(speakingNow = false) }
                        // 播报结束后自动恢复离线语音监听（半双工防回声闭环）
                        if (isActive.get() && _state.value.engine == InterpretEngine.OFFLINE_MLKIT) {
                            appCtx?.let { c -> mainHandler.postDelayed({ startListeningOnce(c) }, 350L) }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        isTtsSpeaking.set(false)
                        _state.update { it.copy(speakingNow = false) }
                        if (isActive.get() && _state.value.engine == InterpretEngine.OFFLINE_MLKIT) {
                            appCtx?.let { c -> mainHandler.postDelayed({ startListeningOnce(c) }, 400L) }
                        }
                    }
                })
            }
        }
    }

    private fun speakOfflineTts(text: String, locale: Locale) {
        if (!ttsReady || text.isBlank()) return
        val engine = tts ?: return
        runCatching {
            engine.language = locale
            if (_state.value.antiEchoGate) {
                // 半双工防回声：播报译文期间先暂停麦克风识别，防止开放式耳机外泄声音自激
                mainHandler.post { runCatching { speechRecognizer?.cancel() } }
            }
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "fiil_tts_${System.currentTimeMillis()}")
        }
    }

    private fun launchSpeechRecognizerLoop(ctx: Context, forceStandard: Boolean = false) {
        val onDeviceOk = !forceStandard &&
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx) }.getOrDefault(false)
        val cloudOrSysOk = runCatching { SpeechRecognizer.isRecognitionAvailable(ctx) }.getOrDefault(false)
        if (!onDeviceOk && !cloudOrSysOk) {
            _state.update {
                it.copy(
                    running = false,
                    micLevel = 0f,
                    statusText = "本机未找到系统语音识别引擎（请在系统设置→语音输入中启用 Google 语音识别与合成，或切到 Gemini Live 在线）",
                )
            }
            isActive.set(false)
            return
        }
        runCatching { speechRecognizer?.destroy() }
        val sr = if (onDeviceOk && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            usingOnDeviceRecognizer = true
            preferOfflineAsr = true
            runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) }.getOrElse {
                usingOnDeviceRecognizer = false
                SpeechRecognizer.createSpeechRecognizer(ctx)
            }
        } else {
            usingOnDeviceRecognizer = false
            preferOfflineAsr = !forceStandard
            SpeechRecognizer.createSpeechRecognizer(ctx)
        }
        speechRecognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                val modeTag = if (preferOfflineAsr) "离线ASR" else "系统ASR"
                _state.update { it.copy(statusText = "正在监听（${it.langPair.label} · $modeTag）请直接说话…") }
            }

            override fun onBeginningOfSpeech() {
                _state.update { it.copy(statusText = "检测到说话声音，正在识别（${it.langPair.label}）…") }
            }

            override fun onRmsChanged(rmsdB: Float) {
                // rmsdB 通常在 -2f..10f 之间，归一化到 0f..1f 给实时音量条使用
                val norm = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                _state.update { it.copy(micLevel = norm) }
            }

            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                _state.update { it.copy(micLevel = 0f) }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (_state.value.antiEchoGate && (isTtsSpeaking.get() || System.currentTimeMillis() < ttsEndGuardUntilMs.get())) {
                    return
                }
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isNotBlank()) {
                    _state.update { it.copy(partialSource = text) }
                }
            }

            override fun onResults(results: Bundle?) {
                _state.update { it.copy(micLevel = 0f) }
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                if (text.isNotBlank() && !(_state.value.antiEchoGate && isTtsSpeaking.get())) {
                    _state.update { it.copy(partialSource = text, partialTarget = "离线翻译中…") }
                    val pair = _state.value.langPair
                    translator?.translate(text)
                        ?.addOnSuccessListener { translated ->
                            appendEntry(text, translated, "离线MLKit")
                            _state.update { it.copy(partialSource = "", partialTarget = "") }
                            if (_state.value.ttsEnabled) {
                                speakOfflineTts(translated, pair.dstLocale)
                            } else if (isActive.get()) {
                                mainHandler.postDelayed({ startListeningOnce(ctx) }, 180L)
                            }
                        }
                        ?.addOnFailureListener {
                            _state.update { it.copy(partialSource = "", partialTarget = "") }
                            if (isActive.get()) mainHandler.postDelayed({ startListeningOnce(ctx) }, 250L)
                        }
                } else if (isActive.get() && !isTtsSpeaking.get()) {
                    mainHandler.postDelayed({ startListeningOnce(ctx) }, 250L)
                }
            }

            override fun onError(error: Int) {
                _state.update { it.copy(micLevel = 0f) }
                if (!isActive.get()) return
                if (isTtsSpeaking.get()) return
                if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    mainHandler.postDelayed({ startListeningOnce(ctx) }, 220L)
                    return
                }
                val errName = when (error) {
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "网络超时"
                    SpeechRecognizer.ERROR_AUDIO -> "麦克风采集错误"
                    SpeechRecognizer.ERROR_SERVER -> "识别服务异常"
                    SpeechRecognizer.ERROR_CLIENT -> "客户端错误"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "缺少录音权限"
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "识别器正忙"
                    12 -> "离线语音识别包未下载"
                    13 -> "不支持当前离线语种"
                    else -> "错误码 $error"
                }
                // 若离线端侧识别器报错（常见 12/13/2/4），自动回退到标准系统语音识别器（不强求离线 ASR 包）
                if (usingOnDeviceRecognizer || preferOfflineAsr) {
                    _state.update { it.copy(statusText = "离线语音识别不可用（$errName），正在自动切换系统识别引擎…") }
                    preferOfflineAsr = false
                    mainHandler.postDelayed({ launchSpeechRecognizerLoop(ctx, forceStandard = true) }, 350L)
                } else {
                    _state.update { it.copy(statusText = "语音识别异常（$errName），正在重试…（也可切到 Gemini Live 在线）") }
                    mainHandler.postDelayed({ startListeningOnce(ctx) }, 900L)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        startListeningOnce(ctx)
    }

    private fun startListeningOnce(ctx: Context) {
        if (!isActive.get() || isTtsSpeaking.get()) return
        val sr = speechRecognizer ?: return
        val pair = _state.value.langPair
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, pair.srcAsrTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            if (preferOfflineAsr) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        runCatching { sr.startListening(intent) }.onFailure { e ->
            _state.update { it.copy(statusText = "启动语音识别失败：${e.message}") }
        }
    }

    // ========================================================================
    // Engine 2: Google Gemini Multimodal Live API (WebSocket 双向流式音频)
    // ========================================================================

    @SuppressLint("MissingPermission")
    private fun startGeminiLiveEngine(ctx: Context) {
        val cfg = AiTranscribeClient.loadConfig(ctx)
        if (cfg.geminiApiKey.isBlank()) {
            _state.update {
                it.copy(
                    running = false,
                    statusText = "请先在「设置 → AI 转写与摘要模型配置」填入 Gemini API Key",
                )
            }
            isActive.set(false)
            return
        }
        val pair = _state.value.langPair
        _state.update { it.copy(running = true, statusText = "正在连接 Gemini Live WebSocket (${pair.label})…") }

        val wsBase = cfg.geminiBaseUrl.trimEnd('/')
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
        val wsUrl = "$wsBase/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=${cfg.geminiApiKey}"

        val clientBuilder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)

        if (cfg.proxyUrl.isNotBlank()) {
            runCatching {
                val uri = URI(cfg.proxyUrl.trim())
                val host = uri.host
                val port = if (uri.port > 0) uri.port else 7890
                if (!host.isNullOrBlank()) {
                    clientBuilder.proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress(host, port)))
                }
            }
        }
        val client = clientBuilder.build()
        okHttpClient = client

        // 初始化 24kHz 单声道 AudioTrack 播放 Gemini Live 译文语音
        val minOut = AudioTrack.getMinBufferSize(
            24000,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4800)
        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(24000)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setBufferSizeInBytes(minOut * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .apply { play() }

        val req = Request.Builder().url(wsUrl).build()
        webSocket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                val setup = JSONObject().put(
                    "setup",
                    JSONObject()
                        .put("model", LIVE_MODEL_DEFAULT)
                        .put(
                            "generationConfig",
                            JSONObject().put(
                                "responseModalities",
                                JSONArray().put(if (_state.value.ttsEnabled) "AUDIO" else "TEXT"),
                            ),
                        )
                        .put("inputAudioTranscription", JSONObject())
                        .put("outputAudioTranscription", JSONObject())
                        .put(
                            "systemInstruction",
                            JSONObject().put(
                                "parts",
                                JSONArray().put(
                                    JSONObject().put(
                                        "text",
                                        "You are a professional real-time simultaneous interpreter. " +
                                            "Translate everything spoken in ${pair.srcNameEn} immediately into natural, concise ${pair.dstNameEn}. " +
                                            "Output ONLY the translation without any explanation, greeting, or commentary.",
                                    ),
                                ),
                            ),
                        ),
                )
                ws.send(setup.toString())
                _state.update { it.copy(statusText = "Gemini Live 已连接（${pair.label} · 实时语音流）") }
                startLiveMicCapture(ws)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                handleGeminiLiveMessage(text)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (!isActive.get()) return
                _state.update {
                    it.copy(
                        running = false,
                        statusText = "Gemini Live 连接失败：${t.message}（请检查 API Key、网络或代理）",
                    )
                }
                stop()
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (isActive.get()) {
                    _state.update { it.copy(running = false, statusText = "Gemini Live 已断开 ($code $reason)") }
                    stop()
                }
            }
        })
    }

    @SuppressLint("MissingPermission")
    private fun startLiveMicCapture(ws: WebSocket) {
        val sampleRate = 16000
        val chunkBytes = 3200 // 100ms @ 16kHz 16-bit mono
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(chunkBytes * 2)

        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf,
        )
        audioRecord = rec
        if (AcousticEchoCanceler.isAvailable()) {
            runCatching {
                aec = AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true }
            }
        }
        rec.startRecording()

        recordThread = Thread {
            val buf = ByteArray(chunkBytes)
            while (isActive.get() && !Thread.currentThread().isInterrupted) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                // 计算 16-bit PCM 音量给实时音量条反馈
                var sumSq = 0.0
                val samples = n / 2
                for (i in 0 until samples) {
                    val lo = buf[i * 2].toInt() and 0xFF
                    val hi = buf[i * 2 + 1].toInt()
                    val s = ((hi shl 8) or lo).toDouble() / 32768.0
                    sumSq += s * s
                }
                val rms = kotlin.math.sqrt(sumSq / samples.coerceAtLeast(1)).toFloat()
                _state.update { it.copy(micLevel = (rms * 5f).coerceIn(0f, 1f)) }
                // 开放式耳机防回声半双工门控：正在播放译文语音期间跳过上行麦克风帧
                if (_state.value.antiEchoGate && System.currentTimeMillis() < ttsEndGuardUntilMs.get()) {
                    continue
                }
                val slice = if (n == buf.size) buf else buf.copyOf(n)
                val b64 = Base64.encodeToString(slice, Base64.NO_WRAP)
                val msg = JSONObject().put(
                    "realtimeInput",
                    JSONObject().put(
                        "mediaChunks",
                        JSONArray().put(
                            JSONObject()
                                .put("mimeType", "audio/pcm;rate=16000")
                                .put("data", b64),
                        ),
                    ),
                )
                ws.send(msg.toString())
            }
        }.apply {
            name = "GeminiLiveMic"
            start()
        }
    }

    private fun handleGeminiLiveMessage(raw: String) {
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
        obj.optJSONObject("error")?.let { err ->
            val msg = err.optString("message", err.toString())
            _state.update { it.copy(statusText = "Gemini Live 返回错误：$msg") }
            return
        }
        val sc = obj.optJSONObject("serverContent") ?: return

        sc.optJSONObject("inputTranscription")?.optString("text")?.takeIf { it.isNotBlank() }?.let { t ->
            liveSrcBuf.append(t)
            _state.update { it.copy(partialSource = liveSrcBuf.toString()) }
        }
        sc.optJSONObject("outputTranscription")?.optString("text")?.takeIf { it.isNotBlank() }?.let { t ->
            liveDstBuf.append(t)
            _state.update { it.copy(partialTarget = liveDstBuf.toString()) }
        }

        val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                p.optString("text").takeIf { it.isNotBlank() }?.let { t ->
                    liveDstBuf.append(t)
                    _state.update { it.copy(partialTarget = liveDstBuf.toString()) }
                }
                val inline = p.optJSONObject("inlineData")
                val dataB64 = inline?.optString("data")
                if (!dataB64.isNullOrBlank() && _state.value.ttsEnabled) {
                    val pcm = runCatching { Base64.decode(dataB64, Base64.DEFAULT) }.getOrNull()
                    if (pcm != null && pcm.isNotEmpty()) {
                        ttsEndGuardUntilMs.set(System.currentTimeMillis() + 450L)
                        _state.update { it.copy(speakingNow = true) }
                        runCatching { audioTrack?.write(pcm, 0, pcm.size) }
                    }
                }
            }
        }

        if (sc.optBoolean("turnComplete", false)) {
            val s = liveSrcBuf.toString().trim()
            val d = liveDstBuf.toString().trim()
            if (s.isNotBlank() || d.isNotBlank()) {
                appendEntry(s.ifBlank { "(语音输入)" }, d.ifBlank { "(语音播报)" }, "Gemini Live")
            }
            liveSrcBuf.setLength(0)
            liveDstBuf.setLength(0)
            _state.update { it.copy(partialSource = "", partialTarget = "", speakingNow = false) }
        }
    }

    private fun appendEntry(src: String, dst: String, tag: String) {
        _state.update {
            it.copy(
                entries = (it.entries + InterpretEntry(sourceText = src, translatedText = dst, engineTag = tag)).takeLast(100),
            )
        }
    }
}
