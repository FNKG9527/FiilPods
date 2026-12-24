package moe.chenxy.fiilpods.ui.pages

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.chenxy.fiilpods.f048.AiTranscribeClient
import moe.chenxy.fiilpods.f048.DirectBleF048Manager
import moe.chenxy.fiilpods.f048.F048RecordingProtocol
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun F048DirectTabPage(
    pageBottomContentPadding: Dp,
) {
    val context = LocalContext.current
    val state by DirectBleF048Manager.state.collectAsState()
    var addrInput by remember { mutableStateOf("") }

    var aiCfg by remember { mutableStateOf(AiTranscribeClient.loadConfig(context)) }
    var showAiConfig by remember { mutableStateOf(false) }
    var aiBusy by remember { mutableStateOf(false) }
    var aiStatus by remember { mutableStateOf("选择下方本地录音点击「AI 转写」即可生成逐字稿与摘要") }
    var aiResult by remember { mutableStateOf("") }
    var showTouchKeys by remember { mutableStateOf(false) }
    var showEqPresets by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        DirectBleF048Manager.init(context)
    }
    LaunchedEffect(state.address) {
        if (addrInput.isEmpty() && state.address.isNotEmpty()) {
            addrInput = state.address
        }
    }

    val scrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())

    fun runAiTranscribe(file: File) {
        if (aiBusy) return
        aiBusy = true
        aiStatus = "正在处理 ${file.name}…"
        aiResult = ""
        val snapshot = aiCfg
        Thread {
            try {
                val out = AiTranscribeClient.transcribeAndSummarize(file, snapshot) { msg ->
                    aiStatus = msg
                }
                val mdFile = File(file.parentFile, file.nameWithoutExtension + ".md")
                runCatching { mdFile.writeText(out, Charsets.UTF_8) }
                aiResult = out
                aiStatus = "完成！已自动保存 ${mdFile.name}"
            } catch (e: Exception) {
                aiStatus = "转写失败：${e.message}"
                aiResult = "[错误]\n${e.message}\n\n请展开「API 配置」检查 API Key、Base URL 与代理设置。"
            } finally {
                aiBusy = false
            }
        }.start()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = "FIIL F048 直连",
                largeTitle = "FIIL F048 直连",
                scrollBehavior = scrollBehavior,
            )
        },
    ) { pagePadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                start = 12.dp,
                top = pagePadding.calculateTopPadding() + 8.dp,
                end = 12.dp,
                bottom = pageBottomContentPadding + 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ---- 1. 免 Root BLE 直连与电量 ----
            item {
                SmallTitle(text = "免 Root 蓝牙直连")
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = state.statusText,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (state.connected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                        )
                        if (state.connected) {
                            val batL = state.batteryLeft?.let { "$it%" } ?: "--"
                            val batR = state.batteryRight?.let { "$it%" } ?: "--"
                            val batC = state.batteryCase?.let { "$it%" } ?: "--"
                            Text(
                                text = "电量：左 $batL  ·  右 $batR  ·  盒 $batC" +
                                    if (state.firmware.isNotEmpty()) "  ·  固件 ${state.firmware}" else "",
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        TextField(
                            value = addrInput,
                            onValueChange = { addrInput = it },
                            label = "BLE 地址（例如 FF:F1:A3:XX:XX:XX）",
                            singleLine = true,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TextButton(
                                text = if (state.scanning) "扫描中…" else "扫描",
                                onClick = { DirectBleF048Manager.startScan(context) },
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                text = if (state.connected) "刷新状态" else "连接",
                                onClick = {
                                    if (state.connected) {
                                        DirectBleF048Manager.queryAllStates()
                                    } else {
                                        DirectBleF048Manager.connect(context, addrInput)
                                    }
                                },
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                modifier = Modifier.weight(1f),
                            )
                            if (state.connected || state.connecting) {
                                TextButton(
                                    text = "断开",
                                    onClick = { DirectBleF048Manager.disconnect() },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        if (!state.connected && state.scannedDevices.isNotEmpty()) {
                            Text(
                                text = "发现设备（点击自动填入并连接）：",
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            state.scannedDevices.take(6).forEach { dev ->
                                Button(
                                    onClick = {
                                        addrInput = dev.address
                                        DirectBleF048Manager.connect(context, dev.address)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "${if (dev.isFiil) "★ " else ""}${dev.name} [${dev.address}] (${dev.rssi}dBm)",
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ---- 2. F048 实时录音 & 板载存储导出 ----
            item {
                SmallTitle(text = "F048 录音与导出（脱离原厂服务器）")
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val surL = state.surplusLeftMin?.let { "${it}分钟" } ?: "--"
                        val surR = state.surplusRightMin?.let { "${it}分钟" } ?: "--"
                        Text(
                            text = "耳机剩余空间：左耳 $surL / 右耳 $surR  ·  状态：${state.recordingStatus}",
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TextButton(
                                text = if (state.liveRecording) "停止并保存" else "开始实时录音",
                                onClick = {
                                    if (!state.connected) {
                                        Toast.makeText(context, "请先连接 F048 耳机", Toast.LENGTH_SHORT).show()
                                    } else if (state.liveRecording) {
                                        DirectBleF048Manager.stopLiveRecord()
                                    } else {
                                        DirectBleF048Manager.startLiveRecord()
                                    }
                                },
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                text = "刷新耳机文件",
                                onClick = {
                                    if (!state.connected) {
                                        Toast.makeText(context, "请先连接 F048 耳机", Toast.LENGTH_SHORT).show()
                                    } else {
                                        DirectBleF048Manager.refreshDeviceFileList()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }

                        if (state.downloadProgress.isNotEmpty()) {
                            Text(
                                text = state.downloadProgress,
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.primary,
                            )
                        }

                        if (state.deviceFiles.isNotEmpty()) {
                            Text(
                                text = "耳机板载录音（点击下载到手机）：",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            state.deviceFiles.forEach { df ->
                                Button(
                                    onClick = { DirectBleF048Manager.downloadDeviceFile(df) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(text = "下载：${df.displayLine()}", fontSize = 12.sp)
                                }
                            }
                            TextButton(
                                text = "清空耳机板载录音",
                                onClick = { DirectBleF048Manager.deleteAllEarbudRecordings() },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        // 本地录音列表
                        Text(
                            text = "手机本地录音 (${state.localRecordings.size} 条，支持直接播放与 AI 转写)：",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        if (state.localRecordings.isEmpty()) {
                            Text(
                                text = "暂无本地录音，点击「开始实时录音」或从耳机下载。",
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        } else {
                            state.localRecordings.take(8).forEach { f ->
                                val isPlaying = state.playingFileName == f.name
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "${f.name} (${f.length() / 1024}KB)",
                                        fontSize = 12.sp,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        text = if (isPlaying) "停止" else "播放",
                                        onClick = { DirectBleF048Manager.togglePlayFile(f) },
                                    )
                                    TextButton(
                                        text = if (aiBusy) "分析中" else "AI转写",
                                        onClick = { runAiTranscribe(f) },
                                        colors = ButtonDefaults.textButtonColorsPrimary(),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ---- 3. AI 录音设置（官方 F48RecordingSettingActivity） ----
            item {
                SmallTitle(text = "AI 录音设置")
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(text = "存储模式：${if (state.storageMode == 1) "耳机存储" else "自动选择"}", fontSize = 14.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(
                                    text = "自动选择",
                                    onClick = { DirectBleF048Manager.setStorageMode(0) },
                                    colors = if (state.storageMode == 0) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                                )
                                TextButton(
                                    text = "耳机存储",
                                    onClick = { DirectBleF048Manager.setStorageMode(1) },
                                    colors = if (state.storageMode == 1) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(text = "录音指示灯", fontSize = 14.sp)
                            Switch(
                                checked = state.pilotLamp == true,
                                onCheckedChange = { DirectBleF048Manager.setPilotLamp(it) },
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(text = "通话自动录音", fontSize = 14.sp)
                            Switch(
                                checked = state.callAutoRecord == true,
                                onCheckedChange = { DirectBleF048Manager.setCallAutoRecord(it) },
                            )
                        }
                    }
                }
            }

            // ---- 4. 耳机官方设置（低延迟 / 畅连 / 提示音 / EQ / 触控 / 媒体） ----
            item {
                SmallTitle(text = "耳机控制（EQ · 触控 · 声音）")
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(text = "低延迟模式", fontSize = 14.sp)
                            Switch(
                                checked = state.lowLatency == 1,
                                onCheckedChange = { DirectBleF048Manager.setLowLatency(it) },
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(text = "蓝牙畅连（多点连接）", fontSize = 14.sp)
                            Switch(
                                checked = state.multipoint == true,
                                onCheckedChange = { DirectBleF048Manager.setMultipoint(it) },
                            )
                        }
                        Text(text = "语音提示音量", fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(0 to "高", 1 to "中", 2 to "低", 3 to "静音").forEach { (lv, lbl) ->
                                TextButton(
                                    text = lbl,
                                    onClick = { DirectBleF048Manager.setToneVolume(lv) },
                                    colors = if (state.toneVolume == lv) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        // EQ 音效
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(text = "EQ 音效：${state.eqState.modeLabel}", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            TextButton(
                                text = if (showEqPresets) "收起预设" else "全部 15 种预设",
                                onClick = { showEqPresets = !showEqPresets },
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(0 to "原声", 1 to "低音", 2 to "高音").forEach { (m, lbl) ->
                                TextButton(
                                    text = lbl,
                                    onClick = { DirectBleF048Manager.setEq(state.eqState.copy(mode = m)) },
                                    colors = if (state.eqState.mode == m) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        if (showEqPresets) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                (3..14).forEach { m ->
                                    val lbl = F048RecordingProtocol.EQ_MODES[m] ?: "$m"
                                    TextButton(
                                        text = lbl,
                                        onClick = { DirectBleF048Manager.setEq(state.eqState.copy(mode = m)) },
                                        colors = if (state.eqState.mode == m) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                                    )
                                }
                            }
                        }

                        // 触控按键自定义
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(text = "触控按键自定义", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            TextButton(
                                text = if (showTouchKeys) "收起" else "展开设置",
                                onClick = { showTouchKeys = !showTouchKeys },
                            )
                        }
                        if (showTouchKeys) {
                            val actionIds = F048RecordingProtocol.KEY_ACTIONS.keys.toList()
                            F048RecordingProtocol.KEY_SLOTS.forEach { slot ->
                                val curAct = state.touchKeys[slot.keyIndex] ?: 0
                                val curLbl = F048RecordingProtocol.KEY_ACTIONS[curAct] ?: "未知($curAct)"
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(text = slot.label, fontSize = 13.sp)
                                    TextButton(
                                        text = "$curLbl  ↻",
                                        onClick = {
                                            val nextIdx = (actionIds.indexOf(curAct) + 1) % actionIds.size
                                            DirectBleF048Manager.setTouchKey(slot.keyIndex, actionIds[nextIdx])
                                        },
                                    )
                                }
                            }
                        }

                        // 媒体控制
                        Text(text = "媒体控制", fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf("prev" to "上一首", "play" to "播放", "pause" to "暂停", "next" to "下一首", "vol_down" to "音量-", "vol_up" to "音量+").forEach { (act, lbl) ->
                                TextButton(text = lbl, onClick = { DirectBleF048Manager.sendMedia(act) })
                            }
                        }
                    }
                }
            }

            // ---- 5. AI 转写 & 摘要（Gemini + 多模型） ----
            item {
                SmallTitle(text = "AI 转写与摘要（Gemini + 多模型）")
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = AiTranscribeClient.PROVIDER_LABELS[aiCfg.provider] ?: aiCfg.provider,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            TextButton(
                                text = if (showAiConfig) "收起 API 配置" else "API 配置",
                                onClick = { showAiConfig = !showAiConfig },
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(
                                AiTranscribeClient.PROVIDER_GEMINI to "Gemini",
                                AiTranscribeClient.PROVIDER_OPENAI_AUDIO to "OpenAI多模态",
                                AiTranscribeClient.PROVIDER_OPENAI_WHISPER to "Whisper+LLM",
                            ).forEach { (pKey, pLbl) ->
                                TextButton(
                                    text = pLbl,
                                    onClick = {
                                        aiCfg = aiCfg.copy(provider = pKey)
                                        AiTranscribeClient.saveConfig(context, aiCfg)
                                    },
                                    colors = if (aiCfg.provider == pKey) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                                )
                            }
                        }

                        if (showAiConfig) {
                            when (aiCfg.provider) {
                                AiTranscribeClient.PROVIDER_GEMINI -> {
                                    TextField(
                                        value = aiCfg.geminiApiKey,
                                        onValueChange = { aiCfg = aiCfg.copy(geminiApiKey = it) },
                                        label = "Gemini API Key",
                                        singleLine = true,
                                    )
                                    TextField(
                                        value = aiCfg.geminiBaseUrl,
                                        onValueChange = { aiCfg = aiCfg.copy(geminiBaseUrl = it) },
                                        label = "Gemini Base URL",
                                        singleLine = true,
                                    )
                                    TextField(
                                        value = aiCfg.geminiModel,
                                        onValueChange = { aiCfg = aiCfg.copy(geminiModel = it) },
                                        label = "模型名（如 gemini-2.5-flash）",
                                        singleLine = true,
                                    )
                                }
                                AiTranscribeClient.PROVIDER_OPENAI_AUDIO -> {
                                    TextField(
                                        value = aiCfg.openaiApiKey,
                                        onValueChange = { aiCfg = aiCfg.copy(openaiApiKey = it) },
                                        label = "OpenAI 兼容 API Key",
                                        singleLine = true,
                                    )
                                    TextField(
                                        value = aiCfg.openaiBaseUrl,
                                        onValueChange = { aiCfg = aiCfg.copy(openaiBaseUrl = it) },
                                        label = "Base URL（如 https://api.openai.com/v1）",
                                        singleLine = true,
                                    )
                                    TextField(
                                        value = aiCfg.openaiModel,
                                        onValueChange = { aiCfg = aiCfg.copy(openaiModel = it) },
                                        label = "模型名（如 gpt-4o-audio-preview / qwen-omni-turbo）",
                                        singleLine = true,
                                    )
                                }
                                else -> {
                                    TextField(
                                        value = aiCfg.whisperApiKey,
                                        onValueChange = { aiCfg = aiCfg.copy(whisperApiKey = it) },
                                        label = "ASR API Key",
                                        singleLine = true,
                                    )
                                    TextField(
                                        value = aiCfg.whisperBaseUrl,
                                        onValueChange = { aiCfg = aiCfg.copy(whisperBaseUrl = it) },
                                        label = "ASR Base URL",
                                        singleLine = true,
                                    )
                                    TextField(
                                        value = aiCfg.whisperAsrModel,
                                        onValueChange = { aiCfg = aiCfg.copy(whisperAsrModel = it) },
                                        label = "ASR 模型（如 whisper-1 / whisper-large-v3-turbo）",
                                        singleLine = true,
                                    )
                                    TextField(
                                        value = aiCfg.whisperLlmModel,
                                        onValueChange = { aiCfg = aiCfg.copy(whisperLlmModel = it) },
                                        label = "摘要 LLM 模型（留空仅转写）",
                                        singleLine = true,
                                    )
                                    TextField(
                                        value = aiCfg.whisperLlmBaseUrl,
                                        onValueChange = { aiCfg = aiCfg.copy(whisperLlmBaseUrl = it) },
                                        label = "摘要独立 Base URL（可选）",
                                        singleLine = true,
                                    )
                                    TextField(
                                        value = aiCfg.whisperLlmApiKey,
                                        onValueChange = { aiCfg = aiCfg.copy(whisperLlmApiKey = it) },
                                        label = "摘要独立 API Key（可选）",
                                        singleLine = true,
                                    )
                                }
                            }
                            TextField(
                                value = aiCfg.proxyUrl,
                                onValueChange = { aiCfg = aiCfg.copy(proxyUrl = it) },
                                label = "HTTP 代理（可选，如 http://127.0.0.1:7890）",
                                singleLine = true,
                            )
                            TextButton(
                                text = "保存 API 配置",
                                onClick = {
                                    AiTranscribeClient.saveConfig(context, aiCfg)
                                    showAiConfig = false
                                    Toast.makeText(context, "API 配置已保存", Toast.LENGTH_SHORT).show()
                                },
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        Text(
                            text = aiStatus,
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )

                        if (aiResult.isNotEmpty()) {
                            SelectionContainer {
                                Text(text = aiResult, fontSize = 13.sp)
                            }
                            TextButton(
                                text = "复制转写与摘要",
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("F048 AI Summary", aiResult))
                                    Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}
