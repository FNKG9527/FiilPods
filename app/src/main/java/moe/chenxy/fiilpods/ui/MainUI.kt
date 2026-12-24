package moe.chenxy.fiilpods.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.nav.core.NavBackStack
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder
import top.yukonga.miuix.kmp.nav.core.NavKey
import moe.chenxy.fiilpods.FiilPodsApp
import moe.chenxy.fiilpods.R
import moe.chenxy.fiilpods.config.ConfigManager
import moe.chenxy.fiilpods.config.SavedEqPreset
import moe.chenxy.fiilpods.config.PodImagePrefs
import moe.chenxy.fiilpods.config.PodImageResource
import moe.chenxy.fiilpods.pods.NoiseControlMode
import moe.chenxy.fiilpods.pods.ancModeFromWire
import moe.chenxy.fiilpods.pods.toWireMode
import moe.chenxy.fiilpods.pods.FiilCodec
import moe.chenxy.fiilpods.pods.FiilAction
import moe.chenxy.fiilpods.pods.FiilStatus
import moe.chenxy.fiilpods.pods.FiilModels
import moe.chenxy.fiilpods.pods.OppoCompatBridge
import moe.chenxy.fiilpods.pods.EqDevicePreset
import moe.chenxy.fiilpods.pods.WearState
import moe.chenxy.fiilpods.pods.WearStatus
import moe.chenxy.fiilpods.pods.detectDeviceCapabilities
import moe.chenxy.fiilpods.ui.pages.AboutPage
import moe.chenxy.fiilpods.ui.pages.EqualizerPage
import moe.chenxy.fiilpods.ui.pages.RfcommDebugPage
import moe.chenxy.fiilpods.ui.pages.TouchKeysPage
import moe.chenxy.fiilpods.ui.pages.ThemeSettingsPage
import moe.chenxy.fiilpods.utils.RootManager
import moe.chenxy.fiilpods.utils.miuiStrongToast.data.BatteryParams
import moe.chenxy.fiilpods.utils.miuiStrongToast.data.PodParams
import moe.chenxy.fiilpods.utils.miuiStrongToast.data.OppoPodsAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Delete
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

@Serializable
sealed interface Screen : NavKey {
    @Serializable
    data object Main : Screen
    @Serializable
    data object About : Screen
    @Serializable
    data object Theme : Screen
    @Serializable
    data object Equalizer : Screen
    @Serializable
    data object TouchKeys : Screen
    @Serializable
    data object RfcommDebug : Screen
}

