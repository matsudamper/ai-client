package net.matsudamper.gptclient.voice

import kotlinx.coroutines.flow.Flow

interface VoiceAudioRecorder {
    /**
     * OS のデフォルトの入力デバイスで録音し、[VoiceAudioFormat] の PCM を流し続ける。
     * 収集をやめると録音も終了する。
     */
    fun record(): Flow<ByteArray>
}
