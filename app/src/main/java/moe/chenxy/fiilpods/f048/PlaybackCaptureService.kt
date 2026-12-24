package moe.chenxy.fiilpods.f048

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder

/**
 * Android 14+ (API 34-36) 强要求的 MediaProjection 前台保活服务：
 * 必须先 startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) 后才能调用
 * MediaProjectionManager.getMediaProjection()，并在用户切到 YouTube / 浏览器时保持后台持续同声传译。
 */
class PlaybackCaptureService : Service() {

    companion object {
        private const val CHANNEL_ID = "f048_playback_capture"
        private const val NOTIF_ID = 48021
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        @Volatile
        var activeProjection: MediaProjection? = null
            private set

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, PlaybackCaptureService::class.java).apply {
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            runCatching { activeProjection?.stop() }
            activeProjection = null
            runCatching { context.stopService(Intent(context, PlaybackCaptureService::class.java)) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        val notif = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("FIIL GS Links 同声传译运行中")
            .setContentText("正在捕获手机播放声音（YouTube/媒体）并实时翻译到耳机")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        val code = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (code == Activity.RESULT_OK && data != null) {
            runCatching { activeProjection?.stop() }
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val proj = runCatching { mpm.getMediaProjection(code, data) }.getOrNull()
            activeProjection = proj
            if (proj != null) {
                SimultaneousInterpreter.startWithPlaybackCapture(applicationContext, proj)
            } else {
                SimultaneousInterpreter.reportExternalError("获取系统音频捕获权限失败，请重试")
                stopSelf()
            }
        } else {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        runCatching { activeProjection?.stop() }
        activeProjection = null
        super.onDestroy()
    }

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "同声传译内录保活",
                NotificationManager.IMPORTANCE_LOW,
            )
            nm.createNotificationChannel(ch)
        }
    }
}
