package net.matsudamper.gptclient.voice

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import net.matsudamper.gptclient.GPT_CLIENT_NOTIFICATION_CHANNEL_ID

/** 画面消灯中やバックグラウンドではマイクの入力が無音になるため、録音中だけフォアグラウンドサービスを動かす */
class VoiceRecordingService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val contentIntent = packageManager.getLaunchIntentForPackage(packageName)?.let { launchIntent ->
            PendingIntent.getActivity(this, 0, launchIntent, PendingIntent.FLAG_IMMUTABLE)
        }
        val notification = NotificationCompat.Builder(this, GPT_CLIENT_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("音声入力")
            .setContentText("録音中...")
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setSilent(true)
            .build()
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
        )
        return START_NOT_STICKY
    }

    companion object {
        private const val NOTIFICATION_ID = 0x564F4943

        // startForegroundService は startForeground より先に停止するとクラッシュするため、前面にいる録音開始時に startService で起動する
        fun start(context: Context) {
            context.startService(Intent(context, VoiceRecordingService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, VoiceRecordingService::class.java))
        }
    }
}
