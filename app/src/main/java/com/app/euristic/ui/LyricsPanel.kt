package com.app.euristic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.R
import com.app.euristic.data.EuristicSettings
import com.app.euristic.data.Song
import com.app.euristic.lyrics.LyricsResult
import com.app.euristic.lyrics.LyricsSync
import com.app.euristic.lyrics.LyricsTiming
import com.app.euristic.lyrics.LyricsTranslationLanguages
import com.app.euristic.lyrics.LyricsTranslationMode
import com.app.euristic.lyrics.lyricsTranslationModeOf
import java.util.Locale

/** Tabs of the Atur lirik panel (reference: Bahasa | Waktu | Versi | Tampilan). */
enum class LyricsPanelTab { BAHASA, WAKTU, VERSI, TAMPILAN }

private val PanelShape = RoundedCornerShape(28.dp)
private val TileShape = RoundedCornerShape(22.dp)

/**
 * Sheet Lirik (reference): Layar penuh / Tampilkan akor / Atur lirik /
 * Cara baca / Atur suara tiles. Every tile acts for real: fullscreen and
 * chords toggle their settings, Atur lirik and Cara baca open the panel,
 * Atur suara opens the equalizer. NVC solid tonal, no glass.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsSheet(
    vm: AppViewModel,
    settings: EuristicSettings,
    lyrics: LyricsResult?,
    onAdjust: (LyricsPanelTab) -> Unit,
    onSound: () -> Unit,
    onDismiss: () -> Unit,
) {
    val chordLines = remember(lyrics) {
        lyrics?.lines?.count {
            it.chords.isNotEmpty() || LyricsTiming.chordsOf(it.text).isNotEmpty()
        } ?: 0
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = TonalSurfaceContainer,
        shape = TonalSheetShape,
        contentColor = TonalInk,
        scrimColor = Color.Black.copy(alpha = 0.62f),
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        modifier = Modifier.testTag("lyrics_sheet"),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.lyrics_sheet_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LyricsTile(
                    icon = Icons.Rounded.Fullscreen,
                    title = stringResource(R.string.lyrics_fullscreen_tile),
                    subtitle = stringResource(
                        if (settings.lyricsFullscreen) R.string.lyrics_on else R.string.lyrics_off,
                    ),
                    active = settings.lyricsFullscreen,
                    modifier = Modifier.weight(1f),
                    testTag = "lyrics_tile_fullscreen",
                ) {
                    vm.updateSettings { it.copy(lyricsFullscreen = !it.lyricsFullscreen) }
                }
                LyricsTile(
                    icon = Icons.Rounded.MusicNote,
                    title = stringResource(R.string.lyrics_chords_tile),
                    subtitle = when {
                        chordLines > 0 ->
                            pluralStringResource(R.plurals.lyrics_chords_found, chordLines, chordLines)
                        settings.lyricsShowChords ->
                            stringResource(R.string.lyrics_chords_none)
                        else -> stringResource(R.string.lyrics_off)
                    },
                    active = settings.lyricsShowChords,
                    modifier = Modifier.weight(1f),
                    testTag = "lyrics_tile_chords",
                ) {
                    vm.updateSettings { it.copy(lyricsShowChords = !it.lyricsShowChords) }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LyricsTile(
                    icon = Icons.Rounded.Tune,
                    title = stringResource(R.string.lyrics_adjust_tile),
                    subtitle = stringResource(R.string.lyrics_adjust_body),
                    active = false,
                    modifier = Modifier.weight(1f),
                    testTag = "lyrics_tile_adjust",
                ) { onAdjust(LyricsPanelTab.BAHASA) }
                LyricsTile(
                    icon = null,
                    title = stringResource(R.string.lyrics_reading_tile),
                    subtitle = stringResource(R.string.lyrics_reading_body),
                    active = false,
                    modifier = Modifier.weight(1f),
                    testTag = "lyrics_tile_reading",
                ) { onAdjust(LyricsPanelTab.TAMPILAN) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LyricsTile(
                    icon = Icons.Rounded.GraphicEq,
                    title = stringResource(R.string.lyrics_sound_tile),
                    subtitle = "",
                    active = false,
                    modifier = Modifier.weight(1f),
                    testTag = "lyrics_tile_sound",
                ) { onSound() }
                Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun LyricsTile(
    icon: ImageVector?,
    title: String,
    subtitle: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = TileShape,
        color = if (active) TonalCopper.copy(alpha = 0.22f) else TonalSurfaceHigh,
        modifier = modifier.pressStretch(maxStretch = 0.04f).clip(TileShape)
            .border(
                1.dp,
                if (active) TonalCopper else TonalHairline,
                TileShape,
            )
            .clickable { onClick() }
            .testTag(testTag),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = TonalInk, modifier = Modifier.size(26.dp))
            } else {
                Text("Aa", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TonalMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Panel Atur lirik (reference): pill tabs Bahasa | Waktu | Versi |
 * Tampilan with a copper check (done) button. All controls are wired to
 * real settings / repository calls; nothing is a simulation.
 */
