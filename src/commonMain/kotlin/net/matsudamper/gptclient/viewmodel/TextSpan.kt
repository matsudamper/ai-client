package net.matsudamper.gptclient.viewmodel

/** [text] の中の [start] から [end] までの範囲。文章が編集されても同じ箇所を指し続け、範囲の端に入力された文章は範囲に含める */
internal data class TextSpan(
    val start: Int,
    val end: Int,
    val text: String,
) {
    val textBefore: String get() = text.take(start)
    val textInside: String get() = text.substring(start, end)
    val textAfter: String get() = text.drop(end)

    fun follow(editedText: String): TextSpan {
        if (editedText == text) return this
        val prefixLength = text.commonPrefixWith(editedText).length
        val maxSuffixLength = minOf(text.length, editedText.length) - prefixLength
        val suffixLength = text.commonSuffixWith(editedText).length.coerceAtMost(maxSuffixLength)
        val editedEndIndex = text.length - suffixLength
        val lengthDifference = editedText.length - text.length
        val newStart = when {
            prefixLength >= start -> start
            editedEndIndex <= start -> start + lengthDifference
            else -> editedText.length - suffixLength
        }
        val newEnd = when {
            editedEndIndex <= end -> end + lengthDifference
            prefixLength >= end -> end
            else -> editedText.length - suffixLength
        }
        return TextSpan(start = newStart, end = newEnd, text = editedText)
    }

    /** 範囲の中だけが変わった [replacedText] に合わせる。範囲の外も変わっている場合は、変更箇所から推定する */
    fun followInsideReplacement(replacedText: String): TextSpan {
        val newEnd = replacedText.length - textAfter.length
        val onlyInsideReplaced = start <= newEnd && replacedText.startsWith(textBefore) && replacedText.endsWith(textAfter)
        return if (onlyInsideReplaced) {
            TextSpan(start = start, end = newEnd, text = replacedText)
        } else {
            follow(replacedText)
        }
    }
}
