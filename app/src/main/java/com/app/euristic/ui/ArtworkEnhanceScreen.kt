package com.app.euristic.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.euristic.R
import com.app.euristic.artwork.ArtworkEnhancer
import com.app.euristic.artwork.EnhanceMode
import com.app.euristic.artwork.EnhanceResult
import com.app.euristic.data.OnDemandAssets
import com.app.euristic.data.formatBytes
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Composable
fun ArtworkEnhanceScreen(
    vm: AppViewModel, onBack: () -> Unit,
    bottomPadding: PaddingValues = PaddingValues(bottom = 176.dp),
) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    // Current song only (see EqualizerScreen): no 2 Hz recomposition.
    val song by remember(vm) {
        vm.playerState.map { it.current }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val artwork = rememberArtworkBitmap(song, settings.imageCacheLimitMb, maxDimensionPx = 1024)
    var mode by remember { mutableStateOf(EnhanceMode.CUTOUT) }
    var quality by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Bitmap?>(null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Map<String, Float>>(emptyMap()) }
    var version by remember { mutableIntStateOf(0) }
    val seed = remember(artwork) { ArtworkColors.seedFromBitmap(artwork) }

    FeatureScaffold(
        title = stringResource(R.string.settings_artwork),
        testTag = "artwork_enhance_screen",
        onBack = onBack,
        bottomPadding = bottomPadding,
    ) {
        BodyText(stringResource(R.string.settings_artwork_body) + " · ONNX Runtime · MODNet · Real-ESRGAN")
        ToggleRow(
            title = stringResource(R.string.settings_artwork),
            body = stringResource(R.string.settings_artwork_body),
            checked = settings.artworkEnhanceEnabled,
            testTag = "artwork_enhance_enabled",
        ) { checked -> vm.updateSettings { it.copy(artworkEnhanceEnabled = checked) } }

        SectionCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                val shown = result ?: artwork ?: ArtworkEnhancer.fixtureBitmap()
                Image(
                    bitmap = shown.asImageBitmap(),
                    contentDescription = song?.title ?: "Euristic",
                    modifier = Modifier.size(160.dp).clip(RoundedCornerShape(20.dp))
                        .testTag("artwork_preview"),
                    contentScale = ContentScale.Crop,
                )
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(seed)
                        .testTag("artwork_seed"),
                )
            }
            Text(
                (song?.title ?: "Euristic") + " · " + ArtworkColors.hex(seed),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (status.isNotBlank()) {
                BodyText(status, MaterialTheme.colorScheme.primary)
            }
            if (!OnDemandAssets.inferenceSupported()) {
                BodyText(stringResource(R.string.error_generic) + " · arm64/x86_64")
            }
        }

        SectionCard {
            ChoiceChips(
                options = listOf(
                    EnhanceMode.CUTOUT.name to "MODNet",
                    EnhanceMode.UPSCALE_X4.name to "Real-ESRGAN x4",
                    EnhanceMode.CUTOUT_AND_UPSCALE.name to "MODNet + Real-ESRGAN",
                ),
                selected = mode.name,
                testTagPrefix = "artwork_mode",
            ) { value -> mode = EnhanceMode.valueOf(value) }
            ToggleRow(
                title = stringResource(R.string.quality_high),
                body = "fp32 / x4plus fp16",
                checked = quality,
                testTag = "artwork_quality",
            ) { quality = it }
            PrimaryAction(
                text = stringResource(R.string.settings_artwork),
                testTag = "artwork_run",
                enabled = !busy,
            ) {
                busy = true
                status = ""
                scope.launch {
                    val source = artwork ?: ArtworkEnhancer.fixtureBitmap()
                    when (val outcome = ArtworkEnhancer.enhance(context, source, mode, quality)) {
                        is EnhanceResult.Success -> {
                            result = outcome.bitmap
                            status = outcome.modelName
                        }
                        is EnhanceResult.Fallback -> {
                            result = outcome.bitmap
                            status = outcome.reason
                        }
                    }
                    busy = false
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        SectionCard {
            Text("ONNX", style = MaterialTheme.typography.titleMedium)
            listOf(
                OnDemandAssets.modNetQ8, OnDemandAssets.modNetFp32,
                OnDemandAssets.realEsrganGeneral, OnDemandAssets.realEsrganX4PlusFp16,
            ).forEach { asset ->
                val downloaded = remember(version, asset.id) {
                    OnDemandAssets.isDownloaded(context, asset)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(asset.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        formatBytes(asset.sizeBytes) + " · " + asset.license,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                progress[asset.id]?.let { value ->
                    LinearProgressIndicator(
                        progress = { value },
                        modifier = Modifier.fillMaxWidth().testTag("model_progress_" + asset.id),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (downloaded) {
                        GlassPill(stringResource(R.string.downloaded))
                        TextButton(
                            onClick = {
                                OnDemandAssets.delete(context, asset)
                                version++
                            },
                            modifier = Modifier.liquidStretch().testTag("model_delete_" + asset.id),
                        ) { Text(stringResource(R.string.delete)) }
                    } else {
                        PrimaryAction(
                            text = stringResource(R.string.download) + " · " + asset.name,
                            testTag = "model_download_" + asset.id,
                            enabled = progress[asset.id] == null &&
                                OnDemandAssets.inferenceSupported(),
                        ) {
                            progress = progress + (asset.id to 0f)
                            scope.launch {
                                val outcome = OnDemandAssets.download(
                                    context, asset,
                                    wifiOnly = settings.cacheWifiOnly,
                                    dataSaver = settings.dataSaver,
                                onProgress = { value -> progress = progress + (asset.id to value) })
                                progress = progress - asset.id
                                status = if (outcome.isSuccess) {
                                    asset.name
                                } else {
                                    outcome.exceptionOrNull()?.message ?: "error"
                                }
                                version++
                            }
                        }
                    }
                }
            }
            BodyText(stringResource(R.string.settings_wifi_only_body))
        }
    }
}