@Composable
fun LyricsAdjustPanel(
    vm: AppViewModel,
    settings: EuristicSettings,
    song: Song?,
    lyrics: LyricsResult?,
    positionState: State<Long>,
    initialTab: LyricsPanelTab,
    onDismiss: () -> Unit,
) {
    var tab by remember(initialTab) { mutableStateOf(initialTab) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
        ),
    ) {
        Surface(
            shape = PanelShape,
            color = TonalSurfaceContainer,
            contentColor = TonalInk,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("lyrics_panel"),
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        Modifier.weight(1f).clip(RoundedCornerShape(50))
                            .background(TonalSurfaceHigh)
                            .padding(4.dp),
                    ) {
                        listOf(
                            LyricsPanelTab.BAHASA to R.string.lyrics_tab_language,
                            LyricsPanelTab.WAKTU to R.string.lyrics_tab_timing,
                            LyricsPanelTab.VERSI to R.string.lyrics_tab_version,
                            LyricsPanelTab.TAMPILAN to R.string.lyrics_tab_display,
                        ).forEach { (value, labelRes) ->
                            val selected = tab == value
                            Text(
                                stringResource(labelRes),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) TonalInk else TonalMuted,
                                maxLines = 1,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f)
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (selected) TonalSurfaceHighest else Color.Transparent,
                                    )
                                    .clickable { tab = value }
                                    .padding(horizontal = 4.dp, vertical = 8.dp)
                                    .testTag("lyrics_tab_" + value.name.lowercase()),
                            )
                        }
                    }
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(TonalCopper)
                            .clickable { onDismiss() }
                            .testTag("lyrics_panel_done"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.Check,
                            contentDescription = stringResource(R.string.lyrics_done),
                            tint = TonalOnCopper,
                        )
                    }
                }
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    when (tab) {
                        LyricsPanelTab.BAHASA -> BahasaTab(vm, settings, lyrics)
                        LyricsPanelTab.WAKTU ->
                            WaktuTab(vm, settings, song, lyrics, positionState)
                        LyricsPanelTab.VERSI -> VersiTab(vm, lyrics)
                        LyricsPanelTab.TAMPILAN -> TampilanTab(vm, settings)
                    }
                }
            }
        }
    }
}

@Composable
private fun PanelRow(
    icon: ImageVector?,
    title: String,
    subtitle: String,
    trailing: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = TonalMuted, modifier = Modifier.size(26.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = TonalMuted)
            }
        }
        trailing()
    }
}

