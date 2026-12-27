package net.matsudamper.gptclient.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview

@Preview(name = "Model selector dialog")
@Composable
private fun ModelSelectorDialogPreview() {
    ModelSelectorDialogPreviewContent(isDark = false)
}

@Preview(name = "Model selector dialog dark")
@Composable
private fun ModelSelectorDialogDarkPreview() {
    ModelSelectorDialogPreviewContent(isDark = true)
}
