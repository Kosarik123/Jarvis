package ru.example.jarvis

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Экран на приставке: адрес для телефона, PIN, состояние службы и журнал. */
class MainActivity : Activity() {

    private lateinit var addr: TextView
    private lateinit var state: TextView
    private lateinit var log: TextView
    private val ui = Handler(Looper.getMainLooper())

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 1500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pad = (32 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        fun text(size: Float, bold: Boolean = false) = TextView(this).apply {
            setTextColor(0xFFFFFFFF.toInt())
            textSize = size
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

        root.addView(text(28f, true).apply { setText("Джарвис") })
        root.addView(text(16f).apply {
            setText("Управляйте приставкой голосом с телефона.\n\nОткройте на телефоне (он в той же Wi-Fi сети). Адрес https нужен для гироскопа мыши и микрофона: браузер один раз предупредит о сертификате, согласитесь.")
        })
        addr = text(30f, true).apply { setTextColor(0xFF21D07A.toInt()) }
        root.addView(addr)
        state = text(16f).apply { setPadding(0, pad / 2, 0, pad / 2) }
        root.addView(state)
        root.addView(text(16f, true).apply { setText("Журнал:") })
        log = text(14f)
        root.addView(log)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(0xFF101418.toInt())
            addView(root, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        ui.post(tick)
    }

    override fun onPause() {
        ui.removeCallbacks(tick)
        super.onPause()
    }

    private fun refresh() {
        val ip = Store.localIp()
        val pin = Store.pin(this)
        addr.text = if (ip != null) "http://$ip:${JarvisService.PORT}\nhttps://$ip:${JarvisService.PORT_TLS}\nPIN: $pin" else "Нет сети Wi-Fi\nPIN: $pin"

        val on = JarvisService.instance != null
        state.text = if (on) {
            "Служба: ВКЛЮЧЕНА. Всё готово."
        } else {
            "Служба: НЕ ВКЛЮЧЕНА.\nВключите её скриптом setup_jarvis.bat с компьютера " +
                    "или командами:\n" +
                    "adb shell settings put secure enabled_accessibility_services " +
                    "ru.example.jarvis/ru.example.jarvis.JarvisService\n" +
                    "adb shell settings put secure accessibility_enabled 1"
        }
        log.text = JarvisService.logText().ifEmpty { "(пусто)" }
    }
}
