package com.app.euristic.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.app.euristic.R
import com.app.euristic.data.OnDemandAssets
import com.app.euristic.data.formatBytes
import com.app.euristic.japanese.JapaneseLyrics
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp

@Composable
fun JapaneseLyricsScreen(
    vm: AppViewModel, onBack: () -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 176.dp),
) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val lyrics by vm.lyrics.collectAsStateWithLifecycle()
    // Only the current song title is read; whole-state collection
    // recomposed this screen on every 500ms position tick.
    val currentSong by remember(vm) {
        vm.playerState.map { it.current }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    var dictionaryReady by remember { mutableStateOf(JapaneseLyrics.dictionaryReady(context)) }
    var tokenizerReady by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var status by remember { mutableStateOf("") }
    var showRomaji by remember { mutableStateOf(true) }

    LaunchedEffect(settings.japaneseLyricsEnabled, dictionaryReady) {
        vm.lyricsRepository.japaneseEnabled = settings.japaneseLyricsEnabled
        if (settings.japaneseLyricsEnabled) {
            tokenizerReady = JapaneseLyrics.ensureTokenizer(context)
        }
    }

    val lines = lyrics?.lines?.map { it.text }
        ?.filter { it.isNotBlank() }
        ?.take(24)
        ?: listOf(JapaneseLyrics.FIXTURE_LINE, "寿司が食べたいです")
    val annotated = remember(lines, tokenizerReady) { JapaneseLyrics.annotateLines(lines) }

    FeatureScaffold(
        title = stringResource(R.string.settings_japanese),
        testTag = "japanese_lyrics_screen",
        onBack = onBack,
        bottomPadding = bottomPadding,
    ) {
        BodyText(stringResource(R.string.settings_japanese_body) + " · Kuromoji · IPADIC")
        ToggleRow(
            title = stringResource(R.string.settings_japanese),
            body = stringResource(R.string.settings_japanese_body),
            checked = settings.japaneseLyricsEnabled,
            testTag = "japanese_enabled",
        ) { checked ->
            vm.updateSettings { it.copy(japaneseLyricsEnabled = checked) }
            vm.lyricsRepository.japaneseEnabled = checked
        }
        ToggleRow(
            title = "Romaji",
            body = "Furigana · Romaji",
            checked = showRomaji,
            testTag = "japanese_romaji",
        ) { showRomaji = it }

        SectionCard {
            val asset = OnDemandAssets.kuromojiIpadic
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(asset.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    formatBytes(asset.sizeBytes) + " · " + asset.license,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                if (dictionaryReady) {
                    stringResource(R.string.downloaded) +
                        if (tokenizerReady) " · Kuromoji ✓" else ""
                } else {
                    stringResource(R.string.account_not_connected)
                },
                modifier = Modifier.testTag("japanese_dictionary_status"),
            )
            progress?.let { value ->
                LinearProgressIndicator(
                    progress = { value },
                    modifier = Modifier.fillMaxWidth().testTag("japanese_download_progress"),
                )
            }
            if (status.isNotBlank()) BodyText(status, MaterialTheme.colorScheme.primary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!dictionaryReady) {
                    PrimaryAction(
                        text = stringResource(R.string.download) + " · IPADIC",
                        testTag = "japanese_download",
                        enabled = progress == null,
                    ) {
                        progress = 0f
                        scope.launch {
                            val outcome = OnDemandAssets.download(
                                context, asset,
                                wifiOnly = settings.cacheWifiOnly,
                                dataSaver = settings.dataSaver,
                            onProgress = { value -> progress = value })
                            progress = null
                            dictionaryReady = JapaneseLyrics.dictionaryReady(context)
                            status = if (outcome.isSuccess && dictionaryReady) {
                                JapaneseLyrics.resetTokenizer()
                                tokenizerReady = JapaneseLyrics.ensureTokenizer(context)
                                asset.name
                            } else {
                                outcome.exceptionOrNull()?.message ?: "error"
                            }
                        }
                    }
                } else {
                    TextButton(
                        onClick = {
                            OnDemandAssets.delete(context, asset)
                            JapaneseLyrics.resetTokenizer()
                            dictionaryReady = false
                            tokenizerReady = false
                        },
                        modifier = Modifier.liquidStretch().testTag("japanese_delete"),
                    ) { Text(stringResource(R.string.delete)) }
                }
            }
            BodyText(stringResource(R.string.settings_wifi_only_body))
        }

        SectionCard {
            Text(
                (currentSong?.title ?: stringResource(R.string.lyrics)),
                style = MaterialTheme.typography.titleMedium,
            )
            annotated.forEach { line ->
                Text(line.original, style = MaterialTheme.typography.titleMedium)
                if (line.furiganaText != line.original) {
                    Text(
                        line.furiganaText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (showRomaji && line.romajiText.isNotBlank()) {
                    Text(
                        line.romajiText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            BodyText(
                if (annotated.any { it.dictionaryBacked }) "Kuromoji · IPADIC"
                else "Kana · Romaji",
            )
        }
    }
}
