package com.avitohunter.app.ui.webview

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.view.ActionMode
import android.view.HapticFeedbackConstants
import android.view.Menu
import android.view.MenuItem
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ArrowForwardCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.avitohunter.app.R
import com.avitohunter.app.data.network.HiddenWebViewFetcher
import com.avitohunter.app.domain.logic.FilterValidator
import com.avitohunter.app.ui.viewmodel.AvitoBrowserViewModel
import com.avitohunter.app.ui.viewmodel.BrowserMode
import kotlinx.serialization.json.Json

private const val MENU_ITEM_ADD_STOPWORD_ID = 98412
private const val BROWSER_JS_BRIDGE = "AvitoHunterBrowserBridge"

private class StopWordAwareWebView(
    context: Context,
    private val addStopWordMenuTitle: String,
    private val onAddSelectedStopWord: (String) -> Unit
) : WebView(context) {

    private val json = Json { ignoreUnknownKeys = true }

    override fun startActionMode(callback: ActionMode.Callback?): ActionMode? {
        return super.startActionMode(wrapCallback(callback))
    }

    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? {
        return super.startActionMode(wrapCallback(callback), type)
    }

    private fun wrapCallback(delegate: ActionMode.Callback?): ActionMode.Callback? {
        if (delegate == null) return null
        return object : ActionMode.Callback2() {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                val created = delegate.onCreateActionMode(mode, menu)
                if (menu.findItem(MENU_ITEM_ADD_STOPWORD_ID) == null) {
                    menu.add(0, MENU_ITEM_ADD_STOPWORD_ID, 0, addStopWordMenuTitle)
                }
                return created
            }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
                return delegate.onPrepareActionMode(mode, menu)
            }

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                if (item.itemId == MENU_ITEM_ADD_STOPWORD_ID) {
                    evaluateJavascript(
                        "(function(){ return window.getSelection ? window.getSelection().toString() : ''; })();"
                    ) { raw ->
                        val text = decodeJsString(raw).trim()
                        if (text.isNotEmpty()) {
                            onAddSelectedStopWord(text)
                        }
                    }
                    mode.finish()
                    return true
                }
                return delegate.onActionItemClicked(mode, item)
            }

            override fun onDestroyActionMode(mode: ActionMode) {
                delegate.onDestroyActionMode(mode)
            }
        }
    }

    private fun decodeJsString(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return runCatching { json.decodeFromString<String>(raw) }.getOrDefault(raw.trim('"'))
    }
}

