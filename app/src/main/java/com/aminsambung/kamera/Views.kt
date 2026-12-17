package com.aminsambung.kamera
import android.content.Context
import android.graphics.*
import android.view.View

class Overlay(c: Context) : View(c) {
  var grid = false; set(v) { field = v; invalidate() }
  var hist: IntArray? = null; set(v) { field = v; invalidate() }
  private var focus: PointF? = null
  private val p = Paint(Paint.ANTI_ALIAS_FLAG)
  fun focusAt(x: Float, y: Float) { focus = PointF(x, y); invalidate(); postDelayed({ focus = null; invalidate() }, 1200) }
  override fun onDraw(c: Canvas) {
    p.strokeWidth = 2f
    if (grid) { p.color = 0x77FFFFFF
      for (i in 1..2) { c.drawLine(width * i / 3f, 0f, width * i / 3f, height.toFloat(), p); c.drawLine(0f, height * i / 3f, width.toFloat(), height * i / 3f, p) } }
    focus?.let { p.color = 0xFFFFD60A.toInt(); p.style = Paint.Style.STROKE; c.drawRect(it.x - 70, it.y - 70, it.x + 70, it.y + 70, p); p.style = Paint.Style.FILL }
    hist?.let { h -> val max = h.max().coerceAtLeast(1); p.color = 0x88000000.toInt(); c.drawRect(20f, 20f, 340f, 180f, p); p.color = Color.WHITE
      h.forEachIndexed { i, v -> c.drawRect(20f + i * 5, 180f - 160f * v / max, 24f + i * 5, 180f, p) } }
  }
}
