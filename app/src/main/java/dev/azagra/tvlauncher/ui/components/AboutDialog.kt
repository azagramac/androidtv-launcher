package dev.azagra.tvlauncher.ui.components

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.azagra.tvlauncher.BuildConfig
import dev.azagra.tvlauncher.ManualOtaStatus
import dev.azagra.tvlauncher.R
import dev.azagra.tvlauncher.TvDiagLog
import dev.azagra.tvlauncher.data.OtaVersion
import dev.azagra.tvlauncher.ui.theme.TvColors
import kotlinx.coroutines.flow.StateFlow

@Immutable
internal data class OpenSourceLibraryInfo(
    val name: String,
    val artifact: String,
    val version: String,
    val license: String,
)

internal val OPEN_SOURCE_LIBRARIES: List<OpenSourceLibraryInfo> = listOf(
    OpenSourceLibraryInfo(
        name = "Kotlin & Coroutines",
        artifact = "org.jetbrains.kotlin",
        version = "${BuildConfig.LIB_KOTLIN_VERSION} / ${BuildConfig.LIB_COROUTINES_VERSION}",
        license = "Apache License 2.0",
    ),
    OpenSourceLibraryInfo(
        name = "Jetpack Compose",
        artifact = "androidx.compose:compose-bom",
        version = BuildConfig.LIB_COMPOSE_BOM_VERSION,
        license = "Apache License 2.0",
    ),
    OpenSourceLibraryInfo(
        name = "Material 3 Expressive",
        artifact = "androidx.compose.material3",
        version = BuildConfig.LIB_MATERIAL3_VERSION,
        license = "Apache License 2.0",
    ),
    OpenSourceLibraryInfo(
        name = "Compose for TV",
        artifact = "androidx.tv:tv-material",
        version = BuildConfig.LIB_TV_MATERIAL_VERSION,
        license = "Apache License 2.0",
    ),
    OpenSourceLibraryInfo(
        name = "Coil 3 & OkHttp",
        artifact = "io.coil-kt.coil3",
        version = BuildConfig.LIB_COIL_VERSION,
        license = "Apache License 2.0",
    ),
    OpenSourceLibraryInfo(
        name = "AndroidX Core & Activity",
        artifact = "androidx.core & activity-compose",
        version = "${BuildConfig.LIB_CORE_KTX_VERSION} / ${BuildConfig.LIB_ACTIVITY_COMPOSE_VERSION}",
        license = "Apache License 2.0",
    ),
    OpenSourceLibraryInfo(
        name = "AndroidX Lifecycle",
        artifact = "androidx.lifecycle",
        version = BuildConfig.LIB_LIFECYCLE_VERSION,
        license = "Apache License 2.0",
    ),
    OpenSourceLibraryInfo(
        name = "Jetpack DataStore",
        artifact = "androidx.datastore:datastore-preferences",
        version = BuildConfig.LIB_DATASTORE_VERSION,
        license = "Apache License 2.0",
    ),
    OpenSourceLibraryInfo(
        name = "AndroidX TV Provider",
        artifact = "androidx.tvprovider",
        version = BuildConfig.LIB_TVPROVIDER_VERSION,
        license = "Apache License 2.0",
    ),
    OpenSourceLibraryInfo(
        name = "AndroidX Palette",
        artifact = "androidx.palette:palette-ktx",
        version = BuildConfig.LIB_PALETTE_VERSION,
        license = "Apache License 2.0",
    ),
    OpenSourceLibraryInfo(
        name = "AndroidX ProfileInstaller",
        artifact = "androidx.profileinstaller",
        version = BuildConfig.LIB_PROFILEINSTALLER_VERSION,
        license = "Apache License 2.0",
    ),
    OpenSourceLibraryInfo(
        name = "WireGuard Iconography",
        artifact = "com.wireguard.android",
        version = "1.0.20260315",
        license = "Apache License 2.0",
    ),
)

