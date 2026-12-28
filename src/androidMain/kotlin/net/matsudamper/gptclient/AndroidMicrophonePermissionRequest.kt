package net.matsudamper.gptclient

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.Channel

class AndroidMicrophonePermissionRequest(private val activity: ComponentActivity) : MicrophonePermissionRequest {
    private val launcher = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        resultChannel.trySend(granted)
    }

    override suspend fun request(): Boolean {
        val alreadyGranted = ContextCompat.checkSelfPermission(
            activity,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (alreadyGranted) return true

        resultChannel.tryReceive()
        launcher.launch(Manifest.permission.RECORD_AUDIO)
        return resultChannel.receive()
    }

    private companion object {
        // 許可ダイアログの表示中に Activity が再生成されると、結果は新しい Activity 側に届く
        private val resultChannel = Channel<Boolean>(Channel.CONFLATED)
    }
}
