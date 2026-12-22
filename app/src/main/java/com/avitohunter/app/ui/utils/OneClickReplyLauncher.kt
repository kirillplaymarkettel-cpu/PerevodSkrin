package com.avitohunter.app.ui.utils

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.avitohunter.app.domain.logic.FilterValidator
import com.avitohunter.app.ui.webview.AvitoWebSelectors

sealed interface OneClickLaunchResult {
    data object OpenedInAvito : OneClickLaunchResult
    data object OpenedInBrowser : OneClickLaunchResult
    data object NoAppAvailable : OneClickLaunchResult
    data object InvalidUrl : OneClickLaunchResult
}

object OneClickReplyLauncher {

    private const val CLIPBOARD_LABEL = "AvitoHunterMessage"

    fun copyToClipboard(context: Context, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(CLIPBOARD_LABEL, text))
    }

    fun copyAndOpenListing(
        context: Context,
        listingUrl: String,
        messageText: String
    ): OneClickLaunchResult {
        val trimmed = listingUrl.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true) &&
            !trimmed.startsWith("http://", ignoreCase = true)
        ) {
            return OneClickLaunchResult.InvalidUrl
        }

        copyToClipboard(context, messageText)

        val uri = Uri.parse(trimmed)
        if (FilterValidator.isAvitoHost(trimmed)) {
            val avitoIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(AvitoWebSelectors.AVITO_PACKAGE_NAME)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (avitoIntent.resolveActivity(context.packageManager) != null) {
                try {
                    context.startActivity(avitoIntent)
                    return OneClickLaunchResult.OpenedInAvito
                } catch (_: ActivityNotFoundException) {
                    // fallback to browser
                }
            }
        }

        val browserIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            if (browserIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(browserIntent)
                OneClickLaunchResult.OpenedInBrowser
            } else {
                OneClickLaunchResult.NoAppAvailable
            }
        } catch (_: ActivityNotFoundException) {
            OneClickLaunchResult.NoAppAvailable
        }
    }
}
