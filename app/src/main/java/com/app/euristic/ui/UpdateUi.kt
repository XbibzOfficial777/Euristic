package com.app.euristic.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.BuildConfig
import com.app.euristic.R
import com.app.euristic.update.UpdateError
import com.app.euristic.update.UpdateManager
import com.app.euristic.update.UpdateState
import com.kyant.shapes.RoundedRectangle
import compose.icons.LucideIcons
import compose.icons.lucideicons.Download
import compose.icons.lucideicons.Info
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.util.Locale

/**
 * Entry point for opening the update sheet from outside the host
 * (About screen manual check, notification tap intent extra).
 * A monotonically increasing counter, not a boolean: every request is
 * a distinct event, and the host remembers the last handled counter
 * so an activity recreate never replays an old request.
 */
object UpdateUi {
    private val _openRequests = MutableStateFlow(0L)
    val openRequests: StateFlow<Long> = _openRequests.asStateFlow()

    fun requestOpen() {
        _openRequests.update { it + 1L }
    }
}

/**
 * Coarse projection of [UpdateState] for the sheet host: identity
 * changes only when the visible screen (or its version) changes, so
 * download progress ticks never recompose the host, the header, or
 * the changelog. The downloading leaf collects the full state itself.
 */
private sealed interface UpdateScreen {
    data object Idle : UpdateScreen
    data object Checking : UpdateScreen
    data object UpToDate : UpdateScreen
    data class Available(val version: String) : UpdateScreen
    data class Downloading(val version: String) : UpdateScreen
    data class Paused(val version: String) : UpdateScreen
    data class Downloaded(val version: String) : UpdateScreen
    data object Installing : UpdateScreen
    data class Failed(val error: UpdateError, val version: String?) : UpdateScreen
}

private fun UpdateState.toScreen(): UpdateScreen = when (this) {
    UpdateState.Idle -> UpdateScreen.Idle
    UpdateState.Checking -> UpdateScreen.Checking
    UpdateState.UpToDate -> UpdateScreen.UpToDate
    is UpdateState.Available -> UpdateScreen.Available(info.versionName)
    is UpdateState.Downloading -> UpdateScreen.Downloading(info.versionName)
    is UpdateState.Paused -> UpdateScreen.Paused(info.versionName)
    is UpdateState.Downloaded -> UpdateScreen.Downloaded(info.versionName)
    UpdateState.Installing -> UpdateScreen.Installing
    is UpdateState.Failed -> UpdateScreen.Failed(error, info?.versionName)
}

