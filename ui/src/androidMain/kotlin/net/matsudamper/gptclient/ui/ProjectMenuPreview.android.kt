package net.matsudamper.gptclient.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview

@Preview(name = "Project menu builtin")
@Composable
private fun ProjectMenuBuiltinPreview() {
    ProjectMenuPreviewContent(deleteMenuVisible = false)
}

@Preview(name = "Project menu user created")
@Composable
private fun ProjectMenuUserCreatedPreview() {
    ProjectMenuPreviewContent(deleteMenuVisible = true)
}

@Composable
private fun ProjectMenuPreviewContent(deleteMenuVisible: Boolean) {
    MaterialTheme {
        Surface {
            Column {
                ProjectMenuItems(
                    deleteMenuVisible = deleteMenuVisible,
                    onClickChangeName = {},
                    onClickDelete = {},
                )
            }
        }
    }
}
