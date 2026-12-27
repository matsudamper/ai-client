package net.matsudamper.gptclient.ui.component

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val LeadingIconSize = 24.dp

/** ダイアログの中で、1 つだけ選べる項目の一覧に使う */
@Composable
internal fun SelectableListItem(
    text: String,
    supportingText: String?,
    selected: Boolean,
    enabled: Boolean,
    index: Int,
    count: Int,
    onClick: () -> Unit,
) {
    SegmentedListItem(
        selected = selected,
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        enabled = enabled,
        leadingContent = {
            if (selected) {
                Icon(
                    modifier = Modifier.size(LeadingIconSize),
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                )
            } else {
                Spacer(modifier = Modifier.size(LeadingIconSize))
            }
        },
        supportingContent = supportingText?.let { { Text(it) } },
    ) {
        Text(text)
    }
}
