package net.matsudamper.gptclient.viewmodel

/**
 * 確定した範囲。確定した文章と音声は、文章修正の対象にしない。
 *
 * @property pcmByteCount 録音のうち、確定した音声の長さ
 * @property unlockedText まだ確定していない文章。前後の文章は確定している
 */
internal data class VoiceInputLock(
    val pcmByteCount: Long,
    val unlockedText: TextSpan,
) {
    fun follow(editedText: String): VoiceInputLock = copy(unlockedText = unlockedText.follow(editedText))

    companion object {
        val None = VoiceInputLock(pcmByteCount = 0, unlockedText = TextSpan(start = 0, end = 0, text = ""))
    }
}
