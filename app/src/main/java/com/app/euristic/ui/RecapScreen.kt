package com.app.euristic.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.R
import com.app.euristic.data.GenreLabel
import com.app.euristic.data.ListeningStats
import com.app.euristic.data.ListeningSummary
import com.app.euristic.data.Moment
import com.app.euristic.data.MomentKind
import com.app.euristic.data.PersonaKind
import com.app.euristic.data.RecapPeriod
import com.app.euristic.data.Song
import com.app.euristic.data.SongSource
import com.app.euristic.share.ShareRender
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.Dispatchers
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Kilas Balik: month / quarter / year / all-time recap from real local
 * history. See [ListeningStats] for the estimate basis; the footer note
 * in the UI states it plainly.
 */
@Composable
fun RecapScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 24.dp),
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val scope = rememberCoroutineScope()
    val history by vm.library.history.collectAsStateWithLifecycle()
    val streakState by vm.library.streak.collectAsStateWithLifecycle()

    var periodName by rememberSaveable { mutableStateOf(RecapPeriod.QUARTER.name) }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var topArtistsMode by rememberSaveable { mutableStateOf(false) }
    var storyOpen by rememberSaveable { mutableStateOf(false) }
    val period = runCatching { RecapPeriod.valueOf(periodName) }
        .getOrDefault(RecapPeriod.QUARTER)

    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val window = remember(period, offset, today) {
        ListeningStats.window(period, offset, today)
    }
    val summary = remember(history, window, streakState, today) {
        ListeningStats.summarize(history, window, zone, streak = streakState, today = today)
    }
    val streak = remember(history, streakState, today) {
        ListeningStats.streakSummary(history, streakState, zone, today)
    }
    val periodLabel = periodLabelText(summary, locale)

    val shareText = stringResource(
        R.string.recap_share_text,
        listeningDurationText(summary.estimatedMs), summary.songCount, summary.musicDays,
    )
    val recapTitle = stringResource(R.string.recap_title)
    val minutesLabel = stringResource(R.string.recap_minutes_label)
    val topSongTitle = summary.topSongs.firstOrNull()?.entry?.song?.title.orEmpty()
    val topSongArtist = summary.topSongs.firstOrNull()?.entry?.song?.artist.orEmpty()
    val genreText = summary.genres.firstOrNull()?.let { genreLabelText(it.label) }.orEmpty()
    val personaText = stringResource(personaNameRes(summary.persona.kind))

    fun shareRecap() {
        scope.launch {
            val file = runCatching {
                val bitmap = withContext(Dispatchers.Default) {
                    renderRecapBitmap(
                        title = recapTitle,
                        periodLabel = periodLabel,
                        minutes = summary.minutes,
                        minutesLabel = minutesLabel,
                        statsLine = shareText,
                        topSongTitle = topSongTitle,
                        topSongArtist = topSongArtist,
                        genreText = genreText,
                        personaText = personaText,
                    )
                }
                ShareRender.saveBitmap(context, bitmap, "euristic_recap.png")
            }.getOrNull()
            val shared = runCatching {
                if (file != null) {
                    context.startActivity(
                        Intent.createChooser(
                            ShareRender.shareFileIntent(context, file, "image/png", shareText),
                            recapTitle,
                        ),
                    )
                } else {
                    context.startActivity(
                        Intent.createChooser(ShareRender.shareTextIntent(shareText), recapTitle),
                    )
                }
            }
            if (shared.isFailure) vm.showMessageRes(R.string.error_generic)
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("recap_screen"),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 12.dp,
                bottom = bottomPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "header") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack, modifier = Modifier.liquidStretch().testTag("recap_back")) {
                        Icon(
                            CupertinoBackIcon,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                    Text(
                        stringResource(R.string.recap_title),
                        style = MaterialTheme.typography.headlineLarge,
                        modifier = Modifier.weight(1f),
                    )
                    GlassIconButton(
                        description = stringResource(R.string.recap_share),
                        testTag = "recap_share",
                        glyph = CupertinoShareIcon,
                    ) { shareRecap() }
                }
            }

            item(key = "period") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            RecapPeriod.MONTH to R.string.recap_period_month,
                            RecapPeriod.QUARTER to R.string.recap_period_quarter,
                            RecapPeriod.YEAR to R.string.recap_period_year,
                            RecapPeriod.ALL to R.string.recap_period_all,
                        ).forEach { (value, labelRes) ->
                            FilterChip(
                                selected = period == value,
                                onClick = {
                                    periodName = value.name
                                    offset = 0
                                },
                                label = { Text(stringResource(labelRes), maxLines = 1, softWrap = false) },
                                shape = Capsule(),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.surfaceBright,
                                    selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.liquidStretch()
                                    .testTag("recap_period_${value.name.lowercase()}"),
                            )
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { if (offset > -120) offset-- },
                            enabled = period != RecapPeriod.ALL && offset > -120,
                            modifier = Modifier.liquidStretch(enabled = period != RecapPeriod.ALL && offset > -120).testTag("recap_prev"),
                        ) {
                            Icon(
                                CupertinoChevronLeftIcon,
                                contentDescription = stringResource(R.string.recap_previous),
                            )
                        }
                        Text(
                            periodLabel,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.weight(1f).testTag("recap_period_label"),
                        )
                        IconButton(
                            onClick = { if (offset < 0) offset++ },
                            enabled = period != RecapPeriod.ALL && offset < 0,
                            modifier = Modifier.liquidStretch(enabled = period != RecapPeriod.ALL && offset < 0).testTag("recap_next"),
                        ) {
                            Icon(
                                CupertinoChevronRightIcon,
                                contentDescription = stringResource(R.string.recap_next),
                            )
                        }
                    }
                }
            }

            item(key = "hero") {
                RecapHero(
                    summary = summary,
                    streakCurrent = streak.current,
                    onPlayStory = {
                        val songs = summary.topSongs.map { it.entry.song }
                        if (songs.isNotEmpty()) vm.play(songs, 0)
                        storyOpen = true
                    },
                    onShare = { shareRecap() },
                )
            }

            if (summary.isEmpty) {
                item(key = "empty") {
                    StatCard("recap_empty") {
                        Text(
                            stringResource(R.string.recap_empty_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            stringResource(R.string.recap_empty_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                item(key = "moments") {
                    StatCard("recap_moments") {
                        Text(
                            stringResource(R.string.recap_moments_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        summary.moments.forEachIndexed { index, moment ->
                            MomentRow(
                                moment = moment,
                                locale = locale,
                                zone = zone,
                                isLast = index == summary.moments.lastIndex,
                            ) { vm.playSong(moment.entry.song) }
                        }
                    }
                }

                item(key = "genre") {
                    StatCard("recap_genre") {
                        Text(
                            stringResource(R.string.recap_genre_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        summary.genres.take(5).forEachIndexed { index, share ->
                            Column(
                                Modifier.testTag("recap_genre_$index"),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(Modifier.fillMaxWidth()) {
                                    Text(
                                        genreLabelText(share.label),
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        stringResource(R.string.percent_value, share.percent),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = EmberOrange,
                                    )
                                }
                                AnimatedBar(
                                    fraction = share.percent / 100f,
                                    testTag = "recap_genre_bar_$index",
                                )
                            }
                        }
                        if (!summary.genresAreReal) {
                            Text(
                                stringResource(R.string.recap_genre_source_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("recap_genre_note"),
                            )
                        }
                    }
                }

                item(key = "persona") {
                    StatCard("recap_persona") {
                        Text(
                            stringResource(R.string.recap_persona_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            stringResource(personaNameRes(summary.persona.kind)),
                            style = MaterialTheme.typography.headlineMedium,
                            color = EmberOrange, fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.testTag("recap_persona_name"),
                        )
                        Text(
                            stringResource(personaBodyRes(summary.persona.kind)),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            summary.persona.dominantHour?.let { hour ->
                                StatChip(
                                    stringResource(
                                        R.string.recap_persona_reason_hour, hourText(hour, locale),
                                    ),
                                    "recap_persona_hour",
                                )
                            }
                            StatChip(
                                stringResource(
                                    R.string.recap_persona_reason_repeat,
                                    String.format(locale, "%.1f", summary.persona.playsPerSong),
                                ),
                                "recap_persona_repeat",
                            )
                            StatChip(
                                stringResource(R.string.streak_days, streak.current),
                                "recap_persona_streak", Icons.Rounded.LocalFireDepartment,
                            )
                        }
                    }
                }

                item(key = "top") {
                    StatCard("recap_top") {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.recap_top_title),
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.weight(1f),
                            )
                            FilterChip(
                                selected = !topArtistsMode,
                                onClick = { topArtistsMode = false },
                                label = { Text(stringResource(R.string.recap_top_songs)) },
                                shape = Capsule(),
                                modifier = Modifier.liquidStretch().testTag("recap_top_toggle_songs"),
                            )
                            Spacer(Modifier.width(8.dp))
                            FilterChip(
                                selected = topArtistsMode,
                                onClick = { topArtistsMode = true },
                                label = { Text(stringResource(R.string.recap_top_artists)) },
                                shape = Capsule(),
                                modifier = Modifier.liquidStretch().testTag("recap_top_toggle_artists"),
                            )
                        }
                        if (!topArtistsMode) {
                            summary.topSongs.take(5).forEachIndexed { index, ranked ->
                                TopRow(
                                    rank = index + 1,
                                    song = ranked.entry.song,
                                    title = ranked.entry.song.title,
                                    subtitle = stringResource(
                                        R.string.recap_top_song_subtitle,
                                        ranked.entry.playCount,
                                        listeningDurationText(ranked.estimatedMs),
                                        dateText(
                                            ListeningStats.localDateTime(
                                                ranked.entry.playedAt, zone,
                                            ).toLocalDate(),
                                            locale,
                                        ),
                                    ),
                                    barFraction = ranked.barFraction,
                                    testTag = "recap_top_song_$index",
                                ) { vm.playSong(ranked.entry.song) }
                            }
                            Button(
                                onClick = {
                                    vm.play(summary.topSongs.map { it.entry.song }, 0)
                                },
                                modifier = Modifier.liquidStretch().fillMaxWidth().testTag("recap_play_all"),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.recap_play_all))
                            }
                        } else {
                            summary.topArtists.take(5).forEachIndexed { index, artist ->
                                TopRow(
                                    rank = index + 1,
                                    song = artist.representative,
                                    title = artist.name,
                                    subtitle = stringResource(
                                        R.string.recap_top_artist_subtitle,
                                        artist.totalPlays, artist.songCount,
                                        listeningDurationText(artist.estimatedMs),
                                    ),
                                    barFraction = artist.barFraction,
                                    testTag = "recap_top_artist_$index",
                                ) {
                                    val songs = summary.entries
                                        .filter { it.song.artist.trim() == artist.name }
                                        .sortedByDescending { it.playCount }
                                        .map { it.song }
                                    if (songs.isNotEmpty()) vm.play(songs, 0)
                                }
                            }
                            val topArtist = summary.topArtists.firstOrNull()
                            Button(
                                onClick = {
                                    if (topArtist != null) {
                                        val songs = summary.entries
                                            .filter { it.song.artist.trim() == topArtist.name }
                                            .sortedByDescending { it.playCount }
                                            .map { it.song }
                                        if (songs.isNotEmpty()) vm.play(songs, 0)
                                    }
                                },
                                enabled = topArtist != null,
                                modifier = Modifier.liquidStretch(enabled = topArtist != null).fillMaxWidth()
                                    .testTag("recap_play_artist_songs"),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.recap_play_artist_songs))
                            }
                        }
                    }
                }
            }

            item(key = "note") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(
                            if (period == RecapPeriod.ALL) R.string.recap_estimate_all_note
                            else R.string.recap_estimate_window_note,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("recap_estimate_note"),
                    )
                    if (summary.unknownDurationSongs > 0) {
                        Text(
                            stringResource(
                                R.string.you_unknown_duration_note,
                                summary.unknownDurationSongs,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Story slides up over the recap and back down on close;
        // predictive back closes the story first.
        val storyPredictiveBack = predictiveBackModifier(
            enabled = storyOpen && !summary.isEmpty,
        ) { storyOpen = false }
        AnimatedDetailOverlay(
            visible = storyOpen && !summary.isEmpty,
            modifier = Modifier.fillMaxSize().then(storyPredictiveBack),
        ) {
            RecapStory(
                summary = summary,
                periodLabel = periodLabel,
                locale = locale,
                onClose = { storyOpen = false },
                onShare = { shareRecap() },
            )
        }
    }
}

@Composable
private fun periodLabelText(summary: ListeningSummary, locale: Locale): String {
    val window = summary.window
    val start = window.start
    return when (window.period) {
        RecapPeriod.ALL -> stringResource(R.string.recap_all_label)
        RecapPeriod.MONTH -> start?.format(
            DateTimeFormatter.ofPattern("MMMM yyyy", locale),
        ).orEmpty()
        RecapPeriod.QUARTER -> stringResource(
            R.string.recap_quarter_label, window.quarter ?: 1, start?.year ?: 0,
        )
        RecapPeriod.YEAR -> (start?.year ?: 0).toString()
    }
}

@Composable
private fun RecapHero(
    summary: ListeningSummary,
    streakCurrent: Int,
    onPlayStory: () -> Unit,
    onShare: () -> Unit,
) {
    val reduceMotion = LocalReduceMotion.current
    val animatedMinutes by animateFloatAsState(
        targetValue = summary.minutes.toFloat(),
        animationSpec = if (reduceMotion) tween(0)
            else spring(dampingRatio = 0.9f, stiffness = 90f),
        label = "recapMinutes",
    )
    val heroBrush = remember {
        Brush.linearGradient(listOf(Color(0xFF6E2411), TonalSurfaceContainer, TonalGround))
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedRectangle(24.dp))
            .background(heroBrush)
            .padding(20.dp)
            .testTag("recap_hero"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                animatedMinutes.toLong().toString(),
                style = MaterialTheme.typography.displayLarge.copy(
                    fontSize = 56.sp, lineHeight = 60.sp,
                ),
                color = TonalInk, fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.testTag("recap_minutes"),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.recap_minutes_label),
                style = MaterialTheme.typography.titleMedium, color = TonalCopper,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            HeroStat(summary.songCount.toString(), stringResource(R.string.recap_songs),
                "recap_stat_songs")
            HeroStat(summary.artistCount.toString(), stringResource(R.string.recap_artists),
                "recap_stat_artists")
            HeroStat(summary.musicDays.toString(), stringResource(R.string.recap_music_days),
                "recap_stat_days")
        }
        Surface(
            shape = Capsule(), color = Color.White.copy(alpha = 0.10f),
            modifier = Modifier.testTag("recap_streak_chip"),
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Rounded.LocalFireDepartment, contentDescription = null,
                    tint = TonalCopper, modifier = Modifier.size(18.dp),
                )
                Text(
                    stringResource(R.string.streak_days, streakCurrent),
                    style = MaterialTheme.typography.labelLarge, color = TonalInk,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onPlayStory,
                enabled = !summary.isEmpty,
                colors = ButtonDefaults.buttonColors(
                    containerColor = TonalCopper, contentColor = TonalOnCopper,
                ),
                modifier = Modifier.liquidStretch(enabled = !summary.isEmpty).weight(1f).testTag("recap_play_story"),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.recap_play_story))
            }
            OutlinedButton(
                onClick = onShare,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TonalInk),
                modifier = Modifier.liquidStretch().weight(1f).testTag("recap_share_button"),
            ) {
                Icon(CupertinoShareIcon, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.recap_share))
            }
        }
    }
}

