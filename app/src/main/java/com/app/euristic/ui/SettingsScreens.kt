package com.app.euristic.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.BuildConfig
import com.app.euristic.R
import com.app.euristic.data.AppClosedAction
import com.google.accompanist.drawablepainter.rememberDrawablePainter
import com.app.euristic.data.AppOpenAction
import com.app.euristic.data.AudioQualityPref
import com.app.euristic.data.BackupArchive
import com.app.euristic.data.BetweenSongs
import com.app.euristic.data.BluetoothAction
import com.app.euristic.data.LoudnessMode
import com.app.euristic.data.NetworkQuality
import com.app.euristic.data.OtherAppAudio
import com.app.euristic.data.PlaybackPrecision
import com.app.euristic.data.QualityPreset
import com.app.euristic.data.VideoQuality
import com.app.euristic.data.QueueEndAction
import com.app.euristic.data.QueuedSongAction
import com.app.euristic.data.ShuffleOrderMode
import com.app.euristic.data.DataSaverMode
import com.app.euristic.data.DeveloperProfileStore
import com.app.euristic.data.InnerTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.map
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import compose.icons.LucideIcons
import compose.icons.SimpleIcons
import compose.icons.simpleicons.Applemusic
import compose.icons.simpleicons.Github
import compose.icons.simpleicons.Spotify
import compose.icons.simpleicons.Youtubemusic
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import compose.icons.lucideicons.Activity
import compose.icons.lucideicons.Database
import compose.icons.lucideicons.Download
import compose.icons.lucideicons.Gauge
import compose.icons.lucideicons.Heart
import compose.icons.lucideicons.Image
import compose.icons.lucideicons.Info
import compose.icons.lucideicons.Languages
import compose.icons.lucideicons.ListMusic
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
    QR, LISTEN_TOGETHER, AMBIENT, ABOUT, FEEDBACK,
}

/**
 * Apply the in-app language. Resolution lives in
 * [com.app.euristic.util.AppLocale]: no explicit choice defaults to
 * Indonesian (the user's system list starts with English, so the old
 * follow-system default showed English everywhere — verdict
 * 2026-12-28); follow-system only happens for the explicit "system"
 * picker value, resolved from Resources.getSystem(), never
 * Locale.getDefault(). Returns the effective tag; the caller recreates
 * the activity when it differs from the current configuration language.
 */
