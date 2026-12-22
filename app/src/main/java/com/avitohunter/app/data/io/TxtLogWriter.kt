package com.avitohunter.app.data.io

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.avitohunter.app.domain.logic.MessageTemplateEngine
import com.avitohunter.app.domain.model.FoundListing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class TxtLogWriter(private val context: Context) {

    private val writeMutex = Mutex()
    private val dateFormatter = DateTimeFormatter.ofPattern("dd.MM HH:mm", Locale.ROOT)

    @Volatile
    private var mediaStoreUnavailableLogged = false

    @Volatile
    private var mediaStoreDisabledForSession = false

    fun formatListingLine(listing: FoundListing): String {
        val formattedTime = Instant.ofEpochMilli(listing.foundAtMillis)
            .atZone(ZoneId.systemDefault())
            .format(dateFormatter)
        val priceFormatted = MessageTemplateEngine.formatRubPrice(listing.priceRub)
        val attrPart = listing.matchedAttributeBadge?.takeIf { it.isNotBlank() }
            ?: listing.batteryPercent?.let { "АКБ: $it%" }
        val attrSegment = if (!attrPart.isNullOrBlank()) " | $attrPart" else ""
        val sellerRatingText = listing.sellerRating?.let {
            String.format(Locale.US, "%.1f", it)
        } ?: "—"

        return "[$formattedTime] ${listing.title} — $priceFormatted$attrSegment | " +
            "${listing.sellerName} ($sellerRatingText) | ${listing.listingUrl}"
    }

    suspend fun appendListing(
        listing: FoundListing,
        customSafUriString: String?
    ): Result<Uri> = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            runCatching {
                val line = formatListingLine(listing) + "\n"
                val customUri = customSafUriString?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
                if (customUri != null) {
                    appendToContentUri(customUri, line)
                    runCatching { appendToLocalBackupFile(line) }
                    customUri
                } else {
                    appendToDefaultLogFile(line)
                }
            }.onFailure { err ->
                DiagnosticLogStore.log("TXT_LOG", "WRITE FAIL: ${err.javaClass.simpleName}: ${err.message}")
            }
        }
    }

    suspend fun resolveReadableLogUri(customSafUriString: String?): Uri? = withContext(Dispatchers.IO) {
        val customUri = customSafUriString?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
        if (customUri != null && canOpenForRead(customUri)) {
            return@withContext customUri
        }

        val localFile = legacyLogFile()
        if (localFile.exists() && localFile.length() > 0L) {
            val localUri = runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", localFile)
            }.getOrNull()
            if (localUri != null) return@withContext localUri
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !mediaStoreDisabledForSession) {
            val mediaUri = runCatching { findExistingMediaStoreLogUri() }.getOrNull()
            if (mediaUri != null && canOpenForRead(mediaUri)) {
                return@withContext mediaUri
            }
        }

        null
    }

    private fun canOpenForRead(uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { true } ?: false
        }.getOrDefault(false)
    }

    private fun appendToContentUri(uri: Uri, line: String) {
        val appended = runCatching {
            context.contentResolver.openOutputStream(uri, "wa")?.use { out ->
                out.write(line.toByteArray(Charsets.UTF_8))
                out.flush()
                true
            } ?: false
        }.getOrDefault(false)

        if (!appended) {
            val existing = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrDefault("")
            val out = context.contentResolver.openOutputStream(uri, "wt")
                ?: throw IOException("Cannot write to log URI: $uri")
            out.use {
                it.write((existing + line).toByteArray(Charsets.UTF_8))
                it.flush()
            }
        }
    }

    private fun appendToLocalBackupFile(line: String): File {
        val file = legacyLogFile()
        file.parentFile?.mkdirs()
        file.appendText(line, Charsets.UTF_8)
        return file
    }

    private fun appendToDefaultLogFile(line: String): Uri {
        val localFile = appendToLocalBackupFile(line)
        val localUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", localFile)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !mediaStoreDisabledForSession) {
            val mediaResult = runCatching {
                val uri = findExistingMediaStoreLogUri() ?: createMediaStoreLogUri()
                appendToContentUri(uri, line)
                uri
            }
            if (mediaResult.isSuccess) {
                return mediaResult.getOrThrow()
            } else {
                mediaStoreDisabledForSession = true
                if (!mediaStoreUnavailableLogged) {
                    mediaStoreUnavailableLogged = true
                    val err = mediaResult.exceptionOrNull()
                    DiagnosticLogStore.log(
                        "TXT_LOG",
                        "MediaStore disabled for session -> using local file (${err?.javaClass?.simpleName}: ${err?.message?.take(120)})"
                    )
                }
            }
        }
        return localUri
    }

    private fun mediaStoreCollection(): Uri {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Files.getContentUri("external")
        }
    }

    private fun findExistingMediaStoreLogUri(): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val collection = mediaStoreCollection()
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
        val args = arrayOf(DEFAULT_LOG_FILE_NAME, "%$DEFAULT_SUBDIR%")

        context.contentResolver.query(collection, projection, selection, args, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                val candidate = ContentUris.withAppendedId(collection, id)
                if (canOpenForRead(candidate)) {
                    return candidate
                }
            }
        }
        return null
    }

    private fun createMediaStoreLogUri(): Uri {
        val collection = mediaStoreCollection()
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, DEFAULT_LOG_FILE_NAME)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOCUMENTS}/$DEFAULT_SUBDIR/"
                )
            }
        }
        return context.contentResolver.insert(collection, values)
            ?: throw IOException("Failed to create MediaStore log file")
    }

    private fun legacyLogFile(): File {
        val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir
        return File(File(baseDir, DEFAULT_SUBDIR), DEFAULT_LOG_FILE_NAME)
    }

    companion object {
        const val DEFAULT_SUBDIR = "AvitoHunter"
        const val DEFAULT_LOG_FILE_NAME = "found_listings.txt"
    }
}