/**
 * Hosts the update sheet for the whole app. Place once at the root.
 *
 * Anti-spam contract:
 * - The sheet auto-opens at most once per version when an update
 *   becomes available, and once per version when its download is
 *   ready to install.
 * - Dismissing the "available" sheet (Later, close, or swipe) marks
 *   that version dismissed for the session; foreground re-checks and
 *   recompositions never reopen it.
 * - An explicit open request (manual check, notification tap) always
 *   opens the sheet, dismissed or not.
 * Session memory is [rememberSaveable]: it survives activity
 * recreation (language change) but not a fresh cold start.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun UpdateSheetHost(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val manager = remember(context) { UpdateManager.get(context) }
    val screen by remember(manager) {
        manager.state.map { it.toScreen() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = UpdateScreen.Idle,
    )
    val openRequests by UpdateUi.openRequests.collectAsStateWithLifecycle()

    var visible by rememberSaveable { mutableStateOf(false) }
    var dismissedVersion by rememberSaveable { mutableStateOf<String?>(null) }
    var autoShownVersion by rememberSaveable { mutableStateOf<String?>(null) }
    var readyShownVersion by rememberSaveable { mutableStateOf<String?>(null) }
    var handledOpenRequest by rememberSaveable { mutableStateOf(0L) }
    var notifDenied by rememberSaveable { mutableStateOf(false) }
    var showNotifRationale by rememberSaveable { mutableStateOf(false) }

    // Explicit requests always open; the handled counter stops a
    // recreate from replaying a request the user already dismissed.
    LaunchedEffect(openRequests) {
        if (openRequests > handledOpenRequest) {
            handledOpenRequest = openRequests
            visible = true
        }
    }
    // Realtime detection: open once per version, never on recompose
    // or foreground repeats of the same state.
    LaunchedEffect(screen) {
        when (val current = screen) {
            is UpdateScreen.Available -> {
                if (current.version != dismissedVersion &&
                    current.version != autoShownVersion
                ) {
                    autoShownVersion = current.version
                    visible = true
                }
            }
            is UpdateScreen.Downloaded -> {
                if (current.version != readyShownVersion) {
                    readyShownVersion = current.version
                    visible = true
                }
            }
            else -> Unit
        }
    }

    fun dismiss() {
        when (val current = screen) {
            is UpdateScreen.Available -> dismissedVersion = current.version
            is UpdateScreen.Downloaded -> readyShownVersion = current.version
            else -> Unit
        }
        visible = false
    }

    // Notification permission is explained before the system prompt;
    // denying it never blocks the download, it only hides progress.
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notifDenied = !granted
        manager.startDownload()
    }
    fun startDownloadWithNotifCheck() {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context, "android.permission.POST_NOTIFICATIONS",
            ) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            showNotifRationale = true
        } else {
            notifDenied = false
            manager.startDownload()
        }
    }

    if (showNotifRationale) {
        AlertDialog(
            containerColor = Color(0xFF14181B).copy(alpha = 0.88f),
            onDismissRequest = { showNotifRationale = false },
            title = { Text(stringResource(R.string.update_notif_permission_title)) },
            text = { Text(stringResource(R.string.update_notif_permission_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showNotifRationale = false
                        notifLauncher.launch("android.permission.POST_NOTIFICATIONS")
                    },
                    modifier = Modifier
                        .liquidStretch()
                        .heightIn(min = 48.dp)
                        .testTag("update_notif_allow"),
                ) { Text(stringResource(R.string.update_notif_permission_allow)) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showNotifRationale = false
                        notifDenied = true
                        manager.startDownload()
                    },
                    modifier = Modifier
                        .liquidStretch()
                        .heightIn(min = 48.dp)
                        .testTag("update_notif_skip"),
                ) { Text(stringResource(R.string.update_notif_permission_skip)) }
            },
            modifier = Modifier.testTag("update_notif_dialog"),
        )
    }

    if (!visible) return
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        containerColor = Color(0xFF14181B).copy(alpha = 0.82f),
        scrimColor = Color.Black.copy(alpha = 0.55f),
        onDismissRequest = { dismiss() },
        sheetState = sheetState,
        modifier = modifier.testTag("update_sheet"),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                // Separate dialog window: the root testTagsAsResourceId
                // does not reach in here (same fix as ShareSongSheet).
                .semantics { testTagsAsResourceId = true }
                .heightIn(
                    max = with(LocalDensity.current) {
                        (LocalWindowInfo.current.containerSize.height * 0.92f).toDp()
                    },
                )
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            UpdateSheetHeader(screen = screen, onClose = { dismiss() })
            // State indication, not decoration: a short crossfade so
            // Available -> Downloading -> Downloaded reads as one
            // surface changing state. Reduce-motion gets no fade.
            val reduceMotion = LocalReduceMotion.current
            AnimatedContent(
                targetState = screen,
                transitionSpec = {
                    val enterMs = if (reduceMotion) 0 else 200
                    val exitMs = if (reduceMotion) 0 else 150
                    fadeIn(tween(enterMs)) togetherWith fadeOut(tween(exitMs))
                },
                label = "updateSheetState",
            ) { current ->
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (current) {
                        UpdateScreen.Idle -> UpdateIdleContent(
                            onCheck = { manager.check(true) },
                        )
                        UpdateScreen.Checking -> UpdateCheckingContent()
                        UpdateScreen.UpToDate -> UpdateUpToDateContent(
                            onClose = { dismiss() },
                        )
                        is UpdateScreen.Available -> UpdateAvailableContent(
                            manager = manager,
                            onUpdateNow = { startDownloadWithNotifCheck() },
                            onLater = { dismiss() },
                        )
                        is UpdateScreen.Downloading -> UpdateProgressContent(
                            manager = manager,
                            paused = false,
                            notifDenied = notifDenied,
                        )
                        is UpdateScreen.Paused -> UpdateProgressContent(
                            manager = manager,
                            paused = true,
                            notifDenied = notifDenied,
                        )
                        is UpdateScreen.Downloaded -> UpdateDownloadedContent(
                            manager = manager,
                            version = current.version,
                            onLater = { dismiss() },
                        )
                        UpdateScreen.Installing -> UpdateInstallingContent()
                        is UpdateScreen.Failed -> UpdateFailedContent(
                            manager = manager,
                            error = current.error,
                            hasInfo = current.version != null,
                            onClose = { dismiss() },
                        )
                    }
                }
            }
            Spacer(Modifier.size(6.dp))
        }
    }
}

@Composable
private fun UpdateSheetHeader(screen: UpdateScreen, onClose: () -> Unit) {
    val failed = screen is UpdateScreen.Failed
    val icon: ImageVector = when (screen) {
        UpdateScreen.UpToDate, is UpdateScreen.Downloaded -> Icons.Rounded.CheckCircle
        is UpdateScreen.Failed -> LucideIcons.Info
        else -> LucideIcons.Download
    }
    val titleRes = when (screen) {
        UpdateScreen.Idle, UpdateScreen.Checking -> R.string.update_check
        UpdateScreen.UpToDate -> R.string.update_up_to_date
        is UpdateScreen.Available -> R.string.update_available_title
        is UpdateScreen.Downloading -> R.string.update_downloading_title
        is UpdateScreen.Paused -> R.string.update_paused_title
        is UpdateScreen.Downloaded -> R.string.update_downloaded_title
        UpdateScreen.Installing -> R.string.update_installing
        is UpdateScreen.Failed -> R.string.update_failed_title
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(RoundedRectangle(14.dp))
                .background(
                    if (failed) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (failed) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Text(
            stringResource(titleRes),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = onClose,
            modifier = Modifier.liquidStretch().testTag("update_close"),
        ) {
            Icon(
                Icons.Rounded.Close,
                contentDescription = stringResource(R.string.update_close),
            )
        }
    }
}

/** Primary/secondary action row; callers supply the buttons as slots. */
@Composable
private fun UpdateActionRow(
    modifier: Modifier = Modifier,
    secondary: (@Composable RowScope.() -> Unit)? = null,
    primary: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (secondary != null) secondary()
        primary()
    }
}

