package moe.chenxy.fiilpods.ui.fiilplus

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.chenxy.fiilpods.R
import moe.chenxy.fiilpods.f048.AiTranscribeClient
import moe.chenxy.fiilpods.f048.DirectBleF048Manager
import moe.chenxy.fiilpods.f048.F048DirectState
import moe.chenxy.fiilpods.f048.F048RecordingProtocol
import top.yukonga.miuix.kmp.basic.Text
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class FiilPlusTab(val title: String, val glyph: String) {
    HOME("主页", "◎"),
    VOICE("录音", "●"),
    STYLE("音效", "≡"),
    SET("设置", "⚙"),
}

/**
 * 1:1 复刻原版 FIIL+ (F048 / FIIL GS Links) 黑金 4-Tab 界面：
 * - Tab 0 主页 (F048HomeFragment): 产品主图 + 香槟金三环电量/录音剩余空间 + 耳机状态快捷栏 + LDAC 卡片
 * - Tab 1 录音 (F048VoiceRecognitionFragment): 录音分类列表 + 耳机内录同步下载 + 本机播放 + Gemini/多模型 AI 转写摘要 + 底部大红点录音键
 * - Tab 2 音效 (F048StyleFragment): 官方音效曲线 / 12种预设音效 / 5段自定义EQ + 播放操控
 * - Tab 3 设置 (F048SetFragment): 左右耳触控按键自定义 + 蓝牙畅连 + 低延时 + 提示音 + AI录音设置 + AI模型配置 + 更多设置
 */
@Composable
fun FiilPlusF048App(
    onSwitchToMiuixMode: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by DirectBleF048Manager.state.collectAsState()

    var currentTab by remember { mutableStateOf(FiilPlusTab.HOME) }
    var showBleDialog by remember { mutableStateOf(false) }
    var showAiResultDialog by remember { mutableStateOf(false) }
    var showInterpretScreen by remember { mutableStateOf(false) }

    // AI 转写状态与配置（跨 Tab 共享）
    var aiConfig by remember { mutableStateOf(AiTranscribeClient.loadConfig(context)) }
    var aiBusy by remember { mutableStateOf(false) }
    var aiStatus by remember { mutableStateOf("") }
    var aiTargetName by remember { mutableStateOf("") }
    var aiResultText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        DirectBleF048Manager.init(context)
        DirectBleF048Manager.autoConnectIfPossible(context)
    }

    fun startAiTranscribe(file: File) {
        if (aiBusy) return
        val activeKey = when (aiConfig.provider) {
            AiTranscribeClient.PROVIDER_OPENAI_AUDIO -> aiConfig.openaiApiKey
            AiTranscribeClient.PROVIDER_OPENAI_WHISPER -> aiConfig.whisperApiKey
            else -> aiConfig.geminiApiKey
        }
        if (activeKey.isBlank()) {
            Toast.makeText(context, "请先在「设置 → AI 转写模型配置」填入 API Key", Toast.LENGTH_LONG).show()
            currentTab = FiilPlusTab.SET
            return
        }
        aiTargetName = file.name
        aiResultText = ""
        aiStatus = "正在上传音频并请求 AI 模型..."
        aiBusy = true
        showAiResultDialog = true
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    AiTranscribeClient.transcribeAndSummarize(file, aiConfig) { progress ->
                        scope.launch(Dispatchers.Main) { aiStatus = progress }
                    }
                }
                aiResultText = res
                aiStatus = "转写与摘要完成（${res.length} 字）"
            } catch (e: Exception) {
                aiResultText = "调用失败：${e.message}\n\n提示：如在国内直连 Gemini 失败，请在「设置 → AI 转写模型配置」中配置 HTTP 代理、中转 Base URL，或切换至 OpenAI 兼容 / Whisper+LLM 引擎。"
                aiStatus = "转写失败"
            } finally {
                aiBusy = false
            }
        }
    }

    if (showInterpretScreen) {
        FiilPlusInterpretScreen(onBack = { showInterpretScreen = false })
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(FiilColors.Bg),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // ── 顶部原厂风格深色标题栏 ───────────────────────────────────────────
            FiilPlusTopBar(
                state = state,
                currentTab = currentTab,
                onConnectClick = { showBleDialog = true },
                onRefreshClick = {
                    if (state.connected) {
                        DirectBleF048Manager.queryAllStates()
                        Toast.makeText(context, "已刷新耳机状态", Toast.LENGTH_SHORT).show()
                    } else {
                        showBleDialog = true
                    }
                },
            )

            // ── 中间内容区 ──────────────────────────────────────────────────────
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when (currentTab) {
                    FiilPlusTab.HOME -> FiilPlusHomeTab(
                        state = state,
                        onConnectClick = { showBleDialog = true },
                        onOpenStyle = { currentTab = FiilPlusTab.STYLE },
                        onOpenSet = { currentTab = FiilPlusTab.SET },
                    )
                    FiilPlusTab.VOICE -> FiilPlusVoiceTab(
                        state = state,
                        onConnectClick = { showBleDialog = true },
                        onTranscribeFile = { startAiTranscribe(it) },
                        onOpenInterpret = { showInterpretScreen = true },
                        onOpenAiSettings = { currentTab = FiilPlusTab.SET },
                        onShowLastAiResult = if (aiResultText.isNotBlank()) {
                            { showAiResultDialog = true }
                        } else null,
                    )
                    FiilPlusTab.STYLE -> FiilPlusStyleTab(state = state)
                    FiilPlusTab.SET -> FiilPlusSetTab(
                        state = state,
                        aiConfig = aiConfig,
                        onSaveAiConfig = { cfg ->
                            aiConfig = cfg
                            AiTranscribeClient.saveConfig(context, cfg)
                            Toast.makeText(context, "AI 模型配置已保存", Toast.LENGTH_SHORT).show()
                        },
                        onSwitchToMiuixMode = onSwitchToMiuixMode,
                    )
                }
            }

            // ── 底部 4-Tab 黑金导航栏 ────────────────────────────────────────────
            FiilPlusBottomBar(
                currentTab = currentTab,
                liveRecording = state.liveRecording,
                onSelect = { currentTab = it },
            )
        }
    }

    if (showBleDialog) {
        BleConnectDialog(
            state = state,
            onDismiss = { showBleDialog = false },
        )
    }

    if (showAiResultDialog) {
        AiResultDialog(
            fileName = aiTargetName,
            busy = aiBusy,
            status = aiStatus,
            resultText = aiResultText,
            onCopy = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("FIIL AI Transcript", aiResultText))
                Toast.makeText(context, "已复制转写与摘要到剪贴板", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showAiResultDialog = false },
        )
    }
}

// ============================================================================
// Top Bar & Bottom Bar
// ============================================================================

