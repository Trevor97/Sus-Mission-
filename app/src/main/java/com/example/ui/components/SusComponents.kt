package com.example.ui.components

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.game.ToastBanner
import com.example.model.AppearanceMode
import com.example.model.PlayerSummary
import com.example.model.ReactionEmoji
import com.example.ui.theme.ArchivoFamily
import com.example.ui.theme.DangerRed
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalSusTokens
import com.example.ui.theme.TextMutedOnCream
import com.example.ui.theme.TextOnCream

@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }
}

/**
 * Outer Cream (#f8f0e4) or Dark backdrop framing the rounded near-black (#110e17) phone shell.
 */
@Composable
fun SusPhoneFrame(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val tokens = LocalSusTokens.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.outerBackdrop)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp),
            shape = RoundedCornerShape(32.dp),
            color = tokens.phoneFrame,
            border = BorderStroke(2.dp, tokens.panelBorder),
            tonalElevation = 0.dp
        ) {
            Box(modifier = Modifier.fillMaxSize(), content = content)
        }
    }
}

@Composable
fun SusPanel(
    modifier: Modifier = Modifier,
    borderColor: Color = LocalSusTokens.current.panelBorder,
    backgroundColor: Color = LocalSusTokens.current.panel,
    cornerRadius: Dp = 22.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerRadius),
        color = backgroundColor,
        border = BorderStroke(2.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

/**
 * Chunky 3D push-button with darker bottom edge that physically depresses on tap.
 */
@Composable
fun ChunkyButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    faceColor: Color = LocalSusTokens.current.accent,
    edgeColor: Color = LocalSusTokens.current.accentDarkEdge,
    textColor: Color = LocalSusTokens.current.onAccent,
    testTag: String = "chunky_button",
    leadingEmoji: String? = null
) {
    val reducedMotion = rememberReducedMotion()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val lipHeight = 5.dp
    val pressOffset by animateDpAsState(
        targetValue = if (pressed && enabled) 4.dp else 0.dp,
        animationSpec = spring(stiffness = if (reducedMotion) 10_000f else 900f),
        label = "chunky_offset"
    )
    val actualFace = if (enabled) faceColor else Color(0xFF2E283B)
    val actualEdge = if (enabled) edgeColor else Color(0xFF1D1927)
    val actualText = if (enabled) textColor else Color(0xFF7B738F)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .testTag(testTag)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
    ) {
        // Bottom 3D lip
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .align(Alignment.BottomCenter)
                .clip(RoundedCornerShape(18.dp))
                .background(actualEdge)
        )
        // Top depressible face
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .offset(y = pressOffset)
                .clip(RoundedCornerShape(18.dp))
                .background(actualFace)
                .border(2.dp, actualEdge.copy(alpha = 0.7f), RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                if (leadingEmoji != null) {
                    Text(text = leadingEmoji, fontSize = 18.sp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = text.uppercase(),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFamily = ArchivoFamily,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.8.sp
                    ),
                    color = actualText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun EmojiHeaderBar(
    emoji: String,
    eyebrow: String,
    title: String,
    onCycleAppearance: (() -> Unit)? = null,
    appearanceMode: AppearanceMode = AppearanceMode.SYSTEM,
    trailingBadge: String? = null,
    onBack: (() -> Unit)? = null
) {
    val tokens = LocalSusTokens.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            modifier = Modifier
                .size(48.dp)
                .let { mod ->
                    if (onBack != null) mod.clickable(onClick = onBack) else mod
                },
            shape = RoundedCornerShape(15.dp),
            color = tokens.panel,
            border = BorderStroke(2.dp, tokens.accent.copy(alpha = 0.65f))
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(text = emoji, fontSize = 22.sp)
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = eyebrow.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (trailingBadge != null) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = tokens.panelElevated,
                border = BorderStroke(1.5.dp, tokens.panelBorder)
            ) {
                Text(
                    text = trailingBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.accent,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        if (onCycleAppearance != null) {
            IconButton(
                onClick = onCycleAppearance,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("appearance_toggle")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Contrast,
                    contentDescription = "Theme: ${appearanceMode.label}",
                    tint = tokens.textSecondary
                )
            }
        }
    }
}

@Composable
fun OptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingEmoji: String? = null,
    accentOverride: Color? = null,
    testTag: String = "option_chip"
) {
    val tokens = LocalSusTokens.current
    val activeAccent = accentOverride ?: tokens.accent
    Surface(
        modifier = modifier
            .testTag(testTag)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) activeAccent else tokens.panel,
        border = BorderStroke(2.dp, if (selected) activeAccent else tokens.panelBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (leadingEmoji != null) {
                Text(text = leadingEmoji, fontSize = 16.sp)
            }
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
                color = if (selected) tokens.onAccent else tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScorePillsRow(
    players: List<PlayerSummary>,
    viewerId: String
) {
    val tokens = LocalSusTokens.current
    val sorted = remember(players) {
        players.sortedByDescending { it.points }
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        sorted.forEachIndexed { index, player ->
            val isViewer = player.id == viewerId
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (isViewer) tokens.accent.copy(alpha = 0.20f) else tokens.panel,
                border = BorderStroke(
                    width = if (isViewer) 2.dp else 1.5.dp,
                    color = if (isViewer) tokens.accent else tokens.panelBorder
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (index == 0 && player.points > 0) {
                        Text(text = "👑", fontSize = 12.sp)
                    }
                    Text(
                        text = if (isViewer) "${player.name} (you)" else player.name,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (isViewer) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (isViewer) tokens.accent else tokens.textPrimary
                    )
                    Text(
                        text = "${player.points}p",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isViewer) tokens.accent else tokens.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
fun RingTimerWithCounters(
    progress: Float?, // null = untimed (shows ∞)
    centerLabel: String,
    doneCount: Int,
    pendingCount: Int,
    failedCount: Int
) {
    val tokens = LocalSusTokens.current
    val animatedProgress by animateFloatAsState(
        targetValue = (progress ?: 1f).coerceIn(0f, 1f),
        label = "ring_progress"
    )
    val ringColor = when {
        progress == null -> tokens.accent
        progress < 0.22f -> DangerRed
        else -> tokens.accent
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(modifier = Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeWidth = 7.dp.toPx()
                    val pad = strokeWidth / 2f
                    val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                    drawArc(
                        color = Color(0xFF2E283D),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(pad, pad),
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = ringColor,
                        startAngle = -90f,
                        sweepAngle = 360f * animatedProgress,
                        useCenter = false,
                        topLeft = Offset(pad, pad),
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )
                }
                Text(
                    text = centerLabel,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = if (progress == null) 22.sp else 13.sp
                    ),
                    color = tokens.textPrimary
                )
            }
            Column {
                Text(
                    text = if (progress == null) "UNTIMED ROUND" else "MISSION TIMER",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textSecondary
                )
                Text(
                    text = if (progress == null) "+1 pt per mission" else "+2 pts per mission",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.accent
                )
            }
        }

        // Mono +done / pending / -failed counters
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = tokens.panel,
            border = BorderStroke(2.dp, tokens.panelBorder)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "+$doneCount",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.accent
                )
                Text(
                    text = "$pendingCount",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.textPrimary
                )
                Text(
                    text = "-$failedCount",
                    style = MaterialTheme.typography.labelMedium,
                    color = DangerRed
                )
            }
        }
    }
}

