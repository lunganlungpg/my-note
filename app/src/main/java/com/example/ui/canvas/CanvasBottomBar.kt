package com.example.ui.canvas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.DrawingTool
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltOnContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.DarkPillAccent
import com.example.ui.theme.DarkPillSurface
import com.example.ui.theme.DarkPillText
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.SlateInk
import com.example.ui.theme.SlateInkMuted
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.TargetRed
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun CanvasBottomBar(
    currentPageIndex: Int,
    totalPages: Int,
    zoom: Float,
    activeTool: DrawingTool,
    isSolving: Boolean,
    isRetryingHighAccuracy: Boolean,
    isConvertingCalligraphy: Boolean,
    autoSolveEnabled: Boolean,
    hasPairedAi: Boolean,
    activeProviderLabel: String,
    lastSolveLatencyMs: Long?,
    hasLassoSelection: Boolean,
    previewCount: Int = 0,
    hasInkStrokes: Boolean = false,
    stylusOnlyMode: Boolean = false,
    onOpenSettings: () -> Unit,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
    onAddPage: () -> Unit,
    onResetZoom: () -> Unit,
    onStepZoom: (Float) -> Unit = {},
    onAcceptAllPreviews: () -> Unit = {},
    onSolveAllEquals: () -> Unit = {},
    onReSolveLasso: () -> Unit,
    onPlotLassoToGraph: () -> Unit = {},
    onConvertLassoToCalligraphy: () -> Unit,
    onDeleteLasso: () -> Unit,
    onClearLasso: () -> Unit,
    onOpenUnitConverter: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Floating Lasso Action Bar (Move, Re-solve, Calligraphy, Delete)
        AnimatedVisibility(
            visible = hasLassoSelection,
            enter = fadeIn(spring()) + slideInVertically(spring()) { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = StudioSurface,
                border = BorderStroke(1.dp, CobaltPrimary.copy(alpha = 0.45f)),
                shadowElevation = 6.dp,
                modifier = Modifier.testTag("lasso_action_bar"),
            ) {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    TextButton(
                        onClick = onConvertLassoToCalligraphy,
                        modifier = Modifier.testTag("lasso_calligraphy_button"),
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_calligraphy),
                            contentDescription = null,
                            tint = CobaltPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.action_to_calligraphy),
                            color = CobaltPrimary,
                        )
                    }
                    TextButton(
                        onClick = onReSolveLasso,
                        modifier = Modifier.testTag("lasso_resolve_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = null,
                            tint = CobaltPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.action_resolve),
                            color = CobaltPrimary,
                        )
                    }
                    TextButton(
                        onClick = onPlotLassoToGraph,
                        modifier = Modifier.testTag("lasso_graph_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ShowChart,
                            contentDescription = null,
                            tint = CobaltPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.action_plot_graph),
                            color = CobaltPrimary,
                        )
                    }
                    TextButton(
                        onClick = onDeleteLasso,
                        modifier = Modifier.testTag("lasso_delete_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = null,
                            tint = TargetRed,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.action_delete),
                            color = TargetRed,
                        )
                    }
                    IconButton(
                        onClick = onClearLasso,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.cd_close_dialog),
                            tint = SlateInkMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        // Quick Unit Converter Chip + Zoom Controls Pill + 1-Tap Batch Accept-All Chip (compact 1-handed access)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                onClick = onOpenUnitConverter,
                shape = RoundedCornerShape(20.dp),
                color = StudioSurface.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, StudioBorder),
                shadowElevation = 4.dp,
                modifier = Modifier.testTag("quick_unit_converter_button"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.SwapHoriz,
                        contentDescription = stringResource(R.string.cd_open_unit_converter),
                        tint = CobaltPrimary,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = stringResource(R.string.action_units),
                        style = MaterialTheme.typography.labelMedium,
                        color = SlateInk,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            AnimatedVisibility(
                visible = previewCount > 0 && !hasLassoSelection && !isSolving,
                enter = fadeIn(spring()) + slideInVertically(spring()) { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
            ) {
                Surface(
                    onClick = onAcceptAllPreviews,
                    shape = RoundedCornerShape(22.dp),
                    color = EmeraldSuccess,
                    shadowElevation = 5.dp,
                    modifier = Modifier.testTag("accept_all_previews_chip"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DoneAll,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = if (previewCount == 1) {
                                "Accept 1"
                            } else {
                                "${stringResource(R.string.action_accept_all)} ($previewCount)"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            val safeZoom = ViewportTransformMath.clampZoom(zoom)
            val zoomPercent = (safeZoom * 100f).roundToInt()
            val isZoomed = abs(safeZoom - ViewportTransformMath.DEFAULT_ZOOM) > 0.02f
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = StudioSurface.copy(alpha = 0.96f),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isZoomed) CobaltPrimary.copy(alpha = 0.55f) else StudioBorder,
                ),
                shadowElevation = 5.dp,
                modifier = Modifier.testTag("zoom_controls_pill"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    IconButton(
                        onClick = { onStepZoom(0.8f) },
                        enabled = safeZoom > ViewportTransformMath.MIN_ZOOM + 0.01f,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("zoom_out_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Remove,
                            contentDescription = stringResource(R.string.cd_zoom_out),
                            tint = if (safeZoom > ViewportTransformMath.MIN_ZOOM + 0.01f) {
                                SlateInk
                            } else {
                                SlateInkMuted.copy(alpha = 0.35f)
                            },
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    Surface(
                        onClick = onResetZoom,
                        shape = RoundedCornerShape(14.dp),
                        color = if (isZoomed) CobaltContainer else Color.Transparent,
                        modifier = Modifier.testTag("zoom_reset_button"),
                    ) {
                        Text(
                            text = "$zoomPercent%",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono),
                            color = if (isZoomed) CobaltOnContainer else SlateInk,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        )
                    }

                    IconButton(
                        onClick = { onStepZoom(1.25f) },
                        enabled = safeZoom < ViewportTransformMath.MAX_ZOOM - 0.01f,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("zoom_in_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = stringResource(R.string.cd_zoom_in),
                            tint = if (safeZoom < ViewportTransformMath.MAX_ZOOM - 0.01f) {
                                SlateInk
                            } else {
                                SlateInkMuted.copy(alpha = 0.35f)
                            },
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        // Bottom Row: Dark Live Status Pill (with real-time latency badge) + Page Switcher
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                onClick = { if (!hasPairedAi) onOpenSettings() },
                shape = RoundedCornerShape(24.dp),
                color = DarkPillSurface.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .weight(1f)
                    .testTag("live_maths_status_banner"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (isSolving || isConvertingCalligraphy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = DarkPillAccent,
                        )
                    } else if (!hasPairedAi) {
                        Icon(
                            imageVector = Icons.Filled.Key,
                            contentDescription = null,
                            tint = DarkPillAccent,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Icon(
                            imageVector = if (lastSolveLatencyMs != null) Icons.Filled.Bolt else Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = if (lastSolveLatencyMs != null) EmeraldSuccess else DarkPillAccent,
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    val zoomPctLabel = "${(ViewportTransformMath.clampZoom(zoom) * 100f).roundToInt()}%"
                    val bannerText = when {
                        !hasPairedAi -> "Tap to pair an AI key (Gemini, OpenAI, Claude, Groq…)"
                        isConvertingCalligraphy -> stringResource(R.string.calligraphy_converting_banner)
                        isSolving && isRetryingHighAccuracy -> stringResource(R.string.live_maths_banner_retrying)
                        isSolving -> "$activeProviderLabel solving…"
                        activeTool == DrawingTool.CALLIGRAPHY -> stringResource(R.string.calligraphy_live_banner)
                        !autoSolveEnabled -> stringResource(R.string.live_maths_banner_paused)
                        stylusOnlyMode -> "$activeProviderLabel ready · Finger pans · $zoomPctLabel"
                        else -> "$activeProviderLabel ready · write = or || · $zoomPctLabel"
                    }

                    Text(
                        text = bannerText,
                        style = MaterialTheme.typography.bodySmall,
                        color = DarkPillText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    // Compact live latency & AI badge
                    if (!isSolving && !isConvertingCalligraphy && lastSolveLatencyMs != null && lastSolveLatencyMs > 0L) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color.White.copy(alpha = 0.12f),
                        ) {
                            Text(
                                text = "${lastSolveLatencyMs}ms",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = EmeraldSuccess,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }

                    // 1-Tap Scan & Solve All '=' safety net button whenever ink strokes exist
                    if (hasPairedAi && hasInkStrokes && !isSolving && !isConvertingCalligraphy) {
                        Surface(
                            onClick = onSolveAllEquals,
                            shape = RoundedCornerShape(14.dp),
                            color = CobaltPrimary,
                            modifier = Modifier.testTag("solve_all_equals_button"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AutoAwesome,
                                    contentDescription = stringResource(R.string.cd_solve_all_equals),
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = stringResource(R.string.action_solve_all_equals),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                )
                            }
                        }
                    }
                }
            }

            // Bottom-Right Page Switcher Pill
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = StudioSurface.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, StudioBorder),
                shadowElevation = 6.dp,
                modifier = Modifier.testTag("page_switcher_pill"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    if (totalPages > 1) {
                        IconButton(
                            onClick = onPreviousPage,
                            enabled = currentPageIndex > 0,
                            modifier = Modifier
                                .size(38.dp)
                                .testTag("prev_page_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = stringResource(R.string.cd_prev_page),
                                tint = if (currentPageIndex > 0) SlateInk else SlateInkMuted.copy(alpha = 0.35f),
                            )
                        }
                    }

                    Text(
                        text = "${currentPageIndex + 1}/${totalPages.coerceAtLeast(1)}",
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                        color = SlateInk,
                        modifier = Modifier
                            .padding(horizontal = 8.dp)
                            .testTag("page_indicator_text"),
                    )

                    if (totalPages > 1) {
                        IconButton(
                            onClick = onNextPage,
                            enabled = currentPageIndex < totalPages - 1,
                            modifier = Modifier
                                .size(38.dp)
                                .testTag("next_page_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = stringResource(R.string.cd_next_page),
                                tint = if (currentPageIndex < totalPages - 1) SlateInk else SlateInkMuted.copy(alpha = 0.35f),
                            )
                        }
                    }

                    Surface(
                        onClick = onAddPage,
                        shape = RoundedCornerShape(18.dp),
                        color = CobaltPrimary,
                        modifier = Modifier
                            .padding(end = 2.dp)
                            .size(38.dp)
                            .testTag("add_page_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = stringResource(R.string.cd_add_page),
                            tint = Color.White,
                            modifier = Modifier.padding(7.dp),
                        )
                    }
                }
            }
        }
    }
}
