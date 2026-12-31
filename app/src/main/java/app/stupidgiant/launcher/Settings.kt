package app.stupidgiant.launcher

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext

/** One line in settings. [on]: null = an action, true/false = a permission and whether it's given. */
private class Row(val title: String, val why: String, val on: Boolean?, val act: () -> Unit)
private class Section(val name: String, val kanji: String, val rows: List<Row>)

object Perms {
    /** Xiaomi / Redmi / POCO (HyperOS): a few extra switches are needed. */
    val xiaomi = android.os.Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")

    fun isHome(c: Context): Boolean {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return c.packageManager.resolveActivity(i, 0)?.activityInfo?.packageName == c.packageName
    }

    fun helper(c: Context): Boolean {
        if (LockService.instance != null) return true
        val on = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return on.contains(c.packageName + "/")
    }

    fun exactAlarms(c: Context) = c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** How many of the permissions are still missing (for the little count on the Mode screen). */
    fun missing(c: Context): Int = listOf(
        isHome(c), Usage.granted(c), SignalListener.enabled(c), Focus.granted(c), photosGranted(c),
        helper(c), FileIndex.granted(), exactAlarms(c),
    ).count { !it }
}

private fun version(c: Context) = try { c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "?" } catch (_: Exception) { "?" }

@Composable
fun SettingsScreen(go: (Screen) -> Unit, requestPhotos: () -> Unit) {
    val ctx = LocalContext.current
    // re-checks whenever you come back from a system settings page
    val tick by rememberNow()
    if (tick.year < 0 || Bank.revision.intValue < 0) return
    // our own switches: flipped here, so redraw right away
    var flips by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    if (flips < 0) return
    fun open(action: String, pkg: Boolean = false) {
        val i = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (pkg) i.data = Uri.parse("package:" + ctx.packageName)
        try { ctx.startActivity(i) } catch (_: Exception) {
            ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    Hidden.init(ctx)
    Modes.load(ctx)

    val sections = listOf(
        Section("PERMISSIONS", "権限", listOf(
            Row("HOME APP", "MAKE SG YOUR LAUNCHER", Perms.isHome(ctx)) { open(Settings.ACTION_HOME_SETTINGS) },
            Row("USAGE ACCESS", "SCREEN TIME · DOOMSCROLL LIMITS", Usage.granted(ctx)) { open(Settings.ACTION_USAGE_ACCESS_SETTINGS) },
            Row("NOTIFICATION ACCESS", "WHATSAPP PEOPLE COUNT", SignalListener.enabled(ctx)) { open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
            Row("ACCESSIBILITY HELPER", "DOUBLE-TAP LOCK · DOOMSCROLL GUARD", Perms.helper(ctx)) { open(Settings.ACTION_ACCESSIBILITY_SETTINGS) },
            Row("DO NOT DISTURB", "FOCUS MODE", Focus.granted(ctx)) { open(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) },
            Row("PHOTOS", "LATEST EVERYDAY TILE", photosGranted(ctx)) { requestPhotos() },
            Row("LOCATION", "WHERE YOU WERE · DAILY NOTE + MAP VIEW", Place.granted(ctx)) { open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg = true) },
            Row("ALL FILES ACCESS", "FILE SEARCH · THE VAULT FOR TODAY", FileIndex.granted()) { open("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION", pkg = true) },
            Row("NOTIFICATIONS", "TODAY · ${Config.BUZZ_AT} BUZZ TO THE BAND", Buzz.enabled(ctx)) {
                ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            },
            Row("ALARMS & REMINDERS", "FOCUS ENDS ON THE MINUTE", Perms.exactAlarms(ctx)) { open(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg = true) },
            Row("BACKUP IN THE VAULT", Backup.status(ctx), null) { Backup.saveNow(); android.widget.Toast.makeText(ctx, "Saving to THE VAULT", android.widget.Toast.LENGTH_SHORT).show() },
            Row("STANDBY WHILE CHARGING", "SCREEN SAVER > SG STANDBY · WHEN CHARGING", null) { open(Settings.ACTION_DREAM_SETTINGS) },
            Row("GREYED OUT?", "APP INFO > ⋮ > ALLOW RESTRICTED SETTINGS", null) { open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg = true) },
        ) + if (Perms.xiaomi) listOf(
            // HyperOS kills background services hard: without these the WhatsApp count and the band buzz go quiet
            Row("XIAOMI · AUTOSTART", "KEEPS THE PEOPLE COUNT + BUZZ ALIVE", null) {
                try {
                    ctx.startActivity(Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) { open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg = true) }
            },
            Row("XIAOMI · BATTERY SAVER", "APP INFO > BATTERY SAVER > NO RESTRICTIONS", null) { open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg = true) },
            Row("XIAOMI · OTHER PERMISSIONS", "APP INFO > OTHER PERMISSIONS > OPEN NEW WINDOWS IN BG", null) { open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg = true) },
        ) else emptyList()),
        Section("OVER OTHER APPS", "他のアプリ", listOfNotNull(
            Over.allowed(ctx)?.let { ok -> Row("OPEN OVER APPS", "\"OPEN NEW WINDOWS WHILE RUNNING IN THE BACKGROUND\"", ok) { Over.openSwitch(ctx) } },
            Row("SG PANELS", "SWIPE DOWN IN ANY APP", ShadeSwap.on(ctx)) { ShadeSwap.set(ctx, !ShadeSwap.on(ctx)); flips++ },
            Row("SG MESSAGE POP-UPS", "REPLY OVER ANY APP", MsgPop.on(ctx)) { MsgPop.set(ctx, !MsgPop.on(ctx)); flips++ },
            Row("SG RECENT APPS", "LEFT BAR OF HYPERGESTURE SG", Recents.on(ctx)) { Recents.set(ctx, !Recents.on(ctx)); flips++ },
            Row("HIDE XIAOMI'S POP-UPS", "ONE TAP · FOR ALL YOUR CHAT APPS, SO ONLY OURS SHOW", null) {
                Robot.hush(ctx, Apps.list(ctx).filter { it.pkg in MSG_PKGS }.map { it.pkg to it.label })
            },
        ) + Apps.list(ctx).filter { it.pkg in MSG_PKGS }.map { a ->
            Row(a.label.uppercase(), "BY HAND · FLOATING NOTIFICATIONS OFF", null) {
                ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }),
        Section("LOOK", "外観", listOf(
            Row("MODE · ${Modes.label()}", "AUTO / NIGHT / SLEEP / DAY · HOURS", null) { go(Screen.Mode) },
            Row("LOCK SCREEN", if (Perms.helper(ctx)) "OURS · BLACK AMOLED · TOUCH = XIAOMI'S UNLOCK" else "NEEDS THE ACCESSIBILITY HELPER · TAP", LockCover.on(ctx) && Perms.helper(ctx)) {
                if (!Perms.helper(ctx)) { LockCover.set(ctx, true); open(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
                else {
                    LockCover.set(ctx, !LockCover.on(ctx)); flips++
                    if (LockCover.on(ctx)) Toast.makeText(ctx, "On. Lock the phone and wake it to see it", Toast.LENGTH_LONG).show()
                }
            },
            Row("SAME, AS A WALLPAPER", if (LockWallpaper.isActive(ctx)) "SET" else "NOT NEEDED · XIAOMI MOSTLY KEEPS IT OFF THE LOCK SCREEN", null) { LockWallpaper.pick(ctx) },
            Row("WIDGETS", "ANDROID WIDGETS PAGE", null) { go(Screen.Widgets) },
        )),
        Section("TILES", "タイル", listOf(
            Config.CHAT, Config.GALLERY, Config.EZGO, Config.OBSIDIAN, Config.MAIL, Config.BANK, Config.PAYPAL, Config.MAPS, Config.OMAPS, Config.BALATRO, Config.CHESS, Config.MAKE,
        ).map { ref ->
            val now = Apps.resolve(ctx, ref)?.let { pk -> Apps.list(ctx).firstOrNull { it.pkg == pk }?.label } ?: "NOT FOUND"
            Row("${ref.label.uppercase()} TILE", "OPENS: ${now.uppercase()} · TAP TO SWAP", null) { Ui.slotTarget.value = ref; go(Screen.SlotPick) }
        }),
        Section("APPS", "アプリ", listOf(
            Row("DOOMSCROLL", "LIMITS · PC KEY (HOLD THE TITLE)", null) { go(Screen.Doom) },
            Row("HIDDEN APPS · ${Hidden.set.size}", "DRAWER > TAP THE HEADER TO SEE THEM", null) { go(Screen.Drawer) },
            Row("RESET TILE SWAPS", "EVERY TILE BACK TO ITS OWN APP", null) {
                Slots.clearAll(ctx)
                Toast.makeText(ctx, "Tiles reset", Toast.LENGTH_SHORT).show()
            },
        )),
        Section("LOG", "記録", listOf(
            Row("ARRANGE TODAY", "DRAG ITS SECTIONS · OR HOLD THE TODAY TAB", null) { hubTab.intValue = 0; TodayOrder.arranging.value = true; go(Screen.Today) },
            Row("LOG TAB", "JOURNAL · SPEND · EVERYDAY FOLDER · HIDE TO-DOS", null) { hubTab.intValue = LOG_TAB; go(Screen.Today) },
            Row("RIDES", "UBER + CABIFY · WEEKLY CAP", null) { go(Screen.Rides) },
            Row("BAC CARD FEED", Bank.status(ctx), null) {
                val clip = runCatching {
                    ctx.getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString()
                }.getOrNull().orEmpty()
                val linked = Bank.setUrl(ctx, clip)
                if (!linked && (Bank.isTest(clip) || Bank.isTest(Bank.url(ctx)))) {
                    Toast.makeText(ctx, "That's Google's test link. Copy the one ending in /exec: Deploy > Manage deployments", Toast.LENGTH_LONG).show()
                } else if (!linked && !Bank.configured(ctx)) {
                    Toast.makeText(ctx, "Copy the link from the BAC script first (tools/bac-feed.gs)", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(ctx, if (linked) "Linked · reading BAC emails" else "Reading BAC emails", Toast.LENGTH_SHORT).show()
                    Bank.sync(ctx, force = true) { n ->
                        val msg = if (n == null) "BAC: " + Bank.status(ctx).lowercase() else "BAC: $n new"
                        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                    }
                }
            },
            Row("${YearReview.current()} IN REVIEW", "YOUR YEAR · COMES UP BY ITSELF ON DEC 31", null) { YearReview.show.value = YearReview.current() },
            Row("SEARCH ORDER", "RANK SOURCES · CLEAR HISTORY", null) { go(Screen.Order) },
        )),
        Section("ABOUT", "情報", listOf(
            Row("UPDATE", "LATEST BUILD ON GITHUB", null) {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/stupidgiant/sg-launcher/releases/latest")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            },
            Row("SG LAUNCHER ${version(ctx)}", "APP INFO · STORAGE · PERMISSIONS", null) { open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg = true) },
            Row("LAST CRASH", CrashLog.read(ctx)?.lineSequence()?.drop(1)?.firstOrNull()?.take(40)?.uppercase() ?: "NONE · NICE", null) { CrashLog.copy(ctx) },
        )),
    )
    val missing = sections.first().rows.count { it.on == false }

    Box(Modifier.fillMaxSize()) {
        Tile(6, 40, 378, 100, C.Orange) {
            Abs(l = 8, t = 2) { DecodeTxt("SETTINGS", FAnton, 80, C.Ink, -0.01f, 1.0f) }
            Abs(r = 10, t = 10) { Txt("[ 設定 ]", FPixel, 14, C.Ink) }
            Abs(l = 10, b = 8) {
                Txt(if (missing == 0) "ALL PERMISSIONS ON" else "$missing PERMISSION${if (missing == 1) "" else "S"} OFF", FMono, 9, C.Ink, 0.1f)
            }
        }

        Tile(6, 144, 378, 616, C.Paper) {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 10.u(), vertical = 6.u())) {
                sections.forEach { sec ->
                    item(key = "h_" + sec.name) {
                        Box(Modifier.fillMaxWidth().height(40.u())) {
                            Abs(l = 0, t = 6) { Txt(sec.name, FAnton, 24, C.Ink, 0f, 1.0f) }
                            Abs(r = 0, t = 12) { Txt(sec.kanji, FPixel, 12, C.Ink) }
                            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.u()).background(ink()))
                        }
                    }
                    items(sec.rows, key = { sec.name + it.title }) { r ->
                        Box(Modifier.fillMaxWidth().height(56.u()).pointerInput(r) { detectTapGestures { r.act() } }) {
                            Abs(l = 0, t = 8) { Txt(r.title, FArchivo, 17, C.Ink, 0.02f) }
                            Abs(l = 0, t = 32) { Txt(r.why, FMono, 8, C.Dim, 0.08f) }
                            Abs(r = 0, t = 10) {
                                when (r.on) {
                                    true -> Txt("ON", FAnton, 26, C.Ink, 0f, 1.1f)
                                    false -> Txt("OFF", FAnton, 26, C.Red, 0f, 1.1f)
                                    null -> Txt("▸", FArchivo, 18, C.Ink)
                                }
                            }
                            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.u()).background(ink()))
                        }
                    }
                }
            }
        }

        Tile(6, 764, 378, 58, C.Paper, onClick = { go(Screen.Home) }) {
            Abs(l = 14, t = 14) { Txt("▼  BACK · HOME", FArchivo, 20, C.Ink, 0.04f) }
            Abs(r = 14, t = 18) { Txt("ホーム", FPixel, 14, C.Ink) }
        }
    }
}