@Composable
fun CreamMissionCard(
    slot: Int,
    totalSlots: Int,
    pointsWorth: Int,
    missionText: String,
    awaitingConfirmation: Boolean,
    targetName: String,
    allResolved: Boolean,
    doneCount: Int,
    failedCount: Int
) {
    val tokens = LocalSusTokens.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(40.dp),
        color = tokens.creamCard,
        border = BorderStroke(2.dp, tokens.accent.copy(alpha = 0.85f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = tokens.phoneFrame
                ) {
                    Text(
                        text = if (allResolved) "DEBRIEF READY" else "MISSION $slot OF $totalSlots",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.accent,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = tokens.accent
                ) {
                    Text(
                        text = "WORTH +$pointsWorth PT${if (pointsWorth > 1) "S" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.onAccent,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            if (allResolved) {
                Text(
                    text = "All 3 missions resolved!",
                    style = MaterialTheme.typography.headlineLarge.copy(fontFamily = ArchivoFamily),
                    color = TextOnCream
                )
                Text(
                    text = "You cleared $doneCount and blew $failedCount. Watch the room, react to players, and wait for the host to start the reveal.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextMutedOnCream
                )
            } else {
                Text(
                    text = missionText,
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontFamily = ArchivoFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 24.sp,
                        lineHeight = 30.sp
                    ),
                    color = TextOnCream
                )
                if (awaitingConfirmation) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = tokens.phoneFrame
                    ) {
                        Text(
                            text = "🔐 Encrypted claim sent to $targetName — waiting for their tap",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.accent,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                } else {
                    Text(
                        text = "Target: $targetName · Keep a straight face.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMutedOnCream
                    )
                }
            }
        }
    }
}

@Composable
fun CreamToastOverlay(
    toast: ToastBanner?,
    onReact: (ReactionEmoji) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSusTokens.current
    AnimatedVisibility(
        visible = toast != null,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = modifier
    ) {
        if (toast != null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                shape = RoundedCornerShape(24.dp),
                color = tokens.creamCard,
                border = BorderStroke(2.dp, if (toast.isRoast) DangerRed else tokens.accent),
                shadowElevation = 8.dp
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = toast.title.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (toast.isRoast) DangerRed else TextMutedOnCream
                            )
                            Text(
                                text = toast.body,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextOnCream
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss toast",
                                tint = TextMutedOnCream
                            )
                        }
                    }

                    if (toast.canReact) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ReactionEmoji.entries.forEach { emoji ->
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .clickable { onReact(emoji) },
                                    shape = RoundedCornerShape(14.dp),
                                    color = tokens.phoneFrame
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(text = emoji.glyph, fontSize = 20.sp, textAlign = TextAlign.Center)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
