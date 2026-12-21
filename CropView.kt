package com.scanbuddy.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.min

/** Shows the photo with a 4-corner outline the user can drag to fine-tune the detected edges. */
class CropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var bitmap: Bitmap? = null
    private val pts = Array(4) { PointF() } // bitmap coordinates: TL, TR, BR, BL
    private var scale = 1f
    private var offX = 0f
    private var offY = 0f
    private var active = -1

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF00E5A0.toInt(); strokeWidth = 5f; style = Paint.Style.STROKE
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x3300E5A0; style = Paint.Style.FILL
    }
    private val handle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF00E5A0.toInt(); strokeWidth = 6f; style = Paint.Style.STROKE
    }

    fun setImage(bmp: Bitmap, corners: List<PointF>) {
        bitmap = bmp
        corners.forEachIndexed { i, p -> pts[i].set(p.x, p.y) }
        computeFit()
        invalidate()
    }

    fun getCorners(): List<PointF> = pts.map { PointF(it.x, it.y) }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        computeFit()
    }

    private fun computeFit() {
        val bmp = bitmap ?: return
        if (width == 0 || height == 0) return
        scale = min(width / bmp.width.toFloat(), height / bmp.height.toFloat())
        offX = (width - bmp.width * scale) / 2f
        offY = (height - bmp.height * scale) / 2f
    }

    private fun vx(p: PointF) = p.x * scale + offX
    private fun vy(p: PointF) = p.y * scale + offY

    override fun onDraw(canvas: Canvas) {
        val bmp = bitmap ?: return
        canvas.save()
        canvas.translate(offX, offY)
        canvas.scale(scale, scale)
        canvas.drawBitmap(bmp, 0f, 0f, null)
        canvas.restore()

        val path = Path().apply {
            moveTo(vx(pts[0]), vy(pts[0]))
            for (i in 1..3) lineTo(vx(pts[i]), vy(pts[i]))
            close()
        }
        canvas.drawPath(path, fill)
        canvas.drawPath(path, line)
        pts.forEach {
            canvas.drawCircle(vx(it), vy(it), 22f, handle)
            canvas.drawCircle(vx(it), vy(it), 22f, ring)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val bmp = bitmap ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                active = pts.indices.minByOrNull {
                    hypot((vx(pts[it]) - e.x).toDouble(), (vy(pts[it]) - e.y).toDouble())
                } ?: -1
                if (active >= 0 &&
                    hypot((vx(pts[active]) - e.x).toDouble(), (vy(pts[active]) - e.y).toDouble()) > 110
                ) active = -1
                return active >= 0
            }
            MotionEvent.ACTION_MOVE -> if (active >= 0) {
                pts[active].x = ((e.x - offX) / scale).coerceIn(0f, bmp.width.toFloat())
                pts[active].y = ((e.y - offY) / scale).coerceIn(0f, bmp.height.toFloat())
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> active = -1
        }
        return true
    }
}
