package net.matsudamper.gptclient.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import net.matsudamper.gptclient.ui.theme.AppTheme

sealed interface UsageUiState {
    data class Recorded(
        val inputTokens: String,
        val cachedInputTokens: String,
        val outputTokens: String,
        val totalTokens: String,
        val estimatedCost: String,
        val notes: List<String>,
    ) : UsageUiState

    data class NotRecorded(val message: String) : UsageUiState
}

@Composable
internal fun UsageMenu(
    usage: UsageUiState,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = "トークン数と料金",
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            UsageMenuContent(usage = usage)
        }
    }
}

@Composable
internal fun UsageMenuContent(
    usage: UsageUiState,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .width(280.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (usage) {
            is UsageUiState.NotRecorded -> {
                Text(
                    text = usage.message,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            is UsageUiState.Recorded -> {
                UsageRow(label = "入力トークン", value = usage.inputTokens, style = MaterialTheme.typography.bodyMedium)
                UsageRow(label = "うちキャッシュ", value = usage.cachedInputTokens, style = MaterialTheme.typography.bodySmall)
                UsageRow(label = "出力トークン", value = usage.outputTokens, style = MaterialTheme.typography.bodyMedium)
                UsageRow(label = "合計トークン", value = usage.totalTokens, style = MaterialTheme.typography.bodyMedium)
                HorizontalDivider()
                UsageRow(label = "料金（概算）", value = usage.estimatedCost, style = MaterialTheme.typography.titleMedium)
                usage.notes.forEach { note ->
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun UsageRow(
    label: String,
    value: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, style = style)
        Text(text = value, style = style)
    }
}

@Composable
internal fun UsageMenuPreviewContent(isDark: Boolean) {
    AppTheme(isDark = isDark) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Column {
                UsageMenuContent(
                    usage = UsageUiState.Recorded(
                        inputTokens = "12,345",
                        cachedInputTokens = "4,096",
                        outputTokens = "2,345",
                        totalTokens = "14,690",
                        estimatedCost = "$0.0303",
                        notes = listOf("有料枠の単価で計算しています。無料枠では請求されません"),
                    ),
                )
                HorizontalDivider()
                UsageMenuContent(
                    usage = UsageUiState.NotRecorded(message = "トークン数の記録がありません"),
                )
            }
        }
    }
}
