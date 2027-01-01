package com.app.euristic.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import coil3.compose.AsyncImage
import com.app.euristic.BuildConfig
import com.app.euristic.R
import com.app.euristic.auth.AccountState
import com.app.euristic.auth.AccountStatus
import com.app.euristic.data.BlendPayload
import com.app.euristic.data.ListeningStats
import com.app.euristic.data.LocalProfile
import com.app.euristic.data.RecapPeriod
import com.app.euristic.data.Song
import com.app.euristic.data.YouLocalStore
import com.app.euristic.share.ShareRender
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import compose.icons.LucideIcons
import compose.icons.lucideicons.Info
import compose.icons.lucideicons.Music
import compose.icons.lucideicons.Settings
import compose.icons.lucideicons.SlidersHorizontal
import compose.icons.lucideicons.Upload
import compose.icons.lucideicons.Sparkles
import compose.icons.lucideicons.Users
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

/** Shared small pieces for Kamu / Kilas Balik / Tebak Lagu. */

@Composable
internal fun StatCard(testTag: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedRectangle(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(18.dp)
            .testTag(testTag),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

@Composable
internal fun StatChip(
    text: String,
    testTag: String,
    icon: ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    Surface(
        shape = Capsule(),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.testTag(testTag),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (leading != null) {
                leading()
            } else if (icon != null) {
                Icon(icon, contentDescription = null, tint = EmberOrange, modifier = Modifier.size(18.dp))
            }
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** Spring-animated progress bar; snaps instantly under reduce-motion. */
@Composable
internal fun AnimatedBar(fraction: Float, testTag: String, color: Color = EmberOrange) {
    val reduceMotion = LocalReduceMotion.current
    val animated = animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = if (reduceMotion) tween(0)
            else spring(dampingRatio = 0.82f, stiffness = 140f),
        label = "animatedBar",
    )
    Box(
        Modifier.fillMaxWidth().height(10.dp).clip(Capsule())
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .testTag(testTag),
    ) {
        Box(
            Modifier.fillMaxWidth().height(10.dp)
                .graphicsLayer {
                    scaleX = animated.value.coerceIn(0f, 1f)
                    transformOrigin = TransformOrigin(0f, 0.5f)
                }
                .clip(Capsule())
                .background(Brush.horizontalGradient(listOf(EmberRed, color, EmberAmber))),
        )
    }
}

@Composable
internal fun listeningDurationText(estimatedMs: Long): String {
    val minutes = estimatedMs / 60_000L
    return if (minutes >= 60) {
        stringResource(R.string.duration_hours_minutes, (minutes / 60).toInt(), (minutes % 60).toInt())
    } else {
        stringResource(R.string.duration_minutes_only, minutes.toInt())
    }
}

internal fun hourText(hour: Int, locale: Locale): String =
    LocalTime.of(hour.coerceIn(0, 23), 0)
        .format(DateTimeFormatter.ofPattern("HH:mm", locale))

internal fun dateText(date: LocalDate, locale: Locale): String =
    date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))

private data class BlendResult(
    val name: String,
    val match: BlendPayload.BlendMatch,
    val commonSongs: List<Song>,
)

/**
 * Tab Kamu: profile, Titik Temu, today + streak, Tebak Lagu, this week,
 * Kilas Balik entry and listening pattern. Every number comes from the
 * real local history via [ListeningStats]; see its honesty model.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouScreen(
    vm: AppViewModel,
    onNavigate: (SettingsEntry) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenRecap: () -> Unit = {},
    onOpenGuess: (daily: Boolean) -> Unit = {},
    onOpenListenTogether: () -> Unit = {},
    onOpenAsk: () -> Unit = {},
    bottomPadding: PaddingValues = PaddingValues(bottom = 24.dp),
    fixtureBlend: Boolean = false,
    fixtureWeekDetail: Boolean = false,
    onSongMenu: (Song) -> Unit = {},
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val history by vm.library.history.collectAsStateWithLifecycle()
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val playlists by vm.library.playlists.collectAsStateWithLifecycle()
    val localSongs by vm.localSongs.collectAsStateWithLifecycle()
    val streakState by vm.library.streak.collectAsStateWithLifecycle()
    val currentPlayback by remember(vm) {
        vm.playerState.map { it.current?.id to it.isPlaying }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null to false)
    val (currentSongId, isPlayingNow) = currentPlayback
    val settings by vm.settings.collectAsStateWithLifecycle()

    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val todaySummary = remember(history, today) { ListeningStats.today(history, zone, today) }
    val week = remember(history, today) { ListeningStats.week(history, zone, today) }
    val streak = remember(history, streakState, today) {
        ListeningStats.streakSummary(history, streakState, zone, today)
    }
    val quarter = remember(history, streakState, today) {
        ListeningStats.summarize(
            history,
            ListeningStats.window(RecapPeriod.QUARTER, 0, today),
            zone,
            streak = streakState,
            today = today,
        )
    }
    val pattern = remember(history) { ListeningStats.pattern(history, zone) }
    val guessPoolSize = remember(favorites, history, playlists, localSongs) {
        (favorites + history.map { it.song } + playlists.flatMap { it.songs } + localSongs)
            .distinctBy { it.id }.size
    }

    var profile by remember { mutableStateOf(YouLocalStore.profile(context)) }
    var editingProfile by rememberSaveable { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var showWeekDetail by rememberSaveable(fixtureWeekDetail) { mutableStateOf(fixtureWeekDetail) }
    val guessProgress = remember { YouLocalStore.guessProgress(context) }

    val accounts = remember(vm.secureStore) { AccountState.snapshot(vm.secureStore) }
    val connected = accounts.firstOrNull {
        it.status == AccountStatus.CONNECTED && (it.accountName.isNotBlank() || it.avatarUrl.isNotBlank())
    } ?: accounts.firstOrNull { it.accountName.isNotBlank() }
    val guestName = stringResource(R.string.you_guest)
    val displayName = profile.name.ifBlank { connected?.accountName.orEmpty() }.ifBlank { guestName }
    val displayHandle = profile.handle.takeIf { it.isNotBlank() }?.let { "@$it" }
    val profileSubtitle = when {
        displayHandle != null -> displayHandle
        connected != null -> stringResource(R.string.you_profile_connected, connected.service.displayName)
        profile.name.isNotBlank() -> stringResource(R.string.you_profile_local)
        else -> stringResource(R.string.you_profile_body)
    }

    val quarterWindow = remember(today) {
        ListeningStats.window(RecapPeriod.QUARTER, 0, today)
    }
    val quarterRangeLabel = remember(quarterWindow, locale) {
        val start = quarterWindow.start
        if (start == null) {
            ""
        } else {
            val fmt = DateTimeFormatter.ofPattern("MMM", locale)
            (start.format(fmt) + "-" + start.plusMonths(2).format(fmt))
                .uppercase(locale)
        }
    }
    val topEntry = remember(history) { history.maxByOrNull { it.playCount } }
    val patternWindow = remember(pattern) {
        val counts = pattern.hourCounts
        val total = counts.sum().coerceAtLeast(1)
        var bestStart = pattern.dominantHour ?: 0
        var best = -1
        for (startHour in 0..21) {
            val sum = counts[startHour] + counts[startHour + 1] + counts[startHour + 2]
            if (sum > best) {
                best = sum
                bestStart = startHour
            }
        }
        bestStart to (best.coerceAtLeast(0) * 100 / total)
    }
    val listState = rememberLazyListState()
    val collapse = rememberCollapseFraction(listState)
    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("you_screen"),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp, top = 16.dp,
            bottom = bottomPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "profile") {
          Column {
            Spacer(Modifier.height(44.dp))
            Row(
                Modifier.liquidStretch().fillMaxWidth()
                    .glassTap { editingProfile = true }
                    .padding(vertical = 6.dp)
                    .semantics {
                        contentDescription = displayName
                    }
                    .testTag("you_profile"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val avatarUrl = connected?.avatarUrl.orEmpty()
                if (avatarUrl.isNotBlank()) {
                    AsyncImage(
                        model = com.app.euristic.data.RendererParser.resizeArtwork(avatarUrl, 192),
                        contentDescription = displayName,
                        modifier = Modifier.size(60.dp).clip(CircleShape)
                            .testTag("you_avatar"),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Box(
                        Modifier.size(60.dp).clip(CircleShape)
                            .background(Color(0xFFFF453A))
                            .testTag("you_avatar"),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (displayName == guestName) {
                            Icon(
                                Icons.Rounded.Person, contentDescription = displayName,
                                tint = Color.White, modifier = Modifier.size(38.dp),
                            )
                        } else {
                            Text(
                                displayName.trim().firstOrNull()?.uppercase().orEmpty(),
                                color = Color.White,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        displayName, style = MaterialTheme.typography.headlineLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.collapsingBigTitle(collapse)
                            .testTag("you_name"),
                    )
                    Text(
                        profileSubtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("you_handle"),
                    )
                }
            }
          }
        }

        item(key = "blend") {
            BlendCard(
                vm = vm,
                favorites = favorites,
                profileName = profile.name.ifBlank { connected?.accountName.orEmpty() },
                onOpenListenTogether = onOpenListenTogether,
                initiallyExpanded = fixtureBlend,
                onSongMenu = onSongMenu,
            )
        }

        item(key = "today") {
            StatCard("you_today") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            today.format(
                                DateTimeFormatter.ofPattern("EEEE, d MMM", locale),
                            ).uppercase(locale) + " ›",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("you_today_date"),
                        )
                    }
                    StatChip(
                        stringResource(R.string.streak_days, streak.current),
                        "you_streak_chip",
                        leading = {
                            StreakFlame(
                                days = streak.current,
                                state = streakFlameState(
                                    streak.current, streak.listenedToday,
                                    streak.daysSinceLastListen,
                                ),
                                animate = settings.streakAnimation,
                                size = 22.dp,
                            )
                        },
                    )
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    val reduceMotion = LocalReduceMotion.current
                    val animatedMinutes by androidx.compose.animation.core.animateIntAsState(
                        targetValue = todaySummary.minutes.toInt(),
                        animationSpec = if (reduceMotion) {
                            androidx.compose.animation.core.tween(0)
                        } else {
                            androidx.compose.animation.core.tween(500)
                        },
                        label = "todayMinutes",
                    )
                    Text(
                        animatedMinutes.toString(),
                        style = MaterialTheme.typography.displayLarge,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.testTag("you_today_minutes"),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.padding(bottom = 10.dp)) {
                        Text(
                            stringResource(R.string.you_today_minutes_label),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            stringResource(R.string.you_today_songs, todaySummary.songCount),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val last = todaySummary.lastEntry ?: history.firstOrNull()
                if (last == null) {
                    Text(
                        stringResource(R.string.you_today_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.testTag("you_today_empty"),
                    )
                } else {
                    Text(
                        stringResource(R.string.you_today_last_played),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(
                        Modifier.liquidStretch().fillMaxWidth().clip(RoundedRectangle(18.dp))
                            .glassTap {
                                val songs = history.map { it.song }
                                val index = songs.indexOfFirst { it.id == last.song.id }
                                if (index >= 0) vm.play(songs, index) else vm.playSong(last.song)
                            }
                            .padding(6.dp)
                            .testTag("you_last_played"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Artwork(last.song, Modifier.size(56.dp), corner = 16, requestPx = 192)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                last.song.title, style = MaterialTheme.typography.titleMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                last.song.artist.ifBlank { stringResource(R.string.unknown_artist) },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (currentSongId == last.song.id && isPlayingNow) {
                            EqBars(isPlaying = true)
                            Spacer(Modifier.width(8.dp))
                        }
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.play),
                            tint = EmberOrange, modifier = Modifier.size(30.dp),
                        )
                    }
                }
            }
        }

        item(key = "guess") {
            // Reference: compact eyebrow card, game glyph in a circle.
            StatCard("you_guess") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            stringResource(R.string.you_guess_title).uppercase(locale),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(R.string.you_guess_headline),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            stringResource(R.string.you_guess_modes),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box(
                        Modifier.size(52.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.EmojiEvents, contentDescription = null,
                            tint = EmberOrange, modifier = Modifier.size(28.dp),
                        )
                    }
                }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatChip(
                        stringResource(R.string.you_guess_score, guessProgress.totalScore),
                        "you_guess_score",
                    )
                    StatChip(
                        stringResource(R.string.you_guess_streak, guessProgress.currentStreak),
                        "you_guess_streak", Icons.Rounded.LocalFireDepartment,
                    )
                    if (guessProgress.dailyEpochDay == today.toEpochDay() &&
                        guessProgress.dailyRounds > 0
                    ) {
                        StatChip(
                            stringResource(R.string.you_guess_daily_done, guessProgress.dailyScore),
                            "you_guess_daily_done",
                        )
                    }
                }
                if (guessPoolSize < 2) {
                    Text(
                        stringResource(R.string.you_guess_need_songs),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("you_guess_need_songs"),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { onOpenGuess(false) },
                        modifier = Modifier.liquidStretch().weight(1f).testTag("you_guess_collection"),
                    ) { Text(stringResource(R.string.you_guess_collection)) }
                    OutlinedButton(
                        onClick = { onOpenGuess(true) },
                        modifier = Modifier.liquidStretch().weight(1f).testTag("you_guess_daily"),
                    ) { Text(stringResource(R.string.you_guess_daily)) }
                }
            }
        }

        item(key = "week") {
          Box(
            Modifier.liquidStretch().glassTap { showWeekDetail = true }
                .testTag("you_week_open"),
          ) {
            StatCard("you_week") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.you_week_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f))
                    Icon(
                        CupertinoChevronRightIcon, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                val totalMs = week.sumOf { it.estimatedMs }
                Text(
                    stringResource(R.string.you_week_total, listeningDurationText(totalMs)),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("you_week_total"),
                )
                if (week.all { it.songCount == 0 }) {
                    Text(
                        stringResource(R.string.you_week_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("you_week_empty"),
                    )
                }
                WeekChart(week = week, today = today, locale = locale)
            }
          }
        }

        item(key = "recap") {
            // Reference: slate card, eyebrow range, song still played,
            // year + arrow circle. All from the real quarter window.
            val stillPlayed = quarter.entries.firstOrNull()
            Column(
                Modifier.fillMaxWidth().clip(RoundedRectangle(20.dp))
                    .background(Color(0xFF26313D))
                    .liquidStretch()
                    .glassTap { onOpenRecap() }
                    .padding(20.dp)
                    .testTag("you_recap"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(
                        R.string.you_recap_eyebrow, quarterRangeLabel, today.year,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.testTag("you_recap_eyebrow"),
                )
                Text(
                    stillPlayed?.song?.title
                        ?: stringResource(R.string.you_recap_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (stillPlayed != null) {
                        val at = java.time.Instant.ofEpochMilli(stillPlayed.playedAt)
                            .atZone(zone)
                        stringResource(
                            R.string.you_recap_still_played,
                            at.format(DateTimeFormatter.ofPattern("HH.mm", locale)),
                            at.toLocalDate().format(
                                DateTimeFormatter.ofPattern("d MMM", locale),
                            ),
                        )
                    } else {
                        stringResource(
                            R.string.you_recap_body,
                            listeningDurationText(quarter.estimatedMs),
                            quarter.songCount, quarter.musicDays,
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.8f),
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.you_recap_year, today.year),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(Color.White)
                            .testTag("you_recap_open"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            CupertinoChevronRightIcon, contentDescription = null,
                            tint = Color.Black, modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }

        item(key = "pattern") {
            StatCard("you_pattern") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.you_pattern_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        CupertinoChevronRightIcon, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                val dominantHour = pattern.dominantHour
                if (dominantHour == null || topEntry == null) {
                    Text(
                        stringResource(R.string.you_pattern_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("you_pattern_empty"),
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Artwork(topEntry.song, Modifier.size(48.dp), corner = 10, requestPx = 160)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.you_pattern_most_played),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                topEntry.song.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("you_pattern_top_song"),
                            )
                            Text(
                                stringResource(
                                    R.string.you_pattern_most_often,
                                    pattern.dominantDays, pattern.totalDays,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("you_pattern_most_often"),
                            )
                        }
                    }
                    // Busiest real 3-hour window (reference "01.00-04.00
                    // 38%"): share of recorded last-play events.
                    val (windowStart, windowPercent) = patternWindow
                    Text(
                        stringResource(R.string.you_pattern_dominant_hour,
                            hourText(dominantHour, locale), pattern.dominantPercent),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("you_pattern_dominant"),
                    )
                    Text(
                        stringResource(
                            R.string.you_pattern_window,
                            hourText(windowStart, locale) + "-" +
                                hourText((windowStart + 3) % 24, locale),
                            windowPercent,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.testTag("you_pattern_window"),
                    )
                    HourHistogram(pattern.hourCounts, dominantHour, locale)
                }
            }
        }

        item(key = "sound_uploads") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsRow(
                    LucideIcons.SlidersHorizontal,
                    stringResource(R.string.pb_sound_shape),
                    stringResource(
                        if (settings.eqEnabled) R.string.you_sound_shape_on
                        else R.string.you_sound_shape_off,
                        settings.eqPreset.ifBlank { "Flat" },
                    ),
                    "you_sound_shape",
                ) { onNavigate(SettingsEntry.EQUALIZER) }
                SettingsRow(
                    LucideIcons.Upload,
                    stringResource(R.string.you_uploads),
                    stringResource(R.string.you_uploads_body, localSongs.size),
                    "you_uploads",
                ) { onNavigate(SettingsEntry.ACCOUNTS) }
            }
        }

        item(key = "stats") {
            SettingsSectionTitle(stringResource(R.string.stats_title), "section_stats")
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedRectangle(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(16.dp)
                    .testTag("you_stats"),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                YouStatCell(history.sumOf { it.playCount }.toString(),
                    stringResource(R.string.stats_total_plays))
                YouStatCell(history.size.toString(), stringResource(R.string.stats_unique))
                YouStatCell(favorites.size.toString(), stringResource(R.string.library_favorites))
                YouStatCell(playlists.size.toString(), stringResource(R.string.library_playlists))
            }
        }

        item(key = "rows") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsRow(
                    LucideIcons.Music, stringResource(R.string.settings_accounts),
                    stringResource(R.string.settings_accounts_body), "you_accounts",
                ) { onNavigate(SettingsEntry.ACCOUNTS) }
                SettingsRow(
                    LucideIcons.Users, stringResource(R.string.settings_listen_together),
                    stringResource(R.string.settings_listen_together_body), "you_listen_together",
                ) { onOpenListenTogether() }
                SettingsRow(
                    LucideIcons.Sparkles, stringResource(R.string.settings_ambient),
                    stringResource(R.string.settings_ambient_body), "you_ambient",
                ) { onNavigate(SettingsEntry.AMBIENT) }
                SettingsRow(
                    LucideIcons.Settings, stringResource(R.string.settings_title),
                    stringResource(R.string.settings_open), "you_settings",
                ) { onOpenSettings() }
                SettingsRow(
                    LucideIcons.Info, stringResource(R.string.settings_about),
                    stringResource(R.string.about_version, BuildConfig.VERSION_NAME), "you_about",
                ) { onNavigate(SettingsEntry.ABOUT) }
            }
        }
    }

    CollapsingTopBar(
        fraction = collapse,
        smallTitle = displayName,
        testTag = "you_small_title",
        trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassIconButton(
                    description = stringResource(R.string.you_help),
                    testTag = "you_help",
                    glyph = CupertinoHelpIcon,
                ) { onOpenAsk() }
                GlassIconButton(
                    description = stringResource(R.string.settings_open),
                    testTag = "you_open_settings",
                    glyph = CupertinoSettingsIcon,
                ) { onOpenSettings() }
            }
        },
    )
    }

    if (showWeekDetail) {
        androidx.activity.compose.BackHandler { showWeekDetail = false }
        WeekDetailPage(
            history = history, week = week, today = today, zone = zone,
            locale = locale, bottomPadding = bottomPadding,
            onBack = { showWeekDetail = false },
            onSongMenu = onSongMenu,
            onPlay = { songs, index -> vm.play(songs, index) },
        )
    }

    if (editingProfile) {
        EditProfileDialog(
            initial = profile,
            onDismiss = { editingProfile = false },
            onSave = { saved ->
                YouLocalStore.saveProfile(context, saved)
                profile = YouLocalStore.profile(context)
                editingProfile = false
            },
        )
    }

    if (showHelp) {
        ModalBottomSheet(
            containerColor = glassSheetContainerColor(),
            shape = GlassSheetShape,
            scrimColor = Color.Black.copy(alpha = 0.55f),
            onDismissRequest = { showHelp = false },
            sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
            modifier = Modifier.testTag("you_help_sheet"),
        ) {
            GlassWindowEffect(dimAmount = 0f)
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.you_help_title),
                    style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.you_help_stats),
                    style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.you_help_blend),
                    style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.you_help_guess),
                    style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.you_help_streak),
                    style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { showHelp = false; onOpenSettings() },
                        modifier = Modifier.liquidStretch().weight(1f).testTag("you_help_settings"),
                    ) { Text(stringResource(R.string.settings_title)) }
                    OutlinedButton(
                        onClick = { showHelp = false; onNavigate(SettingsEntry.LICENSES) },
                        modifier = Modifier.liquidStretch().weight(1f).testTag("you_help_licenses"),
                    ) { Text(stringResource(R.string.settings_licenses)) }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun YouStatCell(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Text(
            label, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, maxLines = 2,
        )
    }
}

@Composable
private fun EditProfileDialog(
    initial: LocalProfile,
    onDismiss: () -> Unit,
    onSave: (LocalProfile) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var handle by rememberSaveable { mutableStateOf(initial.handle) }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.you_edit_profile)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text(stringResource(R.string.you_profile_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("you_profile_name_input"),
                )
                OutlinedTextField(
                    value = handle, onValueChange = { handle = it },
                    label = { Text(stringResource(R.string.you_profile_handle)) },
                    placeholder = { Text(stringResource(R.string.you_profile_handle_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("you_profile_handle_input"),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(LocalProfile(name, handle)) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("you_profile_save"),
            ) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("you_profile_cancel")) {
                Text(stringResource(R.string.cancel))
            }
        },
        modifier = Modifier.testTag("you_profile_dialog"),
    )
}

@Composable
private fun BlendCard(
    vm: AppViewModel,
    favorites: List<Song>,
    profileName: String,
    onOpenListenTogether: () -> Unit,
    initiallyExpanded: Boolean,
    onSongMenu: (Song) -> Unit = {},
) {
    val context = LocalContext.current
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    var input by rememberSaveable { mutableStateOf("") }
    var result by remember { mutableStateOf<BlendResult?>(null) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    val likedIds = favorites.map { it.id }
    val code = remember(likedIds) { BlendPayload.encodeCode(likedIds) }
    val link = remember(likedIds, profileName) { BlendPayload.encodeLink(likedIds, profileName) }

    Column(
        Modifier.fillMaxWidth().testTag("you_blend"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.liquidStretch().weight(1f)
                    .clip(Capsule())
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .glassTap { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 13.dp)
                    .testTag("you_blend_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Rounded.Groups, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.you_blend_title),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, softWrap = false,
                )
            }
            Row(
                Modifier.liquidStretch().weight(1.25f)
                    .clip(Capsule())
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .glassTap { onOpenListenTogether() }
                    .padding(horizontal = 16.dp, vertical = 13.dp)
                    .testTag("you_listen_together_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Rounded.Groups, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.settings_listen_together),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, softWrap = false,
                )
            }
        }
        if (expanded) {
        Text(
            stringResource(R.string.you_blend_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.you_blend_liked_count, favorites.size),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("you_blend_liked_count"),
        )
        if (favorites.isEmpty()) {
            Text(
                stringResource(R.string.you_blend_no_favorites),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("you_blend_empty"),
            )
        }
            if (favorites.isNotEmpty()) {
                Text(
                    code,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("you_blend_code"),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val blendShareTitle = stringResource(R.string.you_blend_share)
                Button(
                    onClick = {
                        val text = link + "\n" + code
                        val _ = runCatching {
                            context.startActivity(
                                Intent.createChooser(
                                    ShareRender.shareTextIntent(text),
                                    blendShareTitle,
                                ),
                            )
                        }
                    },
                    enabled = favorites.isNotEmpty(),
                    modifier = Modifier.liquidStretch(enabled = favorites.isNotEmpty()).weight(1f).testTag("you_blend_share"),
                ) { Text(blendShareTitle) }
                OutlinedButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                            as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText(code, code))
                        vm.showMessageRes(R.string.you_blend_copied)
                    },
                    enabled = favorites.isNotEmpty(),
                    modifier = Modifier.liquidStretch(enabled = favorites.isNotEmpty()).weight(1f).testTag("you_blend_copy"),
                ) { Text(stringResource(R.string.you_blend_copy_code)) }
            }
            OutlinedTextField(
                value = input, onValueChange = { input = it; invalid = false },
                label = { Text(stringResource(R.string.you_blend_paste_hint)) },
                modifier = Modifier.fillMaxWidth().testTag("you_blend_input"),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val decoded = BlendPayload.decode(input)
                        if (decoded == null) {
                            invalid = true
                            result = null
                        } else {
                            invalid = false
                            val match = BlendPayload.match(likedIds, decoded.likedIds)
                            val commonSet = match.commonIds.toSet()
                            result = BlendResult(
                                name = decoded.name,
                                match = match,
                                commonSongs = favorites.filter { it.id in commonSet },
                            )
                        }
                    },
                    enabled = input.isNotBlank(),
                    modifier = Modifier.liquidStretch(enabled = input.isNotBlank()).weight(1f).testTag("you_blend_match"),
                ) { Text(stringResource(R.string.you_blend_match_button)) }
                OutlinedButton(
                    onClick = onOpenListenTogether,
                    modifier = Modifier.liquidStretch().weight(1f).testTag("you_blend_listen_together"),
                ) { Text(stringResource(R.string.settings_listen_together)) }
            }
            if (invalid) {
                Text(
                    stringResource(R.string.you_blend_invalid),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("you_blend_invalid"),
                )
            }
            result?.let { blend ->
                Column(
                    Modifier.fillMaxWidth().testTag("you_blend_result"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        if (blend.name.isNotBlank()) {
                            stringResource(
                                R.string.you_blend_result_named, blend.name,
                                blend.match.commonIds.size, blend.match.percentOfSmaller,
                            )
                        } else {
                            stringResource(
                                R.string.you_blend_result,
                                blend.match.commonIds.size, blend.match.percentOfSmaller,
                            )
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (blend.commonSongs.isEmpty()) {
                        Text(
                            stringResource(R.string.you_blend_no_match),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(blend.commonSongs, key = { it.id }, contentType = { "song_card" }) { song ->
                                Column(
                                    Modifier.liquidStretch().width(96.dp)
                                        .longPressDragMenu(
                                            longClickLabel = stringResource(
                                                R.string.more_options,
                                            ),
                                            onClick = { vm.playSong(song) },
                                            onOpenMenu = { onSongMenu(song) },
                                        )
                                        .testTag("you_blend_song_${song.id}"),
                                ) {
                                    Artwork(song, Modifier.size(96.dp), corner = 18)
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        song.title, style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        song.artist, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        Button(
                            onClick = { vm.play(blend.commonSongs, 0) },
                            modifier = Modifier.liquidStretch().fillMaxWidth().testTag("you_blend_play_common"),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.you_blend_play_common))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Detail Pekan Ini (chevron verdict 2026-12-29): real weekly stats
 * from local history -- total, songs, artists, active days, per-day
 * rows, top songs/artists of the week. No invented numbers: history
 * entries are last-play records, so songs rank by lifetime play
 * count among those played this week and show their duration.
 */
@Composable
private fun WeekDetailPage(
    history: List<com.app.euristic.data.HistoryEntry>,
    week: List<com.app.euristic.data.DayListening>,
    today: LocalDate,
    zone: ZoneId,
    locale: Locale,
    bottomPadding: PaddingValues,
    onBack: () -> Unit,
    onSongMenu: (Song) -> Unit,
    onPlay: (List<Song>, Int) -> Unit,
) {
    val weekDates = remember(week) { week.map { it.date }.toSet() }
    val entries = remember(history, weekDates) {
        history.filter {
            it.playedAt > 0L &&
                ListeningStats.localDateTime(it.playedAt, zone).toLocalDate() in weekDates
        }
    }
    val topSongs = remember(entries) {
        entries.sortedByDescending { it.playCount }.take(10).map { it.song }
    }
    val topArtists = remember(entries) {
        entries.groupBy { it.song.artist.ifBlank { "-" } }
            .map { (artist, list) -> artist to list.size }
            .sortedByDescending { it.second }.take(5)
    }
    val totalMs = week.sumOf { it.estimatedMs }
    Column(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .testTag("you_week_detail"),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassIconButton(
                description = stringResource(R.string.back),
                testTag = "you_week_detail_back",
                glyph = CupertinoBackIcon,
                size = 44.dp,
                onClick = onBack,
            )
            Text(
                stringResource(R.string.you_week_detail_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 8.dp,
                bottom = bottomPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "summary") {
                StatCard("you_week_detail_summary") {
                    Text(
                        stringResource(
                            R.string.you_week_total,
                            listeningDurationText(totalMs),
                        ),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        YouStatCell(
                            entries.distinctBy { it.song.id }.size.toString(),
                            stringResource(R.string.you_week_songs),
                        )
                        YouStatCell(
                            entries.map { it.song.artist }.distinct().size.toString(),
                            stringResource(R.string.you_week_artists),
                        )
                        YouStatCell(
                            week.count { it.songCount > 0 }.toString(),
                            stringResource(R.string.you_week_active_days),
                        )
                    }
                    WeekChart(week = week, today = today, locale = locale)
                }
            }
            item(key = "perday") {
                StatCard("you_week_detail_days") {
                    Text(
                        stringResource(R.string.you_week_per_day),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    week.forEach { day ->
                        Row(
                            Modifier.fillMaxWidth()
                                .testTag("you_week_detail_day_${day.date}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                day.date.dayOfWeek.getDisplayName(
                                    TextStyle.FULL, locale,
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (day.date == today) {
                                    FontWeight.Bold
                                } else {
                                    FontWeight.Normal
                                },
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                listeningDurationText(day.estimatedMs) +
                                    " · " + day.songCount + " " +
                                    stringResource(R.string.you_week_songs)
                                        .lowercase(locale),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (topSongs.isNotEmpty()) {
                item(key = "topsongs-title") {
                    Text(
                        stringResource(R.string.you_week_top_songs),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                itemsIndexed(topSongs, key = { _, song -> "week-${song.id}" }, contentType = { _, _ -> "song_row" }) { index, song ->
                    SongRow(
                        song = song,
                        onClick = { onPlay(topSongs, index) },
                        onMore = { onSongMenu(song) },
                    )
                }
            }
            if (topArtists.isNotEmpty()) {
                item(key = "topartists") {
                    StatCard("you_week_detail_artists") {
                        Text(
                            stringResource(R.string.you_week_top_artists),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        topArtists.forEachIndexed { index, (artist, count) ->
                            Row(Modifier.fillMaxWidth()) {
                                Text(
                                    "${index + 1}. $artist",
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    count.toString() + " " +
                                        stringResource(R.string.you_week_songs)
                                            .lowercase(locale),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            if (entries.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.you_week_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("you_week_detail_empty"),
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekChart(
    week: List<com.app.euristic.data.DayListening>,
    today: LocalDate,
    locale: Locale,
) {
    val reduceMotion = LocalReduceMotion.current
    val maxMinutes = week.maxOfOrNull { it.minutes }?.coerceAtLeast(1L) ?: 1L
    Row(
        Modifier.fillMaxWidth().height(118.dp).testTag("you_week_chart"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        week.forEach { day ->
            val fraction = (day.minutes.toFloat() / maxMinutes).coerceIn(0f, 1f)
            val animated = animateFloatAsState(
                targetValue = fraction,
                animationSpec = if (reduceMotion) tween(0)
                    else spring(dampingRatio = 0.8f, stiffness = 120f),
                label = "weekBar",
            )
            val isToday = day.date == today
            val dayLabel = day.date.dayOfWeek.getDisplayName(TextStyle.NARROW, locale)
            val description = dateText(day.date, locale) + ": " +
                stringResource(R.string.duration_minutes_only, day.minutes.toInt())
            Column(
                Modifier.weight(1f)
                    .semantics { contentDescription = description }
                    .testTag("you_week_day_${day.date}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Text(
                    if (day.minutes > 0) day.minutes.toString() else "",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isToday) EmberOrange
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.fillMaxWidth().height(64.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        Modifier.fillMaxWidth(0.86f)
                            .height(64.dp)
                            .graphicsLayer {
                                scaleY = (64f * animated.value).coerceAtLeast(8f) / 64f
                                transformOrigin = TransformOrigin(0.5f, 1f)
                            }
                            .clip(RoundedRectangle(8.dp))
                            .background(
                                if (isToday) Color.White
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                            ),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    dayLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isToday) FontWeight.ExtraBold else FontWeight.Medium,
                    color = if (isToday) EmberOrange else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun HourHistogram(hourCounts: List<Int>, dominantHour: Int, locale: Locale) {
    val reduceMotion = LocalReduceMotion.current
    val maxCount = hourCounts.maxOrNull()?.coerceAtLeast(1) ?: 1
    Column(Modifier.testTag("you_pattern_histogram")) {
        Row(
            Modifier.fillMaxWidth().height(84.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            hourCounts.forEachIndexed { hour, count ->
                val fraction = count.toFloat() / maxCount
                val animated = animateFloatAsState(
                    targetValue = fraction,
                    animationSpec = if (reduceMotion) tween(0)
                        else spring(dampingRatio = 0.85f, stiffness = 160f),
                    label = "hourBar",
                )
                val description = stringResource(
                    R.string.you_pattern_hour_label, hourText(hour, locale), count,
                )
                Box(
                    Modifier.weight(1f).height(84.dp)
                        .semantics { contentDescription = description }
                        .testTag("you_pattern_hour_$hour"),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        Modifier.fillMaxWidth()
                            .height(84.dp)
                            .graphicsLayer {
                                scaleY = (84f * animated.value).coerceAtLeast(4f) / 84f
                                transformOrigin = TransformOrigin(0.5f, 1f)
                            }
                            .clip(RoundedRectangle(4.dp))
                            .background(
                                if (hour == dominantHour) EmberOrange
                                else MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                            ),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(0, 6, 12, 18, 23).forEach { hour ->
                Text(
                    hourText(hour, locale),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
