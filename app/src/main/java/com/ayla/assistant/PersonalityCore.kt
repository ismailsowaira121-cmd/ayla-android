package com.ayla.assistant

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// AYLA 2.0 animated personality core. The logo never stands still and every
// mode moves like its voice: AYLA gentle, JARVIS precise, FRIDAY fast,
// ULTRON menacing, MAYA soft, VENOM irregular/dangerous.
// Compose infinite transitions pause with the activity lifecycle (the frame
// clock stops in background), so there is no background battery drain.
@Composable
fun PersonalityCore(mode: AylaMode) {
    // Actual approved logo artwork (LogoArt), animated: continuous
    // rotation (speed/direction per mode), breathing scale pulse and a
    // pulsing glow halo behind. Canvas core remains as decode fallback.
    val bmp = remember(mode.id) { LogoArt.bitmap(mode.id) }
    if (bmp == null) { PersonalityCoreCanvas(mode); return }
    key(mode.id) {
        val spinMs = when (mode.id) {
            "friday" -> 6000
            "jarvis" -> 14000
            "venom" -> 18000
            "ultron" -> 24000
            "maya" -> 26000
            else -> 20000 // ayla
        }
        val dir = if (mode.id == "maya" || mode.id == "venom") -1f else 1f
        val pulseMs = when (mode.id) {
            "friday" -> 700
            "ultron" -> 1600
            "venom" -> 1300
            "maya" -> 2200
            "ayla" -> 2000
            else -> 1400
        }
        val transition = rememberInfiniteTransition(label = "logo-" + mode.id)
        val angle by transition.animateFloat(
            initialValue = 0f, targetValue = 360f * dir,
            animationSpec = infiniteRepeatable(tween(spinMs, easing = LinearEasing), RepeatMode.Restart),
            label = "logo-spin"
        )
        val pulse by transition.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(pulseMs, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "logo-pulse"
        )
        val accent = Color(mode.accent)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(170.dp)) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.28f + 0.22f * pulse),
                            accent.copy(alpha = 0.08f),
                            Color.Transparent
                        ),
                        center = center, radius = size.minDimension / 2f
                    ),
                    radius = size.minDimension / 2f
                )
            }
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = mode.label + " logo",
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(150.dp).graphicsLayer {
                    rotationZ = angle
                    val sc = 0.97f + 0.05f * pulse
                    scaleX = sc; scaleY = sc
                }
            )
        }
    }
}

