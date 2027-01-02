package net.matsudamper.gptclient.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview

@Preview(name = "Voice Input Recording Light")
@Composable
private fun VoiceInputRecordingLightPreview() {
    VoiceInputScreenRecordingPreviewContent(isDark = false)
}

@Preview(name = "Voice Input Recording Dark")
@Composable
private fun VoiceInputRecordingDarkPreview() {
    VoiceInputScreenRecordingPreviewContent(isDark = true)
}

@Preview(name = "Voice Input Editing Light")
@Composable
private fun VoiceInputEditingLightPreview() {
    VoiceInputScreenEditingPreviewContent(isDark = false)
}

@Preview(name = "Voice Input Editing Dark")
@Composable
private fun VoiceInputEditingDarkPreview() {
    VoiceInputScreenEditingPreviewContent(isDark = true)
}

@Preview(name = "Voice Input Inserting Light")
@Composable
private fun VoiceInputInsertingLightPreview() {
    VoiceInputScreenInsertingPreviewContent(isDark = false)
}

@Preview(name = "Voice Input Inserting Dark")
@Composable
private fun VoiceInputInsertingDarkPreview() {
    VoiceInputScreenInsertingPreviewContent(isDark = true)
}

@Preview(name = "Audio Compression Dialog")
@Composable
private fun AudioCompressionDialogPreview() {
    Box(modifier = Modifier.fillMaxSize()) {
        AudioCompressionDialogPreviewContent(isDark = false)
    }
}