@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
@Composable
fun MainUI(
    backStack: NavBackStack,
    themeMode: MutableState<Int> = mutableStateOf(0),
    onThemeModeChange: (Int) -> Unit = {},
    accentMode: MutableState<Int> = mutableStateOf(0),
    onAccentModeChange: (Int) -> Unit = {},
    floatingBottomBar: MutableState<Boolean> = mutableStateOf(false),
    onFloatingBottomBarChange: (Boolean) -> Unit = {},
    blurBottomBar: MutableState<Boolean> = mutableStateOf(false),
    onBlurBottomBarChange: (Boolean) -> Unit = {},
    appLanguage: MutableState<Int> = mutableStateOf(AppLocale.SYSTEM),
    onAppLanguageChange: (Int) -> Unit = {},
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val mainTitle = remember { mutableStateOf("") }
    val batteryParams = remember { mutableStateOf(BatteryParams()) }
    val wearStatus = remember { mutableStateOf(WearStatus()) }
    val ancMode = remember { mutableStateOf(NoiseControlMode.OFF) }
    /** Smart-mode current auto-applied NC level (LIGHT/MEDIUM/DEEP), or null. */
    val smartAncLevel = remember { mutableStateOf<NoiseControlMode?>(null) }
    val hookConnected = remember { mutableStateOf(false) }
    val gameMode = remember { mutableStateOf(false) }
    val transparencyVocalEnhancement = remember { mutableStateOf(false) }
    val dualDeviceConnection = remember { mutableStateOf(false) }
    /** 语音提示音量（FIIL 专有，cid=1 cmd=3，线值 0=高 1=中 2=低 3=静音，-1=未知）。 */
    val toneVolume = remember { mutableStateOf(-1) }
    /** 低延迟档位（FIIL 专有，cid=37 cmd=0，线值 0=音乐 1=游戏 2=视频，-1=未知）。 */
    val lowLatencyMode = remember { mutableStateOf(-1) }
    /** 触控灵敏度档位（0=低 1=中 2=高，-1=未知；仅 GAIA 协议族）。 */
    val touchSensitivityLeft = remember { mutableStateOf(-1) }
    val touchSensitivityRight = remember { mutableStateOf(-1) }
    /** 10 个按键的动作码，下标即 keyId；空数组=未读到（仅 Mate 协议族）。 */
    val keyActions = remember { mutableStateOf(IntArray(0)) }
    /** 当前链路是否 Mate 协议族（决定触控灵敏度 / 按键自定义哪一块可见）。 */
    val isMateDialect = remember { mutableStateOf(false) }
    /**
     * LDAC 开关状态：`-1` 还没读到（开关仍显示，初值当关）、`0` 关、`1` 开。
     *
     * ⚠ 语义在 v2.2.2 变了。以前 `-1` 表示「不支持 → 详情页整块不渲染」，这造成死锁：
     * LDAC 是**耳机侧开关**（RFCOMM cid=1 cmdId=13 写 / cid=39 cmdId=143 读），
     * 耳机默认不开 → A2DP 握手不声明该能力 → [moe.chenxy.fiilpods.pods.FiilCodec]
     * 读到的 `supported=false` → 开关不显示 → 用户永远没有入口去打开它。
     *
     * 现在「显示与否」由**机型能力**决定（[moe.chenxy.fiilpods.pods.FiilModels.supportsLdac]，
     * 见 [ldacSupported]），这个值只决定开关初值。
     */
    val ldacState = remember { mutableStateOf(-1) }
    /** 是否收到过耳机侧 LDAC 状态回包（cid=39 cmdId=143）。没收到时摘要显示「读取中」。 */
    val ldacKnown = remember { mutableStateOf(false) }
    /** 耳机侧 LDAC 是否已解锁授权（cid=39 cmdId=142）。未解锁时开关应引导去官方 App。 */
    val ldacUnlocked = remember { mutableStateOf(false) }
    /**
     * 142 授权位**到底读到过没有**。
     *
     * `ldacUnlocked=false` 有两种完全不同的含义，UI 必须分开说：
     *  · unlockKnown=false → 耳机没回包 / 该机型不认这条查询 → 「状态未知」；
     *  · unlockKnown=true  → 耳机明确回了 00 → 「需要先去官方 App 解锁」。
     * 合成一种的话，用户会照着「去解锁」的提示做完再回来，发现提示一字不变。
     */
    val ldacUnlockKnown = remember { mutableStateOf(false) }
    /**
     * 耳机侧（`headset_ldac_*`）是否**已经**回报过状态。
     *
     * 两个广播来源到达顺序不定，而手机侧（[moe.chenxy.fiilpods.pods.FiilCodec]）在每次
     * `publishState` / 下发开关之后都会发一次。没有这个标记时，手机侧那条后到的广播
     * 会把耳机侧刚读到的值覆盖掉：`ldacKnown` 被打回 false（摘要跳「读取中」）、
     * `ldacState` 被按 A2DP 的 0 写回（开关自己弹回去）。
     *
     * 换设备 / 断链时清掉，让下一台耳机重新从手机侧拿初值。
     */
    val ldacHeadsetSeen = remember { mutableStateOf(false) }
    val tabs = remember { MainTab.entries.toList() }
    var selectedTab by remember { mutableStateOf(MainTab.DirectF048) }
    var hasAppliedDefaultTab by remember { mutableStateOf(false) }
    var hasAutoOpenedConnectedDevice by remember { mutableStateOf(false) }
    var bluetoothState by remember { mutableStateOf(readBluetoothState(context)) }
    var xposedService by remember { mutableStateOf(FiilPodsApp.xposedService) }
    var showDevicePicker by remember { mutableStateOf(false) }
    var showRestartScopeDialog by remember { mutableStateOf(false) }
    var restartingScopes by remember { mutableStateOf(false) }
    var connectingDeviceAddress by remember { mutableStateOf<String?>(null) }
    var connectedDeviceAddress by remember { mutableStateOf("") }
    var showConnectErrorDialog by remember { mutableStateOf(false) }
    var hookConnectionState by remember { mutableStateOf("disconnected") }
    var pendingOpenEarphonesAfterPickerLoaded by remember { mutableStateOf(false) }
    var lastBluetoothServiceAliveMs by remember { mutableStateOf(0L) }
    var bluetoothServiceResponsive by remember { mutableStateOf(false) }
    val backgroundColor = appBackground()
    val overlayBottomBar = floatingBottomBar.value || blurBottomBar.value
    val pageBottomContentPadding = if (overlayBottomBar) 104.dp else 28.dp
    val backdrop = if (blurBottomBar.value) {
        rememberLayerBackdrop {
            drawRect(backgroundColor)
            drawContent()
        }
    } else {
        null
    }

    // Auto game mode preference (persisted)
    val prefs = remember { context.getSharedPreferences(ConfigManager.PREFS_NAME, Context.MODE_PRIVATE) }
    val appConfig = remember { ConfigManager.refreshFromPrefs(prefs) }
    val autoGameMode = remember { mutableStateOf(appConfig.autoGameMode) }
    val milinkCardFeatures = remember { mutableStateOf(appConfig.milinkCardFeatures) }
    val notificationClickAction = remember { mutableStateOf(appConfig.notificationClickAction) }
    val moreClickAction = remember { mutableStateOf(appConfig.moreClickAction) }
    val desktopIconHidden = remember { mutableStateOf(isLauncherIconHidden(context)) }
    val logLevel = remember { mutableStateOf(appConfig.logLevel) }
    val fakeDeviceId = remember { mutableStateOf(appConfig.fakeDeviceId) }
    val islandMode = remember { mutableStateOf(appConfig.islandMode) }
    val focusNotification = remember { mutableStateOf(appConfig.focusNotification) }
    val islandShowTimings = remember { mutableStateOf(appConfig.islandShowTimings) }
    val spatialAudioMode = remember { mutableStateOf(prefs.getInt("spatial_audio_mode", ConfigManager.SPATIAL_AUDIO_OFF)) }
    val eqPreset = remember { mutableStateOf(-1) }
    val eqDevicePresets = remember { mutableStateOf<List<EqDevicePreset>>(emptyList()) }
    val eqLocalPresets = remember { mutableStateOf(appConfig.eqPresets) }
    /** 正在应用的本地预设 id；0 表示当前是设备/内置档。 */
    val eqActiveLocalId = remember { mutableStateOf(0) }
    val earphonePrefs = remember { mutableStateOf(PodImagePrefs.load(prefs)) }
    val productId = remember { mutableStateOf<String?>(null) }
    /**
     * 当前连接耳机的 earType（-1 = 未连接 / 未知）。
     *
     * 与 [productId] 同源：蓝牙进程把 `FiilStatus.earType` 塞进 `product_id` extra。
     * 这里单独留着 Int 版本，是因为主页要拿它查
     * [moe.chenxy.fiilpods.pods.PodImages] 显示对应型号的产品图；
     * 每次都从 String 里 `toIntOrNull()` 既啰嗦，又容易在某条分支上漏同步。
     */
    val connectedEarType = remember { mutableIntStateOf(-1) }

    val canShowDetailPage = hookConnected.value
    val showEarphoneDetail = canShowDetailPage && !showDevicePicker
    val displayBattery = batteryParams.value
    val displayWearStatus = wearStatus.value
    val displayAnc = ancMode.value
    val displayGameMode = gameMode.value
    val displayTransparencyVocalEnhancement = transparencyVocalEnhancement.value
    val displayDualDeviceConnection = dualDeviceConnection.value
    val displayTitle = mainTitle.value.takeIf { it.isNotBlank() && hookConnected.value } ?: mainTitle.value
    val displayCapabilities = detectDeviceCapabilities(
        context = context,
        deviceName = displayTitle,
        productId = productId.value,
    )

    LaunchedEffect(displayTitle, displayCapabilities) {
        Log.i(
            "OppoPods",
            "capability check: deviceName='$displayTitle', adaptive=${displayCapabilities.adaptiveSupported}, spatial=${displayCapabilities.spatialAudioSupported}, spatialSoundSwitch=${displayCapabilities.spatialSoundSwitchSupported}"
        )
    }

    LaunchedEffect(displayTitle) {
        if (displayTitle.isNotEmpty()) {
            mainTitle.value = displayTitle
        }
    }

    LaunchedEffect(canShowDetailPage) {
        if (!hasAppliedDefaultTab) {
            selectedTab = when {
                canShowDetailPage -> MainTab.Earphones
                xposedService == null -> MainTab.DirectF048
                else -> MainTab.Module
            }
            hasAppliedDefaultTab = true
        }
    }

    LaunchedEffect(hookConnectionState) {
        if (hookConnectionState == "error") {
            connectingDeviceAddress = null
            pendingOpenEarphonesAfterPickerLoaded = false
            showConnectErrorDialog = true
            showDevicePicker = true
        }
    }

    LaunchedEffect(pendingOpenEarphonesAfterPickerLoaded, connectingDeviceAddress, hookConnected.value) {
        if (pendingOpenEarphonesAfterPickerLoaded && connectingDeviceAddress == null && hookConnected.value) {
            withFrameNanos { }
            pendingOpenEarphonesAfterPickerLoaded = false
            showDevicePicker = false
        }
    }

    val broadcastReceiver = remember {
        object : BroadcastReceiver() {
            override fun onReceive(p0: Context?, p1: Intent?) {
                // 兜底：任何一条广播分支里抛的异常都不能冒到主线程。
                //
                // 2026-10-26 真实崩溃：`BadParcelableException: ClassNotFoundException
                // when unmarshalling: zd` 从 onReceive 里抛出，被 AMS 包装成
                // RuntimeException → UI 进程被直接杀掉（用户看到的就是「点开闪退」）。
                // 即便业务代码已经改成不读 Parcelable，也必须在接收器最外层再兜一层，
                // 因为 extras 的解包是惰性的 —— 其它分支将来若读任何 Parcelable 都可能复发。
                runCatching {
                when (p1?.action) {
                    OppoPodsAction.ACTION_PODS_ANC_CHANGED -> {
                        connectedDeviceAddress = p1.getStringExtra("address") ?: connectedDeviceAddress
                        val status = p1.getIntExtra("status", 1)
                        ancMode.value = when (status) {
                            1 -> NoiseControlMode.OFF
                            2 -> NoiseControlMode.NOISE_CANCELLATION
                            3 -> NoiseControlMode.TRANSPARENCY
                            4 -> NoiseControlMode.ADAPTIVE
                            5 -> NoiseControlMode.NOISE_CANCELLATION_SMART
                            6 -> NoiseControlMode.NOISE_CANCELLATION_LIGHT
                            7 -> NoiseControlMode.NOISE_CANCELLATION_MEDIUM
                            8 -> NoiseControlMode.NOISE_CANCELLATION_DEEP
                            // FIIL 专有档位：9=兼听、10=风中。
                            // 不能复用 4/8 —— 那两个是 OPPO 的 ADAPTIVE / DEEP，
                            // 复用会让「兼听」高亮成「自适应」（见 OppoCompatBridge 注释）。
                            9 -> NoiseControlMode.LISTEN
                            10 -> NoiseControlMode.WIND
                            else -> NoiseControlMode.OFF
                        }
                    }

                    OppoPodsAction.ACTION_PODS_SMART_ANC_LEVEL_CHANGED -> {
                        val ord = p1.getIntExtra("ordinal", -1)
                        smartAncLevel.value = NoiseControlMode.entries.getOrNull(ord)
                    }

                    OppoPodsAction.ACTION_PODS_BATTERY_CHANGED -> {
                        connectedDeviceAddress = p1.getStringExtra("address") ?: connectedDeviceAddress
                        // 绝不读 Parcelable —— 只用纯 int 通道。
                        //
                        // 原因（2026-10-26 真实崩溃）：
                        //   java.lang.RuntimeException: Error receiving broadcast ...
                        //   Caused by: android.os.BadParcelableException:
                        //       ClassNotFoundException when unmarshalling: zd
                        //   at MainUI.kt:261  p1.getParcelableExtra("status", ...)
                        //
                        // 蓝牙进程里注入的是 release 代码（R8 混淆），putExtra 写入的类名是
                        // 混淆后的短名；UI 进程是另一个构建，ClassLoader 里根本没有那个名字，
                        // 反序列化必然抛异常。而这个异常发生在 BroadcastReceiver.onReceive，
                        // 会被 AMS 包装成 RuntimeException 直接杀掉 UI 进程 —— 也就是「点开就闪退」。
                        //
                        // 关键点：`runCatching` 也救不了 —— 异常在 Bundle 取值的 lazy unwrap
                        // 里抛出，某些 ROM 上还会被 AMS 在外层重新抛出。唯一可靠的做法是
                        // **压根不碰 Parcelable**：OppoCompatBridge 已在同一条广播里带了
                        // 三个纯 int（EXTRA_BATTERY_LEFT/RIGHT/CASE），用它重建即可。
                        rebuildBatteryFromInts(p1)?.let { batteryParams.value = it }
                    }

                    OppoPodsAction.ACTION_PODS_WEAR_STATUS_CHANGED -> {
                        connectedDeviceAddress = p1.getStringExtra("address") ?: connectedDeviceAddress
                        wearStatus.value = WearStatus(
                            left = wearStateFromExtra(p1.getIntExtra("left_wear_status", -1)),
                            right = wearStateFromExtra(p1.getIntExtra("right_wear_status", -1)),
                            case = wearStateFromExtra(p1.getIntExtra("case_wear_status", -1))
                        )
                    }

                    OppoPodsAction.ACTION_PODS_GAME_MODE_CHANGED -> {
                        gameMode.value = p1.getBooleanExtra("enabled", false)
                    }

                    OppoPodsAction.ACTION_PODS_TRANSPARENCY_VOCAL_ENHANCEMENT_CHANGED -> {
                        transparencyVocalEnhancement.value = p1.getBooleanExtra("enabled", false)
                    }

                    OppoPodsAction.ACTION_PODS_SPATIAL_AUDIO_CHANGED -> {
                        spatialAudioMode.value = p1.getIntExtra("mode", ConfigManager.SPATIAL_AUDIO_OFF)
                    }

                    OppoPodsAction.ACTION_PODS_EQ_PRESET_CHANGED -> {
                        eqPreset.value = p1.getIntExtra("preset", -1)
                        eqDevicePresets.value = runCatching {
                            Json.decodeFromString(
                                ListSerializer(EqDevicePreset.serializer()),
                                p1.getStringExtra(OppoPodsAction.EXTRA_EQ_ENTRIES_JSON).orEmpty(),
                            )
                        }.getOrDefault(emptyList())
                    }

                    OppoPodsAction.ACTION_PODS_DUAL_DEVICE_CONNECTION_CHANGED -> {
                        dualDeviceConnection.value = p1.getBooleanExtra("enabled", false)
                    }

                    OppoPodsAction.ACTION_PODS_TONE_VOLUME_CHANGED -> {
                        toneVolume.value = p1.getIntExtra("level", -1)
                    }

                    OppoPodsAction.ACTION_PODS_LOW_LATENCY_MODE_CHANGED -> {
                        lowLatencyMode.value = p1.getIntExtra(
                            OppoPodsAction.EXTRA_LOW_LATENCY_MODE, -1,
                        )
                    }

                    OppoPodsAction.ACTION_PODS_LDAC_CHANGED -> {
                        // ⚠ 这条广播有**两条独立来源**，extra 前缀不同，必须分开读，
                        // 否则后到的那条会把另一条的状态覆盖掉：
                        //
                        // 1) 手机侧 A2DP 视角（FiilCodec.publishState，`ldac_*`）：
                        //    反射 A2dpService.getCodecStatus()，回答「这条链路当前
                        //    协商成了什么编码器」。只在**编码器真的变了**或主动
                        //    publishState 时才有值。
                        //
                        // 2) 耳机侧视角（OppoCompatBridge.publishHeadsetLdac，
                        //    `headset_ldac_*`）：cid=39 cmdId=143/142 回包，
                        //    回答「耳机自己开没开 LDAC / 是否已解锁」。
                        //
                        // 用户报的「找不到 LDAC 开关」根因就是只用了 1)：耳机默认不开
                        // LDAC → A2DP 握手不声明该能力 → known=false → UI 落 -1 →
                        // `if (ldacState >= 0)` 不成立 → 开关永远不渲染 → 死锁。
                        // 现在「显示与否」交给 `ldacSupported`（按 earType 判），
                        // 这里的值只决定开关**初值**。
                        val known = p1.getBooleanExtra(OppoPodsAction.EXTRA_LDAC_KNOWN, false)
                        val supported = p1.getBooleanExtra(OppoPodsAction.EXTRA_LDAC_SUPPORTED, false)
                        val enabled = p1.getBooleanExtra(OppoPodsAction.EXTRA_LDAC_ENABLED, false)
                        val headsetKnown =
                            p1.getBooleanExtra(OppoPodsAction.EXTRA_HEADSET_LDAC_KNOWN, false)
                        val headsetEnabled =
                            p1.getBooleanExtra(OppoPodsAction.EXTRA_HEADSET_LDAC_ENABLED, false)
                        val headsetUnlocked =
                            p1.getBooleanExtra(OppoPodsAction.EXTRA_HEADSET_LDAC_UNLOCKED, false)
                        val headsetUnlockKnown =
                            p1.getBooleanExtra(OppoPodsAction.EXTRA_HEADSET_LDAC_UNLOCK_KNOWN, false)

                        if (p1.hasExtra(OppoPodsAction.EXTRA_HEADSET_LDAC_KNOWN)) {
                            // 耳机侧优先：它才是真开关。
                            ldacHeadsetSeen.value = true
                            ldacKnown.value = headsetKnown
                            ldacUnlocked.value = headsetUnlocked
                            // 「142 读到过没有」单独记：没读到（否则会被当成未授权，
                            // 用户跑去官方 App 解锁完回来也不会变）见 PodDetailPage 的三态文案。
                            ldacUnlockKnown.value = headsetUnlockKnown
                            // 耳机这次**没有**回报 143 时必须把值退回「未知」。
                            //
                            // 少了这一行，`setLdacEnabled()` 的乐观更新就再也回不来了：
                            // 用户点开开关 → UI 先置 1 → 蓝牙进程发现本机发不了这条命令
                            // （非 Mate 链路 / 型号不在列表），回一句「未响应」并置
                            // ldacKnown=false 重推一次状态 —— 而这里只看 `headsetKnown`
                            // 为真时才改值，于是界面永远停在用户点的那一侧，
                            // 表现就是「开关点了会亮，但耳机根本没变」。
                            ldacState.value = if (headsetKnown) {
                                if (headsetEnabled) 1 else 0
                            } else {
                                -1
                            }
                        } else {
                            // 手机侧只是**兜底**：耳机侧一旦回报过，就以耳机侧为准。
                            //
                            // 两条来源到达顺序是不定的：`FiilCodec.publishState`
                            // 在 UI_INIT / 每次下发 LDAC 开关之后都会发一次，而那时
                            // 耳机侧的 143 往往还没回来（或已经回来且说「开着」）。
                            // 无条件覆盖的话会出现两次可见错误：
                            //  · ldacKnown 被打回 false → 摘要跳回「正在读取耳机状态…」；
                            //  · ldacState 被按 A2DP 的 0 写死 → 开关自己弹回关闭。
                            // 用户看到的就是「刚点亮的开关又自己灭了」。
                            if (!ldacHeadsetSeen.value) {
                                ldacKnown.value = known
                                if (known && supported) ldacState.value = if (enabled) 1 else 0
                            }
                        }
                    }

                    OppoPodsAction.ACTION_OPEN_CODEC_SETTINGS -> {
                        // 蓝牙进程（后台）没法拉起 Activity，跳页请求转到这里执行。
                        // 模块 App 此刻在前台，不受后台启动限制，才能真正把用户送到
                        // 系统「蓝牙音频编解码器」页。
                        runCatching { FiilCodec.openCodecSettings(context) }
                            .onFailure { Log.w("FiilPods-MainUI", "open codec settings failed", it) }
                    }

                    OppoPodsAction.ACTION_PODS_CONNECTED -> {
                        val deviceName = p1.getStringExtra("device_name")
                        val shouldOpenEarphones = connectingDeviceAddress != null || !hasAutoOpenedConnectedDevice
                        connectedDeviceAddress = p1.getStringExtra("address") ?: connectedDeviceAddress
                        productId.value = p1.getStringExtra("product_id") ?: productId.value
                        // 主页的型号图靠这个值。蓝牙进程在 publishConnection 里把
                        // `FiilStatus.earType` 塞成 product_id，这里随手解析成 Int 存下。
                        // 解析失败（比如老版本蓝牙进程没塞这个 extra）就回退用设备名推断，
                        // 再不行落 -1，主页那张「当前耳机」卡片直接不渲染。
                        connectedEarType.intValue = p1.getStringExtra("product_id")
                            ?.toIntOrNull()
                            ?.takeIf { it > 0 }
                            ?: FiilModels.earTypeOfName(deviceName)
                        // 换设备连上时耳机侧 LDAC 状态必须重置为「未知」。
                        // 否则会拿着上一台耳机的 `ldacKnown=true` 直接显示它的开关值，
                        // 而新耳机其实还没回 143/142 —— 用户看到的就是错的。
                        ldacState.value = -1
                        ldacKnown.value = false
                        ldacUnlocked.value = false
                        ldacUnlockKnown.value = false
                        ldacHeadsetSeen.value = false
                        connectingDeviceAddress = null
                        mainTitle.value = deviceName ?: ""
                        earphonePrefs.value = PodImagePrefs.upsertConnected(
                            prefs = prefs,
                            service = xposedService,
                            address = connectedDeviceAddress,
                            name = deviceName.orEmpty(),
                        )
                        hookConnected.value = true
                        hookConnectionState = "connected"
                        if (shouldOpenEarphones) {
                            selectedTab = MainTab.Earphones
                            hasAppliedDefaultTab = true
                            hasAutoOpenedConnectedDevice = true
                            showDevicePicker = false
                            pendingOpenEarphonesAfterPickerLoaded = false
                        }
                        Log.i("OppoPods", "pod connected via hook: $deviceName")
                    }

                    OppoPodsAction.ACTION_PODS_CONNECTION_STATE_CHANGED -> {
                        hookConnectionState = p1.getStringExtra("state") ?: hookConnectionState
                        if (hookConnectionState == "disconnected") {
                            connectedDeviceAddress = ""
                            productId.value = null
                            connectedEarType.intValue = -1
                            mainTitle.value = ""
                            hookConnected.value = false
                            hasAutoOpenedConnectedDevice = false
                        } else if (hookConnected.value) {
                            connectedDeviceAddress = p1.getStringExtra("address") ?: connectedDeviceAddress
                            p1.getStringExtra("device_name")?.let {
                                mainTitle.value = it
                                earphonePrefs.value = PodImagePrefs.upsertConnected(prefs, xposedService, connectedDeviceAddress, it)
                            }
                        }
                    }

                    OppoPodsAction.ACTION_PODS_DISCONNECTED -> {
                        mainTitle.value = ""
                        connectedDeviceAddress = ""
                        productId.value = null
                        connectedEarType.intValue = -1
                        hookConnectionState = "disconnected"
                        hookConnected.value = false
                        hasAutoOpenedConnectedDevice = false
                        // 断开后必须把 LDAC 三个状态全部打回「未知」。
                        // 否则开关会带着上一台耳机的状态留在界面上：用户点它时
                        // `setLdacEnabled()` 会先乐观更新成 1/0，再向蓝牙进程发
                        // `ACTION_LDAC_SET`；蓝牙进程此时 `connectedDevice()` 返回 null，
                        // 只能回一个 known=false —— 界面会闪一下再消失，观感是「点了没用」。
                        //
                        // v2.2.2 起渲染条件改成 `if (ldacSupported)`（按机型能力判），
                        // 断开时 `connectedEarType` 已被置 -1 → `ldacSupported` 为 false
                        // → 这一项本来就不会渲染。这里仍然清状态，是为了防止「换一台耳机
                        // 立刻连上」时摘要短暂显示上一台的旧值（`ldacKnown` 还是 true，
                        // 会跳过「正在读取耳机状态…」直接显示「已启用」）。
                        ldacState.value = -1
                        ldacKnown.value = false
                        ldacUnlocked.value = false
                        ldacUnlockKnown.value = false
                        ldacHeadsetSeen.value = false
                    }

                    FiilAction.ACTION_STATE -> {
                        val status = FiilStatus.fromJson(p1.getStringExtra(FiilAction.EXTRA_JSON))
                        status.address?.let { connectedDeviceAddress = it }
                        status.name?.let { mainTitle.value = it }
                        if (status.earType > 0) {
                            productId.value = status.earType.toString()
                            connectedEarType.intValue = status.earType
                        }
                        ancModeFromWire(status.isMate, status.ancMode)?.let { ancMode.value = it }
                        isMateDialect.value = status.isMate
                        lowLatencyMode.value = status.lowLatencyLevel
                        spatialAudioMode.value = if (status.cinemaMode) 1 else 0
                        dualDeviceConnection.value = status.multipoint
                        if (status.toneVolume >= 0) toneVolume.value = status.toneVolume
                        touchSensitivityLeft.value = status.touchSensitivityLeft
                        touchSensitivityRight.value = status.touchSensitivityRight
                        if (status.keyActions.isNotEmpty()) keyActions.value = status.keyActions
                    }

                    FiilAction.ACTION_OP_FAILED -> {
                        val label = p1.getStringExtra(FiilAction.EXTRA_CMD)
                            .orEmpty().ifBlank { context.getString(R.string.unknown_device) }
                        Toast.makeText(context, context.getString(R.string.operation_failed, label), Toast.LENGTH_SHORT).show()
                    }

                    OppoPodsAction.ACTION_MODULE_BLUETOOTH_SERVICE_ALIVE -> {
                        lastBluetoothServiceAliveMs = SystemClock.elapsedRealtime()
                        bluetoothServiceResponsive = true
                    }

                    BluetoothAdapter.ACTION_STATE_CHANGED,
                    BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                        bluetoothState = readBluetoothState(context)
                    }
                }
                }.onFailure {
                    android.util.Log.w("FiilPods", "battery/state broadcast failed", it)
                }
            }
        }
    }

    DisposableEffect(Unit) {
        val serviceListener: (io.github.libxposed.service.XposedService?) -> Unit = { service ->
            xposedService = service
        }
        FiilPodsApp.addServiceListener(serviceListener)

        context.registerReceiver(broadcastReceiver, IntentFilter().apply {
            addAction(OppoPodsAction.ACTION_PODS_ANC_CHANGED)
            addAction(OppoPodsAction.ACTION_PODS_SMART_ANC_LEVEL_CHANGED)
            addAction(OppoPodsAction.ACTION_PODS_BATTERY_CHANGED)
            addAction(OppoPodsAction.ACTION_PODS_WEAR_STATUS_CHANGED)
            addAction(OppoPodsAction.ACTION_PODS_GAME_MODE_CHANGED)
            addAction(OppoPodsAction.ACTION_PODS_TRANSPARENCY_VOCAL_ENHANCEMENT_CHANGED)
            addAction(OppoPodsAction.ACTION_PODS_SPATIAL_AUDIO_CHANGED)
            addAction(OppoPodsAction.ACTION_PODS_EQ_PRESET_CHANGED)
            addAction(OppoPodsAction.ACTION_PODS_DUAL_DEVICE_CONNECTION_CHANGED)
            addAction(OppoPodsAction.ACTION_PODS_TONE_VOLUME_CHANGED)
            // 缺这一行时，低延迟广播虽然发得出去但 UI 收不到，
            // lowLatencyMode 永远停在 -1，详情页的「低延迟模式」选择器整块不渲染。
            addAction(OppoPodsAction.ACTION_PODS_LOW_LATENCY_MODE_CHANGED)
            // 同理：LDAC 的编解码器状态由蓝牙进程反射 A2dpService 后回推，
            // 不注册这个 action，ldacState 永远 -1，详情页的 LDAC 开关整块不渲染。
            addAction(OppoPodsAction.ACTION_PODS_LDAC_CHANGED)
            // 蓝牙进程（后台）不能拉起 Activity，LDAC 反射失败时它发这条广播，
            // 由本进程（前台）代为打开系统编解码器页。
            addAction(OppoPodsAction.ACTION_OPEN_CODEC_SETTINGS)
            addAction(OppoPodsAction.ACTION_PODS_CONNECTED)
            addAction(OppoPodsAction.ACTION_PODS_CONNECTION_STATE_CHANGED)
            addAction(OppoPodsAction.ACTION_PODS_DISCONNECTED)
            addAction(OppoPodsAction.ACTION_MODULE_BLUETOOTH_SERVICE_ALIVE)
            addAction(FiilAction.ACTION_STATE)
            addAction(FiilAction.ACTION_OP_FAILED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        }, Context.RECEIVER_EXPORTED)

        sendBluetoothModuleBroadcast(context, OppoPodsAction.ACTION_PODS_UI_INIT)

        onDispose {
            sendBluetoothModuleBroadcast(context, OppoPodsAction.ACTION_PODS_UI_CLOSED)
            try {
                context.unregisterReceiver(broadcastReceiver)
            } catch (_: Exception) {}
            FiilPodsApp.removeServiceListener(serviceListener)
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            sendBluetoothModuleBroadcast(context, OppoPodsAction.ACTION_PODS_UI_INIT)
            sendBluetoothModuleBroadcast(context, OppoPodsAction.ACTION_REFRESH_STATUS)
            delay(30_000L)
        }
    }

    LaunchedEffect(selectedTab, hookConnected.value) {
        sendBluetoothModuleBroadcast(context, OppoPodsAction.ACTION_PODS_UI_INIT)
        if (selectedTab == MainTab.Module || hookConnected.value) {
            sendBluetoothModuleBroadcast(context, OppoPodsAction.ACTION_REFRESH_STATUS)
        }
    }

    LaunchedEffect(lastBluetoothServiceAliveMs) {
        while (true) {
            bluetoothServiceResponsive = lastBluetoothServiceAliveMs > 0L &&
                    SystemClock.elapsedRealtime() - lastBluetoothServiceAliveMs <= 75_000L
            delay(5_000L)
        }
    }

    fun setAncMode(mode: NoiseControlMode) {
        ancMode.value = mode
        // The broadcast transports a protocol-specific raw value, not a UI status.
        val status = mode.toWireMode(connectedEarType.intValue)
        Intent(OppoPodsAction.ACTION_ANC_SELECT).apply {
            this.putExtra("status", status)
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            context.sendBroadcast(this)
        }
    }

    fun setGameMode(enabled: Boolean) {
        gameMode.value = enabled
        Intent(OppoPodsAction.ACTION_GAME_MODE_SET).apply {
            this.putExtra("enabled", enabled)
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            context.sendBroadcast(this)
        }
    }

    fun setTransparencyVocalEnhancement(enabled: Boolean) {
        transparencyVocalEnhancement.value = enabled
        Intent(OppoPodsAction.ACTION_TRANSPARENCY_VOCAL_ENHANCEMENT_SET).apply {
            this.putExtra("enabled", enabled)
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            context.sendBroadcast(this)
        }
    }

    fun clearPodConnectionState() {
        connectingDeviceAddress = null
        pendingOpenEarphonesAfterPickerLoaded = false
        connectedDeviceAddress = ""
        mainTitle.value = ""
        batteryParams.value = BatteryParams()
        wearStatus.value = WearStatus()
        ancMode.value = NoiseControlMode.OFF
        hookConnected.value = false
        hookConnectionState = "disconnected"
        showConnectErrorDialog = false
        showDevicePicker = true
        selectedTab = MainTab.Earphones
    }

    fun onDeviceSelected(device: BluetoothDevice) {
        connectingDeviceAddress = device.address
        pendingOpenEarphonesAfterPickerLoaded = false
        showConnectErrorDialog = false
        showDevicePicker = true
        selectedTab = MainTab.Earphones
        hookConnectionState = "connecting"
        Intent(OppoPodsAction.ACTION_CONNECT_POD_REQUEST).apply {
            putExtra("device", device)
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            context.sendBroadcast(this)
        }
    }

    fun setSpatialAudioMode(mode: Int) {
        val normalizedMode = mode.coerceIn(ConfigManager.SPATIAL_AUDIO_OFF, ConfigManager.SPATIAL_AUDIO_HEAD_TRACKING)
        spatialAudioMode.value = normalizedMode
        prefs.edit().putInt("spatial_audio_mode", normalizedMode).apply()
        Intent(OppoPodsAction.ACTION_SPATIAL_AUDIO_SET).apply {
            this.putExtra("mode", normalizedMode)
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            context.sendBroadcast(this)
        }
    }

    fun setEqPreset(preset: Int) {
        eqActiveLocalId.value = 0
        eqPreset.value = preset
        Intent(OppoPodsAction.ACTION_EQ_PRESET_SET).apply {
            this.putExtra("preset", preset)
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            context.sendBroadcast(this)
        }
    }

    /** 把一条本地预设写入设备自定义槽（设备端只有这一档，多档存在模块本地）。 */
    fun applyLocalEqPreset(preset: SavedEqPreset) {
        eqActiveLocalId.value = preset.id
        Intent(OppoPodsAction.ACTION_EQ_PRESET_SAVE).apply {
            putExtra("id", preset.id)
            putExtra("name", preset.name)
            putIntegerArrayListExtra("frequencies", ArrayList(preset.frequencies))
            putIntegerArrayListExtra("gains", ArrayList(preset.gains))
            putExtra("min_value", -6)
            putExtra("max_value", 6)
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            context.sendBroadcast(this)
        }
    }

    fun selectEqPreset(id: Int) {
        if (id < 0) {
            eqLocalPresets.value.firstOrNull { it.id == id }?.let(::applyLocalEqPreset)
        } else {
            setEqPreset(id)
        }
    }

    fun persistEqPresets(list: List<SavedEqPreset>) {
        eqLocalPresets.value = list
        ConfigManager.saveSavedEqPresets(prefs, list)
    }

    fun saveEqPreset(
        id: Int,
        name: String,
        frequencies: List<Int>,
        gains: List<Int>,
        minValue: Int,
        maxValue: Int,
    ) {
        val existing = eqLocalPresets.value.firstOrNull { it.id == id }
        val targetId = existing?.id ?: ((eqLocalPresets.value.minOfOrNull { it.id } ?: 0) - 1)
        val updated = if (existing != null) {
            eqLocalPresets.value.map {
                if (it.id == id) SavedEqPreset(targetId, name, frequencies, gains) else it
            }
        } else {
            eqLocalPresets.value + SavedEqPreset(targetId, name, frequencies, gains)
        }
        persistEqPresets(updated)
        eqActiveLocalId.value = targetId
        Intent(OppoPodsAction.ACTION_EQ_PRESET_SAVE).apply {
            putExtra("id", targetId)
            putExtra("name", name)
            putIntegerArrayListExtra("frequencies", ArrayList(frequencies))
            putIntegerArrayListExtra("gains", ArrayList(gains))
            putExtra("min_value", minValue)
            putExtra("max_value", maxValue)
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            context.sendBroadcast(this)
        }
    }

    fun deleteEqPreset(entry: EqDevicePreset) {
        if (entry.id < 0) {
            persistEqPresets(eqLocalPresets.value.filterNot { it.id == entry.id })
            if (eqActiveLocalId.value == entry.id) {
                eqActiveLocalId.value = 0
                // 删除正在用的本地预设 → 让设备回到平直曲线。
                Intent(OppoPodsAction.ACTION_EQ_PRESET_DELETE).apply {
                    putExtra(
                        OppoPodsAction.EXTRA_EQ_ENTRIES_JSON,
                        Json.encodeToString(ListSerializer(EqDevicePreset.serializer()), listOf(entry)),
                    )
                    setPackage("com.android.bluetooth")
                    addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    context.sendBroadcast(this)
                }
            }
            return
        }
        Intent(OppoPodsAction.ACTION_EQ_PRESET_DELETE).apply {
            putExtra(
                OppoPodsAction.EXTRA_EQ_ENTRIES_JSON,
                Json.encodeToString(ListSerializer(EqDevicePreset.serializer()), listOf(entry)),
            )
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            context.sendBroadcast(this)
        }
    }

    fun setDualDeviceConnection(enabled: Boolean) {
        dualDeviceConnection.value = enabled
        Intent(OppoPodsAction.ACTION_DUAL_DEVICE_CONNECTION_SET).apply {
            this.putExtra("enabled", enabled)
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            context.sendBroadcast(this)
        }
    }

    fun setToneVolume(level: Int) {
        toneVolume.value = level
        Intent(OppoPodsAction.ACTION_TONE_VOLUME_SET).apply {
            this.putExtra("level", level)
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            context.sendBroadcast(this)
        }
    }

    /** 触控灵敏度（仅 GAIA）：ear 0=左 1=右，level 0=低 1=中 2=高。 */
    fun setTouchSensitivity(ear: Int, level: Int) {
        if (ear == 0) touchSensitivityLeft.value = level else touchSensitivityRight.value = level
        Intent(OppoPodsAction.ACTION_TOUCH_SENSITIVITY_SET).apply {
            putExtra(OppoPodsAction.EXTRA_TOUCH_EAR, ear)
            putExtra(OppoPodsAction.EXTRA_TOUCH_LEVEL, level)
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            context.sendBroadcast(this)
        }
    }

    /** 按键动作（仅 Mate）：keyId 1..10，action 见 FiilStatus.keyActions。 */
    fun setKeyAction(keyId: Int, action: Int) {
        val updated = if (keyActions.value.size >= 11) keyActions.value.copyOf() else IntArray(11) { -1 }
        if (keyId in 1..10) updated[keyId] = action
        keyActions.value = updated
        Intent(OppoPodsAction.ACTION_KEY_ACTION_SET).apply {
            putExtra(OppoPodsAction.EXTRA_KEY_ID, keyId)
            putExtra(OppoPodsAction.EXTRA_KEY_ACTION, action)
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            context.sendBroadcast(this)
        }
    }

    /** 低延迟三档：0=音乐 1=游戏 2=视频（cid=37, cmdId=0）。 */
    fun setLowLatencyMode(mode: Int) {
        lowLatencyMode.value = mode
        // 同步「游戏模式」开关：只有 GAME 档算开。
        gameMode.value = mode == 1
        Intent(OppoPodsAction.ACTION_LOW_LATENCY_MODE_SET).apply {
            putExtra(OppoPodsAction.EXTRA_LOW_LATENCY_MODE, mode)
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            context.sendBroadcast(this)
        }
    }

    /**
     * LDAC 开关：**真开关**，不是「点了跳系统设置页」。
     *
     * 真正的切换动作发生在蓝牙进程 [moe.chenxy.fiilpods.hook.BluetoothProcessHook] 里：
     * 它收到 [OppoPodsAction.ACTION_LDAC_SET] 后反射 `A2dpService.setCodecConfigPreference(...)`
     * 把编解码器切成 LDAC，再用 `getCodecStatus(...)` 回读真实状态，最后发
     * [OppoPodsAction.ACTION_PODS_LDAC_CHANGED] 把三态回推给这里。
     *
     * 为什么必须发给 `com.android.bluetooth`：A2dpService 只存在于蓝牙进程，模块 App 自己
     * 那份 FiilCodec 反射不到（不同进程、不同 ClassLoader），发给自己是无效的。
     * 同时发给 `com.xiaomi.bluetooth` 是因为 HyperOS 上耳机卡片偶发由该进程代理刷新。
     */
    fun setLdacEnabled(enabled: Boolean) {
        // 乐观更新：开关立刻跟手，真值以回读广播为准（失败会被 publishState 改回去）。
        ldacState.value = if (enabled) 1 else 0
        for (pkg in arrayOf("com.android.bluetooth", "com.xiaomi.bluetooth")) {
            Intent(OppoPodsAction.ACTION_LDAC_SET).apply {
                putExtra(OppoPodsAction.EXTRA_LDAC_ENABLED, enabled)
                setPackage(pkg)
                addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                context.sendBroadcast(this)
            }
        }
    }

    fun onDeviceDisconnect(device: BluetoothDevice) {
        connectingDeviceAddress = null
        pendingOpenEarphonesAfterPickerLoaded = false
        if (device.address == connectedDeviceAddress) {
            hookConnected.value = false
            hookConnectionState = "disconnected"
            connectedDeviceAddress = ""
            mainTitle.value = ""
        }
        Intent(OppoPodsAction.ACTION_DISCONNECT_POD_REQUEST).apply {
            putExtra("device", device)
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            context.sendBroadcast(this)
        }
    }

    fun onConnectedDeviceClick() {
        if (connectedDeviceAddress.isBlank() && mainTitle.value.isBlank()) return
        pendingOpenEarphonesAfterPickerLoaded = false
        hookConnected.value = true
        hookConnectionState = "connected"
        showDevicePicker = false
        selectedTab = MainTab.Earphones
    }

    fun backToDevicePicker() {
        showDevicePicker = true
    }

    fun openBluetoothSettings() {
        val action = if (bluetoothState.enabled) Settings.ACTION_BLUETOOTH_SETTINGS else BluetoothAdapter.ACTION_REQUEST_ENABLE
        Intent(action).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(this) }
                .onFailure { Toast.makeText(context, R.string.connect_failed, Toast.LENGTH_SHORT).show() }
        }
    }

    fun openDevicePicker() {
        showDevicePicker = true
        selectedTab = MainTab.Earphones
    }

    @SuppressLint("MissingPermission")
    fun openSystemHeadsetSettings() {
        val address = connectedDeviceAddress
        if (address.isBlank()) {
            Toast.makeText(context, R.string.connect_failed, Toast.LENGTH_SHORT).show()
            return
        }
        val device = runCatching {
            BluetoothAdapter.getDefaultAdapter()?.getRemoteDevice(address)
        }.getOrNull()
        if (device == null) {
            Toast.makeText(context, R.string.connect_failed, Toast.LENGTH_SHORT).show()
            return
        }
        Intent().apply {
            setClassName("com.android.settings", "com.android.settings.bluetooth.MiuiHeadsetActivity")
            putExtra("android.bluetooth.device.extra.DEVICE", device)
            putExtra("bluetoothaddress", device.address)
            putExtra("MIUI_HEADSET_SUPPORT", ConfigManager.fakeSupport())
            putExtra("COME_FROM", "MIUI_BLUETOOTH_SETTINGS")
            putExtra("DEVICE_ID", ConfigManager.fakeDeviceId())
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(this) }
                .onFailure { Toast.makeText(context, R.string.connect_failed, Toast.LENGTH_SHORT).show() }
        }
    }

    fun refreshStatus() {
        if (hookConnected.value) {
            context.sendBroadcast(Intent(OppoPodsAction.ACTION_REFRESH_STATUS).apply {
                setPackage("com.android.bluetooth")
                addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            })
        }
    }

    fun savePodImages(
        address: String,
        name: String,
        images: Map<PodImageResource, Uri?>,
        clearedImages: Set<PodImageResource>,
    ) {
        earphonePrefs.value = PodImagePrefs.saveImages(context, prefs, xposedService, address, name, images, clearedImages)
    }

    fun savePodImageBytes(address: String, name: String, images: Map<PodImageResource, ByteArray>) {
        earphonePrefs.value = PodImagePrefs.saveImageBytes(context, prefs, xposedService, address, name, images)
    }

    fun restartScopes(packages: List<String>) {
        if (packages.isEmpty() || restartingScopes) return
        restartingScopes = true
        coroutineScope.launch {
            val success = withContext(Dispatchers.IO) {
                RootManager.restartPackages(packages)
            }
            restartingScopes = false
            showRestartScopeDialog = false
            if (success && "com.android.bluetooth" in packages) {
                clearPodConnectionState()
            }
            Toast.makeText(
                context,
                if (success) R.string.restart_scope_success else R.string.restart_scope_failed,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val navContent: NavEntryBuilder.() -> Unit = {
        entry<Screen.Main> {
            MainTabsScaffold(
                tabs = tabs,
                selectedTab = selectedTab,
                onTabSelected = { selectedTab = it },
                floatingBottomBar = floatingBottomBar.value,
                blurBottomBar = blurBottomBar.value,
                backdrop = backdrop,
                backgroundColor = backgroundColor,
                overlayBottomBar = overlayBottomBar,
                pageBottomContentPadding = pageBottomContentPadding,
                xposedService = xposedService,
                bluetoothServiceResponsive = bluetoothServiceResponsive,
                bluetoothEnabled = bluetoothState.enabled,
                bondedDeviceCount = bluetoothState.bondedCount,
                onBluetoothStatusClick = { openBluetoothSettings() },
                onPairedBluetoothClick = { openDevicePicker() },
                showEarphoneDetail = showEarphoneDetail,
                mainTitle = mainTitle.value,
                displayTitle = displayTitle,
                connectedEarType = connectedEarType.intValue,
                connectedDeviceName = mainTitle.value,
                displayBattery = displayBattery,
                displayWearStatus = displayWearStatus,
                displayAnc = displayAnc,
                onAncModeChange = { setAncMode(it) },
                smartAncLevel = smartAncLevel.value,
                displayTransparencyVocalEnhancement = displayTransparencyVocalEnhancement,
                onTransparencyVocalEnhancementChange = { setTransparencyVocalEnhancement(it) },
                displayGameMode = displayGameMode,
                gameModeSupported = displayCapabilities.gameModeSupported,
                onGameModeChange = { setGameMode(it) },
                spatialAudioMode = spatialAudioMode.value,
                onSpatialAudioModeChange = { setSpatialAudioMode(it) },
                equalizerVisible = displayCapabilities.eqPresets.isNotEmpty() ||
                    displayCapabilities.customEqSupported,
                dualDeviceSupported = displayCapabilities.dualDeviceSupported,
                onOpenEqualizer = { backStack.add(Screen.Equalizer) },
                onOpenTouchKeys = { backStack.add(Screen.TouchKeys) },
                displayDualDeviceConnection = displayDualDeviceConnection,
                onDualDeviceConnectionChange = { setDualDeviceConnection(it) },
                toneVolume = toneVolume.value,
                onToneVolumeChange = { setToneVolume(it) },
                lowLatencyMode = lowLatencyMode.value,
                onLowLatencyModeChange = { setLowLatencyMode(it) },
                ldacState = ldacState.value,
                // 显示与否按**机型能力**判，不按 A2DP 反射结果判 —— 后者是个自锁：
                // 耳机不开 LDAC，A2DP 就不声明该能力，于是永远读不到、开关永远不显示。
                ldacSupported = FiilModels.supportsLdac(connectedEarType.intValue),
                ldacKnown = ldacKnown.value,
                ldacUnlocked = ldacUnlocked.value,
                ldacUnlockKnown = ldacUnlockKnown.value,
                onLdacChange = { setLdacEnabled(it) },
                spatialAudioSupported = displayCapabilities.spatialAudioSupported,
                spatialSoundSupported = displayCapabilities.spatialSoundSwitchSupported,
                adaptiveModeEnabled = displayCapabilities.adaptiveSupported,
                earphonePrefs = earphonePrefs.value,
                connectedDeviceAddress = connectedDeviceAddress,
                connectingDeviceAddress = connectingDeviceAddress,
                showConnectErrorDialog = showConnectErrorDialog,
                onDeviceSelected = { onDeviceSelected(it) },
                onConnectedDeviceClick = { onConnectedDeviceClick() },
                onDeviceDisconnect = { onDeviceDisconnect(it) },
                onDismissConnectError = { showConnectErrorDialog = false },
                desktopIconHidden = desktopIconHidden,
                onDesktopIconHiddenChange = {
                    desktopIconHidden.value = it
                    setLauncherIconHidden(context, it)
                },
                logLevel = logLevel,
                onLogLevelChange = {
                    logLevel.value = it
                    ConfigManager.updateLogLevel(prefs, xposedService, it)
                    broadcastConfigChanged(context, "com.android.bluetooth")
                    broadcastConfigChanged(context, "com.milink.service")
                    broadcastConfigChanged(context, "com.xiaomi.bluetooth")
                },
                islandMode = islandMode,
                onIslandModeChange = {
                    islandMode.value = it
                    ConfigManager.updateIslandMode(prefs, xposedService, it)
                    broadcastConfigChanged(context, "com.android.bluetooth")
                    broadcastConfigChanged(context, "com.xiaomi.bluetooth")
                },
                focusNotification = focusNotification,
                onFocusNotificationChange = {
                    focusNotification.value = it
                    ConfigManager.updateFocusNotification(prefs, xposedService, it)
                    broadcastConfigChanged(context, "com.xiaomi.bluetooth")
                },
                islandShowTimings = islandShowTimings,
                onIslandShowTimingsChange = {
                    islandShowTimings.value = it
                    ConfigManager.updateIslandShowTimings(prefs, xposedService, it)
                    broadcastConfigChanged(context, "com.android.bluetooth")
                },
                appLanguage = appLanguage,
                onAppLanguageChange = {
                    appLanguage.value = it
                    onAppLanguageChange(it)
                },
                autoGameMode = autoGameMode,
                onAutoGameModeChange = {
                    autoGameMode.value = it
                    ConfigManager.updateAutoGameMode(prefs, xposedService, it)
                    // ⚠ v3.3.1：这里原来发 ACTION_AUTO_GAME_MODE_CHANGED，但蓝牙进程
                    // 从来没有注册过这个 action（registerReceiver 的过滤器里没有），
                    // 等于开关只写了 prefs、运行中的 AutoGameModeRuntime 直到重启才读到。
                    // 改发模块统一的 CONFIG_CHANGED，接收端会 refreshAutoGameModeConfig()。
                    broadcastConfigChanged(context, "com.android.bluetooth")
                },
                milinkCardFeatures = milinkCardFeatures,
                onMilinkCardFeaturesChange = {
                    milinkCardFeatures.value = it
                    ConfigManager.updateMilinkCardFeatures(prefs, xposedService, it)
                    broadcastConfigChanged(context, "com.milink.service")
                },
                notificationClickAction = notificationClickAction,
                onNotificationClickActionChange = {
                    notificationClickAction.value = it
                    ConfigManager.updateNotificationClickAction(prefs, xposedService, it)
                    broadcastConfigChanged(context, "com.xiaomi.bluetooth")
                },
                moreClickAction = moreClickAction,
                onMoreClickActionChange = {
                    moreClickAction.value = it
                    ConfigManager.updateMoreClickAction(prefs, xposedService, it)
                },
                onOpenRfcommDebug = { backStack.add(Screen.RfcommDebug) },
                fakeDeviceId = fakeDeviceId,
                onFakeDeviceIdChange = {
                    fakeDeviceId.value = it
                    ConfigManager.updateFakeDeviceId(prefs, xposedService, it)
                    broadcastConfigChanged(context, "com.android.bluetooth")
                    broadcastConfigChanged(context, "com.android.settings")
                    broadcastConfigChanged(context, "com.milink.service")
                    broadcastConfigChanged(context, "com.xiaomi.bluetooth")
                },
                onOpenTheme = { backStack.add(Screen.Theme) },
                onOpenAbout = { backStack.add(Screen.About) },
                showRestartScopeDialog = showRestartScopeDialog,
                restartingScopes = restartingScopes,
                onShowRestartScopeDialog = { showRestartScopeDialog = true },
                onDismissRestartScopeDialog = { showRestartScopeDialog = false },
                onRestartScopes = { restartScopes(it) },
                onBackToDevicePicker = { backToDevicePicker() },
                onOpenSystemHeadsetSettings = { openSystemHeadsetSettings() },
                onSavePodImages = { address, name, images, clearedImages ->
                    savePodImages(address, name, images, clearedImages)
                },
                onSavePodImageBytes = { address, name, images -> savePodImageBytes(address, name, images) },
            )
        }
        entry<Screen.About> {
            val aboutScrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())

            Scaffold(
                topBar = {
                    TopAppBar(
                        title = stringResource(R.string.about),
                        largeTitle = stringResource(R.string.about),
                        scrollBehavior = aboutScrollBehavior,
                        navigationIcon = {
                            IconButton(onClick = { backStack.removeLast() }) {
                                Icon(imageVector = MiuixIcons.Back, contentDescription = "Back")
                            }
                        }
                    )
                }
            ) { padding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(backgroundColor)
                        .padding(padding),
                ) {
                    AboutPage(
                        modifier = Modifier
                            .overScrollVertical()
                            .nestedScroll(aboutScrollBehavior.nestedScrollConnection),
                        contentPadding = PaddingValues(bottom = pageBottomContentPadding),
                    )
                }
            }
        }
        entry<Screen.Theme> {
            val themeScrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())

            Scaffold(
                topBar = {
                    TopAppBar(
                        title = stringResource(R.string.theme_title),
                        largeTitle = stringResource(R.string.theme_title),
                        scrollBehavior = themeScrollBehavior,
                        navigationIcon = {
                            IconButton(onClick = { backStack.removeLast() }) {
                                Icon(imageVector = MiuixIcons.Back, contentDescription = "Back")
                            }
                        }
                    )
                }
            ) { padding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(backgroundColor)
                        .padding(padding),
                ) {
                    ThemeSettingsPage(
                        modifier = Modifier
                            .overScrollVertical()
                            .nestedScroll(themeScrollBehavior.nestedScrollConnection),
                        contentPadding = PaddingValues(bottom = pageBottomContentPadding),
                        themeMode = themeMode,
                        onThemeModeChange = onThemeModeChange,
                        accentMode = accentMode,
                        onAccentModeChange = onAccentModeChange,
                        floatingBottomBar = floatingBottomBar,
                        onFloatingBottomBarChange = onFloatingBottomBarChange,
                        blurBottomBar = blurBottomBar,
                        onBlurBottomBarChange = onBlurBottomBarChange,
                    )
                }
            }
        }
        entry<Screen.Equalizer> {
            val equalizerScrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = stringResource(R.string.eq_preset_title),
                        largeTitle = stringResource(R.string.eq_preset_title),
                        scrollBehavior = equalizerScrollBehavior,
                        navigationIcon = {
                            IconButton(onClick = { backStack.removeLast() }) {
                                Icon(imageVector = MiuixIcons.Back, contentDescription = "Back")
                            }
                        },
                    )
                },
            ) { padding ->
                EqualizerPage(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(backgroundColor)
                        .overScrollVertical()
                        .nestedScroll(equalizerScrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(
                        top = padding.calculateTopPadding(),
                        bottom = pageBottomContentPadding,
                    ),
                    builtInPresets = displayCapabilities.eqPresets,
                    devicePresets = eqDevicePresets.value + eqLocalPresets.value.map {
                        EqDevicePreset(
                            id = it.id,
                            name = it.name,
                            frequencies = it.frequencies,
                            gains = it.gains,
                        )
                    },
                    selectedId = if (eqActiveLocalId.value != 0) eqActiveLocalId.value else eqPreset.value,
                    customEqSupported = displayCapabilities.customEqSupported,
                    customEqFrequencies = displayCapabilities.customEqFrequencies,
                    customEqMaxPresets = 0,
                    onSelectPreset = ::selectEqPreset,
                    onSavePreset = ::saveEqPreset,
                    onDeletePreset = ::deleteEqPreset,
                )
            }
        }
        entry<Screen.TouchKeys> {
            val touchKeysScrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = stringResource(R.string.touch_keys_title),
                        largeTitle = stringResource(R.string.touch_keys_title),
                        scrollBehavior = touchKeysScrollBehavior,
                        navigationIcon = {
                            IconButton(onClick = { backStack.removeLast() }) {
                                Icon(imageVector = MiuixIcons.Back, contentDescription = "Back")
                            }
                        },
                    )
                },
            ) { padding ->
                TouchKeysPage(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(backgroundColor)
                        .overScrollVertical()
                        .nestedScroll(touchKeysScrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(
                        top = padding.calculateTopPadding(),
                        bottom = pageBottomContentPadding,
                    ),
                    isMate = isMateDialect.value,
                    touchLeft = touchSensitivityLeft.value,
                    touchRight = touchSensitivityRight.value,
                    keyActions = keyActions.value.toList(),
                    onTouchSensitivityChange = ::setTouchSensitivity,
                    onKeyActionChange = ::setKeyAction,
                )
            }
        }
        entry<Screen.RfcommDebug> {
            val rfcommScrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())
            var clearRfcommLogsRequest by remember { mutableIntStateOf(0) }

            Scaffold(
                topBar = {
                    TopAppBar(
                        title = "RFCOMM 调试",
                        largeTitle = "RFCOMM 调试",
                        scrollBehavior = rfcommScrollBehavior,
                        navigationIcon = {
                            IconButton(onClick = { backStack.removeLast() }) {
                                Icon(imageVector = MiuixIcons.Back, contentDescription = "Back")
                            }
                        },
                        actions = {
                            IconButton(onClick = { clearRfcommLogsRequest++ }) {
                                Icon(imageVector = MiuixIcons.Delete, contentDescription = "Clear logs")
                            }
                        }
                    )
                }
            ) { padding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(backgroundColor)
                        .padding(padding),
                ) {
                    RfcommDebugPage(
                        modifier = Modifier.nestedScroll(rfcommScrollBehavior.nestedScrollConnection),
                        contentPadding = PaddingValues(0.dp),
                        clearRequest = clearRfcommLogsRequest,
                    )
                }
            }
        }
    }

    NavDisplay(
        backStack = backStack,
        onBack = {
            if (backStack.size > 1) {
                backStack.removeLast()
            } else {
                (context as? Activity)?.finish()
            }
        },
        content = navContent,
    )
}

