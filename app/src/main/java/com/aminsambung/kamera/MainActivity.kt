package com.aminsambung.kamera
import android.Manifest
import android.app.AlertDialog
import android.content.*
import android.graphics.ImageDecoder
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.*
import android.media.MediaActionSound
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.view.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.*
import androidx.camera.core.*
import androidx.camera.core.Camera
import androidx.camera.core.resolutionselector.*
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import android.graphics.*
import android.util.Range
import android.animation.ValueAnimator
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import java.io.File
import android.provider.OpenableColumns
import org.json.JSONObject

@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
class MainActivity : ComponentActivity() {
  private val Y = 0xFFFFD60A.toInt(); private val W = -1
  private lateinit var pv: PreviewView; private lateinit var over: Overlay
  private lateinit var top: LinearLayout; private lateinit var zooms: LinearLayout; private lateinit var modes: LinearLayout; private lateinit var pro: LinearLayout
  private lateinit var shutter: View; private lateinit var thumb: ImageView; private lateinit var info: TextView; private lateinit var ev: SeekBar
  private var cam: Camera? = null; private var shot: ImageCapture? = null; private var video: VideoCapture<Recorder>? = null
  private var rec: Recording? = null; private var lastUri: Uri? = null
  private var mode = "FOTO"; private var front = false; private var flash = 0; private var timer = 0; private var counting = false
  private var iso: Int? = null; private var time: Long? = null; private var wb: Int? = null; private var focus: Float? = null; private var aperture: Float? = null
  private val bg = Executors.newSingleThreadExecutor(); private val h = Handler(Looper.getMainLooper()); private val sound = MediaActionSound()
  private val prefs by lazy { getSharedPreferences("s", MODE_PRIVATE) }
  private fun opt(k: String) = prefs.getBoolean(k, k == "suara" || k == "stabil")
  private var ext: ExtensionsManager? = null; private var zoomAnim: ValueAnimator? = null
  private fun ratioNo() = prefs.getInt("ratio", 0)
  private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
    if (has(Manifest.permission.CAMERA)) start() else toast("Izin kamera diperlukan") }
  private fun has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
  private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
  private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
  private fun circle(color: Int, ring: Int = 0) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color); if (ring != 0) setStroke(dp(4), ring) }
  private fun label(s: String, color: Int = W, size: Float = 14f, click: () -> Unit) = TextView(this).apply {
    text = s; setTextColor(color); textSize = size; gravity = Gravity.CENTER; setPadding(dp(12), dp(8), dp(12), dp(8)); setOnClickListener { click() } }
  private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER }
  private fun lp(w: Int = -1, ht: Int = -2, g: Int = 0) = FrameLayout.LayoutParams(w, ht, g)

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    pv = PreviewView(this).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
    pv.previewStreamState.observe(this) { filter() }
    over = Overlay(this); top = row(); zooms = row(); modes = row(); pro = row()
    info = label("", Y) {}
    ev = SeekBar(this).apply { setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
      override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { val c = cam ?: return; if (user) c.cameraControl.setExposureCompensationIndex(p + c.cameraInfo.exposureState.exposureCompensationRange.lower) }
      override fun onStartTrackingTouch(s: SeekBar) {}
      override fun onStopTrackingTouch(s: SeekBar) {} }) }
    shutter = View(this).apply { setOnClickListener { press() } }
    thumb = ImageView(this).apply { background = circle(0xFF333333.toInt()); clipToOutline = true; scaleType = ImageView.ScaleType.CENTER_CROP
      setOnClickListener { lastUri?.let { u -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } } } }
    val flip = label("⟲", W, 28f) { if (idle()) { front = !front; bind() } }.apply { background = circle(0xFF333333.toInt()) }
    val bottom = FrameLayout(this).apply {
      addView(thumb, lp(dp(56), dp(56), Gravity.START or Gravity.CENTER_VERTICAL))
      addView(shutter, lp(dp(78), dp(78), Gravity.CENTER))
      addView(flip, lp(dp(56), dp(56), Gravity.END or Gravity.CENTER_VERTICAL)) }

    // --- PERBAIKAN: buat HorizontalScrollView terpisah & panggil addView satu per satu ---
    val proScroll = HorizontalScrollView(this).apply { addView(pro) }
    val panel = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(dp(24), 0, dp(24), dp(40))
      addView(info)
      addView(ev)
      addView(zooms)
      addView(proScroll)
      addView(modes)
      addView(bottom)
    }
    // -----------------------------------------------------------------------------------

    setContentView(FrameLayout(this).apply {
      addView(pv, lp(-1, -1)); addView(over, lp(-1, -1))
      addView(top.apply { setPadding(0, dp(36), 0, 0) }, lp(g = Gravity.TOP))
      addView(panel, lp(g = Gravity.BOTTOM)) })
    val pinch = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
      override fun onScale(d: ScaleGestureDetector): Boolean { val c = cam ?: return true; val z = c.cameraInfo.zoomState.value ?: return true; c.cameraControl.setZoomRatio(z.zoomRatio * d.scaleFactor); return true } })
    pv.setOnTouchListener { _, e -> pinch.onTouchEvent(e)
      if (e.action == MotionEvent.ACTION_UP && e.eventTime - e.downTime < 250) { over.focusAt(e.x, e.y)
        cam?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(pv.meteringPointFactory.createPoint(e.x, e.y)).build()) }
      true }
    object : OrientationEventListener(this) { override fun onOrientationChanged(o: Int) {
      if (o < 0) return
      val r = when (o) { in 45..134 -> Surface.ROTATION_270; in 135..224 -> Surface.ROTATION_180; in 225..314 -> Surface.ROTATION_90; else -> Surface.ROTATION_0 }
      shot?.targetRotation = r; if (rec == null) video?.targetRotation = r } }.enable()
    ui()
    ask.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
  }

  private fun idle() = rec == null && !counting

  private fun ui() {
    top.removeAllViews()
    top.addView(label("⚡ " + arrayOf("AUTO", "ON", "OFF")[flash]) { flash = (flash + 1) % 3; apply(); ui() })
    top.addView(label("⏱ ${if (timer == 0) "OFF" else "${timer}s"}") { timer = when (timer) { 0 -> 3; 3 -> 10; else -> 0 }; ui() })
    top.addView(label(arrayOf("4:3", "16:9", "FULL")[ratioNo()]) { if (idle()) { prefs.edit().putInt("ratio", (ratioNo() + 1) % 3).apply(); bind() } })
    top.addView(label("▦", if (opt("grid")) Y else W, 18f) { toggle("grid") })
    top.addView(label("⚙", W, 20f) { settings() })
    top.addView(label("✦", if (matrix() != null || lutFile() != null) Y else W, 18f) { styles() })
    if (mode == "FOTO") top.addView(label("LIVE", if (opt("live")) Y else W) { if (idle()) { prefs.edit().putBoolean("live", !opt("live")).apply(); bind() } })
    for (n in 0 until top.childCount) top.getChildAt(n).setPadding(dp(7), dp(8), dp(7), dp(8))
    over.grid = opt("grid")
    modes.removeAllViews()
    for (m in listOf("VIDEO", "FOTO", "PORTRAIT", "MALAM", "PRO")) modes.addView(label(m, if (m == mode) Y else W) { if (idle() && m != mode) { mode = m; iso = null; time = null; wb = null; focus = null; aperture = null; bind() } })
    zooms.removeAllViews()
    for (z in listOf(0.5f, 1f, 2f, 4f, 8f)) zooms.addView(label("${z.toString().removeSuffix(".0")}×", W, 13f) {
      val s = cam?.cameraInfo?.zoomState?.value ?: return@label
      if (z < s.minZoomRatio || z > s.maxZoomRatio) toast("Tidak didukung HP ini") else smoothZoom(z) }.apply { background = circle(0x66000000) },
      LinearLayout.LayoutParams(dp(46), dp(46)).apply { setMargins(dp(4), 0, dp(4), 0) })
    shutter.background = if (rec != null) GradientDrawable().apply { setColor(0xFFFF3B30.toInt()); cornerRadius = dp(16).toFloat() }
      else circle(if (mode == "VIDEO") 0xFFFF3B30.toInt() else W, 0x99FFFFFF.toInt())
    pro.removeAllViews()
    if (mode == "PRO") proControls()
  }

  private fun toggle(k: String) { if (!idle()) return; prefs.edit().putBoolean(k, !opt(k)).apply(); ui() }

  private fun settings() {
    if (!idle()) return
    val keys = arrayOf("grid", "suara", "cermin", "uhd", "stabil", "fps60")
    val names = arrayOf("Garis kisi", "Suara rana", "Cerminkan kamera depan", "Video 4K", "Stabilisasi video", "Video 60 fps")
    val on = BooleanArray(keys.size) { opt(keys[it]) }
    AlertDialog.Builder(this).setTitle("Pengaturan").setMultiChoiceItems(names, on) { _, i, v -> on[i] = v }
      .setPositiveButton("Simpan") { _, _ -> val e = prefs.edit(); keys.forEachIndexed { i, k -> e.putBoolean(k, on[i]) }; e.apply(); bind() }.show()
  }

  private fun <T> pick(title: String, items: List<Pair<String, T?>>, set: (T?) -> Unit) = pro.addView(label(title, Y) {
    AlertDialog.Builder(this).setTitle(title).setItems(items.map { it.first }.toTypedArray()) { _, i -> set(items[i].second); apply() }.show() })

  private fun proControls() {
    val c = cam ?: return
    val i = Camera2CameraInfo.from(c.cameraInfo)
    val manual = i.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.contains(1) == true
    if (manual) {
      val r = i.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
      pick("ISO", listOf<Pair<String, Int?>>("Auto" to null) + listOf(50, 100, 200, 400, 800, 1600, 3200).filter { r?.contains(it) == true }.map { "$it" to it }) { iso = it }
      pick("SHUTTER", listOf<Pair<String, Long?>>("Auto" to null) + listOf(2000, 1000, 500, 250, 125, 60, 30, 15, 8).map { "1/$it" to 1_000_000_000L / it }) { time = it }
      val near = i.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
      if (near > 0) pick("FOKUS", listOf("Auto" to null, "Jauh" to 0f, "Tengah" to near / 3, "Makro" to near)) { focus = it }
    }
    pick("WB", listOf("Auto" to null, "Lampu pijar" to 2, "Neon" to 3, "Siang" to 5, "Mendung" to 6)) { wb = it }
    val ap = i.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.toList().orEmpty()
    if (ap.size > 1) pick("APERTURE", ap.map { "f/$it" to it }) { aperture = it }
    else pro.addView(label("f/${ap.firstOrNull() ?: "-"} (tetap)") {})
  }

  private fun apply() {
    shot?.flashMode = intArrayOf(ImageCapture.FLASH_MODE_AUTO, ImageCapture.FLASH_MODE_ON, ImageCapture.FLASH_MODE_OFF)[flash]
    val c = cam ?: return
    val o = CaptureRequestOptions.Builder()
    if (iso != null || time != null || aperture != null) {
      o.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
      o.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso ?: 100)
      o.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, time ?: 16_666_666L)
      aperture?.let { o.setCaptureRequestOption(CaptureRequest.LENS_APERTURE, it) }
    }
    wb?.let { o.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, it) }
    focus?.let { o.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF); o.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, it) }
    Camera2CameraControl.from(c.cameraControl).setCaptureRequestOptions(o.build())
  }

  private fun start() {
    val f = ProcessCameraProvider.getInstance(this)
    f.addListener({ provider = f.get()
      val x = ExtensionsManager.getInstanceAsync(this, f.get())
      x.addListener({ ext = runCatching { x.get() }.getOrNull(); pv.post { bind() } }, ContextCompat.getMainExecutor(this)) }, ContextCompat.getMainExecutor(this))
  }
  private var provider: ProcessCameraProvider? = null

  private fun bind() {
    val p = provider ?: return ui()
    var sel = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
    val full = ratioNo() == 2
    pv.scaleType = if (full) PreviewView.ScaleType.FILL_CENTER else PreviewView.ScaleType.FIT_CENTER
    val ratio = ResolutionSelector.Builder().setAspectRatioStrategy(if (ratioNo() == 0) AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY else AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY).build()
    val preview = Preview.Builder().setResolutionSelector(ratio).build().also { it.setSurfaceProvider(pv.surfaceProvider) }
    over.hist = null; shot = null; video = null
    try {
      p.unbindAll()
      val group = UseCaseGroup.Builder().addUseCase(preview)
      if (full) pv.viewPort?.let { group.setViewPort(it) }
      if (mode == "VIDEO") {
        val q = if (opt("uhd")) Quality.UHD else Quality.FHD
        val b = VideoCapture.Builder(Recorder.Builder().setQualitySelector(QualitySelector.from(q, FallbackStrategy.higherQualityOrLowerThan(q))).build())
        sel.filter(p.availableCameraInfos).firstOrNull()?.let { ci ->
          if (opt("stabil")) { if (Recorder.getVideoCapabilities(ci).isStabilizationSupported) b.setVideoStabilizationEnabled(true) else toast("Stabilisasi tidak didukung") }
          if (opt("fps60")) { if (ci.supportedFrameRateRanges.contains(Range(60, 60))) b.setTargetFrameRate(Range(60, 60)) else toast("60 fps tidak didukung") }
        }
        video = b.build(); group.addUseCase(video!!)
      } else {
        val em = when (mode) { "PORTRAIT" -> ExtensionMode.BOKEH; "MALAM" -> ExtensionMode.NIGHT; else -> null }
        if (em != null) { val x = ext
          if (x != null && x.isExtensionAvailable(sel, em)) sel = x.getExtensionEnabledCameraSelector(sel, em) else toast("Mode $mode tidak didukung HP ini, memakai foto biasa") }
        shot = ImageCapture.Builder().setResolutionSelector(ratio).build()
        group.addUseCase(shot!!)
        if (mode == "PRO") group.addUseCase(histogram())
        if (mode == "FOTO" && opt("live")) {
          val b = VideoCapture.Builder(Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.HD, FallbackStrategy.higherQualityOrLowerThan(Quality.HD))).build())
          if (opt("cermin")) b.setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY)
          video = b.build(); group.addUseCase(video!!)
        }
      }
      cam = p.bindToLifecycle(this, sel, group.build())
      val es = cam!!.cameraInfo.exposureState
      ev.max = es.exposureCompensationRange.upper - es.exposureCompensationRange.lower
      ev.progress = es.exposureCompensationIndex - es.exposureCompensationRange.lower
      apply()
    } catch (e: Exception) {
      if (mode == "FOTO" && opt("live")) { prefs.edit().putBoolean("live", false).apply(); toast("Live Photo tidak didukung HP ini"); return bind() }
      toast("Kamera gagal: ${e.message}") }
    ui(); filter()
  }

  private fun smoothZoom(to: Float) {
    val from = cam?.cameraInfo?.zoomState?.value?.zoomRatio ?: return
    zoomAnim?.cancel()
    zoomAnim = ValueAnimator.ofFloat(from, to).apply { duration = 700; addUpdateListener { cam?.cameraControl?.setZoomRatio(it.animatedValue as Float) }; start() }
  }

  private fun lutFile() = prefs.getString("lut", null)?.let { File(filesDir, it) }?.takeIf { it.exists() }
  private val importer = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) import(u) }

  private fun import(u: Uri) {
    bg.execute {
      val msg = try {
        val text = contentResolver.openInputStream(u)!!.bufferedReader().use { it.readText() }
        if (text.trim().startsWith("{")) {
          JSONObject(text); prefs.edit().putString("preset", text).apply(); "Preset dipakai"
        } else {
          Lut(text)
          val name = contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "lut.cube"
          val file = name.substringBeforeLast('.') + ".cube"
          File(filesDir, file).writeText(text); prefs.edit().putString("lut", file).apply(); "LUT dipakai"
        }
      } catch (e: Throwable) { "File tidak didukung (pakai LUT 3D .cube atau preset .json)" }
      h.post { toast(msg); ui(); filter() }
    }
  }

  private fun matrix(): ColorMatrix? = prefs.getString("preset", null)?.let { presetMatrix(JSONObject(it)) } ?: when (prefs.getInt("gaya", 0)) {
    1 -> ColorMatrix().apply { setScale(1.1f, 1.02f, 0.9f, 1f) }
    2 -> ColorMatrix().apply { setScale(0.92f, 1f, 1.12f, 1f) }
    3 -> ColorMatrix().apply { setSaturation(1.4f) }
    4 -> ColorMatrix().apply { setSaturation(0f) }
    else -> null }

  private fun presetMatrix(o: JSONObject): ColorMatrix {
    fun v(k: String, d: Double) = o.optDouble(k, d).toFloat()
    val c = v("kontras", 1.0); val t = 128f * (1 - c) + v("kecerahan", 0.0); val w = v("hangat", 0.0)
    return ColorMatrix().apply {
      setSaturation(v("saturasi", 1.0))
      postConcat(ColorMatrix(floatArrayOf(c * (1 + w), 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c * (1 - w), 0f, t, 0f, 0f, 0f, 1f, 0f))) }
  }

  private fun edited(src: ImageDecoder.Source, m: ColorMatrix?, lut: File?): Bitmap {
    val bmp = ImageDecoder.decodeBitmap(src) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; d.isMutableRequired = true }
    if (m != null) Canvas(bmp).drawBitmap(bmp, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(m) })
    if (lut != null) Lut(lut.readText()).apply(bmp)
    return bmp
  }

  private fun filter() {
    val m = if (mode == "VIDEO") null else matrix()
    pv.getChildAt(0)?.setLayerType(View.LAYER_TYPE_HARDWARE, m?.let { Paint().apply { colorFilter = ColorMatrixColorFilter(it) } })
  }

  private fun styles() {
    if (!idle()) return
    val base = listOf("Standar", "Hangat", "Dingin", "Vivid", "Mono")
    val luts = filesDir.list().orEmpty().filter { it.endsWith(".cube") }.sorted()
    val items = base + luts.map { "LUT: $it" } + listOf("Matikan LUT", "＋ Import LUT / preset")
    AlertDialog.Builder(this).setTitle("Gaya foto").setItems(items.toTypedArray()) { _, i ->
      val e = prefs.edit()
      when {
        i < base.size -> e.putInt("gaya", i).remove("preset")
        i < base.size + luts.size -> e.putString("lut", luts[i - base.size])
        i == base.size + luts.size -> e.remove("lut")
        else -> importer.launch(arrayOf("*/*"))
      }
      e.apply(); ui(); filter()
    }.show()
  }

  private fun styled(u: Uri?) {
    val m = matrix(); val lut = lutFile()
    if (u == null || (m == null && lut == null)) return saved(u)
    info.text = "Memproses…"
    bg.execute {
      try {
        val bmp = edited(ImageDecoder.createSource(contentResolver, u), m, lut)
        contentResolver.openOutputStream(u, "wt")?.use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bmp.recycle()
      } catch (e: Throwable) { h.post { toast("Gaya gagal diterapkan") } }
      h.post { info.text = ""; saved(u) }
    }
  }

  private fun histogram() = ImageAnalysis.Builder().build().also { a -> a.setAnalyzer(bg) { img ->
    val b = img.planes[0].buffer; val bins = IntArray(64)
    for (i in 0 until b.remaining() step 16) bins[(b.get(i).toInt() and 255) / 4]++
    img.close(); h.post { if (mode == "PRO") over.hist = bins } } }

  private fun press() {
    if (rec != null) { rec?.stop(); return }
    if (counting) return
    counting = true
    fun tick(n: Int) { if (n > 0) { info.text = "$n"; h.postDelayed({ tick(n - 1) }, 1000) } else { info.text = ""; counting = false; if (mode == "VIDEO") record() else if (mode == "FOTO" && video != null) live() else photo() } }
    tick(timer)
  }

  private fun values(type: String, dir: String) = ContentValues().apply {
    put(MediaStore.MediaColumns.DISPLAY_NAME, "KP_${System.currentTimeMillis()}"); put(MediaStore.MediaColumns.MIME_TYPE, type); put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/KameraPro") }

  private fun photo() {
    val s = shot ?: return
    val out = ImageCapture.OutputFileOptions.Builder(contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values("image/jpeg", "DCIM"))
      .setMetadata(ImageCapture.Metadata().apply { isReversedHorizontal = front && opt("cermin") }).build()
    if (opt("suara")) sound.play(MediaActionSound.SHUTTER_CLICK)
    s.takePicture(out, ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageSavedCallback {
      override fun onImageSaved(r: ImageCapture.OutputFileResults) { styled(r.savedUri) }
      override fun onError(e: ImageCaptureException) { toast("Gagal: ${e.message}") } })
  }

  private fun saved(u: Uri?) { lastUri = u ?: return; runCatching { thumb.setImageBitmap(contentResolver.loadThumbnail(u, android.util.Size(200, 200), null)) } }

  private fun live() {
    val v = video ?: return; val s = shot ?: return
    counting = true
    val jpg = File(cacheDir, "live.jpg"); val mp4 = File(cacheDir, "live.mp4")
    jpg.delete(); mp4.delete()
    var photoDone = false; var videoDone = false
    fun finish() {
      if (!photoDone || !videoDone) return
      counting = false; info.text = ""
      if (!jpg.exists()) return
      val m = matrix()
      bg.execute { val u = runCatching { saveLive(jpg, mp4, m) }.getOrNull(); h.post { if (u == null) toast("Live Photo gagal disimpan") else saved(u) } }
    }
    val pending = v.output.prepareRecording(this, FileOutputOptions.Builder(mp4).build())
    if (has(Manifest.permission.RECORD_AUDIO)) pending.withAudioEnabled()
    info.text = "◉ LIVE"
    val clip = pending.start(ContextCompat.getMainExecutor(this)) { e -> if (e is VideoRecordEvent.Finalize) { videoDone = true; finish() } }
    if (opt("suara")) sound.play(MediaActionSound.SHUTTER_CLICK)
    val out = ImageCapture.OutputFileOptions.Builder(jpg).setMetadata(ImageCapture.Metadata().apply { isReversedHorizontal = front && opt("cermin") }).build()
    s.takePicture(out, ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageSavedCallback {
      override fun onImageSaved(r: ImageCapture.OutputFileResults) { photoDone = true; finish() }
      override fun onError(e: ImageCaptureException) { toast("Gagal: ${e.message}"); photoDone = true; finish() } })
    h.postDelayed({ clip.stop() }, 3000)
  }

  // Format Motion Photo: JPEG + metadata XMP + MP4 di akhir file
  private fun saveLive(jpg: File, mp4: File, m: ColorMatrix?): Uri {
    val lut = lutFile()
    if (m != null || lut != null) {
      val bmp = edited(ImageDecoder.createSource(jpg), m, lut)
      jpg.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
      bmp.recycle()
    }
    val j = jpg.readBytes(); val vid = if (mp4.exists()) mp4.readBytes() else ByteArray(0)
    fun item(mime: String, kind: String, len: Int) = "<rdf:li rdf:parseType=\"Resource\"><Container:Item Item:Mime=\"$mime\" Item:Semantic=\"$kind\" Item:Length=\"$len\" Item:Padding=\"0\"/></rdf:li>"
    val xmp = "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"><rdf:Description rdf:about=\"\" " +
      "xmlns:GCamera=\"http://ns.google.com/photos/1.0/camera/\" xmlns:Container=\"http://ns.google.com/photos/1.0/container/\" xmlns:Item=\"http://ns.google.com/photos/1.0/container/item/\" " +
      "GCamera:MotionPhoto=\"1\" GCamera:MotionPhotoVersion=\"1\" GCamera:MotionPhotoPresentationTimestampUs=\"0\"><Container:Directory><rdf:Seq>" +
      item("image/jpeg", "Primary", 0) + item("video/mp4", "MotionPhoto", vid.size) + "</rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta>"
    val body = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray() + xmp.toByteArray()
    var at = 2
    while (at + 4 < j.size && j[at] == 0xFF.toByte() && (j[at + 1] == 0xE0.toByte() || j[at + 1] == 0xE1.toByte()))
      at += 2 + ((j[at + 2].toInt() and 255) shl 8) + (j[at + 3].toInt() and 255)
    val n = body.size + 2
    val u = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values("image/jpeg", "DCIM").apply {
      put(MediaStore.MediaColumns.DISPLAY_NAME, "KP_${System.currentTimeMillis()}.MP.jpg") })!!
    contentResolver.openOutputStream(u)!!.use { o ->
      o.write(j, 0, at)
      if (vid.isNotEmpty()) { o.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (n shr 8).toByte(), n.toByte())); o.write(body) }
      o.write(j, at, j.size - at); o.write(vid)
    }
    return u
  }

  private fun record() {
    val v = video ?: return
    val out = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI).setContentValues(values("video/mp4", "DCIM")).build()
    val pending = v.output.prepareRecording(this, out)
    if (has(Manifest.permission.RECORD_AUDIO)) pending.withAudioEnabled()
    cam?.cameraControl?.enableTorch(flash == 1)
    rec = pending.start(ContextCompat.getMainExecutor(this)) { e ->
      if (e is VideoRecordEvent.Status) { val s = e.recordingStats.recordedDurationNanos / 1_000_000_000; info.text = "● %02d:%02d".format(s / 60, s % 60) }
      if (e is VideoRecordEvent.Finalize) { rec = null; info.text = ""; cam?.cameraControl?.enableTorch(false)
        if (e.hasError()) toast("Rekaman berakhir dengan error ${e.error}"); saved(e.outputResults.outputUri.takeIf { it != Uri.EMPTY }); ui() } }
    ui()
  }

  override fun onDestroy() { super.onDestroy(); h.removeCallbacksAndMessages(null); bg.shutdown(); sound.release() }
                      }
