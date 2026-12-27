package com.app.euristic.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.BuildConfig
import com.app.euristic.R
import com.app.euristic.data.AudioQualityPref
import com.app.euristic.data.DataSaverMode
import com.app.euristic.data.InnerTube
import com.google.accompanist.drawablepainter.rememberDrawablePainter
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import compose.icons.LucideIcons
import compose.icons.SimpleIcons
import compose.icons.simpleicons.Applemusic
import compose.icons.simpleicons.Spotify
import compose.icons.simpleicons.Youtubemusic
import compose.icons.lucideicons.Activity
import compose.icons.lucideicons.Database
import compose.icons.lucideicons.Download
import compose.icons.lucideicons.Gauge
import compose.icons.lucideicons.Image
import compose.icons.lucideicons.Info
import compose.icons.lucideicons.Languages
import compose.icons.lucideicons.Moon
import compose.icons.lucideicons.Music
import compose.icons.lucideicons.Palette
import compose.icons.lucideicons.Play
import compose.icons.lucideicons.QrCode
import compose.icons.lucideicons.Settings
import compose.icons.lucideicons.Shield
import compose.icons.lucideicons.SlidersHorizontal
import compose.icons.lucideicons.Sparkles
import compose.icons.lucideicons.Type
import compose.icons.lucideicons.Upload
import compose.icons.lucideicons.Zap

enum class SettingsEntry {
    CACHE, ACCOUNTS, EQUALIZER, FONT, ARTWORK, JAPANESE, LYRICS, LICENSES,
    QR, LISTEN_TOGETHER, AMBIENT, ABOUT,
}

private var lastAppliedLanguageTag: String? = null

/**
 * Apply the in-app language; empty tag follows the system locale. Only call
 * AppCompat on an actual change: repeatedly setting an empty locale list on
 * every recomposition can reset OEM locale handling back to the default
 * (English) resources on some devices.
 */
fun applyLanguageTag(tag: String) {
    if (tag == lastAppliedLanguageTag) return
    lastAppliedLanguageTag = tag
    val effective = tag.ifBlank {
        // Follow system explicitly: a stale per-app locale stored by an
        // older build (English) must not survive a blank setting.
        when (java.util.Locale.getDefault().language) {
            "id", "in" -> "id"
            "zh" -> "zh-CN"
            else -> "en"
        }
    }
    val locales = LocaleListCompat.forLanguageTags(effective)
    AppCompatDelegate.setApplicationLocales(locales)
}

@Composable
fun SettingsSectionTitle(text: String, testTag: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 2.dp).testTag(testTag),
    )
}

