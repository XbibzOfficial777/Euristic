package com.app.euristic.ui

import android.app.Activity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.R
import com.app.euristic.fonts.FontCatalog
import com.app.euristic.japanese.JapaneseLyrics
import com.app.euristic.lyrics.LyricLine
import com.app.euristic.lyrics.LyricsFixture
import com.app.euristic.lyrics.LyricsHighlightMode
import com.app.euristic.lyrics.lyricsHighlightModeOf
import com.app.euristic.lyrics.LyricsTranslationLanguages
import com.app.euristic.lyrics.LyricsTranslationMode
import com.app.euristic.lyrics.lyricsTranslationModeOf
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

/**
 * Lyrics settings with a cheap, static live preview: the preview never
 * animates or blur-renders (dimming is alpha only), the position is a
 * one-shot snapshot per song instead of the 2 Hz player tick, and the
 * font family is resolved once per font id. Settings changes recompose
 * only this screen, so the preview costs nothing while scrolled away.
 */
@Composable
fun LyricsSettingsScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 176.dp),
) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val lyrics by vm.lyrics.collectAsStateWithLifecycle()
    // Current song only: collecting the whole PlayerState would recompose
    // this screen on every 500 ms position tick while a song plays.
    val currentSong by remember(vm) {
        vm.playerState.map { it.current }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val view = LocalView.current
    var fontSize by remember(settings.lyricsFontSize) {
        mutableFloatStateOf(settings.lyricsFontSize.toFloat())
    }
    var fontPickerOpen by remember { mutableStateOf(false) }

    // Fullscreen preview: hide status bar while this setting is on.
    DisposableEffect(settings.lyricsFullscreen) {
        val window = (view.context as? Activity)?.window
        if (settings.lyricsFullscreen && window != null) {
            WindowCompat.getInsetsController(window, window.decorView)
                .apply {
                    hide(WindowInsetsCompat.Type.statusBars())
                    systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
        }
        onDispose {
            window?.let {
                WindowCompat.getInsetsController(it, it.decorView)
                    .show(WindowInsetsCompat.Type.statusBars())
            }
        }
    }

    // Font picker push/pop animated; back returns here, not to Main.
    AnimatedDetailNav(
        targetState = fontPickerOpen,
        depth = { if (it) 1 else 0 },
        forward = fontPickerOpen,
        modifier = Modifier.fillMaxSize(),
        predictiveBackEnabled = fontPickerOpen,
        onPredictiveBack = { fontPickerOpen = false },
        label = "lyricsFontNav",
    ) { shownFontPicker ->
    if (shownFontPicker) {
        FontPickerScreen(
            vm = vm,
            onBack = { fontPickerOpen = false },
            bottomPadding = bottomPadding,
            // Opened from lyrics settings: edit the lyrics font, not the UI font.
            initialTarget = "lyrics",
        )
    } else {

    val translationMode = lyricsTranslationModeOf(
        settings.lyricsTranslationMode, settings.lyricsOtherLanguage,
    )
    val translationLanguage = LyricsTranslationLanguages.normalize(
        settings.lyricsTranslationLanguage,
    )
    LaunchedEffect(currentSong?.id, translationMode, translationLanguage, lyrics?.provider) {
        vm.ensureLyricsTranslation()
    }
    val highlightMode = lyricsHighlightModeOf(settings.lyricsHighlightMode)
    val highlightFellBack = lyrics?.highlightFellBack(highlightMode) == true

    // Preview lines: a window around the active line of the current song,
    // or the deterministic word-timed fixture as a labelled sample.
    val previewIsSample = lyrics == null
    val sampleResult = remember { LyricsFixture.result(LyricsFixture.Kind.WORD) }
    val previewResult = lyrics ?: sampleResult
    // One-shot position snapshot per song/result; never the live tick.
    val previewPositionMs = remember(previewResult, currentSong?.id) {
        if (previewIsSample) {
            val line = previewResult.lines.getOrNull(1) ?: previewResult.lines.first()
            (line.startMs + line.endMs) / 2
        } else {
            vm.playerState.value.positionMs
        }
    }
    val activePreviewIndex = previewResult.activeIndexAt(previewPositionMs)
        .takeIf { it >= 0 } ?: 1.coerceAtMost(previewResult.lines.lastIndex)
    val previewStart = (activePreviewIndex - 1).coerceAtLeast(0)
    val previewLines = previewResult.lines.drop(previewStart).take(4)
        .mapIndexed { offset, line -> (previewStart + offset) to line }
        .filter { it.second.text.isNotBlank() }

    val fontItem = remember(settings.lyricsFontId) { FontCatalog.byId(settings.lyricsFontId) }
    val fontAvailable = remember(settings.lyricsFontId) {
        FontCatalog.isAvailable(context, settings.lyricsFontId)
    }
    // Resolved once per font id; a missing download falls back to the
    // bundled family, exactly like LyricsView does.
    val lyricsFamily = remember(settings.lyricsFontId) {
        FontCatalog.fontFamily(context, settings.lyricsFontId) ?: EuristicFontFamily
    }
    val spacingDp = when (settings.lyricsSpacing.lowercase()) {
        "compact", "tight" -> 4.dp
        "relaxed", "wide", "loose" -> 18.dp
        else -> 10.dp
    }
    // Stored values may be left/right (defaults) or start/end (chips).
    val alignmentValue = when (settings.lyricsAlignment.lowercase()) {
        "center" -> "center"
        "end", "right" -> "end"
        else -> "start"
    }
    val textAlign = when (alignmentValue) {
        "center" -> TextAlign.Center
        "end" -> TextAlign.End
        else -> TextAlign.Start
    }

    FeatureScaffold(
        title = stringResource(R.string.settings_lyrics_open),
        testTag = "lyrics_settings_screen",
        onBack = onBack,
        bottomPadding = bottomPadding,
    ) {
        BodyText(stringResource(R.string.settings_lyrics_body))

        // ---- Live preview (static, alpha-only dimming, no blur) ----
        SectionCard {
            Text(
                stringResource(R.string.lyrics_set_preview),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            BodyText(
                stringResource(
                    if (previewIsSample) {
                        R.string.lyrics_set_preview_sample
                    } else {
                        R.string.lyrics_set_preview_current
                    },
                ),
            )
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(18.dp)
                    .testTag("lyrics_preview"),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(spacingDp)) {
                    if (settings.lyricsOnCover) {
                        Text(
                            currentSong?.title ?: "Euristic",
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.testTag("lyrics_preview_title"),
                        )
                    }
                    previewLines.forEach { (index, line) ->
                        PreviewLyricLine(
                            line = line,
                            lineIndex = index,
                            isActive = index == activePreviewIndex,
                            positionMs = previewPositionMs,
                            highlightMode = highlightMode,
                            settings = settings,
                            alignmentValue = alignmentValue,
                            textAlign = textAlign,
                            fontSize = fontSize,
                            fontFamily = lyricsFamily,
                            testTag = "lyrics_preview_line_$index",
                            onTapSeek = { vm.player.seekTo(line.startMs) },
                        )
                    }
                    if (settings.lyricsPauseDots) {
                        Text(
                            stringResource(R.string.lyrics_pause),
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = fontSize.sp,
                            modifier = Modifier.testTag("lyrics_preview_pause_dots"),
                        )
                    }
                }
            }
            if (highlightFellBack) {
                Text(
                    stringResource(R.string.lyrics_highlight_fallback),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("lyrics_highlight_fallback"),
                )
            }
        }

        // ---- Style, highlight, alignment, spacing, size, font ----
        SectionCard {
            LabeledChoices(
                title = stringResource(R.string.lyrics_set_style),
                body = stringResource(R.string.lyrics_set_style_body),
                options = listOf(
                    "line" to stringResource(R.string.lyrics_set_style_line),
                    "chat" to stringResource(R.string.lyrics_set_style_chat),
                ),
                selected = settings.lyricsStyle,
                testTagPrefix = "lyrics_style",
            ) { value -> vm.updateSettings { it.copy(lyricsStyle = value) } }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.lyrics_highlight_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                HighlightModeRow(
                    title = stringResource(R.string.lyrics_highlight_word),
                    body = stringResource(R.string.lyrics_highlight_word_body),
                    selected = highlightMode == LyricsHighlightMode.WORD,
                    testTag = "lyrics_highlight_word",
                ) { vm.updateSettings { it.copy(lyricsHighlightMode = "word") } }
                HighlightModeRow(
                    title = stringResource(R.string.lyrics_highlight_sentence),
                    body = stringResource(R.string.lyrics_highlight_sentence_body),
                    selected = highlightMode == LyricsHighlightMode.LINE,
                    testTag = "lyrics_highlight_line",
                ) { vm.updateSettings { it.copy(lyricsHighlightMode = "line") } }
            }

            LabeledChoices(
                title = stringResource(R.string.lyrics_set_align),
                body = "",
                options = listOf(
                    "start" to stringResource(R.string.lyrics_set_align_left),
                    "center" to stringResource(R.string.lyrics_set_align_center),
                    "end" to stringResource(R.string.lyrics_set_align_right),
                ),
                selected = alignmentValue,
                testTagPrefix = "lyrics_alignment",
            ) { value -> vm.updateSettings { it.copy(lyricsAlignment = value) } }

            LabeledChoices(
                title = stringResource(R.string.lyrics_set_spacing),
                body = "",
                options = listOf(
                    "compact" to stringResource(R.string.lyrics_set_spacing_compact),
                    "normal" to stringResource(R.string.lyrics_set_spacing_normal),
                    "relaxed" to stringResource(R.string.lyrics_set_spacing_relaxed),
                ),
                selected = settings.lyricsSpacing,
                testTagPrefix = "lyrics_spacing",
            ) { value -> vm.updateSettings { it.copy(lyricsSpacing = value) } }

            LabeledSlider(
                label = stringResource(R.string.lyrics_set_font_size),
                valueText = fontSize.roundToInt().toString() + " sp",
                value = fontSize,
                valueRange = 14f..40f,
                testTag = "lyrics_font_size",
                onValueChange = { fontSize = it },
                onValueChangeFinished = {
                    vm.updateSettings { it.copy(lyricsFontSize = fontSize.roundToInt()) }
                },
            )

            // Active font, named, with a live Aa in that font. A full-width
            // row (not a pale outlined button) so it reads as tappable.
            Row(
                Modifier.liquidStretch().fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .glassTap(
                        contentDescription = stringResource(R.string.lyrics_set_font) +
                            ": " + (fontItem?.name ?: settings.lyricsFontId),
                    ) { fontPickerOpen = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("lyrics_font_picker"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Aa",
                    fontFamily = lyricsFamily,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("lyrics_font_preview_aa"),
                )
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.lyrics_set_font),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        fontItem?.name ?: settings.lyricsFontId,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = lyricsFamily,
                        modifier = Modifier.testTag("lyrics_font_name"),
                    )
                    Text(
                        stringResource(
                            if (fontAvailable) {
                                R.string.lyrics_set_font_body
                            } else {
                                R.string.lyrics_set_font_missing
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    CupertinoChevronRightIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // ---- Translation: mode + target language (Indonesian default) ----
        SectionCard {
            Text(
                stringResource(R.string.lyrics_tr_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            BodyText(stringResource(R.string.lyrics_tr_body))
            HighlightModeRow(
                title = stringResource(R.string.lyrics_tr_mode_original),
                body = stringResource(R.string.lyrics_tr_mode_original_body),
                selected = translationMode == LyricsTranslationMode.ORIGINAL,
                testTag = "lyrics_translation_mode_original",
            ) {
                vm.updateSettings { it.copy(lyricsTranslationMode = "original") }
            }
            HighlightModeRow(
                title = stringResource(R.string.lyrics_tr_mode_translated),
                body = stringResource(R.string.lyrics_tr_mode_translated_body),
                selected = translationMode == LyricsTranslationMode.TRANSLATED,
                testTag = "lyrics_translation_mode_translated",
            ) {
                vm.updateSettings { it.copy(lyricsTranslationMode = "translated") }
            }
            HighlightModeRow(
                title = stringResource(R.string.lyrics_tr_mode_both),
                body = stringResource(R.string.lyrics_tr_mode_both_body),
                selected = translationMode == LyricsTranslationMode.BOTH,
                testTag = "lyrics_translation_mode_both",
            ) {
                vm.updateSettings { it.copy(lyricsTranslationMode = "both") }
            }
            LabeledChoices(
                title = stringResource(R.string.lyrics_tr_language),
                body = "",
                options = LyricsTranslationLanguages.options,
                selected = translationLanguage,
                testTagPrefix = "lyrics_translation_lang",
            ) { value ->
                vm.updateSettings { it.copy(lyricsTranslationLanguage = value) }
            }
        }

        // ---- Toggles: one global LiquidGlassSwitch via ToggleRow ----
        SectionCard {
            ToggleRow(
                stringResource(R.string.lyrics_set_duet),
                stringResource(R.string.lyrics_set_duet_body),
                settings.lyricsDuet, "lyrics_duet",
            ) { checked -> vm.updateSettings { it.copy(lyricsDuet = checked) } }
            ToggleRow(
                stringResource(R.string.lyrics_set_follow),
                stringResource(R.string.lyrics_set_follow_body),
                settings.lyricsFollow, "lyrics_follow",
            ) { checked -> vm.updateSettings { it.copy(lyricsFollow = checked) } }
            ToggleRow(
                stringResource(R.string.lyrics_set_dim),
                stringResource(R.string.lyrics_set_dim_body),
                settings.lyricsDimOthers, "lyrics_dim_others",
            ) { checked -> vm.updateSettings { it.copy(lyricsDimOthers = checked) } }
            ToggleRow(
                stringResource(R.string.lyrics_set_pause),
                stringResource(R.string.lyrics_set_pause_body),
                settings.lyricsPauseDots, "lyrics_pause_dots",
            ) { checked -> vm.updateSettings { it.copy(lyricsPauseDots = checked) } }
            ToggleRow(
                stringResource(R.string.lyrics_set_tap_seek),
                stringResource(R.string.lyrics_set_tap_seek_body),
                settings.lyricsTapSeek, "lyrics_tap_seek",
            ) { checked -> vm.updateSettings { it.copy(lyricsTapSeek = checked) } }
            ToggleRow(
                stringResource(R.string.lyrics_set_fullscreen),
                stringResource(R.string.lyrics_set_fullscreen_body),
                settings.lyricsFullscreen, "lyrics_fullscreen",
            ) { checked -> vm.updateSettings { it.copy(lyricsFullscreen = checked) } }
            ToggleRow(
                stringResource(R.string.lyrics_set_on_cover),
                stringResource(R.string.lyrics_set_on_cover_body),
                settings.lyricsOnCover, "lyrics_on_cover",
            ) { checked -> vm.updateSettings { it.copy(lyricsOnCover = checked) } }
            ToggleRow(
                stringResource(R.string.lyrics_set_lockscreen),
                stringResource(R.string.lyrics_set_lockscreen_body),
                settings.lyricsLockscreen, "lyrics_lockscreen",
            ) { checked -> vm.updateSettings { it.copy(lyricsLockscreen = checked) } }
            ToggleRow(
                stringResource(R.string.settings_japanese),
                stringResource(R.string.lyrics_set_japanese_body),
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
    }
}

@Composable
private fun LabeledChoices(
    title: String,
    body: String,
    options: List<Pair<String, String>>,
    selected: String,
    testTagPrefix: String,
    onSelect: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (body.isNotBlank()) BodyText(body)
        ChoiceChips(
            options = options,
            selected = selected,
            testTagPrefix = testTagPrefix,
            onSelect = onSelect,
        )
    }
}

/** One selectable highlight mode with its explanation always visible. */
@Composable
private fun HighlightModeRow(
    title: String,
    body: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier.liquidStretch().fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                } else {
                    MaterialTheme.colorScheme.surfaceContainer
                },
            )
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                shape = RoundedCornerShape(16.dp),
            )
            .glassTap(contentDescription = "$title. $body") { onClick() }
            .semantics {
                role = Role.RadioButton
                this.selected = selected
                contentDescription = "$title. $body"
            }
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(22.dp).clip(CircleShape)
                .border(
                    2.dp,
                    if (selected) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(
                    Modifier.size(12.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurface),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * One static preview line. Per-word mode fills from the provider's real
 * word timings at the snapshot position; per-sentence (or a line without
 * word timings) lights the whole sentence. No animation, no blur.
 */
@Composable
private fun PreviewLyricLine(
    line: LyricLine,
    lineIndex: Int,
    isActive: Boolean,
    positionMs: Long,
    highlightMode: LyricsHighlightMode,
    settings: com.app.euristic.data.EuristicSettings,
    alignmentValue: String,
    textAlign: TextAlign,
    fontSize: Float,
    fontFamily: androidx.compose.ui.text.font.FontFamily,
    testTag: String,
    onTapSeek: () -> Unit,
) {
    val annotated = remember(line.text, settings.lyricsOtherLanguage) {
        if (settings.lyricsOtherLanguage && JapaneseLyrics.containsJapanese(line.text)) {
            JapaneseLyrics.annotateLine(line.text)
        } else {
            null
        }
    }
    // Translation mode in the preview, same rules as Now Playing:
    // TRANSLATED swaps the primary line, BOTH adds it underneath.
    val previewTranslationMode = lyricsTranslationModeOf(
        settings.lyricsTranslationMode, settings.lyricsOtherLanguage,
    )
    val showTranslatedPrimary =
        previewTranslationMode == LyricsTranslationMode.TRANSLATED &&
            line.translation.isNotBlank()
    val display = if (showTranslatedPrimary) {
        line.translation
    } else {
        annotated?.furiganaText ?: line.text
    }
    val boxAlignment = when {
        settings.lyricsDuet && lineIndex % 2 == 1 -> Alignment.CenterEnd
        settings.lyricsDuet -> Alignment.CenterStart
        alignmentValue == "center" -> Alignment.Center
        alignmentValue == "end" -> Alignment.CenterEnd
        else -> Alignment.CenterStart
    }
    val columnAlignment = when (boxAlignment) {
        Alignment.Center -> Alignment.CenterHorizontally
        Alignment.CenterEnd -> Alignment.End
        else -> Alignment.Start
    }
    val chat = settings.lyricsStyle == "chat"
    // Word fill only on the active line and only from provider timings.
    val wordFill = isActive && !showTranslatedPrimary &&
        line.effectiveHighlight(highlightMode) == LyricsHighlightMode.WORD &&
        annotated == null
    val text = if (wordFill) {
        buildAnnotatedString {
            line.providerWords().filter { !it.isBackground }
                .forEachIndexed { index, word ->
                    if (index > 0) append(" ")
                    val fill = word.fillFractionAt(positionMs)
                    withStyle(
                        SpanStyle(color = Color.White.copy(alpha = 0.35f + 0.65f * fill)),
                    ) { append(word.text) }
                }
        }
    } else {
        buildAnnotatedString { append(display) }
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = boxAlignment) {
        Column(
            horizontalAlignment = columnAlignment,
            modifier = Modifier
                .alpha(if (settings.lyricsDimOthers && !isActive) 0.45f else 1f)
                .clickable(enabled = settings.lyricsTapSeek) { onTapSeek() }
                .then(
                    if (chat) {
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
                .testTag(testTag),
        ) {
            Text(
                text,
                fontFamily = fontFamily,
                fontSize = fontSize.sp,
                lineHeight = (fontSize * 1.32f).sp,
                fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.SemiBold,
                color = if (chat && isActive) Color(0xFF1A0E06) else Color.White,
                textAlign = textAlign,
            )
            if (previewTranslationMode == LyricsTranslationMode.BOTH &&
                line.translation.isNotBlank() && line.translation != line.text
            ) {
                Text(
                    line.translation,
                    fontFamily = fontFamily,
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = (fontSize * 0.62f).sp,
                    textAlign = textAlign,
                    modifier = Modifier.testTag(testTag + "_translation"),
                )
            }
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