@Composable
fun appBackground(): Color = MiuixTheme.colorScheme.surface

private data class BluetoothSummary(
    val enabled: Boolean,
    val bondedCount: Int,
)

private fun readBluetoothState(context: Context): BluetoothSummary {
    val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    return runCatching {
        BluetoothSummary(
            enabled = adapter?.isEnabled == true,
            bondedCount = adapter?.bondedDevices?.size ?: 0,
        )
    }.getOrDefault(BluetoothSummary(enabled = false, bondedCount = 0))
}

private fun wearStateFromExtra(value: Int): WearState? {
    return WearState.fromValue(value)
}

/**
 * 从 `ACTION_PODS_BATTERY_CHANGED` 的纯 int extras 重建电量。
 *
 * 背景：`status` 那条 Parcelable 在两端模块版本不一致时会抛 BadParcelableException
 * （典型场景：蓝牙进程里还跑着 R8 混淆过的旧 release 注入代码，写进去的类名是 `zd`，
 * 而新装的 debug UI 里没有 `zd`）。为了不让界面既崩又空，发送端会同时带上
 * `battery_left/right/case` 三个 int，这里用它们重建。
 *
 * 三个 key 全缺失时返回 null（表示这条广播不带兜底通道，保持上一次显示）。
 */
private fun rebuildBatteryFromInts(intent: Intent): BatteryParams? {
    if (!intent.hasExtra(OppoCompatBridge.EXTRA_BATTERY_LEFT) &&
        !intent.hasExtra(OppoCompatBridge.EXTRA_BATTERY_RIGHT) &&
        !intent.hasExtra(OppoCompatBridge.EXTRA_BATTERY_CASE)
    ) {
        return null
    }
    fun pod(level: Int, charging: Boolean): PodParams = PodParams(
        battery = level.coerceAtLeast(0),
        isCharging = charging && level >= 0,
        isConnected = level >= 0,
        rawStatus = level.coerceAtLeast(0),
    )
    val charging = intent.getIntExtra(OppoCompatBridge.EXTRA_BATTERY_CHARGING, 0) == 1
    val headphones = intent.getIntExtra(OppoCompatBridge.EXTRA_BATTERY_HEADPHONES, 0) == 1
    val left = pod(intent.getIntExtra(OppoCompatBridge.EXTRA_BATTERY_LEFT, -1), charging)
    return if (headphones) {
        // 头戴式只有整体电量：右耳/盒留空，PodStatus 会切成单列。
        BatteryParams(left = left, right = null, case = null, headphones = true)
    } else {
        BatteryParams(
            left = left,
            right = pod(intent.getIntExtra(OppoCompatBridge.EXTRA_BATTERY_RIGHT, -1), charging),
            // 0x0306 是耳机整体充电位，盒电不跟着点亮。
            case = pod(intent.getIntExtra(OppoCompatBridge.EXTRA_BATTERY_CASE, -1), false),
            headphones = false,
        )
    }
}