@Composable
private fun RowScope.UpdatePrimaryButton(
    text: String,
    testTag: String,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .liquidStretch()
            .weight(1f)
            .heightIn(min = 48.dp)
            .testTag(testTag),
    ) { Text(text) }
}

@Composable
private fun RowScope.UpdateSecondaryButton(
    text: String,
    testTag: String,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .liquidStretch()
            .heightIn(min = 48.dp)
            .testTag(testTag),
    ) { Text(text) }
}

@Composable
private fun UpdateBodyText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun UpdateIdleContent(onCheck: () -> Unit) {
    UpdateBodyText(stringResource(R.string.update_idle_text))
    UpdateBodyText(
        stringResource(R.string.update_current_version, BuildConfig.VERSION_NAME),
    )
    UpdateActionRow {
        UpdatePrimaryButton(
            text = stringResource(R.string.update_check),
            testTag = "update_check_now",
            onClick = onCheck,
        )
    }
}

@Composable
private fun UpdateCheckingContent() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(24.dp))
        Spacer(Modifier.width(14.dp))
        UpdateBodyText(stringResource(R.string.update_checking))
    }
}

@Composable
private fun UpdateUpToDateContent(onClose: () -> Unit) {
    UpdateBodyText(
        stringResource(R.string.update_current_version, BuildConfig.VERSION_NAME),
    )
    UpdateActionRow {
        UpdatePrimaryButton(
            text = stringResource(R.string.update_close),
            testTag = "update_done",
            onClick = onClose,
        )
    }
}

