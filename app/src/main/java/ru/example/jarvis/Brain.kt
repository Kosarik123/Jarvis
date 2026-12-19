package ru.example.jarvis

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.StatFs
import java.util.Locale

/** Разбор команд и выполнение действий. */
class Brain(private val ctx: JarvisService) {

    data class App(val pkg: String, val label: String)

    private val main = Handler(Looper.getMainLooper())

    // ---------- слова ----------

    private val launchWords = listOf("запусти", "запустить", "открой", "открыть", "включи", "включить")
    private val closeWords = listOf("закрой", "закрыть", "выключи", "останови")

    private val navMap = mapOf(
        "вверх" to "up", "выше" to "up", "наверх" to "up",
        "вниз" to "down", "ниже" to "down",
        "влево" to "left", "налево" to "left", "левее" to "left",
        "вправо" to "right", "направо" to "right", "правее" to "right",
        "ок" to "ok", "окей" to "ok", "ok" to "ok", "выбери" to "ok", "подтверди" to "ok", "ввод" to "ok",
        "назад" to "back",
        "домой" to "home", "главный" to "home", "главная" to "home"
    )
    private val navRu = mapOf(
        "up" to "вверх", "down" to "вниз", "left" to "влево", "right" to "вправо",
        "ok" to "ОК", "back" to "назад", "home" to "домой"
    )
    private val filler = setOf("раз", "раза", "и", "потом", "затем", "на", "нажми", "нажать", "экран")
    private val numbers = mapOf(
        "один" to 1, "одну" to 1, "два" to 2, "две" to 2, "три" to 3, "четыре" to 4, "пять" to 5,
        "шесть" to 6, "семь" to 7, "восемь" to 8, "девять" to 9, "десять" to 10
    )

    /** Прозвища приложений -> часть имени пакета. */
    private val aliases = mapOf(
        "ютуб" to "smarttube", "ютьюб" to "smarttube", "ютюб" to "smarttube",
        "youtube" to "smarttube", "смарттюб" to "smarttube", "смарт тюб" to "smarttube",
        "игры" to "limelight", "мунлайт" to "limelight", "moonlight" to "limelight",
        "файлы" to "filemanager", "файловый менеджер" to "filemanager", "проводник" to "filemanager",
        "браузер" to "starbrowser", "интернет" to "starbrowser",
        "очистка" to "starcleaner", "очиститель" to "starcleaner", "клинер" to "starcleaner",
        "настройки" to "sberdevices.settings",
        "первый канал" to "tv1", "1 канал" to "tv1", "первый" to "tv1",
        "нетфликс" to "netfix", "нетфикс" to "netfix", "netflix" to "netfix",
        "родительский контроль" to "parentcontrol",
        "магазин" to "starmarket", "маркет" to "starmarket",
        "профиль" to "starprofile",
        "тв хоум" to "tvhome",
        "детская комната" to "kidsroom", "дети" to "kidsroom",
        "бета" to "openbeta"
    )

    // ---------- главный вход ----------

    fun execute(raw: String): String {
        val t = raw.lowercase(Locale("ru")).replace("ё", "е")
            .replace("джарвис", " ")
            .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (t.isEmpty()) return "Я вас не услышал"

        tryNavigation(t.split(" "))?.let { return it }

        return when {
            t.contains("что ты умеешь") || t.startsWith("помощь") -> help()
            t.contains("режим кино") -> cinema()
            t.contains("спокойной ночи") -> goodNight()
            t.contains("освободи память") || t.contains("очисти память") || t.contains("очистка памяти") -> freeMemory()
            t.contains("как дела") || t.contains("как ты") || t.contains("как жизнь") ||
                    t.contains("как самочувствие") || t == "статус" -> statusLine()
            t.contains("сколько памяти") || t.contains("сколько места") || t == "память" -> memLine()
            t.contains("что установлено") || t.contains("список приложений") -> listApps()
            startsWithAny(t, launchWords) -> launch(cleanName(afterFirst(t)))
            startsWithAny(t, closeWords) -> close(cleanName(afterFirst(t)))
            else -> "Не понял команду. Скажите «помощь», чтобы узнать, что я умею."
        }
    }

    private fun startsWithAny(t: String, words: List<String>) =
        words.any { t == it || t.startsWith("$it ") }

    private fun afterFirst(t: String) = t.substringAfter(' ', "")

    private fun cleanName(s: String) = s.trim()
        .removePrefix("приложение ").removePrefix("программу ").removePrefix("программа ").trim()

