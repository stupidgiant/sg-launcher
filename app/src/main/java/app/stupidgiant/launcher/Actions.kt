package app.stupidgiant.launcher

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.MediaStore
import android.widget.Toast

/**
 * Words typed into search that mean "do this", not "find this":
 * "alarm", "alarm 7:30", "timer 10", "1h 30m timer", "torch", "camera", a phone number. English and Spanish.
 */
enum class Do { ALARMS, NEW_ALARM, TIMERS, NEW_TIMER, CAMERA, VIDEO, TORCH, GALLERY, CALCULATOR, CALENDAR, CONTACTS, MESSAGES, EMAIL, DIAL, TASK, LOG, WATER, WIFI, DND, ROTATE, SILENT, VIBRATE, RING, BRIGHT, VOLUME, LOCK, BT, DATA, HOTSPOT, PLANE, GPS, NFC }

/** [a] and [b]: hour and minute for an alarm, seconds for a timer, a percentage. [sure]: it says exactly what to do, so it goes on top. */
data class Action(
    val what: Do, val title: String, val sub: String, val a: Int = 0, val b: Int = 0, val number: String = "",
    val text: String = "", val sure: Boolean = false,
)

private class Word(val what: Do, val title: String, val sub: String, val words: List<String>)

private val WORDS = listOf(
    Word(Do.ALARMS, "ALARMS", "open the clock", listOf("alarm", "alarms", "clock", "wake", "stopwatch", "alarma", "alarmas", "reloj", "despertador", "cronometro", "cronómetro")),
    Word(Do.TIMERS, "CLOCK · TIMERS", "open the clock app", listOf("timer", "timers", "countdown", "temporizador")),
    Word(Do.CAMERA, "CAMERA", "take a photo", listOf("camera", "photo", "selfie", "picture", "camara", "cámara", "foto")),
    Word(Do.VIDEO, "VIDEO CAMERA", "record", listOf("video", "record", "grabar")),
    Word(Do.TORCH, "FLASHLIGHT", "on / off", listOf("flashlight", "torch", "lamp", "linterna")),
    Word(Do.GALLERY, "GALLERY", "your photos", listOf("gallery", "photos", "pictures", "galeria", "galería", "fotos")),
    Word(Do.CALCULATOR, "CALCULATOR", "open it", listOf("calculator", "calculadora")),
    Word(Do.CALENDAR, "CALENDAR", "events", listOf("calendar", "events", "calendario")),
    Word(Do.CONTACTS, "CONTACTS", "people", listOf("contacts", "contactos")),
    Word(Do.MESSAGES, "MESSAGES", "sms", listOf("messages", "sms", "text", "mensajes")),
    Word(Do.EMAIL, "EMAIL", "inbox", listOf("email", "mail", "inbox", "correo")),
    Word(Do.DIAL, "PHONE", "open the dialer", listOf("phone", "dial", "call", "telefono", "teléfono", "llamar")),
)

private val ALARM_WORD = Regex("""\b(wake me( up)?|alarms?|alarma|despertador|wake)\b""")
private val TIMER_WORD = Regex("""\b(timers?|countdown|temporizador)\b""")
private val FILLER = Regex("""\b(set|new|an?|for|at|in|of|pon|una?|de|para|las)\b""")
private val CLOCK_TIME = Regex("""(\d{1,2})(?:[:.h]?([0-5]\d))?\s*([ap])?\.?(?:m\.?)?""")
private val PART = Regex("""(\d+(?:[.,]\d+)?)\s*(hours?|horas?|hrs?|h|minutes?|minutos?|mins?|m|seconds?|segundos?|secs?|segs?|s)?(?![a-z])""")

private fun alarmAt(s: String): Action? {
    val m = CLOCK_TIME.matchEntire(s) ?: return null
    var h = m.groupValues[1].toInt()
    val min = m.groupValues[2].ifEmpty { "0" }.toInt()
    val half = m.groupValues[3]
    if (half.isNotEmpty()) {
        if (h !in 1..12) return null
        h = h % 12 + if (half == "p") 12 else 0
    }
    if (h > 23) return null
    return Action(Do.NEW_ALARM, "ALARM %02d:%02d".format(h, min), "sets it, nothing to confirm", h, min, sure = true)
}