@Composable
private fun UpdateAvailableContent(
    manager: UpdateManager,
    onUpdateNow: () -> Unit,
    onLater: () -> Unit,
) {
    val state by manager.state.collectAsStateWithLifecycle()
    val info = (state as? UpdateState.Available)?.info ?: return
    val locale = LocalConfiguration.current.locales[0]
    Text(
        stringResource(R.string.app_name) + " " + info.versionName,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
    Text(
        stringResource(R.string.update_changelog_title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    UpdateChangelog(
        changelog = info.changelog,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 320.dp)
            .clip(RoundedRectangle(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .testTag("update_changelog"),
    )
    UpdateBodyText(
        stringResource(R.string.update_current_version, BuildConfig.VERSION_NAME) +
            " · " +
            stringResource(
                R.string.update_download_size,
                formatMegabytes(locale, info.sizeBytes),
            ),
    )
    UpdateActionRow(
        secondary = {
            UpdateSecondaryButton(
                text = stringResource(R.string.update_later),
                testTag = "update_later",
                onClick = onLater,
            )
        },
    ) {
        UpdatePrimaryButton(
            text = stringResource(R.string.update_now),
            testTag = "update_now",
            onClick = onUpdateNow,
        )
    }
}

/**
 * Downloading/paused leaf: the only place that collects the full
 * state, so progress ticks recompose just this small column. The
 * bar reads the animated value inside its progress lambda, deferring
 * the read past composition.
 */
@Composable
private fun UpdateProgressContent(
    manager: UpdateManager,
    paused: Boolean,
    notifDenied: Boolean,
) {
    val state by manager.state.collectAsStateWithLifecycle()
    val progress = when (val current = state) {
        is UpdateState.Downloading ->
            current.info to (current.downloadedBytes to current.totalBytes)
        is UpdateState.Paused ->
            current.info to (current.downloadedBytes to current.totalBytes)
        else -> return
    }
    val (info, bytes) = progress
    val (downloaded, total) = bytes
    val locale = LocalConfiguration.current.locales[0]
    val fraction = if (total > 0L) {
        (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val percent = (fraction * 100f).toInt()
    // Progress is constant motion: linear smoothing between engine
    // ticks, never eased (an eased bar lies about speed).
    val animatedFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = tween(durationMillis = 250, easing = LinearEasing),
        label = "updateProgress",
    )
    Text(
        stringResource(R.string.app_name) + " " + info.versionName,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
    LinearProgressIndicator(
        progress = { animatedFraction },
        modifier = Modifier.fillMaxWidth().testTag("update_progress"),
    )
    UpdateBodyText(
        stringResource(
            R.string.update_progress,
            percent,
            formatMegabytes(locale, downloaded),
            formatMegabytes(locale, total),
        ),
    )
    if (paused) {
        UpdateBodyText(stringResource(R.string.update_paused_text, percent))
    } else {
        UpdateBodyText(stringResource(R.string.update_download_background_note))
    }
    if (notifDenied) {
        UpdateBodyText(stringResource(R.string.update_notif_denied_note))
    }
    if (paused) {
        UpdateActionRow(
            secondary = {
                UpdateSecondaryButton(
                    text = stringResource(R.string.update_action_cancel),
                    testTag = "update_cancel",
                    onClick = { manager.cancelDownload() },
                )
            },
        ) {
            UpdatePrimaryButton(
                text = stringResource(R.string.update_action_resume),
                testTag = "update_resume",
                onClick = { manager.resumeDownload() },
            )
        }
    } else {
        UpdateActionRow(
            secondary = {
                UpdateSecondaryButton(
                    text = stringResource(R.string.update_action_cancel),
                    testTag = "update_cancel",
                    onClick = { manager.cancelDownload() },
                )
            },
        ) {
            UpdatePrimaryButton(
                text = stringResource(R.string.update_action_pause),
                testTag = "update_pause",
                onClick = { manager.pauseDownload() },
            )
        }
    }
}

@Composable
private fun UpdateDownloadedContent(
    manager: UpdateManager,
    version: String,
    onLater: () -> Unit,
) {
    val context = LocalContext.current
    UpdateBodyText(stringResource(R.string.update_downloaded_text, version))
    UpdateActionRow(
        secondary = {
            UpdateSecondaryButton(
                text = stringResource(R.string.update_later),
                testTag = "update_later",
                onClick = onLater,
            )
        },
    ) {
        UpdatePrimaryButton(
            text = stringResource(R.string.update_install),
            testTag = "update_install",
            onClick = { manager.install(context) },
        )
    }
}

@Composable
private fun UpdateInstallingContent() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(24.dp))
        Spacer(Modifier.width(14.dp))
        UpdateBodyText(stringResource(R.string.update_installing_note))
    }
}

@Composable
private fun UpdateFailedContent(
    manager: UpdateManager,
    error: UpdateError,
    hasInfo: Boolean,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    UpdateBodyText(stringResource(updateErrorTextRes(error)))
    if (error == UpdateError.INSTALL_PERMISSION) {
        // The fix lives in system settings; the retry installs again
        // once the user comes back with the permission granted.
        UpdateActionRow(
            secondary = {
                UpdateSecondaryButton(
                    text = stringResource(R.string.update_install),
                    testTag = "update_retry",
                    onClick = { manager.install(context) },
                )
            },
        ) {
            UpdatePrimaryButton(
                text = stringResource(R.string.update_open_install_settings),
                testTag = "update_open_settings",
                onClick = {
                    val _ = runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.fromParts("package", context.packageName, null),
                            ),
                        )
                    }
                },
            )
        }
    } else {
        UpdateActionRow(
            secondary = {
                UpdateSecondaryButton(
                    text = stringResource(R.string.update_close),
                    testTag = "update_failed_close",
                    onClick = onClose,
                )
            },
        ) {
            UpdatePrimaryButton(
                text = stringResource(R.string.update_retry),
                testTag = "update_retry",
                onClick = {
                    when (error) {
                        // The file on disk cannot be trusted or is
                        // incomplete: fetch it again.
                        UpdateError.SIZE_MISMATCH,
                        UpdateError.HASH_MISMATCH,
                        UpdateError.CANCELLED,
                        -> manager.startDownload()
                        UpdateError.INSTALL_FAILED ->
                            if (hasInfo) manager.install(context)
                            else manager.check(true)
                        // Everything else needs fresh release data
                        // before any download or install is retried.
                        else -> manager.check(true)
                    }
                },
            )
        }
    }
}