@Composable
fun SettingsRow(
    icon: ImageVector,
    title: String,
    body: String,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedRectangle(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SquircleIcon(icon)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (body.isNotBlank()) {
                Text(body, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    body: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedRectangle(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SquircleIcon(icon)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (body.isNotBlank()) {
                Text(body, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LiquidGlassSwitch(checked, onCheckedChange, testTag = testTag)
    }
}


/** Cupertino-style gray squircle icon container for settings rows. */
@Composable
fun SquircleIcon(icon: ImageVector) {
    Box(
        Modifier.size(36.dp).clip(RoundedRectangle(10.dp))
            .background(MaterialTheme.colorScheme.surfaceBright),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
fun SettingsDivider() {
    Box(
        Modifier.fillMaxWidth().padding(start = 70.dp, end = 16.dp).height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant),
    )
}

/** Music-source row: brand circle, account name, avatar + chevron or connect pill. */
@Composable
fun SourceRow(
    title: String,
    subtitle: String,
    testTag: String,
    brandIcon: ImageVector = LucideIcons.Music,
    brandColor: Color = Color(0xFF3A3A3C),
    avatarUrl: String = "",
    accountName: String = "",
    showConnect: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(42.dp).clip(CircleShape).background(brandColor),
            contentAlignment = Alignment.Center,
        ) {
            Icon(brandIcon, contentDescription = null, tint = Color.White,
                modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                accountName.ifBlank { subtitle },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (avatarUrl.isBlank() && accountName.isNotBlank()) {
            Box(
                Modifier.size(34.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceBright),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    accountName.first().uppercase(),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            Spacer(Modifier.width(6.dp))
        }
        if (avatarUrl.isNotBlank()) {
            coil3.compose.AsyncImage(
                model = avatarUrl,
                contentDescription = accountName.ifBlank { title },
                modifier = Modifier.size(34.dp).clip(CircleShape),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            )
            Spacer(Modifier.width(6.dp))
        }
        if (showConnect && accountName.isBlank()) {
            Surface(shape = Capsule(), color = Color.White) {
                Text(
                    stringResource(R.string.source_connect),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.Black,
                    maxLines = 1, softWrap = false,
                )
            }
        } else {
            Icon(
                Icons.Rounded.ChevronRight, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun SettingsScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onNavigate: (SettingsEntry) -> Unit,
    onConnectService: (com.app.euristic.auth.MusicService) -> Unit =
        { onNavigate(SettingsEntry.ACCOUNTS) },
    bottomPadding: PaddingValues = PaddingValues(bottom = 24.dp),
    initialSection: String? = null,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // v1.1.0 UI parity: settings opens on the grouped index list (like the
    // reference); each row opens its detail section. Null = index.
    var section by rememberSaveable(initialSection) { mutableStateOf(initialSection) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        if (uri != null) {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(vm.library.exportJson().toByteArray(Charsets.UTF_8))
                } ?: error("no stream")
            }.isSuccess
            vm.showMessageRes(if (ok) R.string.backup_done else R.string.backup_failed)
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            val ok = runCatching {
                val text = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: error("no stream")
                vm.library.importJson(text)
            }.getOrDefault(false)
            vm.showMessageRes(if (ok) R.string.backup_restored else R.string.backup_failed)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("settings_screen"),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp, top = 12.dp,
            bottom = bottomPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Box(Modifier.fillMaxWidth().height(56.dp)) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .clickable { if (section != null) section = null else onBack() }
                        .testTag("settings_back"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                        modifier = Modifier.size(22.dp))
                }
                Text(
                    when (section) {
                        "playback" -> stringResource(R.string.sec_playback)
                        "lyrics" -> stringResource(R.string.sec_lyrics)
                        "appearance" -> stringResource(R.string.sec_appearance)
                        "island" -> stringResource(R.string.sec_island_widget)
                        "performance" -> stringResource(R.string.sec_performance)
                        "general" -> stringResource(R.string.sec_general)
                        "data" -> stringResource(R.string.sec_data_short)
                        "diagnostics" -> stringResource(R.string.sec_diagnostics)
                        else -> stringResource(R.string.settings_title)
                    },
                    style = if (section == null) {
                        MaterialTheme.typography.displayMedium
                    } else {
                        MaterialTheme.typography.titleMedium
                    },
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    modifier = if (section == null) {
                        Modifier.align(Alignment.CenterStart).padding(start = 56.dp)
                    } else {
                        Modifier.align(Alignment.Center)
                    },
                    maxLines = 1,
                )
            }
        }
        if (section == null) {
            item {
                var settingsQuery by rememberSaveable { mutableStateOf("") }
                val sectionNames = listOf(
                    "playback" to stringResource(R.string.sec_playback),
                    "lyrics" to stringResource(R.string.sec_lyrics),
                    "appearance" to stringResource(R.string.sec_appearance),
                    "island" to stringResource(R.string.sec_island_widget),
                    "performance" to stringResource(R.string.sec_performance),
                    "general" to stringResource(R.string.sec_general),
                    "data" to stringResource(R.string.sec_data_short),
                    "diagnostics" to stringResource(R.string.sec_diagnostics),
                )
                Column {
                    androidx.compose.material3.OutlinedTextField(
                        value = settingsQuery,
                        onValueChange = { settingsQuery = it },
                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("settings_search"),
                        placeholder = {
                            Text(
                                stringResource(R.string.settings_search_hint),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        leadingIcon = {
                            Icon(Icons.Rounded.Search, contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp))
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(percent = 50),
                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                        ),
                    )
                    if (settingsQuery.isNotBlank()) {
                        sectionNames.filter { it.second.contains(settingsQuery, ignoreCase = true) }
                            .forEach { (key, label) ->
                                Row(
                                    Modifier.fillMaxWidth().clickable { section = key }
                                        .padding(horizontal = 8.dp, vertical = 12.dp)
                                        .testTag("settings_search_$key"),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(label, Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyLarge)
                                    Icon(Icons.Rounded.ChevronRight, contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                    }
                }
            }
            item { SettingsSectionTitle(stringResource(R.string.sec_account_euristic), "section_account") }
            item {
                val accountName = remember { vm.secureStore.get("ytm_cookie_name").orEmpty() }
                Column(
                    Modifier.fillMaxWidth().clip(RoundedRectangle(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Row(
                        Modifier.fillMaxWidth().clickable { onNavigate(SettingsEntry.ACCOUNTS) }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .testTag("settings_account_profile"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(42.dp).clip(CircleShape)
                                .background(Color(0xFFFF453A)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                accountName.firstOrNull()?.uppercase() ?: "E",
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                accountName.ifBlank { stringResource(R.string.app_name) },
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                stringResource(R.string.sec_account_euristic),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            Icons.Rounded.ChevronRight, contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SettingsDivider()
                    SettingsIndexGroup(
                        listOf(
                            SettingsIndexEntry(
                                LucideIcons.Database, R.string.backup_now, "settings_backup_now",
                            ) { exportLauncher.launch("euristic-backup.json") },
                            SettingsIndexEntry(
                                LucideIcons.Database, R.string.restore_from_account, "settings_restore",
                            ) { importLauncher.launch(arrayOf("application/json")) },
                        ),
                    )
                }
            }
            item {
                SettingsIndexGroup(
                    listOf(
                        SettingsIndexEntry(LucideIcons.Play, R.string.sec_playback, "settings_index_playback") { section = "playback" },
                        SettingsIndexEntry(LucideIcons.Music, R.string.sec_lyrics, "settings_index_lyrics") { section = "lyrics" },
                    ),
                )
            }
            item {
                SettingsIndexGroup(
                    listOf(
                        SettingsIndexEntry(LucideIcons.Palette, R.string.sec_appearance, "settings_index_appearance") { section = "appearance" },
                        SettingsIndexEntry(LucideIcons.Sparkles, R.string.sec_island_widget, "settings_index_island") { section = "island" },
                        SettingsIndexEntry(LucideIcons.Gauge, R.string.sec_performance, "settings_index_performance") { section = "performance" },
                    ),
                )
            }
            item {
                SettingsIndexGroup(
                    listOf(
                        SettingsIndexEntry(LucideIcons.Settings, R.string.sec_general, "settings_index_general") { section = "general" },
                        SettingsIndexEntry(LucideIcons.Database, R.string.sec_data_short, "settings_index_data") { section = "data" },
                        SettingsIndexEntry(LucideIcons.Activity, R.string.sec_diagnostics, "settings_index_diagnostics") { section = "diagnostics" },
                    ),
                )
            }
        }

        // ---- Playback ----
        if (section == "playback") {
        item { SettingsSectionTitle(stringResource(R.string.sec_playback), "section_playback") }
        item {
            SettingsRow(
                LucideIcons.SlidersHorizontal, stringResource(R.string.menu_sound),
                stringResource(R.string.eq_system_button), "settings_equalizer",
            ) { onNavigate(SettingsEntry.EQUALIZER) }
        }
        item {
            ChoiceRow(
                title = stringResource(R.string.settings_audio_quality),
                options = listOf(
                    AudioQualityPref.AUTO to R.string.quality_auto,
                    AudioQualityPref.LOW to R.string.quality_low,
                    AudioQualityPref.MEDIUM to R.string.quality_medium,
                    AudioQualityPref.HIGH to R.string.quality_high,
                ),
                selected = settings.audioQuality,
                testTag = "settings_quality",
            ) { value -> vm.updateSettings { it.copy(audioQuality = value) } }
        }
        item {
            ChoiceRow(
                title = stringResource(R.string.settings_data_saver),
                options = listOf(
                    DataSaverMode.AUTO to R.string.data_saver_auto,
                    DataSaverMode.ON to R.string.data_saver_on,
                    DataSaverMode.OFF to R.string.data_saver_off,
                ),
                selected = settings.dataSaver,
                testTag = "settings_data_saver",
            ) { value -> vm.updateSettings { it.copy(dataSaver = value) } }
        }
        item {
            SettingsSwitchRow(
                LucideIcons.Download, stringResource(R.string.settings_download_wifi),
                stringResource(R.string.settings_wifi_only_body),
                checked = settings.downloadWifiOnly && settings.cacheWifiOnly,
                testTag = "switch_wifi_only",
            ) { v -> vm.updateSettings { it.copy(downloadWifiOnly = v, cacheWifiOnly = v) } }
        }
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedRectangle(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.settings_crossfade),
                        style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text(
                        if (settings.crossfadeSeconds == 0) stringResource(R.string.settings_crossfade_off)
                        else stringResource(R.string.settings_crossfade_seconds, settings.crossfadeSeconds),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                EuristicSlider(
                    value = settings.crossfadeSeconds.toFloat(),
                    onValueChange = { v ->
                        vm.updateSettings { it.copy(crossfadeSeconds = v.toInt()) }
                    },
                    valueRange = 0f..12f, steps = 11,
                    modifier = Modifier.testTag("settings_crossfade"),
                )
            }
        }
        item {
            ChoiceRow(
                title = stringResource(R.string.settings_speed),
                options = listOf(0.75f, 1f, 1.25f, 1.5f, 2f).map { speed ->
                    speed to null
                },
                selected = settings.playbackSpeed,
                testTag = "settings_speed",
                labelFor = { speed -> "${speed}×" },
            ) { value ->
                vm.updateSettings { it.copy(playbackSpeed = value) }
                vm.player.setSpeed(value)
            }
        }
        item {
            SettingsSwitchRow(
                LucideIcons.Play, stringResource(R.string.settings_video),
                stringResource(R.string.settings_video_body),
                checked = settings.videoEnabled, testTag = "switch_video",
            ) { v -> vm.updateSettings { it.copy(videoEnabled = v) } }
        }

        }
        // ---- Lyrics ----
        if (section == "lyrics") {
        item { SettingsSectionTitle(stringResource(R.string.sec_lyrics), "section_lyrics") }
        item {
            SettingsRow(
                LucideIcons.Music, stringResource(R.string.settings_lyrics_open),
                stringResource(R.string.settings_lyrics_body), "settings_lyrics",
            ) { onNavigate(SettingsEntry.LYRICS) }
        }
        item {
            SettingsRow(
                LucideIcons.Languages, stringResource(R.string.settings_japanese),
                stringResource(R.string.settings_japanese_body), "settings_japanese",
            ) { onNavigate(SettingsEntry.JAPANESE) }
        }

        }
        // ---- Appearance ----
        if (section == "appearance") {
        item { SettingsSectionTitle(stringResource(R.string.sec_appearance), "section_appearance") }
        item {
            ChoiceRow(
                title = stringResource(R.string.settings_theme),
                options = listOf(
                    "system" to R.string.theme_system,
                    "dark" to R.string.theme_dark,
                    "light" to R.string.theme_light,
                ),
                selected = when (settings.darkTheme) { true -> "dark"; false -> "light"; null -> "system" },
                testTag = "settings_theme",
            ) { value ->
                vm.updateSettings {
                    it.copy(darkTheme = when (value) { "dark" -> true; "light" -> false; else -> null })
                }
            }
        }
        item {
            SettingsSwitchRow(
                LucideIcons.Palette, stringResource(R.string.settings_dynamic_color),
                stringResource(R.string.settings_dynamic_color_body),
                checked = settings.dynamicColor, testTag = "switch_dynamic_color",
            ) { v -> vm.updateSettings { it.copy(dynamicColor = v) } }
        }
        item {
            SettingsRow(
                LucideIcons.Type, stringResource(R.string.settings_font),
                stringResource(R.string.settings_font_body), "settings_font",
            ) { onNavigate(SettingsEntry.FONT) }
        }
        item {
            SettingsRow(
                LucideIcons.Image, stringResource(R.string.settings_artwork),
                stringResource(R.string.settings_artwork_body), "settings_artwork",
            ) { onNavigate(SettingsEntry.ARTWORK) }
        }
        item {
            SettingsSwitchRow(
                LucideIcons.Moon, stringResource(R.string.settings_reduce_motion), "",
                checked = settings.reduceMotion, testTag = "switch_reduce_motion",
            ) { v -> vm.updateSettings { it.copy(reduceMotion = v) } }
        }
        item {
            SettingsSwitchRow(
                LucideIcons.Sparkles, stringResource(R.string.streak_show_home), "",
                checked = settings.showStreak, testTag = "switch_show_streak_settings",
            ) { v -> vm.updateSettings { it.copy(showStreak = v) } }
        }
        item {
            SettingsSwitchRow(
                LucideIcons.Zap, stringResource(R.string.streak_animation), "",
                checked = settings.streakAnimation, testTag = "switch_streak_animation_settings",
            ) { v -> vm.updateSettings { it.copy(streakAnimation = v) } }
        }

        }
        // ---- Dynamic Island & widget ----
        if (section == "island") {
        item { SettingsSectionTitle(stringResource(R.string.sec_island_widget), "section_island") }
        item {
            SettingsSwitchRow(
                LucideIcons.Sparkles, stringResource(R.string.settings_dynamic_island),
                stringResource(R.string.settings_dynamic_island_body),
                checked = settings.dynamicIsland, testTag = "switch_dynamic_island",
            ) { v -> vm.updateSettings { it.copy(dynamicIsland = v) } }
        }
        item {
            SettingsRow(
                LucideIcons.Activity, stringResource(R.string.widget_description),
                stringResource(R.string.settings_widget_body), "settings_widget",
            ) { /* Widget is added from the launcher; row explains where. */ }
        }

        }
        // ---- Performance ----
        if (section == "performance") {
        item { SettingsSectionTitle(stringResource(R.string.sec_performance), "section_performance") }
        item {
            SettingsRow(
                LucideIcons.Gauge, stringResource(R.string.settings_battery),
                stringResource(R.string.settings_battery_body), "settings_battery",
            ) {
                // No special battery-optimization permission: open the
                // system list where the user toggles Euristic.
                val _ = runCatching {
                    context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            }
        }

        }
        // ---- General ----
        if (section == "general") {
        item { SettingsSectionTitle(stringResource(R.string.sec_general), "section_general") }
        item {
            ChoiceRow(
                title = stringResource(R.string.settings_language),
                options = listOf(
                    "" to R.string.language_system,
                    "id" to R.string.language_id,
                    "en" to R.string.language_en,
                    "zh-CN" to R.string.language_zh,
                ),
                selected = settings.languageTag,
                testTag = "settings_language",
            ) { tag ->
                vm.updateSettings { it.copy(languageTag = tag) }
                applyLanguageTag(tag)
            }
        }
        item {
            SettingsRow(
                LucideIcons.QrCode, stringResource(R.string.settings_qr),
                stringResource(R.string.settings_qr_body), "settings_qr",
            ) { onNavigate(SettingsEntry.QR) }
        }

        }
        // ---- Data & cache ----
        if (section == "data") {
        item { SettingsSectionTitle(stringResource(R.string.sec_data), "section_data") }
        item {
            SettingsRow(
                LucideIcons.Database, stringResource(R.string.settings_cache),
                stringResource(R.string.settings_cache_body), "settings_cache",
            ) { onNavigate(SettingsEntry.CACHE) }
        }
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedRectangle(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp)
                    .testTag("settings_backup"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.settings_backup), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.settings_backup_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { exportLauncher.launch("euristic-backup.json") },
                        modifier = Modifier.testTag("backup_export"),
                    ) {
                        Icon(LucideIcons.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.backup_export))
                    }
                    TextButton(
                        onClick = { importLauncher.launch(arrayOf("application/json", "text/plain")) },
                        modifier = Modifier.testTag("backup_import"),
                    ) {
                        Icon(LucideIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.backup_import))
                    }
                }
            }
        }

        }
        // ---- Diagnostics ----
        if (section == "diagnostics") {
        item { SettingsSectionTitle(stringResource(R.string.sec_diagnostics), "section_diagnostics") }
        item {
            val attempts by InnerTube.streamAttempts.collectAsStateWithLifecycle()
            val context = LocalContext.current
            val localeTag = LocalConfiguration.current.locales[0].toLanguageTag()
            var copied by remember { mutableStateOf(false) }
            Column(
                Modifier.fillMaxWidth().clip(RoundedRectangle(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp)
                    .testTag("diagnostics_panel"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.diagnostics_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    stringResource(R.string.diagnostics_locale) + ": " +
                        localeTag +
                        " / " + settings.languageTag.ifBlank { "system" } +
                        " / v" + BuildConfig.VERSION_NAME,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("diagnostics_locale"),
                )
                if (attempts.isEmpty()) {
                    Text(stringResource(R.string.diagnostics_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("diagnostics_empty"))
                } else {
                    attempts.take(20).forEach { attempt ->
                        Text(attempt.toLine(), style = MaterialTheme.typography.bodySmall)
                    }
                }
                Button(
                    onClick = {
                        val text = buildString {
                            appendLine("Euristic " + BuildConfig.VERSION_NAME + " diagnostics")
                            appendLine("locale=" + localeTag +
                                " setting=" + settings.languageTag.ifBlank { "system" })
                            attempts.forEach { appendLine(it.toLine()) }
                        }
                        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(
                            android.content.ClipData.newPlainText("Euristic diagnostics", text),
                        )
                        copied = true
                    },
                    modifier = Modifier.testTag("diagnostics_copy"),
                ) {
                    Text(stringResource(
                        if (copied) R.string.diagnostics_copied else R.string.diagnostics_copy,
                    ))
                }
            }
        }

        }
        // ---- Music sources ----
        if (section == null) {
        item { SettingsSectionTitle(stringResource(R.string.sec_sources), "section_sources") }
        item {
            val ytmName = remember { vm.secureStore.get("ytm_cookie_name").orEmpty() }
            val ytmAvatar = remember { vm.secureStore.get("ytm_cookie_avatar").orEmpty() }
            val spotifyName = remember { vm.secureStore.get("spotify_cookie_name").orEmpty() }
            val spotifyAvatar = remember { vm.secureStore.get("spotify_cookie_avatar").orEmpty() }
            val appleName = remember { vm.secureStore.get("apple_cookie_name").orEmpty() }
            val appleAvatar = remember { vm.secureStore.get("apple_cookie_avatar").orEmpty() }
            Column(
                Modifier.fillMaxWidth().clip(RoundedRectangle(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
            ) {
                SourceRow(
                    title = stringResource(R.string.source_youtube),
                    subtitle = stringResource(R.string.source_youtube_body),
                    testTag = "source_youtube",
                    brandIcon = SimpleIcons.Youtubemusic, brandColor = Color(0xFFFF0000),
                    avatarUrl = ytmAvatar,
                    accountName = ytmName,
                    showConnect = true,
                ) {
                    // Direct to the Google sign-in page, no intermediate screen.
                    if (ytmName.isBlank()) {
                        onConnectService(com.app.euristic.auth.MusicService.YOUTUBE_MUSIC)
                    } else {
                        onNavigate(SettingsEntry.ACCOUNTS)
                    }
                }
                SettingsDivider()
                SourceRow(
                    title = stringResource(R.string.source_spotify),
                    subtitle = stringResource(R.string.source_spotify_subtitle),
                    testTag = "source_spotify",
                    brandIcon = SimpleIcons.Spotify, brandColor = Color(0xFF1DB954),
                    avatarUrl = spotifyAvatar,
                    accountName = spotifyName,
                    showConnect = true,
                ) {
                    if (spotifyName.isBlank()) {
                        onConnectService(com.app.euristic.auth.MusicService.SPOTIFY)
                    } else {
                        onNavigate(SettingsEntry.ACCOUNTS)
                    }
                }
                SettingsDivider()
                SourceRow(
                    title = stringResource(R.string.source_apple),
                    subtitle = stringResource(R.string.source_apple_subtitle),
                    testTag = "source_apple",
                    brandIcon = SimpleIcons.Applemusic, brandColor = Color(0xFFFA243C),
                    avatarUrl = appleAvatar,
                    accountName = appleName,
                    showConnect = true,
                ) {
                    if (appleName.isBlank()) {
                        onConnectService(com.app.euristic.auth.MusicService.APPLE_MUSIC)
                    } else {
                        onNavigate(SettingsEntry.ACCOUNTS)
                    }
                }
            }
        }

        // ---- Info ----
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedRectangle(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
            ) {
                SettingsRow(
                    LucideIcons.Info, stringResource(R.string.settings_about),
                    stringResource(R.string.about_version, BuildConfig.VERSION_NAME), "settings_about",
                ) { onNavigate(SettingsEntry.ABOUT) }
                SettingsRow(
                    LucideIcons.Shield, stringResource(R.string.settings_licenses),
                    "", "settings_licenses",
                ) { onNavigate(SettingsEntry.LICENSES) }
            }
        }
        }
    }
}


private data class SettingsIndexEntry(
    val icon: ImageVector,
    val titleRes: Int,
    val testTag: String,
    val onClick: () -> Unit,
)

/** Grouped settings list card: rows with inset dividers, reference style. */
@Composable
private fun SettingsIndexGroup(entries: List<SettingsIndexEntry>) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedRectangle(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        entries.forEachIndexed { index, entry ->
            if (index > 0) {
                Box(
                    Modifier.fillMaxWidth().padding(start = 64.dp, end = 16.dp)
                        .height(1.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
            }
            Row(
                Modifier.fillMaxWidth().clickable { entry.onClick() }
                    .padding(horizontal = 14.dp, vertical = 13.dp)
                    .testTag(entry.testTag),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SquircleIcon(entry.icon)
                Spacer(Modifier.width(14.dp))
                Text(
                    stringResource(entry.titleRes),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    Icons.Rounded.ChevronRight, contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceRow(
    title: String,
    options: List<Pair<T, Int?>>,
    selected: T,
    testTag: String,
    labelFor: ((T) -> String)? = null,
    onSelect: (T) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedRectangle(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp)
            .testTag(testTag),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (value, labelRes) ->
                FilterChip(
                    selected = value == selected,
                    onClick = { onSelect(value) },
                    label = {
                        Text(
                            when {
                                labelFor != null -> labelFor(value)
                                labelRes != null -> stringResource(labelRes)
                                else -> value.toString()
                            },
                            maxLines = 1, softWrap = false,
                        )
                    },
                    shape = Capsule(),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.onSurface,
                        selectedLabelColor = MaterialTheme.colorScheme.surface,
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    modifier = Modifier.testTag("${testTag}_$value"),
                )
            }
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit, onOpenLicenses: () -> Unit) {
    val context = LocalContext.current
    // Accompanist Drawable Painter renders the adaptive launcher icon.
    val iconDrawable = remember(context) {
        runCatching { ContextCompat.getDrawable(context, R.mipmap.ic_launcher) }.getOrNull()
    }
    Column(
        Modifier.fillMaxSize().padding(24.dp).testTag("about_screen"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("about_back")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
            }
            Text(stringResource(R.string.settings_about), style = MaterialTheme.typography.headlineMedium)
        }
        Spacer(Modifier.height(24.dp))
        if (iconDrawable != null) {
            Image(
                painter = rememberDrawablePainter(drawable = iconDrawable),
                contentDescription = stringResource(R.string.app_name),
                modifier = Modifier.size(112.dp).clip(RoundedRectangle(28.dp)).testTag("about_icon"),
            )
        } else {
            Image(
                painter = painterResource(R.drawable.euristic_icon),
                contentDescription = stringResource(R.string.app_name),
                modifier = Modifier.size(112.dp).clip(RoundedRectangle(28.dp)).testTag("about_icon"),
            )
        }
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displaySmall)
        Text(
            stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.about_body),
            style = MaterialTheme.typography.bodyLarge,
        )
        Button(onClick = onOpenLicenses, modifier = Modifier.testTag("about_licenses")) {
            Text(stringResource(R.string.settings_licenses))
        }
    }
}
