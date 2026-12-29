package com.yourorg.appname.feature.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yourorg.appname.core.model.*
import kotlin.math.roundToLong

data class CutDraft(
    val id: String, val centerUs: Long, val maxUs: Long, val style: CutStyle?,
    val durationUs: Long, val all: Boolean = false, val replay: Int = 0,
) {
    fun applyTo(project: Project) = TimelineOperations.setTransition(project, id, style, durationUs, all)
}

@Composable
internal fun TransitionSheet(draft: CutDraft, change: (CutDraft) -> Unit, done: () -> Unit) {
    val accent = CapCutSheetColors.Accent
    var duration by remember(draft) { mutableFloatStateOf(draft.durationUs / 1_000_000f) }
    fun preview(value: CutDraft) = change(value.copy(replay = draft.replay + 1))
    CapCutToolSheet(title = "Transitions", onDone = done) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (style in listOf(null) + CutStyle.entries) {
                val chosen = style == draft.style
                Column(
                    Modifier.width(78.dp).height(68.dp)
                        .background(if (chosen) accent.copy(alpha = .13f) else CapCutSheetColors.Surface, RoundedCornerShape(5.dp))
                        .border(1.dp, if (chosen) accent else Color.Transparent, RoundedCornerShape(5.dp))
                        .semantics { selected = chosen }
                        .clickable(role = Role.Button) { preview(draft.copy(style = style)) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    val mark = when (style) {
                        null -> "∅"
                        CutStyle.FLASH -> "✦"
                        CutStyle.ZOOM_IN -> "↗"
                        CutStyle.ZOOM_OUT -> "↙"
                        CutStyle.WHIP -> "⇉"
                        CutStyle.BLUR -> "░"
                        CutStyle.SPIN -> "↻"
                        CutStyle.GLITCH -> "≋"
                        CutStyle.BLACK -> "◐"
                    }
                    Text(mark, color = if (chosen) accent else Color.White, fontSize = 22.sp)
                    Text(style?.label ?: "None", color = if (chosen) accent else Color.White, fontSize = 12.sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(46.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Duration", color = Color.White, fontSize = 13.sp)
            if (draft.style != null && draft.maxUs > 100_000L) {
                ToolSlider(duration, { duration = it }, Modifier.weight(1f).padding(horizontal = 10.dp),
                    valueRange = .1f..(draft.maxUs / 1_000_000f),
                    onValueChangeFinished = {
                        preview(draft.copy(durationUs = (duration * 1_000_000).roundToLong().coerceAtMost(draft.maxUs)))
                    })
            } else Spacer(Modifier.weight(1f))
            Text(if (draft.style == null) "Off" else "%.2f s".format(duration), color = accent, fontSize = 13.sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (draft.all) "✓ All cuts" else "Apply to all cuts",
                color = if (draft.all) accent else Color.White,
                modifier = Modifier.clickable { change(draft.copy(all = !draft.all)) }.padding(vertical = 12.dp))
            Text("Replay", color = accent, modifier = Modifier.clickable { preview(draft) }.padding(12.dp))
        }
    }
}