fun applyLanguageTag(context: android.content.Context, tag: String): String =
    com.app.euristic.util.AppLocale.apply(context, tag)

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
        Modifier.pressStretch().fillMaxWidth()
            .clip(RoundedRectangle(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .pressTap { onClick() }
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
        Icon(CupertinoChevronRightIcon, contentDescription = null,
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
        TonalSwitch(checked, onCheckedChange, testTag = testTag)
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
        Modifier.pressStretch().fillMaxWidth()
            .pressTap { onClick() }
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
                model = com.app.euristic.data.RendererParser.resizeArtwork(avatarUrl, 128),
                contentDescription = accountName.ifBlank { title },
                modifier = Modifier.size(34.dp).clip(CircleShape),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            )
            Spacer(Modifier.width(6.dp))
        }
        if (showConnect && accountName.isBlank()) {
            Surface(
                shape = Capsule(),
                color = Color.White,
                modifier = Modifier.pressStretch()
                    .pressTap(contentDescription = stringResource(R.string.source_connect)) {
                        onClick()
                    },
            ) {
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
                CupertinoChevronRightIcon, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onNavigate: (SettingsEntry) -> Unit,
    onConnectService: (com.app.euristic.auth.MusicService) -> Unit =
        { onNavigate(SettingsEntry.ACCOUNTS) },
    bottomPadding: PaddingValues = PaddingValues(bottom = 24.dp),
    initialSection: String? = null,
    /** KVM screenshot fixture name (settings-playback, -dropdown, …). */
    fixture: String? = null,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val configLanguage = LocalConfiguration.current.locales[0].language
    // v1.1.0 UI parity: settings opens on the grouped index list (like the
    // reference); each row opens its detail section. Null = index.
    var section by rememberSaveable(initialSection) { mutableStateOf(initialSection) }
    // Index and detail keep separate scroll positions across the
    // push/pop transition instead of sharing one list offset.
    val indexListState = androidx.compose.foundation.lazy.rememberLazyListState()
    val sectionListState = androidx.compose.foundation.lazy.rememberLazyListState()
    // KVM fixtures: land on the playback band the screenshot must show.
    // Item map (header=0): 1 quality card, 2 custom quality, 3 note,
    // 4 playing, 5 output (precision dropdown + USB toggle), 6 note,
    // 7 start, 8 stop, 9 speed/download. The list state survives fixture
    // deep links, so EVERY band fixture must scroll: 31d used to inherit
    // 31c's bottom scroll and its auto-opened menu rendered off-screen.
    androidx.compose.runtime.LaunchedEffect(fixture) {
        val target = when (fixture) {
            "settings-playback" -> 0
            "settings-quality" -> 2
            "settings-between" -> 4
            "settings-dropdown", "settings-toggle-on", "settings-toggle-off" -> 5
            "settings-playback-bottom" -> 9
            else -> null
        }
        if (target != null) {
            val _ = runCatching {
                if (fixture == "settings-playback-bottom") {
                    // Align the END of the last item (download quality
                    // etc.) above the navbar, not its top at the fold.
                    sectionListState.scrollToItem(target, Int.MAX_VALUE)
                } else {
                    sectionListState.scrollToItem(target)
                }
            }
        }
    }

    // Backup file work (max-compression ZIP, hash, merge) runs on IO;
    // backupBusy disables the Data buttons meanwhile so taps cannot
    // stack overlapping export/import operations.
    val backupScope = rememberCoroutineScope()
    var backupBusy by remember { mutableStateOf(false) }
    val exportLauncher = rememberLauncherForActivityResult(
        // octet-stream keeps the custom .euristic extension; asking for
        // application/zip makes some SAF providers append ".zip".
        ActivityResultContracts.CreateDocument(BackupArchive.MIME_TYPE),
    ) { uri: Uri? ->
        if (uri != null && !backupBusy) {
            backupBusy = true
            backupScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            // .euristic archive: v3 payload (library +
                            // settings, audit #6) in a max-compression
                            // ZIP with manifest + SHA-256.
                            out.write(vm.library.exportArchive(vm.settings.value))
                        } ?: error("no stream")
                    }.isSuccess
                }
                backupBusy = false
                vm.showMessageRes(if (ok) R.string.backup_done else R.string.backup_failed)
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null && !backupBusy) {
            backupBusy = true
            backupScope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        // Bounded read: a huge picked file is rejected
                        // before it can exhaust memory. Accepts both the
                        // .euristic archive and legacy plain-JSON backups.
                        val bytes = context.contentResolver.openInputStream(uri)
                            ?.use { BackupArchive.readBounded(it) } ?: error("no stream")
                        vm.library.importBackup(bytes, vm.settings.value)
                    }.getOrNull()
                }
                backupBusy = false
                // Persist restored settings (v3+); pre-v3 files carry none
                // and leave current preferences untouched.
                result?.settings?.let { restored ->
                    vm.updateSettings { restored }
                    // A restored language is a deliberate choice even when
                    // it equals the current (possibly stale, non-explicit)
                    // value; blank in an old backup means follow-system.
                    com.app.euristic.util.AppLocale.markExplicitChoice(context)
                    if (restored.languageTag != vm.settings.value.languageTag) {
                        val effective = applyLanguageTag(context, restored.languageTag)
                        if (!com.app.euristic.util.AppLocale.isApplied(
                                listOf(configLanguage), effective,
                            )
                        ) {
                            (context as? android.app.Activity)?.recreate()
                        }
                    }
                }
                vm.showMessageRes(
                    if (result?.ok == true) {
                        R.string.backup_restored
                    } else {
                        R.string.backup_failed
                    },
                )
            }
        }
    }

    // Sub-section push/pop (verdict 18:52): animated like every detail
    // screen; system/predictive back returns to the index first instead
    // of leaving Settings entirely.
    AnimatedDetailNav(
        targetState = section,
        depth = { if (it == null) 0 else 1 },
        forward = section != null,
        modifier = Modifier.fillMaxSize(),
        predictiveBackEnabled = section != null,
        onPredictiveBack = { section = null },
        label = "settingsSectionNav",
    ) { shownSection ->
    LazyColumn(
        state = if (shownSection == null) indexListState else sectionListState,
        modifier = Modifier.fillMaxSize().testTag("settings_screen"),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp, top = 12.dp,
            bottom = bottomPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Box(Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Box(
                    Modifier.pressStretch().size(44.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .pressTap { if (shownSection != null) section = null else onBack() }
                        .testTag("settings_back"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(CupertinoBackIcon,
                        contentDescription = stringResource(R.string.back),
                        modifier = Modifier.size(22.dp))
                }
                Text(
                    when (shownSection) {
                        "playback" -> stringResource(R.string.sec_playback)
                        "lyrics" -> stringResource(R.string.sec_lyrics)
                        "appearance" -> stringResource(R.string.sec_appearance)
                        "island" -> stringResource(R.string.sec_island_widget)
                        "notifications" -> stringResource(R.string.sec_notifications)
                        "performance" -> stringResource(R.string.sec_performance)
                        "general" -> stringResource(R.string.sec_general)
                        "data" -> stringResource(R.string.sec_data_short)
                        "diagnostics" -> stringResource(R.string.sec_diagnostics)
                        else -> stringResource(R.string.settings_title)
                    },
                    style = if (shownSection == null) {
                        MaterialTheme.typography.displayMedium
                    } else {
                        MaterialTheme.typography.titleMedium
                    },
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    modifier = if (shownSection == null) {
                        Modifier.align(Alignment.CenterStart).padding(start = 56.dp)
                    } else {
                        Modifier.align(Alignment.Center)
                    },
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
        if (shownSection == null) {
            item {
                var settingsQuery by rememberSaveable { mutableStateOf("") }
                // Real search over sections AND their rows: tapping a
                // result opens the owning section.
                val sectionNames = listOf(
                    "playback" to stringResource(R.string.sec_playback),
                    "playback" to stringResource(R.string.pb_quality),
                    "playback" to stringResource(R.string.pb_between),
                    "playback" to stringResource(R.string.pb_shuffle_order),
                    "playback" to stringResource(R.string.pb_loudness),
                    "playback" to stringResource(R.string.pb_precision),
                    "playback" to stringResource(R.string.pb_usb_dac),
                    "playback" to stringResource(R.string.pb_sleep_timer),
                    "playback" to stringResource(R.string.pb_sound_shape),
                    "lyrics" to stringResource(R.string.sec_lyrics),
                    "appearance" to stringResource(R.string.sec_appearance),
                    "appearance" to stringResource(R.string.settings_app_icon),
                    "appearance" to stringResource(R.string.streak_show_home),
                    "appearance" to stringResource(R.string.streak_animation),
                    "island" to stringResource(R.string.sec_island_widget),
                    "performance" to stringResource(R.string.sec_performance),
                    "notifications" to stringResource(R.string.sec_notifications),
                    "notifications" to stringResource(R.string.settings_release_notif),
                    "general" to stringResource(R.string.sec_general),
                    "general" to stringResource(R.string.settings_language),
                    "data" to stringResource(R.string.sec_data_short),
                    "data" to stringResource(R.string.settings_backup),
                    "diagnostics" to stringResource(R.string.sec_diagnostics),
                )
                Column {
                    androidx.compose.material3.OutlinedTextField(
                        value = settingsQuery,
                        onValueChange = { settingsQuery = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .testTag("settings_search"),
                        placeholder = {
                            Text(
                                stringResource(R.string.settings_search_hint),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style
                                    .TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = {
                            Icon(CupertinoSearchIcon, contentDescription = null,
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
                        val results = sectionNames.filter {
                            it.second.contains(settingsQuery, ignoreCase = true)
                        }
                        if (results.isEmpty()) {
                            Text(
                                stringResource(R.string.settings_no_results),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(8.dp)
                                    .testTag("settings_search_empty"),
                            )
                        }
                        results
                            .forEach { (key, label) ->
                                Row(
                                    Modifier.pressStretch().fillMaxWidth().pressTap { section = key }
                                        .padding(horizontal = 8.dp, vertical = 12.dp)
                                        .testTag("settings_search_${key}_$label"),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(label, Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyLarge)
                                    Icon(CupertinoChevronRightIcon, contentDescription = null,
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
                        Modifier.pressStretch().fillMaxWidth().pressTap { onNavigate(SettingsEntry.ACCOUNTS) }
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
                            CupertinoChevronRightIcon, contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SettingsDivider()
                    SettingsIndexGroup(
                        listOf(
                            SettingsIndexEntry(
                                LucideIcons.Database, R.string.backup_now, "settings_backup_now",
                            ) { exportLauncher.launch(BackupArchive.FILE_NAME) },
                            SettingsIndexEntry(
                                LucideIcons.Database, R.string.restore_from_account, "settings_restore",
                            ) { importLauncher.launch(arrayOf("*/*")) },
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
                        SettingsIndexEntry(Icons.Rounded.Notifications, R.string.sec_notifications, "settings_index_notifications") { section = "notifications" },
                        SettingsIndexEntry(LucideIcons.Settings, R.string.sec_general, "settings_index_general") { section = "general" },
                        SettingsIndexEntry(LucideIcons.Database, R.string.sec_data_short, "settings_index_data") { section = "data" },
                        SettingsIndexEntry(LucideIcons.Activity, R.string.sec_diagnostics, "settings_index_diagnostics") { section = "diagnostics" },
                    ),
                )
            }
        }

        // ---- Playback (referensi video Pengaturan Pemutaran 2026-12-28) ----
        if (shownSection == "playback") {
        item {
            // Kualitas card: preset tiles with signal bars + summary.
            val presets = listOf(
                QualityPreset.OTOMATIS to R.string.pb_quality_auto,
                QualityPreset.HEMAT to R.string.quality_hemat,
                QualityPreset.SEIMBANG to R.string.quality_seimbang,
                QualityPreset.JERNIH to R.string.quality_jernih,
                QualityPreset.HI_FI to R.string.quality_hifi,
            )
            val summaryRes = when (settings.qualityPreset) {
                QualityPreset.OTOMATIS -> R.string.pb_quality_auto_body
                QualityPreset.HEMAT -> R.string.pb_quality_hemat_body
                QualityPreset.SEIMBANG -> R.string.pb_quality_seimbang_body
                QualityPreset.JERNIH -> R.string.pb_quality_jernih_body
                QualityPreset.HI_FI -> R.string.pb_quality_hifi_body
                QualityPreset.KUSTOM -> R.string.pb_quality_custom_body
            }
            Column(
                Modifier.fillMaxWidth().clip(RoundedRectangle(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(16.dp).testTag("settings_quality_card"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.pb_quality),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        stringResource(
                            presets.firstOrNull { it.first == settings.qualityPreset }?.second
                                ?: R.string.pb_quality_custom,
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    presets.forEachIndexed { index, (preset, labelRes) ->
                        val active = settings.qualityPreset == preset
                        Column(
                            Modifier.weight(1f).pressStretch()
                                .clip(RoundedRectangle(16.dp))
                                .background(
                                    if (active) {
                                        MaterialTheme.colorScheme.surfaceBright
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                )
                                .then(
                                    if (active) {
                                        Modifier.border(
                                            1.5.dp,
                                            MaterialTheme.colorScheme.onSurface,
                                            RoundedRectangle(16.dp),
                                        )
                                    } else {
                                        Modifier
                                    },
                                )
                                .pressTap {
                                    vm.updateSettings { it.copy(qualityPreset = preset) }
                                }
                                .padding(vertical = 12.dp)
                                .testTag("settings_quality_preset_$preset"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            QualityBars(level = index, active = active)
                            // 5 tiles on a phone: labelLarge 1-line clipped
                            // "Automatic"/"Data saver" (API29 screenshot).
                            // 11sp + up to 2 centered lines in a fixed-height
                            // slot keeps every tile the same height.
                            Box(
                                Modifier.height(28.dp).padding(horizontal = 2.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    stringResource(labelRes),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = 11.sp,
                                        lineHeight = 13.sp,
                                    ),
                                    fontWeight = if (active) {
                                        androidx.compose.ui.text.font.FontWeight.Bold
                                    } else {
                                        androidx.compose.ui.text.font.FontWeight.Normal
                                    },
                                    maxLines = 2,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
                Text(
                    stringResource(summaryRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            val netOptions = listOf(
                TonalOption(
                    NetworkQuality.OTOMATIS,
                    stringResource(R.string.pb_net_auto),
                    stringResource(R.string.pb_net_auto_body),
                ),
                TonalOption(
                    NetworkQuality.HEMAT_DATA,
                    stringResource(R.string.pb_net_hemat),
                    stringResource(R.string.pb_net_hemat_body),
                ),
                TonalOption(
                    NetworkQuality.SEDANG,
                    stringResource(R.string.pb_net_sedang),
                    stringResource(R.string.pb_net_sedang_body),
                ),
                TonalOption(
                    NetworkQuality.TINGGI,
                    stringResource(R.string.pb_net_tinggi),
                    stringResource(R.string.pb_net_tinggi_body),
                ),
                TonalOption(
                    NetworkQuality.HI_FI_256,
                    stringResource(R.string.pb_net_hifi256),
                    stringResource(R.string.pb_net_hifi256_body),
                ),
                TonalOption(
                    NetworkQuality.HI_FI_320,
                    stringResource(R.string.pb_net_hifi320),
                    stringResource(R.string.pb_net_hifi320_body),
                ),
            )
            PlaybackGroup(stringResource(R.string.pb_quality_custom), "section_quality_custom") {
                PlaybackValueRow(
                    LucideIcons.SlidersHorizontal,
                    stringResource(R.string.pb_quality_custom),
                    value = "",
                    testTag = "settings_quality_custom",
                ) {
                    vm.updateSettings { it.copy(qualityPreset = QualityPreset.KUSTOM) }
                }
                SettingsDivider()
                TonalDropdownRow(
                    icon = Icons.Rounded.Wifi,
                    title = stringResource(R.string.pb_on_wifi),
                    options = netOptions,
                    selected = settings.wifiQuality,
                    testTag = "settings_quality_wifi",
                    autoOpen = fixture == "settings-quality",
                ) { value ->
                    vm.updateSettings {
                        it.copy(wifiQuality = value, qualityPreset = QualityPreset.KUSTOM)
                    }
                }
                SettingsDivider()
                TonalDropdownRow(
                    icon = Icons.Rounded.Smartphone,
                    title = stringResource(R.string.pb_on_cellular),
                    options = netOptions,
                    selected = settings.cellularQuality,
                    testTag = "settings_quality_cellular",
                ) { value ->
                    vm.updateSettings {
                        it.copy(
                            cellularQuality = value,
                            qualityPreset = QualityPreset.KUSTOM,
                        )
                    }
                }
            }
        }
        item {
            Text(
                stringResource(R.string.pb_quality_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
                    .testTag("settings_quality_note"),
            )
        }
        item {
            var betweenSheet by rememberSaveable {
                mutableStateOf(fixture == "settings-between")
            }
            PlaybackGroup(stringResource(R.string.pb_section_playing), "section_playing") {
                PlaybackValueRow(
                    Icons.Rounded.GraphicEq,
                    stringResource(R.string.pb_between),
                    value = stringResource(
                        when (settings.betweenSongs) {
                            BetweenSongs.INSTANT -> R.string.pb_between_instant
                            BetweenSongs.TIGHT -> R.string.pb_between_tight
                            BetweenSongs.BLEND -> R.string.pb_between_blend
                        },
                    ),
                    testTag = "settings_between",
                ) { betweenSheet = true }
                SettingsDivider()
                TonalDropdownRow(
                    icon = LucideIcons.ListMusic,
                    title = stringResource(R.string.pb_queued),
                    options = listOf(
                        TonalOption(
                            QueuedSongAction.MOVE,
                            stringResource(R.string.pb_queued_move),
                            stringResource(R.string.pb_queued_move_body),
                        ),
                        TonalOption(
                            QueuedSongAction.ADD_AGAIN,
                            stringResource(R.string.pb_queued_add),
                            stringResource(R.string.pb_queued_add_body),
                        ),
                    ),
                    selected = settings.queuedSongAction,
                    testTag = "settings_queued",
                ) { value -> vm.updateSettings { it.copy(queuedSongAction = value) } }
                SettingsDivider()
                TonalDropdownRow(
                    icon = Icons.Rounded.Shuffle,
                    title = stringResource(R.string.pb_shuffle_order),
                    options = listOf(
                        TonalOption(
                            ShuffleOrderMode.SMART,
                            stringResource(R.string.pb_shuffle_smart),
                            stringResource(R.string.pb_shuffle_smart_body),
                        ),
                        TonalOption(
                            ShuffleOrderMode.PLAIN,
                            stringResource(R.string.pb_shuffle_plain),
                            stringResource(R.string.pb_shuffle_plain_body),
                        ),
                    ),
                    selected = settings.shuffleOrderMode,
                    testTag = "settings_shuffle_order",
                ) { value -> vm.updateSettings { it.copy(shuffleOrderMode = value) } }
            }
            if (betweenSheet) {
                TonalChoiceSheet(
                    title = stringResource(R.string.pb_between),
                    options = listOf(
                        TonalOption(
                            BetweenSongs.INSTANT,
                            stringResource(R.string.pb_between_instant),
                            stringResource(R.string.pb_between_instant_body),
                        ),
                        TonalOption(
                            BetweenSongs.TIGHT,
                            stringResource(R.string.pb_between_tight),
                            stringResource(R.string.pb_between_tight_body),
                        ),
                        TonalOption(
                            BetweenSongs.BLEND,
                            stringResource(R.string.pb_between_blend),
                            stringResource(R.string.pb_between_blend_body),
                        ),
                    ),
                    selected = settings.betweenSongs,
                    testTag = "between_sheet",
                    onDismiss = { betweenSheet = false },
                    onSelect = { value ->
                        vm.updateSettings {
                            it.copy(
                                betweenSongs = value,
                                crossfadeSeconds = if (
                                    value == BetweenSongs.BLEND &&
                                    it.crossfadeSeconds == 0
                                ) {
                                    4
                                } else {
                                    it.crossfadeSeconds
                                },
                            )
                        }
                    },
                ) {
                    if (settings.betweenSongs == BetweenSongs.BLEND) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.pb_blend_seconds),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                stringResource(
                                    R.string.settings_crossfade_seconds,
                                    settings.crossfadeSeconds.coerceIn(1, 12),
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        EuristicSlider(
                            value = settings.crossfadeSeconds.coerceIn(1, 12).toFloat(),
                            onValueChange = { v ->
                                vm.updateSettings {
                                    it.copy(crossfadeSeconds = v.toInt().coerceIn(1, 12))
                                }
                            },
                            valueRange = 1f..12f, steps = 10,
                            modifier = Modifier.testTag("settings_blend_seconds"),
                        )
                    }
                }
            }
        }
        item {
            // Projection: whole-state collection recomposed this section
            // on every 500ms position tick while playing.
            val playerState by remember(vm) {
                vm.playerState.map { it.outputRouteLabel to it.streamQualityLabel }
                    .distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = "" to "")
            val context = LocalContext.current
            val outputLabel = outputDeviceLabel(
                context,
                routeKey = playerState.first,
            )
            val formatLine = playerState.second.ifBlank {
                stringResource(R.string.pb_no_song_format)
            }
            val precisionLine = stringResource(
                if (settings.playbackPrecision == PlaybackPrecision.FLOAT32) {
                    R.string.pb_precision_float
                } else {
                    R.string.pb_precision_16
                },
            )
            PlaybackGroup(stringResource(R.string.pb_section_output), "section_output") {
                PlaybackValueRow(
                    Icons.Rounded.Speaker,
                    stringResource(R.string.pb_now_via),
                    value = "",
                    body = "$precisionLine · $formatLine\n$outputLabel",
                    testTag = "settings_now_via",
                ) { onNavigate(SettingsEntry.EQUALIZER) }
                SettingsDivider()
                PlaybackValueRow(
                    LucideIcons.SlidersHorizontal, stringResource(R.string.pb_sound_shape),
                    value = "", testTag = "settings_equalizer",
                ) { onNavigate(SettingsEntry.EQUALIZER) }
                SettingsDivider()
                TonalDropdownRow(
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    title = stringResource(R.string.pb_loudness),
                    options = listOf(
                        TonalOption(
                            LoudnessMode.ORIGINAL,
                            stringResource(R.string.pb_loudness_original),
                            stringResource(R.string.pb_loudness_original_body),
                        ),
                        TonalOption(
                            LoudnessMode.STANDARD,
                            stringResource(R.string.pb_loudness_standard),
                            stringResource(R.string.pb_loudness_body),
                        ),
                        TonalOption(
                            LoudnessMode.QUIET,
                            stringResource(R.string.pb_loudness_quiet),
                            stringResource(R.string.pb_loudness_body),
                        ),
                        TonalOption(
                            LoudnessMode.NIGHT,
                            stringResource(R.string.pb_loudness_night),
                            stringResource(R.string.pb_loudness_body),
                        ),
                    ),
                    selected = settings.loudnessMode,
                    testTag = "settings_loudness",
                ) { value -> vm.updateSettings { it.copy(loudnessMode = value) } }
                SettingsDivider()
                TonalDropdownRow(
                    icon = Icons.Rounded.GraphicEq,
                    title = stringResource(R.string.pb_precision),
                    options = listOf(
                        TonalOption(
                            PlaybackPrecision.BIT16,
                            stringResource(R.string.pb_precision_16),
                            stringResource(R.string.pb_precision_16_body),
                        ),
                        TonalOption(
                            PlaybackPrecision.FLOAT32,
                            stringResource(R.string.pb_precision_float),
                            stringResource(R.string.pb_precision_float_body),
                        ),
                    ),
                    selected = settings.playbackPrecision,
                    testTag = "settings_precision",
                    autoOpen = fixture == "settings-dropdown",
                ) { value -> vm.updateSettings { it.copy(playbackPrecision = value) } }
                SettingsDivider()
                PlaybackSwitchRow(
                    icon = Icons.Rounded.Usb,
                    title = stringResource(R.string.pb_usb_dac),
                    body = stringResource(R.string.pb_usb_dac_body),
                    checked = settings.preferUsbDac,
                    testTag = "switch_usb_dac",
                ) { v -> vm.updateSettings { it.copy(preferUsbDac = v) } }
            }
        }
        item {
            Text(
                stringResource(R.string.pb_precision_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
                    .testTag("settings_precision_note"),
            )
        }
        item {
            PlaybackGroup(stringResource(R.string.pb_section_start), "section_start") {
                TonalDropdownRow(
                    icon = Icons.Rounded.Schedule,
                    title = stringResource(R.string.pb_app_open),
                    options = listOf(
                        TonalOption(
                            AppOpenAction.RESUME_QUEUE,
                            stringResource(R.string.pb_app_open_resume),
                        ),
                        TonalOption(
                            AppOpenAction.WAIT,
                            stringResource(R.string.pb_app_open_wait),
                        ),
                    ),
                    selected = settings.appOpenAction,
                    testTag = "settings_app_open",
                ) { value -> vm.updateSettings { it.copy(appOpenAction = value) } }
                SettingsDivider()
                TonalDropdownRow(
                    icon = Icons.Rounded.Bluetooth,
                    title = stringResource(R.string.pb_bluetooth),
                    options = listOf(
                        TonalOption(
                            BluetoothAction.WAIT,
                            stringResource(R.string.pb_app_open_wait),
                        ),
                        TonalOption(
                            BluetoothAction.PLAY,
                            stringResource(R.string.pb_bluetooth_play),
                        ),
                    ),
                    selected = settings.bluetoothAction,
                    testTag = "settings_bluetooth",
                ) { value -> vm.updateSettings { it.copy(bluetoothAction = value) } }
            }
        }
        item {
            val sleepEndMs by remember(vm) {
                vm.playerState.map { it.sleepTimerEndMs }.distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = null)
            val sleepMinutes = sleepEndMs?.let { end ->
                ((end - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(1)
            }
            PlaybackGroup(stringResource(R.string.pb_section_stop), "section_stop") {
                TonalDropdownRow(
                    icon = Icons.Rounded.Layers,
                    title = stringResource(R.string.pb_queue_end),
                    options = listOf(
                        TonalOption(
                            QueueEndAction.SIMILAR,
                            stringResource(R.string.pb_queue_end_similar),
                        ),
                        TonalOption(
                            QueueEndAction.STOP,
                            stringResource(R.string.pb_queue_end_stop),
                        ),
                    ),
                    selected = settings.queueEndAction,
                    testTag = "settings_queue_end",
                ) { value -> vm.updateSettings { it.copy(queueEndAction = value) } }
                SettingsDivider()
                TonalDropdownRow(
                    icon = Icons.Rounded.Pause,
                    title = stringResource(R.string.pb_other_app),
                    options = listOf(
                        TonalOption(
                            OtherAppAudio.KEEP_PLAYING,
                            stringResource(R.string.pb_keep_playing),
                        ),
                        TonalOption(
                            OtherAppAudio.PAUSE,
                            stringResource(R.string.pb_pause),
                        ),
                    ),
                    selected = settings.otherAppAudio,
                    testTag = "settings_other_app",
                ) { value -> vm.updateSettings { it.copy(otherAppAudio = value) } }
                SettingsDivider()
                TonalDropdownRow(
                    icon = Icons.Rounded.Close,
                    title = stringResource(R.string.pb_app_closed),
                    options = listOf(
                        TonalOption(
                            AppClosedAction.KEEP_PLAYING,
                            stringResource(R.string.pb_keep_playing),
                        ),
                        TonalOption(
                            AppClosedAction.STOP,
                            stringResource(R.string.pb_stop_music),
                        ),
                    ),
                    selected = settings.appClosedAction,
                    testTag = "settings_app_closed",
                ) { value -> vm.updateSettings { it.copy(appClosedAction = value) } }
                SettingsDivider()
                TonalDropdownRow(
                    icon = LucideIcons.Moon,
                    title = stringResource(R.string.pb_sleep_timer),
                    options = listOf(0, 15, 30, 45, 60).map { minutes ->
                        TonalOption(
                            minutes,
                            if (minutes == 0) {
                                stringResource(R.string.pb_sleep_off)
                            } else {
                                pluralStringResource(R.plurals.pb_sleep_minutes, minutes, minutes)
                            },
                        )
                    },
                    selected = sleepMinutes ?: 0,
                    testTag = "settings_sleep_timer",
                ) { minutes -> vm.setSleepTimer(minutes) }
            }
        }
        item {
            // Kecepatan + video + unduhan: existing real controls, kept
            // below the reference groups.
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ChoiceRow(
                    title = stringResource(R.string.pb_speed),
                    options = listOf(0.75f, 1f, 1.25f, 1.5f, 2f).map { it to null },
                    selected = settings.playbackSpeed,
                    testTag = "settings_speed",
                    labelFor = { speed -> "${speed}×" },
                ) { value ->
                    vm.updateSettings { it.copy(playbackSpeed = value) }
                    vm.player.setSpeed(value)
                }
                val tierLabels = audioQualityTierLabels()
                ChoiceRow(
                    title = stringResource(R.string.pb_download_quality),
                    options = AudioQualityPref.entries.map { it to null },
                    selected = settings.downloadQuality,
                    testTag = "settings_download_quality",
                    labelFor = { tierLabels.getValue(it) },
                ) { value -> vm.updateSettings { it.copy(downloadQuality = value) } }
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
                SettingsSwitchRow(
                    LucideIcons.Download, stringResource(R.string.settings_download_wifi),
                    stringResource(R.string.settings_wifi_only_body),
                    checked = settings.downloadWifiOnly && settings.cacheWifiOnly,
                    testTag = "switch_wifi_only",
                ) { v ->
                    vm.updateSettings { it.copy(downloadWifiOnly = v, cacheWifiOnly = v) }
                }
                SettingsSwitchRow(
                    LucideIcons.Play, stringResource(R.string.settings_video),
                    stringResource(R.string.settings_video_body),
                    checked = settings.videoEnabled, testTag = "switch_video",
                ) { v -> vm.updateSettings { it.copy(videoEnabled = v) } }
                // Same persisted choice as the Now Playing card chip.
                // OTOMATIS (default) is real ABR: rendition follows
                // bandwidth/buffer, capped on metered networks.
                val videoAutoLabel = stringResource(R.string.pb_quality_auto)
                ChoiceRow(
                    title = stringResource(R.string.settings_video_quality),
                    options = VideoQuality.entries.map { it to null },
                    selected = settings.videoQuality,
                    testTag = "settings_video_quality",
                    labelFor = { quality ->
                        if (quality.isAuto) videoAutoLabel else quality.label
                    },
                ) { value -> vm.updateSettings { it.copy(videoQuality = value) } }
            }
        }

        }
        // ---- Lyrics ----
        if (shownSection == "lyrics") {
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
        if (shownSection == "appearance") {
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
            // Streak di Beranda: toggle yang sama dengan menu tekan-lama
            // kartu streak (showStreak), ditaruh di atas pemilih ikon
            // supaya gampang ditemukan lagi setelah dimatikan dari
            // Beranda. Data streak tidak disentuh saat dimatikan.
            SettingsSwitchRow(
                LucideIcons.Sparkles, stringResource(R.string.streak_show_home),
                stringResource(R.string.streak_show_home_body),
                checked = settings.showStreak, testTag = "switch_show_streak_settings",
            ) { v -> vm.updateSettings { it.copy(showStreak = v) } }
        }
        item {
            SettingsSwitchRow(
                LucideIcons.Zap, stringResource(R.string.streak_animation), "",
                checked = settings.streakAnimation, testTag = "switch_streak_animation_settings",
            ) { v -> vm.updateSettings { it.copy(streakAnimation = v) } }
        }
        item {
            // Ganti-ganti icon aplikasi (SVG user logo-e-01..08):
            // preview semua varian + bawaan, tap langsung mengganti
            // launcher icon via activity-alias (util/AppIcon).
            var selectedIconId by remember(settings.appIconId) {
                mutableStateOf(
                    com.app.euristic.util.AppIcon.currentId(context)
                        ?: settings.appIconId,
                )
            }
            Column(
                Modifier.fillMaxWidth().clip(RoundedRectangle(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(16.dp).testTag("settings_app_icon_card"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column {
                    Text(
                        stringResource(R.string.settings_app_icon),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.settings_app_icon_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                com.app.euristic.util.AppIcon.VARIANTS.chunked(3).forEach { rowVariants ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        rowVariants.forEach { variant ->
                            val selected = variant.id == selectedIconId
                            Column(
                                Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(1f)
                                        .testTag("settings_app_icon_${variant.id}")
                                        .clip(RoundedRectangle(22.dp))
                                        .background(
                                            Color.Black,
                                        )
                                        .then(
                                            if (selected) {
                                                Modifier.border(
                                                    2.dp,
                                                    MaterialTheme.colorScheme.primary,
                                                    RoundedRectangle(22.dp),
                                                )
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .pressTap {
                                            val applied =
                                                com.app.euristic.util.AppIcon.apply(
                                                    context, variant.id,
                                                )
                                            if (applied != null) {
                                                selectedIconId = applied
                                                vm.updateSettings {
                                                    it.copy(appIconId = applied)
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Image(
                                        painter = painterResource(variant.previewRes),
                                        contentDescription = null,
                                        // No extra padding: the vector
                                        // already sits in the adaptive
                                        // safe zone, so the preview
                                        // matches the launcher size.
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    if (selected) {
                                        Box(
                                            Modifier.align(Alignment.TopEnd)
                                                .padding(6.dp).size(20.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    MaterialTheme.colorScheme.primary,
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                CupertinoCheckIcon,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(13.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    if (variant.number == 0) {
                                        stringResource(R.string.app_icon_default)
                                    } else {
                                        stringResource(
                                            R.string.app_icon_variant,
                                            variant.number,
                                        )
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                Text(
                    stringResource(R.string.settings_app_icon_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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
            // Tema musiman: Otomatis mengikuti tanggal (jam tersinkron
            // server), Mati mematikan dekorasi sekaligus pratinjau.
            ChoiceRow(
                title = stringResource(R.string.seasonal_theme),
                options = listOf(
                    "auto" to R.string.seasonal_auto,
                    "off" to R.string.seasonal_off,
                ),
                selected = settings.seasonalMode,
                testTag = "settings_seasonal_mode",
            ) { value ->
                vm.updateSettings {
                    if (value == "off") {
                        it.copy(seasonalMode = "off", seasonalPreview = "")
                    } else {
                        it.copy(seasonalMode = "auto")
                    }
                }
            }
        }
        item {
            // Pratinjau manual: ketuk tema = langsung tampil (mode
            // dipaksa Otomatis), ketuk lagi / Otomatis = kembali
            // mengikuti tanggal.
            Column(
                Modifier.fillMaxWidth().clip(RoundedRectangle(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(16.dp).testTag("settings_seasonal_preview"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column {
                    Text(
                        stringResource(R.string.seasonal_preview),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.seasonal_preview_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = settings.seasonalPreview.isBlank(),
                        onClick = {
                            vm.updateSettings {
                                it.copy(
                                    seasonalMode = "auto",
                                    seasonalPreview = "",
                                )
                            }
                        },
                        label = {
                            Text(
                                stringResource(R.string.seasonal_auto),
                                maxLines = 1, softWrap = false,
                            )
                        },
                        shape = Capsule(),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor =
                                MaterialTheme.colorScheme.onSurface,
                            selectedLabelColor =
                                MaterialTheme.colorScheme.surface,
                            labelColor =
                                MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        modifier = Modifier.pressStretch()
                            .testTag("settings_seasonal_preview_AUTO"),
                    )
                    SeasonalTheme.entries
                        .filter { it != SeasonalTheme.NONE }
                        .forEach { theme ->
                            val selected =
                                settings.seasonalPreview == theme.name
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    vm.updateSettings {
                                        it.copy(
                                            seasonalMode = "auto",
                                            seasonalPreview =
                                                if (selected) "" else theme.name,
                                        )
                                    }
                                },
                                label = {
                                    Text(
                                        stringResource(
                                            seasonalThemeLabelRes(theme),
                                        ),
                                        maxLines = 1, softWrap = false,
                                    )
                                },
                                shape = Capsule(),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor =
                                        MaterialTheme.colorScheme.onSurface,
                                    selectedLabelColor =
                                        MaterialTheme.colorScheme.surface,
                                    labelColor = MaterialTheme
                                        .colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.pressStretch().testTag(
                                    "settings_seasonal_preview_${theme.name}",
                                ),
                            )
                        }
                }
            }
        }

        }
        // ---- Dynamic Island & widget ----
        if (shownSection == "island") {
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
        if (shownSection == "performance") {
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
        // ---- Notifications (new releases from followed artists) ----
        if (shownSection == "notifications") {
        item {
            val followedArtists by vm.followedArtists.collectAsStateWithLifecycle()
            var permissionGranted by remember {
                mutableStateOf(
                    Build.VERSION.SDK_INT < 33 ||
                        ContextCompat.checkSelfPermission(
                            context, Manifest.permission.POST_NOTIFICATIONS,
                        ) == PackageManager.PERMISSION_GRANTED,
                )
            }
            var permissionDeniedOnce by remember { mutableStateOf(false) }
            val permissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission(),
            ) { granted ->
                permissionGranted = granted
                if (!granted) permissionDeniedOnce = true
            }
            fun requestNotificationPermission() {
                if (Build.VERSION.SDK_INT < 33 || permissionGranted) return
                if (permissionDeniedOnce) {
                    // System will not show the dialog again; send the
                    // user to the app notification settings instead.
                    val _ = runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    }
                } else {
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSwitchRow(
                    Icons.Rounded.Notifications,
                    stringResource(R.string.settings_release_notif),
                    stringResource(R.string.settings_release_notif_body),
                    checked = settings.releaseNotifications,
                    testTag = "switch_release_notifications",
                ) { enabled ->
                    vm.setReleaseNotifications(enabled)
                    // Ask at the opt-in moment, not at app open.
                    if (enabled) requestNotificationPermission()
                }
                Text(
                    if (followedArtists.isEmpty()) {
                        stringResource(R.string.settings_release_notif_none)
                    } else {
                        pluralStringResource(
                            R.plurals.settings_release_notif_following,
                            followedArtists.size, followedArtists.size,
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                        .testTag("settings_release_notif_following"),
                )
                if (!permissionGranted) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedRectangle(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(16.dp)
                            .testTag("settings_release_notif_permission"),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            stringResource(R.string.settings_release_notif_permission),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = { requestNotificationPermission() },
                            modifier = Modifier.pressStretch()
                                .testTag("settings_release_notif_allow"),
                        ) {
                            Text(stringResource(R.string.settings_release_notif_allow))
                        }
                    }
                }
            }
        }

        }
        // ---- General ----
        if (shownSection == "general") {
        item {
            ChoiceRow(
                title = stringResource(R.string.settings_language),
                // Indonesian first: it is the default until the user
                // explicitly picks something else. Follow-system is an
                // explicit option, never the silent default (the user's
                // system list starts with English — verdict 2026-12-28).
                options = listOf(
                    "id" to R.string.language_id_default,
                    com.app.euristic.util.AppLocale.SYSTEM_TAG to
                        R.string.language_system,
                    "en" to R.string.language_en,
                    "zh-CN" to R.string.language_zh,
                ),
                // Show what is actually in force: a stale/non-explicit
                // stored tag displays as the Indonesian default.
                selected = com.app.euristic.util.AppLocale.resolvedSettingTag(
                    settings.languageTag,
                    com.app.euristic.util.AppLocale.isExplicitChoice(context),
                ),
                testTag = "settings_language",
            ) { tag ->
                // Deliberate pick: exempt from the stale-default
                // migration in AppLocale (old builds persisted "en").
                com.app.euristic.util.AppLocale.markExplicitChoice(context)
                vm.updateSettings { it.copy(languageTag = tag) }
                val effective = applyLanguageTag(context, tag)
                // ComponentActivity does not pick up per-app locales by
                // itself on every API level; recreate so resources (via
                // attachBaseContext wrap) switch immediately.
                val current = configLanguage
                if (!com.app.euristic.util.AppLocale.isApplied(
                        listOf(current), effective,
                    )
                ) {
                    (context as? android.app.Activity)?.recreate()
                }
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
        if (shownSection == "data") {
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
                // Equal-weight halves: the buttons share the card width
                // instead of sizing to their labels, so they never
                // overlap, wrap or stack on narrow screens / large fonts.
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = { exportLauncher.launch(BackupArchive.FILE_NAME) },
                        enabled = !backupBusy,
                        modifier = Modifier.weight(1f).pressStretch()
                            .testTag("backup_export"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Icon(LucideIcons.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.backup_export),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(
                        onClick = { importLauncher.launch(arrayOf("*/*")) },
                        enabled = !backupBusy,
                        modifier = Modifier.weight(1f).pressStretch()
                            .testTag("backup_import"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Icon(LucideIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.backup_import),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        }
        // ---- Diagnostics ----
        if (shownSection == "diagnostics") {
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
                        " / " + settings.languageTag.ifBlank { "default-id" } +
                        " / explicit=" +
                        com.app.euristic.util.AppLocale.isExplicitChoice(context) +
                        " / resolved=" +
                        com.app.euristic.util.AppLocale.resolvedSettingTag(
                            settings.languageTag,
                            com.app.euristic.util.AppLocale.isExplicitChoice(context),
                        ) +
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
                                " setting=" + settings.languageTag.ifBlank { "default-id" })
                            attempts.forEach { appendLine(it.toLine()) }
                        }
                        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(
                            android.content.ClipData.newPlainText("Euristic diagnostics", text),
                        )
                        copied = true
                    },
                    modifier = Modifier.pressStretch().testTag("diagnostics_copy"),
                ) {
                    Text(stringResource(
                        if (copied) R.string.diagnostics_copied else R.string.diagnostics_copy,
                    ))
                }
            }
        }

        }
        // ---- Music sources ----
        if (shownSection == null) {
        item { SettingsSectionTitle(stringResource(R.string.sec_sources), "section_sources") }
        item {
            val ytmName = remember { vm.secureStore.get("ytm_cookie_name").orEmpty() }
            val ytmAvatar = remember { vm.secureStore.get("ytm_cookie_avatar").orEmpty() }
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
                // No Spotify login: this row opens playlist import
                // from a public Spotify URL (Akun & impor).
                SourceRow(
                    title = stringResource(R.string.source_spotify),
                    subtitle = stringResource(R.string.source_spotify_subtitle),
                    testTag = "source_spotify",
                    brandIcon = SimpleIcons.Spotify, brandColor = Color(0xFF1DB954),
                ) {
                    onNavigate(SettingsEntry.ACCOUNTS)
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
                    LucideIcons.Sparkles, stringResource(R.string.feedback_title),
                    stringResource(R.string.feedback_sub), "settings_feedback",
                ) { onNavigate(SettingsEntry.FEEDBACK) }
                SettingsRow(
                    LucideIcons.Shield, stringResource(R.string.settings_licenses),
                    "", "settings_licenses",
                ) { onNavigate(SettingsEntry.LICENSES) }
            }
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
                Modifier.pressStretch().fillMaxWidth().pressTap { entry.onClick() }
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
                    CupertinoChevronRightIcon, contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/** Localized tier name resource (Hemat/Seimbang/Jernih/Hi-Fi). */
internal fun audioQualityLabelRes(pref: AudioQualityPref): Int = when (pref) {
    AudioQualityPref.HEMAT -> R.string.quality_hemat
    AudioQualityPref.SEIMBANG -> R.string.quality_seimbang
    AudioQualityPref.JERNIH -> R.string.quality_jernih
    AudioQualityPref.HI_FI -> R.string.quality_hifi
}

/** "Jernih · 160 kbps · ±72 MB/jam" per tier, in the UI locale. */
@Composable
private fun audioQualityTierLabels(): Map<AudioQualityPref, String> {
    val locale = LocalConfiguration.current.locales[0]
    return AudioQualityPref.entries.associateWith { pref ->
        val mb = pref.mbPerHour
        val mbText = if (mb % 1.0 == 0.0) {
            "%.0f".format(locale, mb)
        } else {
            "%.1f".format(locale, mb)
        }
        stringResource(
            R.string.quality_tier_label,
            stringResource(audioQualityLabelRes(pref)),
            pref.targetKbps,
            mbText,
        )
    }
}

/** Label chip pratinjau tema musiman. */
private fun seasonalThemeLabelRes(theme: SeasonalTheme): Int = when (theme) {
    SeasonalTheme.NONE -> R.string.seasonal_auto
    SeasonalTheme.CHRISTMAS -> R.string.seasonal_christmas
    SeasonalTheme.NEW_YEAR -> R.string.seasonal_new_year
    SeasonalTheme.IMLEK -> R.string.seasonal_imlek
    SeasonalTheme.RAMADAN -> R.string.seasonal_ramadan
    SeasonalTheme.EID_FITRI -> R.string.seasonal_eid
    SeasonalTheme.VALENTINE -> R.string.seasonal_valentine
    SeasonalTheme.INDEPENDENCE_ID -> R.string.seasonal_independence
    SeasonalTheme.HALLOWEEN -> R.string.seasonal_halloween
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
                    modifier = Modifier.pressStretch().testTag("${testTag}_$value"),
                )
            }
        }
    }
}

private fun updatePercent(downloadedBytes: Long, totalBytes: Long): Int =
    if (totalBytes > 0L) {
        (downloadedBytes * 100L / totalBytes).toInt().coerceIn(0, 100)
    } else {
        0
    }

@Composable
fun AboutScreen(
    onBack: () -> Unit,
    onFeedback: () -> Unit = {},
    bottomPadding: PaddingValues = PaddingValues(bottom = 176.dp),
) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(24.dp).testTag("about_screen"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.pressStretch().testTag("about_back")) {
                Icon(CupertinoBackIcon, contentDescription = stringResource(R.string.back))
            }
            Text(stringResource(R.string.settings_about), style = MaterialTheme.typography.headlineMedium)
        }
        // Developer profile banner (Xbibz Official Technology artwork,
        // 1280x720 WebP in drawable-nodpi so it stays light).
        Image(
            painter = painterResource(R.drawable.about_header),
            contentDescription = DeveloperProfileStore.DEVELOPER_NAME,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                .clip(RoundedRectangle(20.dp)).testTag("about_header"),
        )
        // Small app mark beside the version (the large logo was
        // removed per verdict 17:15); Accompanist renders the
        // adaptive launcher icon.
        val iconDrawable = remember(context) {
            runCatching {
                androidx.core.content.ContextCompat.getDrawable(
                    context, R.mipmap.ic_launcher,
                )
            }.getOrNull()
        }
        if (iconDrawable != null) {
            Image(
                painter = rememberDrawablePainter(drawable = iconDrawable),
                contentDescription = null,
                modifier = Modifier.size(28.dp).clip(RoundedRectangle(8.dp))
                    .testTag("about_icon_small"),
            )
        }
        Text(
            stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Manual update check: always opens the update sheet, and the
        // row subtitle mirrors the live state so the result (checking,
        // up to date, downloading) is visible here too, never silent.
        // The label projection is distinct, so download ticks only
        // recompose this row when the shown percent actually changes.
        val updateManager = remember(context) {
            com.app.euristic.update.UpdateManager.get(context)
        }
        val updateLabel by remember(updateManager) {
            updateManager.state.map { state ->
                when (state) {
                    com.app.euristic.update.UpdateState.Checking -> "checking"
                    com.app.euristic.update.UpdateState.UpToDate -> "uptodate"
                    is com.app.euristic.update.UpdateState.Available ->
                        "available:" + state.info.versionName
                    is com.app.euristic.update.UpdateState.Downloading ->
                        "downloading:" + updatePercent(
                            state.downloadedBytes, state.totalBytes,
                        )
                    is com.app.euristic.update.UpdateState.Paused ->
                        "downloading:" + updatePercent(
                            state.downloadedBytes, state.totalBytes,
                        )
                    is com.app.euristic.update.UpdateState.Downloaded -> "downloaded"
                    com.app.euristic.update.UpdateState.Installing -> "installing"
                    is com.app.euristic.update.UpdateState.Failed -> "failed"
                    com.app.euristic.update.UpdateState.Idle -> "idle"
                }
            }.distinctUntilChanged()
        }.collectAsStateWithLifecycle(initialValue = "idle")
        SettingsRow(
            LucideIcons.Download, stringResource(R.string.update_check),
            when {
                updateLabel == "checking" -> stringResource(R.string.update_checking)
                updateLabel == "uptodate" -> stringResource(R.string.update_up_to_date)
                updateLabel.startsWith("available:") -> stringResource(
                    R.string.update_about_available,
                    updateLabel.substringAfter(':'),
                )
                updateLabel.startsWith("downloading:") -> stringResource(
                    R.string.update_about_downloading,
                    updateLabel.substringAfter(':').toIntOrNull() ?: 0,
                )
                updateLabel == "downloaded" ->
                    stringResource(R.string.update_downloaded_title)
                updateLabel == "installing" -> stringResource(R.string.update_installing)
                updateLabel == "failed" -> stringResource(R.string.update_failed_title)
                else -> stringResource(
                    R.string.about_version, BuildConfig.VERSION_NAME,
                )
            },
            "about_check_update",
        ) {
            updateManager.check(true)
            UpdateUi.requestOpen()
        }
        SettingsRow(
            LucideIcons.Sparkles, stringResource(R.string.feedback_title),
            stringResource(R.string.feedback_sub), "about_feedback",
        ) { onFeedback() }
        // ---- Developer: Xbibz Official Technology ID / GitHub profile ----
        // Cached profile renders instantly (and offline); a stale or missing
        // cache refreshes from the public GitHub API, no token. A failed
        // refresh keeps the cache, or the placeholder below when there is
        // no cache yet.
        var profile by remember {
            mutableStateOf(DeveloperProfileStore.cached(context)?.profile)
        }
        LaunchedEffect(Unit) {
            val cached = DeveloperProfileStore.cached(context)
            if (cached == null ||
                DeveloperProfileStore.isStale(cached.fetchedAtMs, System.currentTimeMillis())
            ) {
                DeveloperProfileStore.fetch(context)?.let { profile = it }
            }
        }
        fun openUrl(url: String) {
            val _ = runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            SettingsSectionTitle(
                stringResource(R.string.about_developer_title), "about_developer_title",
            )
        }
        // Premium developer card (verdict 2026-12-29: kartu lama
        // terlalu basic, teks stats kepotong wrap): big ringed
        // avatar, name, handle, bio, three stat cells (never one
        // wrapping line), full-width GitHub button.
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedRectangle(24.dp))
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                            MaterialTheme.colorScheme.surfaceContainer,
                        ),
                    ),
                )
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                    RoundedRectangle(24.dp),
                )
                .padding(horizontal = 20.dp, vertical = 22.dp)
                .testTag("about_developer"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val avatarUrl = profile?.avatarUrl.orEmpty()
            Box(
                Modifier.size(92.dp).clip(CircleShape)
                    .border(
                        2.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                        CircleShape,
                    )
                    .padding(3.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (avatarUrl.isNotBlank()) {
                    coil3.compose.AsyncImage(
                        model = com.app.euristic.data.RendererParser
                            .resizeArtwork(avatarUrl, 320),
                        contentDescription = profile?.name,
                        modifier = Modifier.size(84.dp).clip(CircleShape)
                            .testTag("about_developer_avatar"),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    )
                } else {
                    Box(
                        Modifier.size(84.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceBright)
                            .testTag("about_developer_avatar"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            DeveloperProfileStore.DEVELOPER_NAME.first().uppercase(),
                            style = MaterialTheme.typography.headlineLarge,
                        )
                    }
                }
            }
            Text(
                profile?.name ?: DeveloperProfileStore.DEVELOPER_NAME,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("about_developer_name"),
            )
            Surface(
                shape = Capsule(),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
                Text(
                    "@" + DeveloperProfileStore.GITHUB_LOGIN,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        .testTag("about_developer_handle"),
                )
            }
            Text(
                profile?.bio?.takeIf { it.isNotBlank() }
                    ?: stringResource(
                        if (profile == null) {
                            R.string.about_profile_offline
                        } else {
                            R.string.about_developer_role
                        },
                    ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("about_developer_bio"),
            )
            profile?.let { p ->
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedRectangle(16.dp))
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerLowest
                                .copy(alpha = 0.55f),
                        )
                        .padding(vertical = 14.dp)
                        .testTag("about_developer_followers"),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    listOf(
                        p.followers to R.string.about_stat_followers,
                        p.following to R.string.about_stat_following,
                        p.publicRepos to R.string.about_stat_repos,
                    ).forEach { (value, labelRes) ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                value.toString(),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                maxLines = 1, softWrap = false,
                            )
                            Text(
                                stringResource(labelRes),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Button(
                onClick = {
                    openUrl(profile?.htmlUrl ?: DeveloperProfileStore.PROFILE_URL)
                },
                modifier = Modifier.pressStretch().fillMaxWidth()
                    .height(50.dp).testTag("about_developer_github"),
            ) {
                Icon(
                    SimpleIcons.Github, contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.about_open_github))
            }
        }
        SettingsRow(
            LucideIcons.Heart, stringResource(R.string.about_donate_title),
            stringResource(R.string.about_donate_body) +
                " · sociabuzz.com/xbibzofficial", "about_donate",
        ) { openUrl(DeveloperProfileStore.donateUrl(profile?.blog)) }
        // Scroll clear of the floating mini-player + navbar.
        Spacer(Modifier.height(bottomPadding.calculateBottomPadding() + 24.dp))
    }
}

/** Real current output device kind for "Sekarang lewat". */
@Composable
private fun outputDeviceLabel(
    context: android.content.Context,
    routeKey: String,
): String {
    // Re-probe the output device when the route label changes.
    val kind = remember(routeKey) {
        runCatching {
            val am = context.getSystemService(android.media.AudioManager::class.java)
            val devices = am?.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
                .orEmpty()
            when {
                devices.any {
                    it.type == android.media.AudioDeviceInfo.TYPE_USB_DEVICE ||
                        it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET
                } -> "usb"
                devices.any {
                    it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        it.type == 26 // TYPE_BLE_HEADSET (API 31 constant, minSdk 26)
                } -> "bluetooth"
                devices.any {
                    it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                } -> "wired"
                devices.any {
                    it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                } -> "speaker"
                else -> "unknown"
            }
        }.getOrDefault("unknown")
    }
    return stringResource(
        when (kind) {
            "usb" -> R.string.pb_output_usb
            "bluetooth" -> R.string.pb_output_bluetooth
            "wired" -> R.string.pb_output_wired
            "speaker" -> R.string.pb_speaker_phone
            else -> R.string.pb_output_unknown
        },
    )
}
