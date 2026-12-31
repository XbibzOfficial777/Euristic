package com.app.euristic.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.R
import com.app.euristic.data.formatBytes
import com.app.euristic.fonts.FontCatalog
import com.app.euristic.util.DataSaverPolicy
import com.app.euristic.util.isMeteredNetwork
import com.app.euristic.util.isWifi
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp

@Composable
fun FontPickerScreen(
    vm: AppViewModel, onBack: () -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 176.dp),
    initialTarget: String = "ui",
) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var target by remember(initialTarget) { mutableStateOf(initialTarget) }
    var downloading by remember { mutableStateOf<Map<String, Float>>(emptyMap()) }
    var version by remember { mutableIntStateOf(0) }
    var errorId by remember { mutableStateOf<String?>(null) }

    FeatureScaffold(
        title = stringResource(R.string.settings_font),
        testTag = "font_picker_screen",
        onBack = onBack,
        bottomPadding = bottomPadding,
    ) {
        BodyText(stringResource(R.string.settings_font_body) + " · OFL-1.1 · " +
            formatBytes(FontCatalog.sizeBytes(context)))
        ChoiceChips(
            options = listOf(
                "ui" to stringResource(R.string.settings_appearance),
                "lyrics" to stringResource(R.string.lyrics),
            ),
            selected = target,
            testTagPrefix = "font_target",
        ) { target = it }

        FontCatalog.all.forEach { item ->
            val available = remember(version, item.id) { FontCatalog.isAvailable(context, item.id) }
            val family = remember(version, item.id) { FontCatalog.fontFamily(context, item.id) }
            val selectedId = if (target == "ui") settings.uiFontId else settings.lyricsFontId
            val selected = selectedId.replace('_', '-') == item.id.replace('_', '-')
            SectionCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(item.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (item.bundled) "Euristic" else formatBytes(item.sizeBytes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "Aa Ee Gg 123 · Euristic",
                    fontFamily = family,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("font_preview_" + item.id),
                )
                Text(
                    item.license,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                downloading[item.id]?.let { progress ->
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().testTag("font_progress_" + item.id),
                    )
                }
                if (errorId == item.id) {
                    BodyText(stringResource(R.string.error_generic), MaterialTheme.colorScheme.error)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (available) {
                        NeutralGlassAction(
                            text = if (selected) "✓ " + item.name else item.name,
                            testTag = "font_select_" + item.id,
                            selected = selected,
                        ) {
                            vm.updateSettings {
                                if (target == "ui") it.copy(uiFontId = item.id)
                                else it.copy(lyricsFontId = item.id)
                            }
                        }
                    } else {
                        NeutralGlassAction(
                            text = stringResource(R.string.download) + " · " + formatBytes(item.sizeBytes),
                            testTag = "font_download_" + item.id,
                            enabled = downloading[item.id] == null,
                        ) {
                            val saver = DataSaverPolicy.isActive(
                                settings.dataSaver, context.isMeteredNetwork(),
                            )
                            if (!DataSaverPolicy.canFetchAsset(
                                    settings.cacheWifiOnly, context.isWifi(),
                                    saver, context.isMeteredNetwork(),
                                )
                            ) {
                                errorId = item.id
                                return@NeutralGlassAction
                            }
                            errorId = null
                            downloading = downloading + (item.id to 0f)
                            scope.launch {
                                val result = FontCatalog.download(context, item) { progress ->
                                    downloading = downloading + (item.id to progress)
                                }
                                downloading = downloading - item.id
                                if (result.isSuccess) {
                                    version++
                                    vm.updateSettings {
                                        if (target == "ui") it.copy(uiFontId = item.id)
                                        else it.copy(lyricsFontId = item.id)
                                    }
                                } else {
                                    errorId = item.id
                                }
                            }
                        }
                    }
                    if (!item.bundled && available) {
                        TextButton(
                            onClick = {
                                FontCatalog.delete(context, item.id)
                                version++
                            },
                            modifier = Modifier.liquidStretch().testTag("font_delete_" + item.id),
                        ) { Text(stringResource(R.string.delete)) }
                    }
                }
            }
        }
    }
}
