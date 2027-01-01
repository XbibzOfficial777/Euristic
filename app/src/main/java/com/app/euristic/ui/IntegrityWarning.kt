package com.app.euristic.ui

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    // Solid tonal (Nocturnal Vinyl): espresso ground, tonal card,
    // copper action -- same system as the rest of the app.
    Box(
        Modifier.fillMaxSize().background(Color(0xFF120E0C))
            .padding(24.dp).testTag("integrity_warning"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xFF211C19))
                .border(1.dp, Color(0xFF302925), RoundedCornerShape(28.dp))
                .padding(horizontal = 28.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(72.dp).clip(CircleShape)
                    .background(Color(0xFF352D28)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "⚠",
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color(0xFFE67E45),
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                stringResource(R.string.integrity_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFF4EFEA),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.integrity_body),
                style = MaterialTheme.typography.bodyLarge,
                color = Color(0xFFAFA49C),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(28.dp))
            Box(
                Modifier.fillMaxWidth()
                    .liquidStretch()
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFFE67E45))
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
                    color = Color(0xFF1C0B03),
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                Integrity.officialSite.removePrefix("https://"),
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFAFA49C),
            )
        }
    }
}
