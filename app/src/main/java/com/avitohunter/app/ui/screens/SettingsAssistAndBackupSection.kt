package com.avitohunter.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.avitohunter.app.R
import com.avitohunter.app.domain.model.BackupImportMode
import com.avitohunter.app.domain.model.ValidatedBackupPreview
import com.avitohunter.app.ui.components.AccordionSectionCard
import com.avitohunter.app.ui.components.StyledModalDialog
import com.avitohunter.app.ui.theme.LocalAvitoColors
import com.avitohunter.app.ui.utils.AssistReplyLauncher

@Composable
fun AccessibilityAssistantSettingsCard(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val ext = LocalAvitoColors.current

    var isServiceEnabled by remember {
        mutableStateOf(AssistReplyLauncher.isAssistServiceEnabled(context))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isServiceEnabled = AssistReplyLauncher.isAssistServiceEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AccordionSectionCard(
        title = stringResource(R.string.settings_assist_title),
        subtitle = if (isServiceEnabled) {
            stringResource(R.string.settings_assist_status_enabled)
        } else {
            stringResource(R.string.settings_assist_status_disabled)
        },
        icon = Icons.Default.AccessibilityNew,
        iconTint = if (isServiceEnabled) ext.liveGreen else MaterialTheme.colorScheme.primary,
        initiallyExpanded = true,
        modifier = modifier
    ) {
        Text(
            text = stringResource(R.string.settings_assist_scope_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = stringResource(R.string.settings_assist_steps),
            style = MaterialTheme.typography.bodySmall
        )
        Button(
            onClick = { AssistReplyLauncher.openAccessibilitySettings(context) },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = stringResource(R.string.settings_assist_open_system))
        }
    }
}

@Composable
fun BackupSettingsCard(
    pendingImportPreview: ValidatedBackupPreview?,
    isBusy: Boolean,
    onExportJsonSelected: (Uri) -> Unit,
    onImportJsonSelected: (Uri) -> Unit,
    onConfirmImportMode: (BackupImportMode) -> Unit,
    onDismissImportDialog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalAvitoColors.current

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) onExportJsonSelected(uri) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onImportJsonSelected(uri) }

    AccordionSectionCard(
        title = stringResource(R.string.settings_backup_title),
        subtitle = stringResource(R.string.settings_backup_subtitle),
        icon = Icons.Default.Backup,
        iconTint = MaterialTheme.colorScheme.tertiary,
        modifier = modifier
    ) {
        FilledTonalButton(
            onClick = { exportLauncher.launch("avitohunter_backup_v2.json") },
            enabled = !isBusy,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(imageVector = Icons.Default.FileUpload, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = stringResource(R.string.settings_backup_export_btn))
        }

        OutlinedButton(
            onClick = {
                importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            },
            enabled = !isBusy,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.2.dp, ext.accentBorder.copy(alpha = 0.65f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(imageVector = Icons.Default.FileDownload, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = stringResource(R.string.settings_backup_import_btn))
        }

        Text(
            text = stringResource(R.string.settings_backup_security_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (pendingImportPreview != null) {
        BackupImportModeDialog(
            preview = pendingImportPreview,
            onConfirm = onConfirmImportMode,
            onDismiss = onDismissImportDialog
        )
    }
}

@Composable
private fun BackupImportModeDialog(
    preview: ValidatedBackupPreview,
    onConfirm: (BackupImportMode) -> Unit,
    onDismiss: () -> Unit
) {
    val ext = LocalAvitoColors.current
    val snapshot = preview.snapshot

    StyledModalDialog(
        title = stringResource(R.string.backup_import_dialog_title),
        icon = Icons.Default.Backup,
        onDismiss = onDismiss,
        dismissText = stringResource(R.string.action_cancel)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(
                    R.string.backup_import_dialog_summary,
                    snapshot.searchTasks.size,
                    snapshot.filterConfig.stopWords.size,
                    snapshot.blacklist.size,
                    snapshot.templates.size
                ),
                style = MaterialTheme.typography.bodyMedium
            )
            if (preview.skippedInvalidTasks > 0 || preview.skippedInvalidBlacklist > 0) {
                Text(
                    text = stringResource(
                        R.string.backup_import_dialog_skipped,
                        preview.skippedInvalidTasks,
                        preview.skippedInvalidBlacklist
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = { onConfirm(BackupImportMode.MERGE) },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = stringResource(R.string.backup_import_mode_merge))
            }
            OutlinedButton(
                onClick = { onConfirm(BackupImportMode.REPLACE) },
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.2.dp, ext.accentBorder.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = stringResource(R.string.backup_import_mode_replace))
            }
        }
    }
}
