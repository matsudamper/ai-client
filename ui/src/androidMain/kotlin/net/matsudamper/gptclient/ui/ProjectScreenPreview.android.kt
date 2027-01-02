package net.matsudamper.gptclient.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import net.matsudamper.gptclient.ui.component.ModelSelectorUiState
import net.matsudamper.gptclient.ui.theme.AppTheme

@Preview(name = "Project builtin")
@Composable
private fun ProjectScreenBuiltinPreview() {
    ProjectScreenPreviewContent(
        projectName = "カレンダー追加",
        menuButtonVisible = false,
    )
}

@Preview(name = "Project user created")
@Composable
private fun ProjectScreenUserCreatedPreview() {
    ProjectScreenPreviewContent(
        projectName = "自作プロジェクト",
        menuButtonVisible = true,
    )
}

@Composable
private fun ProjectScreenPreviewContent(
    projectName: String,
    menuButtonVisible: Boolean,
) {
    AppTheme(isDark = false) {
        ProjectScreen(
            uiState = ProjectUiState(
                projectName = projectName,
                menuButtonVisible = menuButtonVisible,
                selectedMedia = listOf(),
                pendingInputText = null,
                systemMessage = ProjectUiState.SystemMessage(
                    text = "命令のテキスト",
                    editable = false,
                    listener = object : ProjectUiState.SystemMessage.Listener {
                        override fun onChange(text: String) = Unit
                    },
                ),
                visibleMediaLoading = false,
                enableSend = true,
                imageAttachmentBlocked = false,
                chatRoomsState = ProjectUiState.ChatRoomsState.Loaded(
                    histories = listOf(),
                ),
                modelState = ModelSelectorUiState(
                    selectedModelName = "Gemini Flash Lite",
                    items = listOf(),
                    thinkingEnabled = false,
                    thinkingToggleEnabled = true,
                    overflowMenu = ModelSelectorUiState.OverflowMenu.None,
                    listener = object : ModelSelectorUiState.Listener {
                        override fun onChangeThinking(enabled: Boolean) = Unit
                    },
                ),
                listener = object : ProjectUiState.Listener {
                    override fun send(text: String): Boolean = false
                    override fun onPendingInputTextApplied() = Unit
                    override fun selectMedia() = Unit
                    override fun recordVoice() = Unit
                    override fun changeName(text: String) = Unit
                    override fun delete() = Unit
                },
            ),
            onClickMenu = {},
        )
    }
}