private fun length(sec: Int) = listOf(sec / 3600 to "H", sec % 3600 / 60 to "MIN", sec % 60 to "S").filter { it.first > 0 }.joinToString(" ") { "${it.first} ${it.second}" }

private fun timer(sec: Int, name: String = "") =
    Action(Do.NEW_TIMER, "TIMER ${length(sec)}" + if (name.isEmpty()) "" else " · ${name.uppercase()}", "starts here, no app", sec, text = name, sure = true)

/** "10" is ten minutes; "1h 30m", "90s", "2.5 min". Words before or after are its name: "10 pasta", "render 1h". */
private fun timerFor(s: String): Action? {
    val all = PART.findAll(s).toList()
    if (all.isEmpty()) return null
    fun gap(a: Int, b: Int) = s.substring(a, b).trim().let { it.isEmpty() || it == "y" || it == "and" }
    val run = ArrayList<MatchResult>()
    if (gap(0, all[0].range.first)) {
        for (m in all) if (run.isEmpty() || gap(run.last().range.last + 1, m.range.first)) run += m else break
    } else {
        if (s.substring(all.last().range.last + 1).isNotBlank()) return null
        for (m in all.reversed()) if (run.isEmpty() || gap(m.range.last + 1, run[0].range.first)) run.add(0, m) else break
    }
    val name = (s.substring(0, run[0].range.first) + s.substring(run.last().range.last + 1)).trim()
        .replace(Regex("""^(the|el|la|los|my|mi)\s+"""), "").take(18)
    if (name.isNotEmpty() && name.none { it.isLetter() }) return null
    var total = 0.0
    for (m in run) {
        val v = m.groupValues[1].replace(',', '.').toDouble()
        val u = m.groupValues[2]
        total += v * when { u.startsWith("h") -> 3600.0; u.startsWith("s") -> 1.0; else -> 60.0 }
    }
    if (total < 1 || total > 86_400) return null
    return timer(total.toInt(), name)
}

/** Whole words only, so half a word never flips a switch. */
private val SWITCHES = listOf(
    Word(Do.WIFI, "WI-FI ON / OFF", "flips it", listOf("wifi", "wi-fi")),
    Word(Do.BT, "BLUETOOTH ON / OFF", "flips it", listOf("bluetooth", "bt")),
    Word(Do.DATA, "MOBILE DATA ON / OFF", "flips it", listOf("data", "mobile data", "datos")),
    Word(Do.HOTSPOT, "HOTSPOT ON / OFF", "flips it", listOf("hotspot")),
    Word(Do.PLANE, "AIRPLANE MODE ON / OFF", "flips it", listOf("airplane", "plane", "airplane mode", "avion", "avión", "modo avion", "modo avión")),
    Word(Do.GPS, "LOCATION ON / OFF", "flips it", listOf("gps")),
    Word(Do.NFC, "NFC ON / OFF", "flips it", listOf("nfc")),
    Word(Do.DND, "DO NOT DISTURB ON / OFF", "flips it", listOf("dnd", "do not disturb", "no molestar")),
    Word(Do.ROTATE, "ROTATION ON / OFF", "flips it", listOf("rotate", "rotation", "rotar", "rotacion", "rotación")),
    Word(Do.SILENT, "SILENT", "ringer off", listOf("silent", "mute", "silencio")),
    Word(Do.VIBRATE, "VIBRATE", "ringer on vibrate", listOf("vibrate", "vibrar", "vibracion", "vibración")),
    Word(Do.RING, "RINGER ON", "sound back on", listOf("ring", "ringer", "sonido", "unmute")),
    Word(Do.WATER, "WATER +1", "one more glass", listOf("water", "agua")),
    Word(Do.LOCK, "LOCK", "screen off", listOf("lock", "bloquear")),
)
private val WRITE = Regex("""(todo|to-do|task|tarea|pendiente|log|diario)\s+(\S.*\S)""", RegexOption.IGNORE_CASE)
private val LEVEL = Regex("""(brightness|brillo|volume|volumen|vol)\s+(\d{1,3})\s*%?""")

