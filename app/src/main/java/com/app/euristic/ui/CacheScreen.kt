package com.app.euristic.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.app.euristic.R
import com.app.euristic.data.CacheCategory
import com.app.euristic.data.CacheManager
import com.app.euristic.data.CacheReport
import com.app.euristic.data.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun CacheScreen(vm: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsState()
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<CacheReport?>(null) }
    var confirmCategory by remember { mutableStateOf<CacheCategory?>(null) }
    var confirmAll by remember { mutableStateOf(false) }
    var audioLimit by remember(settings.cacheLimitMb) { mutableFloatStateOf(settings.cacheLimitMb.toFloat()) }
    var imageLimit by remember(settings.imageCacheLimitMb) { mutableFloatStateOf(settings.imageCacheLimitMb.toFloat()) }

    fun refresh() {
        scope.launch {
            report = withContext(Dispatchers.IO) { CacheManager.report(context) }
        }
    }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            CacheManager.enforceLimits(context, settings.cacheLimitMb, settings.imageCacheLimitMb)
        }
        refresh()
    }

    fun clear(category: CacheCategory) {
        scope.launch {
            withContext(Dispatchers.IO) {
                if (category == CacheCategory.AUDIO) {
                    // Indexed Media3 cache: clear through its own API when open.
                    val _ = runCatching {
                        com.app.euristic.playback.PlaybackCache.clear(context)
                    }
                }
                if (category == CacheCategory.DOWNLOADS) {
                    vm.downloads.deleteAll()
                } else {
                    CacheManager.clear(context, category)
                }
            }
            refresh()
        }
    }

    FeatureScaffold(
        title = stringResource(R.string.settings_cache),
        testTag = "cache_screen",
        onBack = onBack,
    ) {
        val current = report
        SectionCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.cache_total), style = MaterialTheme.typography.titleMedium)
                Text(formatBytes(current?.totalBytes ?: 0L), modifier = Modifier.testTag("cache_total"))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.cache_free), style = MaterialTheme.typography.bodyMedium)
                Text(formatBytes(current?.freeBytes ?: 0L), modifier = Modifier.testTag("cache_free"))
            }
            if (current != null && current.deviceTotalBytes > 0) {
                LinearProgressIndicator(
                    progress = { (current.totalBytes.toFloat() / current.deviceTotalBytes).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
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
                            CacheManager.enforceLimits(context, mb, settings.imageCacheLimitMb)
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
                            CacheManager.enforceLimits(context, settings.cacheLimitMb, mb)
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
                    CacheCategory.MODELS -> "ONNX · MODNet · Real-ESRGAN"
                    CacheCategory.FONTS -> stringResource(R.string.settings_font)
                    CacheCategory.SHARE -> stringResource(R.string.share)
                    CacheCategory.OTHER -> "Kuromoji · Material Symbols"
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(label, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        formatBytes(current?.bytes(category) ?: 0L),
                        modifier = Modifier.testTag("cache_bytes_" + category.name.lowercase()),
                    )
                    TextButton(
                        onClick = {
                            if (category == CacheCategory.DOWNLOADS ||
                                category == CacheCategory.MODELS
                            ) {
                                confirmCategory = category
                            } else {
                                clear(category)
                            }
                        },
                        modifier = Modifier.testTag("cache_clear_" + category.name.lowercase()),
                    ) { Text(stringResource(R.string.cache_clear)) }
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

    confirmCategory?.let { category ->
        AlertDialog(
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
                    modifier = Modifier.testTag("cache_confirm_clear"),
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmCategory = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
    if (confirmAll) {
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text(stringResource(R.string.cache_clear_all)) },
            text = { Text(stringResource(R.string.cache_clear_all_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmAll = false
                        scope.launch {
                            withContext(Dispatchers.IO) { CacheManager.clearTemporary(context) }
                            refresh()
                        }
                    },
                    modifier = Modifier.testTag("cache_confirm_all"),
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmAll = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}