@Composable
private fun BahasaTab(vm: AppViewModel, settings: EuristicSettings, lyrics: LyricsResult?) {
    val mode = lyricsTranslationModeOf(
        settings.lyricsTranslationMode, settings.lyricsOtherLanguage,
    )
    val language = LyricsTranslationLanguages.normalize(settings.lyricsTranslationLanguage)
    PanelRow(
        icon = Icons.Rounded.Translate,
        title = stringResource(R.string.lyrics_tr_menu_mode),
        subtitle = stringResource(
            R.string.lyrics_translation_to,
            LyricsTranslationLanguages.displayName(language),
        ),
    ) {
        TonalSwitch(
            checked = mode != LyricsTranslationMode.ORIGINAL,
            onCheckedChange = { on ->
                vm.updateSettings {
                    it.copy(
                        lyricsTranslationMode =
                            if (on) LyricsTranslationMode.BOTH.storageValue
                            else LyricsTranslationMode.ORIGINAL.storageValue,
                    )
                }
            },
            testTag = "lyrics_translation_switch",
        )
    }
    // Target language chips (real setting, translation re-resolves).
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LyricsTranslationLanguages.options.forEach { (code, name) ->
            val selected = language == code
            Text(
                name,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) TonalOnCopper else TonalInk,
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .background(if (selected) TonalCopper else TonalSurfaceHigh)
                    .clickable {
                        vm.updateSettings { it.copy(lyricsTranslationLanguage = code) }
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .testTag("lyrics_lang_" + code),
            )
        }
    }
    val latin = remember(lyrics) {
        lyrics == null || LyricsTiming.isLatin(lyrics.plainText)
    }
    if (latin) {
        PanelRow(
            icon = null,
            title = stringResource(R.string.lyrics_already_latin),
            subtitle = "",
        ) {}
    } else {
        PanelRow(
            icon = null,
            title = stringResource(R.string.lyrics_romanization),
            subtitle = stringResource(R.string.lyrics_romanization_body),
        ) {
            TonalSwitch(
                checked = settings.lyricsOtherLanguage,
                onCheckedChange = { on ->
                    vm.updateSettings { it.copy(lyricsOtherLanguage = on) }
                },
                testTag = "lyrics_romanization_switch",
            )
        }
    }
}

