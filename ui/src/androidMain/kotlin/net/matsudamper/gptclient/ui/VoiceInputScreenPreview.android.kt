package net.matsudamper.gptclient.ui

import androidx.compose.runtime.Composable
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
    VoiceInputScreenEditingPreviewContent(isDark = false, keyboardVisible = false)
}

@Preview(name = "Voice Input Editing Dark")
@Composable
private fun VoiceInputEditingDarkPreview() {
    VoiceInputScreenEditingPreviewContent(isDark = true, keyboardVisible = false)
}

@Preview(name = "Voice Input Keyboard Visible")
@Composable
private fun VoiceInputKeyboardVisiblePreview() {
    VoiceInputScreenEditingPreviewContent(isDark = false, keyboardVisible = true)
}

@Preview(name = "Audio Compression Dialog")
@Composable
private fun AudioCompressionDialogPreview() {
    AudioCompressionDialogPreviewContent(isDark = false)
}
