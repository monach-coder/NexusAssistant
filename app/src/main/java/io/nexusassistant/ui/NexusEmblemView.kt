/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/**
 * Canvas version of the Nexus Monach emblem. Keeping it in code lets the same
 * geometry scale cleanly on tablets without adding a raster dependency.
 */
class NexusEmblemView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val left = (width - size) / 2f
        val top = (height - size) / 2f
        val scale = size / 512f

        canvas.save()
        canvas.translate(left, top)
        canvas.scale(scale, scale)

        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            195f,
            154f,
            400f,
            intArrayOf(Color.rgb(32, 52, 72), Color.rgb(15, 27, 41), Color.rgb(8, 13, 20)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(256f, 256f, 244f, paint)

        paint.shader = aquaGradient()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        canvas.drawCircle(256f, 256f, 218f, paint)

        paint.shader = null
        paint.color = Color.argb(110, 98, 232, 216)
        paint.strokeWidth = 2f
        canvas.drawCircle(256f, 256f, 154f, paint)
        listOf(
            floatArrayOf(256f, 84f, 256f, 126f),
            floatArrayOf(256f, 386f, 256f, 428f),
            floatArrayOf(84f, 256f, 126f, 256f),
            floatArrayOf(386f, 256f, 428f, 256f),
        ).forEach { canvas.drawLine(it[0], it[1], it[2], it[3], paint) }

        paint.shader = goldGradient()
        paint.strokeWidth = 26f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        path.reset()
        path.moveTo(161f, 357f)
        path.lineTo(161f, 206f)
        path.lineTo(210f, 279f)
        path.lineTo(256f, 214f)
        path.lineTo(302f, 279f)
        path.lineTo(351f, 206f)
        path.lineTo(351f, 357f)
        canvas.drawPath(path, paint)

        paint.shader = aquaGradient()
        paint.strokeWidth = 17f
        path.reset()
        path.moveTo(189f, 357f)
        path.lineTo(189f, 266f)
        path.lineTo(256f, 357f)
        path.lineTo(323f, 266f)
        path.lineTo(323f, 357f)
        canvas.drawPath(path, paint)

        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = Color.rgb(11, 20, 31)
        canvas.drawCircle(256f, 256f, 28f, paint)
        paint.style = Paint.Style.STROKE
        paint.shader = aquaGradient()
        paint.strokeWidth = 7f
        canvas.drawCircle(256f, 256f, 28f, paint)
        paint.style = Paint.Style.FILL
        paint.shader = goldGradient()
        canvas.drawCircle(256f, 256f, 9f, paint)

        canvas.restore()
    }

    private fun aquaGradient() = LinearGradient(
        90f,
        70f,
        420f,
        450f,
        Color.rgb(143, 247, 233),
        Color.rgb(21, 127, 131),
        Shader.TileMode.CLAMP,
    )

    private fun goldGradient() = LinearGradient(
        150f,
        90f,
        370f,
        430f,
        Color.rgb(255, 240, 176),
        Color.rgb(140, 103, 44),
        Shader.TileMode.CLAMP,
    )
}
