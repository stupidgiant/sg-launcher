package app.stupidgiant.launcher

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast

/**
 * Opening our own screens on top of other apps. HyperOS has a switch of its own for that ("Open new
 * windows while running in the background"), off by default, and when it's off it blocks us without
 * a word. So: read the switch, and notice when a screen we asked for never came.
 */
object Over {
    private const val MIUI_OP_BACKGROUND_START = 10021
    private val handler = Handler(Looper.getMainLooper())

    /** null = this phone doesn't have the switch, or won't say. */
    fun allowed(c: Context): Boolean? {
        if (!Perms.xiaomi) return null
        return try {
            val ops = c.getSystemService(AppOpsManager::class.java)
            val m = AppOpsManager::class.java.getMethod("checkOpNoThrow", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java)
            m.invoke(ops, MIUI_OP_BACKGROUND_START, android.os.Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED
        } catch (_: Throwable) { null }
    }

    fun openSwitch(c: Context) {
        val miui = Intent("miui.intent.action.APP_PERM_EDITOR")
            .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
            .putExtra("extra_pkgname", c.packageName)
        val plain = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + c.packageName))
        for (i in listOf(miui, plain)) {
            try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: Exception) {}
        }
    }

    /** [came] says whether the screen showed up; if it didn't, [instead] runs and the reason goes on screen. */
    fun check(c: Context, came: () -> Boolean, instead: () -> Unit) {
        handler.postDelayed({
            if (!came()) {
                instead()
                Toast.makeText(c, "HyperOS blocked the SG panel. Settings > Over other apps > Open over apps", Toast.LENGTH_LONG).show()
            }
        }, 1500L)
    }
}
