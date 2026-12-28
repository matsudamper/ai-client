package net.matsudamper.gptclient.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview

@Preview(name = "Usage menu")
@Composable
private fun UsageMenuPreview() {
    UsageMenuPreviewContent(isDark = false)
}

@Preview(name = "Usage menu dark")
@Composable
private fun UsageMenuDarkPreview() {
    UsageMenuPreviewContent(isDark = true)
}
