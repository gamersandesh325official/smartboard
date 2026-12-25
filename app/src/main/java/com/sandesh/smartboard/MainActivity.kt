package com.sandesh.smartboard

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream

class BoardView(context: Context) : View(context) {

    var page: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }

    private val history = ArrayDeque<Bitmap>()

    var erasing = false
        set(v) {
            field = v
            paint.color = if (v) Color.WHITE else penColor
        }

    var penColor = Color.parseColor("#3FD8FF")
        set(v) {
            field = v
            if (!erasing) paint.color = v
        }

    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = penColor
        strokeWidth = 8f
    }

    private var lastX = 0f
    private var lastY = 0f

    private fun ensurePage() {
        if (page == null && width > 0 && height > 0) {
            val p = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            Canvas(p).drawColor(Color.WHITE)
            page = p
        }
    }

    fun snapshot() {
        val p = page ?: return
        history.addLast(p.copy(Bitmap.Config.ARGB_8888, true))
        while (history.size > 15) history.removeFirst()
    }

    fun undo(): Boolean {
        if (history.isEmpty()) return false
        page = history.removeLast()
        return true
    }

    fun clearPage() {
        snapshot()
        val p = page ?: return
        Canvas(p).drawColor(Color.WHITE)
        invalidate()
    }

    fun placeImage(bmp: Bitmap) {
        snapshot()
        ensurePage()
        val p = page ?: return
        val c = Canvas(p)
        val scale = minOf(p.width.toFloat() / bmp.width, p.height.toFloat() / bmp.height)
        val w = (bmp.width * scale).toInt()
        val h = (bmp.height * scale).toInt()
        val dst = Rect((p.width - w) / 2, (p.height - h) / 2, (p.width + w) / 2, (p.height + h) / 2)
        c.drawBitmap(bmp, null, dst, null)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (page == null) {
            ensurePage()
        } else if (page!!.width != w || page!!.height != h) {
            val newPage = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(newPage)
            c.drawColor(Color.WHITE)
            c.drawBitmap(page!!, null, Rect(0, 0, w, h), null)
            page = newPage
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val p = page ?: return
        canvas.drawBitmap(p, null, Rect(0, 0, width, height), null)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        ensurePage()
        val p = page ?: return true
        val c = Canvas(p)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                snapshot()
                lastX = event.x
                lastY = event.y
                c.drawPoint(lastX, lastY, paint)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                c.drawLine(lastX, lastY, event.x, event.y, paint)
                lastX = event.x
                lastY = event.y
                invalidate()
            }
        }
        return true
    }
}

class MainActivity : Activity() {

    private lateinit var board: BoardView
    private lateinit var slideLabel: TextView
    private lateinit var eraserBtn: TextView
    private lateinit var brushLabel: TextView
    private val pages = ArrayList<Bitmap?>()
    private var current = 0
    private var brushSize = 8f

    private val bgColor = Color.parseColor("#101418")
    private val panel = Color.parseColor("#1C232B")
    private val accent = Color.parseColor("#3FD8FF")
    private val textMain = Color.parseColor("#E8F2FA")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(bgColor)

