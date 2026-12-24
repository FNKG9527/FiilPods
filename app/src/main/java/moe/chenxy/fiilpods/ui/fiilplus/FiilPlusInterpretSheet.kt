package moe.chenxy.fiilpods.ui.fiilplus

import android.Manifest
import android.app.Activity
import android.content.Context
import android.media.projection.MediaProjectionManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.chenxy.fiilpods.f048.InterpretEngine
import moe.chenxy.fiilpods.f048.InterpretInputSource
import moe.chenxy.fiilpods.f048.LangPair
import moe.chenxy.fiilpods.f048.PlaybackCaptureService
import moe.chenxy.fiilpods.f048.SimultaneousInterpreter
import top.yukonga.miuix.kmp.basic.Text

/**
 * 复刻原版 F48RecordingTranslateActivity 的黑金全屏「同声传译」页面：
 * - 双引擎自由切换：纯离线同传（ML Kit + 端侧语音识别 + 离线 TTS） / Gemini Live 在线双向语音流
 * - 多语种互译：中↔英 / 中↔日 / 中↔韩
 * - 实时双语字幕流 + 开放式耳机防回声半双工门控开关 + 手动文本即时离线翻译测试
 */
@Composable
fun FiilPlusInterpretScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val state by SimultaneousInterpreter.state.collectAsState()
    val listState = rememberLazyListState()
    var manualInput by remember { mutableStateOf("") }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            if (state.inputSource == InterpretInputSource.PLAYBACK_AUDIO) {
                val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                Toast.makeText(context, "请在系统弹窗点击「立即开始」授权捕获播放声音", Toast.LENGTH_SHORT).show()
                // 交给下方 projectionLauncher，先由按钮统一触发
            } else {
                SimultaneousInterpreter.start(context)
            }
        } else {
            Toast.makeText(context, "未授予麦克风权限，无法启动语音同声传译", Toast.LENGTH_LONG).show()
        }
    }

    val projectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK && res.data != null) {
            PlaybackCaptureService.start(context, res.resultCode, res.data!!)
        } else {
            Toast.makeText(context, "已取消系统音频捕获授权", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        SimultaneousInterpreter.refreshDownloadedModels()
    }

    LaunchedEffect(state.entries.size) {
        if (state.entries.isNotEmpty()) {
            listState.animateScrollToItem(state.entries.lastIndex)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // 手机内录模式（如看 YouTube）允许切到后台继续同传；仅麦克风模式在离页时自动停止
            val cur = SimultaneousInterpreter.state.value
            if (cur.running && cur.inputSource != InterpretInputSource.PLAYBACK_AUDIO) {
                SimultaneousInterpreter.stop()
            }
        }
    }

    val pulse = rememberInfiniteTransition(label = "interp_pulse")
    val pulseScale by pulse.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.16f,
        animationSpec = infiniteRepeatable(tween(750), RepeatMode.Reverse),
        label = "interp_scale",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FiilColors.Bg),
    ) {
        // ── 顶部栏 ──────────────────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(FiilColors.Card)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(FiilColors.SurfaceDark)
                        .border(0.5.dp, FiilColors.GoldTrack, RoundedCornerShape(14.dp))
                        .clickable {
                            SimultaneousInterpreter.stop()
                            onBack()
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(text = "‹ 返回", fontSize = 12.sp, color = FiilColors.Gold)
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "同声传译",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = FiilColors.Gold,
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(FiilColors.SurfaceDark)
                    .clickable { SimultaneousInterpreter.clearHistory() }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(text = "清空字幕", fontSize = 11.sp, color = FiilColors.GoldDim)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // ── 引擎与语种控制卡 ────────────────────────────────────────────────
            FiilCard(contentPadding = 12.dp) {
                FiilSegmentedPill(
                    options = listOf("麦克风（面对面）", "手机声音（YouTube等）"),
                    selectedIndex = if (state.inputSource == InterpretInputSource.MICROPHONE) 0 else 1,
                    onSelect = { idx ->
                        SimultaneousInterpreter.setInputSource(
                            if (idx == 0) InterpretInputSource.MICROPHONE else InterpretInputSource.PLAYBACK_AUDIO,
                        )
                    },
                )
                Spacer(Modifier.height(8.dp))
                FiilSegmentedPill(
                    options = listOf("纯离线同传 (ML Kit)", "Gemini Live 在线"),
                    selectedIndex = if (state.engine == InterpretEngine.OFFLINE_MLKIT) 0 else 1,
                    onSelect = { idx ->
                        SimultaneousInterpreter.setEngine(
                            if (idx == 0) InterpretEngine.OFFLINE_MLKIT else InterpretEngine.ONLINE_GEMINI_LIVE,
                        )
                    },
                )
                Spacer(Modifier.height(10.dp))

                // 语种快捷切换（3 列 x 2 行）
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LangPair.entries.chunked(3).forEach { rowPairs ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            rowPairs.forEach { lp ->
                                val active = lp == state.langPair
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(30.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (active) FiilColors.Gold else FiilColors.SurfaceDark)
                                        .border(
                                            0.5.dp,
                                            if (active) FiilColors.Gold else FiilColors.GoldTrack,
                                            RoundedCornerShape(6.dp),
                                        )
                                        .clickable { SimultaneousInterpreter.setLangPair(lp) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = lp.label,
                                        fontSize = 12.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                        color = if (active) FiilColors.DarkOnGold else FiilColors.Gold,
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // ── 离线语言包下载状态与一键下载按钮（仅离线引擎显示）──────────────
                if (state.engine == InterpretEngine.OFFLINE_MLKIT) {
                    val srcReady = state.langPair.srcMlKit in state.downloadedLangs
                    val dstReady = state.langPair.dstMlKit in state.downloadedLangs
                    val pairReady = srcReady && dstReady
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (pairReady) FiilColors.SurfaceDark else FiilColors.Gold.copy(alpha = 0.12f))
                            .border(
                                0.5.dp,
                                if (pairReady) FiilColors.GoldTrack else FiilColors.Gold,
                                RoundedCornerShape(8.dp),
                            )
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    state.downloadingModels -> "正在下载 ${state.langPair.label} 离线包…"
                                    pairReady -> "✓ ${state.langPair.label} 离线包已就绪（可断网使用）"
                                    else -> "${state.langPair.label} 离线包未下载（首次约 30MB）"
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (pairReady) FiilColors.Green else FiilColors.Gold,
                            )
                            if (!pairReady && !state.downloadingModels) {
                                Text(
                                    text = "首次需联网（可访问 Google）下载一次，之后永久离线",
                                    fontSize = 10.sp,
                                    color = FiilColors.TextMuted,
                                )
                            }
                        }
                        if (!pairReady) {
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (state.downloadingModels) FiilColors.GoldTrack else FiilColors.Gold)
                                    .clickable(enabled = !state.downloadingModels) {
                                        SimultaneousInterpreter.downloadLangPairModels(state.langPair)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    text = if (state.downloadingModels) "下载中…" else "下载离线包",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = FiilColors.DarkOnGold,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(text = "耳机播报译文", fontSize = 12.sp, color = FiilColors.Gold)
                        Spacer(Modifier.width(8.dp))
                        FiilGoldSwitch(
                            checked = state.ttsEnabled,
                            onCheckedChange = { SimultaneousInterpreter.setTtsEnabled(it) },
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(text = "防回声门控", fontSize = 12.sp, color = FiilColors.Gold)
                        Spacer(Modifier.width(8.dp))
                        FiilGoldSwitch(
                            checked = state.antiEchoGate,
                            onCheckedChange = { SimultaneousInterpreter.setAntiEchoGate(it) },
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (state.speakingNow) "正在耳机播报译文（麦克风自动静音防自激）" else state.statusText,
                    fontSize = 11.sp,
                    color = if (state.running) FiilColors.Gold else FiilColors.TextMuted,
                )
                if (state.running) {
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(FiilColors.SurfaceDeep),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction = state.micLevel.coerceIn(0.03f, 1f))
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(FiilColors.Gold),
                        )
                    }
                }
            }

            // ── 双语实时字幕区 ──────────────────────────────────────────────────
            FiilCard(
                modifier = Modifier.weight(1f),
                contentPadding = 12.dp,
            ) {
                Text(text = "双语同传字幕", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = FiilColors.Gold)
                Spacer(Modifier.height(6.dp))
                FiilGoldDivider()
                Spacer(Modifier.height(8.dp))

                if (state.entries.isEmpty() && state.partialSource.isBlank() && state.partialTarget.isBlank()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "点击下方按钮开始同声传译\n支持纯离线 ML Kit 与 Gemini Live 双向流式语音",
                            fontSize = 12.sp,
                            color = FiilColors.TextMuted,
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 6.dp),
                    ) {
                        items(state.entries, key = { it.id }) { item ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(FiilColors.SurfaceDark)
                                    .border(0.5.dp, FiilColors.CardBorder, RoundedCornerShape(8.dp))
                                    .padding(10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(text = item.engineTag, fontSize = 10.sp, color = FiilColors.GoldDim)
                                    Text(text = item.time, fontSize = 10.sp, color = FiilColors.TextMuted)
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(text = item.sourceText, fontSize = 13.sp, color = FiilColors.TextWhite)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = item.translatedText,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = FiilColors.Gold,
                                )
                            }
                        }
                        if (state.partialSource.isNotBlank() || state.partialTarget.isNotBlank()) {
                            item(key = "live_partial") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(FiilColors.Gold.copy(alpha = 0.08f))
                                        .border(0.5.dp, FiilColors.Gold, RoundedCornerShape(8.dp))
                                        .padding(10.dp),
                                ) {
                                    if (state.partialSource.isNotBlank()) {
                                        Text(text = state.partialSource, fontSize = 13.sp, color = FiilColors.TextWhite)
                                    }
                                    if (state.partialTarget.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(text = state.partialTarget, fontSize = 14.sp, color = FiilColors.Gold)
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                // ── 文本即时离线翻译测试行 ───────────────────────────────────────
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .background(FiilColors.SurfaceDeep)
                            .border(0.5.dp, FiilColors.GoldTrack, RoundedCornerShape(17.dp))
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (manualInput.isEmpty()) {
                            Text(text = "输入文本测试离线翻译与播报...", fontSize = 11.sp, color = FiilColors.TextMuted)
                        }
                        BasicTextField(
                            value = manualInput,
                            onValueChange = { manualInput = it },
                            singleLine = true,
                            textStyle = TextStyle(color = FiilColors.TextWhite, fontSize = 12.sp),
                            cursorBrush = SolidColor(FiilColors.Gold),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .background(FiilColors.Gold)
                            .clickable {
                                val t = manualInput.trim()
                                if (t.isNotEmpty()) {
                                    SimultaneousInterpreter.translateTextManually(context, t)
                                    manualInput = ""
                                }
                            }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "翻译", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = FiilColors.DarkOnGold)
                    }
                }
            }
        }

        // ── 底部开始/停止同声传译主按键 ──────────────────────────────────────────
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(FiilColors.Card)
                .navigationBarsPadding()
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (state.running) {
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
                    .height(48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(if (state.running) FiilColors.Red else FiilColors.Gold)
                    .clickable {
                        if (state.running) {
                            SimultaneousInterpreter.stop()
                        } else if (!SimultaneousInterpreter.hasAudioPermission(context)) {
                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else if (state.inputSource == InterpretInputSource.PLAYBACK_AUDIO) {
                            val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            projectionLauncher.launch(mpm.createScreenCaptureIntent())
                        } else {
                            SimultaneousInterpreter.start(context)
                        }
                    }
                    .padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (state.running) "■ 停止同声传译" else "● 开始同声传译",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (state.running) FiilColors.TextWhite else FiilColors.DarkOnGold,
                )
            }
        }
    }
}
