package com.inkframe.feature.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkframe.core.model.Scene

internal enum class AnimationTool(val label: String, val icon: ActionIconKind, val search: String) {
    CAMERA("Motion", ActionIconKind.TWEEN_INBETWEEN, "camera keyframes graph ease curves pan zoom"),
    SHEET("X-sheet", ActionIconKind.TIMELINE_RAIL, "exposure holds timing animation"),
    JOINTS("Rig", ActionIconKind.TRANSFORM_GIZMO, "IK pose bend joints parent bones"),
    MESH("Weights", ActionIconKind.CHECKER, "mesh skin paint deform"),
    VOICE("Lip sync", ActionIconKind.OPACITY_DROP, "mouth voice audio"),
    NEW("New", ActionIconKind.PLUS, "blank project canvas"),
}

internal fun AnimationTool.initialLayer(scene: Scene, active: String?): String? {
    val editable = scene.layers.filterNot { it.locked }
    val selected = editable.firstOrNull { it.id == active }
    val linked = editable.filter { layer ->
        layer.motion.parent?.let { scene.layerById(it)?.locked == false } == true
    }
    val wave = linked.firstOrNull { it.id == "orbit-4" }
    return when (this) {
        AnimationTool.JOINTS -> linked.firstOrNull { it.id == active } ?: wave ?: linked.firstOrNull() ?: selected
        AnimationTool.MESH -> selected?.takeIf { it.motion.keys.isNotEmpty() } ?: wave ?:
            editable.firstOrNull { it.motion.keys.isNotEmpty() } ?: selected
        AnimationTool.VOICE -> editable.firstOrNull { it.name.contains("mouth", true) } ?: selected
        else -> return null
    }?.id ?: editable.firstOrNull()?.id ?: scene.layers.firstOrNull()?.id
}

@Composable
internal fun AnimationShortcuts(
    playing: Boolean, modifier: Modifier, compact: Boolean,
    onPlay: () -> Unit, onTool: (AnimationTool) -> Unit,
) {
    val shape = RoundedCornerShape(28.dp)
    val cyan = Color(0xFF89FFF1)
    Row(
        modifier.shadow(8.dp, shape).clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xF23E2958), Color(0xF619102E))))
            .border(1.dp, Color(0x99FFE0EF), shape).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(46.dp).clip(CircleShape)
            .semantics { contentDescription = if (playing) "Pause animation" else "Play animation" }
            .clickable(role = Role.Button, onClick = onPlay).padding(4.dp)
            .background(cyan, CircleShape), contentAlignment = Alignment.Center) {
            GlassActionVectorIcon(if (playing) ActionIconKind.PAUSE else ActionIconKind.PLAY,
                size = 22.dp, tint = Color(0xFF191332))
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            AnimationTool.entries.forEach { tool ->
                Row(Modifier.height(48.dp).clip(shape).clickable(role = Role.Button) { onTool(tool) }
                    .padding(horizontal = if (compact) 8.dp else 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!compact) GlassActionVectorIcon(tool.icon, size = 19.dp,
                        tint = if (tool == AnimationTool.NEW) Color(0xFFFFBC8A) else cyan)
                    Text(tool.label, color = Color.White, fontSize = if (compact) 12.sp else 14.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}
