package com.yourorg.appname.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Shared matte-dark CapCut bottom-sheet chrome colors. */
internal object CapCutSheetColors {
    val Background = Color(0xFF121216)
    val Surface = Color(0xFF1A1A22)
    val Border = Color(0xFF23232A)
    val Accent = Color(0xFF00D1FF)
    val OnAccent = Color(0xFF061318)
    val TextPrimary = Color(0xFFF4F4F7)
    val TextMuted = Color(0xFF8A8A98)
    val Danger = Color(0xFFFF5C5C)
}

/**
 * Unified CapCut-style dark bottom-sheet container used across every editor tool drawer:
 * - Matte dark `#121216` fill with crisp `1.dp` `#23232A` top divider
 * - Pinned header row (never scrolls off-screen) with optional leading/reset action,
 *   centered title or custom tabs, and cyan `✓` Done button on the right
 * - Body constrained to `heightIn(max = maxBodyHeight)` with `imePadding()` + `navigationBarsPadding()`
 */
@Composable
fun CapCutToolSheet(
    title: String? = null,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    doneTint: Color = CapCutSheetColors.Accent,
    maxBodyHeight: Dp = 280.dp,
    leadingAction: (@Composable () -> Unit)? = null,
    headerContent: (@Composable RowScope.() -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(CapCutSheetColors.Background)
            .navigationBarsPadding()
            .imePadding(),
    ) {
        HorizontalDivider(thickness = 1.dp, color = CapCutSheetColors.Border)

        // Pinned header row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (headerContent != null) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    content = headerContent,
                )
            } else {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (leadingAction != null) {
                        leadingAction()
                    }
                }
                if (title != null) {
                    Text(
                        text = title,
                        color = CapCutSheetColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    IconButton(onClick = onDone) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Done",
                            tint = doneTint,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                return@Row
            }

            IconButton(onClick = onDone) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Done",
                    tint = doneTint,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxBodyHeight)
                .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
            content = body,
        )
    }
}
