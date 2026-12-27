package net.matsudamper.gptclient.voice

import java.io.File

/** 録音した WAV を、通信量を減らすために圧縮する */
interface VoiceAudioEncoder {
    val mimeType: String
    val fileExtension: String

    suspend fun encode(wavFile: File, outputFile: File)
}