@Composable
private fun FiilPlusTopBar(
    state: F048DirectState,
    currentTab: FiilPlusTab,
    onConnectClick: () -> Unit,
    onRefreshClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(FiilColors.Card)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            state.connected -> FiilColors.Green
                            state.connecting -> FiilColors.Gold
                            else -> FiilColors.TextMuted
                        },
                    ),
            )
            Spacer(Modifier.width(8.dp))
            Column {
                Text(
                    text = state.deviceName.ifBlank { "FIIL GS Links" },
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = FiilColors.Gold,
                )
                Text(
                    text = when {
                        state.connected -> "已连接 · 蓝牙状态正常"
                        state.connecting -> "正在自动连接耳机..."
                        else -> "未连接 · 点击右侧选择耳机"
                    },
                    fontSize = 10.sp,
                    color = FiilColors.GoldDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.connected && currentTab == FiilPlusTab.HOME) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(FiilColors.SurfaceDark)
                        .border(0.5.dp, FiilColors.GoldTrack, RoundedCornerShape(14.dp))
                        .clickable { onRefreshClick() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(text = "刷新", fontSize = 12.sp, color = FiilColors.Gold)
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (state.connected) FiilColors.SurfaceDark else FiilColors.Gold)
                    .border(
                        0.5.dp,
                        if (state.connected) FiilColors.Gold else Color.Transparent,
                        RoundedCornerShape(14.dp),
                    )
                    .clickable { onConnectClick() }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = if (state.connected) "蓝牙连接" else "连接耳机",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (state.connected) FiilColors.Gold else FiilColors.DarkOnGold,
                )
            }
        }
    }
}

@Composable
private fun FiilPlusBottomBar(
    currentTab: FiilPlusTab,
    liveRecording: Boolean,
    onSelect: (FiilPlusTab) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(FiilColors.Card)
            .navigationBarsPadding(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(FiilColors.CardBorder),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FiilPlusTab.entries.forEach { tab ->
                val active = tab == currentTab
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelect(tab) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = tab.glyph,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            tab == FiilPlusTab.VOICE && liveRecording -> FiilColors.Red
                            active -> FiilColors.Gold
                            else -> FiilColors.GoldDim.copy(alpha = 0.65f)
                        },
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tab.title,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) FiilColors.Gold else FiilColors.GoldDim.copy(alpha = 0.7f),
                    )
                }
            }
        }
    }
}

// ============================================================================
// Tab 0: 主页 (1:1 复刻 fragment_f48_home.xml)
// ============================================================================

@Composable
private fun FiilPlusHomeTab(
    state: F048DirectState,
    onConnectClick: () -> Unit,
    onOpenStyle: () -> Unit,
    onOpenSet: () -> Unit,
) {
    val scroll = rememberScrollState()
    val eqName = F048RecordingProtocol.EQ_MODES[state.eqState.mode] ?: "原声"
    val toneShort = when (state.toneVolume) {
        0 -> "提示音-高"
        1 -> "提示音-中"
        2 -> "提示音-低"
        3 -> "提示音-静"
        else -> "提示音-中"
    }

    fun estHours(pct: Int?): String = if (pct != null) {
        String.format(Locale.US, "约 %.1f 小时", pct * 0.10f)
    } else {
        "未读取"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ── Hero 主视觉区：左侧 FIIL GS Links 品牌字标，右侧官方耳机产品图 ──────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "FIIL",
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 4.sp,
                    color = FiilColors.Gold,
                )
                Text(
                    text = "GS Links",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = 1.5.sp,
                    color = FiilColors.Gold.copy(alpha = 0.9f),
                )
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(FiilColors.Card)
                        .border(0.5.dp, FiilColors.GoldTrack, RoundedCornerShape(10.dp))
                        .clickable { onConnectClick() }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (state.connected) {
                            "固件 v${state.firmware.ifBlank { "--" }} · 在线"
                        } else {
                            "点击连接耳机"
                        },
                        fontSize = 11.sp,
                        color = FiilColors.Gold,
                    )
                }
            }
            Image(
                painter = painterResource(id = R.drawable.fiil_earphones_gs_links),
                contentDescription = "FIIL GS Links",
                modifier = Modifier
                    .size(136.dp)
                    .clickable { onConnectClick() },
                contentScale = ContentScale.Fit,
            )
        }

        // ── 三环香槟金电量 + 双耳录音剩余空间大卡片 ─────────────────────────────
        FiilCard(contentPadding = 16.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                SuperCircleBatteryRing(
                    percent = state.batteryLeft,
                    symbol = "L",
                    title = "左耳机",
                    subtitle1 = estHours(state.batteryLeft),
                    subtitle2 = state.surplusLeftMin?.let { "录剩 ${it}m" } ?: "录剩 --",
                    modifier = Modifier.weight(1f),
                )
                SuperCircleBatteryRing(
                    percent = state.batteryRight,
                    symbol = "R",
                    title = "右耳机",
                    subtitle1 = estHours(state.batteryRight),
                    subtitle2 = state.surplusRightMin?.let { "录剩 ${it}m" } ?: "录剩 --",
                    modifier = Modifier.weight(1f),
                )
                SuperCircleBatteryRing(
                    percent = state.batteryCase,
                    symbol = "盒",
                    title = "充电盒",
                    subtitle1 = if (state.batteryCase != null) "电量正常" else "放回刷新",
                    subtitle2 = null,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = "ⓘ 取出耳机时更新充电盒电量 · 录音剩余空间按 16kbps Opus 估算",
                fontSize = 11.sp,
                color = FiilColors.Gold.copy(alpha = 0.72f),
            )
        }

        // ── 耳机状态快捷栏（复刻 v_function_bg 88dp 卡片）───────────────────────
        FiilCard(contentPadding = 14.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "耳机\n状态",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = FiilColors.Gold,
                    lineHeight = 19.sp,
                )
                Spacer(Modifier.width(14.dp))
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(48.dp)
                        .background(FiilColors.Gold.copy(alpha = 0.65f)),
                )
                Spacer(Modifier.width(10.dp))
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.SpaceAround,
                ) {
                    HomeStatusBadge(
                        glyph = "⇄",
                        label = "蓝牙畅连",
                        active = state.multipoint == true,
                        onClick = {
                            if (state.connected) {
                                DirectBleF048Manager.setMultipoint(state.multipoint != true)
                            } else onConnectClick()
                        },
                    )
                    HomeStatusBadge(
                        glyph = "MS",
                        label = "低延时模式",
                        active = (state.lowLatency ?: 0) != 0,
                        onClick = {
                            if (state.connected) {
                                DirectBleF048Manager.setLowLatency((state.lowLatency ?: 0) == 0)
                            } else onConnectClick()
                        },
                    )
                    HomeStatusBadge(
                        glyph = "♫",
                        label = eqName,
                        active = true,
                        onClick = onOpenStyle,
                    )
                    HomeStatusBadge(
                        glyph = "♪",
                        label = toneShort,
                        active = (state.toneVolume ?: 1) != 3,
                        onClick = onOpenSet,
                    )
                }
            }
        }

        // ── LDAC 高清解码卡片（复刻 v_la_bg）────────────────────────────────────
        FiilCard(contentPadding = 16.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .border(1.dp, FiilColors.Gold, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "LDAC",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black,
                            color = FiilColors.Gold,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Hi-Res Wireless 高清解码",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = FiilColors.Gold,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(FiilColors.SurfaceDark)
                        .border(0.5.dp, FiilColors.GoldTrack, RoundedCornerShape(10.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(text = "需原厂激活码", fontSize = 10.sp, color = FiilColors.GoldDim)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "LDAC 激活后可选择开启或关闭，耳机可能会重连。当前原厂签名服务器已停摆，未激活设备将自动使用 AAC/SBC 稳定连接。",
                fontSize = 11.sp,
                color = FiilColors.Gold.copy(alpha = 0.72f),
                lineHeight = 16.sp,
            )
        }
    }
}

