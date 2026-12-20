package dev.azagra.tvlauncher.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
private val OutlineBorderIdle = Color(0xFFC4C7C5)
private val TvBodyColor = Color(0xFF2B303A)

// Paleta Variante Estable (verde)
private val StableBlobColor = Color(0xFFDDF1E3)
private val StableBlobSoftColor = Color(0xFFEBF7EE)
private val StablePillBg = Color(0xFFC9EAD3)
private val StableBadgeCircle = Color(0xFF247A43)
private val StablePillText = Color(0xFF10381C)
private val StablePrimaryBtn = Color(0xFF34824E)
private val StablePrimaryBtnFocused = Color(0xFF256B3D)
private val StableOutlinedFocusedBg = Color(0xFFE6F3EA)

// Paleta Variante Preliminar (ámbar / terracota)
private val PreBlobColor = Color(0xFFFDE6C7)
private val PreBlobSoftColor = Color(0xFFFFF2DF)
private val PrePillBg = Color(0xFFFDE0B0)
private val PreBadgeCircle = Color(0xFFF09D2B)
private val PreBadgeIconTint = Color(0xFF6B3200)
private val PreSparkleColor = Color(0xFFF5A623)
private val PrePillText = Color(0xFF3E1F05)
private val PrePrimaryBtn = Color(0xFFC24B12)
private val PrePrimaryBtnFocused = Color(0xFFA63A08)
private val PreOutlinedFocusedBg = Color(0xFFFDECD7)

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
    val outlinedFocusedBg = if (isPrerelease) PreOutlinedFocusedBg else StableOutlinedFocusedBg
    val primaryTrackColor = if (isPrerelease) PrePillBg else StablePillBg

    val primaryButtonFocus = remember { FocusRequester() }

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
            // Proporcionado para 1080p (960×540 dp) y 4K (escala automática en dp): ~62% del ancho de pantalla.
            val cardShape = RoundedCornerShape(28.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.64f)
                    .widthIn(min = 520.dp, max = 610.dp)
                    .clip(cardShape)
                    .background(CardBackground),
            ) {
                // Forma orgánica flotante en doble capa pastel detrás del televisor (sin invadir texto ni botones).
                Canvas(modifier = Modifier.matchParentSize()) {
                    val w = size.width
                    val h = size.height
                    val outerPath = Path().apply {
                        moveTo(w * 0.79f, h * 0.12f)
                        cubicTo(w * 0.88f, h * 0.01f, w * 0.99f, h * 0.08f, w * 0.99f, h * 0.34f)
                        cubicTo(w * 1.01f, h * 0.62f, w * 0.93f, h * 0.80f, w * 0.81f, h * 0.76f)
                        cubicTo(w * 0.71f, h * 0.72f, w * 0.70f, h * 0.44f, w * 0.73f, h * 0.27f)
                        cubicTo(w * 0.75f, h * 0.17f, w * 0.76f, h * 0.16f, w * 0.79f, h * 0.12f)
                        close()
                    }
                    drawPath(path = outerPath, color = blobSoftColor)

                    val innerPath = Path().apply {
                        moveTo(w * 0.82f, h * 0.18f)
                        cubicTo(w * 0.89f, h * 0.08f, w * 0.98f, h * 0.16f, w * 0.97f, h * 0.40f)
                        cubicTo(w * 0.96f, h * 0.64f, w * 0.89f, h * 0.74f, w * 0.79f, h * 0.70f)
                        cubicTo(w * 0.73f, h * 0.66f, w * 0.72f, h * 0.42f, w * 0.75f, h * 0.27f)
                        cubicTo(w * 0.77f, h * 0.20f, w * 0.79f, h * 0.22f, w * 0.82f, h * 0.18f)
                        close()
                    }
                    drawPath(path = innerPath, color = blobColor)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 26.dp, vertical = 22.dp),
                ) {
                    // Distribución superior en 3 columnas compactas
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Columna izquierda: Icono de la app en círculo 68.dp (#DCE8F7)
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(IconCircleBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_launcher_ota),
                                contentDescription = stringResource(R.string.ota_dialog_title),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(48.dp),
                            )
                        }

                        Spacer(Modifier.width(16.dp))

                        // Columna central: Título, píldora de canal, versión completa y resumen limpio
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.ota_dialog_title),
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )

                            Spacer(Modifier.height(6.dp))

                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(pillBg)
                                    .padding(start = 5.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(if (isPrerelease) PreBadgeCircle else StableBadgeCircle),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = if (isPrerelease) Icons.Rounded.Science else Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = if (isPrerelease) PreBadgeIconTint else Color.White,
                                        modifier = Modifier.size(12.dp),
                                    )
                                }
                                Text(
                                    text = stringResource(
                                        if (isPrerelease) R.string.ota_channel_prerelease else R.string.ota_channel_stable,
                                    ),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = pillText,
                                    maxLines = 1,
                                )
                            }

                            Spacer(Modifier.height(10.dp))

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
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Normal,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )

                            Spacer(Modifier.height(3.dp))

                            // Texto descriptivo limpio (sin volcar commits técnicos entrecortados)
                            Text(
                                text = stringResource(
                                    if (isPrerelease) R.string.ota_default_summary_prerelease
                                    else R.string.ota_default_summary_stable,
                                ),
                                fontSize = 13.sp,
                                lineHeight = 17.sp,
                                color = TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Spacer(Modifier.width(14.dp))

                        // Columna derecha: Ilustración TV compacta (98.dp x 64.dp) + peana 38.dp + 3 destellos
                        TvUpdateIllustration(
                            isPrerelease = isPrerelease,
                            sparkleColor = sparkleColor,
                        )
                    }

                    Spacer(Modifier.height(18.dp))

                    // Botonera inferior compacta y limpia o barra ondulada M3 Expressive
                    when (val phase = uiState.phase) {
                        OtaDialogPhase.Prompt -> {
                            val showStableSwitch = isPrerelease && stableOption != null
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = if (showStableSwitch) 8.dp else 44.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OtaOutlinedPillButton(
                                    text = stringResource(R.string.ota_action_dismiss),
                                    accentColor = primaryBtnColor,
                                    focusedBgColor = outlinedFocusedBg,
                                    onClick = onDismiss,
                                    modifier = Modifier.weight(1f),
                                )
                                OtaFilledPillButton(
                                    text = stringResource(R.string.ota_action_update),
                                    containerColor = primaryBtnColor,
                                    focusedContainerColor = primaryBtnFocusedColor,
                                    onClick = onUpdatePrimary,
                                    modifier = Modifier
                                        .weight(1.05f)
                                        .focusRequester(primaryButtonFocus),
                                )
                                if (showStableSwitch) {
                                    OtaOutlinedPillButton(
                                        text = stringResource(R.string.ota_action_switch_stable),
                                        accentColor = primaryBtnColor,
                                        focusedBgColor = outlinedFocusedBg,
                                        onClick = onUpdateStable,
                                        modifier = Modifier.weight(1.35f),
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
                                    .padding(horizontal = 8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(R.string.ota_downloading, phase.release.version.displayTag),
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = TextPrimary,
                                    )
                                    Text(
                                        text = if (phase.totalBytes > 0L) {
                                            String.format(Locale.US, "%d%% · %.1f / %.1f MB", percent, mbDone, mbTotal)
                                        } else {
                                            String.format(Locale.US, "%.1f MB", mbDone)
                                        },
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = TextSecondary,
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                LinearWavyProgressIndicator(
                                    progress = { phase.progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(10.dp),
                                    color = primaryBtnColor,
                                    trackColor = primaryTrackColor,
                                )
                            }
                        }

                        is OtaDialogPhase.Installing -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.ota_installing),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextPrimary,
                                )
                                Spacer(Modifier.height(8.dp))
                                LinearWavyProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(10.dp),
                                    color = primaryBtnColor,
                                    trackColor = primaryTrackColor,
                                )
                            }
                        }

                        is OtaDialogPhase.PermissionRequired -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.ota_permission_needed),
                                    fontSize = 13.sp,
                                    color = PreBadgeIconTint,
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    OtaOutlinedPillButton(
                                        text = stringResource(R.string.ota_action_dismiss),
                                        accentColor = primaryBtnColor,
                                        focusedBgColor = outlinedFocusedBg,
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
                                    .padding(horizontal = 8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.ota_download_error, phase.message),
                                    fontSize = 13.sp,
                                    color = PreBadgeIconTint,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    OtaOutlinedPillButton(
                                        text = stringResource(R.string.ota_action_dismiss),
                                        accentColor = primaryBtnColor,
                                        focusedBgColor = outlinedFocusedBg,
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
        modifier = Modifier.padding(end = 4.dp),
    ) {
        Canvas(
            modifier = Modifier
                .width(98.dp)
                .height(16.dp),
        ) {
            val stroke = 2.8.dp.toPx()
            val right = size.width * 0.74f
            val baseY = size.height * 0.86f
            drawLine(
                color = sparkleColor,
                start = Offset(right - 11.dp.toPx(), baseY - 1.dp.toPx()),
                end = Offset(right - 15.dp.toPx(), baseY - 10.dp.toPx()),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = sparkleColor,
                start = Offset(right - 1.dp.toPx(), baseY - 2.dp.toPx()),
                end = Offset(right + 1.dp.toPx(), baseY - 13.dp.toPx()),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = sparkleColor,
                start = Offset(right + 7.dp.toPx(), baseY + 1.dp.toPx()),
                end = Offset(right + 14.dp.toPx(), baseY - 7.dp.toPx()),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }

        Box(
            modifier = Modifier
                .size(width = 98.dp, height = 64.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(TvBodyColor),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isPrerelease) Icons.Rounded.RocketLaunch else Icons.Rounded.Sync,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(30.dp),
            )
        }

        Box(
            modifier = Modifier
                .size(width = 6.dp, height = 5.dp)
                .background(TvBodyColor),
        )
        Box(
            modifier = Modifier
                .size(width = 38.dp, height = 3.5.dp)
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
    Button(
        onClick = onClick,
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (focused) focusedContainerColor else containerColor,
            contentColor = Color.White,
        ),
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 0.dp,
            focusedElevation = 6.dp,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = modifier
            .height(42.dp)
            .onFocusChanged { focused = it.isFocused }
            .graphicsLayer {
                val s = if (focused) 1.04f else 1f
                scaleX = s
                scaleY = s
            },
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun OtaOutlinedPillButton(
    text: String,
    accentColor: Color,
    focusedBgColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    OutlinedButton(
        onClick = onClick,
        shape = shape,
        border = BorderStroke(
            width = if (focused) 1.5.dp else 1.dp,
            color = if (focused) accentColor else OutlineBorderIdle,
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (focused) focusedBgColor else Color.Transparent,
            contentColor = TextPrimary,
        ),
        contentPadding = PaddingValues(horizontal = 14.dp),
        modifier = modifier
            .height(42.dp)
            .onFocusChanged { focused = it.isFocused }
            .graphicsLayer {
                val s = if (focused) 1.04f else 1f
                scaleX = s
                scaleY = s
            },
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
