package net.matsudamper.gptclient.viewmodel

/** [text] の中の [index] の位置にある境目。文章が編集されても、同じ箇所を指し続ける */
internal data class TextBoundary(
    val index: Int,
    val text: String,
) {
    val textBefore: String get() = text.take(index)
    val textAfter: String get() = text.drop(index)

    fun follow(editedText: String): TextBoundary {
        if (editedText == text) return this
        val prefixLength = text.commonPrefixWith(editedText).length
        val maxSuffixLength = minOf(text.length, editedText.length) - prefixLength
        val suffixLength = text.commonSuffixWith(editedText).length.coerceAtMost(maxSuffixLength)
        val editedEndIndex = text.length - suffixLength
        val newIndex = when {
            prefixLength >= index -> index
            editedEndIndex <= index -> index + editedText.length - text.length
            else -> editedText.length - suffixLength
        }
        return TextBoundary(index = newIndex, text = editedText)
    }
}
