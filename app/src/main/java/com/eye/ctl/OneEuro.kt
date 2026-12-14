package com.eye.ctl

import kotlin.math.PI
import kotlin.math.abs

class OneEuro(var minCutoff: Float = 1.2f, private val beta: Float = 0.01f) {
    private var x: Float? = null
    private var dx = 0f
    private var t = 0L
    private fun alpha(cutoff: Float, dt: Float) = 1f / (1f + 1f / (2f * PI.toFloat() * cutoff * dt))
    fun filter(v: Float, now: Long): Float {
        val prev = x
        if (prev == null) { x = v; t = now; return v }
        val dt = ((now - t) / 1000f).coerceAtLeast(0.001f)
        t = now
        dx += alpha(1f, dt) * ((v - prev) / dt - dx)
        val r = prev + alpha(minCutoff + beta * abs(dx), dt) * (v - prev)
        x = r
        return r
    }
}
