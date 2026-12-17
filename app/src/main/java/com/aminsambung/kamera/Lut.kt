package com.aminsambung.kamera
import android.graphics.Bitmap

// LUT 3D format .cube (domain 0..1), interpolasi trilinear
class Lut(text: String) {
  private val n: Int
  private val data: FloatArray
  init {
    var size = 0; val values = ArrayList<Float>()
    for (raw in text.lineSequence()) {
      val p = raw.trim().split(Regex("\\s+"))
      if (p[0] == "LUT_3D_SIZE") size = p[1].toInt()
      else if (p.size == 3 && p[0].toFloatOrNull() != null) p.forEach { values.add(it.toFloat()) }
    }
    require(size in 2..65 && values.size == size * size * size * 3)
    n = size; data = values.toFloatArray()
  }

  fun apply(b: Bitmap) {
    val row = IntArray(b.width); val s = (n - 1) / 255f
    for (y in 0 until b.height) {
      b.getPixels(row, 0, b.width, 0, y, b.width, 1)
      for (x in row.indices) {
        val c = row[x]
        val r = (c shr 16 and 255) * s; val g = (c shr 8 and 255) * s; val bl = (c and 255) * s
        val r0 = r.toInt(); val g0 = g.toInt(); val b0 = bl.toInt()
        var R = 0f; var G = 0f; var B = 0f
        for (k in 0..7) {
          val dr = k and 1; val dg = k shr 1 and 1; val db = k shr 2
          val w = (if (dr == 1) r - r0 else 1 - (r - r0)) * (if (dg == 1) g - g0 else 1 - (g - g0)) * (if (db == 1) bl - b0 else 1 - (bl - b0))
          val i = 3 * (minOf(r0 + dr, n - 1) + n * (minOf(g0 + dg, n - 1) + n * minOf(b0 + db, n - 1)))
          R += w * data[i]; G += w * data[i + 1]; B += w * data[i + 2]
        }
        row[x] = (255 shl 24) or ((R * 255).toInt().coerceIn(0, 255) shl 16) or ((G * 255).toInt().coerceIn(0, 255) shl 8) or (B * 255).toInt().coerceIn(0, 255)
      }
      b.setPixels(row, 0, b.width, 0, y, b.width, 1)
    }
  }
}
