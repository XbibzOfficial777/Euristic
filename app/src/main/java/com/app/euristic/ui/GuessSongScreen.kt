package com.app.euristic.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.R
import com.app.euristic.data.GuessGame
import com.app.euristic.data.Song
import com.app.euristic.data.YouLocalStore
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

private enum class SnippetState { IDLE, LOADING, PLAYING, DONE, FAILED }

/**
 * Tebak Lagu: guess a song from your own collection by a 1-second
 * snippet. Koleksiku is endless; Tantangan Harian is a deterministic
 * 5-round set for the local date. Score and streak persist locally via
 * [YouLocalStore]. The snippet stays under the playback record-play
 * threshold, so guessing does not inflate listening history.
 */
@Composable
fun GuessSongScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    initialDaily: Boolean = false,
    bottomPadding: PaddingValues = PaddingValues(bottom = 24.dp),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val history by vm.library.history.collectAsStateWithLifecycle()
    val playlists by vm.library.playlists.collectAsStateWithLifecycle()
    val localSongs by vm.localSongs.collectAsStateWithLifecycle()

    val pool = remember(favorites, history, playlists, localSongs) {
        (favorites + history.map { it.song } + playlists.flatMap { it.songs } + localSongs)
            .distinctBy { it.id }
    }
    val currentPool by rememberUpdatedState(pool)
    val today = remember { LocalDate.now(ZoneId.systemDefault()) }
    val dailyRounds = remember(pool.map { it.id }, today) {
        GuessGame.dailyRounds(pool, today)
    }

    var daily by rememberSaveable { mutableStateOf(initialDaily) }
    var progress by remember { mutableStateOf(YouLocalStore.guessProgress(context)) }
    var round by remember { mutableStateOf<GuessGame.Round?>(null) }
    var roundIndex by rememberSaveable { mutableIntStateOf(0) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var snippetState by remember { mutableStateOf(SnippetState.IDLE) }
    var finished by rememberSaveable { mutableStateOf(false) }
    var sessionScore by rememberSaveable { mutableIntStateOf(0) }
    var sessionCorrect by rememberSaveable { mutableIntStateOf(0) }
    var dailyAlreadyDone by remember {
        mutableStateOf(
            progress.dailyEpochDay == today.toEpochDay() &&
                progress.dailyRounds >= GuessGame.DAILY_ROUNDS,
        )
    }
    var snippetJob by remember { mutableStateOf<Job?>(null) }
    var lastAnswerId by remember { mutableStateOf<String?>(null) }

    fun pauseSnippet(answerId: String?) {
        val state = vm.playerState.value
        if (answerId != null && state.current?.id == answerId && state.isPlaying) {
            vm.player.togglePlayPause()
        }
    }

    fun stopSnippet() {
        snippetJob?.cancel()
        snippetJob = null
        pauseSnippet(round?.answer?.id)
    }

    fun startDaily() {
        roundIndex = 0
        sessionScore = 0
        sessionCorrect = 0
        finished = false
        selectedId = null
        snippetState = SnippetState.IDLE
        round = dailyRounds.firstOrNull()
    }

    fun startCollectionRound() {
        selectedId = null
        snippetState = SnippetState.IDLE
        finished = false
        val seed = System.currentTimeMillis() + roundIndex * 977L
        round = GuessGame.round(currentPool, seed, excludeId = lastAnswerId)
        roundIndex++
    }

    // (Re)start when the mode changes or the pool first becomes usable.
    LaunchedEffect(daily, pool.size >= 2) {
        stopSnippet()
        if (pool.size >= 2) {
            if (daily) startDaily() else {
                roundIndex = 0
                sessionScore = 0
                sessionCorrect = 0
                startCollectionRound()
            }
        } else {
            round = null
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            snippetJob?.cancel()
            val state = vm.playerState.value
            if (snippetState == SnippetState.PLAYING ||
                snippetState == SnippetState.LOADING
            ) {
                if (state.current?.id == round?.answer?.id && state.isPlaying) {
                    vm.player.togglePlayPause()
                }
            }
        }
    }

    fun playSnippet() {
        val answer = round?.answer ?: return
        snippetJob?.cancel()
        snippetState = SnippetState.LOADING
        snippetJob = scope.launch {
            vm.playSong(answer)
            var ready = false
            var attempts = 0
            while (!ready && attempts < 100) {
                val state = vm.playerState.value
                if (state.current?.id == answer.id && state.isPlaying) {
                    ready = true
                } else {
                    delay(100)
                    attempts++
                }
            }
            val state = vm.playerState.value
            if (!ready && !(state.current?.id == answer.id && state.isPlaying)) {
                snippetState = SnippetState.FAILED
                pauseSnippet(answer.id)
                return@launch
            }
            val duration = vm.playerState.value.durationMs
                .takeIf { it > 0 } ?: answer.durationMs
            val start = GuessGame.snippetStartMs(
                duration, answer.id.hashCode().toLong() + roundIndex,
            )
            if (start > 0) {
                vm.player.seekTo(start)
                delay(150)
            }
            val afterSeek = vm.playerState.value
            if (afterSeek.current?.id == answer.id && !afterSeek.isPlaying) {
                vm.player.togglePlayPause()
            }
            snippetState = SnippetState.PLAYING
            delay(1_000)
            pauseSnippet(answer.id)
            snippetState = SnippetState.DONE
        }
    }

    fun answer(choice: Song) {
        val currentRound = round ?: return
        if (selectedId != null || finished) return
        stopSnippet()
        selectedId = choice.id
        lastAnswerId = currentRound.answer.id
        val correct = choice.id == currentRound.answer.id
        val points = if (correct) GuessGame.POINTS_PER_CORRECT else 0
        sessionScore += points
        if (correct) sessionCorrect++
        progress = YouLocalStore.recordGuess(
            context = context,
            correct = correct,
            points = points,
            daily = daily && !dailyAlreadyDone,
            todayEpochDay = today.toEpochDay(),
        )
        snippetState = SnippetState.IDLE
    }

    fun next() {
        stopSnippet()
        if (daily) {
            if (roundIndex >= dailyRounds.lastIndex) {
                finished = true
                dailyAlreadyDone = true
                selectedId = null
            } else {
                roundIndex++
                selectedId = null
                snippetState = SnippetState.IDLE
                round = dailyRounds.getOrNull(roundIndex)
            }
        } else {
            startCollectionRound()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("guess_screen"),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp, top = 12.dp,
            bottom = bottomPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "header") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { stopSnippet(); onBack() },
                    modifier = Modifier.liquidStretch().testTag("guess_back"),
                ) {
                    Icon(
                        CupertinoBackIcon,
                        contentDescription = stringResource(R.string.back),
                    )
                }
                Text(
                    stringResource(R.string.guess_title),
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.weight(1f),
                )
                StatChip(
                    stringResource(R.string.you_guess_score, progress.totalScore),
                    "guess_score",
                )
            }
        }

        item(key = "modes") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !daily,
                    onClick = { daily = false },
                    label = { Text(stringResource(R.string.guess_mode_collection)) },
                    shape = Capsule(),
                    modifier = Modifier.liquidStretch().testTag("guess_mode_collection"),
                )
                FilterChip(
                    selected = daily,
                    onClick = { daily = true },
                    label = { Text(stringResource(R.string.guess_mode_daily)) },
                    shape = Capsule(),
                    modifier = Modifier.liquidStretch().testTag("guess_mode_daily"),
                )
            }
        }

        item(key = "progress") {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatChip(
                    stringResource(R.string.you_guess_streak, progress.currentStreak),
                    "guess_streak", Icons.Rounded.LocalFireDepartment,
                )
                StatChip(
                    stringResource(R.string.guess_best_streak, progress.bestStreak),
                    "guess_best_streak", Icons.Rounded.EmojiEvents,
                )
                if (daily && dailyRounds.isNotEmpty() && !finished) {
                    StatChip(
                        stringResource(
                            R.string.guess_round_label,
                            roundIndex + 1, dailyRounds.size,
                        ),
                        "guess_round_label",
                    )
                }
            }
        }

        if (pool.size < 2 || (round == null && !finished)) {
            item(key = "empty") {
                StatCard("guess_empty") {
                    Icon(
                        Icons.Rounded.MusicNote, contentDescription = null,
                        tint = EmberOrange, modifier = Modifier.size(44.dp),
                    )
                    Text(
                        stringResource(R.string.guess_empty_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        stringResource(R.string.guess_empty_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else if (finished) {
            item(key = "result") {
                StatCard("guess_result") {
                    Icon(
                        Icons.Rounded.EmojiEvents, contentDescription = null,
                        tint = EmberOrange, modifier = Modifier.size(48.dp),
                    )
                    Text(
                        stringResource(
                            R.string.guess_daily_result,
                            sessionScore, sessionCorrect, dailyRounds.size,
                        ),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.testTag("guess_daily_result"),
                    )
                    Button(
                        onClick = { startDaily() },
                        modifier = Modifier.liquidStretch().fillMaxWidth().testTag("guess_play_again"),
                    ) {
                        Icon(Icons.Rounded.Replay, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.guess_play_again))
                    }
                }
            }
        } else {
            val currentRound = round ?: return@LazyColumn
            val answered = selectedId != null
            item(key = "artwork") {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (answered) {
                        Artwork(
                            currentRound.answer, Modifier.size(220.dp), corner = 32,
                            requestPx = 640,
                        )
                    } else {
                        Box(
                            Modifier.size(220.dp).clip(RoundedRectangle(32.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(EmberRed, EmberOrange, EmberYellow),
                                    ),
                                )
                                .testTag("guess_artwork_hidden"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Rounded.MusicNote, contentDescription = null,
                                    tint = Color.White, modifier = Modifier.size(72.dp),
                                )
                                Text(
                                    "?",
                                    style = MaterialTheme.typography.displayMedium,
                                    color = Color.White, fontWeight = FontWeight.ExtraBold,
                                )
                            }
                        }
                    }
                    Text(
                        stringResource(R.string.guess_which_song),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Button(
                        onClick = { playSnippet() },
                        enabled = snippetState != SnippetState.LOADING &&
                            snippetState != SnippetState.PLAYING,
                        modifier = Modifier.liquidStretch(enabled = snippetState != SnippetState.LOADING &&
                            snippetState != SnippetState.PLAYING).fillMaxWidth().height(58.dp)
                            .testTag("guess_play_snippet"),
                    ) {
                        if (snippetState == SnippetState.LOADING) {
                            CircularProgressIndicator(
                                Modifier.size(22.dp), strokeWidth = 3.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(R.string.guess_loading_snippet))
                        } else {
                            Icon(
                                if (snippetState == SnippetState.DONE) Icons.Rounded.Replay
                                else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                stringResource(
                                    if (snippetState == SnippetState.DONE) {
                                        R.string.guess_replay_snippet
                                    } else {
                                        R.string.guess_play_snippet
                                    },
                                ),
                            )
                        }
                    }
                    if (snippetState == SnippetState.FAILED) {
                        Text(
                            stringResource(R.string.guess_snippet_failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("guess_snippet_failed"),
                        )
                    }
                }
            }

            item(key = "choices") {
                Column(
                    Modifier.testTag("guess_choices"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    currentRound.choices.forEachIndexed { index, choice ->
                        val isAnswer = choice.id == currentRound.answer.id
                        val isSelected = choice.id == selectedId
                        val container = when {
                            answered && isAnswer -> GlassGreen
                            answered && isSelected -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                        val content = when {
                            answered && (isAnswer || isSelected) -> Color.White
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        Button(
                            onClick = { answer(choice) },
                            enabled = !answered,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = container,
                                contentColor = content,
                                disabledContainerColor = container,
                                disabledContentColor = content,
                            ),
                            shape = RoundedRectangle(16.dp),
                            modifier = Modifier.liquidStretch(enabled = !answered).fillMaxWidth()
                                .semantics {
                                    contentDescription = choice.title + " · " + choice.artist
                                }
                                .testTag("guess_choice_$index"),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        choice.title, style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        choice.artist.ifBlank {
                                            stringResource(R.string.unknown_artist)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (answered && isAnswer) {
                                    Icon(CupertinoCheckIcon, contentDescription = null)
                                } else if (answered && isSelected) {
                                    Icon(CupertinoCloseIcon, contentDescription = null)
                                }
                            }
                        }
                    }
                }
            }

            if (answered) {
                item(key = "feedback") {
                    Column(
                        Modifier.testTag("guess_feedback"),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val correct = selectedId == currentRound.answer.id
                        Text(
                            if (correct) {
                                stringResource(
                                    R.string.guess_correct, GuessGame.POINTS_PER_CORRECT,
                                )
                            } else {
                                stringResource(
                                    R.string.guess_wrong, currentRound.answer.title,
                                )
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = if (correct) GlassGreen
                                else MaterialTheme.colorScheme.error,
                        )
                        Button(
                            onClick = { next() },
                            modifier = Modifier.liquidStretch().fillMaxWidth().height(54.dp)
                                .testTag("guess_next"),
                        ) {
                            Text(
                                stringResource(
                                    if (daily && roundIndex >= dailyRounds.lastIndex) {
                                        R.string.guess_finish
                                    } else {
                                        R.string.guess_next
                                    },
                                ),
                            )
                        }
                        OutlinedButton(
                            onClick = { vm.playSong(currentRound.answer) },
                            modifier = Modifier.liquidStretch().fillMaxWidth().testTag("guess_play_full"),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.play))
                        }
                    }
                }
            }
        }
    }
}
