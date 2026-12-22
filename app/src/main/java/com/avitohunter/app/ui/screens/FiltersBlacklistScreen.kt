package com.avitohunter.app.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.GppBad
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.avitohunter.app.R
import com.avitohunter.app.domain.model.BlacklistedSeller
import com.avitohunter.app.domain.model.StopWordPreset
import com.avitohunter.app.domain.model.WhiteWordsMatchMode
import com.avitohunter.app.ui.components.AccordionSectionCard
import com.avitohunter.app.ui.components.ConfirmDangerDialog
import com.avitohunter.app.ui.theme.LocalAvitoColors
import com.avitohunter.app.ui.viewmodel.FiltersBlacklistViewModel
import com.avitohunter.app.ui.viewmodel.FiltersUiEvent
import java.util.Locale
import kotlin.math.round

private const val BLACKLIST_COLLAPSED_LIMIT = 30

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FiltersBlacklistScreen(
    viewModel: FiltersBlacklistViewModel,
    onOpenTrash: () -> Unit
) {
    val context = LocalContext.current
    val ext = LocalAvitoColors.current
    val snackbarHostState = remember { SnackbarHostState() }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val config = uiState.filterConfig

    var newStopWordInput by rememberSaveable { mutableStateOf("") }
    var showClearStopWordsDialog by rememberSaveable { mutableStateOf(false) }

    var requiredWordsText by rememberSaveable {
        mutableStateOf(config.requiredModelWords.joinToString(", "))
    }
    var whiteWordsText by rememberSaveable {
        mutableStateOf(config.whiteWords.joinToString(", "))
    }
    var whiteWordsMode by rememberSaveable { mutableStateOf(config.whiteWordsMatchMode) }

    var ratingFilterEnabled by rememberSaveable { mutableStateOf(config.minSellerRating != null) }
    var minSellerRating by rememberSaveable { mutableDoubleStateOf(config.minSellerRating ?: 4.5) }
    var minReviewsText by rememberSaveable {
        mutableStateOf(config.minSellerReviews.takeIf { it > 0 }?.toString().orEmpty())
    }
    var showWithoutReviews by rememberSaveable { mutableStateOf(config.showSellersWithoutReviews) }
    var minAccountAgeText by rememberSaveable {
        mutableStateOf(config.minAccountAgeMonths.takeIf { it > 0 }?.toString().orEmpty())
    }
    var maxListingsText by rememberSaveable {
        mutableStateOf(config.maxActiveListings.takeIf { it > 0 }?.toString().orEmpty())
    }
    var privateSellersOnly by rememberSaveable { mutableStateOf(config.privateSellersOnly) }

    var newBlacklistInput by rememberSaveable { mutableStateOf("") }
    var showClearBlacklistDialog by rememberSaveable { mutableStateOf(false) }
    var showAllBlacklistItems by rememberSaveable { mutableStateOf(false) }

    // Синхронизация при внешнем импорте JSON-бэкапа
    LaunchedEffect(config.requiredModelWords, config.whiteWords, config.whiteWordsMatchMode) {
        val externalReq = config.requiredModelWords.joinToString(", ")
        val externalWhite = config.whiteWords.joinToString(", ")
        if (requiredWordsText != externalReq && externalReq.isNotBlank()) requiredWordsText = externalReq
        if (whiteWordsText != externalWhite && externalWhite.isNotBlank()) whiteWordsText = externalWhite
        whiteWordsMode = config.whiteWordsMatchMode
    }

    val undoLabel = stringResource(R.string.action_undo)
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is FiltersUiEvent.ShowToast -> {
                    Toast.makeText(context, event.text.resolve(context), Toast.LENGTH_SHORT).show()
                }
                is FiltersUiEvent.ShowStopWordUndo -> {
                    val res = snackbarHostState.showSnackbar(
                        message = context.getString(R.string.trash_moved_item_snackbar, event.word),
                        actionLabel = undoLabel,
                        duration = SnackbarDuration.Short
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        viewModel.undoStopWordTrash(event.word)
                    }
                }
                is FiltersUiEvent.ShowBlacklistUndo -> {
                    val res = snackbarHostState.showSnackbar(
                        message = context.getString(R.string.trash_moved_item_snackbar, event.canonicalKey),
                        actionLabel = undoLabel,
                        duration = SnackbarDuration.Short
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        viewModel.undoBlacklistTrash(event.canonicalKey)
                    }
                }
            }
        }
    }

    val stopWordsImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) viewModel.importStopWordsFromUri(uri) }

    val stopWordsExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri -> if (uri != null) viewModel.exportStopWordsToUri(uri) }

    val blacklistImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) viewModel.importBlacklistFromUri(uri) }

    val blacklistExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri -> if (uri != null) viewModel.exportBlacklistToUri(uri) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.filters_screen_title),
                            fontWeight = FontWeight.Bold
                        )
                        AnimatedVisibility(visible = uiState.autoSavedBadgeVisible) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ext.liveGreenContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Check,
                                        null,
                                        tint = ext.liveGreen,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.common_autosaved),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ext.liveGreen,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                },
                actions = {}
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Стоп-слова с мастер-тумблером и клик-паузой чипов
            item(key = "sec_stopwords") {
                val activeCount = config.activeStopWords().size
                val pausedLower = remember(config.pausedStopWords) {
                    config.pausedStopWords.map { it.lowercase(Locale.ROOT) }.toSet()
                }

                AccordionSectionCard(
                    title = stringResource(R.string.filters_stopwords_title),
                    subtitle = if (config.stopWordsMasterEnabled) {
                        stringResource(R.string.filters_stopwords_subtitle_v2, activeCount, config.stopWords.size)
                    } else {
                        stringResource(R.string.filters_master_paused_subtitle)
                    },
                    infoText = stringResource(R.string.filters_stopwords_help),
                    icon = Icons.Default.Block,
                    iconTint = MaterialTheme.colorScheme.error,
                    initiallyExpanded = true,
                    masterChecked = config.stopWordsMasterEnabled,
                    onMasterCheckedChange = { viewModel.setStopWordsMasterEnabled(it) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                        shape = RoundedCornerShape(14.dp),
                            value = newStopWordInput,
                            onValueChange = { newStopWordInput = it },
                            label = { Text(stringResource(R.string.filters_stopwords_input_label)) },
                            placeholder = { Text(stringResource(R.string.filters_stopwords_input_hint)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(
                            onClick = {
                                if (newStopWordInput.isNotBlank()) {
                                    viewModel.addStopWords(newStopWordInput)
                                    newStopWordInput = ""
                                }
                            }
                        ) {
                            Icon(Icons.Default.Add, null)
                        }
                    }

                    Text(
                        text = stringResource(R.string.filters_presets_label),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { viewModel.loadStopWordPreset(StopWordPreset.RESELLERS_AND_SHOPS) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(stringResource(R.string.filters_preset_resellers))
                        }
                        FilledTonalButton(
                            onClick = { viewModel.loadStopWordPreset(StopWordPreset.DEFECTS_AND_REPAIRS) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(stringResource(R.string.filters_preset_defects))
                        }
                        FilledTonalButton(
                            onClick = { viewModel.loadStopWordPreset(StopWordPreset.EXCHANGE_AND_ACCESSORIES) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(stringResource(R.string.filters_preset_exchange))
                        }
                    }

                    if (config.stopWords.isEmpty()) {
                        Text(
                            text = stringResource(R.string.filters_stopwords_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.filters_chip_tap_pause_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            config.stopWords.forEach { word ->
                                val isPaused = !config.stopWordsMasterEnabled ||
                                    word.lowercase(Locale.ROOT) in pausedLower
                                PauseableRedChip(
                                    text = word,
                                    isActive = !isPaused,
                                    onTogglePause = { viewModel.toggleStopWordPaused(word) },
                                    onRemoveToTrash = { viewModel.moveStopWordToTrash(word) }
                                )
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = { stopWordsImportLauncher.launch(arrayOf("text/plain", "*/*")) }
                        ) {
                            Icon(Icons.Default.FileDownload, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.filters_import_txt_btn))
                        }
                        OutlinedButton(
                            onClick = { stopWordsExportLauncher.launch("avitohunter_stopwords.txt") }
                        ) {
                            Icon(Icons.Default.FileUpload, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.filters_export_txt_btn))
                        }
                        if (config.stopWords.isNotEmpty()) {
                            OutlinedButton(onClick = { showClearStopWordsDialog = true }) {
                                Icon(
                                    Icons.Default.Delete,
                                    null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    stringResource(R.string.filters_clear_all_btn),
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            // 2. Чёрный список аккаунтов (ЧС) с мастер-тумблером и клик-паузой каждого аккаунта
            item(key = "sec_blacklist") {
                val activeBlCount = uiState.blacklist.count { it.isEnabled }

                AccordionSectionCard(
                    title = stringResource(R.string.filters_blacklist_title),
                    subtitle = if (config.blacklistMasterEnabled) {
                        stringResource(R.string.filters_blacklist_subtitle_v2, activeBlCount, uiState.blacklist.size)
                    } else {
                        stringResource(R.string.filters_blacklist_master_paused)
                    },
                    infoText = stringResource(R.string.filters_blacklist_help),
                    icon = Icons.Default.GppBad,
                    iconTint = MaterialTheme.colorScheme.error,
                    masterChecked = config.blacklistMasterEnabled,
                    onMasterCheckedChange = { viewModel.setBlacklistMasterEnabled(it) }
                ) {
                    OutlinedTextField(
                        shape = RoundedCornerShape(14.dp),
                        value = newBlacklistInput,
                        onValueChange = { newBlacklistInput = it },
                        label = { Text(stringResource(R.string.filters_blacklist_input_label)) },
                        placeholder = { Text(stringResource(R.string.filters_blacklist_input_hint)) },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            if (newBlacklistInput.isNotBlank()) {
                                viewModel.addBlacklistBatch(newBlacklistInput)
                                newBlacklistInput = ""
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Add, null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.filters_blacklist_add_btn))
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = { blacklistImportLauncher.launch(arrayOf("text/plain", "*/*")) }
                        ) {
                            Icon(Icons.Default.FileDownload, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.filters_import_txt_btn))
                        }
                        OutlinedButton(
                            onClick = { blacklistExportLauncher.launch("avitohunter_blacklist.txt") }
                        ) {
                            Icon(Icons.Default.FileUpload, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.filters_export_txt_btn))
                        }
                        if (uiState.blacklist.isNotEmpty()) {
                            OutlinedButton(onClick = { showClearBlacklistDialog = true }) {
                                Icon(
                                    Icons.Default.Delete,
                                    null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    stringResource(R.string.filters_blacklist_clear_btn),
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }

                    if (uiState.blacklist.isNotEmpty()) {
                        OutlinedTextField(
                        shape = RoundedCornerShape(14.dp),
                            value = uiState.blacklistSearchQuery,
                            onValueChange = { viewModel.setBlacklistSearchQuery(it) },
                            label = { Text(stringResource(R.string.filters_blacklist_search_label)) },
                            leadingIcon = { Icon(Icons.Default.Search, null) },
                            trailingIcon = if (uiState.blacklistSearchQuery.isNotEmpty()) {
                                {
                                    IconButton(onClick = { viewModel.setBlacklistSearchQuery("") }) {
                                        Icon(Icons.Default.Close, stringResource(R.string.action_cancel))
                                    }
                                }
                            } else null,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (uiState.filteredBlacklist.isEmpty()) {
                        Text(
                            text = stringResource(R.string.filters_blacklist_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.filters_bl_tap_pause_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        val displayed = remember(uiState.filteredBlacklist, showAllBlacklistItems) {
                            if (showAllBlacklistItems || uiState.filteredBlacklist.size <= BLACKLIST_COLLAPSED_LIMIT) {
                                uiState.filteredBlacklist
                            } else {
                                uiState.filteredBlacklist.take(BLACKLIST_COLLAPSED_LIMIT)
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            displayed.forEach { seller ->
                                BlacklistSellerPillRow(
                                    seller = seller,
                                    masterEnabled = config.blacklistMasterEnabled,
                                    onTogglePause = { viewModel.toggleBlacklistSellerEnabled(seller) },
                                    onRemoveToTrash = { viewModel.moveBlacklistSellerToTrash(seller.canonicalKey) }
                                )
                            }
                        }

                        if (!showAllBlacklistItems && uiState.filteredBlacklist.size > BLACKLIST_COLLAPSED_LIMIT) {
                            TextButton(
                                onClick = { showAllBlacklistItems = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    stringResource(
                                        R.string.filters_blacklist_show_all_btn,
                                        uiState.filteredBlacklist.size
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // 3. Белые и обязательные слова (автосохранение)
            item(key = "sec_whitewords") {
                AccordionSectionCard(
                    title = stringResource(R.string.filters_whitewords_title),
                    subtitle = stringResource(R.string.filters_whitewords_subtitle, config.whiteWords.size),
                    infoText = stringResource(R.string.filters_whitewords_help),
                    icon = Icons.Default.CheckCircleOutline,
                    iconTint = MaterialTheme.colorScheme.secondary
                ) {
                    OutlinedTextField(
                        shape = RoundedCornerShape(14.dp),
                        value = requiredWordsText,
                        onValueChange = {
                            requiredWordsText = it
                            viewModel.scheduleWordsAutoSave(it, whiteWordsText, whiteWordsMode)
                        },
                        label = { Text(stringResource(R.string.filters_required_words_label)) },
                        placeholder = { Text(stringResource(R.string.common_optional_off)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = stringResource(R.string.filters_whitewords_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        shape = RoundedCornerShape(14.dp),
                        value = whiteWordsText,
                        onValueChange = {
                            whiteWordsText = it
                            viewModel.scheduleWordsAutoSave(requiredWordsText, it, whiteWordsMode)
                        },
                        label = { Text(stringResource(R.string.filters_whitewords_input_label)) },
                        placeholder = { Text(stringResource(R.string.common_optional_off)) },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Аккуратно в одну строку (компактные подписи)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = whiteWordsMode == WhiteWordsMatchMode.ANY,
                            onClick = {
                                whiteWordsMode = WhiteWordsMatchMode.ANY
                                viewModel.scheduleWordsAutoSave(requiredWordsText, whiteWordsText, WhiteWordsMatchMode.ANY)
                            },
                            label = { Text(stringResource(R.string.filters_whitewords_mode_any_short)) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = whiteWordsMode == WhiteWordsMatchMode.ALL,
                            onClick = {
                                whiteWordsMode = WhiteWordsMatchMode.ALL
                                viewModel.scheduleWordsAutoSave(requiredWordsText, whiteWordsText, WhiteWordsMatchMode.ALL)
                            },
                            label = { Text(stringResource(R.string.filters_whitewords_mode_all_short)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 4. Фильтр продавца (анти-перекуп, автосохранение, без назойливых 0)
            item(key = "sec_seller") {
                fun triggerSellerAutoSave() {
                    viewModel.scheduleSellerAutoSave(
                        minRating = if (ratingFilterEnabled) minSellerRating else null,
                        minReviews = minReviewsText.toIntOrNull() ?: 0,
                        showWithoutReviews = showWithoutReviews,
                        minAccountAgeMonths = minAccountAgeText.toIntOrNull() ?: 0,
                        maxActiveListings = maxListingsText.toIntOrNull() ?: 0,
                        privateSellersOnly = privateSellersOnly
                    )
                }

                AccordionSectionCard(
                    title = stringResource(R.string.filters_seller_title),
                    subtitle = stringResource(R.string.filters_seller_subtitle),
                    infoText = stringResource(R.string.filters_seller_help),
                    icon = Icons.Default.PersonSearch,
                    iconTint = MaterialTheme.colorScheme.tertiary
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.filters_seller_private_only),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = privateSellersOnly,
                            onCheckedChange = {
                                privateSellersOnly = it
                                triggerSellerAutoSave()
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.filters_seller_rating_toggle),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = ratingFilterEnabled,
                            onCheckedChange = {
                                ratingFilterEnabled = it
                                triggerSellerAutoSave()
                            }
                        )
                    }

                    if (ratingFilterEnabled) {
                        Text(
                            text = stringResource(
                                R.string.filters_seller_rating_value,
                                String.format(Locale.US, "%.1f", minSellerRating)
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Slider(
                            value = minSellerRating.toFloat().coerceIn(4.0f, 5.0f),
                            onValueChange = { raw ->
                                minSellerRating = (round(raw * 10f) / 10.0).coerceIn(4.0, 5.0)
                            },
                            onValueChangeFinished = { triggerSellerAutoSave() },
                            valueRange = 4.0f..5.0f,
                            steps = 9,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    OutlinedTextField(
                        shape = RoundedCornerShape(14.dp),
                        value = minReviewsText,
                        onValueChange = {
                            minReviewsText = it.filter(Char::isDigit).take(5)
                            triggerSellerAutoSave()
                        },
                        label = { Text(stringResource(R.string.filters_seller_min_reviews_clean)) },
                        placeholder = { Text(stringResource(R.string.common_optional_off)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.filters_seller_show_no_reviews),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = showWithoutReviews,
                            onCheckedChange = {
                                showWithoutReviews = it
                                triggerSellerAutoSave()
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                        shape = RoundedCornerShape(14.dp),
                            value = minAccountAgeText,
                            onValueChange = {
                                minAccountAgeText = it.filter(Char::isDigit).take(4)
                                triggerSellerAutoSave()
                            },
                            label = { Text(stringResource(R.string.filters_seller_min_age_months)) },
                            placeholder = { Text(stringResource(R.string.common_optional_off)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                        shape = RoundedCornerShape(14.dp),
                            value = maxListingsText,
                            onValueChange = {
                                maxListingsText = it.filter(Char::isDigit).take(4)
                                triggerSellerAutoSave()
                            },
                            label = { Text(stringResource(R.string.filters_seller_max_listings)) },
                            placeholder = { Text(stringResource(R.string.common_optional_off)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    if (showClearStopWordsDialog) {
        ConfirmDangerDialog(
            title = stringResource(R.string.filters_clear_stopwords_title),
            message = stringResource(R.string.filters_clear_stopwords_msg),
            confirmText = stringResource(R.string.filters_clear_all_btn),
            onConfirm = {
                showClearStopWordsDialog = false
                viewModel.moveAllStopWordsToTrash()
            },
            onDismiss = { showClearStopWordsDialog = false }
        )
    }

    if (showClearBlacklistDialog) {
        ConfirmDangerDialog(
            title = stringResource(R.string.filters_blacklist_clear_title),
            message = stringResource(R.string.filters_blacklist_clear_msg),
            confirmText = stringResource(R.string.filters_blacklist_clear_btn),
            onConfirm = {
                showClearBlacklistDialog = false
                viewModel.moveAllBlacklistToTrash()
            },
            onDismiss = { showClearBlacklistDialog = false }
        )
    }
}

@Composable
private fun PauseableRedChip(
    text: String,
    isActive: Boolean,
    onTogglePause: () -> Unit,
    onRemoveToTrash: () -> Unit
) {
    val ext = LocalAvitoColors.current
    val bgColor = if (isActive) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f)
    } else {
        ext.mutedInactiveContainer.copy(alpha = 0.75f)
    }
    val fgColor = if (isActive) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        ext.mutedInactive
    }
    val borderColor = if (isActive) {
        MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
    } else {
        ext.cardBorder
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .alpha(if (isActive) 1f else 0.72f)
            .clickable(onClick = onTogglePause)
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (!isActive) {
                Icon(
                    imageVector = Icons.Default.PauseCircleOutline,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = fgColor,
                fontWeight = if (isActive) FontWeight.Medium else FontWeight.Normal
            )
            IconButton(
                onClick = onRemoveToTrash,
                modifier = Modifier.size(22.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.action_delete),
                    tint = fgColor,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun BlacklistSellerPillRow(
    seller: BlacklistedSeller,
    masterEnabled: Boolean,
    onTogglePause: () -> Unit,
    onRemoveToTrash: () -> Unit
) {
    val ext = LocalAvitoColors.current
    val effectiveActive = masterEnabled && seller.isEnabled
    val bgColor = if (effectiveActive) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
    } else {
        ext.mutedInactiveContainer.copy(alpha = 0.55f)
    }
    val borderColor = if (effectiveActive) {
        MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
    } else {
        ext.cardBorder
    }
    val fgColor = if (effectiveActive) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        ext.mutedInactive
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (effectiveActive) 1f else 0.7f)
            .clickable(onClick = onTogglePause),
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        border = BorderStroke(1.3.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!effectiveActive) {
                Icon(
                    imageVector = Icons.Default.PauseCircleOutline,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = seller.canonicalKey,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = fgColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (seller.note.isNotBlank()) {
                    Text(
                        text = seller.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = fgColor.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(
                onClick = onRemoveToTrash,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.action_delete),
                    tint = fgColor,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
