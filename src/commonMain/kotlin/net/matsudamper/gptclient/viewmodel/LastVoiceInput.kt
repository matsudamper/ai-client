package net.matsudamper.gptclient.viewmodel

/**
 * 直前の録音で追加した範囲。
 *
 * @property startPcmByte 録音のうち、追加した音声の開始位置
 * @property textStart 追加した文章の開始位置
 */
internal data class LastVoiceInput(
    val startPcmByte: Long,
    val textStart: TextBoundary,
) {
    fun follow(editedText: String): LastVoiceInput = copy(textStart = textStart.follow(editedText))
}