private fun sendBluetoothModuleBroadcast(context: Context, action: String) {
    listOf("com.android.bluetooth", "com.xiaomi.bluetooth").forEach { packageName ->
        Intent(action).apply {
            setPackage(packageName)
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            context.sendBroadcast(this)
        }
    }
}

/**
 * 桌面图标的组件标识。
 *
 * ⚠️ v3.1.0 之后 applicationId 与 Kotlin 包名**不再相同**：
 * applicationId = `io.github.fnkg9527.fiilpods`，而类全名仍是
 * `moe.chenxy.fiilpods.LauncherActivity`（namespace 没动）。
 * 所以这里必须用两参构造 `ComponentName(package, class)` 把两边分别写清楚 ——
 * 单参的 `ComponentName(context, cls)` 虽然也能工作，但看不出哪个是包名，容易被人「顺手统一」改坏。
 */
private fun launcherComponent(context: Context): ComponentName =
    ComponentName(context.packageName, "moe.chenxy.fiilpods.LauncherActivity")

private fun isLauncherIconHidden(context: Context): Boolean {
    val component = launcherComponent(context)
    val state = context.packageManager.getComponentEnabledSetting(component)
    return state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
}

private fun setLauncherIconHidden(context: Context, hidden: Boolean) {
    val component = launcherComponent(context)
    val state = if (hidden) {
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    } else {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    }
    context.packageManager.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
}

