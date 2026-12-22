package com.avitohunter.app.ui.utils

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.TextUtils
import com.avitohunter.app.domain.model.FoundListing
import com.avitohunter.app.service.AssistTaskStore
import com.avitohunter.app.service.AvitoAssistService
import com.avitohunter.app.ui.webview.AvitoWebSelectors

sealed interface AssistLaunchResult {
    data object LaunchedInAvito : AssistLaunchResult
    data object AssistServiceNotEnabled : AssistLaunchResult
    data object AvitoAppNotInstalled : AssistLaunchResult
    data object InvalidListingUrl : AssistLaunchResult
}

object AssistReplyLauncher {

    fun isAssistServiceEnabled(context: Context): Boolean {
        val enabledFlag = Settings.Secure.getInt(
            context.contentResolver,
            Settings.Secure.ACCESSIBILITY_ENABLED,
            0
        )
        if (enabledFlag != 1) return false

        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false

        val expectedComponent = ComponentName(context, AvitoAssistService::class.java)
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)

        while (splitter.hasNext()) {
            val rawEntry = splitter.next()
            val parsed = ComponentName.unflattenFromString(rawEntry)
            if (parsed == expectedComponent) return true
        }
        return false
    }

    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun launchAssistForListing(
        context: Context,
        listing: FoundListing,
        avitoItemId: String,
        messageText: String,
        autoSend: Boolean,
        taskStore: AssistTaskStore = AssistTaskStore.shared
    ): AssistLaunchResult {
        if (!isAssistServiceEnabled(context)) {
            return AssistLaunchResult.AssistServiceNotEnabled
        }
        if (!AvitoWebSelectors.isAllowedAvitoUrl(listing.listingUrl)) {
            return AssistLaunchResult.InvalidListingUrl
        }

        val avitoIntent = Intent(Intent.ACTION_VIEW, Uri.parse(listing.listingUrl)).apply {
            setPackage(AvitoWebSelectors.AVITO_PACKAGE_NAME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        if (avitoIntent.resolveActivity(context.packageManager) == null) {
            return AssistLaunchResult.AvitoAppNotInstalled
        }

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("AvitoHunterAssist", messageText))

        taskStore.enqueueOneShotTask(
            listingId = listing.id,
            avitoItemId = avitoItemId,
            sellerCanonicalKey = listing.sellerCanonicalKey,
            messageText = messageText,
            autoSend = autoSend,
            timeoutMillis = AssistTaskStore.DEFAULT_TIMEOUT_MILLIS
        )

        return try {
            context.startActivity(avitoIntent)
            AssistLaunchResult.LaunchedInAvito
        } catch (_: ActivityNotFoundException) {
            taskStore.killActiveTask()
            AssistLaunchResult.AvitoAppNotInstalled
        }
    }
}
