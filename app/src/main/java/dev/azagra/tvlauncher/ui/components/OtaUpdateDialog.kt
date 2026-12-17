package dev.azagra.tvlauncher.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.azagra.tvlauncher.R
import dev.azagra.tvlauncher.data.OtaCheckResult
import dev.azagra.tvlauncher.data.OtaReleaseInfo
import kotlinx.coroutines.launch
import java.util.Locale

@Immutable
sealed interface OtaDialogPhase {
    data object Prompt : OtaDialogPhase
    data class Downloading(
        val release: OtaReleaseInfo,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : OtaDialogPhase {
        val progress: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class Installing(val release: OtaReleaseInfo) : OtaDialogPhase
    data class PermissionRequired(val release: OtaReleaseInfo) : OtaDialogPhase
    data class Error(val release: OtaReleaseInfo, val message: String) : OtaDialogPhase
}

@Immutable
data class OtaDialogUiState(
    val result: OtaCheckResult,
    val phase: OtaDialogPhase = OtaDialogPhase.Prompt,
)

private val CardBackground = Color(0xFFF6F7F9)
private val IconCircleBg = Color(0xFFDCE8F7)
private val TextPrimary = Color(0xFF1A1C1E)
private val TextSecondary = Color(0xFF5F6368)
private val OutlineBorderColor = Color(0xFF8E9199)
private val TvBodyColor = Color(0xFF2B303A)

// Paleta Variante Estable (verde)
private val StableBlobColor = Color(0xFFDDF1E3)
private val StableBlobSoftColor = Color(0xFFEBF7EE)
private val StablePillBg = Color(0xFFC9EAD3)
private val StableBadgeCircle = Color(0xFF247A43)
private val StablePillText = Color(0xFF10381C)
private val StablePrimaryBtn = Color(0xFF34824E)
private val StablePrimaryBtnFocused = Color(0xFF286E3F)

// Paleta Variante Preliminar (ámbar / terracota)
private val PreBlobColor = Color(0xFFFDE6C7)
private val PreBlobSoftColor = Color(0xFFFFF2DF)
private val PrePillBg = Color(0xFFFDE0B0)
private val PreBadgeCircle = Color(0xFFF09D2B)
private val PreBadgeIconTint = Color(0xFF6B3200)
private val PreSparkleColor = Color(0xFFF5A623)
private val PrePillText = Color(0xFF3E1F05)
private val PrePrimaryBtn = Color(0xFFC24B12)
private val PrePrimaryBtnFocused = Color(0xFFA93E0C)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OtaUpdateDialog(
    uiState: OtaDialogUiState,
    onUpdatePrimary: () -> Unit,
    onUpdateStable: () -> Unit,
    onRetryInstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    val primary = uiState.result.primaryUpdate
    val stableOption = uiState.result.stableSwitchOption
    val isPrerelease = primary.isPrerelease
    val isBusy = uiState.phase is OtaDialogPhase.Downloading || uiState.phase is OtaDialogPhase.Installing

    val blobColor = if (isPrerelease) PreBlobColor else StableBlobColor
    val blobSoftColor = if (isPrerelease) PreBlobSoftColor else StableBlobSoftColor
    val pillBg = if (isPrerelease) PrePillBg else StablePillBg
    val pillText = if (isPrerelease) PrePillText else StablePillText
    val sparkleColor = if (isPrerelease) PreSparkleColor else StableBadgeCircle
    val primaryBtnColor = if (isPrerelease) PrePrimaryBtn else StablePrimaryBtn
    val primaryBtnFocusedColor = if (isPrerelease) PrePrimaryBtnFocused else StablePrimaryBtnFocused
    val primaryTrackColor = if (isPrerelease) PrePillBg else StablePillBg

    val primaryButtonFocus = remember { FocusRequester() }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(uiState.phase) {
        if (uiState.phase is OtaDialogPhase.Prompt ||
            uiState.phase is OtaDialogPhase.PermissionRequired ||
            uiState.phase is OtaDialogPhase.Error
        ) {
            runCatching { primaryButtonFocus.requestFocus() }
        }
    }

    Dialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !isBusy,
            dismissOnClickOutside = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xA6000000)),
            contentAlignment = Alignment.Center,
        ) {
            val cardShape = RoundedCornerShape(32.dp)
            Box(
                modifier = Modifier
                    .width(790.dp)
                    .clip(cardShape)
                    .background(CardBackground),
            ) {
                // Forma orgánica flotante (doble capa pastel suave) detrás del televisor sin invadir texto ni botones.
                Canvas(modifier = Modifier.matchParentSize()) {
                    val w = size.width
                    val h = size.height
                    // Capa exterior muy suave
                    val outerPath = Path().apply {
                        moveTo(w * 0.78f, h * 0.14f)
                        cubicTo(w * 0.87f, h * 0.01f, w * 0.99f, h * 0.08f, w * 0.99f, h * 0.34f)
                        cubicTo(w * 1.01f, h * 0.62f, w * 0.93f, h * 0.82f, w * 0.80f, h * 0.78f)
                        cubicTo(w * 0.68f, h * 0.74f, w * 0.67f, h * 0.46f, w * 0.70f, h * 0.28f)
                        cubicTo(w * 0.72f, h * 0.18f, w * 0.74f, h * 0.18f, w * 0.78f, h * 0.14f)
                        close()
                    }
                    drawPath(path = outerPath, color = blobSoftColor)

                    // Forma orgánica principal centrada detrás de la ilustración TV
                    val innerPath = Path().apply {
                        moveTo(w * 0.81f, h * 0.20f)
                        cubicTo(w * 0.89f, h * 0.08f, w * 0.98f, h * 0.16f, w * 0.97f, h * 0.40f)
                        cubicTo(w * 0.96f, h * 0.64f, w * 0.88f, h * 0.76f, w * 0.78f, h * 0.71f)
                        cubicTo(w * 0.70f, h * 0.67f, w * 0.70f, h * 0.42f, w * 0.73f, h * 0.28f)
                        cubicTo(w * 0.75f, h * 0.21f, w * 0.78f, h * 0.23f, w * 0.81f, h * 0.20f)
                        close()
                    }
                    drawPath(path = innerPath, color = blobColor)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 34.dp, vertical = 26.dp),
                ) {
                    // Distribución superior en 3 columnas fiel a la referencia
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                    ) {
                        // Columna izquierda: Icono de la app en círculo 84.dp (#DCE8F7)
                        Box(
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .size(84.dp)
                                .clip(CircleShape)
                                .background(IconCircleBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_launcher_ota),
                                contentDescription = stringResource(R.string.ota_dialog_title),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(62.dp),
                            )
                        }

                        Spacer(Modifier.width(20.dp))

                        // Columna central: Título, píldora de canal, versión completa y resumen con scroll D-Pad
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.ota_dialog_title),
                                fontSize = 27.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )

                            Spacer(Modifier.height(8.dp))

                            // Píldora de canal con círculo de icono (estable verde / preliminar ámbar)
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(pillBg)
                                    .padding(start = 6.dp, end = 14.dp, top = 5.dp, bottom = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(if (isPrerelease) PreBadgeCircle else StableBadgeCircle),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = if (isPrerelease) Icons.Rounded.Science else Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = if (isPrerelease) PreBadgeIconTint else Color.White,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                                Text(
                                    text = stringResource(
                                        if (isPrerelease) R.string.ota_channel_prerelease else R.string.ota_channel_stable,
                                    ),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = pillText,
                                    maxLines = 1,
                                )
                            }

                            Spacer(Modifier.height(14.dp))

                            // Línea de versión con el tag destacado en negrita y sin truncar
                            val versionText = stringResource(R.string.ota_new_version_available, primary.version.displayTag)
                            val tagStr = primary.version.displayTag
                            val tagIdx = versionText.indexOf(tagStr)
                            Text(
                                text = buildAnnotatedString {
                                    if (tagIdx >= 0) {
                                        append(versionText.substring(0, tagIdx))
                                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                                            append(tagStr)
                                        }
                                        append(versionText.substring(tagIdx + tagStr.length))
                                    } else {
                                        append(versionText)
                                    }
                                },
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Normal,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )

                            Spacer(Modifier.height(4.dp))

                            val summaryText = remember(primary.changelog, isPrerelease) {
                                cleanChangelog(primary.changelog)
                            }.ifBlank {
                                stringResource(
                                    if (isPrerelease) R.string.ota_default_summary_prerelease
                                    else R.string.ota_default_summary_stable,
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 58.dp)
                                    .verticalScroll(scrollState)
                                    .focusable(enabled = scrollState.maxValue > 0)
                                    .onPreviewKeyEvent { e ->
                                        if (e.type == KeyEventType.KeyDown && scrollState.maxValue > 0) {
                                            when (e.key) {
                                                Key.DirectionDown -> {
                                                    if (scrollState.value < scrollState.maxValue) {
                                                        scope.launch {
                                                            scrollState.animateScrollTo(
                                                                (scrollState.value + 40).coerceAtMost(scrollState.maxValue),
                                                            )
                                                        }
                                                        true
                                                    } else false
                                                }
                                                Key.DirectionUp -> {
                                                    if (scrollState.value > 0) {
                                                        scope.launch {
                                                            scrollState.animateScrollTo(
                                                                (scrollState.value - 40).coerceAtLeast(0),
                                                            )
                                                        }
                                                        true
                                                    } else false
                                                }
                                                else -> false
                                            }
                                        } else {
                                            false
                                        }
                                    },
                            ) {
                                Text(
                                    text = summaryText,
                                    fontSize = 14.5.sp,
                                    lineHeight = 19.sp,
                                    color = TextSecondary,
                                )
                            }
                        }

                        Spacer(Modifier.width(18.dp))

                        // Columna derecha: Ilustración TV (124.dp x 82.dp) + peana 48.dp + 3 destellos + icono 36.dp
                        TvUpdateIllustration(
                            isPrerelease = isPrerelease,
                            sparkleColor = sparkleColor,
                        )
                    }

                    Spacer(Modifier.height(22.dp))

                    // Botonera inferior centrada con margen lateral o barras onduladas M3 Expressive
                    when (val phase = uiState.phase) {
                        OtaDialogPhase.Prompt -> {
                            val showStableSwitch = isPrerelease && stableOption != null
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = if (showStableSwitch) 24.dp else 72.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OtaOutlinedPillButton(
                                    text = stringResource(R.string.ota_action_dismiss),
                                    focusRingColor = primaryBtnColor,
                                    onClick = onDismiss,
                                    modifier = Modifier.weight(1f),
                                )
                                OtaFilledPillButton(
                                    text = stringResource(R.string.ota_action_update),
                                    containerColor = primaryBtnColor,
                                    focusedContainerColor = primaryBtnFocusedColor,
                                    onClick = onUpdatePrimary,
                                    modifier = Modifier
                                        .weight(1.1f)
                                        .focusRequester(primaryButtonFocus),
                                )
                                if (showStableSwitch) {
                                    OtaOutlinedPillButton(
                                        text = stringResource(R.string.ota_action_switch_stable),
                                        focusRingColor = primaryBtnColor,
                                        onClick = onUpdateStable,
                                        modifier = Modifier.weight(1.3f),
                                    )
                                }
                            }
                        }

                        is OtaDialogPhase.Downloading -> {
                            val percent = (phase.progress * 100f).toInt().coerceIn(0, 100)
                            val mbDone = phase.downloadedBytes / (1024f * 1024f)
                            val mbTotal = phase.totalBytes / (1024f * 1024f)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(R.string.ota_downloading, phase.release.version.displayTag),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = TextPrimary,
                                    )
                                    Text(
                                        text = if (phase.totalBytes > 0L) {
                                            String.format(Locale.US, "%d%% · %.1f / %.1f MB", percent, mbDone, mbTotal)
                                        } else {
                                            String.format(Locale.US, "%.1f MB", mbDone)
                                        },
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = TextSecondary,
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                LinearWavyProgressIndicator(
                                    progress = { phase.progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(12.dp),
                                    color = primaryBtnColor,
                                    trackColor = primaryTrackColor,
                                )
                            }
                        }

                        is OtaDialogPhase.Installing -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.ota_installing),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextPrimary,
                                )
                                Spacer(Modifier.height(10.dp))
                                LinearWavyProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(12.dp),
                                    color = primaryBtnColor,
                                    trackColor = primaryTrackColor,
                                )
                            }
                        }

                        is OtaDialogPhase.PermissionRequired -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.ota_permission_needed),
                                    fontSize = 14.sp,
                                    color = PreBadgeIconTint,
                                )
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    OtaOutlinedPillButton(
                                        text = stringResource(R.string.ota_action_dismiss),
                                        focusRingColor = primaryBtnColor,
                                        onClick = onDismiss,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OtaFilledPillButton(
                                        text = stringResource(R.string.ota_action_retry_install),
                                        containerColor = primaryBtnColor,
                                        focusedContainerColor = primaryBtnFocusedColor,
                                        onClick = onRetryInstall,
                                        modifier = Modifier
                                            .weight(1f)
                                            .focusRequester(primaryButtonFocus),
                                    )
                                }
                            }
                        }

                        is OtaDialogPhase.Error -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.ota_download_error, phase.message),
                                    fontSize = 14.sp,
                                    color = PreBadgeIconTint,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    OtaOutlinedPillButton(
                                        text = stringResource(R.string.ota_action_dismiss),
                                        focusRingColor = primaryBtnColor,
                                        onClick = onDismiss,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OtaFilledPillButton(
                                        text = stringResource(R.string.ota_action_retry),
                                        containerColor = primaryBtnColor,
                                        focusedContainerColor = primaryBtnFocusedColor,
                                        onClick = onUpdatePrimary,
                                        modifier = Modifier
                                            .weight(1f)
                                            .focusRequester(primaryButtonFocus),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvUpdateIllustration(
    isPrerelease: Boolean,
    sparkleColor: Color,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(top = 6.dp, end = 6.dp),
    ) {
        // 3 rayitas de destello arriba a la derecha del televisor
        Canvas(
            modifier = Modifier
                .width(124.dp)
                .height(22.dp),
        ) {
            val stroke = 3.4.dp.toPx()
            val right = size.width * 0.74f
            val baseY = size.height * 0.86f
            // Izquierda inclinada
            drawLine(
                color = sparkleColor,
                start = Offset(right - 14.dp.toPx(), baseY - 1.dp.toPx()),
                end = Offset(right - 19.dp.toPx(), baseY - 13.dp.toPx()),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            // Central vertical
            drawLine(
                color = sparkleColor,
                start = Offset(right - 2.dp.toPx(), baseY - 3.dp.toPx()),
                end = Offset(right + 1.dp.toPx(), baseY - 17.dp.toPx()),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            // Derecha inclinada
            drawLine(
                color = sparkleColor,
                start = Offset(right + 8.dp.toPx(), baseY + 1.dp.toPx()),
                end = Offset(right + 18.dp.toPx(), baseY - 9.dp.toPx()),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }

        // Pantalla del televisor (124.dp x 82.dp, RoundedCornerShape(8.dp))
        Box(
            modifier = Modifier
                .size(width = 124.dp, height = 82.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(TvBodyColor),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isPrerelease) Icons.Rounded.RocketLaunch else Icons.Rounded.Sync,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(38.dp),
            )
        }

        // Cuello + peana fina centrada (48.dp)
        Box(
            modifier = Modifier
                .size(width = 8.dp, height = 7.dp)
                .background(TvBodyColor),
        )
        Box(
            modifier = Modifier
                .size(width = 48.dp, height = 4.dp)
                .clip(RoundedCornerShape(50))
                .background(TvBodyColor),
        )
    }
}

@Composable
private fun OtaFilledPillButton(
    text: String,
    containerColor: Color,
    focusedContainerColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    // Anillo exterior limpio del propio color del canal al enfocar (sin marco negro pegado)
    Box(
        modifier = modifier
            .graphicsLayer {
                val s = if (focused) 1.04f else 1f
                scaleX = s
                scaleY = s
            }
            .then(
                if (focused) {
                    Modifier
                        .border(2.dp, containerColor.copy(alpha = 0.45f), shape)
                        .padding(3.dp)
                } else {
                    Modifier.padding(3.dp)
                },
            ),
    ) {
        Button(
            onClick = onClick,
            shape = shape,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (focused) focusedContainerColor else containerColor,
                contentColor = Color.White,
            ),
            contentPadding = PaddingValues(horizontal = 20.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .onFocusChanged { focused = it.isFocused },
        ) {
            Text(
                text = text,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun OtaOutlinedPillButton(
    text: String,
    focusRingColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .graphicsLayer {
                val s = if (focused) 1.04f else 1f
                scaleX = s
                scaleY = s
            }
            .padding(3.dp),
    ) {
        OutlinedButton(
            onClick = onClick,
            shape = shape,
            border = BorderStroke(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) focusRingColor else OutlineBorderColor,
            ),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = if (focused) focusRingColor.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.65f),
                contentColor = TextPrimary,
            ),
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .onFocusChanged { focused = it.isFocused },
        ) {
            Text(
                text = text,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val COMMIT_HASH_REGEX = Regex("""\s*\([0-9a-f]{7,10}\)\s*$""")

private fun cleanChangelog(raw: String): String = raw
    .lineSequence()
    .map { it.trim() }
    .filter { it.isNotBlank() && !it.startsWith("##") && !it.startsWith("**Full Changelog**") }
    .map { line ->
        line.removePrefix("- ")
            .removePrefix("* ")
            .replace("`", "")
            .replace(COMMIT_HASH_REGEX, "")
            .trim()
    }
    .joinToString("\n")
