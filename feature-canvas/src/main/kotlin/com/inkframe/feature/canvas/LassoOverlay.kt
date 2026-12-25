package com.inkframe.feature.canvas

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkframe.core.common.QuadMapping
import com.inkframe.core.common.Vec2

/** Same local origin and camera as the texture. Keep handles a constant physical size. */
@Composable
internal fun LassoOverlay(view: CanvasView, tool: LassoTool, modifier: Modifier) {
    Canvas(modifier) {
        val camera = view.gestureViewport
        fun project(p: Vec2): Offset = camera.canvasToView(p).let { Offset(it.x, it.y) }
        val q = tool.quad
        val home = tool.home
        val ink = if (tool.valid) Color(0xFF72EFF9) else Color(0xFFFF9179)
        if (tool.trace.isNotEmpty()) {
            val path = Path()
            val mapping = q?.let(::QuadMapping)
            tool.trace.forEachIndexed { index, point ->
                val transformed = if (home == null || mapping == null) point else mapping.map(
                    (point.x - home.tl.x) / (home.tr.x - home.tl.x),
                    (point.y - home.tl.y) / (home.bl.y - home.tl.y),
                )
                val pos = project(transformed)
                if (index == 0) path.moveTo(pos.x, pos.y) else path.lineTo(pos.x, pos.y)
            }
            if (q != null) path.close()
            drawPath(path, Color(0xAD180D28), style = Stroke(width = 3.dp.toPx()))
            drawPath(path, ink, style = Stroke(width = 1.25.dp.toPx()))
        }
        if (q != null) {
            val handles = q.points.map { project(it) }
            handles.forEachIndexed { i, pos ->
                drawLine(Color(0xFF251331), pos, handles[(i + 1) % 4], 2.5.dp.toPx())
                drawLine(Color.White, pos, handles[(i + 1) % 4], 1.dp.toPx())
            }
            handles.forEach { center ->
                drawCircle(Color(0xEE301D40), 10.dp.toPx(), center)
                drawCircle(ink, 8.dp.toPx(), center, style = Stroke(width = 2.dp.toPx()))
                drawCircle(Color.White, 3.dp.toPx(), center)
            }
        }
    }
}

@Composable
internal fun LassoBar(state: StudioState, tool: LassoTool, palette: BetaPalette, modifier: Modifier) {
    BackHandler { tool.cancel() }
    LaunchedEffect(tool, state.project, state.activeLayerId, state.currentFrame, state.isPlaying) {
        tool.checkTarget()
    }
    val shape = RoundedCornerShape(22.dp)
    Column(modifier.background(Color(0xF0171024), shape).border(1.dp, palette.stroke, shape)
        .padding(horizontal = 12.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tool.message, color = Color.White, fontSize = 12.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ModalPill("CANCEL", palette, false, enabled = !tool.applying) { tool.cancel() }
            if (tool.home != null) {
                ModalPill("RESET", palette, false, !tool.applying && !tool.dragging) { tool.reset() }
                ModalPill("APPLY", palette, tool.canApply, tool.canApply) { tool.apply() }
            }
        }
    }
}
