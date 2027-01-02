package net.matsudamper.gptclient.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview

@Preview(name = "Model selector dialog")
@Composable
private fun ModelSelectorDialogPreview() {
    Box(modifier = Modifier.fillMaxSize()) {
        ModelSelectorDialogPreviewContent(isDark = false)
    }
}

@Preview(name = "Model selector dialog dark")
@Composable
private fun ModelSelectorDialogDarkPreview() {
    Box(modifier = Modifier.fillMaxSize()) {
        ModelSelectorDialogPreviewContent(isDark = true)
    }
}