private class BrowserSellerBridge(
    private val onSellerFound: (url: String?, name: String?) -> Unit
) {
    @JavascriptInterface
    fun onSellerInfo(sellerUrl: String?, sellerName: String?) {
        onSellerFound(sellerUrl, sellerName)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun AvitoBrowserScreen(
    mode: BrowserMode,
    initialUrl: String,
    viewModel: AvitoBrowserViewModel,
    onSearchUrlPicked: (url: String, suggestedTitle: String) -> Unit,
    onCaptchaCookiesCollected: (rawCookieHeaders: List<String>) -> Unit,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val clipboard = LocalClipboardManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var addressInput by remember(initialUrl) { mutableStateOf(initialUrl) }
    var showRemoveBlacklistConfirm by remember { mutableStateOf(false) }

    val addStopWordLabel = stringResource(R.string.browser_context_add_stopword)

    LaunchedEffect(uiState.currentUrl) {
        if (uiState.currentUrl.isNotBlank()) {
            addressInput = uiState.currentUrl
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { uiText ->
            Toast.makeText(context, uiText.resolve(context), Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(uiState.activeBlacklistKeys, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (uiState.activeBlacklistKeys.isNotEmpty()) {
            wv.evaluateJavascript(buildHighlightBlacklistedScript(uiState.activeBlacklistKeys), null)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { CookieManager.getInstance().flush() }
            webViewRef?.let { wv ->
                wv.stopLoading()
                wv.removeJavascriptInterface(BROWSER_JS_BRIDGE)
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

    fun navigateToAddress(raw: String) {
        val resolved = FilterValidator.resolveBrowserAddressInput(raw)
        addressInput = resolved
        keyboard?.hide()
        webViewRef?.loadUrl(resolved)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = when (mode) {
                            BrowserMode.PICK_SEARCH_URL -> stringResource(R.string.browser_title_pick_search)
                            BrowserMode.VIEW_LISTING -> stringResource(R.string.browser_title_view_listing)
                            BrowserMode.SOLVE_CAPTCHA -> stringResource(R.string.captcha_solver_title)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (webViewRef?.canGoBack() == true) {
                                webViewRef?.goBack()
                            } else {
                                onNavigateBack()
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (uiState.detectedSellerCanonicalKey != null) {
                        val isBlacklisted = uiState.isSellerBlacklisted
                        val bgColor by animateColorAsState(
                            targetValue = if (isBlacklisted) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            label = "bl_btn_bg"
                        )
                        val fgColor by animateColorAsState(
                            targetValue = if (isBlacklisted) {
                                Color.White
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                            label = "bl_btn_fg"
                        )

                        Surface(
                            onClick = {
                                if (!uiState.isBlacklistActionBusy) {
                                    if (isBlacklisted) {
                                        showRemoveBlacklistConfirm = true
                                    } else {
                                        viewModel.addDetectedSellerToBlacklist {
                                            val haptic = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                                HapticFeedbackConstants.CONFIRM
                                            } else {
                                                HapticFeedbackConstants.LONG_PRESS
                                            }
                                            hostView.performHapticFeedback(haptic)
                                        }
                                    }
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = bgColor,
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.error),
                            modifier = Modifier.padding(end = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (uiState.isBlacklistActionBusy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        color = fgColor,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isBlacklisted) Icons.Default.Check else Icons.Default.PersonOff,
                                        contentDescription = null,
                                        tint = fgColor,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                Text(
                                    text = if (isBlacklisted) {
                                        stringResource(R.string.browser_btn_in_blacklist)
                                    } else {
                                        stringResource(R.string.browser_btn_add_blacklist)
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = fgColor
                                )
                            }
                        }
                    }

                    IconButton(onClick = { webViewRef?.reload() }) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.captcha_solver_reload_cd)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Полноценная компактная адресная строка (можно ввести avito.ru, olx, ebay, google.com или запрос)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = addressInput,
                    onValueChange = { addressInput = it },
                    placeholder = { Text(stringResource(R.string.browser_address_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    textStyle = MaterialTheme.typography.bodySmall,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { navigateToAddress(addressInput) }),
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    val clip = clipboard.getText()?.text?.trim().orEmpty()
                                    if (clip.isNotEmpty()) {
                                        navigateToAddress(clip)
                                    }
                                },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentPaste,
                                    contentDescription = stringResource(R.string.action_paste),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            if (addressInput.isNotEmpty()) {
                                IconButton(
                                    onClick = { navigateToAddress(addressInput) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = stringResource(R.string.browser_go_cd),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { addressInput = "" },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.action_cancel),
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                )

                // Компактная кнопка действия в одну строку (не съедает экран и не закрывает капчу!)
                when (mode) {
                    BrowserMode.PICK_SEARCH_URL -> {
                        Button(
                            onClick = {
                                val rawUrl = webViewRef?.url ?: uiState.currentUrl
                                val normalized = FilterValidator.normalizeAndValidateSearchUrl(rawUrl)
                                if (normalized == null) {
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.browser_pick_invalid_url),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    val cleanTitle = extractSuggestedTitle(
                                        webViewRef?.title ?: uiState.pageTitle
                                    )
                                    onSearchUrlPicked(normalized, cleanTitle)
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                        ) {
                            Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.browser_pick_grab_short_btn),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }

                    BrowserMode.SOLVE_CAPTCHA -> {
                        Button(
                            onClick = {
                                val cm = CookieManager.getInstance()
                                runCatching { cm.flush() }
                                val urls = linkedSetOf(
                                    webViewRef?.url.orEmpty(),
                                    initialUrl,
                                    "https://www.avito.ru",
                                    "https://m.avito.ru",
                                    "https://avito.ru"
                                ).filter { it.startsWith("http") }
                                val rawCookies = urls.mapNotNull { u ->
                                    runCatching { cm.getCookie(u) }.getOrNull()?.takeIf { it.isNotBlank() }
                                }
                                onCaptchaCookiesCollected(rawCookies)
                            },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                        ) {
                            if (uiState.captchaLooksSolved) {
                                Icon(Icons.Default.CheckCircle, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(
                                text = stringResource(R.string.webview_btn_done),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }

                    BrowserMode.VIEW_LISTING -> Unit
                }
            }

            if (mode == BrowserMode.VIEW_LISTING) {
                Text(
                    text = stringResource(R.string.browser_view_selection_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                )
            }

            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                factory = { ctx ->
                    StopWordAwareWebView(
                        context = ctx,
                        addStopWordMenuTitle = addStopWordLabel,
                        onAddSelectedStopWord = { selected ->
                            viewModel.addSelectedTextToStopWords(selected)
                        }
                    ).apply {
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
                        // Реальный User-Agent устройства (без "; wv") — исключает рассинхрон отпечатка
                        settings.userAgentString = HiddenWebViewFetcher.resolveCleanMobileUserAgent(ctx)

                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)

                        addJavascriptInterface(
                            BrowserSellerBridge { sellerUrl, sellerName ->
                                post { viewModel.onSellerDetected(sellerUrl, sellerName) }
                            },
                            BROWSER_JS_BRIDGE
                        )

                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val scheme = request?.url?.scheme?.lowercase().orEmpty()
                                return scheme != "https" && scheme != "http"
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                runCatching { CookieManager.getInstance().flush() }
                                val currentUrl = url ?: return
                                viewModel.onPageNavigated(currentUrl, view?.title.orEmpty())

                                view?.evaluateJavascript(UNLOCK_SELECTION_AND_DETECT_SELLER_JS, null)
                                view?.postDelayed({ view.evaluateJavascript(UNLOCK_SELECTION_AND_DETECT_SELLER_JS, null) }, 750L)
                                if (uiState.activeBlacklistKeys.isNotEmpty()) {
                                    view?.evaluateJavascript(
                                        buildHighlightBlacklistedScript(uiState.activeBlacklistKeys),
                                        null
                                    )
                                }
                                if (mode == BrowserMode.SOLVE_CAPTCHA) {
                                    view?.evaluateJavascript(
                                        "(function(){ return document.querySelector('[data-marker=\"item\"], [data-marker=\"item-view/title-info\"]') !== null; })();"
                                    ) { raw ->
                                        if (raw == "true") viewModel.onCaptchaSolvedDetected()
                                    }
                                }
                            }
                        }

                        webViewRef = this
                        loadUrl(initialUrl)
                    }
                }
            )
        }
    }

    if (showRemoveBlacklistConfirm) {
        AlertDialog(
            onDismissRequest = { showRemoveBlacklistConfirm = false },
            title = { Text(text = stringResource(R.string.browser_remove_bl_title)) },
            text = { Text(text = stringResource(R.string.browser_remove_bl_msg)) },
            confirmButton = {
                Button(
                    onClick = {
                        showRemoveBlacklistConfirm = false
                        viewModel.removeDetectedSellerFromBlacklist()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text(text = stringResource(R.string.browser_remove_bl_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveBlacklistConfirm = false }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

private fun extractSuggestedTitle(pageTitle: String): String {
    val cleaned = pageTitle
        .substringBefore("— Авито")
        .substringBefore("| Авито")
        .substringBefore("— OLX")
        .substringBefore("| eBay")
        .substringBefore("купить в")
        .trim()
        .trim('-', '—', '|', ' ')
    return cleaned.take(40)
}

private val UNLOCK_SELECTION_AND_DETECT_SELLER_JS = """
(function() {
  try {
    if (!document.getElementById('avitohunter-select-style')) {
      var st = document.createElement('style');
      st.id = 'avitohunter-select-style';
      st.textContent = '* { -webkit-user-select: text !important; user-select: text !important; }';
      document.head.appendChild(st);
    }
    var sellerLink = document.querySelector('[data-marker="seller-info/summary"] a[href*="/user/"], [data-marker="seller-info/summary"] a[href*="/brands/"], [data-marker="seller-info/summary"] a[href*="/shops/"], [data-marker="seller-info"] a[href*="/user/"], [data-marker="seller-info"] a[href*="/brands/"], [data-marker="seller-info"] a[href*="/shops/"]');
    if (!sellerLink && document.querySelector('[data-marker="item-view/title-info"], [data-marker="item-view/item-description"]')) {
      sellerLink = document.querySelector('a[href*="/user/"], a[href*="/brands/"], a[href*="/shops/"]');
    }
    var sellerNameEl = document.querySelector('[data-marker="seller-info/name"]');
    var url = sellerLink ? sellerLink.href : '';
    var name = sellerNameEl ? (sellerNameEl.innerText || '').trim() : (sellerLink ? (sellerLink.innerText || '').trim() : '');
    if (window.$BROWSER_JS_BRIDGE && window.$BROWSER_JS_BRIDGE.onSellerInfo) {
      window.$BROWSER_JS_BRIDGE.onSellerInfo(url, name);
    }
  } catch (e) {}
})();
""".trimIndent()

private fun buildHighlightBlacklistedScript(keys: Set<String>): String {
    val escapedArray = keys.take(500).joinToString(prefix = "[", postfix = "]", separator = ",") { key ->
        "\"${AvitoWebSelectors.escapeJsString(key)}\""
    }
    return """
        (function() {
          try {
            var bl = $escapedArray;
            var items = document.querySelectorAll('[data-marker="item"]');
            for (var i = 0; i < items.length; i++) {
              var link = items[i].querySelector('a[href*="/user/"], a[href*="/brands/"], a[href*="/shops/"]');
              if (!link) continue;
              var href = (link.href || '').toLowerCase();
              for (var j = 0; j < bl.length; j++) {
                if (href.indexOf(bl[j]) !== -1) {
                  items[i].style.opacity = '0.45';
                  items[i].style.outline = '2px solid #DC2626';
                  items[i].style.borderRadius = '8px';
                  break;
                }
              }
            }
          } catch (e) {}
        })();
    """.trimIndent()
}
