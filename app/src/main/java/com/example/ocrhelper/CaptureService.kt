package com.example.screenocr
import android.content.pm.ServiceInfo
import android.util.DisplayMetrics


import android.app.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.view.*
import android.widget.*
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

class CaptureService : Service() {

    companion object {
        const val MODE_COPY = 1
        const val MODE_ASK = 2
    }

    private lateinit var wm: WindowManager
    private lateinit var bubble: TextView
    private lateinit var menu: LinearLayout
    private var selectionView: SelectionView? = null

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var screenW = 0
    private var screenH = 0

    private val handler = Handler(Looper.getMainLooper())
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val channelId = "capture"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(channelId, "Screen OCR", NotificationManager.IMPORTANCE_LOW))
        val notif = Notification.Builder(this, channelId)
            .setContentTitle("Screen OCR đang chạy")
            .setSmallIcon(android.R.drawable.ic_menu_crop)
            .build()
        startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)

        if (projection == null && intent != null) {
            val resultCode = intent.getIntExtra("resultCode", 0)
            val data: Intent? = intent.getParcelableExtra("data")
            if (data != null) setupProjection(resultCode, data)
        }
        if (bubble.parent == null) showBubble()
        return START_STICKY
    }

    private fun setupProjection(resultCode: Int, data: Intent) {
        val metrics = resources.displayMetrics
        val real = DisplayMetrics()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        wm.defaultDisplay.getRealMetrics(real)
        screenW = real.widthPixels
        screenH = real.heightPixels

        val mpm = getSystemService(MediaProjectionManager::class.java)
        projection = mpm.getMediaProjection(resultCode, data)
        imageReader = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 2)
        virtualDisplay = projection!!.createVirtualDisplay(
            "ScreenOCR", screenW, screenH, real.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface, null, null
        )
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun showBubble() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager

        bubble = TextView(this).apply {
            text = "✂"
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#CC1E88E5"))
            }
            layoutParams = ViewGroup.LayoutParams(dp(56), dp(56))
        }

        val copyBtn = makeMenuButton("Copy") { startSelection(MODE_COPY) }
        val askBtn = makeMenuButton("Hỏi AI") { startSelection(MODE_ASK) }
        menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(copyBtn)
            addView(askBtn)
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(bubble)
            addView(menu)
        }

        bubble.setOnClickListener {
            menu.visibility = if (menu.visibility == View.GONE) View.VISIBLE else View.GONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 0; y = dp(200) }

        dragOnTouch(bubble, container, params)
        wm.addView(container, params)
        bubbleContainer = container
        bubbleParams = params
    }

    private var bubbleContainer: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    private fun makeMenuButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
    }

    private fun dragOnTouch(handle: View, view: View, params: WindowManager.LayoutParams) {
        var startX = 0f; var startY = 0f; var initX = 0; var initY = 0; var moved = false
        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = e.rawX; startY = e.rawY; initX = params.x; initY = params.y; moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - startX).toInt(); val dy = (e.rawY - startY).toInt()
                    if (Math.abs(dx) > 10 || Math.abs(dy) > 10) moved = true
                    params.x = initX + dx; params.y = initY + dy
                    wm.updateViewLayout(view, params)
                }
                MotionEvent.ACTION_UP -> if (!moved) handle.performClick()
            }
            true
        }
    }

    private fun startSelection(mode: Int) {
        menu.visibility = View.GONE
        bubbleContainer?.visibility = View.INVISIBLE

        handler.postDelayed({
            val frame = captureFrame()
            if (frame == null) {
                toast("Chưa lấy được ảnh màn hình, thử lại")
                bubbleContainer?.visibility = View.VISIBLE
                return@postDelayed
            }
            showSelection(frame, mode)
        }, 300)
    }

    private fun showSelection(frame: Bitmap, mode: Int) {
        val sv = SelectionView(this, frame) { rect ->
            wm.removeView(selectionView)
            selectionView = null
            bubbleContainer?.visibility = View.VISIBLE
            if (rect != null) processRegion(frame, rect, mode)
        }
        selectionView = sv
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            0,
            PixelFormat.TRANSLUCENT
        )
        wm.addView(sv, params)
    }

    private fun captureFrame(): Bitmap? {
        val img = imageReader?.acquireLatestImage() ?: return null
        return try {
            val plane = img.planes[0]
            val rowPadding = plane.rowStride - plane.pixelStride * screenW
            val bmp = Bitmap.createBitmap(
                screenW + rowPadding / plane.pixelStride, screenH, Bitmap.Config.ARGB_8888
            )
            bmp.copyPixelsFromBuffer(plane.buffer)
            Bitmap.createBitmap(bmp, 0, 0, screenW, screenH)
        } finally {
            img.close()
        }
    }

    private fun processRegion(frame: Bitmap, rect: Rect, mode: Int) {
        val safe = Rect(
            rect.left.coerceIn(0, screenW - 1), rect.top.coerceIn(0, screenH - 1),
            rect.right.coerceIn(1, screenW), rect.bottom.coerceIn(1, screenH)
        )
        val crop = Bitmap.createBitmap(frame, safe.left, safe.top, safe.width(), safe.height())

        recognizer.process(InputImage.fromBitmap(crop, 0))
            .addOnSuccessListener { result ->
                val text = result.text.trim()
                if (text.isEmpty()) {
                    toast("Không tìm thấy chữ trong vùng đã chọn")
                    return@addOnSuccessListener
                }
                when (mode) {
                    MODE_COPY -> {
                        setClipboard(text)
                        toast("Đã copy văn bản")
                    }
                    MODE_ASK -> askGemini(text)
                }
            }
            .addOnFailureListener { toast("Lỗi nhận diện chữ") }
    }

    private fun askGemini(question: String) {
        toast("Đang hỏi AI...")
        val key = getSharedPreferences("prefs", MODE_PRIVATE).getString("gemini_key", "") ?: ""
        Thread {
            val answer = GeminiClient.ask(key, question)
            if (answer != null) {
                setClipboard(answer)
                toast("Đã có đáp án, nhấn giữ để dán")
            } else {
                toast("Không lấy được đáp án, kiểm tra API key và mạng")
            }
        }.start()
    }

    private fun setClipboard(text: String) {
        handler.post {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("ocr", text))
        }
    }

    private fun toast(msg: String) {
        handler.post { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
    }

    override fun onDestroy() {
        super.onDestroy()
        virtualDisplay?.release()
        imageReader?.close()
        projection?.stop()
        bubbleContainer?.let { wm.removeView(it) }
    }
}
