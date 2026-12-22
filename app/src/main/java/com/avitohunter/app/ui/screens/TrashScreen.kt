package com.avitohunter.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.avitohunter.app.R
import com.avitohunter.app.ui.components.ConfirmDangerDialog
import com.avitohunter.app.ui.theme.LocalAvitoColors
import com.avitohunter.app.ui.viewmodel.TrashViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TrashScreen(
    viewModel: TrashViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val trash by viewModel.trashState.collectAsStateWithLifecycle()
    var showEmptyConfirm by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { uiText ->
            Toast.makeText(context, uiText.resolve(context), Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.trash_screen_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (trash.totalCount > 0) {
                        TextButton(onClick = { showEmptyConfirm = true }) {
                            Text(
                                text = stringResource(R.string.trash_empty_all_btn),
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (trash.totalCount == 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(R.string.trash_empty_state),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (trash.tasks.isNotEmpty()) {
                item(key = "hdr_tasks") {
                    TrashGroupHeader(stringResource(R.string.trash_group_tasks, trash.tasks.size))
                }
                items(trash.tasks, key = { "tr_task_${it.id}" }) { task ->
                    TrashItemRow(
                        title = task.name,
                        subtitle = task.url,
                        onRestore = { viewModel.restoreTask(task.id) },
                        onDeleteForever = { viewModel.hardDeleteTask(task.id) }
                    )
                }
            }

            if (trash.templates.isNotEmpty()) {
                item(key = "hdr_templates") {
                    TrashGroupHeader(stringResource(R.string.trash_group_templates, trash.templates.size))
                }
                items(trash.templates, key = { "tr_tpl_${it.id}" }) { tpl ->
                    TrashItemRow(
                        title = tpl.title,
                        subtitle = tpl.body,
                        onRestore = { viewModel.restoreTemplate(tpl.id) },
                        onDeleteForever = { viewModel.hardDeleteTemplate(tpl.id) }
                    )
                }
            }

            if (trash.blacklist.isNotEmpty()) {
                item(key = "hdr_blacklist") {
                    TrashGroupHeader(stringResource(R.string.trash_group_blacklist, trash.blacklist.size))
                }
                items(trash.blacklist, key = { "tr_bl_${it.canonicalKey}" }) { seller ->
                    TrashItemRow(
                        title = seller.canonicalKey,
                        subtitle = seller.note.ifBlank { seller.originalUrl },
                        onRestore = { viewModel.restoreBlacklistSeller(seller.canonicalKey) },
                        onDeleteForever = { viewModel.hardDeleteBlacklistSeller(seller.canonicalKey) }
                    )
                }
            }

            if (trash.stopWords.isNotEmpty()) {
                item(key = "hdr_stopwords") {
                    TrashGroupHeader(stringResource(R.string.trash_group_stopwords, trash.stopWords.size))
                }
                item(key = "tr_stopwords_chips") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        trash.stopWords.forEach { word ->
                            InputChip(
                                selected = false,
                                onClick = { viewModel.restoreStopWord(word) },
                                label = { Text(text = word) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Restore,
                                        contentDescription = stringResource(R.string.trash_restore_cd),
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                trailingIcon = {
                                    IconButton(
                                        onClick = { viewModel.hardDeleteStopWord(word) },
                                        modifier = Modifier.size(20.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.DeleteForever,
                                            contentDescription = stringResource(R.string.action_delete),
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showEmptyConfirm) {
        ConfirmDangerDialog(
            title = stringResource(R.string.trash_empty_confirm_title),
            message = stringResource(R.string.trash_empty_confirm_msg),
            confirmText = stringResource(R.string.trash_empty_all_btn),
            onConfirm = {
                showEmptyConfirm = false
                viewModel.emptyAllTrash()
            },
            onDismiss = { showEmptyConfirm = false }
        )
    }
}

@Composable
private fun TrashGroupHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 6.dp)
    )
}

@Composable
private fun TrashItemRow(
    title: String,
    subtitle: String,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit
) {
    val ext = LocalAvitoColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ext.cardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = onRestore) {
                Icon(
                    imageVector = Icons.Default.Restore,
                    contentDescription = stringResource(R.string.trash_restore_cd),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = onDeleteForever) {
                Icon(
                    imageVector = Icons.Default.DeleteForever,
                    contentDescription = stringResource(R.string.action_delete),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