/**
 * 通知指定进程「配置变了」，让它重读一次远端 SharedPreferences。
 *
 * ⚠️ 这里必须**同时**发两个 action：
 * - [OppoPodsAction.ACTION_CONFIG_CHANGED]（`chen.action.oppopods.config_changed`）
 * - [FiilAction.ACTION_CONFIG_CHANGED]（`io.github.fnkg9527.fiilpods.action.CONFIG_CHANGED`）
 *
 * 历史上两个常量各写了一半：发送端用 OppoPodsAction 的版本，而
 * `BluetoothProcessHook` / `SettingsHook` / `MiLinkServiceHook` 三个接收端注册的都是
 * FiilAction 的版本 —— 两边字符串永远不相等，于是配置热更新这条链路**从来没通过**，
 * 用户改完设置必须重启进程（或重启手机）才生效。两个都发是最小改动且不可能再错配。
 */
private fun broadcastConfigChanged(context: Context, packageName: String) {
    for (action in arrayOf(
        OppoPodsAction.ACTION_CONFIG_CHANGED,
        moe.chenxy.fiilpods.pods.FiilAction.ACTION_CONFIG_CHANGED,
    )) {
        Intent(action).apply {
            setPackage(packageName)
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            context.sendBroadcast(this)
        }
    }
}
