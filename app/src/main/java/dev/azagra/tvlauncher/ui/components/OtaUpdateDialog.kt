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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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

private val CardBackground = Color(0xFFF4F6F8)
private val IconCircleBg = Color(0xFFDCE8F7)
private val TextPrimary = Color(0xFF1A1C1E)
private val TextSecondary = Color(0xFF5F6368)
private val OutlineBorderColor = Color(0xFF747775)
private val TvBodyColor = Color(0xFF2C3036)

// Paleta Variante Estable
private val StableBlobColor = Color(0xFFE1F2E6)
private val StablePillBg = Color(0xFFCBEAD4)
private val StableBadgeAccent = Color(0xFF2E7D47)
private val StablePillText = Color(0xFF10381C)
private val StablePrimaryBtn = Color(0xFF358450)

// Paleta Variante Preliminar
private val PreBlobColor = Color(0xFFFDEBD6)
private val PrePillBg = Color(0xFFFCE0B6)
private val PreBadgeAccent = Color(0xFFA65110)
private val PreSparkleColor = Color(0xFFF2992E)
private val PrePillText = Color(0xFF3E1F05)
private val PrePrimaryBtn = Color(0xFFC65114)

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
    val pillBg = if (isPrerelease) PrePillBg else StablePillBg
    val pillText = if (isPrerelease) PrePillText else StablePillText
    val sparkleColor = if (isPrerelease) PreSparkleColor else StableBadgeAccent
    val primaryBtnColor = if (isPrerelease) PrePrimaryBtn else StablePrimaryBtn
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
                    .width(700.dp)
                    .clip(cardShape)
                    .background(CardBackground),
            ) {
                // Blob orgánico superior derecho recortado por el clip de la tarjeta.
                Canvas(modifier = Modifier.matchParentSize()) {
                    val w = size.width
                    val h = size.height
                    val path = Path().apply {
                        moveTo(w * 0.66f, 0f)
                        lineTo(w, 0f)
                        lineTo(w, h * 0.78f)
                        cubicTo(
                            w * 0.88f, h * 0.86f,
                            w * 0.72f, h * 0.82f,
                            w * 0.68f, h * 0.62f,
                        )
                        cubicTo(
                            w * 0.64f, h * 0.42f,
                            w * 0.60f, h * 0.22f,
                            w * 0.66f, 0f,
                        )
                        close()
                    }
                    drawPath(path = path, color = blobColor)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 28.dp),
                ) {
                    // Distribución superior en 3 columnas
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                    ) {
                        // Columna izquierda: Icono de la app en círculo 84.dp (#DCE8F7)
                        Box(
                            modifier = Modifier
                                .size(84.dp)
                                .clip(CircleShape)
                                .background(IconCircleBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_launcher_ota),
                                contentDescription = stringResource(R.string.ota_dialog_title),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(58.dp),
                            )
                        }

                        Spacer(Modifier.width(20.dp))

                        // Columna central: Título, píldora de canal, versión y changelog con scroll D-Pad
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.ota_dialog_title),
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )

                            Spacer(Modifier.height(8.dp))

                            // Píldora de canal
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(pillBg)
                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (isPrerelease) {
                                    Icon(
                                        imageVector = Icons.Rounded.Science,
                                        contentDescription = null,
                                        tint = PreBadgeAccent,
                                        modifier = Modifier.size(16.dp),
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(StableBadgeAccent),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(12.dp),
                                        )
                                    }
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

                            Spacer(Modifier.height(16.dp))

                            Text(
                                text = stringResource(R.string.ota_new_version_available, primary.version.displayTag),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Medium,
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
                                    .heightIn(max = 72.dp)
                                    .verticalScroll(scrollState)
                                    .focusable(enabled = scrollState.maxValue > 0)
                                    .onPreviewKeyEvent { e ->
                                        if (e.type == KeyEventType.KeyDown && scrollState.maxValue > 0) {
                                            when (e.key) {
                                                Key.DirectionDown -> {
                                                    if (scrollState.value < scrollState.maxValue) {
                                                        scope.launch { scrollState.animateScrollTo((scrollState.value + 48).coerceAtMost(scrollState.maxValue)) }
                                                        true
                                                    } else false
                                                }
                                                Key.DirectionUp -> {
                                                    if (scrollState.value > 0) {
                                                        scope.launch { scrollState.animateScrollTo((scrollState.value - 48).coerceAtLeast(0)) }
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
                                    fontSize = 15.sp,
                                    lineHeight = 20.sp,
                                    color = TextSecondary,
                                )
                            }
                        }

                        Spacer(Modifier.width(16.dp))

                        // Columna derecha: Ilustración TV (112.dp x 76.dp) + peana 44.dp + 3 destellos + icono 36.dp
                        TvUpdateIllustration(
                            isPrerelease = isPrerelease,
                            sparkleColor = sparkleColor,
                        )
                    }

                    Spacer(Modifier.height(24.dp))

                    // Botonera inferior o barras onduladas M3 Expressive en descarga / instalación
                    when (val phase = uiState.phase) {
                        OtaDialogPhase.Prompt -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val showStableSwitch = isPrerelease && stableOption != null
                                OtaOutlinedPillButton(
                                    text = stringResource(R.string.ota_action_dismiss),
                                    onClick = onDismiss,
                                    modifier = Modifier.weight(1f),
                                )
                                OtaFilledPillButton(
                                    text = stringResource(R.string.ota_action_update),
                                    containerColor = primaryBtnColor,
                                    onClick = onUpdatePrimary,
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusRequester(primaryButtonFocus),
                                )
                                if (showStableSwitch) {
                                    OtaOutlinedPillButton(
                                        text = stringResource(R.string.ota_action_switch_stable),
                                        onClick = onUpdateStable,
                                        modifier = Modifier.weight(1.25f),
                                    )
                                }
                            }
                        }

                        is OtaDialogPhase.Downloading -> {
                            val percent = (phase.progress * 100f).toInt().coerceIn(0, 100)
                            val mbDone = phase.downloadedBytes / (1024f * 1024f)
                            val mbTotal = phase.totalBytes / (1024f * 1024f)
                            Column(modifier = Modifier.fillMaxWidth()) {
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
                            Column(modifier = Modifier.fillMaxWidth()) {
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
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = stringResource(R.string.ota_permission_needed),
                                    fontSize = 14.sp,
                                    color = PreBadgeAccent,
                                )
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    OtaOutlinedPillButton(
                                        text = stringResource(R.string.ota_action_dismiss),
                                        onClick = onDismiss,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OtaFilledPillButton(
                                        text = stringResource(R.string.ota_action_retry_install),
                                        containerColor = primaryBtnColor,
                                        onClick = onRetryInstall,
                                        modifier = Modifier
                                            .weight(1f)
                                            .focusRequester(primaryButtonFocus),
                                    )
                                }
                            }
                        }

                        is OtaDialogPhase.Error -> {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = stringResource(R.string.ota_download_error, phase.message),
                                    fontSize = 14.sp,
                                    color = PreBadgeAccent,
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
                                        onClick = onDismiss,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OtaFilledPillButton(
                                        text = stringResource(R.string.ota_action_retry),
                                        containerColor = primaryBtnColor,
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
        modifier = Modifier.padding(top = 2.dp),
    ) {
        // 3 rayitas de destello arriba a la derecha del televisor
        Canvas(
            modifier = Modifier
                .width(112.dp)
                .height(20.dp),
        ) {
            val stroke = 3.2.dp.toPx()
            val right = size.width * 0.86f
            val baseY = size.height * 0.88f
            // Izquierda inclinada
            drawLine(
                color = sparkleColor,
                start = Offset(right - 22.dp.toPx(), baseY - 2.dp.toPx()),
                end = Offset(right - 26.dp.toPx(), baseY - 14.dp.toPx()),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            // Central vertical
            drawLine(
                color = sparkleColor,
                start = Offset(right - 10.dp.toPx(), baseY - 4.dp.toPx()),
                end = Offset(right - 8.dp.toPx(), baseY - 18.dp.toPx()),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            // Derecha inclinada
            drawLine(
                color = sparkleColor,
                start = Offset(right + 1.dp.toPx(), baseY),
                end = Offset(right + 10.dp.toPx(), baseY - 10.dp.toPx()),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }

        // Pantalla del televisor (112.dp x 76.dp, RoundedCornerShape(8.dp))
        Box(
            modifier = Modifier
                .size(width = 112.dp, height = 76.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(TvBodyColor),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isPrerelease) Icons.Rounded.RocketLaunch else Icons.Rounded.Sync,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(36.dp),
            )
        }

        // Cuello + peana fina centrada (44.dp)
        Box(
            modifier = Modifier
                .size(width = 8.dp, height = 6.dp)
                .background(TvBodyColor),
        )
        Box(
            modifier = Modifier
                .size(width = 44.dp, height = 4.dp)
                .clip(RoundedCornerShape(50))
                .background(TvBodyColor),
        )
    }
}

@Composable
private fun OtaFilledPillButton(
    text: String,
    containerColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Button(
        onClick = onClick,
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = Color.White,
        ),
        contentPadding = PaddingValues(horizontal = 18.dp),
        modifier = modifier
            .height(50.dp)
            .onFocusChanged { focused = it.isFocused }
            .graphicsLayer {
                val s = if (focused) 1.03f else 1f
                scaleX = s
                scaleY = s
            }
            .then(
                if (focused) Modifier.border(2.5.dp, TextPrimary, shape) else Modifier,
            ),
    ) {
        Text(
            text = text,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun OtaOutlinedPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    OutlinedButton(
        onClick = onClick,
        shape = shape,
        border = BorderStroke(
            width = if (focused) 2.5.dp else 1.dp,
            color = if (focused) TextPrimary else OutlineBorderColor,
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (focused) Color(0x14000000) else Color.Transparent,
            contentColor = TextPrimary,
        ),
        contentPadding = PaddingValues(horizontal = 14.dp),
        modifier = modifier
            .height(50.dp)
            .onFocusChanged { focused = it.isFocused }
            .graphicsLayer {
                val s = if (focused) 1.03f else 1f
                scaleX = s
                scaleY = s
            },
    ) {
        Text(
            text = text,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun cleanChangelog(raw: String): String = raw
    .lineSequence()
    .map { it.trim() }
    .filter { it.isNotBlank() && !it.startsWith("##") && !it.startsWith("**Full Changelog**") }
    .map { line -> line.removePrefix("- ").removePrefix("* ").replace("`", "") }
    .joinToString("\n")