@Composable
private fun WaktuTab(
    vm: AppViewModel,
    settings: EuristicSettings,
    song: Song?,
    lyrics: LyricsResult?,
    positionState: State<Long>,
) {
    val songId = song?.id.orEmpty()
    val offsetMs = LyricsTiming.parseOffsets(settings.lyricsTimingOffsetsCsv)[songId] ?: 0L
    val corrections = LyricsTiming.parseLineCorrections(settings.lyricsLineCorrectionsCsv)[songId]
        ?: emptyMap()
    val timedLines = lyrics?.lines?.withIndex()
        ?.filter { lyrics.sync != LyricsSync.PLAIN && it.value.text.isNotBlank() }
        ?: emptyList()
    var fixEnabled by remember { mutableStateOf(true) }
    var lineCursor by remember(songId, lyrics) {
        val active = lyrics?.activeIndexAt(positionState.value) ?: -1
        mutableIntStateOf(
            timedLines.indexOfFirst { it.index == active }.coerceAtLeast(0),
        )
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (offsetMs == 0L) {
                stringResource(R.string.lyrics_timing_source)
            } else {
                stringResource(
                    R.string.lyrics_timing_shifted,
                    String.format(Locale.US, "%+.2f", offsetMs / 1000f),
                )
            },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = {
                vm.updateSettings {
                    it.copy(
                        lyricsTimingOffsetsCsv =
                            LyricsTiming.withOffset(it.lyricsTimingOffsetsCsv, songId, 0L),
                        lyricsLineCorrectionsCsv = LyricsTiming.encodeLineCorrections(
                            LyricsTiming.parseLineCorrections(it.lyricsLineCorrectionsCsv)
                                .filterKeys { key -> key != songId },
                        ),
                    )
                }
            },
            modifier = Modifier.testTag("lyrics_timing_reset"),
        ) {
            Icon(
                Icons.Rounded.Refresh,
                contentDescription = stringResource(R.string.lyrics_timing_reset),
                tint = TonalMuted,
            )
        }
    }
    // Ruler slider -1s .. +1s (reference), 50ms steps, per-song offset.
    Column {
        EuristicSlider(
            value = offsetMs.toFloat(),
            onValueChange = { value ->
                val snapped = (value / 50f).toInt() * 50L
                vm.updateSettings {
                    it.copy(
                        lyricsTimingOffsetsCsv =
                            LyricsTiming.withOffset(it.lyricsTimingOffsetsCsv, songId, snapped),
                    )
                }
            },
            valueRange = -1000f..1000f,
            steps = 39,
            colors = SliderDefaults.colors(
                thumbColor = TonalCopper,
                activeTrackColor = TonalCopper,
                inactiveTrackColor = TonalSurfaceHighest,
            ),
            modifier = Modifier.fillMaxWidth().testTag("lyrics_timing_slider"),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("-1", "0", "+1").forEach {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = TonalMuted)
            }
        }
    }
    if (timedLines.isEmpty()) {
        Text(
            stringResource(R.string.lyrics_timing_no_lines),
            color = TonalMuted,
            style = MaterialTheme.typography.bodyMedium,
        )
    } else {
        val current = timedLines[lineCursor.coerceIn(0, timedLines.lastIndex)]
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                onClick = { lineCursor = (lineCursor - 1).coerceAtLeast(0) },
                enabled = lineCursor > 0,
                modifier = Modifier.testTag("lyrics_timing_prev"),
            ) {
                Icon(Icons.Rounded.ChevronLeft, contentDescription = null, tint = TonalMuted)
            }
            Surface(
                shape = TileShape,
                color = TonalSurfaceHigh,
                modifier = Modifier.weight(1f).clip(TileShape)
                    .clickable(enabled = fixEnabled) {
                        // Tap exactly when the line starts: the correction
                        // makes the adjusted start equal the tap position.
                        val correction =
                            current.value.startMs - offsetMs - positionState.value
                        vm.updateSettings {
                            it.copy(
                                lyricsLineCorrectionsCsv = LyricsTiming.withLineCorrection(
                                    it.lyricsLineCorrectionsCsv,
                                    songId,
                                    current.index,
                                    correction,
                                ),
                            )
                        }
                        lineCursor = (lineCursor + 1).coerceAtMost(timedLines.lastIndex)
                    }
                    .testTag("lyrics_timing_tap_card"),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(R.string.lyrics_timing_tap_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TonalMuted,
                    )
                    Text(
                        LyricsTiming.stripChords(current.value.text),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val applied = corrections[current.index] ?: 0L
                    if (applied != 0L) {
                        Text(
                            String.format(Locale.US, "%+.2f dtk", applied / 1000f),
                            style = MaterialTheme.typography.bodySmall,
                            color = TonalCopper,
                        )
                    }
                }
            }
            IconButton(
                onClick = {
                    lineCursor = (lineCursor + 1).coerceAtMost(timedLines.lastIndex)
                },
                enabled = lineCursor < timedLines.lastIndex,
                modifier = Modifier.testTag("lyrics_timing_next"),
            ) {
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = TonalMuted)
            }
        }
    }
    PanelRow(
        icon = null,
        title = stringResource(R.string.lyrics_timing_fix_line),
        subtitle = stringResource(R.string.lyrics_timing_fix_body),
    ) {
        TonalSwitch(
            checked = fixEnabled,
            onCheckedChange = { fixEnabled = it },
            testTag = "lyrics_timing_fix_switch",
        )
    }
}

