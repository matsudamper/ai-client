package net.matsudamper.gptclient

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.widget.Toast
import androidx.core.net.toFile
import androidx.core.net.toUri
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AndroidPlatformRequest(private val context: Context) : PlatformRequest {
    override val isShareTextSupported: Boolean = true

    override suspend fun readImageData(uri: String): PlatformRequest.ImageData? {
        return withContext(Dispatchers.IO) {
            val parsedUri = uri.toUri()
            val bytes = try {
                context.contentResolver.openInputStream(parsedUri)?.use { input -> input.readBytes() }
            } catch (_: FileNotFoundException) {
                null
            } ?: return@withContext null

            val mimeType = resolveMimeType(parsedUri) ?: return@withContext null

            PlatformRequest.ImageData(
                bytes = bytes,
                mimeType = mimeType,
            )
        }
    }

    override suspend fun isImageReadable(uri: String): Boolean {
        return withContext(Dispatchers.IO) {
            val parsedUri = uri.toUri()
            runCatching {
                context.contentResolver.openInputStream(parsedUri)?.use { true } == true &&
                    resolveMimeType(parsedUri) != null
            }.getOrDefault(false)
        }
    }

    override fun openLink(url: String) {
        context.startActivity(
            Intent(
                Intent.ACTION_VIEW,
                url.toUri(),
            ).also { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) },
        )
    }

    override suspend fun deleteFile(uri: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val parsedUri = uri.toUri()
            when (parsedUri.scheme) {
                "file" -> parsedUri.toFile().delete()
                else -> context.contentResolver.delete(parsedUri, null, null) > 0
            }
        }.getOrNull() == true
    }

    override fun showToast(text: String) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }

    override fun copyToClipboard(text: String) {
        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = android.content.ClipData.newPlainText("Copied Text", text)
        clipboard.setPrimaryClip(clip)
    }

    override fun shareText(text: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(
            Intent.createChooser(sendIntent, null).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    }

    override suspend fun importSharedImage(uri: String): String? {
        return withContext(Dispatchers.IO) {
            val parsedUri = uri.toUri()
            // file スキームなどを許可すると、他のアプリがこのアプリの内部ファイルを読み込ませることができる
            if (parsedUri.scheme != ContentResolver.SCHEME_CONTENT) return@withContext null

            val directory = File(context.cacheDir, SHARED_IMAGE_DIRECTORY)
            val file = File(directory, UUID.randomUUID().toString())
            try {
                if (context.contentResolver.getType(parsedUri)?.startsWith("image/") != true) return@withContext null
                directory.mkdirs()
                val input = context.contentResolver.openInputStream(parsedUri) ?: return@withContext null
                input.use { file.outputStream().use { output -> input.copyTo(output) } }
                if (file.isDecodableImage()) {
                    file.toURI().toString()
                } else {
                    file.delete()
                    null
                }
            } catch (e: Exception) {
                e.printStackTrace()
                file.delete()
                null
            }
        }
    }

    override suspend fun prepareImage(
        uri: String,
        cropRect: PlatformRequest.CropRect?,
        imageFormat: ImageFormat,
    ): String? {
        return withContext(Dispatchers.IO) {
            try {
                val source = ImageDecoder.createSource(context.contentResolver, uri.toUri())
                val bitmap = ImageDecoder.decodeBitmap(source)
                val outputBitmap = (cropRect?.let { bitmap.crop(it) } ?: bitmap)
                    .resizeIfNeeded(MAX_IMAGE_DIMENSION)
                val cacheKey = buildString {
                    append(uri)
                    append('|')
                    append(cropRect?.left)
                    append(',')
                    append(cropRect?.top)
                    append(',')
                    append(cropRect?.right)
                    append(',')
                    append(cropRect?.bottom)
                    append('|')
                    append(imageFormat.name)
                    append('|')
                    append(MAX_IMAGE_DIMENSION)
                    append('|')
                    append(LOSSY_IMAGE_QUALITY)
                }.sha256Hex()
                val file = File(context.cacheDir, "$cacheKey.${imageFormat.fileExtension}")

                if (!file.exists()) {
                    file.writeBitmap(outputBitmap, imageFormat)
                }

                file.toURI().toString()
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
    }

    override fun createNotificationChannel(channelId: String) {
        val name = "AI Client"
        val descriptionText = "AI Client notifications"
        val importance = NotificationManager.IMPORTANCE_DEFAULT
        val channel = NotificationChannel(channelId, name, importance).apply {
            description = descriptionText
        }
        val notificationManager: NotificationManager =
            context.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.createNotificationChannel(channel)
    }

    private fun Bitmap.resizeIfNeeded(maxDimension: Int): Bitmap {
        if (width <= maxDimension && height <= maxDimension) return this
        val scale = maxDimension.toFloat() / maxOf(width, height)
        val newWidth = (width * scale).toInt()
        val newHeight = (height * scale).toInt()
        return Bitmap.createScaledBitmap(this, newWidth, newHeight, true)
    }

    private fun Bitmap.crop(cropRect: PlatformRequest.CropRect): Bitmap {
        val bitmapCropRect = android.graphics.RectF(
            cropRect.left * width,
            cropRect.top * height,
            cropRect.right * width,
            cropRect.bottom * height,
        )
        val validLeft = bitmapCropRect.left.coerceIn(0f, width.toFloat())
        val validTop = bitmapCropRect.top.coerceIn(0f, height.toFloat())
        val validRight = bitmapCropRect.right.coerceIn(0f, width.toFloat())
        val validBottom = bitmapCropRect.bottom.coerceIn(0f, height.toFloat())
        val cropWidth = (validRight - validLeft).toInt()
        val cropHeight = (validBottom - validTop).toInt()

        if (cropWidth <= 0 || cropHeight <= 0) {
            return this
        }

        return Bitmap.createBitmap(
            this,
            validLeft.toInt(),
            validTop.toInt(),
            cropWidth,
            cropHeight,
        )
    }

    private fun File.isDecodableImage(): Boolean {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, options)
        return options.outWidth > 0 && options.outHeight > 0
    }

    private fun File.writeBitmap(
        bitmap: Bitmap,
        imageFormat: ImageFormat,
    ) {
        outputStream().use { outputStream ->
            val compressFormat = when (imageFormat) {
                ImageFormat.Jpeg -> Bitmap.CompressFormat.JPEG
                ImageFormat.Png -> Bitmap.CompressFormat.PNG
                ImageFormat.Webp -> Bitmap.CompressFormat.WEBP_LOSSY
            }
            bitmap.compress(compressFormat, LOSSY_IMAGE_QUALITY, outputStream)
        }
    }

    private fun resolveMimeType(uri: Uri): String? {
        return context.contentResolver.getType(uri) ?: uri.toMimeType()
    }

    private fun Uri.toMimeType(): String? {
        val extension = runCatching {
            when (scheme) {
                "file" -> toFile().extension
                else -> path?.substringAfterLast('.', "")
            }
        }.getOrNull()
            .orEmpty()
            .lowercase()

        return when (extension) {
            "jpg", "jpeg" -> ImageFormat.Jpeg.mimeType
            "png" -> ImageFormat.Png.mimeType
            "webp" -> ImageFormat.Webp.mimeType
            else -> null
        }
    }

    private fun String.sha256Hex(): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    private companion object {
        private const val MAX_IMAGE_DIMENSION = 1920
        private const val SHARED_IMAGE_DIRECTORY = "shared_image"
        private const val LOSSY_IMAGE_QUALITY = 75
    }
}
