package net.matsudamper.gptclient.ui.chat

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import net.matsudamper.gptclient.ui.theme.AppTheme

@Preview(name = "Chat processing")
@Composable
private fun ChatProcessingPreview() {
    AppTheme(isDark = false) {
        Surface {
            LoadingMessageComposableInterface(
                statusText = "モデルを読み込み中",
                processingStartedAt = null,
                onClickCancel = { },
            ).Content(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier,
            )
        }
    }
}

@Preview(name = "Chat processing dark")
@Composable
private fun ChatProcessingDarkPreview() {
    AppTheme(isDark = true) {
        Surface {
            LoadingMessageComposableInterface(
                statusText = "モデルを読み込み中",
                processingStartedAt = null,
                onClickCancel = { },
            ).Content(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier,
            )
        }
    }
}