@Composable
private fun HomeStatusBadge(
    glyph: String,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (active) FiilColors.Gold.copy(alpha = 0.18f) else FiilColors.SurfaceDark)
                .border(
                    1.dp,
                    if (active) FiilColors.Gold else FiilColors.GoldTrack,
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = glyph,
                fontSize = if (glyph.length > 1) 12.sp else 16.sp,
                fontWeight = FontWeight.Bold,
                color = if (active) FiilColors.Gold else FiilColors.GoldDim,
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = label,
            fontSize = 10.sp,
            color = if (active) FiilColors.Gold else FiilColors.GoldDim,
            maxLines = 1,
        )
    }
}

// ============================================================================
// Tab 1: 录音 & AI 转写 (1:1 复刻 fragment_f48_voice_recognition.xml)
// ============================================================================

@Composable
private fun FiilPlusVoiceTab(
    state: F048DirectState,
    onConnectClick: () -> Unit,
    onTranscribeFile: (File) -> Unit,
    onOpenInterpret: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onShowLastAiResult: (() -> Unit)?,
) {
    var searchQuery by remember { mutableStateOf("") }
    var filterTab by remember { mutableIntStateOf(0) } // 0=全部, 1=本机录音, 2=耳机内录
    var sortDesc by remember { mutableStateOf(true) }

    val pulse = rememberInfiniteTransition(label = "rec_pulse")
    val pulseScale by pulse.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(tween(750), RepeatMode.Reverse),
        label = "rec_scale",
    )

    val filteredLocal = remember(state.localRecordings, searchQuery, sortDesc) {
        state.localRecordings
            .filter { searchQuery.isBlank() || it.name.contains(searchQuery, ignoreCase = true) }
            .let { list -> if (sortDesc) list.sortedByDescending { it.lastModified() } else list.sortedBy { it.lastModified() } }
    }
    val filteredOnboard = remember(state.deviceFiles, searchQuery) {
        state.deviceFiles
            .filter { searchQuery.isBlank() || it.name.contains(searchQuery, ignoreCase = true) }
    }

    val showLocal = filterTab == 0 || filterTab == 1
    val showOnboard = filterTab == 0 || filterTab == 2
    val hasAnyItems = (showLocal && filteredLocal.isNotEmpty()) || (showOnboard && filteredOnboard.isNotEmpty())

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        // ── 主内容黑曜石大卡片 ──────────────────────────────────────────────────
        FiilCard(
            modifier = Modifier.weight(1f),
            contentPadding = 12.dp,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "录音分类文件",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = FiilColors.Gold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(FiilColors.Gold)
                            .clickable { onOpenInterpret() }
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "同声传译",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = FiilColors.DarkOnGold,
                        )
                    }
                    if (onShowLastAiResult != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(FiilColors.Gold.copy(alpha = 0.16f))
                                .border(0.5.dp, FiilColors.Gold, RoundedCornerShape(10.dp))
                                .clickable { onShowLastAiResult() }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(text = "上次摘要", fontSize = 11.sp, color = FiilColors.Gold)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(FiilColors.SurfaceDark)
                            .clickable { onOpenAiSettings() }
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(text = "AI/录音设置", fontSize = 11.sp, color = FiilColors.GoldDim)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            FiilGoldDivider()
            Spacer(Modifier.height(10.dp))

            // ── 搜索栏 + 刷新耳机内录 + 排序 ────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(FiilColors.SurfaceDeep)
                        .border(0.5.dp, FiilColors.GoldTrack, RoundedCornerShape(18.dp))
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "搜索录音文件名...",
                            fontSize = 12.sp,
                            color = FiilColors.TextMuted,
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(color = FiilColors.TextWhite, fontSize = 12.sp),
                        cursorBrush = SolidColor(FiilColors.Gold),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Box(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(FiilColors.SurfaceDark)
                        .border(0.5.dp, FiilColors.Gold, RoundedCornerShape(18.dp))
                        .clickable {
                            if (state.connected) {
                                DirectBleF048Manager.refreshDeviceFileList()
                            } else onConnectClick()
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "刷新耳机", fontSize = 12.sp, color = FiilColors.Gold)
                }
                Box(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(FiilColors.SurfaceDark)
                        .border(0.5.dp, FiilColors.GoldTrack, RoundedCornerShape(18.dp))
                        .clickable { sortDesc = !sortDesc }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (sortDesc) "最新↓" else "最早↑",
                        fontSize = 11.sp,
                        color = FiilColors.Gold,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // ── 分类标签栏 ──────────────────────────────────────────────────────
            FiilSegmentedPill(
                options = listOf(
                    "全部 (${filteredLocal.size + filteredOnboard.size})",
                    "本机录音 (${filteredLocal.size})",
                    "耳机内录 (${filteredOnboard.size})",
                ),
                selectedIndex = filterTab,
                onSelect = { filterTab = it },
            )

            // ── 实时录音/下载/拒绝状态提示条 ─────────────────────────────────────
            val hasRecMsg = state.recordingStatus.isNotBlank() && state.recordingStatus != "空闲"
            if (state.liveRecording || state.downloadProgress.isNotBlank() || hasRecMsg) {
                Spacer(Modifier.height(8.dp))
                val isError = state.recordingStatus.contains("拒绝") || state.recordingStatus.contains("失败")
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (state.liveRecording || isError) FiilColors.RedGlow else FiilColors.SurfaceDark)
                        .border(
                            0.5.dp,
                            if (state.liveRecording || isError) FiilColors.Red else FiilColors.Gold,
                            RoundedCornerShape(6.dp),
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = when {
                            state.liveRecording -> "● 正在蓝牙实时录音 · ${state.recordingStatus}"
                            hasRecMsg && (isError || state.downloadProgress.isBlank()) -> state.recordingStatus
                            else -> "↓ ${state.downloadProgress}"
                        },
                        fontSize = 12.sp,
                        color = if (state.liveRecording || isError) FiilColors.TextWhite else FiilColors.Gold,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // ── 文件列表 或 原版空状态引导 ───────────────────────────────────────
            if (!hasAnyItems) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(FiilColors.SurfaceDark)
                            .border(1.5.dp, FiilColors.GoldTrack, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "●", fontSize = 22.sp, color = FiilColors.GoldDim)
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(text = "没有任何录音文件", fontSize = 14.sp, color = FiilColors.TextWhite)
                    Spacer(Modifier.height(28.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        VoiceEmptyGuideItem(dotColor = FiilColors.Red, title = "蓝牙实时录音\n点1下红点")
                        VoiceEmptyGuideItem(dotColor = FiilColors.Gold, title = "AI 转写摘要\n点列表AI键")
                        VoiceEmptyGuideItem(dotColor = FiilColors.GoldDim, title = "耳机独立内录\n按2秒后刷新")
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    if (showOnboard) {
                        items(filteredOnboard, key = { "ear_${it.earChannel}_${it.name}" }) { f ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(FiilColors.SurfaceDark)
                                    .border(0.5.dp, FiilColors.GoldTrack, RoundedCornerShape(8.dp))
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(FiilColors.Gold.copy(alpha = 0.2f))
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        ) {
                                            Text(text = f.earLabel, fontSize = 10.sp, color = FiilColors.Gold)
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = f.name,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = FiilColors.TextWhite,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = String.format(Locale.US, "约 %.1f 秒 · %.1f KB · 耳机内录", f.estimatedSeconds, f.fileSize / 1024.0),
                                        fontSize = 11.sp,
                                        color = FiilColors.TextMuted,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(FiilColors.Gold)
                                        .clickable { DirectBleF048Manager.downloadDeviceFile(f) }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = "下载",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = FiilColors.DarkOnGold,
                                    )
                                }
                            }
                        }
                    }

                    if (showLocal) {
                        items(filteredLocal, key = { "loc_${it.absolutePath}" }) { file ->
                            val isPlaying = state.playingFileName == file.name
                            val timeStr = remember(file.lastModified()) {
                                SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(file.lastModified()))
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(FiilColors.SurfaceDark)
                                    .border(
                                        0.5.dp,
                                        if (isPlaying) FiilColors.Gold else FiilColors.CardBorder,
                                        RoundedCornerShape(8.dp),
                                    )
                                    .padding(12.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = file.name,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (isPlaying) FiilColors.Gold else FiilColors.TextWhite,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            text = String.format(Locale.US, "%s · %.1f KB · OGG Opus", timeStr, file.length() / 1024.0),
                                            fontSize = 11.sp,
                                            color = FiilColors.TextMuted,
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(if (isPlaying) FiilColors.Gold else FiilColors.Card)
                                                .border(0.5.dp, FiilColors.Gold, RoundedCornerShape(14.dp))
                                                .clickable { DirectBleF048Manager.togglePlayFile(file) }
                                                .padding(horizontal = 10.dp, vertical = 5.dp),
                                        ) {
                                            Text(
                                                text = if (isPlaying) "■ 停止" else "▶ 播放",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isPlaying) FiilColors.DarkOnGold else FiilColors.Gold,
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(FiilColors.Gold)
                                                .clickable { onTranscribeFile(file) }
                                                .padding(horizontal = 10.dp, vertical = 5.dp),
                                        ) {
                                            Text(
                                                text = "AI 摘要",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = FiilColors.DarkOnGold,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // ── 底部居中 60dp 原版绯红录音大按钮（ivStartRecording）───────────────────
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (state.liveRecording) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .scale(pulseScale)
                        .clip(CircleShape)
                        .background(FiilColors.RedGlow),
                )
            }
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(FiilColors.Card)
                    .border(2.5.dp, if (state.liveRecording) FiilColors.Red else FiilColors.Gold, CircleShape)
                    .clickable {
                        if (!state.connected) {
                            onConnectClick()
                        } else if (state.liveRecording) {
                            DirectBleF048Manager.stopLiveRecord()
                        } else {
                            DirectBleF048Manager.startLiveRecord()
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (state.liveRecording) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(FiilColors.Red),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(FiilColors.Red),
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceEmptyGuideItem(dotColor: Color, title: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(dotColor.copy(alpha = 0.22f))
                .border(1.5.dp, dotColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            fontSize = 11.sp,
            color = FiilColors.TextWhite.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
            lineHeight = 15.sp,
        )
    }
}

// ============================================================================
// Tab 2: 音效 (1:1 复刻 fragment_f48_style.xml)
// ============================================================================

@Composable
private fun FiilPlusStyleTab(state: F048DirectState) {
    val scroll = rememberScrollState()
    // 0=官方音效(低音/原声/高音), 1=预设音效(3..14), 2=自定义EQ(15)
    var subTab by remember(state.eqState.mode) {
        mutableIntStateOf(
            when (state.eqState.mode) {
                0, 1, 2 -> 0
                15 -> 2
                else -> 1
            },
        )
    }
    val customBands = remember { mutableStateListOf(0, 0, 0, 0, 0) }
    LaunchedEffect(state.eqState) {
        if (state.eqState.bands.size == 5) {
            for (i in 0 until 5) customBands[i] = state.eqState.bands[i]
        }
    }

    val officialCurve = when (state.eqState.mode) {
        1 -> listOf(4, 2, 0, 0, 0) // 低音
        2 -> listOf(0, 0, 0, 2, 4) // 高音
        else -> listOf(0, 0, 0, 0, 0) // 原声
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ── 自定义EQ音效主卡片 ──────────────────────────────────────────────────
        FiilCard(contentPadding = 16.dp) {
            Text(
                text = "自定义EQ音效",
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = FiilColors.Gold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "您可以在官方音效、预设音效和自定义EQ中设置喜欢的听感。",
                fontSize = 11.sp,
                color = FiilColors.Gold.copy(alpha = 0.78f),
            )
            Spacer(Modifier.height(10.dp))
            FiilGoldDivider()
            Spacer(Modifier.height(12.dp))

            FiilSegmentedPill(
                options = listOf("官方音效", "预设音效", "自定义EQ"),
                selectedIndex = subTab,
                onSelect = { subTab = it },
            )

            Spacer(Modifier.height(14.dp))

            when (subTab) {
                0 -> {
                    // 官方音效：曲线 + 金色轨道 3 节点（低音 / 原声 / 高音）
                    EqFrequencyCurveCanvas(bands = officialCurve)
                    Spacer(Modifier.height(18.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(FiilColors.Gold.copy(alpha = 0.6f)),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            listOf(1 to "低音", 0 to "原声", 2 to "高音").forEach { (modeId, _) ->
                                val selected = state.eqState.mode == modeId
                                Box(
                                    modifier = Modifier
                                        .size(if (selected) 16.dp else 11.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) FiilColors.GoldBright else FiilColors.GoldDim)
                                        .border(
                                            if (selected) 2.dp else 0.dp,
                                            FiilColors.Card,
                                            CircleShape,
                                        )
                                        .clickable(enabled = state.connected) {
                                            DirectBleF048Manager.setEq(
                                                F048RecordingProtocol.F048EqState(mode = modeId, bands = listOf(0, 0, 0, 0, 0)),
                                            )
                                        },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    FiilSegmentedPill(
                        options = listOf("低音", "原声", "高音"),
                        selectedIndex = when (state.eqState.mode) {
                            1 -> 0
                            2 -> 2
                            else -> 1
                        },
                        onSelect = { idx ->
                            if (state.connected) {
                                val targetMode = when (idx) {
                                    0 -> 1
                                    2 -> 2
                                    else -> 0
                                }
                                DirectBleF048Manager.setEq(
                                    F048RecordingProtocol.F048EqState(mode = targetMode, bands = listOf(0, 0, 0, 0, 0)),
                                )
                            }
                        },
                    )
                }

                1 -> {
                    // 预设音效：12 种官方预设 3 列网格
                    val presets = F048RecordingProtocol.EQ_MODES.entries.filter { it.key in 3..14 }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        presets.chunked(3).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowItems.forEach { (modeId, name) ->
                                    val selected = state.eqState.mode == modeId
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(42.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (selected) FiilColors.Gold else FiilColors.SurfaceDark)
                                            .border(
                                                0.5.dp,
                                                if (selected) FiilColors.Gold else FiilColors.GoldTrack,
                                                RoundedCornerShape(8.dp),
                                            )
                                            .clickable(enabled = state.connected) {
                                                DirectBleF048Manager.setEq(
                                                    F048RecordingProtocol.F048EqState(mode = modeId, bands = listOf(0, 0, 0, 0, 0)),
                                                )
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = name,
                                            fontSize = 13.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                            color = if (selected) FiilColors.DarkOnGold else FiilColors.Gold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> {
                    // 自定义EQ：实时曲线 + 5 段频点步进条
                    EqFrequencyCurveCanvas(bands = customBands.toList())
                    Spacer(Modifier.height(10.dp))
                    F048RecordingProtocol.EQ_BANDS.forEachIndexed { idx, bandName ->
                        val v = customBands[idx]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = bandName,
                                fontSize = 12.sp,
                                color = FiilColors.Gold,
                                modifier = Modifier.width(48.dp),
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(FiilColors.SurfaceDark)
                                        .border(0.5.dp, FiilColors.GoldTrack, CircleShape)
                                        .clickable { if (v > -6) customBands[idx] = v - 1 },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(text = "−", fontSize = 16.sp, color = FiilColors.Gold)
                                }
                                Text(
                                    text = "${if (v > 0) "+" else ""}$v dB",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = FiilColors.TextWhite,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.width(54.dp),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(FiilColors.SurfaceDark)
                                        .border(0.5.dp, FiilColors.GoldTrack, CircleShape)
                                        .clickable { if (v < 6) customBands[idx] = v + 1 },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(text = "+", fontSize = 16.sp, color = FiilColors.Gold)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (state.connected) FiilColors.Gold else FiilColors.GoldTrack)
                            .clickable(enabled = state.connected) {
                                DirectBleF048Manager.setEq(
                                    F048RecordingProtocol.F048EqState(mode = 15, bands = customBands.toList()),
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "保存并应用自定义 EQ",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = FiilColors.DarkOnGold,
                        )
                    }
                }
            }
        }

        // ── 播放操控卡片（复刻 layout_play_control）──────────────────────────────
        FiilCard(contentPadding = 16.dp) {
            Text(
                text = "播放操控",
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = FiilColors.Gold,
            )
            Spacer(Modifier.height(10.dp))
            FiilGoldDivider()
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MediaIconBtn("−", "音量-", state.connected) { DirectBleF048Manager.sendMedia("vol_down") }
                MediaIconBtn("⏮", "上一曲", state.connected) { DirectBleF048Manager.sendMedia("prev") }
                MediaIconBtn("⏯", "播放/暂停", state.connected, primary = true) { DirectBleF048Manager.sendMedia("play_pause") }
                MediaIconBtn("⏭", "下一曲", state.connected) { DirectBleF048Manager.sendMedia("next") }
                MediaIconBtn("+", "音量+", state.connected) { DirectBleF048Manager.sendMedia("vol_up") }
            }
        }
    }
}

@Composable
private fun MediaIconBtn(
    glyph: String,
    label: String,
    enabled: Boolean,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(if (primary) 48.dp else 40.dp)
                .clip(CircleShape)
                .background(if (primary) FiilColors.Gold else FiilColors.SurfaceDark)
                .border(0.5.dp, FiilColors.Gold, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = glyph,
                fontSize = if (primary) 20.sp else 16.sp,
                color = if (primary) FiilColors.DarkOnGold else FiilColors.Gold,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(text = label, fontSize = 10.sp, color = FiilColors.GoldDim)
    }
}

// ============================================================================
// Tab 3: 设置 (1:1 复刻 fragment_f48_set.xml + AI 录音与模型配置)
// ============================================================================

@Composable
private fun FiilPlusSetTab(
    state: F048DirectState,
    aiConfig: AiTranscribeClient.Config,
    onSaveAiConfig: (AiTranscribeClient.Config) -> Unit,
    onSwitchToMiuixMode: (() -> Unit)?,
) {
    val scroll = rememberScrollState()
    var earTab by remember { mutableIntStateOf(0) } // 0=左耳按键, 1=右耳按键
    var editingKeySlot by remember { mutableStateOf<F048RecordingProtocol.KeySlot?>(null) }
    var showTonePicker by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }

    // AI 模型本地表单状态（按供应商分别保留配置）
    var provider by remember(aiConfig) { mutableStateOf(aiConfig.provider) }
    var geminiApiKey by remember(aiConfig) { mutableStateOf(aiConfig.geminiApiKey) }
    var geminiModel by remember(aiConfig) { mutableStateOf(aiConfig.geminiModel) }
    var geminiBaseUrl by remember(aiConfig) { mutableStateOf(aiConfig.geminiBaseUrl) }
    var openaiApiKey by remember(aiConfig) { mutableStateOf(aiConfig.openaiApiKey) }
    var openaiModel by remember(aiConfig) { mutableStateOf(aiConfig.openaiModel) }
    var openaiBaseUrl by remember(aiConfig) { mutableStateOf(aiConfig.openaiBaseUrl) }
    var whisperApiKey by remember(aiConfig) { mutableStateOf(aiConfig.whisperApiKey) }
    var whisperBaseUrl by remember(aiConfig) { mutableStateOf(aiConfig.whisperBaseUrl) }
    var whisperAsrModel by remember(aiConfig) { mutableStateOf(aiConfig.whisperAsrModel) }
    var whisperLlmModel by remember(aiConfig) { mutableStateOf(aiConfig.whisperLlmModel) }
    var proxyUrl by remember(aiConfig) { mutableStateOf(aiConfig.proxyUrl) }
    var prompt by remember(aiConfig) { mutableStateOf(aiConfig.prompt) }
    var showKey by remember { mutableStateOf(false) }

    val leftSlots = F048RecordingProtocol.KEY_SLOTS.filter { it.keyIndex in listOf(1, 3, 5) }
    val rightSlots = F048RecordingProtocol.KEY_SLOTS.filter { it.keyIndex in listOf(2, 4, 6) }
    val activeSlots = if (earTab == 0) leftSlots else rightSlots

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ── Card 1: 自定义按键操作（复刻 layout_custome_keys）─────────────────────
        FiilCard(contentPadding = 16.dp) {
            Text(
                text = "自定义按键操作",
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = FiilColors.Gold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "您可以分别自定义左右耳单击、双击、三击对应的操作。",
                fontSize = 11.sp,
                color = FiilColors.Gold.copy(alpha = 0.78f),
            )
            Spacer(Modifier.height(10.dp))
            FiilGoldDivider()
            Spacer(Modifier.height(12.dp))

            FiilSegmentedPill(
                options = listOf("左耳按键", "右耳按键"),
                selectedIndex = earTab,
                onSelect = { earTab = it },
            )
            Spacer(Modifier.height(10.dp))

            activeSlots.forEachIndexed { index, slot ->
                val gestureName = when (slot.keyIndex) {
                    1, 2 -> "点1下"
                    3, 4 -> "点2下"
                    else -> "点3下"
                }
                val actionId = state.touchKeys[slot.keyIndex] ?: 0
                val actionName = F048RecordingProtocol.KEY_ACTIONS[actionId] ?: "动作#$actionId"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = state.connected) { editingKeySlot = slot }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = gestureName,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = FiilColors.Gold,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(text = actionName, fontSize = 13.sp, color = FiilColors.TextWhite)
                        Spacer(Modifier.width(8.dp))
                        Text(text = "›", fontSize = 16.sp, color = FiilColors.Gold)
                    }
                }
                if (index < activeSlots.lastIndex) {
                    FiilGoldDivider(alpha = 0.35f)
                }
            }
        }

        // ── Card 2: 蓝牙畅连 ────────────────────────────────────────────────────
        FiilCard(contentPadding = 16.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(text = "蓝牙畅连", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = FiilColors.Gold)
                FiilGoldSwitch(
                    checked = state.multipoint == true,
                    enabled = state.connected,
                    onCheckedChange = { DirectBleF048Manager.setMultipoint(it) },
                )
            }
            Spacer(Modifier.height(8.dp))
            FiilGoldDivider()
            Spacer(Modifier.height(8.dp))
            Text(
                text = "FIIL GS Links 耳机支持同时连接 2 个蓝牙设备；但与 LDAC 及 AI 录音功能无法同时启用。",
                fontSize = 11.sp,
                color = FiilColors.Gold.copy(alpha = 0.78f),
                lineHeight = 16.sp,
            )
        }

        // ── Card 3: 低延时模式 ──────────────────────────────────────────────────
        FiilCard(contentPadding = 16.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(text = "低延时模式", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = FiilColors.Gold)
                FiilGoldSwitch(
                    checked = (state.lowLatency ?: 0) != 0,
                    enabled = state.connected,
                    onCheckedChange = { DirectBleF048Manager.setLowLatency(it) },
                )
            }
            Spacer(Modifier.height(8.dp))
            FiilGoldDivider()
            Spacer(Modifier.height(8.dp))
            Text(
                text = "开启后 FIIL GS Links 耳机将启用低延时游戏模式，但可能降低音质或易受干扰。",
                fontSize = 11.sp,
                color = FiilColors.Gold.copy(alpha = 0.78f),
                lineHeight = 16.sp,
            )
        }

        // ── Card 4: 语音和提示音 ────────────────────────────────────────────────
        FiilCard(contentPadding = 16.dp) {
            Text(text = "语音和提示音", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = FiilColors.Gold)
            Spacer(Modifier.height(8.dp))
            FiilGoldDivider()
            Spacer(Modifier.height(10.dp))
            val toneLabel = when (state.toneVolume) {
                0 -> "音量高"
                1 -> "音量中"
                2 -> "音量低"
                3 -> "静音"
                else -> "未读取"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = state.connected) { showTonePicker = true }
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "语音提示音量", fontSize = 13.sp, color = FiilColors.Gold)
                Text(text = "$toneLabel  ›", fontSize = 13.sp, color = FiilColors.TextWhite)
            }
        }

        // ── Card 5: AI 录音硬件设置 ─────────────────────────────────────────────
        FiilCard(contentPadding = 16.dp) {
            Text(text = "AI 录音设置", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = FiilColors.Gold)
            Spacer(Modifier.height(8.dp))
            FiilGoldDivider()
            Spacer(Modifier.height(12.dp))
            Text(text = "录音存储模式", fontSize = 12.sp, color = FiilColors.Gold)
            Spacer(Modifier.height(6.dp))
            FiilSegmentedPill(
                options = listOf("自动选择", "耳机存储", "手机存储"),
                selectedIndex = (state.storageMode ?: 0).coerceIn(0, 2),
                onSelect = { if (state.connected) DirectBleF048Manager.setStorageMode(it) },
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "录音指示灯", fontSize = 13.sp, color = FiilColors.Gold)
                FiilGoldSwitch(
                    checked = state.pilotLamp == true,
                    enabled = state.connected,
                    onCheckedChange = { DirectBleF048Manager.setPilotLamp(it) },
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "通话自动录音", fontSize = 13.sp, color = FiilColors.Gold)
                FiilGoldSwitch(
                    checked = state.callAutoRecord == true,
                    enabled = state.connected,
                    onCheckedChange = { DirectBleF048Manager.setCallAutoRecord(it) },
                )
            }
        }

        // ── Card 6: AI 转写与摘要模型配置（替代停摆的 FIIL 云端）──────────────────
        FiilCard(contentPadding = 16.dp) {
            Text(text = "AI 转写与摘要模型配置", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = FiilColors.Gold)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "替代原厂云端：支持 Google Gemini、OpenAI 多模态及 Whisper+LLM（配置仅保存在本机）。",
                fontSize = 11.sp,
                color = FiilColors.Gold.copy(alpha = 0.78f),
            )
            Spacer(Modifier.height(10.dp))
            FiilGoldDivider()
            Spacer(Modifier.height(12.dp))

            val providerIdx = when (provider) {
                AiTranscribeClient.PROVIDER_OPENAI_AUDIO -> 1
                AiTranscribeClient.PROVIDER_OPENAI_WHISPER -> 2
                else -> 0
            }
            FiilSegmentedPill(
                options = listOf("Gemini", "OpenAI多模态", "Whisper+LLM"),
                selectedIndex = providerIdx,
                onSelect = { idx ->
                    provider = when (idx) {
                        1 -> AiTranscribeClient.PROVIDER_OPENAI_AUDIO
                        2 -> AiTranscribeClient.PROVIDER_OPENAI_WHISPER
                        else -> AiTranscribeClient.PROVIDER_GEMINI
                    }
                },
            )
            Spacer(Modifier.height(10.dp))

            when (provider) {
                AiTranscribeClient.PROVIDER_GEMINI -> {
                    FiilDarkInput(
                        label = "Gemini API Key",
                        value = geminiApiKey,
                        onValueChange = { geminiApiKey = it },
                        placeholder = "AIza...",
                        isPassword = !showKey,
                        trailingText = if (showKey) "隐藏" else "显示",
                        onTrailingClick = { showKey = !showKey },
                    )
                    Spacer(Modifier.height(8.dp))
                    FiilDarkInput(
                        label = "Gemini 模型",
                        value = geminiModel,
                        onValueChange = { geminiModel = it },
                        placeholder = "gemini-2.5-flash",
                    )
                    Spacer(Modifier.height(8.dp))
                    FiilDarkInput(
                        label = "Base URL（可选反代）",
                        value = geminiBaseUrl,
                        onValueChange = { geminiBaseUrl = it },
                        placeholder = "https://generativelanguage.googleapis.com",
                    )
                }
                AiTranscribeClient.PROVIDER_OPENAI_AUDIO -> {
                    FiilDarkInput(
                        label = "API Key",
                        value = openaiApiKey,
                        onValueChange = { openaiApiKey = it },
                        placeholder = "sk-...",
                        isPassword = !showKey,
                        trailingText = if (showKey) "隐藏" else "显示",
                        onTrailingClick = { showKey = !showKey },
                    )
                    Spacer(Modifier.height(8.dp))
                    FiilDarkInput(
                        label = "多模态音频模型",
                        value = openaiModel,
                        onValueChange = { openaiModel = it },
                        placeholder = "gpt-4o-audio-preview",
                    )
                    Spacer(Modifier.height(8.dp))
                    FiilDarkInput(
                        label = "Base URL",
                        value = openaiBaseUrl,
                        onValueChange = { openaiBaseUrl = it },
                        placeholder = "https://api.openai.com/v1",
                    )
                }
                else -> {
                    FiilDarkInput(
                        label = "API Key（OpenAI / Groq / 中转站）",
                        value = whisperApiKey,
                        onValueChange = { whisperApiKey = it },
                        placeholder = "sk-... / gsk_...",
                        isPassword = !showKey,
                        trailingText = if (showKey) "隐藏" else "显示",
                        onTrailingClick = { showKey = !showKey },
                    )
                    Spacer(Modifier.height(8.dp))
                    FiilDarkInput(
                        label = "Base URL",
                        value = whisperBaseUrl,
                        onValueChange = { whisperBaseUrl = it },
                        placeholder = "https://api.openai.com/v1",
                    )
                    Spacer(Modifier.height(8.dp))
                    FiilDarkInput(
                        label = "Whisper 转写模型",
                        value = whisperAsrModel,
                        onValueChange = { whisperAsrModel = it },
                        placeholder = "whisper-1 / whisper-large-v3-turbo",
                    )
                    Spacer(Modifier.height(8.dp))
                    FiilDarkInput(
                        label = "摘要 LLM 模型",
                        value = whisperLlmModel,
                        onValueChange = { whisperLlmModel = it },
                        placeholder = "gpt-4o-mini / deepseek-chat",
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            FiilDarkInput(
                label = "HTTP 代理（可选）",
                value = proxyUrl,
                onValueChange = { proxyUrl = it },
                placeholder = "如 http://127.0.0.1:7890",
            )
            Spacer(Modifier.height(8.dp))
            FiilDarkInput(
                label = "转写与摘要提示词 (Prompt)",
                value = prompt,
                onValueChange = { prompt = it },
                placeholder = "输出逐字稿与会议摘要...",
                singleLine = false,
            )
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clip(RoundedCornerShape(19.dp))
                    .background(FiilColors.Gold)
                    .clickable {
                        onSaveAiConfig(
                            aiConfig.copy(
                                provider = provider,
                                geminiApiKey = geminiApiKey.trim(),
                                geminiModel = geminiModel.trim().ifBlank { "gemini-2.5-flash" },
                                geminiBaseUrl = geminiBaseUrl.trim().ifBlank { "https://generativelanguage.googleapis.com" },
                                openaiApiKey = openaiApiKey.trim(),
                                openaiModel = openaiModel.trim().ifBlank { "gpt-4o-audio-preview" },
                                openaiBaseUrl = openaiBaseUrl.trim().ifBlank { "https://api.openai.com/v1" },
                                whisperApiKey = whisperApiKey.trim(),
                                whisperBaseUrl = whisperBaseUrl.trim().ifBlank { "https://api.openai.com/v1" },
                                whisperAsrModel = whisperAsrModel.trim().ifBlank { "whisper-1" },
                                whisperLlmModel = whisperLlmModel.trim().ifBlank { "gpt-4o-mini" },
                                proxyUrl = proxyUrl.trim(),
                                prompt = prompt.trim().ifBlank { AiTranscribeClient.DEFAULT_PROMPT },
                            ),
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "保存 AI 模型配置", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = FiilColors.DarkOnGold)
            }
        }

        // ── Card 7: 更多设置 ────────────────────────────────────────────────────
        FiilCard(contentPadding = 16.dp) {
            Text(text = "更多设置", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = FiilColors.Gold)
            Spacer(Modifier.height(8.dp))
            FiilGoldDivider()
            Spacer(Modifier.height(10.dp))
            Text(
                text = "固件版本：${state.firmware.ifBlank { "未读取" }} · 地址：${state.address.ifBlank { "未连接" }}",
                fontSize = 12.sp,
                color = FiilColors.Gold.copy(alpha = 0.85f),
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(FiilColors.SurfaceDark)
                        .border(0.5.dp, FiilColors.GoldTrack, RoundedCornerShape(8.dp))
                        .clickable { showLogs = !showLogs },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = if (showLogs) "收起 BLE 日志" else "查看 BLE 日志", fontSize = 12.sp, color = FiilColors.Gold)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(FiilColors.SurfaceDark)
                        .border(0.5.dp, FiilColors.Red.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        .clickable(enabled = state.connected) { DirectBleF048Manager.factoryReset() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "恢复出厂设置", fontSize = 12.sp, color = FiilColors.Red)
                }
            }

            if (onSwitchToMiuixMode != null) {
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(FiilColors.SurfaceDark)
                        .clickable { onSwitchToMiuixMode() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "切换到 FiilPods MIUIX 经典视图", fontSize = 11.sp, color = FiilColors.TextMuted)
                }
            }

            if (showLogs) {
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(FiilColors.SurfaceDeep)
                        .padding(8.dp),
                ) {
                    Text(
                        text = state.logs.takeLast(20).joinToString("\n").ifBlank { "暂无日志" },
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = FiilColors.TextMuted,
                        lineHeight = 14.sp,
                    )
                }
            }
        }
    }

    // ── 触控按键动作选择弹窗 ────────────────────────────────────────────────────
    editingKeySlot?.let { slot ->
        Dialog(onDismissRequest = { editingKeySlot = null }) {
            FiilCard(contentPadding = 16.dp) {
                Text(text = "选择「${slot.label}」功能", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FiilColors.Gold)
                Spacer(Modifier.height(8.dp))
                FiilGoldDivider()
                Spacer(Modifier.height(8.dp))
                F048RecordingProtocol.KEY_ACTIONS.forEach { (actId, actName) ->
                    val current = (state.touchKeys[slot.keyIndex] ?: 0) == actId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (current) FiilColors.Gold.copy(alpha = 0.16f) else Color.Transparent)
                            .clickable {
                                DirectBleF048Manager.setTouchKey(slot.keyIndex, actId)
                                editingKeySlot = null
                            }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(text = actName, fontSize = 14.sp, color = if (current) FiilColors.Gold else FiilColors.TextWhite)
                        if (current) Text(text = "✓", fontSize = 14.sp, color = FiilColors.Gold)
                    }
                }
            }
        }
    }

    // ── 语音提示音量选择弹窗 ────────────────────────────────────────────────────
    if (showTonePicker) {
        Dialog(onDismissRequest = { showTonePicker = false }) {
            FiilCard(contentPadding = 16.dp) {
                Text(text = "选择语音提示音量", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FiilColors.Gold)
                Spacer(Modifier.height(8.dp))
                FiilGoldDivider()
                Spacer(Modifier.height(8.dp))
                listOf(0 to "音量高", 1 to "音量中", 2 to "音量低", 3 to "静音").forEach { (lvl, label) ->
                    val current = state.toneVolume == lvl
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (current) FiilColors.Gold.copy(alpha = 0.16f) else Color.Transparent)
                            .clickable {
                                DirectBleF048Manager.setToneVolume(lvl)
                                showTonePicker = false
                            }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(text = label, fontSize = 14.sp, color = if (current) FiilColors.Gold else FiilColors.TextWhite)
                        if (current) Text(text = "✓", fontSize = 14.sp, color = FiilColors.Gold)
                    }
                }
            }
        }
    }
}

