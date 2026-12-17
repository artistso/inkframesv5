package com.inkframe.feature.canvas

import com.inkframe.core.common.Vec2
import com.inkframe.core.common.ViewportTransform
import kotlin.math.sqrt

/** A view of the existing document, never a resize or a crop of its cel textures. */
internal class CirclePaper(width: Float, height: Float) {
    private val center = Vec2(width / 2f, height / 2f)
    private val radius = minOf(width, height) / 2f

    fun fit(viewW: Float, viewH: Float): ViewportTransform {
        val scale = minOf(viewW, viewH) / (2f * radius)
        return ViewportTransform(scale, 0f, viewW / 2f - center.x * scale, viewH / 2f - center.y * scale)
    }

    fun contains(p: Vec2): Boolean {
        val x = p.x - center.x
        val y = p.y - center.y
        return x * x + y * y <= radius * radius
    }

    /** Intersect the actual last pen segment so a fast angled exit doesn't hook sideways. */
    fun exit(from: Vec2, to: Vec2): Vec2 {
        val v = to - from
        val offset = from - center
        val a = v.x * v.x + v.y * v.y
        if (a <= 0f) return from
        val b = offset.x * v.x + offset.y * v.y
        val c = offset.x * offset.x + offset.y * offset.y - radius * radius
        val t = (-b + sqrt((b * b - a * c).coerceAtLeast(0f))) / a
        return from + v * t.coerceIn(0f, 1f)
    }
}
