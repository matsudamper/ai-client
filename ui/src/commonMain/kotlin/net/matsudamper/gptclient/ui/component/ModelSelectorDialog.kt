package net.matsudamper.gptclient.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val LeadingIconSize = 24.dp

@Composable
internal fun ModelSelectorDialog(
    title: String,
    uiState: ModelSelectorUiState,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                uiState.items.forEachIndexed { index, model ->
                    SegmentedListItem(
                        selected = model.selected,
                        onClick = { model.listener.onClick() },
                        shapes = ListItemDefaults.segmentedShapes(index = index, count = uiState.items.size),
                        enabled = model.enabled,
                        leadingContent = {
                            if (model.selected) {
                                Icon(
                                    modifier = Modifier.size(LeadingIconSize),
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                )
                            } else {
                                Spacer(modifier = Modifier.size(LeadingIconSize))
                            }
                        },
                    ) {
                        Text(model.modelName)
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                when (val overflow = uiState.overflowMenu) {
                    ModelSelectorUiState.OverflowMenu.None -> {
                        SwitchItem(
                            text = "Thinking",
                            checked = uiState.thinkingEnabled,
                            enabled = uiState.thinkingToggleEnabled,
                            index = 0,
                            count = 1,
                            onCheckedChange = uiState.listener::onChangeThinking,
                        )
                    }

                    is ModelSelectorUiState.OverflowMenu.Gemini -> {
                        SwitchItem(
                            text = "Thinking",
                            checked = uiState.thinkingEnabled,
                            enabled = uiState.thinkingToggleEnabled,
                            index = 0,
                            count = 2,
                            onCheckedChange = uiState.listener::onChangeThinking,
                        )
                        SwitchItem(
                            text = "Billing",
                            checked = overflow.billingKeyEnabled,
                            enabled = overflow.billingKeyToggleEnabled,
                            index = 1,
                            count = 2,
                            onCheckedChange = overflow.onChangeBillingKey,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("閉じる")
            }
        },
    )
}

@Composable
private fun SwitchItem(
    text: String,
    checked: Boolean,
    enabled: Boolean,
    index: Int,
    count: Int,
    onCheckedChange: (Boolean) -> Unit,
) {
    SegmentedListItem(
        onClick = { onCheckedChange(!checked) },
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        enabled = enabled,
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
            )
        },
    ) {
        Text(text)
    }
}

@Composable
internal fun ModelSelectorDialogPreviewContent(isDark: Boolean) {
    MaterialTheme(
        colorScheme = if (isDark) darkColorScheme() else lightColorScheme(),
    ) {
        ModelSelectorDialog(
            title = "文章の修正に使うモデル",
            uiState = ModelSelectorUiState(
                selectedModelName = "Gemini A",
                items = listOf("Gemini A", "Gemini B", "Gemini C").mapIndexed { index, name ->
                    ModelSelectorUiState.Item(
                        modelName = name,
                        selected = index == 0,
                        enabled = true,
                        listener = object : ModelSelectorUiState.ItemListener {
                            override fun onClick() = Unit
                        },
                    )
                },
                thinkingEnabled = true,
                thinkingToggleEnabled = true,
                overflowMenu = ModelSelectorUiState.OverflowMenu.Gemini(
                    billingKeyEnabled = false,
                    billingKeyToggleEnabled = true,
                    onChangeBillingKey = {},
                ),
                listener = object : ModelSelectorUiState.Listener {
                    override fun onChangeThinking(enabled: Boolean) = Unit
                },
            ),
            onDismiss = {},
        )
    }
}