    // ---------- кнопки пульта ----------

    private fun tryNavigation(tokens: List<String>): String? {
        val seq = ArrayList<Pair<String, Int>>()
        var pending: Int? = null
        for (tk in tokens) {
            val key = navMap[tk]
            val num = numbers[tk] ?: tk.toIntOrNull()
            when {
                key != null -> {
                    seq.add(key to (pending ?: 1))
                    pending = null
                }
                num != null -> {
                    if (seq.isEmpty()) {
                        pending = num.coerceIn(1, 10)
                    } else {
                        val last = seq.removeAt(seq.size - 1)
                        seq.add(last.first to num.coerceIn(1, 10))
                    }
                }
                tk in filler -> {}
                else -> return null
            }
        }
        if (seq.isEmpty()) return null

        var total = 0
        var delay = 0L
        for ((k, c) in seq) {
            repeat(c) {
                if (total >= 15) return@repeat
                total++
                val d = delay
                main.postDelayed({ press(k) }, d)
                delay += 350
            }
        }
        val text = seq.joinToString(", ") { (k, c) -> navRu[k] + if (c > 1) " ×$c" else "" }
        return "Нажимаю: $text"
    }

    private fun press(k: String) {
        val action = when (k) {
            "back" -> AccessibilityService.GLOBAL_ACTION_BACK
            "home" -> AccessibilityService.GLOBAL_ACTION_HOME
            else -> if (Build.VERSION.SDK_INT >= 33) {
                when (k) {
                    "up" -> AccessibilityService.GLOBAL_ACTION_DPAD_UP
                    "down" -> AccessibilityService.GLOBAL_ACTION_DPAD_DOWN
                    "left" -> AccessibilityService.GLOBAL_ACTION_DPAD_LEFT
                    "right" -> AccessibilityService.GLOBAL_ACTION_DPAD_RIGHT
                    else -> AccessibilityService.GLOBAL_ACTION_DPAD_CENTER
                }
            } else {
                -1
            }
        }
        if (action == -1) {
            JarvisService.addLog("Кнопки-стрелки не поддерживаются на этой версии Android")
            return
        }
        if (!ctx.performGlobalAction(action)) {
            JarvisService.addLog("Система не выполнила кнопку: $k")
        }
    }

    // ---------- приложения ----------

    private fun homePackages(): Set<String> {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return ctx.packageManager.queryIntentActivities(home, 0)
            .map { it.activityInfo.packageName }.toSet() + ctx.packageName
    }

