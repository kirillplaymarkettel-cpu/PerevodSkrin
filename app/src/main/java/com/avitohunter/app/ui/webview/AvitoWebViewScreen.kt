package com.avitohunter.app.ui.webview

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.ContentPasteGo
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.avitohunter.app.R
import com.avitohunter.app.data.network.AvitoScraperRepository
import com.avitohunter.app.ui.utils.OneClickReplyLauncher
import com.avitohunter.app.ui.viewmodel.AvitoWebViewViewModel
import com.avitohunter.app.ui.viewmodel.WebViewAutomationStage
import com.avitohunter.app.ui.viewmodel.WebViewCommand

private class AvitoJsBridge(
    private val onEvent: (type: String, detail: String) -> Unit
) {
    @JavascriptInterface
    fun onJsEvent(type: String?, detail: String?) {
        if (!type.isNullOrBlank()) {
            onEvent(type, detail.orEmpty())
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun AvitoWebViewScreen(
    listingId: Long?,
    viewModel: AvitoWebViewViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loadedInitialUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(listingId) {
        loadedInitialUrl = null
        viewModel.initialize(listingId)
    }

    LaunchedEffect(viewModel) {
        viewModel.commands.collect { command ->
            when (command) {
                is WebViewCommand.ExecuteJs -> {
                    webViewRef?.evaluateJavascript(command.script, null)
                }
                is WebViewCommand.CopyFallbackToClipboard -> {
                    OneClickReplyLauncher.copyToClipboard(context, command.text)
                }
                is WebViewCommand.ShowToast -> {
                    Toast.makeText(context, command.message.resolve(context), Toast.LENGTH_LONG).show()
                }
                WebViewCommand.CloseScreen -> {
                    onNavigateBack()
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { CookieManager.getInstance().flush() }
            webViewRef?.let { wv ->
                wv.stopLoading()
                wv.removeJavascriptInterface(AvitoWebSelectors.JS_BRIDGE_NAME)
                wv.webChromeClient = null
                wv.webViewClient = WebViewClient()
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.clearHistory()
                wv.loadUrl("about:blank")
                wv.removeAllViews()
                wv.destroy()
            }
            webViewRef = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (uiState.isLoginOnly) {
                            stringResource(R.string.webview_login_title)
                        } else {
                            stringResource(R.string.webview_reply_title)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (uiState.isLoginOnly) {
                        TextButton(
                            onClick = {
                                runCatching { CookieManager.getInstance().flush() }
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.webview_toast_cookies_saved),
                                    Toast.LENGTH_SHORT
                                ).show()
                                onNavigateBack()
                            }
                        ) {
                            Text(text = stringResource(R.string.webview_btn_done))
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (!uiState.isInitialized) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (!uiState.isLoginOnly) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val statusText = when (uiState.stage) {
                            WebViewAutomationStage.LOADING -> stringResource(R.string.webview_status_loading)
                            WebViewAutomationStage.OPENING_CHAT -> stringResource(R.string.webview_status_opening_chat)
                            WebViewAutomationStage.READY_MANUAL_SEND -> stringResource(R.string.webview_status_ready_manual)
                            WebViewAutomationStage.AUTO_SEND_COUNTDOWN -> stringResource(
                                R.string.webview_status_autosend_countdown,
                                uiState.countdownSecondsLeft
                            )
                            WebViewAutomationStage.SENT -> stringResource(R.string.webview_status_sent)
                            WebViewAutomationStage.AUTH_REQUIRED -> stringResource(R.string.webview_status_auth_required)
                            WebViewAutomationStage.SELECTOR_FALLBACK -> stringResource(R.string.webview_status_selector_fallback)
                            WebViewAutomationStage.RATE_LIMITED -> stringResource(R.string.webview_status_rate_limited)
                            WebViewAutomationStage.SELLER_COOLDOWN -> stringResource(R.string.webview_status_seller_cooldown)
                        }

                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )

                        uiState.preparedReply?.let { reply ->
                            Text(
                                text = reply.renderedText,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilledTonalButton(onClick = { viewModel.insertPreparedText() }) {
                                Icon(Icons.Default.ContentPasteGo, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text(text = stringResource(R.string.webview_btn_insert_chat))
                            }
                            OutlinedButton(onClick = { viewModel.switchTemplate() }) {
                                Icon(Icons.Default.Refresh, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text(text = stringResource(R.string.webview_btn_switch_template))
                            }
                            OutlinedButton(onClick = { viewModel.blacklistCurrentSeller() }) {
                                Icon(Icons.Default.Block, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text(text = stringResource(R.string.webview_btn_blacklist))
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.webview_toggle_autosend),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium
                            )
                            Switch(
                                checked = uiState.autoSendEnabled,
                                onCheckedChange = { viewModel.onAutoSendToggleRequested(it) }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            val targetUrl = uiState.initialUrl
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        settings.builtInZoomControls = false
                        settings.userAgentString = AvitoScraperRepository.MOBILE_USER_AGENT

                        val cookieManager = CookieManager.getInstance()
                        cookieManager.setAcceptCookie(true)
                        cookieManager.setAcceptThirdPartyCookies(this, true)

                        addJavascriptInterface(
                            AvitoJsBridge { type, detail ->
                                post { viewModel.onJsEvent(type, detail) }
                            },
                            AvitoWebSelectors.JS_BRIDGE_NAME
                        )

                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val target = request?.url?.toString()
                                return !AvitoWebSelectors.isAllowedAvitoUrl(target)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                runCatching { CookieManager.getInstance().flush() }
                                viewModel.onPageFinished(url)
                            }
                        }

                        webViewRef = this
                        if (targetUrl.isNotBlank()) {
                            loadedInitialUrl = targetUrl
                            loadUrl(targetUrl)
                        }
                    }
                },
                update = { wv ->
                    if (targetUrl.isNotBlank() && loadedInitialUrl != targetUrl) {
                        loadedInitialUrl = targetUrl
                        wv.loadUrl(targetUrl)
                    }
                }
            )
        }
    }

    if (uiState.showAutoSendRiskDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissAutoSendDialog() },
            title = { Text(text = stringResource(R.string.webview_autosend_dialog_title)) },
            text = { Text(text = stringResource(R.string.webview_autosend_dialog_body)) },
            confirmButton = {
                Button(onClick = { viewModel.confirmEnableAutoSend() }) {
                    Text(text = stringResource(R.string.webview_autosend_dialog_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissAutoSendDialog() }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
