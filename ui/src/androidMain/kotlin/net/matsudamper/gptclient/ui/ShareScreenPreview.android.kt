package net.matsudamper.gptclient.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.tooling.preview.Preview
import coil3.ColorImage
import coil3.annotation.ExperimentalCoilApi
import coil3.compose.AsyncImagePreviewHandler
import coil3.compose.LocalAsyncImagePreviewHandler
import net.matsudamper.gptclient.ui.theme.AppTheme

private const val PREVIEW_TEXT = "イベントのお知らせ\nhttps://example.com/event"

@Preview(name = "Share")
@Composable
private fun ShareScreenPreview() {
    ShareScreenPreviewContent(isDark = false, text = PREVIEW_TEXT)
}

@Preview(name = "Share single item")
@Composable
private fun ShareScreenSingleItemPreview() {
    ShareScreenPreviewContent(isDark = false, text = null)
}

@Preview(name = "Share dark")
@Composable
private fun ShareScreenDarkPreview() {
    ShareScreenPreviewContent(isDark = true, text = PREVIEW_TEXT)
}

@OptIn(ExperimentalCoilApi::class)
@Composable
private fun ShareScreenPreviewContent(
    isDark: Boolean,
    text: String?,
) {
    val checkListener = object : ShareUiState.CheckListener {
        override fun onCheckedChange(checked: Boolean) = Unit
    }
    AppTheme(isDark = isDark) {
        val imageColor = MaterialTheme.colorScheme.tertiaryContainer.toArgb()
        CompositionLocalProvider(
            LocalInspectionMode provides true,
            LocalAsyncImagePreviewHandler provides AsyncImagePreviewHandler {
                ColorImage(color = imageColor, width = 400, height = 300)
            },
        ) {
            ShareScreen(
                uiState = ShareUiState(
                    content = ShareUiState.Content.Loaded(
                        destinationName = "カレンダー追加",
                        destinations = listOf(),
                        images = listOf(
                            ShareUiState.Image(
                                imageUri = "preview",
                                checked = true,
                                checkboxEnabled = text != null,
                                listener = checkListener,
                            ),
                        ),
                        text = text?.let {
                            ShareUiState.Text(
                                text = it,
                                checked = false,
                                checkboxEnabled = true,
                                listener = checkListener,
                            )
                        },
                    ),
                    proceedButtonEnabled = true,
                    listener = object : ShareUiState.Listener {
                        override fun onClickClose() = Unit
                        override fun onClickProceed() = Unit
                    },
                ),
            )
        }
    }
}
