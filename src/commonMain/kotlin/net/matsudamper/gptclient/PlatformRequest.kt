package net.matsudamper.gptclient

interface PlatformRequest {
    val isShareTextSupported: Boolean

    suspend fun readImageData(uri: String): ImageData?
    suspend fun isImageReadable(uri: String): Boolean
    fun openLink(url: String)

    /**
     * @return 削除が成功したか
     */
    suspend fun deleteFile(uri: String): Boolean
    fun showToast(text: String)
    fun copyToClipboard(text: String)

    /** 共有先のアプリを選ぶ画面を開く。[isShareTextSupported] が false の場合は何もしない */
    fun shareText(text: String)

    /**
     * 他のアプリから共有された画像を、アプリ内に複製した参照文字列を返します。画像として読み込めない場合は null
     *
     * 共有元のアプリが同じ参照文字列を別の画像に使い回したり、読み取り権限が失われたりしても影響を受けないようにします。
     */
    suspend fun importSharedImage(uri: String): String?

    /**
     * 画像を必要に応じて切り抜き、指定フォーマットで保存した参照文字列を返します。
     *
     * @param uri 変換対象画像のプラットフォーム依存参照文字列
     * @param cropRect 切り抜き範囲。null の場合は元画像全体を使います
     * @param imageFormat 出力フォーマット
     * @return 変換後画像のプラットフォーム依存参照文字列。失敗した場合は null
     */
    suspend fun prepareImage(
        uri: String,
        cropRect: CropRect?,
        imageFormat: ImageFormat,
    ): String?

    /**
     * 画像切り抜き用の矩形を表します。
     * すべての値は 0.0 から 1.0 の相対座標です。
     */
    data class CropRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

    data class ImageData(
        val bytes: ByteArray,
        val mimeType: String,
    )

    fun createNotificationChannel(channelId: String)
}
