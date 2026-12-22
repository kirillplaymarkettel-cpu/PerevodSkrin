package com.avitohunter.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.avitohunter.app.BuildConfig
import com.avitohunter.app.R
import com.avitohunter.app.domain.logic.MessageTemplateEngine
import com.avitohunter.app.domain.logic.SearchTaskShareCodec
import com.avitohunter.app.domain.model.FeedFilterMode
import com.avitohunter.app.domain.model.FoundListing
import com.avitohunter.app.domain.model.MonitorRunState
import com.avitohunter.app.domain.model.NumericRangeRule
import com.avitohunter.app.domain.model.PreparedReply
import com.avitohunter.app.domain.model.ReplyStatus
import com.avitohunter.app.domain.model.ResponseMode
import com.avitohunter.app.domain.model.SearchTask
import com.avitohunter.app.domain.model.ValidationError
import com.avitohunter.app.ui.components.ConfirmDangerDialog
import com.avitohunter.app.ui.components.InfoHelpIcon
import com.avitohunter.app.ui.components.LiveMonitorToggleButton
import com.avitohunter.app.ui.components.StyledModalDialog
import com.avitohunter.app.ui.navigation.PickedSearchResult
import com.avitohunter.app.ui.theme.LocalAvitoColors
import com.avitohunter.app.ui.utils.BatteryOptimizationHelper
import com.avitohunter.app.ui.utils.BrowserPickerHelper
import com.avitohunter.app.ui.utils.ErrorReasonFormatter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.avitohunter.app.ui.viewmodel.MonitorUiEvent
import com.avitohunter.app.ui.viewmodel.MonitorUiState
import com.avitohunter.app.ui.viewmodel.MonitorViewModel
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MonitorScreen(
    viewModel: MonitorViewModel,
    pickedSearchResult: PickedSearchResult?,
    onPickedSearchConsumed: () -> Unit,
    onOpenWebViewForListing: (Long) -> Unit,
    onOpenListingInBrowser: (String) -> Unit,
    onOpenSearchUrlPicker: () -> Unit,
    onOpenCaptchaSolver: (String) -> Unit,
    onOpenTrash: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val ext = LocalAvitoColors.current
    val snackbarHostState = remember { SnackbarHostState() }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val formErrors by viewModel.taskFormErrors.collectAsStateWithLifecycle()
    val duplicatePrompt by viewModel.duplicateSellerPrompt.collectAsStateWithLifecycle()

    var editingTask by remember { mutableStateOf<SearchTask?>(null) }
    var prefillUrl by rememberSaveable { mutableStateOf("") }
    var prefillName by rememberSaveable { mutableStateOf("") }
    var showColorLegendDialog by remember { mutableStateOf(false) }
    var showTaskDialog by rememberSaveable { mutableStateOf(false) }
    var showLogMenu by remember { mutableStateOf(false) }
    var showClearFeedConfirm by rememberSaveable { mutableStateOf(false) }
    var revealedTaskState by remember { mutableStateOf<Pair<Long, Int>?>(null) }
    var tasksSectionExpanded by rememberSaveable { mutableStateOf(true) }
    var feedSectionExpanded by rememberSaveable { mutableStateOf(true) }
    val expandedFeedGroupIds = remember { mutableStateMapOf<Long, Boolean>() }
    val showBlacklistedInFeed = uiState.settings.showBlacklistedInFeed || !uiState.filterConfig.blacklistMasterEnabled
    val visibleFeedGroups = remember(uiState.feedGroups, showBlacklistedInFeed) {
        if (showBlacklistedInFeed) {
            uiState.feedGroups
        } else {
            uiState.feedGroups.mapNotNull { group ->
                val kept = group.listings.filterNot { it.isBlacklistedSeller }
                if (kept.isEmpty()) null else group.copy(listings = kept)
            }
        }
    }

    // При возврате из встроенного мини-браузера с выбранной ссылкой — сразу открываем форму задачи
    LaunchedEffect(pickedSearchResult) {
        val picked = pickedSearchResult ?: return@LaunchedEffect
        prefillUrl = picked.url
        if (prefillName.isBlank()) {
            prefillName = picked.suggestedTitle
        }
        showTaskDialog = true
        onPickedSearchConsumed()
    }

    // Тикер: 1 сек при активном обратном отсчёте и 15 сек в фоне для обновления 5-минутной подсветки свежих карточек
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(uiState.runtime.nextCheckAtMillis, uiState.runtime.runState) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(if (uiState.runtime.nextCheckAtMillis != null) 1_000L else 15_000L)
        }
    }

    var isIgnoringBattery by remember {
        mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context))
    }
    var hasNotifPermission by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> hasNotifPermission = granted }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isIgnoringBattery = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)
                hasNotifPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val undoLabel = stringResource(R.string.action_undo)
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is MonitorUiEvent.ShowToast -> {
                    val duration = if (event.isLong) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
                    Toast.makeText(context, event.text.resolve(context), duration).show()
                }
                is MonitorUiEvent.ShowTaskTrashedUndo -> {
                    val res = snackbarHostState.showSnackbar(
                        message = context.getString(R.string.trash_moved_item_snackbar, event.taskName),
                        actionLabel = undoLabel,
                        duration = SnackbarDuration.Short
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        viewModel.undoTaskTrash(event.taskId)
                    }
                }
                is MonitorUiEvent.ShowSellerBlacklistedUndo -> {
                    val res = snackbarHostState.showSnackbar(
                        message = context.getString(R.string.monitor_toast_blacklisted),
                        actionLabel = undoLabel,
                        duration = SnackbarDuration.Short
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        viewModel.undoBlacklistSeller(event.canonicalKey)
                    }
                }
                is MonitorUiEvent.ShowListingHiddenUndo -> {
                    val res = snackbarHostState.showSnackbar(
                        message = context.getString(R.string.monitor_listing_hidden_snackbar, event.title.take(36)),
                        actionLabel = undoLabel,
                        duration = SnackbarDuration.Short
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        viewModel.restoreListing(event.listingId)
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_brand_logo),
                            contentDescription = stringResource(R.string.app_name),
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "v${BuildConfig.VERSION_NAME.substringBefore('-')}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showColorLegendDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = stringResource(R.string.monitor_color_legend_title)
                        )
                    }
                    IconButton(
                        onClick = {
                            editingTask = null
                            showTaskDialog = true
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = stringResource(R.string.monitor_add_task_btn)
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
            // 1. Компактная живая панель статуса и Старт / Пауза
            item(key = "live_status_panel") {
                MonitorLiveControlCard(
                    uiState = uiState,
                    nowMillis = nowMillis,
                    onToggleStartPause = { viewModel.toggleMonitor(context) },
                    onScanOnce = { viewModel.scanOnceNow(context) },
                    onRetryNow = { viewModel.retryNow(context) },
                    onOpenCaptcha = { onOpenCaptchaSolver(viewModel.resolveCaptchaTargetUrl()) }
                )
            }

            // 2. Разрешение уведомлений (Android 13+)
            if (!hasNotifPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                item(key = "notif_perm") {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.NotificationsActive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.monitor_notif_perm_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            FilledTonalButton(
                                onClick = {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            ) {
                                Text(stringResource(R.string.monitor_notif_perm_btn))
                            }
                        }
                    }
                }
            }

            // 3. Оптимизация батареи (компактный баннер)
            if (!isIgnoringBattery) {
                item(key = "battery_opt") {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, ext.cardBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.BatteryAlert,
                                contentDescription = null,
                                tint = ext.warningAmber
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.monitor_battery_hint_short),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    BatteryOptimizationHelper.requestIgnoreBatteryOptimizations(context)
                                }
                            ) {
                                Text(stringResource(R.string.monitor_battery_disable_short_btn))
                            }
                        }
                    }
                }
            }

            // 4. Задачи поиска
            item(key = "tasks_hdr") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { tasksSectionExpanded = !tasksSectionExpanded }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.monitor_tasks_section_title, uiState.tasks.size),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            imageVector = if (tasksSectionExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            onClick = onOpenSearchUrlPicker,
                            shape = RoundedCornerShape(14.dp),
                            color = ext.headerTint,
                            border = BorderStroke(1.2.dp, ext.accentBorder.copy(alpha = 0.8f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    Icons.Default.Public,
                                    null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(17.dp)
                                )
                                Text(
                                    text = stringResource(R.string.monitor_pick_on_avito_btn),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        var showBrowserMenu by remember { mutableStateOf(false) }
                        val installedBrowsers = remember(context) {
                            BrowserPickerHelper.getInstalledBrowsers(context)
                        }
                        val builtInLabel = stringResource(R.string.settings_browser_builtin)

                        Box {
                            Surface(
                                onClick = { showBrowserMenu = true },
                                shape = RoundedCornerShape(14.dp),
                                color = ext.headerTint,
                                border = BorderStroke(1.2.dp, ext.accentBorder.copy(alpha = 0.8f))
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ArrowDropDown,
                                        contentDescription = stringResource(R.string.monitor_switch_browser_cd),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = showBrowserMenu,
                                onDismissRequest = { showBrowserMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(builtInLabel) },
                                    trailingIcon = if (uiState.settings.preferredBrowserPackage.isBlank()) {
                                        { Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary) }
                                    } else null,
                                    onClick = {
                                        showBrowserMenu = false
                                        viewModel.setPreferredBrowserPackage("", builtInLabel)
                                    }
                                )
                                installedBrowsers.forEach { browser ->
                                    val isSelected = uiState.settings.preferredBrowserPackage == browser.packageName
                                    DropdownMenuItem(
                                        text = { Text(browser.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        trailingIcon = if (isSelected) {
                                            { Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary) }
                                        } else null,
                                        onClick = {
                                            showBrowserMenu = false
                                            viewModel.setPreferredBrowserPackage(browser.packageName, browser.label)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (tasksSectionExpanded && uiState.tasks.isEmpty()) {
                item(key = "tasks_empty") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, ext.cardBorder)
                    ) {
                        Text(
                            text = stringResource(R.string.monitor_tasks_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else if (tasksSectionExpanded) {
                items(uiState.tasks, key = { "task_${it.id}" }) { task ->
                    SearchTaskCard(
                        task = task,
                        isScanningNow = uiState.runtime.isScanningNow && uiState.runtime.activeTaskId == task.id,
                        nowMillis = nowMillis,
                        listingCount = uiState.taskListingCounts[task.id] ?: 0,
                        isFilterSelected = uiState.selectedTaskIdFilter == task.id,
                        onToggleFilter = { viewModel.toggleTaskFilter(task.id) },
                        onToggleEnabled = { viewModel.setTaskEnabled(task.id, it) },
                        onClickOpenUrl = {
                            val extPkg = uiState.settings.preferredBrowserPackage
                            if (extPkg.isNotBlank() && BrowserPickerHelper.openUrlInExternalBrowser(context, task.url, extPkg)) {
                                // opened in chosen external browser
                            } else {
                                onOpenListingInBrowser(task.url)
                            }
                        },
                        onSwipeEdit = {
                            editingTask = task
                            prefillName = task.name
                            prefillUrl = task.url
                            viewModel.clearTaskFormErrors()
                            showTaskDialog = true
                        },
                        onShareTask = { viewModel.shareSearchTask(context, task) },
                        onSwipeDelete = { viewModel.moveTaskToTrash(task) }
                    )
                }
            }

            // 5. Заголовок ленты + чипы фильтрации + очистка
            item(key = "feed_hdr") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider(color = ext.cardBorder)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { feedSectionExpanded = !feedSectionExpanded }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.monitor_listings_section_title,
                                    uiState.visibleCount
                                ),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Icon(
                                imageVector = if (feedSectionExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        if (uiState.visibleCount > 0) {
                            IconButton(onClick = { showClearFeedConfirm = true }) {
                                Icon(
                                    imageVector = Icons.Default.DeleteSweep,
                                    contentDescription = stringResource(R.string.monitor_clear_feed_cd),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (feedSectionExpanded) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FilterChip(
                                selected = uiState.feedFilterMode == FeedFilterMode.ALL,
                                onClick = { viewModel.setFeedFilterMode(FeedFilterMode.ALL) },
                                label = { Text(stringResource(R.string.monitor_feed_filter_all)) }
                            )
                            FilterChip(
                                selected = uiState.feedFilterMode == FeedFilterMode.UNREPLIED_ONLY,
                                onClick = { viewModel.setFeedFilterMode(FeedFilterMode.UNREPLIED_ONLY) },
                                label = { Text(stringResource(R.string.monitor_feed_filter_unreplied)) }
                            )
                            FilterChip(
                                selected = uiState.settings.showBlacklistedInFeed || !uiState.filterConfig.blacklistMasterEnabled,
                                onClick = { viewModel.toggleShowBlacklistedInFeed() },
                                label = { Text(stringResource(R.string.monitor_feed_filter_show_bl)) }
                            )
                            uiState.selectedTaskIdFilter?.let { filterId ->
                                val selectedTitle = uiState.tasks.firstOrNull { it.id == filterId }?.name.orEmpty()
                                InputChip(
                                    selected = true,
                                    onClick = { viewModel.toggleTaskFilter(filterId) },
                                    label = {
                                        Text(
                                            text = selectedTitle.ifBlank { "#$filterId" },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    trailingIcon = {
                                        Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (feedSectionExpanded) {
                if (visibleFeedGroups.isEmpty()) {
                    item(key = "feed_empty") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, ext.cardBorder)
                        ) {
                            Text(
                                text = stringResource(R.string.monitor_listings_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                } else {
                    visibleFeedGroups.forEach { group ->
                        val isGroupExpanded = expandedFeedGroupIds[group.taskId] ?: true
                        val isGroupUnread = group.hasUnreadNew && group.listings.isNotEmpty()
                        item(key = "feed_group_hdr_${group.taskId}") {
                            Surface(
                                onClick = {
                                    expandedFeedGroupIds[group.taskId] = !isGroupExpanded
                                    if (isGroupUnread) {
                                        viewModel.markTaskRead(group.taskId)
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isGroupUnread) ext.freshPurpleContainer else ext.headerTint,
                                border = BorderStroke(
                                    width = if (isGroupUnread) 1.5.dp else 1.dp,
                                    color = if (isGroupUnread) ext.freshPurple else ext.accentBorder.copy(alpha = 0.55f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = group.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isGroupUnread) ext.freshPurple else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    val groupTotal = group.totalFoundCount.coerceAtLeast(group.listings.size)
                                    val groupUnread = if (isGroupUnread) group.unreadNewCount.coerceAtLeast(0) else 0
                                    val groupBase = (groupTotal - groupUnread).coerceAtLeast(0)
                                    val groupCounterText = if (groupUnread > 0) {
                                        "$groupBase +$groupUnread"
                                    } else {
                                        groupTotal.toString()
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (isGroupUnread) ext.freshPurpleContainer else MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(
                                            1.dp,
                                            if (isGroupUnread) ext.freshPurple else ext.accentBorder.copy(alpha = 0.6f)
                                        )
                                    ) {
                                        Text(
                                            text = groupCounterText,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isGroupUnread) ext.freshPurple else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                    Icon(
                                        imageVector = if (isGroupExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = null,
                                        tint = if (isGroupUnread) ext.freshPurple else ext.accentBorder,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        if (isGroupExpanded) {
                            items(group.listings, key = { "listing_${it.id}" }) { listing ->
                                CompactListingCard(
                                    listing = listing,
                                    nowMillis = nowMillis,
                                    responseMode = uiState.settings.responseMode,
                                    previewReply = uiState.previewReplies[listing.id],
                                    swipeActionMode = uiState.settings.swipeActionMode,
                                    showReplyButton = uiState.settings.showListingReplyButton,
                                    isBlacklisting = listing.id in uiState.blacklistingListingIds,
                                    onCardClick = {
                                        viewModel.markListingViewed(listing.id, listing.taskId)
                                        val extPkg = uiState.settings.preferredBrowserPackage
                                        if (extPkg.isNotBlank() && BrowserPickerHelper.openUrlInExternalBrowser(context, listing.listingUrl, extPkg)) {
                                            // opened externally
                                        } else {
                                            onOpenListingInBrowser(listing.listingUrl)
                                        }
                                    },
                                    onSellerClick = {
                                        val targetSellerUrl = listing.sellerUrl.ifBlank { listing.listingUrl }
                                        val extPkg = uiState.settings.preferredBrowserPackage
                                        if (extPkg.isNotBlank() && BrowserPickerHelper.openUrlInExternalBrowser(context, targetSellerUrl, extPkg)) {
                                            // opened externally
                                        } else {
                                            onOpenListingInBrowser(targetSellerUrl)
                                        }
                                    },
                                    onReplyClick = {
                                        viewModel.triggerReplyForListing(
                                            context = context,
                                            listing = listing,
                                            onOpenWebView = onOpenWebViewForListing
                                        )
                                    },
                                    onSwitchTemplate = { viewModel.cycleTemplateForListing(listing) },
                                    onBlacklistSeller = { viewModel.blacklistSeller(listing) },
                                    onHide = { viewModel.hideListing(listing.id, listing.title) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

        if (showColorLegendDialog) {
        AlertDialog(
            onDismissRequest = { showColorLegendDialog = false },
            title = { Text(stringResource(R.string.monitor_color_legend_title)) },
            text = { Text(stringResource(R.string.monitor_color_legend_body)) },
            confirmButton = {
                TextButton(onClick = { showColorLegendDialog = false }) {
                    Text(stringResource(R.string.action_ok))
                }
            }
        )
    }

    if (showTaskDialog) {
        SearchTaskEditorDialog(
            initialTask = editingTask,
            initialName = prefillName,
            initialUrl = prefillUrl,
            errors = formErrors,
            onPickInBrowser = { currentName ->
                prefillName = currentName
                showTaskDialog = false
                onOpenSearchUrlPicker()
            },
            onDismiss = {
                showTaskDialog = false
                viewModel.clearTaskFormErrors()
            },
            onSave = { name, url, numericRules, targetPrice, minPrice, maxPrice ->
                viewModel.saveSearchTask(
                    existingTask = editingTask,
                    name = name,
                    url = url,
                    numericRules = numericRules,
                    targetPriceRub = targetPrice,
                    minPriceRub = minPrice,
                    maxPriceRub = maxPrice,
                    onSaved = { showTaskDialog = false }
                )
            }
        )
    }

    if (duplicatePrompt != null) {
        StyledModalDialog(
            title = stringResource(R.string.monitor_dup_seller_dialog_title),
            onDismiss = { viewModel.dismissDuplicateSellerPrompt() },
            confirmText = stringResource(R.string.monitor_dup_seller_dialog_confirm),
            onConfirm = {
                viewModel.confirmDuplicateSellerReply(
                    context = context,
                    onOpenWebView = onOpenWebViewForListing
                )
            },
            dismissText = stringResource(R.string.action_cancel)
        ) {
            Text(text = stringResource(R.string.monitor_dup_seller_dialog_body))
        }
    }

    if (showClearFeedConfirm) {
        ConfirmDangerDialog(
            title = stringResource(R.string.monitor_clear_feed_title),
            message = stringResource(R.string.monitor_clear_feed_msg),
            confirmText = stringResource(R.string.monitor_clear_feed_confirm),
            onConfirm = {
                showClearFeedConfirm = false
                viewModel.clearFeed()
            },
            onDismiss = { showClearFeedConfirm = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonitorLiveControlCard(
    uiState: MonitorUiState,
    nowMillis: Long,
    onToggleStartPause: () -> Unit,
    onScanOnce: () -> Unit,
    onRetryNow: () -> Unit,
    onOpenCaptcha: () -> Unit
) {
    val ext = LocalAvitoColors.current
    val runtime = uiState.runtime

    val secondsUntilNext = runtime.nextCheckAtMillis?.let { target ->
        ((target - nowMillis) / 1_000L).toInt().coerceAtLeast(0)
    }

    val buttonLabel = when (runtime.runState) {
        MonitorRunState.ACTIVE -> stringResource(R.string.monitor_live_btn_active)
        MonitorRunState.SILENT_NIGHT -> stringResource(R.string.monitor_state_silent_night)
        MonitorRunState.PAUSED_NIGHT -> stringResource(R.string.monitor_state_paused_night)
        MonitorRunState.PAUSED_CAPTCHA -> stringResource(R.string.monitor_state_paused_captcha)
        MonitorRunState.PAUSED_TIMEOUT_6H -> stringResource(R.string.monitor_state_paused_timeout)
        MonitorRunState.PAUSED_MANUAL -> stringResource(R.string.monitor_live_btn_resume)
        MonitorRunState.IDLE -> stringResource(R.string.monitor_live_btn_start)
    }

    val buttonSubtitle = when {
        runtime.isScanningNow && !runtime.activeTaskName.isNullOrBlank() ->
            stringResource(R.string.monitor_live_scanning_task, runtime.activeTaskName)
        runtime.runState == MonitorRunState.ACTIVE && secondsUntilNext != null ->
            stringResource(R.string.monitor_live_next_in_sec, secondsUntilNext)
        runtime.runState == MonitorRunState.SILENT_NIGHT && secondsUntilNext != null ->
            stringResource(R.string.monitor_live_next_in_sec, secondsUntilNext)
        runtime.runState == MonitorRunState.PAUSED_TIMEOUT_6H ->
            stringResource(R.string.monitor_timeout_tap_to_extend)
        runtime.runState == MonitorRunState.IDLE || runtime.runState == MonitorRunState.PAUSED_MANUAL ->
            stringResource(R.string.monitor_live_idle_subtitle, uiState.tasks.count { it.isEnabled })
        else -> null
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ext.cardBorder)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LiveMonitorToggleButton(
                runState = runtime.runState,
                isScanningNow = runtime.isScanningNow,
                label = buttonLabel,
                subtitle = buttonSubtitle,
                onClick = onToggleStartPause,
                onRefreshOnceClick = onScanOnce
            )

            // Компактные метрики и время мониторинга (с защитой от слипания на узких экранах)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.monitor_compact_feed_line,
                            uiState.visibleCount,
                            uiState.settings.maxFeedListings
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    if (runtime.sessionStartedAtMillis != null || runtime.lastCheckAtMillis != null) {
                        val fmt = remember { DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT) }
                        val startStr = runtime.sessionStartedAtMillis?.let {
                            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(fmt)
                        }
                        val lastStr = runtime.lastCheckAtMillis?.let {
                            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(fmt)
                        }
                        val lastMs = runtime.lastCheckAtMillis
                        val startMs = runtime.sessionStartedAtMillis
                        val validLast = lastMs != null && (startMs == null || lastMs >= startMs)
                        val rangeStr = when {
                            startStr != null && lastStr != null && validLast -> "$startStr — $lastStr"
                            startStr != null -> "с $startStr"
                            else -> lastStr.orEmpty()
                        }
                        Text(
                            text = rangeStr,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                Text(
                    text = stringResource(
                        R.string.monitor_compact_filtered_line,
                        runtime.sessionFilteredOutCount
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }

            if (runtime.runState == MonitorRunState.PAUSED_CAPTCHA) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val rawReason = runtime.captchaReason
                            ?: runtime.lastErrorMessage
                            ?: stringResource(R.string.monitor_captcha_reason_unknown)
                        val reason = ErrorReasonFormatter.format(rawReason)
                        Text(
                            text = stringResource(R.string.monitor_captcha_reason_label, reason),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = stringResource(R.string.monitor_captcha_action_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Button(onClick = onOpenCaptcha) {
                                Icon(Icons.Default.Security, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.monitor_solve_captcha_btn))
                            }
                            OutlinedButton(onClick = onRetryNow) {
                                Icon(Icons.Default.Refresh, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.monitor_retry_now_btn))
                            }
                        }
                    }
                }
            } else if (!runtime.lastErrorMessage.isNullOrBlank()) {
                Text(
                    text = stringResource(
                        R.string.monitor_last_error_label,
                        ErrorReasonFormatter.format(runtime.lastErrorMessage)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun SearchTaskCard(
    task: SearchTask,
    swipeActionMode: SwipeActionMode = SwipeActionMode.REVEAL_CONFIRM,
    revealState: Int = 0,
    onRevealChange: (Int) -> Unit = {},
    isScanningNow: Boolean,
    nowMillis: Long,
    listingCount: Int,
    isFilterSelected: Boolean,
    onToggleFilter: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onClickOpenUrl: () -> Unit,
    onSwipeEdit: () -> Unit,
    onShareTask: () -> Unit,
    onSwipeDelete: () -> Unit
) {
    val ext = LocalAvitoColors.current
    val density = LocalDensity.current
    val actionWidthPx = with(density) { 84.dp.toPx() }
    var showContextMenu by remember { mutableStateOf(false) }
    var dragOffsetPx by remember(task.id, swipeActionMode) { mutableStateOf(0f) }
    var lockedDir by remember(task.id, swipeActionMode) { mutableStateOf(0) }

    val targetOffsetPx = when (swipeActionMode) {
        SwipeActionMode.REVEAL_CONFIRM -> {
            when {
                revealState < 0 || lockedDir < 0 -> -actionWidthPx
                revealState > 0 || lockedDir > 0 -> actionWidthPx
                else -> 0f
            }
        }
        SwipeActionMode.INSTANT_SWIPE, SwipeActionMode.MENU_ONLY -> 0f
    }
    val animatedOffsetPx by animateFloatAsState(
        targetValue = if (swipeActionMode == SwipeActionMode.REVEAL_CONFIRM && dragOffsetPx != 0f) {
            dragOffsetPx
        } else {
            targetOffsetPx
        },
        label = "task_reveal_offset"
    )

    val isTaskUnread = task.isEnabled && task.hasUnreadNew && listingCount > 0
    Box(modifier = Modifier.fillMaxWidth()) {
        if (swipeActionMode != SwipeActionMode.MENU_ONLY && kotlin.math.abs(animatedOffsetPx) > 1f) {
            Row(
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(16.dp))
            ) {
                // Левая половина (синяя «Изменить») — тянется до середины, без белого зазора на углах
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable {
                            lockedDir = 0
                            dragOffsetPx = 0f
                            onRevealChange(0)
                            onSwipeEdit()
                        }
                        .padding(start = 16.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.action_edit), tint = Color.White)
                        Text(
                            text = stringResource(R.string.action_edit),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                // Правая половина (красная «Удалить») — тянется до середины, без белого зазора на углах
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.error)
                        .clickable {
                            lockedDir = 0
                            dragOffsetPx = 0f
                            onRevealChange(0)
                            onSwipeDelete()
                        }
                        .padding(end = 16.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete), tint = Color.White)
                        Text(
                            text = stringResource(R.string.action_delete),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(animatedOffsetPx.roundToInt(), 0) }
                .pointerInput(task.id, swipeActionMode) {
                    if (swipeActionMode == SwipeActionMode.MENU_ONLY) return@pointerInput
                    var accumulated = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { accumulated = 0f },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            accumulated += dragAmount
                            if (swipeActionMode == SwipeActionMode.REVEAL_CONFIRM) {
                                dragOffsetPx = (targetOffsetPx + accumulated).coerceIn(-actionWidthPx * 1.15f, actionWidthPx * 1.15f)
                            }
                        },
                        onDragEnd = {
                            val threshold = actionWidthPx * 0.45f
                            when (swipeActionMode) {
                                SwipeActionMode.REVEAL_CONFIRM -> {
                                    when {
                                        accumulated <= -threshold || (targetOffsetPx < 0f && accumulated < threshold * 0.5f) -> {
                                            lockedDir = -1
                                            dragOffsetPx = 0f
                                            onRevealChange(-1)
                                        }
                                        accumulated >= threshold || (targetOffsetPx > 0f && accumulated > -threshold * 0.5f) -> {
                                            lockedDir = 1
                                            dragOffsetPx = 0f
                                            onRevealChange(1)
                                        }
                                        else -> {
                                            lockedDir = 0
                                            dragOffsetPx = 0f
                                            onRevealChange(0)
                                        }
                                    }
                                }
                                SwipeActionMode.INSTANT_SWIPE -> {
                                    if (accumulated <= -threshold) onSwipeDelete()
                                    else if (accumulated >= threshold) onSwipeEdit()
                                    dragOffsetPx = 0f
                                }
                                SwipeActionMode.MENU_ONLY -> Unit
                            }
                        },
                        onDragCancel = {
                            dragOffsetPx = 0f
                            lockedDir = 0
                        }
                    )
                }
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {
                        if (revealState != 0 || lockedDir != 0) {
                            lockedDir = 0
                            dragOffsetPx = 0f
                            onRevealChange(0)
                        } else {
                            onClickOpenUrl()
                        }
                    },
                        onLongClick = { showContextMenu = true }
                    ),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = when {
                        !task.isEnabled -> ext.disabledSurface
                        isTaskUnread && !isScanningNow -> ext.freshPurpleContainer
                        else -> ext.headerTint
                    }
                ),
                border = BorderStroke(
                    width = if (isScanningNow || isTaskUnread) 1.7.dp else 1.3.dp,
                    color = when {
                        !task.isEnabled -> ext.disabledBorder
                        isScanningNow -> MaterialTheme.colorScheme.primary
                        isTaskUnread -> ext.freshPurple
                        else -> ext.accentBorder.copy(alpha = 0.72f)
                    }
                )
            ) {
            Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val contentAlpha = if (task.isEnabled) 1f else 0.62f
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .alpha(contentAlpha),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = task.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = task.url,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val minPrice = task.minPriceRub
                        val maxPrice = task.maxPriceRub
                        val priceRangeLabel = when {
                            minPrice != null && maxPrice != null ->
                                "${MessageTemplateEngine.formatRubPrice(minPrice)} — ${MessageTemplateEngine.formatRubPrice(maxPrice)}"
                            minPrice != null ->
                                "от ${MessageTemplateEngine.formatRubPrice(minPrice)}"
                            maxPrice != null ->
                                "до ${MessageTemplateEngine.formatRubPrice(maxPrice)}"
                            else -> null
                        }
                        if (isScanningNow) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 1.8.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = stringResource(R.string.monitor_task_scanning_now),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            val baselineLabel = if (task.isInitializedBaseline) {
                                stringResource(R.string.monitor_task_baseline_ready)
                            } else {
                                stringResource(R.string.monitor_task_baseline_pending)
                            }
                            Text(
                                text = if (priceRangeLabel != null) "$baselineLabel • $priceRangeLabel" else baselineLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (task.isEnabled && task.isInitializedBaseline) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Две компактные строки дат и времени (полная дата dd.MM.yy HH:mm)
                        val fullDateFmt = remember { DateTimeFormatter.ofPattern("dd.MM.yy HH:mm", Locale.ROOT) }
                        val timeOnlyFmt = remember { DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT) }
                        val zone = remember { ZoneId.systemDefault() }
                        val checkedStr = task.lastCheckedAtMillis?.let {
                            Instant.ofEpochMilli(it).atZone(zone).format(fullDateFmt)
                        } ?: "—"
                        val errSuffix = task.lastErrorText?.takeIf { it.isNotBlank() }?.let { " • ${it.take(28)}" }.orEmpty()
                        Text(
                            text = stringResource(R.string.monitor_task_last_check_line, checkedStr) + errSuffix,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (!task.lastErrorText.isNullOrBlank() && task.isEnabled) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        val pubMs = task.lastListingPublishedAtMillis
                        val foundMs = task.lastListingFoundAtMillis
                        val lotTimeMs = pubMs ?: foundMs
                        val lotStr = if (lotTimeMs != null) {
                            val primaryLot = Instant.ofEpochMilli(lotTimeMs).atZone(zone)
                            val primaryStr = primaryLot.format(fullDateFmt)
                            if (pubMs != null && foundMs != null &&
                                kotlin.math.abs(foundMs - pubMs) > 60_000L
                            ) {
                                val foundZoned = Instant.ofEpochMilli(foundMs).atZone(zone)
                                val foundFmt = if (foundZoned.toLocalDate() == primaryLot.toLocalDate()) {
                                    foundZoned.format(timeOnlyFmt)
                                } else {
                                    foundZoned.format(fullDateFmt)
                                }
                                "$primaryStr (доб. $foundFmt)"
                            } else {
                                primaryStr
                            }
                        } else {
                            "—"
                        }
                        Text(
                            text = stringResource(R.string.monitor_task_last_lot_line, lotStr),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    val taskTotal = task.totalFoundCount.coerceAtLeast(listingCount)
                    val taskUnread = if (isTaskUnread) task.unreadNewCount.coerceAtLeast(0) else 0
                    val taskBase = (taskTotal - taskUnread).coerceAtLeast(0)
                    val taskCounterText = if (taskUnread > 0) {
                        "$taskBase +$taskUnread"
                    } else {
                        taskTotal.toString()
                    }
                    if (taskTotal > 0 || isFilterSelected) {
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            onClick = onToggleFilter,
                            shape = RoundedCornerShape(10.dp),
                            color = when {
                                isFilterSelected && isTaskUnread -> ext.freshPurple
                                isFilterSelected -> MaterialTheme.colorScheme.primary
                                isTaskUnread -> ext.freshPurpleContainer
                                else -> MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(
                                1.3.dp,
                                when {
                                    isTaskUnread -> ext.freshPurple
                                    isFilterSelected -> MaterialTheme.colorScheme.primary
                                    else -> ext.accentBorder
                                }
                            )
                        ) {
                            Text(
                                text = taskCounterText,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    isFilterSelected -> Color.White
                                    isTaskUnread -> ext.freshPurple
                                    else -> MaterialTheme.colorScheme.primary
                                },
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = task.isEnabled,
                        onCheckedChange = onToggleEnabled
                    )
                }

            if (task.numericRules.isNotEmpty() || task.targetPriceRub != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    task.targetPriceRub?.let { price ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = ext.liveGreenContainer
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.monitor_task_target_price_badge,
                                    MessageTemplateEngine.formatRubPrice(price)
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.liveGreen,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    task.numericRules.filter { it.isEnabled }.forEach { rule ->
                        val rangeLabel = buildRangeText(rule)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        ) {
                            Text(
                                text = "${rule.keyword}: $rangeLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
            if (isScanningNow) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.primaryContainer
                )
            }
            }
        }
    }
            DropdownMenu(
                expanded = showContextMenu,
                onDismissRequest = { showContextMenu = false }
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.monitor_task_menu_open)) },
                    leadingIcon = { Icon(Icons.Default.Public, null) },
                    onClick = {
                        showContextMenu = false
                        onClickOpenUrl()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.monitor_task_menu_edit)) },
                    leadingIcon = { Icon(Icons.Default.Edit, null) },
                    onClick = {
                        showContextMenu = false
                        onSwipeEdit()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.monitor_task_menu_share)) },
                    leadingIcon = { Icon(Icons.Default.Share, null) },
                    onClick = {
                        showContextMenu = false
                        onShareTask()
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(R.string.monitor_task_menu_trash),
                            color = MaterialTheme.colorScheme.error
                        )
                    },
                    leadingIcon = {
                        Icon(Icons.Default.DeleteOutline, null, tint = MaterialTheme.colorScheme.error)
                    },
                    onClick = {
                        showContextMenu = false
                        onSwipeDelete()
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun CompactListingCard(
    listing: FoundListing,
    nowMillis: Long,
    responseMode: ResponseMode,
    previewReply: PreparedReply?,
    swipeActionMode: SwipeActionMode = SwipeActionMode.REVEAL_CONFIRM,
    showReplyButton: Boolean = false,
    isBlacklisting: Boolean = false,
    onCardClick: () -> Unit,
    onSellerClick: () -> Unit,
    onReplyClick: () -> Unit,
    onSwitchTemplate: () -> Unit,
    onBlacklistSeller: () -> Unit,
    onHide: () -> Unit
) {
    val ext = LocalAvitoColors.current
    val priceText = remember(listing.priceRub) {
        MessageTemplateEngine.formatRubPrice(listing.priceRub)
    }
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT) }
    val foundTimeText = remember(listing.foundAtMillis) {
        Instant.ofEpochMilli(listing.foundAtMillis).atZone(ZoneId.systemDefault()).format(timeFmt)
    }
    val publishedTimeText = remember(listing.publishedAtMillis, listing.publishedTimeIsApprox) {
        listing.publishedAtMillis?.let { ts ->
            val formatted = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).format(timeFmt)
            if (listing.publishedTimeIsApprox) "~$formatted" else formatted
        }
    }
    val isFresh = !listing.isViewed &&
        !listing.isBlacklistedSeller &&
        (nowMillis - listing.foundAtMillis) in 0L until (5L * 60_000L)

    val cardSurface = when {
        listing.isBlacklistedSeller -> ext.blacklistedSurface
        listing.isViewed -> ext.viewedSurface
        isFresh -> ext.freshPurpleContainer
        listing.isTopPrice -> ext.liveGreenContainer
        else -> ext.headerTint
    }
    val borderColor = when {
        listing.isBlacklistedSeller -> MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
        listing.isViewed -> ext.disabledBorder
        isFresh -> ext.freshPurple
        listing.isTopPrice -> ext.liveGreen
        else -> ext.accentBorder.copy(alpha = 0.72f)
    }
    val borderWidth = when {
        isFresh -> 1.7.dp
        listing.isBlacklistedSeller || listing.isTopPrice -> 1.5.dp
        listing.isViewed -> 1.dp
        else -> 1.2.dp
    }

    val density = LocalDensity.current
    val hideActionWidthPx = with(density) { 84.dp.toPx() }
    var listingDragPx by remember(listing.id, swipeActionMode) { mutableStateOf(0f) }
    var isListingRevealed by remember(listing.id, swipeActionMode) { mutableStateOf(false) }
    var showListingMenu by remember { mutableStateOf(false) }

    val listingTargetPx = if (swipeActionMode == SwipeActionMode.REVEAL_CONFIRM && isListingRevealed) {
        -hideActionWidthPx
    } else {
        0f
    }
    val listingOffsetPx by animateFloatAsState(
        targetValue = if (swipeActionMode == SwipeActionMode.REVEAL_CONFIRM && listingDragPx != 0f) {
            listingDragPx
        } else {
            listingTargetPx
        },
        label = "listing_reveal_offset"
    )

    Box(modifier = Modifier.fillMaxWidth()) {
        // Полноширинная красная подложка — скрыта в покое, при сдвиге влево или вправо без белых зазоров
        if (swipeActionMode != SwipeActionMode.MENU_ONLY && kotlin.math.abs(listingOffsetPx) > 1f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.error)
                    .clickable {
                        isListingRevealed = false
                        listingDragPx = 0f
                        onHide()
                    }
            ) {
                val alignSide = if (listingOffsetPx > 0f) Alignment.CenterStart else Alignment.CenterEnd
                val sidePad = if (listingOffsetPx > 0f) PaddingValues(start = 18.dp) else PaddingValues(end = 18.dp)
                Column(
                    modifier = Modifier
                        .align(alignSide)
                        .padding(sidePad),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_hide), tint = Color.White)
                    Text(
                        text = stringResource(R.string.action_hide),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(listingOffsetPx.roundToInt(), 0) }
                .pointerInput(listing.id, swipeActionMode) {
                    if (swipeActionMode == SwipeActionMode.MENU_ONLY) return@pointerInput
                    var accumulated = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { accumulated = 0f },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            accumulated += dragAmount
                            if (swipeActionMode == SwipeActionMode.REVEAL_CONFIRM) {
                                listingDragPx = (listingTargetPx + accumulated)
                                    .coerceIn(-hideActionWidthPx * 1.15f, hideActionWidthPx * 1.15f)
                            }
                        },
                        onDragEnd = {
                            val threshold = hideActionWidthPx * 0.45f
                            when (swipeActionMode) {
                                SwipeActionMode.REVEAL_CONFIRM -> {
                                    if (accumulated >= threshold) {
                                        isListingRevealed = false
                                        listingDragPx = 0f
                                        onHide()
                                    } else {
                                        isListingRevealed = accumulated <= -threshold
                                        listingDragPx = 0f
                                    }
                                }
                                SwipeActionMode.INSTANT_SWIPE -> {
                                    if (kotlin.math.abs(accumulated) >= threshold) onHide()
                                    listingDragPx = 0f
                                }
                                SwipeActionMode.MENU_ONLY -> Unit
                            }
                        },
                        onDragCancel = { listingDragPx = 0f }
                    )
                }
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {
                            if (isListingRevealed) {
                                isListingRevealed = false
                                listingDragPx = 0f
                            } else {
                                onCardClick()
                            }
                        },
                        onLongClick = { showListingMenu = true }
                    ),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = cardSurface),
                border = BorderStroke(borderWidth, borderColor)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        // Миниатюра фото + двое часов (время находки и, если есть, время публикации на Авито)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!listing.imageUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = listing.imageUrl,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.Image,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = foundTimeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            if (publishedTimeText != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Schedule,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Text(
                                        text = publishedTimeText,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Normal,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = listing.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = onHide,
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.action_hide),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            // Цена слева + жёлтая звёздочка, рейтинг и (отзывы) справа
                            val ratingStr = listing.sellerRating?.let { String.format(Locale.US, "%.1f", it) }
                            val reviewsCount = listing.sellerReviewsCount?.takeIf { it > 0 }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = priceText,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        listing.isBlacklistedSeller -> MaterialTheme.colorScheme.error
                                        listing.isViewed -> ext.mutedInactive
                                        isFresh -> ext.freshPurple
                                        listing.isTopPrice -> ext.liveGreen
                                        else -> MaterialTheme.colorScheme.primary
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (ratingStr != null || reviewsCount != null) {
                                    Spacer(Modifier.width(6.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.clickable(onClick = onSellerClick)
                                    ) {
                                        if (ratingStr != null) {
                                            Icon(
                                                imageVector = Icons.Default.Star,
                                                contentDescription = null,
                                                tint = ext.starGold,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(Modifier.width(2.dp))
                                            Text(
                                                text = ratingStr,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (listing.isViewed && !listing.isBlacklistedSeller) {
                                                    ext.mutedInactive
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                                maxLines = 1
                                            )
                                        }
                                        if (reviewsCount != null) {
                                            Spacer(Modifier.width(3.dp))
                                            Text(
                                                text = "($reviewsCount)",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }

                            // Компактные бейджи (без «Новое» — фиолетовый цвет карточки уже обозначает новинку)
                            val attrBadge = listing.matchedAttributeBadge?.takeIf { it.isNotBlank() }
                                ?: listing.batteryPercent?.let { stringResource(R.string.monitor_battery_badge, it) }
                            if (listing.isTopPrice || listing.isBlacklistedSeller || !attrBadge.isNullOrBlank()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    if (listing.isTopPrice) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = ext.liveGreen
                                        ) {
                                            Text(
                                                text = stringResource(R.string.monitor_badge_top_price),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = ext.onLiveGreen,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (listing.isBlacklistedSeller) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.error
                                        ) {
                                            Text(
                                                text = stringResource(R.string.monitor_badge_blacklisted),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onError,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (!attrBadge.isNullOrBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                                        ) {
                                            Text(
                                                text = attrBadge,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            // Нижняя строка: имя продавца слева + компактная кнопка ЧС справа (если кнопка «Написать» выключена)
                            val cleanSellerName = listing.sellerName.trim()
                            val isDomainPlaceholder = cleanSellerName.equals("avito.ru", ignoreCase = true) ||
                                cleanSellerName.equals("m.avito.ru", ignoreCase = true) ||
                                cleanSellerName.equals("www.avito.ru", ignoreCase = true) ||
                                cleanSellerName.equals("olx.ua", ignoreCase = true) ||
                                cleanSellerName.equals("olx.kz", ignoreCase = true) ||
                                cleanSellerName.equals("ebay.com", ignoreCase = true) ||
                                cleanSellerName.equals("youla.ru", ignoreCase = true) ||
                                cleanSellerName.equals("Продавец", ignoreCase = true)
                            val hasSellerLabel = cleanSellerName.isNotEmpty() && !isDomainPlaceholder
                            val showInlineBlacklist = !showReplyButton && !listing.isBlacklistedSeller

                            if (hasSellerLabel || showInlineBlacklist) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    if (hasSellerLabel) {
                                        Text(
                                            text = cleanSellerName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (listing.isViewed && !listing.isBlacklistedSeller) {
                                                ext.mutedInactive
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .weight(1f, fill = false)
                                                .clickable(onClick = onSellerClick)
                                        )
                                    } else {
                                        Spacer(Modifier.weight(1f))
                                    }
                                    if (showInlineBlacklist) {
                                        FilledTonalIconButton(
                                            onClick = onBlacklistSeller,
                                            enabled = !isBlacklisting,
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            if (isBlacklisting) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(15.dp),
                                                    strokeWidth = 2.dp,
                                                    color = MaterialTheme.colorScheme.error
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Default.PersonOff,
                                                    contentDescription = stringResource(R.string.action_blacklist_seller),
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Расширенная нижняя панель (только если включён тумблер «Показывать кнопку «Написать | ↻»»)
                    if (showReplyButton) {
                        if (previewReply != null) {
                            Text(
                                text = stringResource(R.string.monitor_template_preview_prefix, previewReply.renderedText),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Box(modifier = Modifier.fillMaxWidth()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.align(Alignment.Center)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.height(38.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .clickable(onClick = onReplyClick)
                                            .padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Default.Send,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = when {
                                                listing.replyStatus == ReplyStatus.SENT ->
                                                    stringResource(R.string.monitor_reply_status_sent)
                                                responseMode == ResponseMode.ACCESSIBILITY_ASSISTANT ->
                                                    stringResource(R.string.action_write_assist)
                                                else -> stringResource(R.string.action_write_short)
                                            },
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .width(1.dp)
                                            .fillMaxHeight(0.62f)
                                            .background(MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.35f))
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clickable(onClick = onSwitchTemplate)
                                            .padding(horizontal = 11.dp, vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = stringResource(R.string.action_switch_template),
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }

                            if (!listing.isBlacklistedSeller) {
                                FilledTonalIconButton(
                                    onClick = onBlacklistSeller,
                                    enabled = !isBlacklisting,
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .size(38.dp)
                                ) {
                                    if (isBlacklisting) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.PersonOff,
                                            contentDescription = stringResource(R.string.action_blacklist_seller),
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            DropdownMenu(
                expanded = showListingMenu,
                onDismissRequest = { showListingMenu = false }
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_switch_template)) },
                    leadingIcon = { Icon(Icons.Default.Refresh, null) },
                    onClick = { showListingMenu = false; onSwitchTemplate() }
                )
                if (!listing.isBlacklistedSeller) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_blacklist_seller)) },
                        leadingIcon = { Icon(Icons.Default.PersonOff, null) },
                        onClick = { showListingMenu = false; onBlacklistSeller() }
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_hide), color = MaterialTheme.colorScheme.error) },
                    leadingIcon = { Icon(Icons.Default.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
                    onClick = { showListingMenu = false; onHide() }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchTaskEditorDialog(
    initialTask: SearchTask?,
    initialName: String,
    initialUrl: String,
    errors: Set<ValidationError>,
    onPickInBrowser: (currentName: String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        url: String,
        numericRules: List<NumericRangeRule>,
        targetPriceRub: Int?,
        minPriceRub: Int?,
        maxPriceRub: Int?
    ) -> Unit
) {
    var name by rememberSaveable(initialTask?.id, initialName) { mutableStateOf(initialName) }
    var url by rememberSaveable(initialTask?.id, initialUrl) { mutableStateOf(initialUrl) }
    var targetPriceText by rememberSaveable(initialTask?.id) {
        mutableStateOf(initialTask?.targetPriceRub?.toString().orEmpty())
    }
    var minPriceText by rememberSaveable(initialTask?.id) {
        mutableStateOf(initialTask?.minPriceRub?.toString().orEmpty())
    }
    var maxPriceText by rememberSaveable(initialTask?.id) {
        mutableStateOf(initialTask?.maxPriceRub?.toString().orEmpty())
    }

    val rules = remember(initialTask?.id) {
        mutableStateListOf<NumericRangeRule>().apply {
            addAll(initialTask?.numericRules.orEmpty())
        }
    }

    var newKeyword by rememberSaveable { mutableStateOf("") }
    var newMin by rememberSaveable { mutableStateOf("") }
    var newMax by rememberSaveable { mutableStateOf("") }
    var newShowMissing by rememberSaveable { mutableStateOf(true) }

    val clipboard = LocalClipboardManager.current
    val nameError = ValidationError.SEARCH_NAME_BLANK in errors
    val urlBlankError = ValidationError.SEARCH_URL_BLANK in errors
    val urlInvalidError = ValidationError.SEARCH_URL_INVALID_AVITO in errors

    StyledModalDialog(
        title = if (initialTask == null) {
            stringResource(R.string.monitor_task_dialog_add_title)
        } else {
            stringResource(R.string.monitor_task_dialog_edit_title)
        },
        icon = Icons.Default.Search,
        onDismiss = onDismiss,
        confirmText = stringResource(R.string.action_save),
        onConfirm = {
            onSave(
                name,
                url,
                rules.toList(),
                targetPriceText.toIntOrNull(),
                minPriceText.toIntOrNull(),
                maxPriceText.toIntOrNull()
            )
        },
        dismissText = stringResource(R.string.action_cancel)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(390.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
                val ctx = LocalContext.current
                FilledTonalButton(
                    onClick = { onPickInBrowser(name) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Public, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.monitor_task_open_browser_btn))
                }

                if (initialTask == null) {
                    OutlinedButton(
                        onClick = {
                            val clipText = clipboard.getText()?.text.orEmpty()
                            val decoded = SearchTaskShareCodec.decodeFromText(clipText)
                            if (decoded == null) {
                                Toast.makeText(
                                    ctx,
                                    ctx.getString(R.string.monitor_paste_friend_invalid),
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                if (decoded.name.isNotBlank()) name = decoded.name
                                url = decoded.url
                                targetPriceText = decoded.targetPriceRub?.toString().orEmpty()
                                minPriceText = decoded.minPriceRub?.toString().orEmpty()
                                maxPriceText = decoded.maxPriceRub?.toString().orEmpty()
                                if (decoded.numericRules.isNotEmpty()) {
                                    rules.clear()
                                    rules.addAll(decoded.numericRules)
                                }
                                Toast.makeText(
                                    ctx,
                                    ctx.getString(R.string.monitor_paste_friend_ok),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.ContentPaste, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.monitor_task_paste_friend_btn))
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.monitor_task_name_label)) },
                    placeholder = { Text(stringResource(R.string.monitor_task_name_hint)) },
                    isError = nameError,
                    supportingText = if (nameError) {
                        { Text(stringResource(R.string.monitor_err_name_blank)) }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringResource(R.string.monitor_task_url_label)) },
                    placeholder = { Text(stringResource(R.string.monitor_task_url_hint)) },
                    isError = urlBlankError || urlInvalidError,
                    supportingText = when {
                        urlBlankError -> { { Text(stringResource(R.string.monitor_err_url_blank)) } }
                        urlInvalidError -> { { Text(stringResource(R.string.monitor_err_url_invalid)) } }
                        else -> null
                    },
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                val pasted = clipboard.getText()?.text?.trim().orEmpty()
                                if (pasted.isNotEmpty()) {
                                    url = pasted
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentPaste,
                                contentDescription = stringResource(R.string.action_paste),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = minPriceText,
                        onValueChange = { minPriceText = it.filter(Char::isDigit) },
                        label = { Text(stringResource(R.string.monitor_task_min_price_label)) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxPriceText,
                        onValueChange = { maxPriceText = it.filter(Char::isDigit) },
                        label = { Text(stringResource(R.string.monitor_task_max_price_label)) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = targetPriceText,
                    onValueChange = { targetPriceText = it.filter(Char::isDigit).take(9) },
                    label = { Text(stringResource(R.string.monitor_task_target_price_label)) },
                    placeholder = { Text(stringResource(R.string.common_optional_off)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.monitor_numeric_rules_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    InfoHelpIcon(
                        title = stringResource(R.string.monitor_numeric_rules_title),
                        infoText = stringResource(R.string.monitor_numeric_rules_info)
                    )
                }

                if (rules.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        rules.forEach { rule ->
                            InputChip(
                                selected = true,
                                onClick = { rules.remove(rule) },
                                label = { Text("${rule.keyword}: ${buildRangeText(rule)}") },
                                trailingIcon = {
                                    Icon(Icons.Default.Close, null, modifier = Modifier.size(15.dp))
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = newKeyword,
                    onValueChange = { newKeyword = it },
                    label = { Text(stringResource(R.string.monitor_numeric_keyword_label)) },
                    placeholder = { Text(stringResource(R.string.monitor_numeric_keyword_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newMin,
                        onValueChange = { newMin = it.filter(Char::isDigit).take(6) },
                        label = { Text(stringResource(R.string.monitor_numeric_from)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = newMax,
                        onValueChange = { newMax = it.filter(Char::isDigit).take(6) },
                        label = { Text(stringResource(R.string.monitor_numeric_to)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.monitor_numeric_show_missing),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = newShowMissing,
                        onCheckedChange = { newShowMissing = it }
                    )
                }

                OutlinedButton(
                    onClick = {
                        val kw = newKeyword.trim()
                        val minV = newMin.toIntOrNull()
                        val maxV = newMax.toIntOrNull()
                        if (kw.isNotEmpty() && (minV != null || maxV != null) &&
                            (minV == null || maxV == null || minV <= maxV)
                        ) {
                            rules.add(
                                NumericRangeRule(
                                    keyword = kw,
                                    minValue = minV,
                                    maxValue = maxV,
                                    showWhenMissing = newShowMissing
                                )
                            )
                            newKeyword = ""
                            newMin = ""
                            newMax = ""
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.monitor_numeric_add_rule_btn))
                }
            }
    }
}

private fun buildRangeText(rule: NumericRangeRule): String = when {
    rule.minValue != null && rule.maxValue != null -> "${rule.minValue}–${rule.maxValue}"
    rule.minValue != null -> "≥ ${rule.minValue}"
    rule.maxValue != null -> "≤ ${rule.maxValue}"
    else -> "—"
}

