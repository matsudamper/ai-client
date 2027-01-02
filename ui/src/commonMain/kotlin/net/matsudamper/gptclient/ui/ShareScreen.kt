package net.matsudamper.gptclient.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import net.matsudamper.gptclient.ui.component.SelectableListItem

private const val SHARED_TEXT_MAX_LINES = 12

data class ShareUiState(
    val content: Content,
    val proceedButtonEnabled: Boolean,
    val listener: Listener,
) {
    @Immutable
    sealed interface Content {
        data object Loading : Content
        data class Loaded(
            val destinationName: String,
            val destinations: List<Destination>,
            val images: List<Image>,
            val text: Text?,
        ) : Content
    }

    data class Destination(
        val name: String,
        val selected: Boolean,
        val listener: Listener,
    ) {
        @Immutable
        interface Listener {
            fun onClick()
        }
    }

    data class Image(
        val imageUri: String,
        val checked: Boolean,
        val checkboxEnabled: Boolean,
        val listener: CheckListener,
    )

    data class Text(
        val text: String,
        val checked: Boolean,
        val checkboxEnabled: Boolean,
        val listener: CheckListener,
    )

    @Immutable
    interface CheckListener {
        fun onCheckedChange(checked: Boolean)
    }

    @Immutable
    interface Listener {
        fun onClickClose()
        fun onClickProceed()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareScreen(
    uiState: ShareUiState,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { uiState.listener.onClickClose() }) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "閉じる")
                    }
                },
                title = { Text("入力する内容を選択") },
            )
        },
        bottomBar = {
            Box(
                modifier = Modifier.fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { uiState.listener.onClickProceed() },
                    enabled = uiState.proceedButtonEnabled,
                ) {
                    Text("進む")
                }
            }
        },
    ) { innerPadding ->
        when (val content = uiState.content) {
            is ShareUiState.Content.Loading -> {
                Box(
                    modifier = Modifier.fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            is ShareUiState.Content.Loaded -> {
                LoadedContent(
                    modifier = Modifier.fillMaxSize()
                        .padding(innerPadding),
                    content = content,
                )
            }
        }
    }
}

@Composable
private fun LoadedContent(
    content: ShareUiState.Content.Loaded,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        DestinationSelector(
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            content = content,
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth()
                .weight(1f),
        ) {
            if (content.images.isEmpty() && content.text == null) {
                item {
                    Text(
                        modifier = Modifier.padding(16.dp),
                        text = "入力できる内容がありません",
                    )
                }
            }
            items(content.images) { image ->
                CheckableRow(
                    checked = image.checked,
                    enabled = image.checkboxEnabled,
                    onCheckedChange = { image.listener.onCheckedChange(it) },
                ) {
                    AsyncImage(
                        modifier = Modifier.fillMaxWidth()
                            .height(200.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        model = image.imageUri,
                        contentScale = ContentScale.Fit,
                        contentDescription = "画像",
                    )
                }
            }
            val text = content.text
            if (text != null) {
                item {
                    CheckableRow(
                        checked = text.checked,
                        enabled = text.checkboxEnabled,
                        onCheckedChange = { text.listener.onCheckedChange(it) },
                    ) {
                        Text(
                            modifier = Modifier.fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                .padding(12.dp),
                            text = text.text,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = SHARED_TEXT_MAX_LINES,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CheckableRow(
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
        )
        content()
    }
}

@Composable
private fun DestinationSelector(
    content: ShareUiState.Content.Loaded,
    modifier: Modifier = Modifier,
) {
    var visibleDialog by remember { mutableStateOf(false) }
    if (visibleDialog) {
        DestinationDialog(
            destinations = content.destinations,
            onDismiss = { visibleDialog = false },
        )
    }
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        onClick = { visibleDialog = true },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "入力先",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = content.destinationName,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            Icon(imageVector = Icons.Default.ArrowDropDown, contentDescription = null)
        }
    }
}

@Composable
private fun DestinationDialog(
    destinations: List<ShareUiState.Destination>,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("入力先") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                destinations.forEachIndexed { index, destination ->
                    SelectableListItem(
                        text = destination.name,
                        supportingText = null,
                        selected = destination.selected,
                        enabled = true,
                        index = index,
                        count = destinations.size,
                        onClick = {
                            destination.listener.onClick()
                            onDismiss()
                        },
                    )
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