@Composable
private fun VersiTab(vm: AppViewModel, lyrics: LyricsResult?) {
    val versions by vm.lyricsVersions.collectAsStateWithLifecycle()
    val loading by vm.lyricsVersionsLoading.collectAsStateWithLifecycle()
    var searchOpen by remember { mutableStateOf(false) }
    var writeOpen by remember { mutableStateOf(false) }
    var titleQuery by remember { mutableStateOf("") }
    var artistQuery by remember { mutableStateOf("") }
    var writeText by remember { mutableStateOf("") }
    var writeError by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (versions.isEmpty() && !loading) vm.loadLyricsVersions()
    }
    Surface(
        shape = TileShape,
        color = TonalSurfaceHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(R.string.lyrics_version_none_fit),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Row(
                Modifier.clip(RoundedCornerShape(12.dp))
                    .clickable { searchOpen = !searchOpen }
                    .padding(vertical = 6.dp)
                    .testTag("lyrics_version_search_other"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = TonalCopper)
                Text(
                    stringResource(R.string.lyrics_version_search_other),
                    color = TonalCopper,
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            if (searchOpen) {
                OutlinedTextField(
                    value = titleQuery,
                    onValueChange = { titleQuery = it },
                    label = { Text(stringResource(R.string.lyrics_search_title_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("lyrics_search_title"),
                )
                OutlinedTextField(
                    value = artistQuery,
                    onValueChange = { artistQuery = it },
                    label = { Text(stringResource(R.string.lyrics_search_artist_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("lyrics_search_artist"),
                )
                TextButton(
                    onClick = { vm.loadLyricsVersions(titleQuery, artistQuery) },
                    modifier = Modifier.testTag("lyrics_search_action"),
                ) {
                    Text(stringResource(R.string.lyrics_search_action), color = TonalCopper)
                }
            }
            Row(
                Modifier.clip(RoundedCornerShape(12.dp))
                    .clickable { writeOpen = !writeOpen }
                    .padding(vertical = 6.dp)
                    .testTag("lyrics_version_write"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.Edit, contentDescription = null, tint = TonalCopper)
                Text(
                    stringResource(R.string.lyrics_version_write),
                    color = TonalCopper,
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            if (writeOpen) {
                OutlinedTextField(
                    value = writeText,
                    onValueChange = { writeText = it; writeError = false },
                    label = { Text(stringResource(R.string.lyrics_write_hint)) },
                    minLines = 5,
                    modifier = Modifier.fillMaxWidth().testTag("lyrics_write_field"),
                )
                if (writeError) {
                    Text(
                        stringResource(R.string.lyrics_write_invalid),
                        color = TonalError,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                TextButton(
                    onClick = {
                        if (vm.saveCustomLyrics(writeText)) {
                            writeOpen = false
                            writeText = ""
                        } else {
                            writeError = true
                        }
                    },
                    modifier = Modifier.testTag("lyrics_write_save"),
                ) {
                    Text(stringResource(R.string.lyrics_write_save), color = TonalCopper)
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            pluralStringResource(R.plurals.lyrics_version_count, versions.size, versions.size),
            style = MaterialTheme.typography.bodyLarge,
            color = TonalMuted,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = { vm.loadLyricsVersions() },
            modifier = Modifier.testTag("lyrics_version_reconnect"),
        ) {
            Text(stringResource(R.string.lyrics_version_reconnect), color = TonalCopper)
        }
    }
    if (loading) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(color = TonalCopper, modifier = Modifier.size(22.dp))
            Text(
                stringResource(R.string.lyrics_version_loading),
                color = TonalMuted,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
    if (versions.isNotEmpty()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            versions.forEach { version ->
                val current = lyrics?.provider == version.provider
                Row(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(if (current) TonalCopper else TonalSurfaceHigh)
                        .clickable { vm.applyLyricsVersion(version) }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("lyrics_version_chip_" + version.provider),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        Modifier.size(8.dp).clip(CircleShape)
                            .background(if (current) TonalOnCopper else TonalCopper),
                    )
                    Text(
                        version.provider,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (current) TonalOnCopper else TonalInk,
                    )
                }
            }
        }
        versions.forEach { version ->
            val current = lyrics?.provider == version.provider &&
                lyrics.lines.size == version.lines.size
            Surface(
                shape = TileShape,
                color = TonalSurfaceHigh,
                modifier = Modifier.fillMaxWidth().clip(TileShape)
                    .border(
                        1.dp,
                        if (current) TonalCopper else TonalHairline,
                        TileShape,
                    )
                    .clickable { vm.applyLyricsVersion(version) }
                    .testTag("lyrics_version_card_" + version.provider),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            version.provider,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            if (current) {
                                stringResource(R.string.lyrics_version_current)
                            } else {
                                stringResource(R.string.lyrics_version_use)
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = TonalCopper,
                        )
                    }
                    Text(
                        stringResource(
                            when (version.sync) {
                                LyricsSync.WORD -> R.string.lyrics_per_word
                                LyricsSync.LINE -> R.string.lyrics_per_line
                                LyricsSync.PLAIN -> R.string.lyrics_plain_label
                            },
                        ) + " · " + pluralStringResource(
                            R.plurals.lyrics_version_lines,
                            version.lines.size, version.lines.size,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TonalMuted,
                    )
                    version.lines.firstOrNull { it.text.isNotBlank() }?.let { first ->
                        Text(
                            LyricsTiming.stripChords(first.text),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TonalMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    } else if (!loading) {
        Text(
            stringResource(R.string.lyrics_version_empty),
            color = TonalMuted,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun TampilanTab(vm: AppViewModel, settings: EuristicSettings) {
    // Optimistic local selection: tap must move the check instantly,
    // not after the DataStore round-trip (verdict HP 2027-01-01
    // "kok ini nya gabisa dipilih"). Persisted via updateSettings.
    var style by remember(settings.lyricsStyle) { mutableStateOf(settings.lyricsStyle) }
    var alignment by remember(settings.lyricsAlignment) {
        mutableStateOf(settings.lyricsAlignment)
    }
    var duet by remember(settings.lyricsDuet) { mutableStateOf(settings.lyricsDuet) }
    var highlight by remember(settings.lyricsHighlightMode) {
        mutableStateOf(settings.lyricsHighlightMode)
    }
    var fontSize by remember(settings.lyricsFontSize) {
        mutableStateOf(settings.lyricsFontSize)
    }
    Text(
        stringResource(R.string.lyrics_set_style),
        style = MaterialTheme.typography.bodyLarge,
        color = TonalMuted,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StyleCard(
            label = stringResource(R.string.lyrics_style_bar),
            chat = false,
            selected = !style.contains("chat", ignoreCase = true),
            modifier = Modifier.weight(1f),
            testTag = "lyrics_style_line",
        ) { style = "line"; vm.updateSettings { it.copy(lyricsStyle = "line") } }
        StyleCard(
            label = stringResource(R.string.lyrics_style_chat_short),
            chat = true,
            selected = style.contains("chat", ignoreCase = true),
            modifier = Modifier.weight(1f),
            testTag = "lyrics_style_chat",
        ) { style = "chat"; vm.updateSettings { it.copy(lyricsStyle = "chat") } }
    }
    Text(
        stringResource(R.string.lyrics_arrangement),
        style = MaterialTheme.typography.bodyLarge,
        color = TonalMuted,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(
            "left" to R.string.lyrics_align_left_full,
            "center" to R.string.lyrics_align_center_full,
            "right" to R.string.lyrics_align_right_full,
        ).forEach { (value, labelRes) ->
            val selected = alignment.equals(value, ignoreCase = true)
            Column(
                Modifier.weight(1f)
                    .clip(TileShape)
                    .selectable(selected = selected, role = Role.RadioButton) {
                        alignment = value
                        vm.updateSettings { it.copy(lyricsAlignment = value) }
                    }
                    .testTag("lyrics_align_" + value)
                    .semantics(mergeDescendants = true) {
                        this.selected = selected
                    }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    shape = TileShape,
                    color = TonalSurfaceHigh,
                    modifier = Modifier.fillMaxWidth().clip(TileShape)
                        .border(
                            if (selected) 2.dp else 1.dp,
                            if (selected) TonalInk else TonalHairline,
                            TileShape,
                        )
                ) {
                    Column(
                        Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        horizontalAlignment = when (value) {
                            "center" -> Alignment.CenterHorizontally
                            "right" -> Alignment.End
                            else -> Alignment.Start
                        },
                    ) {
                        listOf(0.9f, 0.65f, 0.8f).forEach { fraction ->
                            Box(
                                Modifier.fillMaxWidth(fraction).height(7.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(TonalMuted.copy(alpha = 0.7f)),
                            )
                        }
                    }
                }
                Text(
                    stringResource(labelRes),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
                RadioDot(selected)
            }
        }
    }
    PanelRow(
        icon = null,
        title = stringResource(R.string.lyrics_duet_title),
        subtitle = stringResource(R.string.lyrics_duet_body2),
    ) {
        TonalSwitch(
            checked = duet,
            onCheckedChange = { on -> duet = on; vm.updateSettings { it.copy(lyricsDuet = on) } },
            testTag = "lyrics_duet_switch",
        )
    }
    // Reading mode (Cara baca): per word / per sentence, for all songs.
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(50))
            .background(TonalSurfaceHigh).padding(4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        listOf(
            "word" to R.string.lyrics_reading_word,
            "line" to R.string.lyrics_reading_line,
        ).forEach { (value, labelRes) ->
            val selected = highlight == value
            Text(
                stringResource(labelRes),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) TonalInk else TonalMuted,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(50))
                    .background(if (selected) TonalSurfaceHighest else Color.Transparent)
                    .clickable {
                        highlight = value
                        vm.updateSettings { it.copy(lyricsHighlightMode = value) }
                    }
                    .padding(vertical = 8.dp)
                    .testTag("lyrics_reading_" + value),
                textAlign = TextAlign.Center,
            )
        }
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("A", style = MaterialTheme.typography.bodyMedium, color = TonalMuted)
        EuristicSlider(
            value = fontSize.toFloat(),
            onValueChange = { value ->
                fontSize = value.toInt(); vm.updateSettings { it.copy(lyricsFontSize = value.toInt()) }
            },
            valueRange = 18f..40f,
            steps = 21,
            colors = SliderDefaults.colors(
                thumbColor = TonalInk,
                activeTrackColor = TonalInk,
                inactiveTrackColor = TonalSurfaceHighest,
            ),
            modifier = Modifier.weight(1f).testTag("lyrics_font_slider"),
        )
        Text("A", style = MaterialTheme.typography.headlineSmall, color = TonalInk)
    }
}

@Composable
private fun StyleCard(
    label: String,
    chat: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    testTag: String,
    onClick: () -> Unit,
) {
    Column(
        modifier.clip(TileShape)
            .selectable(selected = selected, role = Role.RadioButton) { onClick() }
            .testTag(testTag)
            .semantics(mergeDescendants = true) {
                this.selected = selected
                contentDescription = label
            }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            shape = TileShape,
            color = TonalSurfaceHigh,
            modifier = Modifier.fillMaxWidth().clip(TileShape)
                .border(
                    if (selected) 2.dp else 1.dp,
                    if (selected) TonalInk else TonalHairline,
                    TileShape,
                )
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (chat) {
                    Box(
                        Modifier.fillMaxWidth(0.75f).height(12.dp)
                            .clip(RoundedCornerShape(50))
                            .background(TonalMuted.copy(alpha = 0.55f)),
                    )
                    Box(
                        Modifier.fillMaxWidth(0.75f).height(12.dp)
                            .align(Alignment.End)
                            .clip(RoundedCornerShape(50))
                            .background(TonalInk.copy(alpha = 0.85f)),
                    )
                    Box(
                        Modifier.fillMaxWidth(0.6f).height(12.dp)
                            .clip(RoundedCornerShape(50))
                            .background(TonalMuted.copy(alpha = 0.55f)),
                    )
                } else {
                    listOf(0.95f, 0.7f, 0.85f).forEachIndexed { index, fraction ->
                        Box(
                            Modifier.fillMaxWidth(fraction).height(10.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (index == 0) TonalInk.copy(alpha = 0.9f)
                                    else TonalMuted.copy(alpha = 0.55f),
                                ),
                        )
                    }
                }
            }
        }
        Text(label, style = MaterialTheme.typography.bodyLarge)
        RadioDot(selected)
    }
}

@Composable
private fun RadioDot(selected: Boolean) {
    Box(
        Modifier.size(26.dp).clip(CircleShape)
            .background(if (selected) TonalInk else Color.Transparent)
            .border(2.dp, if (selected) TonalInk else TonalMuted, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = null,
                tint = TonalGround,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
