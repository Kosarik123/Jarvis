package ru.example.jarvis

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import java.net.ServerSocket
import java.security.KeyStore
import java.text.SimpleDateFormat
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import java.util.Date
import java.util.Locale

/**
 * Служба доступности. Живёт постоянно, пока включена: держит HTTP-сервер для телефона,
 * умеет нажимать кнопки пульта и запускать приложения.
 */
class JarvisService : AccessibilityService() {

    companion object {
        const val PORT = 8765
        const val PORT_TLS = 8766

        @Volatile var instance: JarvisService? = null

        private val logLines = ArrayList<String>()

        fun addLog(s: String) {
            synchronized(logLines) {
                val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
                logLines.add(0, "$time  $s")
                while (logLines.size > 12) logLines.removeAt(logLines.size - 1)
            }
        }

        fun logText(): String = synchronized(logLines) { logLines.joinToString("\n") }
    }

    private var server: MiniServer? = null
    private var serverTls: MiniServer? = null
    private var cursor: CursorOverlay? = null
    private var overlay: RingOverlay? = null
    private var speaker: Speaker? = null
    private val ui = Handler(Looper.getMainLooper())
    private val brain by lazy { Brain(this) }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Store.pin(this)
        overlay = RingOverlay(this)
        speaker?.shutdown()
        speaker = Speaker(this)
        cursor?.hide()
        cursor = CursorOverlay(this)
        server?.stop()
        server = MiniServer(PORT) { path, params -> route(path, params) }.also { it.start() }
        serverTls?.stop()
        serverTls = null
        val tls = tlsFactory()
        if (tls != null) {
            serverTls = MiniServer(PORT_TLS, tls) { path, params -> route(path, params) }.also { it.start() }
            addLog("Служба запущена, порты $PORT и https $PORT_TLS")
        } else {
            addLog("Служба запущена, порт $PORT (https недоступен)")
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        server?.stop()
        server = null
        serverTls?.stop()
        serverTls = null
        cursor?.hide()
        cursor = null
        ui.post { overlay?.hide() }
        speaker?.shutdown()
        speaker = null
        instance = null
        addLog("Служба остановлена")
        return super.onUnbind(intent)
    }

    private fun route(path: String, p: Map<String, String>): MiniServer.Resp {
        if (path == "/" || path == "/index.html") {
            val bytes = assets.open("index.html").use { it.readBytes() }
            return MiniServer.Resp(200, "text/html", bytes)
        }
        if (path == "/ring.png") {
            return try {
                MiniServer.Resp(200, "image/png", assets.open("ring.png").use { it.readBytes() })
            } catch (e: Exception) {
                MiniServer.Resp(404, "text/plain", "no ring".toByteArray())
            }
        }
        if (path.startsWith("/api/")) {
            if (p["pin"] != Store.pin(this)) {
                return json(403, """{"ok":false,"error":"pin"}""")
            }
            return when (path) {
                "/api/say" -> {
                    val text = p["text"].orEmpty()
                    addLog("Команда: $text")
                    val reply = brain.execute(text)
                    addLog("Ответ: $reply")
                    if (p["tv"] == "1") speaker?.say(reply)
                    json(200, """{"ok":true,"reply":${q(reply)}}""")
                }
                "/api/listen" -> {
                    overlay?.setListening(p["on"] == "1")
                    json(200, """{"ok":true}""")
                }
                "/api/level" -> {
                    val v = (p["v"]?.toFloatOrNull() ?: 0f).coerceIn(0f, 1f)
                    overlay?.setLevel(v)
                    json(200, """{"ok":true}""")
                }
                "/api/mouse" -> {
                    val dx = p["dx"]?.toFloatOrNull() ?: 0f
                    val dy = p["dy"]?.toFloatOrNull() ?: 0f
                    cursor?.move(dx.coerceIn(-400f, 400f), dy.coerceIn(-400f, 400f))
                    json(200, """{"ok":true}""")
                }
                "/api/click" -> {
                    cursor?.click()
                    json(200, """{"ok":true}""")
                }
                "/api/scroll" -> {
                    val dy = (p["dy"]?.toFloatOrNull() ?: 0f).coerceIn(-1000f, 1000f)
                    cursor?.scroll(dy)
                    json(200, """{"ok":true}""")
                }
                "/api/center" -> {
                    cursor?.center()
                    json(200, """{"ok":true}""")
                }
                "/api/cursor" -> {
                    if (p["on"] == "0") cursor?.hide() else cursor?.center()
                    json(200, """{"ok":true}""")
                }
                "/api/status" -> json(200, """{"ok":true,"reply":${q(brain.statusLine())}}""")
                "/api/apps" -> {
                    val list = brain.appLabels().joinToString(",") { q(it) }
                    json(200, """{"ok":true,"apps":[$list]}""")
                }
                else -> json(404, """{"ok":false,"error":"not found"}""")
            }
        }
        return MiniServer.Resp(404, "text/plain", "404".toByteArray())
    }

    /** Защищённый порт нужен, чтобы телефон отдавал страницам датчики и микрофон. Сертификат самоподписанный. */
    private fun tlsFactory(): (() -> ServerSocket)? {
        return try {
            val pass = "jarvis".toCharArray()
            val ks = KeyStore.getInstance("PKCS12")
            assets.open("jarvis.p12").use { ks.load(it, pass) }
            val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            kmf.init(ks, pass)
            val ctx = SSLContext.getInstance("TLS")
            ctx.init(kmf.keyManagers, null, null)
            val f = ctx.serverSocketFactory
            val make: () -> ServerSocket = { f.createServerSocket() }
            make
        } catch (e: Exception) {
            addLog("https не включился: ${e.message}")
            null
        }
    }

    private fun json(code: Int, body: String) =
        MiniServer.Resp(code, "application/json", body.toByteArray(Charsets.UTF_8))

    private fun q(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) {
            when {
                c == '"' -> sb.append("\\\"")
                c == '\\' -> sb.append("\\\\")
                c == '\n' -> sb.append("\\n")
                c < ' ' -> sb.append(' ')
                else -> sb.append(c)
            }
        }
        return sb.append('"').toString()
    }
}
