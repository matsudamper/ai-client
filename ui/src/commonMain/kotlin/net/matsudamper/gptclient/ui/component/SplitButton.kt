package net.matsudamper.gptclient.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import compose.icons.FeatherIcons
import compose.icons.feathericons.ChevronDown

/** 使用中の Material 3 には Split button が含まれていないため、同じ形を標準のボタンで組み立てる */
@Composable
internal fun SplitButton(
    onClick: () -> Unit,
    enabled: Boolean,
    menuButtonEnabled: Boolean,
    menuButtonContentDescription: String,
    menuContent: @Composable ColumnScope.(closeMenu: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val outerShape = MaterialTheme.shapes.extraLarge
    val innerCorner = CornerSize(4.dp)
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Button(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            onClick = onClick,
            enabled = enabled,
            shape = outerShape.copy(topEnd = innerCorner, bottomEnd = innerCorner),
            contentPadding = PaddingValues(horizontal = 12.dp),
            content = content,
        )
        Box {
            Button(
                modifier = Modifier.width(48.dp).fillMaxHeight(),
                onClick = { menuExpanded = true },
                enabled = menuButtonEnabled,
                shape = outerShape.copy(topStart = innerCorner, bottomStart = innerCorner),
                contentPadding = PaddingValues(0.dp),
            ) {
                Icon(
                    modifier = Modifier.size(20.dp),
                    imageVector = FeatherIcons.ChevronDown,
                    contentDescription = menuButtonContentDescription,
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                menuContent { menuExpanded = false }
            }
        }
    }
}
