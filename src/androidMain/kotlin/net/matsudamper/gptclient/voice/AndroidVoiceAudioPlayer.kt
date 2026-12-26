package net.matsudamper.gptclient.voice

import android.media.AudioAttributes
import android.media.MediaPlayer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

class AndroidVoiceAudioPlayer : VoiceAudioPlayer {
    override fun play(file: File, startPositionMillis: Long): Flow<Long> = flow {
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            player.setDataSource(file.absolutePath)
            player.prepare()
            player.seekTo(startPositionMillis, MediaPlayer.SEEK_CLOSEST)
            player.start()
            while (player.isPlaying) {
                emit(player.currentPosition.toLong())
                delay(POSITION_INTERVAL_MILLIS)
            }
        } finally {
            player.release()
        }
    }.flowOn(Dispatchers.IO)

    private companion object {
        private const val POSITION_INTERVAL_MILLIS = 100L
    }
}
