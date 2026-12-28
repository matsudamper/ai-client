package net.matsudamper.gptclient.viewmodel

/**
 * 確定した範囲。ここまでの文章と音声は、文章修正の対象にしない。
 *
 * @property pcmByteCount 録音のうち、確定した音声の長さ
 * @property textEnd 確定した文章の終わりの位置
 */
internal data class VoiceInputLock(
    val pcmByteCount: Long,
    val textEnd: TextBoundary,
) {
    fun follow(editedText: String): VoiceInputLock = copy(textEnd = textEnd.follow(editedText))

    companion object {
        val None = VoiceInputLock(pcmByteCount = 0, textEnd = TextBoundary(index = 0, text = ""))
    }
}