// ============================================================================
// Dialogs & Dark Input
// ============================================================================

@Composable
private fun FiilDarkInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    isPassword: Boolean = false,
    singleLine: Boolean = true,
    trailingText: String? = null,
    onTrailingClick: (() -> Unit)? = null,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(text = label, fontSize = 11.sp, color = FiilColors.GoldDim)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(FiilColors.SurfaceDeep)
                .border(0.5.dp, FiilColors.GoldTrack, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.weight(1f)) {
                if (value.isEmpty()) {
                    Text(text = placeholder, fontSize = 12.sp, color = FiilColors.TextMuted)
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = singleLine,
                    visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                    textStyle = TextStyle(color = FiilColors.TextWhite, fontSize = 12.sp),
                    cursorBrush = SolidColor(FiilColors.Gold),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (trailingText != null && onTrailingClick != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = trailingText,
                    fontSize = 11.sp,
                    color = FiilColors.Gold,
                    modifier = Modifier.clickable { onTrailingClick() },
                )
            }
        }
    }
}

@Composable
private fun BleConnectDialog(
    state: F048DirectState,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var addrInput by remember(state.address) { mutableStateOf(state.address) }
    var showManualInput by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var permDenied by remember { mutableStateOf(DirectBleF048Manager.missingBlePermissions(context).isNotEmpty()) }

    val blePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val allGranted = DirectBleF048Manager.missingBlePermissions(context).isEmpty() ||
            results.values.all { it }
        permDenied = !allGranted
        if (allGranted) {
            pendingAction?.invoke()
            pendingAction = null
        } else {
            Toast.makeText(context, "未授予「附近设备」蓝牙权限，请点击下方按钮前往系统设置开启", Toast.LENGTH_LONG).show()
        }
    }

    fun ensureBlePermThen(action: () -> Unit) {
        val missing = DirectBleF048Manager.missingBlePermissions(context)
        if (missing.isEmpty()) {
            permDenied = false
            action()
        } else {
            pendingAction = action
            blePermLauncher.launch(missing)
        }
    }

    // 打开弹窗时若已有权限且未连接，自动刷新手机已配对的 FIIL 耳机并开始扫描
    LaunchedEffect(Unit) {
        if (DirectBleF048Manager.missingBlePermissions(context).isEmpty() && !state.connected && !state.scanning) {
            DirectBleF048Manager.startScan(context)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        FiilCard(contentPadding = 16.dp) {
            Text(text = "选择 FIIL 耳机", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = FiilColors.Gold)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "会自动发现手机已配对及附近的 FIIL 耳机，点一下即可连接（无需手动输地址）。",
                fontSize = 11.sp,
                color = FiilColors.GoldDim,
            )
            if (permDenied) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(FiilColors.RedGlow)
                        .border(0.5.dp, FiilColors.Red, RoundedCornerShape(8.dp))
                        .clickable {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", context.packageName, null),
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "尚未授予「附近设备」权限，点此去系统设置开启 ›",
                        fontSize = 11.sp,
                        color = FiilColors.TextWhite,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            FiilGoldDivider()
            Spacer(Modifier.height(10.dp))

            // ── 已配对与附近发现的耳机列表（首选友好交互）────────────────────────
            val fiilDevices = state.scannedDevices.filter { it.isFiil }
            val displayList = if (fiilDevices.isNotEmpty()) fiilDevices else state.scannedDevices.take(5)

            if (displayList.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(FiilColors.SurfaceDark)
                        .padding(14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (state.scanning) {
                            "正在搜索已配对与附近的 FIIL 耳机…"
                        } else {
                            "暂未发现 FIIL 耳机\n请确认耳机已开盖或已在手机蓝牙中配对，再点「重新搜索」"
                        },
                        fontSize = 12.sp,
                        color = FiilColors.TextMuted,
                        textAlign = TextAlign.Center,
                        lineHeight = 18.sp,
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    displayList.take(5).forEach { dev ->
                        val isCurrent = state.connected && state.address.equals(dev.address, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isCurrent) FiilColors.Gold.copy(alpha = 0.16f) else FiilColors.SurfaceDark)
                                .border(
                                    0.8.dp,
                                    if (dev.isFiil || isCurrent) FiilColors.Gold else FiilColors.CardBorder,
                                    RoundedCornerShape(10.dp),
                                )
                                .clickable {
                                    addrInput = dev.address
                                    ensureBlePermThen {
                                        DirectBleF048Manager.connect(context, dev.address)
                                        onDismiss()
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = dev.name.ifBlank { "FIIL 耳机" },
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (dev.isFiil) FiilColors.Gold else FiilColors.TextWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = if (isCurrent) "当前已连接" else "点击一键直连",
                                    fontSize = 11.sp,
                                    color = if (isCurrent) FiilColors.Green else FiilColors.TextMuted,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isCurrent) FiilColors.SurfaceDark else FiilColors.Gold)
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = if (isCurrent) "已连接" else "连接",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isCurrent) FiilColors.Gold else FiilColors.DarkOnGold,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(FiilColors.SurfaceDark)
                        .border(0.5.dp, FiilColors.Gold, RoundedCornerShape(19.dp))
                        .clickable {
                            if (state.scanning) {
                                DirectBleF048Manager.stopScan(context)
                            } else {
                                ensureBlePermThen { DirectBleF048Manager.startScan(context) }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (state.scanning) "停止搜索" else "重新搜索",
                        fontSize = 13.sp,
                        color = FiilColors.Gold,
                    )
                }
                if (state.connected) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(19.dp))
                            .background(FiilColors.Red)
                            .clickable {
                                DirectBleF048Manager.disconnect()
                                onDismiss()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "断开连接", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = FiilColors.TextWhite)
                    }
                }
            }

            // ── 折叠式高级选项：手动输入地址（默认隐藏，避免干扰普通用户）────────────
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (showManualInput) "收起手动输入 ▴" else "高级：手动输入 BLE 地址 ▾",
                fontSize = 11.sp,
                color = FiilColors.GoldDim,
                modifier = Modifier.clickable { showManualInput = !showManualInput },
            )
            if (showManualInput) {
                Spacer(Modifier.height(8.dp))
                FiilDarkInput(
                    label = "BLE 地址（支持 FF: 或 B0: 前缀）",
                    value = addrInput,
                    onValueChange = { addrInput = it },
                    placeholder = "如 FF:F1:A3:xx:xx:xx",
                )
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(FiilColors.Gold)
                        .clickable {
                            if (addrInput.isNotBlank()) {
                                ensureBlePermThen {
                                    DirectBleF048Manager.connect(context, addrInput)
                                    onDismiss()
                                }
                            } else {
                                Toast.makeText(context, "请输入有效地址", Toast.LENGTH_SHORT).show()
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "按地址直连", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = FiilColors.DarkOnGold)
                }
            }
        }
    }
}

