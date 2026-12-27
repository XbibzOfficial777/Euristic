package com.app.euristic.ui

import android.app.Activity
import android.os.Build
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.app.euristic.R
import com.app.euristic.fonts.FontCatalog
import com.app.euristic.japanese.JapaneseLyrics
import kotlin.math.roundToInt

@Composable
fun LyricsSettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsState()
    val lyrics by vm.lyrics.collectAsState()
    val playerState by vm.playerState.collectAsState()
    val view = LocalView.current
    var fontSize by remember(settings.lyricsFontSize) {
        mutableFloatStateOf(settings.lyricsFontSize.toFloat())
    }
    var fontPickerOpen by remember { mutableStateOf(false) }

    // Fullscreen preview: hide status bar while this setting is on.
    DisposableEffect(settings.lyricsFullscreen) {
        val window = (view.context as? Activity)?.window
        if (settings.lyricsFullscreen && window != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.insetsController?.let { controller ->
                    controller.hide(WindowInsets.Type.statusBars())
                    controller.systemBarsBehavior =
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            }
        }
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window?.insetsController?.show(WindowInsets.Type.statusBars())
            }
        }
    }

    if (fontPickerOpen) {
        FontPickerScreen(vm = vm, onBack = { fontPickerOpen = false })
        return
    }

    val previewLines = lyrics?.lines?.map { it.text }?.filter { it.isNotBlank() }?.take(5)
        ?: listOf(
            JapaneseLyrics.FIXTURE_LINE,
            "Euristic",
            stringResource(R.string.lyrics_pause),
        )
    val lyricsFamily = remember(settings.lyricsFontId) {
        FontCatalog.fontFamily(context, settings.lyricsFontId)
    }
    val spacingDp = when (settings.lyricsSpacing) {
        "compact" -> 4.dp
        "relaxed" -> 18.dp
        else -> 10.dp
    }
    val textAlign = when (settings.lyricsAlignment) {
        "start" -> TextAlign.Start
        "end" -> TextAlign.End
        else -> TextAlign.Center
    }

    FeatureScaffold(
        title = stringResource(R.string.settings_lyrics_open),
        testTag = "lyrics_settings_screen",
        onBack = onBack,
    ) {
        BodyText(stringResource(R.string.settings_lyrics_body))
        // Live preview
        SectionCard {
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(18.dp)
                    .testTag("lyrics_preview"),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(spacingDp)) {
                    if (settings.lyricsOnCover) {
                        Text(
                            playerState.current?.title ?: "Euristic",
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    previewLines.forEachIndexed { index, line ->
                        val isActive = index == 1
                        val annotated = if (settings.lyricsOtherLanguage &&
                            JapaneseLyrics.containsJapanese(line)
                        ) {
                            JapaneseLyrics.annotateLine(line)
                        } else {
                            null
                        }
                        val display = when {
                            line == stringResource(R.string.lyrics_pause) &&
                                !settings.lyricsPauseDots -> ""
                            annotated != null -> annotated.furiganaText
                            else -> line
                        }
                        if (display.isBlank()) return@forEachIndexed
                        val alignment = when {
                            settings.lyricsDuet && index % 2 == 1 -> Alignment.CenterEnd
                            settings.lyricsDuet -> Alignment.CenterStart
                            settings.lyricsAlignment == "start" -> Alignment.CenterStart
                            settings.lyricsAlignment == "end" -> Alignment.CenterEnd
                            else -> Alignment.Center
                        }
                        val columnAlignment = when (alignment) {
                            Alignment.CenterStart -> Alignment.Start
                            Alignment.CenterEnd -> Alignment.End
                            else -> Alignment.CenterHorizontally
                        }
                        Box(Modifier.fillMaxWidth(), contentAlignment = alignment) {
                            val lineModifier = Modifier
                                .alpha(
                                    if (settings.lyricsDimOthers && !isActive) 0.45f else 1f,
                                )
                                .clickable(enabled = settings.lyricsTapSeek) {
                                    val target = lyrics?.lines?.getOrNull(index)?.startMs
                                    if (target != null) vm.player.seekTo(target)
                                }
                                .then(
                                    if (settings.lyricsStyle == "chat") {
                                        Modifier.clip(RoundedCornerShape(18.dp))
                                            .background(
                                                if (isActive) {
                                                    Color.White.copy(alpha = 0.92f)
                                                } else {
                                                    Color.White.copy(alpha = 0.28f)
                                                },
                                            )
                                            .padding(horizontal = 14.dp, vertical = 8.dp)
                                    } else {
                                        Modifier
                                    },
                                )
                                .testTag("lyrics_preview_line_$index")
                            Column(horizontalAlignment = columnAlignment) {
                                Text(
                                    display,
                                    fontFamily = lyricsFamily,
                                    fontSize = fontSize.sp,
                                    fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    color = if (settings.lyricsStyle == "chat" && isActive) {
                                        Color(0xFF1A0E06)
                                    } else {
                                        Color.White
                                    },
                                    textAlign = textAlign,
                                    modifier = lineModifier,
                                )
                                if (annotated != null && annotated.romajiText.isNotBlank()) {
                                    Text(
                                        annotated.romajiText,
                                        color = Color.White.copy(alpha = 0.8f),
                                        fontSize = (fontSize * 0.55f).sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        SectionCard {
            ChoiceChips(
                options = listOf("line" to stringResource(R.string.lyrics), "chat" to "Chat"),
                selected = settings.lyricsStyle,
                testTagPrefix = "lyrics_style",
            ) { value -> vm.updateSettings { it.copy(lyricsStyle = value) } }
            ChoiceChips(
                options = listOf(
                    "start" to "←", "center" to "↔", "end" to "→",
                ),
                selected = settings.lyricsAlignment,
                testTagPrefix = "lyrics_alignment",
            ) { value -> vm.updateSettings { it.copy(lyricsAlignment = value) } }
            ChoiceChips(
                options = listOf(
                    "compact" to "Rapat", "normal" to "Sedang", "relaxed" to "Lega",
                ),
                selected = settings.lyricsSpacing,
                testTagPrefix = "lyrics_spacing",
            ) { value -> vm.updateSettings { it.copy(lyricsSpacing = value) } }
            LabeledSlider(
                label = stringResource(R.string.settings_font),
                valueText = fontSize.roundToInt().toString() + " sp",
                value = fontSize,
                valueRange = 14f..40f,
                testTag = "lyrics_font_size",
                onValueChange = { fontSize = it },
                onValueChangeFinished = {
                    vm.updateSettings { it.copy(lyricsFontSize = fontSize.roundToInt()) }
                },
            )
            SecondaryAction(
                text = "Aa · " + stringResource(R.string.settings_font),
                testTag = "lyrics_font_picker",
            ) { fontPickerOpen = true }
        }

        SectionCard {
            ToggleRow("Duet", "", settings.lyricsDuet, "lyrics_duet") { checked ->
                vm.updateSettings { it.copy(lyricsDuet = checked) }
            }
            ToggleRow(
                stringResource(R.string.lyrics) + " · follow", "",
                settings.lyricsFollow, "lyrics_follow",
            ) { checked -> vm.updateSettings { it.copy(lyricsFollow = checked) } }
            ToggleRow(
                stringResource(R.string.lyrics) + " · dim", "",
                settings.lyricsDimOthers, "lyrics_dim_others",
            ) { checked -> vm.updateSettings { it.copy(lyricsDimOthers = checked) } }
            ToggleRow(
                stringResource(R.string.lyrics_pause), "",
                settings.lyricsPauseDots, "lyrics_pause_dots",
            ) { checked -> vm.updateSettings { it.copy(lyricsPauseDots = checked) } }
            ToggleRow(
                stringResource(R.string.play) + " · tap", "",
                settings.lyricsTapSeek, "lyrics_tap_seek",
            ) { checked -> vm.updateSettings { it.copy(lyricsTapSeek = checked) } }
            ToggleRow(
                stringResource(R.string.settings_ambient), "",
                settings.lyricsFullscreen, "lyrics_fullscreen",
            ) { checked -> vm.updateSettings { it.copy(lyricsFullscreen = checked) } }
            ToggleRow(
                stringResource(R.string.now_playing), "",
                settings.lyricsOnCover, "lyrics_on_cover",
            ) { checked -> vm.updateSettings { it.copy(lyricsOnCover = checked) } }
            ToggleRow(
                stringResource(R.string.queue_ambient), "",
                settings.lyricsLockscreen, "lyrics_lockscreen",
            ) { checked -> vm.updateSettings { it.copy(lyricsLockscreen = checked) } }
            ToggleRow(
                stringResource(R.string.settings_japanese),
                stringResource(R.string.settings_japanese_body),
                settings.lyricsOtherLanguage, "lyrics_other_language",
            ) { checked ->
                vm.updateSettings {
                    it.copy(
                        lyricsOtherLanguage = checked,
                        japaneseLyricsEnabled = checked || it.japaneseLyricsEnabled,
                    )
                }
                vm.lyricsRepository.japaneseEnabled = checked
            }
        }
    }
}
