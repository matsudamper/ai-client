package net.matsudamper.gptclient.voice

import java.io.File
import kotlinx.coroutines.flow.Flow

interface VoiceAudioPlayer {
    /**
     * 再生位置(ミリ秒)を流し、最後まで再生すると完了する。
     * 収集をやめると再生も終了する。
     */
    fun play(file: File, startPositionMillis: Long): Flow<Long>
}
