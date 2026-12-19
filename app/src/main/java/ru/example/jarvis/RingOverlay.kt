package ru.example.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.sin

/**
 * Кольцо поверх любого приложения на телевизоре. Показывается, пока телефон слушает,
 * и пульсирует в такт уровню голоса, который шлёт телефон.
 * Картинка берётся из assets/ring.png; если её нет, рисуется простое запасное кольцо.
 */
class RingOverlay(private val svc: JarvisService) {

    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val ui = Handler(Looper.getMainLooper())
    private var view: RingView? = null
    @Volatile private var lastLevelAt = 0L

    private val watchdog = object : Runnable {
        override fun run() {
            if (view == null) return
            if (System.currentTimeMillis() - lastLevelAt > 4000) hide() else ui.postDelayed(this, 1000)
        }
    }

    fun setListening(on: Boolean) {
        ui.post { if (on) show() else hide() }
    }

    fun setLevel(v: Float) {
        lastLevelAt = System.currentTimeMillis()
        ui.post { view?.push(v) }
    }

    private fun loadBitmap(): Bitmap? = try {
        svc.assets.open("ring.png").use { BitmapFactory.decodeStream(it) }
    } catch (e: Exception) {
        null
    }

    private fun show() {
        lastLevelAt = System.currentTimeMillis()
        if (view != null) return
        val size = (260 * svc.resources.displayMetrics.density).toInt()
        val v = RingView(svc, loadBitmap())
        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.BOTTOM or Gravity.END
        lp.x = 24
        lp.y = 24
        try {
            wm.addView(v, lp)
            view = v
            v.start()
            ui.postDelayed(watchdog, 1000)
        } catch (e: Exception) {
            JarvisService.addLog("Не удалось показать кольцо: ${e.message}")
        }
    }

    fun hide() {
        ui.removeCallbacks(watchdog)
        val v = view ?: return
        view = null
        v.stop()
        try {
            wm.removeView(v)
        } catch (e: Exception) {
        }
    }
}

class RingView(ctx: Context, private val bmp: Bitmap?) : View(ctx) {

    private var target = 0f
    private var cur = 0f
    private var running = false
    private val t0 = System.currentTimeMillis()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF4DD8FF.toInt()
        strokeCap = Paint.Cap.ROUND
    }

    private val frame = object : Runnable {
        override fun run() {
            if (!running) return
            target *= 0.88f
            cur += (target - cur) * 0.35f
            invalidate()
            postDelayed(this, 33)
        }
    }

    fun push(v: Float) {
        target = v
    }

    fun start() {
        running = true
        post(frame)
    }

    fun stop() {
        running = false
        removeCallbacks(frame)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2
        val cy = h / 2
        val side = minOf(w, h)
        val idle = 0.02f * sin((System.currentTimeMillis() - t0) / 400.0).toFloat()
        val s = 1f + 0.18f * cur + idle

        // свечение
        val r = side / 2 * 0.95f
        val a = (30 + 140 * cur).toInt().coerceIn(0, 255)
        glow.shader = RadialGradient(
            cx, cy, r,
            intArrayOf(Color.argb(a, 77, 216, 255), Color.TRANSPARENT),
            floatArrayOf(0.5f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, r, glow)

        c.save()
        c.scale(s, s, cx, cy)
        if (bmp != null) {
            val fit = side * 0.85f
            val k = fit / maxOf(bmp.width, bmp.height)
            val dw = bmp.width * k
            val dh = bmp.height * k
            paint.alpha = (190 + 65 * cur).toInt().coerceIn(0, 255)
            c.drawBitmap(bmp, null, RectF(cx - dw / 2, cy - dh / 2, cx + dw / 2, cy + dh / 2), paint)
        } else {
            drawFallback(c, cx, cy, side * 0.4f)
        }
        c.restore()
    }

    private fun drawFallback(c: Canvas, cx: Float, cy: Float, r: Float) {
        val ang = (System.currentTimeMillis() - t0) / 20f
        stroke.strokeWidth = r * 0.05f
        for (i in 0 until 3) {
            val rr = r * (1f - i * 0.22f)
            stroke.alpha = 255 - i * 50
            val dir = if (i % 2 == 0) 1f else -1f
            c.drawArc(RectF(cx - rr, cy - rr, cx + rr, cy + rr), ang * (1 + i) * dir, 250f, false, stroke)
        }
    }
}
