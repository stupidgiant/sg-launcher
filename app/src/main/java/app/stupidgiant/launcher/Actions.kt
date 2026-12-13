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
enum class Do { ALARMS, NEW_ALARM, TIMERS, NEW_TIMER, CAMERA, VIDEO, TORCH, GALLERY, CALCULATOR, CALENDAR, CONTACTS, MESSAGES, EMAIL, DIAL }

/** [a] and [b]: hour and minute for an alarm, seconds for a timer. */
data class Action(val what: Do, val title: String, val sub: String, val a: Int = 0, val b: Int = 0, val number: String = "")

private class Word(val what: Do, val title: String, val sub: String, val words: List<String>)

private val WORDS = listOf(
    Word(Do.ALARMS, "ALARMS", "open the clock", listOf("alarm", "alarms", "clock", "wake", "stopwatch", "alarma", "alarmas", "reloj", "despertador", "cronometro", "cronómetro")),
    Word(Do.TIMERS, "TIMER", "open timers", listOf("timer", "timers", "countdown", "temporizador")),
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
    return Action(Do.NEW_ALARM, "ALARM %02d:%02d".format(h, min), "set it", h, min)
}

/** "10" is ten minutes; "1h 30m", "90s", "2.5 min". */
private fun timerFor(s: String): Action? {
    if (s.isEmpty() || PART.replace(s, "").isNotBlank()) return null
    var total = 0.0
    for (m in PART.findAll(s)) {
        val v = m.groupValues[1].replace(',', '.').toDouble()
        val u = m.groupValues[2]
        total += v * when { u.startsWith("h") -> 3600.0; u.startsWith("s") -> 1.0; else -> 60.0 }
    }
    if (total < 1 || total > 86_400) return null
    val sec = total.toInt()
    val label = listOf(sec / 3600 to "H", sec % 3600 / 60 to "MIN", sec % 60 to "S").filter { it.first > 0 }.joinToString(" ") { "${it.first} ${it.second}" }
    return Action(Do.NEW_TIMER, "TIMER $label", "start it", sec)
}

fun actionsFor(query: String): List<Action> {
    val q = query.trim().lowercase()
    if (q.length < 3) return emptyList()
    val out = ArrayList<Action>()
    fun rest(word: Regex) = q.replace(word, " ").replace(FILLER, " ").trim().replace(Regex("""\s+"""), " ")
    if (ALARM_WORD.containsMatchIn(q)) alarmAt(rest(ALARM_WORD))?.let { out.add(it) }
    if (TIMER_WORD.containsMatchIn(q)) timerFor(rest(TIMER_WORD))?.let { out.add(it) }
    WORDS.filter { w -> w.words.any { it.startsWith(q) } }.forEach { out.add(Action(it.what, it.title, it.sub)) }
    val digits = q.count { it.isDigit() }
    if (digits in 7..15 && Regex("""\+?[\d ()-]+""").matches(q)) out.add(Action(Do.DIAL, "CALL $q", "open the dialer", number = q))
    return out
}

fun runAction(c: Context, x: Action) {
    fun category(name: String) = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, name)
    try {
        val i = when (x.what) {
            Do.ALARMS -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
            Do.NEW_ALARM -> Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, x.a).putExtra(AlarmClock.EXTRA_MINUTES, x.b)
            Do.TIMERS -> Intent(AlarmClock.ACTION_SHOW_TIMERS)
            Do.NEW_TIMER -> Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, x.a).putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            Do.CAMERA -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            Do.VIDEO -> Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA)
            Do.TORCH -> return toggleTorch(c)
            Do.GALLERY -> category(Intent.CATEGORY_APP_GALLERY)
            Do.CALCULATOR -> category(Intent.CATEGORY_APP_CALCULATOR)
            Do.CALENDAR -> category(Intent.CATEGORY_APP_CALENDAR)
            Do.CONTACTS -> category(Intent.CATEGORY_APP_CONTACTS)
            Do.MESSAGES -> category(Intent.CATEGORY_APP_MESSAGING)
            Do.EMAIL -> category(Intent.CATEGORY_APP_EMAIL)
            Do.DIAL -> Intent(Intent.ACTION_DIAL, if (x.number.isEmpty()) null else Uri.fromParts("tel", x.number, null))
        }
        c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Toast.makeText(c, "Nothing on this phone can do that", Toast.LENGTH_SHORT).show()
    }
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
