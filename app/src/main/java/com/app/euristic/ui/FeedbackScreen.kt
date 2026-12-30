package com.app.euristic.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.app.euristic.R
import com.app.euristic.feedback.FeedbackClient
import com.app.euristic.feedback.FeedbackStore
import com.app.euristic.feedback.FeedbackThread
import com.app.euristic.feedback.FeedbackThreadRef
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.launch

/**
 * Request Feature / Feedback / Issue (2026-12-30): real form sent to
 * the Euristic server, plus the sender's threads where developer
 * replies appear and can be answered (two-way).
 */
@Composable
fun FeedbackScreen(
    onBack: () -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 176.dp),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var type by remember { mutableStateOf("feature") }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var refs by remember { mutableStateOf(FeedbackStore.list(context)) }
    var openRef by remember { mutableStateOf<FeedbackThreadRef?>(null) }
    var thread by remember { mutableStateOf<FeedbackThread?>(null) }
    var replyText by remember { mutableStateOf("") }
    val sentText = stringResource(R.string.feedback_sent)
    val failedText = stringResource(R.string.feedback_failed)

    // Realtime sync: light polling while a thread is open so a
    // developer reply appears without leaving the screen; stops
    // the moment the thread closes or the screen leaves.
    LaunchedEffect(openRef) {
        val ref = openRef ?: return@LaunchedEffect
        thread = null
        FeedbackClient.fetch(ref).onSuccess { thread = it }
        // Realtime first (Firebase RTDB stream); if it drops, light
        // polling keeps replies syncing while the thread is open.
        FeedbackClient.streamThread(ref) { thread = it }
        while (true) {
            FeedbackClient.fetch(ref).onSuccess { thread = it }
            kotlinx.coroutines.delay(15_000)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(24.dp).testTag("feedback_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.liquidStretch().testTag("feedback_back")) {
                Icon(CupertinoBackIcon, contentDescription = stringResource(R.string.back))
            }
            Text(
                stringResource(R.string.feedback_title),
                style = MaterialTheme.typography.headlineMedium,
            )
        }
        Text(
            stringResource(R.string.feedback_sub),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "feature" to R.string.feedback_type_feature,
                "feedback" to R.string.feedback_type_feedback,
                "issue" to R.string.feedback_type_issue,
            ).forEach { (value, labelRes) ->
                val selected = type == value
                Box(
                    Modifier.clip(RoundedRectangle(999.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceContainer,
                        )
                        .liquidStretch()
                        .glassTap { type = value }
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                        .testTag("feedback_type_$value"),
                ) {
                    Text(
                        stringResource(labelRes),
                        color = if (selected) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
        OutlinedTextField(
            title, { title = it }, Modifier.fillMaxWidth().testTag("feedback_title_field"),
            label = { Text(stringResource(R.string.feedback_field_title)) },
            singleLine = true,
        )
        OutlinedTextField(
            body, { body = it }, Modifier.fillMaxWidth().height(140.dp).testTag("feedback_body_field"),
            label = { Text(stringResource(R.string.feedback_field_body)) },
        )
        OutlinedTextField(
            contact, { contact = it }, Modifier.fillMaxWidth().testTag("feedback_contact_field"),
            label = { Text(stringResource(R.string.feedback_field_contact)) },
            singleLine = true,
        )
        val canSend = !sending && title.trim().length >= 3 && body.trim().length >= 5
        Box(
            Modifier.fillMaxWidth().clip(RoundedRectangle(999.dp))
                .background(
                    if (canSend) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceContainer,
                )
                .liquidStretch(enabled = canSend)
                .glassTap(enabled = canSend) {
                    sending = true
                    status = null
                    scope.launch {
                        FeedbackClient.submit(type, title.trim(), body.trim(), contact.trim())
                            .onSuccess { ref ->
                                FeedbackStore.add(context, ref)
                                refs = FeedbackStore.list(context)
                                title = ""; body = ""; contact = ""
                                status = sentText
                                openRef = ref
                            }
                            .onFailure { status = failedText }
                        sending = false
                    }
                }
                .padding(vertical = 15.dp)
                .testTag("feedback_send"),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                stringResource(
                    if (sending) R.string.feedback_sending else R.string.feedback_send,
                ),
                fontWeight = FontWeight.SemiBold,
                color = if (canSend) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        status?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("feedback_status"))
        }

        if (refs.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.feedback_my_threads),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            refs.forEach { ref ->
                Box(
                    Modifier.fillMaxWidth().clip(RoundedRectangle(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .liquidStretch()
                        .glassTap { openRef = ref }
                        .padding(16.dp)
                        .testTag("feedback_thread_${ref.id}"),
                ) {
                    Column {
                        Text(
                            "#${ref.ticketNo} · ${ref.title}",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            stringResource(
                                when (ref.status) {
                                    "replied" -> R.string.feedback_status_replied
                                    "closed" -> R.string.feedback_status_closed
                                    else -> R.string.feedback_status_open
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        val currentThread = thread
        if (openRef != null && currentThread != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                "#${currentThread.ticketNo} · ${currentThread.title}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            currentThread.messages.forEach { message ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedRectangle(16.dp))
                        .background(
                            if (message.fromDev) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                        )
                        .padding(14.dp)
                        .testTag(if (message.fromDev) "feedback_msg_dev" else "feedback_msg_user"),
                ) {
                    Text(
                        stringResource(
                            if (message.fromDev) R.string.feedback_dev else R.string.feedback_you,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(message.body, style = MaterialTheme.typography.bodyLarge)
                }
            }
            OutlinedTextField(
                replyText, { replyText = it },
                Modifier.fillMaxWidth().testTag("feedback_reply_field"),
                label = { Text(stringResource(R.string.feedback_reply_hint)) },
            )
            val canReply = replyText.isNotBlank()
            Box(
                Modifier.fillMaxWidth().clip(RoundedRectangle(999.dp))
                    .background(
                        if (canReply) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainer,
                    )
                    .liquidStretch(enabled = canReply)
                    .glassTap(enabled = canReply) {
                        val ref = openRef ?: return@glassTap
                        val text = replyText.trim()
                        scope.launch {
                            FeedbackClient.reply(ref, text)
                                .onSuccess { thread = it; replyText = "" }
                                .onFailure { status = failedText }
                        }
                    }
                    .padding(vertical = 13.dp)
                    .testTag("feedback_reply_send"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.feedback_send),
                    fontWeight = FontWeight.SemiBold,
                    color = if (canReply) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(bottomPadding.calculateBottomPadding()))
    }
}