    private fun installedApps(): List<App> {
        val pm = ctx.packageManager
        val seen = HashSet<String>()
        val out = ArrayList<App>()
        val intents = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        )
        for (i in intents) {
            for (ri in pm.queryIntentActivities(i, 0)) {
                val pkg = ri.activityInfo.packageName
                if (pkg == ctx.packageName || !seen.add(pkg)) continue
                out.add(App(pkg, ri.loadLabel(pm).toString()))
            }
        }
        return out
    }

    fun appLabels(): List<String> = installedApps().map { it.label }.distinct().sorted()

    private val tr = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ё' to "e",
        'ж' to "zh", 'з' to "z", 'и' to "i", 'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m",
        'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u",
        'ф' to "f", 'х' to "h", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'щ' to "sch",
        'ъ' to "", 'ы' to "y", 'ь' to "", 'э' to "e", 'ю' to "yu", 'я' to "ya"
    )

    private fun norm(s: String): String {
        val sb = StringBuilder()
        for (c in s.lowercase(Locale("ru"))) sb.append(tr[c] ?: c.toString())
        return sb.toString().filter { it.isLetterOrDigit() }
    }

    private fun lev(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return dp[b.length]
    }

    private fun findApp(query: String): App? {
        val q = norm(query)
        if (q.length < 2) return null
        val apps = installedApps()

        // 1. прозвище -> пакет
        val aliasNorm = aliases.mapKeys { norm(it.key) }
        val keyword = aliasNorm[q]
        if (keyword != null) {
            apps.firstOrNull { it.pkg.contains(keyword) }?.let { return it }
        }

        // 2. по названию, с допуском на опечатки и русское произношение
        var best: App? = null
        var bestScore = Int.MAX_VALUE
        for (a in apps) {
            val l = norm(a.label)
            if (l.isEmpty()) continue
            val score = when {
                l == q -> 0
                l.contains(q) || (l.length >= 3 && q.contains(l)) -> 1
                else -> {
                    val d = lev(l, q)
                    if (d <= maxOf(2, maxOf(l.length, q.length) * 4 / 10)) 2 + d else Int.MAX_VALUE
                }
            }
            if (score < bestScore) {
                bestScore = score
                best = a
            }
        }
        return best
    }

    private fun launchApp(a: App): Boolean {
        val pm = ctx.packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(a.pkg)
            ?: pm.getLaunchIntentForPackage(a.pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        main.post {
            try {
                ctx.startActivity(intent)
            } catch (e: Exception) {
                JarvisService.addLog("Не удалось запустить ${a.label}: ${e.message}")
            }
        }
        return true
    }

    private fun launch(name: String): String {
        if (name.isBlank()) return "Что запустить?"
        val a = findApp(name) ?: return "Не нашёл приложение «$name». Скажите «что установлено»."
        return if (launchApp(a)) "Запускаю ${a.label}" else "Не могу запустить ${a.label}"
    }

    private fun killAll(): Int {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val skip = homePackages()
        val list = installedApps().filter { it.pkg !in skip }
        list.forEach { am.killBackgroundProcesses(it.pkg) }
        return list.size
    }

    private fun close(name: String): String {
        if (name == "все" || name == "всех" || name == "всё" || name == "все приложения") {
            return "Закрыл фоновые приложения: ${killAll()}"
        }
        if (name.isBlank()) return "Что закрыть?"
        val a = findApp(name) ?: return "Не нашёл приложение «$name»."
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        am.killBackgroundProcesses(a.pkg)
        return "Закрыл ${a.label}"
    }

    private fun listApps(): String {
        val l = appLabels()
        return if (l.isEmpty()) "Приложений не нашёл" else "Установлено: " + l.joinToString(", ")
    }

    // ---------- сценарии ----------

    private fun cinema(): String {
        val n = killAll()
        val tube = findApp("ютуб")
        return if (tube != null && launchApp(tube)) {
            "Режим кино: закрыл фоновые ($n), запускаю ${tube.label}"
        } else {
            "Режим кино: закрыл фоновые ($n), видеоприложение не нашёл"
        }
    }

    private fun goodNight(): String {
        val n = killAll()
        main.post { ctx.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }
        return "Спокойной ночи! Закрыл фоновые приложения: $n"
    }

    private fun freeMemory(): String {
        val n = killAll()
        val cleaner = findApp("очистка")
        if (cleaner != null) launchApp(cleaner)
        return "Освобождаю память: закрыл фоновые ($n)." + if (cleaner != null) " Открываю очистку." else ""
    }

    private fun help(): String =
        "Я умею: «запусти ютуб», «закрой ютуб», «закрой всё», «вверх, вниз, влево, вправо, ок, назад, домой» " +
                "(можно «вниз три раза»), «режим кино», «спокойной ночи», «освободи память», «как дела», " +
                "«сколько памяти», «что установлено»."

    // ---------- самочувствие ----------

    private fun thermalStatus(): Int =
        if (Build.VERSION.SDK_INT >= 29) {
            (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus
        } else 0

    private fun headroom(): Float? {
        if (Build.VERSION.SDK_INT < 30) return null
        return try {
            val h = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).getThermalHeadroom(0)
            if (h.isNaN() || h < 0f) null else h.coerceAtMost(1.5f)
        } catch (e: Exception) {
            null
        }
    }

    private fun memLine(): String {
        val mi = ActivityManager.MemoryInfo()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        val st = StatFs(Environment.getDataDirectory().path)
        val freeGb = st.availableBytes / 1e9
        return "Памяти свободно ${mi.availMem / 1048576} из ${mi.totalMem / 1048576} МБ, " +
                "на хранилище свободно " + "%.1f".format(Locale("ru"), freeGb) + " ГБ"
    }

    fun statusLine(): String {
        val st = thermalStatus()
        val h = headroom()
        val heat = if (h != null) " (нагрузка по температуре ${(h * 100).toInt()}%)" else ""
        val mood = when (st) {
            0 -> if (h != null && h > 0.8f) "Тепловато, но терплю" else "Отлично! Я свеж как огурец"
            1 -> "Нормально, немного тепло"
            2 -> "Мне жарко, дай отдохнуть"
            else -> "Мне плохо, я перегреваюсь! Выключи меня ненадолго"
        }
        return "$mood$heat. ${memLine()}."
    }
}