@Composable
private fun HeroStat(value: String, label: String, testTag: String) {
    Column(Modifier.testTag(testTag)) {
        Text(
            value, style = MaterialTheme.typography.headlineMedium,
            color = TonalInk, fontWeight = FontWeight.ExtraBold,
        )
        Text(label, style = MaterialTheme.typography.bodyMedium, color = TonalMuted)
    }
}

@Composable
private fun MomentRow(
    moment: Moment,
    locale: Locale,
    zone: ZoneId,
    isLast: Boolean,
    onClick: () -> Unit,
) {
    val dateTime = ListeningStats.localDateTime(moment.entry.playedAt, zone)
    Row(Modifier.fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(14.dp).clip(CircleShape).background(EmberOrange)
                    .testTag("recap_moment_dot_${moment.kind.name.lowercase()}"),
            )
            if (!isLast) {
                Box(
                    Modifier.width(2.dp).height(64.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(
            Modifier.liquidStretch().weight(1f).clip(RoundedRectangle(18.dp))
                .glassTap { onClick() }
                .padding(bottom = 14.dp)
                .testTag("recap_moment_${moment.kind.name.lowercase()}"),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(momentLabelRes(moment.kind)),
                    style = MaterialTheme.typography.titleMedium, color = EmberOrange,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    dateText(dateTime.toLocalDate(), locale) + " · " +
                        hourText(dateTime.hour, locale),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Artwork(moment.entry.song, Modifier.size(48.dp), corner = 14, requestPx = 192)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        moment.entry.song.title, style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        moment.entry.song.artist.ifBlank {
                            stringResource(R.string.unknown_artist)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.play),
                    tint = EmberOrange,
                )
            }
            Text(
                momentBodyText(moment),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun momentLabelRes(kind: MomentKind): Int = when (kind) {
    MomentKind.OPENING -> R.string.recap_moment_opening
    MomentKind.DISCOVERY -> R.string.recap_moment_discovery
    MomentKind.REPEAT -> R.string.recap_moment_repeat
    MomentKind.LATE_NIGHT -> R.string.recap_moment_late_night
    MomentKind.LOYAL_FRIEND -> R.string.recap_moment_loyal
}

@Composable
private fun momentBodyText(moment: Moment): String = when (moment.kind) {
    MomentKind.OPENING -> stringResource(R.string.recap_moment_opening_body)
    MomentKind.DISCOVERY -> stringResource(R.string.recap_moment_discovery_body)
    MomentKind.REPEAT -> stringResource(
        R.string.recap_moment_repeat_body, moment.entry.playCount,
    )
    MomentKind.LATE_NIGHT -> stringResource(R.string.recap_moment_late_night_body)
    MomentKind.LOYAL_FRIEND -> stringResource(R.string.recap_moment_loyal_body, moment.artist)
}

@Composable
private fun genreLabelText(label: GenreLabel): String = when (label) {
    is GenreLabel.Known -> label.name
    is GenreLabel.SourceCategory -> stringResource(
        when (label.source) {
            SongSource.YOUTUBE -> R.string.recap_source_youtube
            SongSource.LOCAL -> R.string.recap_source_local
            SongSource.DOWNLOAD -> R.string.recap_source_download
        },
    )
    GenreLabel.Unknown -> stringResource(R.string.recap_genre_unknown)
}

private fun personaNameRes(kind: PersonaKind): Int = when (kind) {
    PersonaKind.NIGHT_OWL -> R.string.recap_persona_night_owl
    PersonaKind.DAWN_CHORUS -> R.string.recap_persona_dawn
    PersonaKind.DAYTIME_DRIVER -> R.string.recap_persona_daytime
    PersonaKind.EVENING_WIND_DOWN -> R.string.recap_persona_evening
    PersonaKind.REPEAT_LOVER -> R.string.recap_persona_repeat
    PersonaKind.EXPLORER -> R.string.recap_persona_explorer
    PersonaKind.STEADY_FLAME -> R.string.recap_persona_steady
    PersonaKind.CASUAL_LISTENER -> R.string.recap_persona_casual
}

private fun personaBodyRes(kind: PersonaKind): Int = when (kind) {
    PersonaKind.NIGHT_OWL -> R.string.recap_persona_night_owl_body
    PersonaKind.DAWN_CHORUS -> R.string.recap_persona_dawn_body
    PersonaKind.DAYTIME_DRIVER -> R.string.recap_persona_daytime_body
    PersonaKind.EVENING_WIND_DOWN -> R.string.recap_persona_evening_body
    PersonaKind.REPEAT_LOVER -> R.string.recap_persona_repeat_body
    PersonaKind.EXPLORER -> R.string.recap_persona_explorer_body
    PersonaKind.STEADY_FLAME -> R.string.recap_persona_steady_body
    PersonaKind.CASUAL_LISTENER -> R.string.recap_persona_casual_body
}

@Composable
private fun TopRow(
    rank: Int,
    song: Song,
    title: String,
    subtitle: String,
    barFraction: Float,
    testTag: String,
    onClick: () -> Unit,
) {
    Column(
        Modifier.liquidStretch().fillMaxWidth().clip(RoundedRectangle(18.dp))
            .glassTap { onClick() }
            .padding(vertical = 6.dp)
            .testTag(testTag),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                rank.toString(),
                style = MaterialTheme.typography.headlineSmall,
                color = EmberOrange, fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.width(34.dp),
            )
            Artwork(song, Modifier.size(52.dp), corner = 15, requestPx = 192)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title, style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.play),
                tint = EmberOrange,
            )
        }
        Box(Modifier.padding(start = 34.dp)) {
            AnimatedBar(fraction = barFraction, testTag = testTag + "_bar")
        }
    }
}