        // header
        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(14), dp(12), dp(14), dp(8))

        val title = TextView(this)
        title.text = "SMART BOARD"
        title.setTextColor(accent)
        title.textSize = 17f
        title.letterSpacing = 0.18f
        title.setTypeface(null, Typeface.BOLD)
        title.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        header.addView(title)

        header.addView(smallBtn("Import") { pickImage() })
        header.addView(smallBtn("Save") { exportPage() })
        root.addView(header)

        // slide bar
        val slidesBar = LinearLayout(this)
        slidesBar.orientation = LinearLayout.HORIZONTAL
        slidesBar.gravity = Gravity.CENTER_VERTICAL
        slidesBar.setPadding(dp(14), dp(2), dp(14), dp(6))

        slidesBar.addView(smallBtn("‹") { prevSlide() })

        slideLabel = TextView(this)
        slideLabel.text = "1 / 1"
        slideLabel.setTextColor(textMain)
        slideLabel.textSize = 14f
        slideLabel.gravity = Gravity.CENTER
        slideLabel.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        slidesBar.addView(slideLabel)

        slidesBar.addView(smallBtn("›") { nextSlide() })
        slidesBar.addView(smallBtn("＋") { addSlide() })
        slidesBar.addView(smallBtn("🗑") { deleteSlide() })
        root.addView(slidesBar)

        // board
        board = BoardView(this)
        board.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        root.addView(board)

        // colors
        val colorsRow = LinearLayout(this)
        colorsRow.orientation = LinearLayout.HORIZONTAL
        colorsRow.gravity = Gravity.CENTER
        colorsRow.setPadding(0, dp(8), 0, dp(4))
        val colors = intArrayOf(
            Color.parseColor("#3FD8FF"),
            Color.WHITE,
            Color.parseColor("#FF5A6E"),
            Color.parseColor("#FFD84D"),
            Color.parseColor("#4CE07C"),
            Color.BLACK
        )
        for (c in colors) {
            val dot = TextView(this)
            dot.background = circle(c)
            dot.layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply {
                marginStart = dp(6)
                marginEnd = dp(6)
            }
            dot.setOnClickListener {
                board.erasing = false
                board.penColor = c
                eraserBtn.setTextColor(textMain)
                eraserBtn.background = rounded(panel, dp(14).toFloat(), 0, 0)
            }
            colorsRow.addView(dot)
        }
        root.addView(colorsRow)

        // tools
        val tools = LinearLayout(this)
        tools.orientation = LinearLayout.HORIZONTAL
        tools.gravity = Gravity.CENTER_VERTICAL
        tools.setPadding(dp(14), dp(6), dp(14), dp(16))

        tools.addView(smallBtn("−") { changeBrush(-4f) })
        brushLabel = TextView(this)
        brushLabel.text = "8"
        brushLabel.setTextColor(textMain)
        brushLabel.textSize = 14f
        brushLabel.gravity = Gravity.CENTER
        brushLabel.layoutParams = LinearLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.WRAP_CONTENT)
        tools.addView(brushLabel)
        tools.addView(smallBtn("＋") { changeBrush(4f) })

        eraserBtn = smallBtn("Eraser") {
            board.erasing = true
            eraserBtn.setTextColor(accent)
        }
        tools.addView(eraserBtn)

        tools.addView(smallBtn("Undo") {
            if (!board.undo()) toast("Nothing to undo")
        })
        tools.addView(smallBtn("Clear") { board.clearPage() })
        root.addView(tools)

        setContentView(root)

        board.post {
            ensureFirstPage()
            updateSlideLabel()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Float, strokeColor: Int, strokeWidth: Int): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.RECTANGLE
        g.cornerRadius = radius
        g.setColor(color)
        if (strokeWidth > 0) g.setStroke(strokeWidth, strokeColor)
        return g
    }

    private fun circle(color: Int): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(color)
        g.setStroke(dp(2), Color.parseColor("#66FFFFFF"))
        return g
    }

    private fun smallBtn(text: String, onClick: () -> Unit): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.setTextColor(textMain)
        tv.textSize = 14f
        tv.gravity = Gravity.CENTER
        tv.setPadding(dp(12), dp(8), dp(12), dp(8))
        tv.background = rounded(panel, dp(14).toFloat(), 0, 0)
        tv.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(4)
            marginEnd = dp(4)
        }
        tv.setOnClickListener { onClick() }
        return tv
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun newBlank(): Bitmap {
        val w = if (board.width > 0) board.width else resources.displayMetrics.widthPixels
        val h = if (board.height > 0) board.height else resources.displayMetrics.heightPixels
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(b).drawColor(Color.WHITE)
        return b
    }

    private fun ensureFirstPage() {
        if (pages.isEmpty()) {
            pages.add(newBlank())
            current = 0
            board.page = pages[0]
        }
    }

    private fun saveCurrent() {
        if (pages.isNotEmpty() && current in pages.indices) {
            pages[current] = board.page
        }
    }

    private fun updateSlideLabel() {
        slideLabel.text = "${current + 1} / ${pages.size}"
    }

    private fun prevSlide() {
        saveCurrent()
        if (current > 0) {
            current--
            board.page = pages[current]
            updateSlideLabel()
        }
    }

    private fun nextSlide() {
        saveCurrent()
        if (current < pages.size - 1) {
            current++
            board.page = pages[current]
            updateSlideLabel()
        }
    }

    private fun addSlide() {
        saveCurrent()
        pages.add(newBlank())
        current = pages.size - 1
        board.page = pages[current]
        updateSlideLabel()
    }

    private fun deleteSlide() {
        if (pages.size <= 1) {
            board.clearPage()
            return
        }
        pages.removeAt(current)
        if (current >= pages.size) current = pages.size - 1
        board.page = pages[current]
        updateSlideLabel()
    }

    private fun changeBrush(delta: Float) {
        brushSize = (brushSize + delta).coerceIn(2f, 60f)
        board.paint.strokeWidth = brushSize
        brushLabel.text = brushSize.toInt().toString()
    }

    private fun pickImage() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        try {
            startActivityForResult(intent, 100)
        } catch (e: Exception) {
            toast("No file picker found")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 100 && resultCode == RESULT_OK && data?.data != null) {
            val uri: Uri = data.data!!
            try {
                val bmp = contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it)
                }
                if (bmp != null) {
                    board.placeImage(bmp)
                } else {
                    toast("Could not read image")
                }
            } catch (e: Exception) {
                toast("Could not read image")
            }
        }
    }

    private fun exportPage() {
        saveCurrent()
        val bmp = board.page ?: return
        try {
            val name = "SmartBoard_" + System.currentTimeMillis() + ".png"
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues()
                values.put(MediaStore.Images.Media.DISPLAY_NAME, name)
                values.put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SmartBoard")
                val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                contentResolver.openOutputStream(uri!!)?.use {
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "SmartBoard")
                dir.mkdirs()
                val f = File(dir, name)
                FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            toast("Saved to Pictures/SmartBoard")
        } catch (e: Exception) {
            toast("Save failed: " + (e.message ?: "unknown"))
        }
    }
}
