package ru.example.jarvis

import android.content.Context
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlin.random.Random

object Store {
    /** PIN для телефона. Создаётся один раз и хранится на приставке. */
    fun pin(ctx: Context): String {
        val p = ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)
        var v = p.getString("pin", null)
        if (v == null) {
            v = Random.nextInt(1000, 10000).toString()
            p.edit().putString("pin", v).apply()
        }
        return v
    }

    fun localIp(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && it.isSiteLocalAddress }
            ?.hostAddress
    } catch (e: Exception) {
        null
    }
}
