package ru.example.jarvis

import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager

/**
 * Курсор мыши поверх любого приложения на телевизоре.
 * Телефон шлёт сдвиги, курсор двигается, а нажатие и прокрутка выполняются жестами службы доступности.
 */
class CursorOverlay(private val svc: JarvisService) {

    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val ui = Handler(Looper.getMainLooper())
    private var view: CursorView? = null

    private val dm = svc.resources.displayMetrics
    private val w = dm.widthPixels.toFloat()
    private val h = dm.heightPixels.toFloat()

    private var x = w / 2f
    private var y = h / 2f
    private var reportedFirst = false

    // курсор сам прячется, если им 10 секунд никто не пользуется
    private val idleHide = Runnable { hide() }

    fun move(dx: Float, dy: Float) {
        ui.post {
            x = (x + dx).coerceIn(0f, w - 1f)
            y = (y + dy).coerceIn(0f, h - 1f)
            show()
            view?.setPos(x, y)
            touchIdle()
        }
    }

    fun center() {
        ui.post {
            x = w / 2f
            y = h / 2f
            show()
            view?.setPos(x, y)
            touchIdle()
        }
    }

    fun click() {
        ui.post {
            show()
            view?.flash()
            touchIdle()
            val path = Path().apply { moveTo(x, y) }
            runGesture(path, 60, "нажатие")
        }
    }

    /** dy > 0: прокрутить вниз (палец едет вверх), dy < 0: вверх. */
    fun scroll(dy: Float) {
        ui.post {
            show()
            touchIdle()
            val toY = (y - dy).coerceIn(1f, h - 2f)
            val path = Path().apply {
                moveTo(x, y)
                lineTo(x, toY)
            }
            runGesture(path, 280, "прокрутка")
        }
    }

    private fun runGesture(path: Path, durationMs: Long, what: String) {
        try {
            val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
            val g = GestureDescription.Builder().addStroke(stroke).build()
            val ok = svc.dispatchGesture(g, null, null)
            if (!ok) JarvisService.addLog("Мышь: $what не выполнено (служба не разрешает жесты)")
        } catch (e: Exception) {
            JarvisService.addLog("Мышь: $what: ${e.message}")
        }
    }

    private fun touchIdle() {
        ui.removeCallbacks(idleHide)
        ui.postDelayed(idleHide, 10000)
    }

    private fun show() {
        if (view != null) return
        val v = CursorView(svc, dm.density)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        try {
            wm.addView(v, lp)
            view = v
            v.setPos(x, y)
            if (!reportedFirst) {
                reportedFirst = true
                JarvisService.addLog("Мышь: курсор показан (экран ${w.toInt()}x${h.toInt()})")
            }
        } catch (e: Exception) {
            JarvisService.addLog("Мышь: не удалось показать курсор: ${e.message}")
        }
    }

    fun hide() {
        ui.post {
            ui.removeCallbacks(idleHide)
            val v = view ?: return@post
            view = null
            try {
                wm.removeView(v)
            } catch (e: Exception) {
            }
        }
    }
}

class CursorView(ctx: Context, density: Float) : View(ctx) {

    private var cx = 0f
    private var cy = 0f
    private var flashAt = 0L
    private val s = 1.6f * density

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFFFFFFF.toInt()
    }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF000000.toInt()
        strokeWidth = 1.0f
        strokeJoin = Paint.Join.ROUND
    }
    private val ripple = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF4DD8FF.toInt()
        strokeWidth = 3f * density
    }

    private val arrow = Path().apply {
        moveTo(0f, 0f)
        lineTo(0f, 17f)
        lineTo(4.2f, 13f)
        lineTo(7.4f, 20f)
        lineTo(10f, 19f)
        lineTo(6.9f, 12f)
        lineTo(12f, 12f)
        close()
    }

    fun setPos(x: Float, y: Float) {
        cx = x
        cy = y
        invalidate()
    }

    fun flash() {
        flashAt = System.currentTimeMillis()
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val t = System.currentTimeMillis() - flashAt
        if (flashAt != 0L && t < 260) {
            val k = t / 260f
            ripple.alpha = (255 * (1f - k)).toInt().coerceIn(0, 255)
            c.drawCircle(cx, cy, s * (4f + 12f * k), ripple)
            postInvalidateDelayed(30)
        }
        c.save()
        c.translate(cx, cy)
        c.scale(s, s)
        c.drawPath(arrow, fill)
        c.drawPath(arrow, edge)
        c.restore()
    }
}
