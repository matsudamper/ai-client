package net.matsudamper.gptclient.viewmodel

/**
 * 直前の録音で追加した範囲。
 *
 * @property startPcmByte 録音のうち、追加した音声の開始位置
 * @property startTextIndex [text] のうち、追加した文章の開始位置
 */
internal data class LastVoiceInput(
    val startPcmByte: Long,
    val startTextIndex: Int,
    val text: String,
) {
    /** 録音前からある文章を手動で編集しても、追加した文章だけを消せるように開始位置をずらす */
    fun follow(editedText: String): LastVoiceInput {
        if (editedText == text) return this
        val prefixLength = text.commonPrefixWith(editedText).length
        val maxSuffixLength = minOf(text.length, editedText.length) - prefixLength
        val suffixLength = text.commonSuffixWith(editedText).length.coerceAtMost(maxSuffixLength)
        val editedEndIndex = text.length - suffixLength
        val newStartTextIndex = when {
            prefixLength >= startTextIndex -> startTextIndex
            editedEndIndex <= startTextIndex -> startTextIndex + editedText.length - text.length
            else -> editedText.length - suffixLength
        }
        return copy(startTextIndex = newStartTextIndex, text = editedText)
    }

    fun getTextWithoutInput(): String = text.take(startTextIndex)
}
