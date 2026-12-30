package com.app.euristic.ui

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.app.euristic.R
import com.app.euristic.util.Integrity

/**
 * Full-screen block for a modified/repackaged build (2026-12-30):
 * the app does not run, the only way forward is the official
 * install website. Shown before any app UI is composed.
 */
@Composable
fun IntegrityWarningScreen(autoOpenOfficialSite: Boolean = true) {
    val context = LocalContext.current
    // Modified/unofficial build: automatically open the official
    // install website (user order), button stays as fallback.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (autoOpenOfficialSite) {
            val _ = runCatching {
                context.startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        Integrity.officialSite.toUri(),
                    ),
                )
            }
        }
    }
    Box(
        Modifier.fillMaxSize().background(Color(0xFF0D1114))
            .padding(28.dp).testTag("integrity_warning"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                "⚠",
                style = MaterialTheme.typography.displayMedium,
                color = Color(0xFFFFC24B),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.integrity_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.integrity_body),
                style = MaterialTheme.typography.bodyLarge,
                color = Color(0xFFC9CDD3),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(28.dp))
            Box(
                Modifier.fillMaxWidth()
                    .liquidStretch()
                    .glassTap {
                        val _ = runCatching {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Integrity.officialSite.toUri(),
                                ),
                            )
                        }
                    }
                    .padding(vertical = 16.dp)
                    .testTag("integrity_official_site"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.integrity_button),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                Integrity.officialSite.removePrefix("https://"),
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF8E9299),
            )
        }
    }
}
