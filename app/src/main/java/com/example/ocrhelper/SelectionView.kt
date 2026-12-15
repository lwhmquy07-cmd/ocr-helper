package com.example.screenocr

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View

class SelectionView(
    context: Context,
    private val frame: Bitmap,
    private val onDone: (Rect?) -> Unit
) : View(context) {

    private var startX = 0f; private var startY = 0f
    private var curX = 0f; private var curY = 0f
    private var dragging = false
    private val dim = Paint().apply { color = Color.argb(120, 0, 0, 0) }
    private val border = Paint().apply {
        color = Color.CYAN; style = Paint.Style.STROKE; strokeWidth = 4f
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.argb(120, 0, 0, 0))
        if (dragging) {
            val r = RectF(minOf(startX, curX), minOf(startY, curY), maxOf(startX, curX), maxOf(startY, curY))
            canvas.drawRect(r, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
            canvas.drawRect(r, border)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> {
                startX = e.rawX; startY = e.rawY; curX = startX; curY = startY; dragging = true
            }
            MotionEvent.ACTION_MOVE -> { curX = e.rawX; curY = e.rawY; invalidate() }
            MotionEvent.ACTION_UP -> {
                dragging = false
                val rect = Rect(
                    minOf(startX, curX).toInt(), minOf(startY, curY).toInt(),
                    maxOf(startX, curX).toInt(), maxOf(startY, curY).toInt()
                )
                onDone(if (rect.width() > 20 && rect.height() > 20) rect else null)
            }
        }
        return true
    }
}
