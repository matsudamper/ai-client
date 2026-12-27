package net.matsudamper.gptclient.usecase

object TranscriptJoiner {
    /** 発話ごとに届く文章を繋げる。単語を空白で区切る言語同士の境目にだけ空白を補う */
    fun join(preceding: String, following: String): String {
        val precedingLast = preceding.lastOrNull() ?: return following.trimStart()
        val followingFirst = following.firstOrNull() ?: return preceding
        val needsSpace = precedingLast.belongsToSpacedText() && followingFirst.belongsToSpacedText()
        return if (needsSpace) "$preceding $following" else "$preceding$following"
    }

    private fun Char.belongsToSpacedText(): Boolean {
        if (isWhitespace()) return false
        return when (Character.UnicodeScript.of(code)) {
            Character.UnicodeScript.HIRAGANA,
            Character.UnicodeScript.KATAKANA,
            Character.UnicodeScript.HAN,
            Character.UnicodeScript.THAI,
            Character.UnicodeScript.LAO,
            Character.UnicodeScript.KHMER,
            Character.UnicodeScript.MYANMAR,
            -> false

            // 「、」「。」や全角記号はどの文字体系にも属さないため、ブロックで判定する
            else -> when (Character.UnicodeBlock.of(this)) {
                Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION,
                Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS,
                -> false

                else -> true
            }
        }
    }
}
