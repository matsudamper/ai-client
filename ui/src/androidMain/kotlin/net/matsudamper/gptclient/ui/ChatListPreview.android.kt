package net.matsudamper.gptclient.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview

@Preview(name = "Chat list")
@Composable
private fun ChatListPreview() {
    ChatListPreviewContent(isDark = false, addImageButtonEnabled = true)
}

@Preview(name = "Chat list dark")
@Composable
private fun ChatListDarkPreview() {
    ChatListPreviewContent(isDark = true, addImageButtonEnabled = true)
}

@Preview(name = "Chat list add image disabled")
@Composable
private fun ChatListAddImageDisabledPreview() {
    ChatListPreviewContent(isDark = false, addImageButtonEnabled = false)
}