private fun updateErrorTextRes(error: UpdateError): Int = when (error) {
    UpdateError.NETWORK -> R.string.update_error_network
    UpdateError.NO_RELEASE -> R.string.update_error_no_release
    UpdateError.INVALID_METADATA -> R.string.update_error_invalid_metadata
    UpdateError.PRERELEASE -> R.string.update_error_prerelease
    UpdateError.NOT_NEWER -> R.string.update_error_not_newer
    UpdateError.NO_ASSET_FOR_ABI -> R.string.update_error_no_asset
    UpdateError.SIZE_MISMATCH -> R.string.update_error_size_mismatch
    UpdateError.HASH_MISMATCH -> R.string.update_error_hash_mismatch
    UpdateError.PACKAGE_MISMATCH -> R.string.update_error_package_mismatch
    UpdateError.VERSION_MISMATCH -> R.string.update_error_version_mismatch
    UpdateError.SIGNER_MISMATCH -> R.string.update_error_signer_mismatch
    UpdateError.UNTRUSTED_HOST -> R.string.update_error_untrusted_host
    UpdateError.INSTALL_PERMISSION -> R.string.update_error_install_permission
    UpdateError.INSTALL_FAILED -> R.string.update_error_install_failed
    UpdateError.CANCELLED -> R.string.update_error_cancelled
    UpdateError.UNKNOWN -> R.string.update_error_unknown
}

private fun formatMegabytes(locale: Locale, bytes: Long): String =
    "%.1f".format(locale, bytes.coerceAtLeast(0L) / 1_048_576.0)

// ---- Changelog: full GitHub release notes, rendered in-app ----

private enum class ChangelogKind { HEADING, BULLET, TEXT }

private data class ChangelogLine(
    val kind: ChangelogKind,
    val text: AnnotatedString,
)

/**
 * Lightweight markdown for release notes: headings, bullets, bold,
 * inline code and links (link text only; the user is never sent to
 * GitHub to read what changed). Parsed once per changelog text.
 */
private fun parseChangelog(changelog: String): List<ChangelogLine> {
    val lines = mutableListOf<ChangelogLine>()
    for (raw in changelog.lineSequence()) {
        val line = raw.trim()
        if (line.isEmpty()) continue
        when {
            line.startsWith("#") -> {
                val text = line.trimStart('#').trim()
                if (text.isNotEmpty()) {
                    lines += ChangelogLine(ChangelogKind.HEADING, inlineMarkdown(text))
                }
            }
            line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• ") ->
                lines += ChangelogLine(
                    ChangelogKind.BULLET,
                    inlineMarkdown(line.substring(2).trim()),
                )
            line == "---" || line == "***" -> Unit // horizontal rule: spacing only
            else -> lines += ChangelogLine(ChangelogKind.TEXT, inlineMarkdown(line))
        }
    }
    return lines
}

private val markdownLink = Regex("""\[([^\]]+)]\([^)]*\)""")
private val markdownBold = Regex("""\*\*(.+?)\*\*""")

private fun inlineMarkdown(text: String): AnnotatedString {
    val cleaned = markdownLink.replace(text) { it.groupValues[1] }
        .replace("`", "")
    return buildAnnotatedString {
        var cursor = 0
        for (match in markdownBold.findAll(cleaned)) {
            if (match.range.first > cursor) {
                append(cleaned.substring(cursor, match.range.first))
            }
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                append(match.groupValues[1])
            }
            cursor = match.range.last + 1
        }
        if (cursor < cleaned.length) append(cleaned.substring(cursor))
    }
}

@Composable
private fun UpdateChangelog(changelog: String, modifier: Modifier = Modifier) {
    val lines = remember(changelog) { parseChangelog(changelog) }
    if (lines.isEmpty()) {
        Box(modifier.padding(16.dp)) {
            UpdateBodyText(stringResource(R.string.update_changelog_empty))
        }
        return
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Static per version (never reorders), so the index is a
        // stable key; contentType lets heading/bullet/text slots
        // recycle separately while scrolling long release notes.
        itemsIndexed(
            items = lines,
            key = { index, _ -> index },
            contentType = { _, line -> line.kind },
        ) { _, line ->
            when (line.kind) {
                ChangelogKind.HEADING -> Text(
                    line.text,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 6.dp),
                )
                ChangelogKind.BULLET -> Row {
                    Text(
                        "•",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        line.text,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                }
                ChangelogKind.TEXT -> Text(
                    line.text,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}
