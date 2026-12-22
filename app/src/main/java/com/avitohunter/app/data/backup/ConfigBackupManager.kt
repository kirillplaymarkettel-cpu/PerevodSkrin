package com.avitohunter.app.data.backup

import android.content.Context
import android.net.Uri
import com.avitohunter.app.BuildConfig
import com.avitohunter.app.domain.logic.ConfigBackupCodec
import com.avitohunter.app.domain.model.AppConfigurationSnapshot
import com.avitohunter.app.domain.model.BackupApplyReport
import com.avitohunter.app.domain.model.BackupImportMode
import com.avitohunter.app.domain.model.BackupParseResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

interface BackupStorageGateway {
    suspend fun readFullSnapshot(): AppConfigurationSnapshot
    suspend fun writeFullSnapshot(snapshot: AppConfigurationSnapshot, replaceAll: Boolean)
}

class ConfigBackupManager(
    private val context: Context,
    private val storageGateway: BackupStorageGateway
) {

    suspend fun exportToUri(targetUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val snapshot = storageGateway.readFullSnapshot()
            val payload = ConfigBackupCodec.encode(
                snapshot = snapshot,
                appVersionName = BuildConfig.VERSION_NAME
            )
            val stream = context.contentResolver.openOutputStream(targetUri, "wt")
                ?: throw IOException("Cannot open output stream for backup URI")
            stream.use { output ->
                output.write(payload.toByteArray(Charsets.UTF_8))
                output.flush()
            }
        }
    }

    suspend fun parseFromUri(sourceUri: Uri): Result<BackupParseResult> = withContext(Dispatchers.IO) {
        runCatching {
            val stream = context.contentResolver.openInputStream(sourceUri)
                ?: throw IOException("Cannot open input stream for backup URI")
            val rawJson = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            ConfigBackupCodec.decodeAndValidate(rawJson)
        }
    }

    suspend fun applyValidatedBackup(
        incoming: AppConfigurationSnapshot,
        mode: BackupImportMode
    ): Result<BackupApplyReport> = withContext(Dispatchers.IO) {
        runCatching {
            val current = storageGateway.readFullSnapshot()
            val (resultSnapshot, report) = ConfigBackupCodec.applyImport(
                current = current,
                incoming = incoming,
                mode = mode
            )
            storageGateway.writeFullSnapshot(
                snapshot = resultSnapshot,
                replaceAll = (mode == BackupImportMode.REPLACE)
            )
            report
        }
    }
}
