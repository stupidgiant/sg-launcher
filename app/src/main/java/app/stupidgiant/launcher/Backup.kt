package app.stupidgiant.launcher

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Everything you typed into SG (journal, spending, post-its, Home tiles, hidden apps, search order,
 * Today's order, limits, Spotify setup…) mirrored into THE VAULT at SG/backup/sg-backup.json a few
 * seconds after each change, so it syncs with the vault and survives an uninstall.
 *
 * On a fresh install it waits until the vault can be found (storage access), then puts the backup
 * back and restarts once. It never writes a backup before that check, so an empty new install can't
 * overwrite the good copy. Spotify's sign-in tokens are left out on purpose: after a restore it's one
 * tap on CONNECT, the setup (client ID, playlists) is already there.
 */
object Backup {
    private val FILES = listOf("personal", "slots", "hidden", "modes", "doom", "ideas", "triage", "spotify", "sg")
    // tokens and the renders-folder grant only work for the install that made them
    private val SKIP = mapOf("spotify" to setOf("access", "refresh", "expires"), "sg" to setOf("focus_end"), "personal" to setOf("tree"))
    private const val NAME = "sg-backup.json"

    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private val listeners = mutableListOf<SharedPreferences.OnSharedPreferenceChangeListener>()
    private val flush = Runnable { app?.let { c -> Thread { runCatching { write(c) } }.start() } }

    private fun meta(c: Context) = c.getSharedPreferences("backupmeta", Context.MODE_PRIVATE)
    /** Saving starts only once a fresh install has been checked against the vault. */
    private fun ready(c: Context) = meta(c).getBoolean("checked", false)

    fun file(c: Context): File? = Vault.root(c)?.let { File(it, "SG/backup/$NAME") }

    /** Call from onResume. Restores a fresh install once, then keeps the backup current. */
    fun start(c: Context) {
        val ctx = c.applicationContext
        app = ctx
        if (!ready(ctx)) {
            val f = file(ctx) ?: return // no vault access yet: try again next resume, save nothing
            if (f.isFile && runCatching { restore(ctx, f) }.getOrDefault(false)) {
                meta(ctx).edit().putBoolean("checked", true).commit()
                Toast.makeText(ctx, "Restored from THE VAULT", Toast.LENGTH_LONG).show()
                restart(ctx)
                return
            }
            meta(ctx).edit().putBoolean("checked", true).apply()
        }
        if (listeners.isEmpty()) FILES.forEach { name ->
            val l = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> soon() }
            listeners += l // prefs only keep weak references
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(l)
        }
        soon()
    }

    /** "SAVED 14:32" / "NO VAULT YET" for Settings. */
    fun status(c: Context): String {
        val f = file(c) ?: return "NO VAULT ACCESS YET · GRANT FILES ABOVE"
        if (!f.isFile) return "WAITING FOR THE FIRST SAVE"
        val t = java.time.Instant.ofEpochMilli(f.lastModified()).atZone(java.time.ZoneId.systemDefault())
        return "SG/backup · SAVED " + t.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:mm"))
    }

    fun saveNow() = soon()

    private fun soon() {
        main.removeCallbacks(flush)
        main.postDelayed(flush, 3_000)
    }

    @Synchronized
    private fun write(c: Context) {
        if (!ready(c)) return
        val f = file(c) ?: return
        val all = JSONObject()
        FILES.forEach { name ->
            val skip = SKIP[name].orEmpty()
            val o = JSONObject()
            c.getSharedPreferences(name, Context.MODE_PRIVATE).all.forEach { (k, v) ->
                if (k in skip || v == null) return@forEach
                o.put(k, JSONObject().put("t", type(v)).put("v", if (v is Set<*>) JSONArray(v.toList()) else v))
            }
            all.put(name, o)
        }
        val root = JSONObject().put("version", 1).put("at", System.currentTimeMillis()).put("prefs", all)
        f.parentFile?.mkdirs()
        // write next to it, then swap, so a sync never picks up half a file
        val tmp = File(f.parentFile, "$NAME.tmp")
        tmp.writeText(root.toString(1))
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    private fun type(v: Any) = when (v) {
        is Boolean -> "b"; is Int -> "i"; is Long -> "l"; is Float -> "f"; is Set<*> -> "set"; else -> "s"
    }

    private fun restore(c: Context, f: File): Boolean {
        val prefs = JSONObject(f.readText()).getJSONObject("prefs")
        var any = false
        FILES.forEach { name ->
            val o = prefs.optJSONObject(name) ?: return@forEach
            val e = c.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
            o.keys().forEach { k ->
                val x = o.getJSONObject(k)
                when (x.getString("t")) {
                    "b" -> e.putBoolean(k, x.getBoolean("v"))
                    "i" -> e.putInt(k, x.getInt("v"))
                    "l" -> e.putLong(k, x.getLong("v"))
                    "f" -> e.putFloat(k, x.getDouble("v").toFloat())
                    "set" -> x.getJSONArray("v").let { a -> e.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet()) }
                    else -> e.putString(k, x.getString("v"))
                }
                any = true
            }
            e.commit()
        }
        return any
    }

    // the screens hold what they read at start: come back up fresh with the restored data
    private fun restart(c: Context) {
        val i = c.packageManager.getLaunchIntentForPackage(c.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK) ?: return
        main.postDelayed({ c.startActivity(i); Runtime.getRuntime().exit(0) }, 600)
    }
}