/**
 * Diálogo Material 3 Expressive "Acerca de" accesible desde Ajustes rápidos:
 *  - Versión actual instalada y canal activo.
 *  - Botón de comprobación manual de actualizaciones OTA.
 *  - Apartado navegable por D-Pad con todas las licencias de código abierto usadas y su versión exacta.
 *  - Icono oficial de GitHub centrado al pie de página.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AboutDialog(
    manualOtaStatusFlow: StateFlow<ManualOtaStatus>,
    accentColor: Color,
    onCheckUpdates: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val manualStatus by manualOtaStatusFlow.collectAsStateWithLifecycle()
    val checkFocus = remember { FocusRequester() }
    val firstLicenseFocus = remember { FocusRequester() }
    val lastLicenseFocus = remember { FocusRequester() }
    val githubFocus = remember { FocusRequester() }

    val versionDisplay = remember {
        val raw = BuildConfig.VERSION_NAME
        if (raw.startsWith("v", ignoreCase = true)) raw else "v$raw"
    }
    val isPreRelease = remember {
        OtaVersion.parse(BuildConfig.VERSION_NAME)?.isPreRelease == true
    }
    val githubUrl = stringResource(R.string.about_github_repo)
    val cardShape = RoundedCornerShape(28.dp)
    val listShape = RoundedCornerShape(18.dp)

    val checkTrailing = when (manualStatus) {
        ManualOtaStatus.IDLE -> null
        ManualOtaStatus.CHECKING -> stringResource(R.string.about_checking_updates)
        ManualOtaStatus.UP_TO_DATE -> stringResource(R.string.about_up_to_date)
        ManualOtaStatus.ERROR -> stringResource(R.string.about_check_error)
    }
    val checkIcon = if (manualStatus == ManualOtaStatus.UP_TO_DATE) Icons.Rounded.Check else Icons.Rounded.Sync

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x99000000)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(560.dp)
                    .heightIn(max = 486.dp)
                    .clip(cardShape)
                    .background(TvColors.Surface1)
                    .border(1.dp, TvColors.SubtleBorder, cardShape)
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Cabecera: icono oficial + título + versión instalada + canal
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(TvColors.Surface2)
                            .border(1.dp, TvColors.SubtleBorder, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_launcher_ota),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(38.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.ota_dialog_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = TvColors.OnSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(R.string.about_installed_version, versionDisplay),
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            color = TvColors.OnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.18f))
                            .border(1.dp, accentColor.copy(alpha = 0.45f), CircleShape)
                            .padding(horizontal = 11.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (isPreRelease) R.string.ota_channel_prerelease else R.string.ota_channel_stable,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = TvColors.OnSurface,
                            maxLines = 1,
                        )
                    }
                }

                // Botón de comprobar actualizaciones
                ActionRow(
                    icon = checkIcon,
                    text = stringResource(R.string.about_check_updates),
                    onClick = onCheckUpdates,
                    trailing = checkTrailing,
                    selected = manualStatus == ManualOtaStatus.UP_TO_DATE,
                    accentColor = accentColor,
                    modifier = Modifier
                        .focusRequester(checkFocus)
                        .focusProperties { down = firstLicenseFocus },
                )

                // Apartado de licencias de código abierto usadas y su versión
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.about_licenses_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = TvColors.OnSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "Apache-2.0 • ${OPEN_SOURCE_LIBRARIES.size}",
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = TvColors.OnSurfaceVariant.copy(alpha = 0.8f),
                    )
                }

                CompositionLocalProvider(LocalBringIntoViewSpec provides TvSmoothBringIntoViewSpec) {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth()
                            .clip(listShape)
                            .background(TvColors.Surface2.copy(alpha = 0.55f))
                            .border(1.dp, TvColors.SubtleBorder, listShape),
                        contentPadding = PaddingValues(8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        itemsIndexed(
                            items = OPEN_SOURCE_LIBRARIES,
                            key = { _, lib -> lib.name },
                        ) { index, lib ->
                            val isFirst = index == 0
                            val isLast = index == OPEN_SOURCE_LIBRARIES.lastIndex
                            LicenseItemRow(
                                lib = lib,
                                accentColor = accentColor,
                                modifier = Modifier
                                    .then(if (isFirst) Modifier.focusRequester(firstLicenseFocus) else Modifier)
                                    .then(if (isLast) Modifier.focusRequester(lastLicenseFocus) else Modifier)
                                    .onPreviewKeyEvent { e ->
                                        if (e.type == KeyEventType.KeyDown) {
                                            when {
                                                isFirst && e.key == Key.DirectionUp -> {
                                                    runCatching { checkFocus.requestFocus() }.getOrDefault(false)
                                                }
                                                isLast && e.key == Key.DirectionDown -> {
                                                    runCatching { githubFocus.requestFocus() }.getOrDefault(false)
                                                }
                                                else -> false
                                            }
                                        } else {
                                            false
                                        }
                                    },
                            )
                        }
                    }
                }

                // Pie de página con icono oficial de GitHub centrado
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    GitHubFooterButton(
                        accentColor = accentColor,
                        modifier = Modifier
                            .focusRequester(githubFocus)
                            .focusProperties { up = lastLicenseFocus }
                            .onPreviewKeyEvent { e ->
                                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionUp) {
                                    runCatching { lastLicenseFocus.requestFocus() }.getOrDefault(false) ||
                                        runCatching { checkFocus.requestFocus() }.getOrDefault(false)
                                } else {
                                    false
                                }
                            },
                        onClick = {
                            val intent = Intent(Intent.ACTION_VIEW, githubUrl.toUri())
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            val opened = intent.resolveActivity(context.packageManager) != null &&
                                runCatching { context.startActivity(intent) }.isSuccess
                            TvDiagLog.action("openGitHub", "opened=$opened url=$githubUrl")
                            if (!opened) {
                                Toast.makeText(context, githubUrl, Toast.LENGTH_LONG).show()
                            }
                        },
                    )
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { checkFocus.requestFocus() }
    }
}

@Composable
private fun LicenseItemRow(
    lib: OpenSourceLibraryInfo,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val bg = if (focused) TvColors.Surface3 else Color.Transparent
    val borderColor = if (focused) TvColors.FocusBorder else Color.Transparent

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(1.5.dp, borderColor, shape)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = lib.name,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 13.5.sp,
                    fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = TvColors.OnSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${lib.artifact} • ${lib.license}",
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                color = TvColors.OnSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(4.dp))
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(if (focused) accentColor.copy(alpha = 0.26f) else TvColors.Surface1)
                .border(
                    width = 1.dp,
                    color = if (focused) accentColor.copy(alpha = 0.65f) else TvColors.SubtleBorder,
                    shape = CircleShape,
                )
                .padding(horizontal = 10.dp, vertical = 3.dp),
        ) {
            Text(
                text = "v${lib.version}",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 11.5.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = TvColors.OnSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun GitHubFooterButton(
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .graphicsLayer {
                val s = if (focused) 1.12f else 1f
                scaleX = s
                scaleY = s
            }
            .size(38.dp)
            .clip(CircleShape)
            .background(if (focused) TvColors.OnSurface else TvColors.Surface2)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) accentColor else TvColors.SubtleBorder,
                shape = CircleShape,
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = BrandVectors.GitHub,
            contentDescription = "GitHub",
            tint = if (focused) TvColors.Background else TvColors.OnSurface,
            modifier = Modifier.size(20.dp),
        )
    }
}
