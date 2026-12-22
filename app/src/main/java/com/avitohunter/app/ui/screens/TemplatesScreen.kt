package com.avitohunter.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.avitohunter.app.R
import com.avitohunter.app.domain.model.MessageTemplate
import com.avitohunter.app.domain.model.TemplateOrderMode
import com.avitohunter.app.ui.components.InfoHelpIcon
import com.avitohunter.app.ui.components.StyledModalDialog
import com.avitohunter.app.ui.theme.LocalAvitoColors
import com.avitohunter.app.ui.viewmodel.TemplatesUiEvent
import com.avitohunter.app.ui.viewmodel.TemplatesViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TemplatesScreen(
    viewModel: TemplatesViewModel,
    onOpenTrash: () -> Unit
) {
    val context = LocalContext.current
    val ext = LocalAvitoColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var editingTemplate by remember { mutableStateOf<MessageTemplate?>(null) }
    var showEditorDialog by rememberSaveable { mutableStateOf(false) }

    val undoLabel = stringResource(R.string.action_undo)
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is TemplatesUiEvent.ShowToast -> {
                    Toast.makeText(context, event.text.resolve(context), Toast.LENGTH_SHORT).show()
                }
                is TemplatesUiEvent.ShowTemplateTrashedUndo -> {
                    val res = snackbarHostState.showSnackbar(
                        message = context.getString(R.string.trash_moved_item_snackbar, event.title),
                        actionLabel = undoLabel,
                        duration = SnackbarDuration.Short
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        viewModel.undoTemplateTrash(event.templateId)
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.templates_screen_title),
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    IconButton(
                        onClick = {
                            editingTemplate = null
                            showEditorDialog = true
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = stringResource(R.string.templates_add_btn)
                        )
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "template_settings") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, ext.cardBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoFixHigh,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.templates_settings_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            InfoHelpIcon(
                                title = stringResource(R.string.templates_settings_title),
                                infoText = stringResource(R.string.templates_settings_info)
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FilterChip(
                                selected = uiState.orderMode == TemplateOrderMode.RANDOM_NO_REPEAT,
                                onClick = { viewModel.setOrderMode(TemplateOrderMode.RANDOM_NO_REPEAT) },
                                label = { Text(stringResource(R.string.templates_order_random)) }
                            )
                            FilterChip(
                                selected = uiState.orderMode == TemplateOrderMode.SEQUENTIAL,
                                onClick = { viewModel.setOrderMode(TemplateOrderMode.SEQUENTIAL) },
                                label = { Text(stringResource(R.string.templates_order_sequential)) }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.templates_vars_toggle),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = stringResource(R.string.templates_vars_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = uiState.variablesEnabled,
                                onCheckedChange = { viewModel.setVariablesEnabled(it) }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.templates_syn_toggle),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = stringResource(R.string.templates_syn_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = uiState.synonymizerEnabled,
                                onCheckedChange = { viewModel.setSynonymizerEnabled(it) }
                            )
                        }
                    }
                }
            }

            item(key = "swipe_hint") {
                Text(
                    text = stringResource(R.string.templates_gesture_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            if (uiState.templates.isEmpty()) {
                item(key = "templates_empty") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, ext.cardBorder)
                    ) {
                        Text(
                            text = stringResource(R.string.templates_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                items(uiState.templates, key = { "tpl_${it.id}" }) { template ->
                    SwipeableTemplateCard(
                        template = template,
                        onToggleEnabled = { viewModel.setTemplateEnabled(template.id, it) },
                        onClickEdit = {
                            editingTemplate = template
                            showEditorDialog = true
                        },
                        onSwipeToTrash = { viewModel.moveTemplateToTrash(template) }
                    )
                }
            }
        }
    }

    if (showEditorDialog) {
        TemplateEditorDialog(
            initialTemplate = editingTemplate,
            buildPreview = { rawBody, sampleModel ->
                viewModel.buildLivePreview(rawBody, sampleModel)
            },
            onDismiss = { showEditorDialog = false },
            onSave = { title, body ->
                viewModel.saveTemplate(
                    existingId = editingTemplate?.id ?: 0L,
                    title = title,
                    body = body,
                    isEnabled = editingTemplate?.isEnabled ?: true,
                    onSaved = { showEditorDialog = false }
                )
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeableTemplateCard(
    template: MessageTemplate,
    onToggleEnabled: (Boolean) -> Unit,
    onClickEdit: () -> Unit,
    onSwipeToTrash: () -> Unit
) {
    val ext = LocalAvitoColors.current
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                onSwipeToTrash()
                true
            } else {
                false
            }
        }
    )

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.error)
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(R.string.action_delete),
                    tint = Color.White
                )
            }
        }
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (template.isEnabled) 1f else 0.62f)
                .clickable(onClick = onClickEdit),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.2.dp, ext.accentBorder.copy(alpha = 0.65f))
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = template.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = template.isEnabled,
                        onCheckedChange = onToggleEnabled
                    )
                }

                Text(
                    text = template.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TemplateEditorDialog(
    initialTemplate: MessageTemplate?,
    buildPreview: (rawBody: String, sampleModel: String) -> String,
    onDismiss: () -> Unit,
    onSave: (title: String, body: String) -> Unit
) {
    var title by rememberSaveable(initialTemplate?.id) {
        mutableStateOf(initialTemplate?.title.orEmpty())
    }
    var body by rememberSaveable(initialTemplate?.id) {
        mutableStateOf(initialTemplate?.body.orEmpty())
    }
    var previewSeed by remember { mutableIntStateOf(0) }
    val sampleModel = stringResource(R.string.templates_sample_model)

    val renderedPreview = remember(body, previewSeed, sampleModel) {
        buildPreview(body, sampleModel)
    }

    val snippetModel = "{модель}"
    val snippetPrice = "{цена}"
    val snippetGreeting = stringResource(R.string.templates_snippet_greeting)

    StyledModalDialog(
        title = if (initialTemplate == null) {
            stringResource(R.string.templates_dialog_add_title)
        } else {
            stringResource(R.string.templates_dialog_edit_title)
        },
        icon = Icons.Default.AutoFixHigh,
        onDismiss = onDismiss,
        confirmText = stringResource(R.string.action_save),
        onConfirm = { onSave(title, body) },
        dismissText = stringResource(R.string.action_cancel)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.templates_field_title)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text(stringResource(R.string.templates_field_body)) },
                    minLines = 3,
                    maxLines = 6,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = stringResource(R.string.templates_quick_insert_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AssistChip(
                        onClick = { body = appendSnippet(body, snippetModel) },
                        label = { Text(snippetModel) }
                    )
                    AssistChip(
                        onClick = { body = appendSnippet(body, snippetPrice) },
                        label = { Text(snippetPrice) }
                    )
                    AssistChip(
                        onClick = { body = appendSnippet(body, snippetGreeting) },
                        label = { Text(snippetGreeting) }
                    )
                }

                if (body.isNotBlank()) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(R.string.templates_preview_title),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                IconButton(
                                    onClick = { previewSeed++ },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = stringResource(R.string.templates_preview_refresh),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = renderedPreview,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
    }
}

private fun appendSnippet(current: String, snippet: String): String {
    if (current.isBlank()) return snippet
    val separator = if (current.endsWith(" ") || current.endsWith("\n")) "" else " "
    return "$current$separator$snippet"
}