fun actionsFor(query: String): List<Action> {
    val q = query.trim().lowercase()
    if (q.length < 3) return emptyList()
    val out = ArrayList<Action>()
    fun rest(word: Regex) = q.replace(word, " ").replace(FILLER, " ").trim().replace(Regex("""\s+"""), " ")
    WRITE.matchEntire(query.trim())?.let { m ->
        val log = m.groupValues[1].lowercase() in setOf("log", "diario")
        out.add(Action(if (log) Do.LOG else Do.TASK, if (log) "WRITE IN THE LOG" else "ADD TO TODAY'S LIST", m.groupValues[2], text = m.groupValues[2], sure = true))
        // the words after it are yours, not commands
        return out
    }
    LEVEL.matchEntire(q)?.let { m ->
        val n = m.groupValues[2].toInt()
        val bright = m.groupValues[1].startsWith("br")
        if (n <= 100) out.add(Action(if (bright) Do.BRIGHT else Do.VOLUME, (if (bright) "BRIGHTNESS" else "VOLUME") + " $n%", "sets it", n, sure = true))
    }
    SWITCHES.firstOrNull { q in it.words }?.let { out.add(Action(it.what, it.title, it.sub, sure = true)) }
    if (ALARM_WORD.containsMatchIn(q)) alarmAt(rest(ALARM_WORD))?.let { out.add(it) }
    if (TIMER_WORD.containsMatchIn(q)) timerFor(rest(TIMER_WORD))?.let { out.add(it) }
    // just "timer": the usual ones, ready to go
    if (listOf("timer", "timers", "temporizador", "countdown").any { it.startsWith(q) }) listOf(5, 10, 15, 30).forEach { out.add(timer(it * 60)) }
    WORDS.filter { w -> w.words.any { it.startsWith(q) } }.forEach { out.add(Action(it.what, it.title, it.sub)) }
    val digits = q.count { it.isDigit() }
    if (digits in 7..15 && Regex("""\+?[\d ()-]+""").matches(q)) out.add(Action(Do.DIAL, "CALL $q", "open the dialer", number = q))
    return out
}

private val main by lazy { Handler(Looper.getMainLooper()) }

/** Tells you once the clock app really has it; if it can't be seen, says nothing rather than guess. */
private fun confirmAlarm(c: Context, h: Int, min: Int) {
    val app = c.applicationContext
    main.postDelayed({
        val now = java.time.LocalDateTime.now()
        val at = now.toLocalDate().atTime(h, min).let { if (it.isAfter(now)) it else it.plusDays(1) }.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val next = app.getSystemService(android.app.AlarmManager::class.java).nextAlarmClock?.triggerTime ?: return@postDelayed
        if (kotlin.math.abs(next - at) < 60_000L) Toast.makeText(app, "Alarm %02d:%02d is set".format(h, min), Toast.LENGTH_SHORT).show()
    }, 1500)
}