@Composable
fun PersonalityCoreCanvas(mode: AylaMode) {
    // Restart the animation clock when the mode changes so speed/design
    // switch instantly on chip tap or voice mode command.
    key(mode.id) {
        val spinMs = when (mode.id) {
            "friday" -> 2600
            "jarvis" -> 7000
            "ultron" -> 11000
            "venom" -> 9000
            "maya" -> 13000
            else -> 10000 // ayla
        }
        val pulseMs = when (mode.id) {
            "friday" -> 700
            "ultron" -> 1900
            "venom" -> 1600
            "maya" -> 2200
            "ayla" -> 2000
            else -> 1400 // jarvis
        }
        val transition = rememberInfiniteTransition(label = "core-" + mode.id)
        val angle by transition.animateFloat(
            initialValue = 0f, targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(spinMs, easing = LinearEasing), RepeatMode.Restart),
            label = "spin"
        )
        val pulse by transition.animateFloat(
            initialValue = 0.72f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(pulseMs, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "pulse"
        )
        val accent = Color(mode.accent)
        val soft = Color(mode.soft)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(150.dp)) {
                val r = size.minDimension / 2f
                val sway = if (mode.id == "maya")
                    (sin(angle * PI / 180.0) * r * 0.05f).toFloat() else 0f
                val c = Offset(center.x + sway, center.y)

                // Layered premium glow: soft radial halo, depth disc, thin ring.
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.38f * pulse),
                            accent.copy(alpha = 0.14f * pulse),
                            Color.Transparent
                        ),
                        center = c, radius = r * 1.02f
                    ),
                    radius = r * 1.02f, center = c
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            soft.copy(alpha = 0.20f),
                            Color(0xFF050B18).copy(alpha = 0.55f),
                            Color(0xFF050B18).copy(alpha = 0.88f)
                        ),
                        center = Offset(c.x - r * 0.25f, c.y - r * 0.30f),
                        radius = r * 0.98f
                    ),
                    radius = r * 0.92f, center = c
                )
                drawCircle(accent.copy(alpha = 0.55f), radius = r * 0.92f, center = c,
                    style = Stroke(width = 3f))
                // Counter-rotating dashed-feel sparkle ring on every mode.
                for (i in 0 until 12) {
                    val rad = (-angle * 0.9f + i * 30f) * PI / 180.0
                    val rr = r * 0.92f
                    drawCircle(
                        if (i % 3 == 0) Color.White.copy(alpha = 0.9f) else soft.copy(alpha = 0.75f),
                        radius = if (i % 3 == 0) r * 0.030f else r * 0.020f,
                        center = Offset(
                            c.x + (cos(rad) * rr).toFloat(),
                            c.y + (sin(rad) * rr).toFloat())
                    )
                }
                // Glossy top-left highlight sweeping slowly with rotation.
                drawArc(
                    color = Color.White.copy(alpha = 0.20f),
                    startAngle = angle * 0.35f + 200f, sweepAngle = 55f,
                    useCenter = false,
                    topLeft = Offset(c.x - r * 0.86f, c.y - r * 0.86f),
                    size = Size(r * 1.72f, r * 1.72f),
                    style = Stroke(width = 10f, cap = StrokeCap.Round)
                )

                fun arc(radius: Float, start: Float, sweep: Float, color: Color,
                        width: Float, cap: StrokeCap = StrokeCap.Round) {
                    drawArc(
                        color = color, startAngle = start, sweepAngle = sweep,
                        useCenter = false,
                        topLeft = Offset(c.x - radius, c.y - radius),
                        size = Size(radius * 2f, radius * 2f),
                        style = Stroke(width = width, cap = cap)
                    )
                }
                fun orbitDot(radius: Float, deg: Float, dotR: Float, color: Color) {
                    val rad = deg * PI / 180.0
                    drawCircle(color, radius = dotR, center = Offset(
                        c.x + (cos(rad) * radius).toFloat(),
                        c.y + (sin(rad) * radius).toFloat()))
                }

                when (mode.id) {
                    "jarvis" -> {
                        // Precision segmented ring of ticks + steady arcs + diamond core.
                        for (i in 0 until 24) {
                            val rad = (angle * 0.5f + i * 15f) * PI / 180.0
                            val inner = r * 0.80f
                            val outer = if (i % 6 == 0) r * 0.90f else r * 0.85f
                            drawLine(
                                accent.copy(alpha = 0.85f),
                                Offset(c.x + (cos(rad) * inner).toFloat(), c.y + (sin(rad) * inner).toFloat()),
                                Offset(c.x + (cos(rad) * outer).toFloat(), c.y + (sin(rad) * outer).toFloat()),
                                strokeWidth = 4f, cap = StrokeCap.Round
                            )
                        }
                        for (i in 0 until 3) arc(r * 0.66f, angle + i * 120f, 80f, accent, 9f)
                        for (i in 0 until 6) arc(r * 0.50f, -angle + i * 60f, 30f, soft.copy(alpha = 0.85f), 5f)
                        val d = r * 0.24f * pulse
                        val diamond = Path().apply {
                            moveTo(c.x, c.y - d); lineTo(c.x + d * 0.72f, c.y)
                            lineTo(c.x, c.y + d); lineTo(c.x - d * 0.72f, c.y); close()
                        }
                        drawPath(diamond, soft)
                        drawCircle(Color.White, radius = r * 0.09f * pulse, center = c)
                    }
                    "friday" -> {
                        // Fast streaks + energetic rays.
                        for (i in 0 until 4) arc(r * 0.82f, angle * 1.6f + i * 90f, 46f, accent, 10f)
                        for (i in 0 until 8) {
                            val rad = (-angle * 1.2f + i * 45f) * PI / 180.0
                            drawLine(
                                soft.copy(alpha = 0.9f),
                                Offset(c.x + (cos(rad) * r * 0.46f).toFloat(), c.y + (sin(rad) * r * 0.46f).toFloat()),
                                Offset(c.x + (cos(rad) * r * 0.62f).toFloat(), c.y + (sin(rad) * r * 0.62f).toFloat()),
                                strokeWidth = 6f, cap = StrokeCap.Round
                            )
                        }
                        for (i in 0 until 3) orbitDot(r * 0.70f, angle * 2f + i * 120f, r * 0.045f, Color.White)
                        drawCircle(soft, radius = r * 0.30f * pulse, center = c)
                        drawCircle(Color.White, radius = r * 0.17f * pulse, center = c)
                    }
                    "ultron" -> {
                        // Angular armor segments (butt caps) + robotic eye core.
                        for (i in 0 until 5) arc(r * 0.84f, angle * 0.4f + i * 72f, 48f,
                            accent, 14f, StrokeCap.Butt)
                        for (i in 0 until 5) arc(r * 0.68f, -angle * 0.6f + i * 72f + 20f, 34f,
                            soft.copy(alpha = 0.75f), 8f, StrokeCap.Butt)
                        // Eye: wide ellipse, pupil swells on the slow pulse.
                        drawOval(
                            color = accent.copy(alpha = 0.28f),
                            topLeft = Offset(c.x - r * 0.46f, c.y - r * 0.26f),
                            size = Size(r * 0.92f, r * 0.52f)
                        )
                        drawOval(
                            color = soft,
                            topLeft = Offset(c.x - r * 0.46f, c.y - r * 0.26f),
                            size = Size(r * 0.92f, r * 0.52f),
                            style = Stroke(width = 5f)
                        )
                        drawCircle(accent, radius = r * 0.20f * pulse, center = c)
                        drawCircle(Color.White, radius = r * 0.08f * pulse, center = c)
                    }
                    "maya" -> {
                        // Soft flower petals slowly rotating + crescent arc.
                        rotate(angle * 0.5f, c) {
                            for (i in 0 until 5) {
                                val rad = i * 72f * PI / 180.0
                                drawCircle(
                                    soft.copy(alpha = 0.55f),
                                    radius = r * 0.30f * pulse,
                                    center = Offset(
                                        c.x + (cos(rad) * r * 0.42f).toFloat(),
                                        c.y + (sin(rad) * r * 0.42f).toFloat())
                                )
                            }
                        }
                        arc(r * 0.80f, -angle * 0.7f, 110f, accent, 7f)
                        arc(r * 0.80f, -angle * 0.7f + 180f, 60f, soft.copy(alpha = 0.8f), 5f)
                        for (i in 0 until 5) orbitDot(r * 0.88f, angle + i * 72f, r * 0.035f, soft)
                        drawCircle(accent, radius = r * 0.26f * pulse, center = c)
                        drawCircle(Color.White, radius = r * 0.14f * pulse, center = c)
                    }
                    "venom" -> {
                        // Irregular symbiote blob: radius wobbles with time.
                        val blob = Path()
                        val steps = 48
                        for (i in 0..steps) {
                            val deg = i * 360f / steps
                            val rad = deg * PI / 180.0
                            val wobble = 1f +
                                0.13f * sin((deg * 3f + angle * 2f) * PI / 180.0).toFloat() +
                                0.08f * sin((deg * 5f - angle * 3f) * PI / 180.0).toFloat()
                            val rr = r * 0.62f * wobble * (0.92f + 0.08f * pulse)
                            val x = c.x + (cos(rad) * rr).toFloat()
                            val y = c.y + (sin(rad) * rr).toFloat()
                            if (i == 0) blob.moveTo(x, y) else blob.lineTo(x, y)
                        }
                        blob.close()
                        drawPath(blob, Color(0xFF0A1F05))
                        drawPath(blob, accent, style = Stroke(width = 6f))
                        // Tendril arcs reaching out unevenly.
                        for (i in 0 until 4) arc(r * 0.84f, angle * (0.7f + i * 0.23f) + i * 97f,
                            38f + i * 9f, accent.copy(alpha = 0.85f), 7f)
                        // White fang shapes.
                        for (i in 0 until 4) {
                            val rad = (angle * 0.8f + i * 90f + 30f) * PI / 180.0
                            val bx = c.x + (cos(rad) * r * 0.40f).toFloat()
                            val by = c.y + (sin(rad) * r * 0.40f).toFloat()
                            val tx = c.x + (cos(rad) * r * 0.20f).toFloat()
                            val ty = c.y + (sin(rad) * r * 0.20f).toFloat()
                            val px = (-sin(rad) * r * 0.07f).toFloat()
                            val py = (cos(rad) * r * 0.07f).toFloat()
                            val fang = Path().apply {
                                moveTo(bx + px, by + py); lineTo(bx - px, by - py)
                                lineTo(tx, ty); close()
                            }
                            drawPath(fang, Color.White.copy(alpha = 0.92f))
                        }
                        drawCircle(accent, radius = r * 0.16f * pulse, center = c)
                        drawCircle(Color.White, radius = r * 0.07f * pulse, center = c)
                    }
                    else -> { // ayla
                        // Elegant delicate rings + orbiting dots, gentle breathing.
                        for (i in 0 until 3) arc(r * 0.80f, angle + i * 120f, 64f, accent, 7f)
                        for (i in 0 until 4) arc(r * 0.62f, -angle * 0.8f + i * 90f, 40f,
                            soft.copy(alpha = 0.85f), 5f)
                        for (i in 0 until 6) orbitDot(r * 0.90f, -angle * 1.3f + i * 60f,
                            r * 0.032f, soft)
                        drawCircle(soft.copy(alpha = 0.35f), radius = r * 0.42f * pulse, center = c)
                        drawCircle(soft, radius = r * 0.28f * pulse, center = c)
                        drawCircle(Color.White, radius = r * 0.16f * pulse, center = c)
                    }
                }
            }
        }
    }
}
