package com.app.euristic.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.app.euristic.R
import com.app.euristic.data.CacheCategory
import com.app.euristic.data.CacheManager
import com.app.euristic.data.CacheReport
import com.app.euristic.data.DownloadState
import com.app.euristic.data.Song
import com.app.euristic.data.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Data & cache: real bytes per category (stream, artwork, lyrics,
 * downloads, AI models, fonts, dictionary, share, other), device total +
 * free space, enforced LRU limits, per-category clearing with confirmation
 * for user data (downloads/models/fonts/dictionary), and full download
 * management (queue, percent/bytes/speed, pause/resume/retry/cancel per
 * song and all, delete downloaded songs with confirmation).
 */
@Composable
fun CacheScreen(
    vm: AppViewModel, onBack: () -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 176.dp),
) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsState()
    val tasks by vm.downloads.tasks.collectAsState()
    val downloadedSongs by vm.library.downloads.collectAsState()
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<CacheReport?>(null) }
    var confirmCategory by remember { mutableStateOf<CacheCategory?>(null) }
    var confirmAll by remember { mutableStateOf(false) }
    var confirmDeleteSong by remember { mutableStateOf<Song?>(null) }
    var audioLimit by remember(settings.cacheLimitMb) {
        mutableFloatStateOf(settings.cacheLimitMb.toFloat())
    }
    var imageLimit by remember(settings.imageCacheLimitMb) {
        mutableFloatStateOf(settings.imageCacheLimitMb.toFloat())
    }

    fun refresh() {
        scope.launch {
            report = withContext(Dispatchers.IO) { CacheManager.report(context) }
        }
    }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            CacheManager.enforceLimits(
                context,
                settings.cacheLimitMb,
                settings.imageCacheLimitMb,
            )
        }
        refresh()
    }
    // Keep byte counts honest while downloads run / finish.
    LaunchedEffect(tasks.size, downloadedSongs.size) { refresh() }

    fun clear(category: CacheCategory) {
        scope.launch {
            withContext(Dispatchers.IO) {
                if (category == CacheCategory.DOWNLOADS) {
                    vm.downloads.deleteAll()
                } else {
                    CacheManager.clear(
                        context,
                        category,
                        confirmedUserData = category in CacheManager.userDataCategories,
                    )
                }
            }
            refresh()
        }
    }

    FeatureScaffold(
        title = stringResource(R.string.settings_cache),
        testTag = "cache_screen",
        onBack = onBack,
        bottomPadding = bottomPadding,
    ) {
        val current = report
        SectionCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    stringResource(R.string.cache_total),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    formatBytes(current?.totalBytes ?: 0L),
                    modifier = Modifier.testTag("cache_total"),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    stringResource(R.string.cache_free),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    formatBytes(current?.freeBytes ?: 0L),
                    modifier = Modifier.testTag("cache_free"),
                )
            }
            if (current != null && current.deviceTotalBytes > 0) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(R.string.cache_device_total),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        formatBytes(current.deviceTotalBytes),
                        modifier = Modifier.testTag("cache_device_total"),
                    )
                }
                LinearProgressIndicator(
                    progress = {
                        (current.totalBytes.toFloat() / current.deviceTotalBytes)
                            .coerceIn(0f, 1f)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (current?.lowStorage == true) {
                Text(
                    stringResource(R.string.cache_low_storage),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("cache_low_storage"),
                )
            }
        }

        // --- Download management ---
        SectionCard {
            // Title on its own row; actions in equal thirds below.
            // One SpaceBetween row squeezed title + 3 long labels
            // ("Batalkan semua") into stacked vertical text.
            Text(
                stringResource(R.string.downloads_title),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            if (tasks.isNotEmpty()) {
                Row(Modifier.fillMaxWidth()) {
                    TextButton(
                        onClick = { vm.downloads.pauseAll() },
                        modifier = Modifier.weight(1f).liquidStretch()
                            .testTag("download_pause_all"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(
                            stringResource(R.string.download_pause_all),
                            maxLines = 2,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                    TextButton(
                        onClick = { vm.downloads.resumeAll() },
                        modifier = Modifier.weight(1f).liquidStretch()
                            .testTag("download_resume_all"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(
                            stringResource(R.string.download_resume),
                            maxLines = 2,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                    TextButton(
                        onClick = { vm.downloads.cancelAll(); refresh() },
                        modifier = Modifier.weight(1f).liquidStretch()
                            .testTag("download_cancel_all"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(
                            stringResource(R.string.download_cancel_all),
                            maxLines = 2,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            }
            if (tasks.isEmpty() && downloadedSongs.isEmpty()) {
                BodyText(stringResource(R.string.downloads_empty))
            }
            tasks.values.sortedBy { it.queuedAtMs }.forEach { task ->
                Column(
                    Modifier.fillMaxWidth()
                        .testTag("download_task_" + task.song.id),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "${task.song.title} — ${task.song.artist}",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            stringResource(
                                when (task.state) {
                                    DownloadState.QUEUED -> R.string.download_state_queued
                                    DownloadState.DOWNLOADING ->
                                        R.string.download_state_downloading
                                    DownloadState.PAUSED -> R.string.download_state_paused
                                    DownloadState.FAILED -> R.string.download_state_failed
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (task.totalBytes > 0) {
                        LinearProgressIndicator(
                            progress = { task.fraction },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        BodyText(
                            stringResource(
                                R.string.download_notif_text,
                                task.percent,
                                formatBytes(task.downloadedBytes),
                                formatBytes(task.totalBytes),
                                formatBytes(task.bytesPerSecond),
                            ),
                        )
                    } else if (task.downloadedBytes > 0) {
                        BodyText(formatBytes(task.downloadedBytes))
                    }
                    if (task.state == DownloadState.FAILED) {
                        BodyText(
                            if (task.errorCode == "download_wifi_only" ||
                                task.errorCode == "download_offline"
                            ) {
                                stringResource(R.string.download_error_wifi)
                            } else {
                                stringResource(
                                    R.string.download_error_generic,
                                    task.errorCode ?: "",
                                )
                            },
                        )
                    }
                    Row {
                        when (task.state) {
                            DownloadState.QUEUED, DownloadState.DOWNLOADING -> {
                                TextButton(
                                    onClick = { vm.downloads.pause(task.song.id) },
                                    modifier = Modifier.liquidStretch()
                                        .testTag("download_pause_" + task.song.id),
                                ) { Text(stringResource(R.string.download_pause)) }
                            }
                            DownloadState.PAUSED -> {
                                TextButton(
                                    onClick = { vm.downloads.resume(task.song.id) },
                                    modifier = Modifier.liquidStretch()
                                        .testTag("download_resume_" + task.song.id),
                                ) { Text(stringResource(R.string.download_resume)) }
                            }
                            DownloadState.FAILED -> {
                                TextButton(
                                    onClick = { vm.downloads.retry(task.song.id) },
                                    modifier = Modifier.liquidStretch()
                                        .testTag("download_retry_" + task.song.id),
                                ) { Text(stringResource(R.string.download_retry)) }
                            }
                        }
                        TextButton(
                            onClick = { vm.downloads.cancel(task.song.id); refresh() },
                            modifier = Modifier.liquidStretch().testTag("download_cancel_" + task.song.id),
                        ) { Text(stringResource(R.string.download_cancel)) }
                    }
                }
            }
            if (downloadedSongs.isNotEmpty()) {
                Text(
                    stringResource(R.string.cache_downloads_list),
                    style = MaterialTheme.typography.titleSmall,
                )
                downloadedSongs.forEach { song ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "${song.title} — ${song.artist}",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        Text(formatBytes(vm.downloads.fileSizeBytes(song).coerceAtLeast(0L)))
                        TextButton(
                            onClick = { confirmDeleteSong = song },
                            modifier = Modifier.liquidStretch().testTag("download_delete_" + song.id),
                        ) { Text(stringResource(R.string.download_delete)) }
                    }
                }
            }
        }

        SectionCard {
            LabeledSlider(
                label = stringResource(R.string.cache_limit),
                valueText = formatBytes(audioLimit.toLong() * 1024 * 1024),
                value = audioLimit,
                valueRange = 128f..4096f,
                testTag = "cache_audio_limit",
                onValueChange = { audioLimit = it },
                onValueChangeFinished = {
                    val mb = audioLimit.roundToInt()
                    vm.updateSettings { it.copy(cacheLimitMb = mb) }
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            CacheManager.enforceLimits(
                                context,
                                mb,
                                settings.imageCacheLimitMb,
                            )
                        }
                        refresh()
                    }
                },
            )
            LabeledSlider(
                label = stringResource(R.string.cache_image_limit),
                valueText = formatBytes(imageLimit.toLong() * 1024 * 1024),
                value = imageLimit,
                valueRange = 32f..1024f,
                testTag = "cache_image_limit",
                onValueChange = { imageLimit = it },
                onValueChangeFinished = {
                    val mb = imageLimit.roundToInt()
                    vm.updateSettings { it.copy(imageCacheLimitMb = mb) }
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            CacheManager.enforceLimits(
                                context,
                                settings.cacheLimitMb,
                                mb,
                            )
                        }
                        refresh()
                    }
                },
            )
            ToggleRow(
                title = stringResource(R.string.settings_wifi_only),
                body = stringResource(R.string.settings_wifi_only_body),
                checked = settings.cacheWifiOnly,
                testTag = "cache_wifi_only",
            ) { checked -> vm.updateSettings { it.copy(cacheWifiOnly = checked) } }
            ToggleRow(
                title = stringResource(R.string.settings_data_saver),
                body = stringResource(R.string.data_saver_auto),
                checked = settings.dataSaver.name != "OFF",
                testTag = "cache_data_saver",
            ) { checked ->
                vm.updateSettings {
                    it.copy(
                        dataSaver = if (checked) {
                            com.app.euristic.data.DataSaverMode.AUTO
                        } else {
                            com.app.euristic.data.DataSaverMode.OFF
                        },
                    )
                }
            }
        }

        SectionCard {
            CacheCategory.entries.forEach { category ->
                val label = when (category) {
                    CacheCategory.AUDIO -> stringResource(R.string.cache_audio)
                    CacheCategory.ARTWORK -> stringResource(R.string.cache_images)
                    CacheCategory.LYRICS -> stringResource(R.string.cache_lyrics)
                    CacheCategory.DOWNLOADS -> stringResource(R.string.cache_downloads)
                    CacheCategory.MODELS -> stringResource(R.string.cache_models)
                    CacheCategory.FONTS -> stringResource(R.string.cache_fonts)
                    CacheCategory.DICTIONARY -> stringResource(R.string.cache_dictionary)
                    CacheCategory.SHARE -> stringResource(R.string.cache_share)
                    CacheCategory.OTHER -> stringResource(R.string.cache_other)
                }
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                            BodyText(
                                stringResource(
                                    R.string.cache_files,
                                    current?.files(category) ?: 0,
                                ),
                            )
                            if (category == CacheCategory.DOWNLOADS &&
                                (current?.partialDownloadBytes ?: 0L) > 0
                            ) {
                                BodyText(
                                    stringResource(
                                        R.string.cache_partial,
                                        formatBytes(current?.partialDownloadBytes ?: 0L),
                                    ),
                                )
                            }
                        }
                        Text(
                            formatBytes(current?.bytes(category) ?: 0L),
                            modifier = Modifier
                                .testTag("cache_bytes_" + category.name.lowercase()),
                        )
                        TextButton(
                            onClick = {
                                if (category in CacheManager.userDataCategories) {
                                    confirmCategory = category
                                } else {
                                    clear(category)
                                }
                            },
                            modifier = Modifier.liquidStretch()
                                .testTag("cache_clear_" + category.name.lowercase()),
                        ) { Text(stringResource(R.string.cache_clear)) }
                    }
                }
            }
        }

        PrimaryAction(
            text = stringResource(R.string.cache_clear_all),
            testTag = "cache_clear_all",
        ) { confirmAll = true }
        BodyText(stringResource(R.string.cache_clear_all_body))
        SecondaryAction(
            text = stringResource(R.string.cache_delete_downloads),
            testTag = "cache_delete_downloads",
        ) { confirmCategory = CacheCategory.DOWNLOADS }
    }

    confirmDeleteSong?.let { song ->
        AlertDialog(
            containerColor = Color(0xFF14181B).copy(alpha = 0.88f),
            onDismissRequest = { confirmDeleteSong = null },
            title = { Text(stringResource(R.string.download_delete)) },
            text = { Text("${song.title} — ${song.artist}") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteSong = null
                        scope.launch {
                            withContext(Dispatchers.IO) { vm.downloads.delete(song) }
                            refresh()
                        }
                    },
                    modifier = Modifier.liquidStretch().testTag("download_confirm_delete"),
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteSong = null }, modifier = Modifier.liquidStretch()) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
    confirmCategory?.let { category ->
        AlertDialog(
            containerColor = Color(0xFF14181B).copy(alpha = 0.88f),
            onDismissRequest = { confirmCategory = null },
            title = {
                Text(
                    if (category == CacheCategory.DOWNLOADS) {
                        stringResource(R.string.cache_delete_downloads)
                    } else {
                        stringResource(R.string.cache_clear)
                    },
                )
            },
            text = {
                Text(
                    if (category == CacheCategory.DOWNLOADS) {
                        stringResource(R.string.cache_delete_downloads_body)
                    } else {
                        formatBytes(report?.bytes(category) ?: 0L)
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { clear(category); confirmCategory = null },
                    modifier = Modifier.liquidStretch().testTag("cache_confirm_clear"),
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmCategory = null }, modifier = Modifier.liquidStretch()) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
    if (confirmAll) {
        AlertDialog(
            containerColor = Color(0xFF14181B).copy(alpha = 0.88f),
            onDismissRequest = { confirmAll = false },
            title = { Text(stringResource(R.string.cache_clear_all)) },
            text = { Text(stringResource(R.string.cache_clear_all_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmAll = false
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                CacheManager.clearTemporary(context)
                            }
                            refresh()
                        }
                    },
                    modifier = Modifier.liquidStretch().testTag("cache_confirm_all"),
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmAll = false }, modifier = Modifier.liquidStretch()) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}