private data class StorySlide(
    val title: String,
    val headline: String,
    val body: String,
    val song: Song? = null,
)

/** Animated recap story: auto-advances unless reduce-motion is on. */
@Composable
private fun RecapStory(
    summary: ListeningSummary,
    periodLabel: String,
    locale: Locale,
    onClose: () -> Unit,
    onShare: () -> Unit,
) {
    val reduceMotion = LocalReduceMotion.current
    val topSong = summary.topSongs.firstOrNull()?.entry?.song
    val genre = summary.genres.firstOrNull()
    val momentLabels = mutableListOf<String>()
    for (moment in summary.moments) momentLabels += stringResource(momentLabelRes(moment.kind))
    val slides: ImmutableList<StorySlide> = listOf(
        StorySlide(
            title = periodLabel,
            headline = stringResource(
                R.string.recap_story_minutes, listeningDurationText(summary.estimatedMs),
            ),
            body = stringResource(
                R.string.recap_share_text,
                listeningDurationText(summary.estimatedMs),
                summary.songCount, summary.musicDays,
            ),
        ),
        StorySlide(
            title = stringResource(R.string.recap_story_top_song),
            headline = topSong?.title.orEmpty(),
            body = topSong?.artist.orEmpty(),
            song = topSong,
        ),
        StorySlide(
            title = stringResource(R.string.recap_story_genre_persona),
            headline = stringResource(personaNameRes(summary.persona.kind)),
            body = genre?.let {
                genreLabelText(it.label) + " · " +
                    stringResource(R.string.percent_value, it.percent)
            }.orEmpty(),
        ),
        StorySlide(
            title = stringResource(R.string.recap_story_moments),
            headline = momentLabels.joinToString(" · "),
            body = summary.pattern.dominantHour?.let { hour ->
                stringResource(
                    R.string.you_pattern_dominant_hour,
                    hourText(hour, locale), summary.pattern.dominantPercent,
                )
            }.orEmpty(),
        ),
    ).toImmutableList()
    var slideIndex by rememberSaveable { mutableIntStateOf(0) }
    val prevDescription = stringResource(R.string.previous)
    val nextDescription = stringResource(R.string.next)
    LaunchedEffect(slideIndex, reduceMotion) {
        if (!reduceMotion) {
            delay(3_500)
            if (slideIndex < slides.lastIndex) slideIndex++ else onClose()
        }
    }

    val storyPalette = listOf(Color(0xFF6E2411), Color(0xFF4A2410), TonalSurfaceHigh, Color(0xFF3A1E12))
    val slideAccentBg = storyPalette[slideIndex % storyPalette.size]
    val storyBrush = remember(slideAccentBg) {
        Brush.verticalGradient(listOf(slideAccentBg, TonalGround))
    }
    Box(
        Modifier.fillMaxSize()
            .background(storyBrush)
            .statusBarsPadding()
            .testTag("recap_story"),
    ) {
        Column(
            Modifier.fillMaxSize().padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().testTag("recap_story_progress"),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                slides.indices.forEach { index ->
                    Box(
                        Modifier.weight(1f).height(5.dp).clip(Capsule())
                            .background(
                                if (index <= slideIndex) Color.White
                                else Color.White.copy(alpha = 0.35f),
                            ),
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.recap_title),
                    style = MaterialTheme.typography.titleLarge, color = Color.White,
                    fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onShare, modifier = Modifier.liquidStretch().testTag("recap_story_share")) {
                    Icon(
                        CupertinoShareIcon,
                        contentDescription = stringResource(R.string.recap_share),
                        tint = Color.White,
                    )
                }
                IconButton(onClick = onClose, modifier = Modifier.liquidStretch().testTag("recap_story_close")) {
                    Icon(
                        CupertinoCloseIcon, contentDescription = stringResource(R.string.close),
                        tint = Color.White,
                    )
                }
            }
            AnimatedContent(
                targetState = slideIndex,
                transitionSpec = {
                    if (reduceMotion) {
                        fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    } else {
                        (slideInHorizontally { it / 3 } + fadeIn()) togetherWith
                            (slideOutHorizontally { -it / 3 } + fadeOut())
                    }
                },
                label = "recapStorySlide",
                modifier = Modifier.weight(1f),
            ) { index ->
                val slide = slides[index]
                Column(
                    Modifier.fillMaxSize().testTag("recap_story_slide_$index"),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    slide.song?.let { song ->
                        Artwork(song, Modifier.size(220.dp), corner = 32, requestPx = 640)
                        Spacer(Modifier.height(26.dp))
                    }
                    Text(
                        slide.title, style = MaterialTheme.typography.titleLarge,
                        color = Color.White.copy(alpha = 0.85f),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        slide.headline, style = MaterialTheme.typography.displaySmall,
                        color = Color.White, fontWeight = FontWeight.ExtraBold,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        slide.body, style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                    )
                }
            }
            Text(
                stringResource(R.string.recap_story_tap_next),
                style = MaterialTheme.typography.bodyMedium, color = Color.White,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
        // Tap zones: left = previous, right = next.
        Row(Modifier.fillMaxSize().padding(top = 150.dp, bottom = 70.dp)) {
            Box(
                Modifier.liquidStretch().weight(1f).fillMaxSize()
                    .glassTap {
                        if (slideIndex > 0) slideIndex--
                    }
                    .semantics {
                        contentDescription = prevDescription
                    }
                    .testTag("recap_story_prev"),
            )
            Box(
                Modifier.liquidStretch().weight(1f).fillMaxSize()
                    .glassTap {
                        if (slideIndex < slides.lastIndex) slideIndex++ else onClose()
                    }
                    .semantics {
                        contentDescription = nextDescription
                    }
                    .testTag("recap_story_next"),
            )
        }
    }
}

/** Recap poster bitmap shared through [ShareRender] file sharing. */
private fun renderRecapBitmap(
    title: String,
    periodLabel: String,
    minutes: Long,
    minutesLabel: String,
    statsLine: String,
    topSongTitle: String,
    topSongArtist: String,
    genreText: String,
    personaText: String,
): Bitmap {
    val width = 1080
    val height = 1350
    val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    ShareRender.drawBackdrop(canvas, width, height, android.graphics.Color.rgb(255, 45, 0))
    val margin = width * 0.09f
    var y = height * 0.14f
    y = ShareRender.drawWrapped(
        canvas, title, margin, y, width - margin * 2,
        ShareRender.textPaint(width * 0.07f, bold = true), 1,
    )
    y = ShareRender.drawWrapped(
        canvas, periodLabel, margin, y + height * 0.015f, width - margin * 2,
        ShareRender.textPaint(width * 0.042f, alpha = 220), 1,
    )
    y = ShareRender.drawWrapped(
        canvas, minutes.toString(), margin, y + height * 0.09f, width - margin * 2,
        ShareRender.textPaint(width * 0.20f, bold = true), 1,
    )
    y = ShareRender.drawWrapped(
        canvas, minutesLabel, margin, y, width - margin * 2,
        ShareRender.textPaint(width * 0.045f, alpha = 230), 1,
    )
    y = ShareRender.drawWrapped(
        canvas, statsLine, margin, y + height * 0.05f, width - margin * 2,
        ShareRender.textPaint(width * 0.038f, alpha = 220), 3,
    )
    if (topSongTitle.isNotBlank()) {
        y = ShareRender.drawWrapped(
            canvas, topSongTitle, margin, y + height * 0.05f, width - margin * 2,
            ShareRender.textPaint(width * 0.055f, bold = true), 2,
        )
        y = ShareRender.drawWrapped(
            canvas, topSongArtist, margin, y, width - margin * 2,
            ShareRender.textPaint(width * 0.04f, alpha = 215), 1,
        )
    }
    val footer = listOf(genreText, personaText).filter { it.isNotBlank() }
        .joinToString(" · ")
    if (footer.isNotBlank()) {
        ShareRender.drawWrapped(
            canvas, footer, margin, height - height * 0.12f, width - margin * 2,
            ShareRender.textPaint(width * 0.042f, bold = true, alpha = 235), 2,
        )
    }
    ShareRender.drawWatermark(canvas, width, height)
    return bitmap
}