@Composable
private fun AiResultDialog(
    fileName: String,
    busy: Boolean,
    status: String,
    resultText: String,
    onCopy: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        FiilCard(contentPadding = 16.dp) {
            Text(text = "AI 录音转写与会议摘要", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = FiilColors.Gold)
            Spacer(Modifier.height(3.dp))
            Text(text = fileName, fontSize = 11.sp, color = FiilColors.GoldDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            FiilGoldDivider()
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (busy) "⏳ $status" else status,
                fontSize = 12.sp,
                color = FiilColors.Gold,
            )
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(FiilColors.SurfaceDeep)
                    .padding(10.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = resultText.ifBlank { if (busy) "正在生成带时间戳的逐字稿与结构化会议摘要..." else "暂无内容" },
                    fontSize = 12.sp,
                    color = FiilColors.TextWhite,
                    lineHeight = 18.sp,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(FiilColors.SurfaceDark)
                        .border(0.5.dp, FiilColors.Gold, RoundedCornerShape(18.dp))
                        .clickable(enabled = resultText.isNotBlank()) { onCopy() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "复制全文", fontSize = 13.sp, color = FiilColors.Gold)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(FiilColors.Gold)
                        .clickable { onDismiss() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "关闭", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = FiilColors.DarkOnGold)
                }
            }
        }
    }
}
