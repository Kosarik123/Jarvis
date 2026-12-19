package ru.example.jarvis

import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** Крошечный HTTP-сервер без внешних библиотек. Понимает только GET. */
class MiniServer(
    private val port: Int,
    private val socketFactory: (() -> ServerSocket)? = null,
    private val handler: (String, Map<String, String>) -> Resp
) {
    class Resp(val code: Int, val type: String, val body: ByteArray)

    @Volatile private var running = false
    private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    fun start() {
        if (running) return
        running = true
        thread(name = "jarvis-http", isDaemon = true) {
            try {
                val s = socketFactory?.invoke() ?: ServerSocket()
                s.reuseAddress = true
                s.bind(InetSocketAddress(port))
                server = s
                while (running) {
                    val c = s.accept()
                    pool.execute { serve(c) }
                }
            } catch (e: Exception) {
                if (running) JarvisService.addLog("Сервер остановлен: ${e.message}")
            }
        }
    }

    fun stop() {
        running = false
        try { server?.close() } catch (e: Exception) { }
    }

    private fun serve(sock: Socket) {
        try {
            sock.soTimeout = 30000
            try { sock.tcpNoDelay = true } catch (e: Exception) { }
            val input = sock.getInputStream().bufferedReader(Charsets.UTF_8)
            val out = sock.getOutputStream()
            // Соединение остаётся открытым для следующих запросов: так мышь не заводит новое
            // защищённое соединение на каждое движение.
            while (running) {
                val first = input.readLine() ?: break
                var keep = true
                while (true) {
                    val l = input.readLine() ?: return
                    if (l.isEmpty()) break
                    if (l.startsWith("Connection:", ignoreCase = true) && l.contains("close", ignoreCase = true)) {
                        keep = false
                    }
                }
                val parts = first.split(" ")
                if (parts.size < 2) break
                val target = parts[1]
                val qi = target.indexOf('?')
                val path = if (qi >= 0) target.substring(0, qi) else target
                val params = HashMap<String, String>()
                if (qi >= 0) {
                    for (kv in target.substring(qi + 1).split("&")) {
                        val i = kv.indexOf('=')
                        if (i > 0) {
                            params[URLDecoder.decode(kv.substring(0, i), "UTF-8")] =
                                URLDecoder.decode(kv.substring(i + 1), "UTF-8")
                        }
                    }
                }
                val r = try {
                    handler(path, params)
                } catch (e: Exception) {
                    Resp(500, "text/plain", ("Ошибка: " + e.message).toByteArray(Charsets.UTF_8))
                }
                val reason = when (r.code) {
                    200 -> "OK"
                    403 -> "Forbidden"
                    404 -> "Not Found"
                    else -> "Error"
                }
                val head = "HTTP/1.1 ${r.code} $reason\r\n" +
                        "Content-Type: ${r.type}; charset=utf-8\r\n" +
                        "Content-Length: ${r.body.size}\r\n" +
                        "Cache-Control: no-store\r\n" +
                        "Connection: ${if (keep) "keep-alive" else "close"}\r\n\r\n"
                out.write(head.toByteArray(Charsets.UTF_8))
                out.write(r.body)
                out.flush()
                if (!keep) break
            }
        } catch (e: Exception) {
            // клиент отключился или не принял сертификат, это нормально
        } finally {
            try { sock.close() } catch (e: Exception) { }
        }
    }
}
