package net.matsudamper.gptclient.util

private const val MAX_CAUSE_DEPTH = 5
private const val MAX_STACK_FRAME_COUNT = 3

/**
 * 画面に出たメッセージだけで原因を追えるように、例外の型名と cause の連鎖まで含めた文字列にする。
 * message が null の例外だと「エラーが発生しました」しか残らず、何が起きたか調べられないため。
 * NullPointerException のように型名だけでは発生箇所が分からないものがあるので、先頭のスタックフレームも含める。
 */
fun Throwable.toDetailMessage(): String {
    return generateSequence(this) { throwable -> throwable.cause?.takeIf { it !== throwable } }
        .take(MAX_CAUSE_DEPTH)
        .mapIndexed { index, throwable ->
            val prefix = if (index == 0) "" else "Caused by: "
            val name = throwable::class.simpleName ?: "Throwable"
            val header = when (val message = throwable.message?.takeIf { it.isNotBlank() }) {
                null -> "$prefix$name"
                else -> "$prefix$name: $message"
            }
            listOf(header)
                .plus(throwable.topStackFrames())
                .joinToString("\n")
        }
        .joinToString("\n")
}

/**
 * stackTraceToString は cause や suppressed のトレースも連結して返すが、自身のフレームがそれらより先に並ぶため、
 * 先頭から取れば自身の発生箇所になる。
 * 先頭の toString() 部分はメッセージ由来で任意の文字列を含みうるので、境界判定の前に取り除く。
 */
private fun Throwable.topStackFrames(): List<String> {
    return stackTraceToString()
        .removePrefix(toString())
        .lineSequence()
        .map { it.trim() }
        .takeWhile { !it.startsWith("Caused by:") && !it.startsWith("Suppressed:") }
        .filter { it.startsWith("at ") }
        .take(MAX_STACK_FRAME_COUNT)
        .map { "  $it" }
        .toList()
}
