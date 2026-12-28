package com.app.euristic.ui

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.app.euristic.R
import com.app.euristic.data.OnDemandAssets
import com.app.euristic.fonts.FontCatalog

private data class LicenseEntry(
    val name: String,
    val license: String,
    val url: String,
    val note: String = "",
)

private val LIBRARIES = listOf(
    LicenseEntry("Kotlin", "Apache-2.0", "https://kotlinlang.org"),
    LicenseEntry("AndroidX Compose / Material 3", "Apache-2.0", "https://developer.android.com/jetpack/compose"),
    LicenseEntry("AndroidX Media3 (ExoPlayer)", "Apache-2.0", "https://github.com/androidx/media"),
    LicenseEntry("AndroidX CameraX", "Apache-2.0", "https://developer.android.com/training/camerax"),
    LicenseEntry("AndroidX WebKit", "Apache-2.0", "https://developer.android.com/jetpack/androidx/releases/webkit"),
    LicenseEntry("Coil", "Apache-2.0", "https://github.com/coil-kt/coil"),
    LicenseEntry("OkHttp / Okio", "Apache-2.0", "https://github.com/square/okhttp"),
    LicenseEntry("ZXing", "Apache-2.0", "https://github.com/zxing/zxing"),
    LicenseEntry("Backdrop (Kyant0)", "Apache-2.0", "https://github.com/Kyant0/AndroidLiquidGlass"),
    LicenseEntry("Shapes (Kyant0)", "Apache-2.0", "https://github.com/Kyant0/Shapes"),
    LicenseEntry("Concentus", "BSD-3-Clause", "https://github.com/lostromb/concentus"),
    LicenseEntry("MaterialKolor", "MIT", "https://github.com/jordond/MaterialKolor"),
    LicenseEntry("Material Color Utilities", "Apache-2.0", "https://github.com/material-foundation/material-color-utilities"),
    LicenseEntry("Colormath", "Apache-2.0", "https://github.com/ajalt/colormath"),
    LicenseEntry("Kuromoji", "Apache-2.0", "https://github.com/atilika/kuromoji"),
    LicenseEntry("ONNX Runtime", "MIT", "https://github.com/microsoft/onnxruntime"),
    LicenseEntry("libyuv (crow-misia)", "Apache-2.0 / BSD", "https://github.com/crow-misia/libyuv-android"),
    LicenseEntry("DataStore / Protocol Buffers", "Apache-2.0 / BSD-3-Clause", "https://developer.android.com/topic/libraries/architecture/datastore"),
    LicenseEntry("AutoEq preset data", "MIT", "https://github.com/jaakkopasanen/AutoEq"),
    LicenseEntry("Guava", "Apache-2.0", "https://github.com/google/guava"),
    LicenseEntry("Dagger", "Apache-2.0", "https://github.com/google/dagger"),
    LicenseEntry("Accompanist DrawablePainter", "Apache-2.0", "https://github.com/google/accompanist"),
    LicenseEntry("AndroidX Room", "Apache-2.0", "https://developer.android.com/jetpack/androidx/releases/room"),
    LicenseEntry("AndroidX SQLite", "Apache-2.0", "https://developer.android.com/jetpack/androidx/releases/sqlite"),
    LicenseEntry("AndroidX AppCompat", "Apache-2.0", "https://developer.android.com/jetpack/androidx/releases/appcompat"),
    LicenseEntry("Material Components for Android", "Apache-2.0", "https://github.com/material-components/material-components-android"),
    LicenseEntry("AndroidX Lifecycle", "Apache-2.0", "https://developer.android.com/jetpack/androidx/releases/lifecycle"),
    LicenseEntry("AndroidX Splashscreen", "Apache-2.0", "https://developer.android.com/develop/ui/views/launch/splash-screen"),
    LicenseEntry("AndroidX ProfileInstaller", "Apache-2.0", "https://developer.android.com/jetpack/androidx/releases/profileinstaller"),
    LicenseEntry("AndroidX WorkManager", "Apache-2.0", "https://developer.android.com/jetpack/androidx/releases/work"),
    LicenseEntry("Poko", "Apache-2.0", "https://github.com/drewhamilton/Poko"),
    LicenseEntry("kotlinx-atomicfu", "Apache-2.0", "https://github.com/Kotlin/kotlinx-atomicfu"),
    LicenseEntry("kotlinx-serialization", "Apache-2.0", "https://github.com/Kotlin/kotlinx.serialization"),
    LicenseEntry("kotlinx-coroutines", "Apache-2.0", "https://github.com/Kotlin/kotlinx.coroutines"),
)

private val ICONS = listOf(
    LicenseEntry("Lucide", "ISC", "https://lucide.dev"),
    LicenseEntry("Ionicons", "MIT", "https://ionic.io/ionicons"),
    LicenseEntry("Simple Icons", "CC0-1.0", "https://simpleicons.org"),
    LicenseEntry("Material Symbols Rounded", "Apache-2.0", "https://github.com/google/material-design-icons"),
    LicenseEntry("Material Icons", "Apache-2.0", "https://github.com/google/material-design-icons"),
)

@Composable
fun LicensesScreen(
    onBack: () -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 176.dp),
) {
    val context = LocalContext.current
    var category by remember { mutableStateOf("libraries") }
    val fontEntries = remember {
        FontCatalog.all.map { item ->
            LicenseEntry(
                name = item.name,
                license = item.license,
                url = "https://fonts.google.com/specimen/" + item.name.replace(" ", "+"),
                note = if (item.bundled) "Euristic" else "on-demand",
            )
        }
    }
    val modelEntries = remember {
        OnDemandAssets.all.map { asset ->
            LicenseEntry(asset.name, asset.license, asset.licenseUrl, "on-demand")
        } + LicenseEntry(
            "IPADIC dictionary data",
            "IPADIC License",
            "https://github.com/atilika/kuromoji",
            "on-demand",
        )
    }
    val entries = when (category) {
        "icons" -> ICONS
        "fonts" -> fontEntries
        "models" -> modelEntries
        else -> LIBRARIES
    }

    FeatureScaffold(
        title = stringResource(R.string.settings_licenses),
        testTag = "licenses_screen",
        onBack = onBack,
        bottomPadding = bottomPadding,
    ) {
        ChoiceChips(
            options = listOf(
                "libraries" to "Libraries",
                "icons" to "Icons",
                "fonts" to stringResource(R.string.settings_font),
                "models" to "Models and data",
            ),
            selected = category,
            testTagPrefix = "licenses_category",
        ) { category = it }

        SectionCard {
            entries.forEach { entry ->
                Row(
                    Modifier.liquidStretch(enabled = entry.url.isNotBlank()).fillMaxWidth()
                        .glassTap(enabled = entry.url.isNotBlank()) {
                            val _ = runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, entry.url.toUri()),
                                )
                            }
                        }
                        .testTag(
                            "license_" + entry.name.replace(Regex("[^A-Za-z0-9]"), "_"),
                        ),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        entry.name,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        listOf(entry.license, entry.note).filter { it.isNotBlank() }
                            .joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (entry.url.isNotBlank()) {
                    Text(
                        entry.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}