/** Does it. The answer is what to show under the search box when it's done on the spot; null when something else took over the screen. */
fun runAction(c: Context, x: Action): String? {
    fun file(work: (java.io.File) -> Unit): Boolean {
        val root = Vault.root(c) ?: return false
        Thread { runCatching { work(root) }.onFailure { main.post { Toast.makeText(c.applicationContext, "Couldn't write it in the vault", Toast.LENGTH_LONG).show() } } }.start()
        return true
    }
    fun ringer(mode: Int): Boolean = try { c.getSystemService(android.media.AudioManager::class.java).ringerMode = mode; true } catch (_: SecurityException) {
        Sys.open(c, android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS); false
    }
    val today = java.time.LocalDate.now()
    when (x.what) {
        Do.NEW_TIMER -> if (Timers.able(c)) { Timers.start(c, x.a, x.text); return "STARTED · ${x.title}" }
        Do.TASK -> return if (file { Tasks.add(it, today, x.text); Triage.accept(c, today, x.text.trim()) }) "ON TODAY'S LIST" else "NO VAULT ON THIS PHONE"
        Do.LOG -> {
            Journal.write(c, today, JournalLines.add(Journal.read(c, today), x.text, java.time.LocalTime.now())); Journal.flush(c)
            return "IN THE LOG"
        }
        Do.WATER -> return if (file { HabitBuzz.handle(c, "done", "WaterIntake"); Vault.bump() }) "WATER +1" else "NO VAULT ON THIS PHONE"
        Do.WIFI -> { Flip.go(c, "wifi"); return null }
        Do.BT, Do.DATA, Do.HOTSPOT, Do.PLANE, Do.GPS, Do.NFC -> { Flip.go(c, x.what.name.lowercase()); return null }
        Do.DND -> { val had = Focus.granted(c); val was = Sys.dnd(c); Sys.toggleDnd(c); return if (had) "DO NOT DISTURB " + (if (was) "OFF" else "ON") else null }
        Do.ROTATE -> { val had = Sys.canWrite(c); Sys.toggleRotate(c); return if (had) "ROTATION " + (if (Sys.rotate(c)) "ON" else "OFF") else null }
        Do.SILENT -> return if (ringer(android.media.AudioManager.RINGER_MODE_SILENT)) "SILENT" else null
        Do.VIBRATE -> return if (ringer(android.media.AudioManager.RINGER_MODE_VIBRATE)) "VIBRATE" else null
        Do.RING -> return if (ringer(android.media.AudioManager.RINGER_MODE_NORMAL)) "RINGER ON" else null
        Do.BRIGHT -> { if (!Sys.canWrite(c)) { Sys.askWrite(c); return null }; Sys.setBrightness(c, x.a / 100f); return x.title }
        Do.VOLUME -> { Sys.setVolume(c, x.a / 100f); return x.title }
        Do.LOCK -> { LockService.lock(c); return null }
        Do.TORCH -> { toggleTorch(c); return "FLASHLIGHT" }
        else -> {}
    }
    fun category(name: String) = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, name)
    try {
        val i = when (x.what) {
            Do.ALARMS -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
            Do.NEW_ALARM -> Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, x.a).putExtra(AlarmClock.EXTRA_MINUTES, x.b)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true).also { confirmAlarm(c, x.a, x.b) }
            Do.TIMERS -> Intent(AlarmClock.ACTION_SHOW_TIMERS)
            Do.NEW_TIMER -> Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, x.a).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            Do.CAMERA -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            Do.VIDEO -> Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA)
            Do.GALLERY -> category(Intent.CATEGORY_APP_GALLERY)
            Do.CALCULATOR -> category(Intent.CATEGORY_APP_CALCULATOR)
            Do.CALENDAR -> category(Intent.CATEGORY_APP_CALENDAR)
            Do.CONTACTS -> category(Intent.CATEGORY_APP_CONTACTS)
            Do.MESSAGES -> category(Intent.CATEGORY_APP_MESSAGING)
            Do.EMAIL -> category(Intent.CATEGORY_APP_EMAIL)
            Do.DIAL -> Intent(Intent.ACTION_DIAL, if (x.number.isEmpty()) null else Uri.fromParts("tel", x.number, null))
            else -> return null
        }
        c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Toast.makeText(c, "Nothing on this phone can do that", Toast.LENGTH_SHORT).show()
    }
    return null
}

/** Flips the torch: the callback reports the current state as soon as it is registered. */
private fun toggleTorch(c: Context) {
    val cm = c.applicationContext.getSystemService(CameraManager::class.java)
    try {
        val id = cm.cameraIdList.first { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        cm.registerTorchCallback(object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                if (cameraId != id) return
                cm.unregisterTorchCallback(this)
                runCatching { cm.setTorchMode(id, !enabled) }
            }
        }, Handler(Looper.getMainLooper()))
    } catch (e: Exception) {
        Toast.makeText(c, "No flashlight available", Toast.LENGTH_SHORT).show()
    }
}
