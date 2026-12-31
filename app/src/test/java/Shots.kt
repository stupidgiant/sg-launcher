package app.stupidgiant.launcher

import androidx.compose.ui.graphics.nativeCanvas
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws the main screens to build/shots/, so a change can be looked at before it ships. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w390dp-h860dp-xhdpi")
class Shots {
    @get:Rule val rule = createComposeRule()

    @org.junit.Before fun storage() {
        org.robolectric.shadows.ShadowEnvironment.addExternalDir("sd")
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.os.BatteryManager::class.java)).setIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY, 75)
    }

    private fun shot(name: String, w: Int = 390, h: Int = 844, bar: Boolean = true, content: @Composable () -> Unit) {
        var view: View? = null
        rule.mainClock.autoAdvance = false
        rule.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalU provides 1f) {
                Box(Modifier.size(w.dp, h.dp).background(C.Ink)) { content(); if (bar) BarContent() }
            }
        }
        repeat(20) { rule.mainClock.advanceTimeBy(100) }
        rule.runOnUiThread {
            val v = view!!
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(b))
            File("build/shots").mkdirs()
            File("build/shots/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun home() = shot("home") { HomeScreen {} }
    @Test fun home2() = shot("home2") { Home2Screen {} }
    @Test fun today() = shot("today") { HubScreen {} }
    @Test fun settings() = shot("settings") { PanelScreen {} }
    @Test fun index() = shot("index") { IndexScreen {} }
    @Test fun doom() = shot("doom") { DoomScreen {} }
    @Test fun spend() = shot("spend") { SpendScreen(false) {} }
    private fun runs(whole: Boolean) = mapOf("WATER" to 12, "TEETH" to 5, "SKIN" to 0, "RED" to 31)
        .mapValues { Habits.Run(java.time.LocalDate.now(), it.value, whole, it.key != "SKIN") }

    @Test fun habitsday() = shot("habitsday") {
        androidx.compose.foundation.layout.Column(Modifier.size(390.dp, 800.dp)) {
            Box(Modifier.size(390.dp, 60.dp))
            HabitBoard(java.time.LocalDate.now().atTime(12, 0), mapOf("WaterIntake" to "5", "brushAM" to "true"), runs(false)) { _, _ -> }
            Box(Modifier.size(390.dp, 20.dp))
            HabitBoard(java.time.LocalDate.now().atTime(21, 0), mapOf("WaterIntake" to "8", "redLight" to "true", "brushPM" to "true"), runs(true)) { _, _ -> }
        }
    }
    @Test fun water1() = shot("water1") { HabitPartyFrame("WATER", 12) { 0.18f } }
    @Test fun water2() = shot("water2") { HabitPartyFrame("WATER", 12) { 0.55f } }
    @Test fun teeth1() = shot("teeth1") { HabitPartyFrame("TEETH", 5) { 0.12f } }
    @Test fun teeth2() = shot("teeth2") { HabitPartyFrame("TEETH", 5) { 0.17f } }
    @Test fun teeth3() = shot("teeth3") { HabitPartyFrame("TEETH", 5) { 0.62f } }
    @Test fun teethnight() = shot("teethnight") { CompositionLocalProvider(LocalNight provides true) { HabitPartyFrame("TEETH", 1) { 0.62f } } }
    @Test fun journal() = shot("journal") { JournalScreen {} }
    @Test fun order() = shot("order") { OrderScreen {} }
    @Test fun drawer() = shot("drawer") { DrawerScreen {} }
    @Test fun search() = shot("search") { SearchScreen {} }
    @Test fun ids() = shot("ids") { IdsScreen {} }
    @Test fun mode() = shot("mode") { ModeScreen {} }
    @Test fun inspire() = shot("inspire") { InspireScreen {} }
    @Test fun rides() = shot("rides") { SpendScreen(true) {} }
    @Test fun inbox() = shot("inbox") { InboxScreen {} }
    @Test fun focus() = shot("focus") { FocusScreen {} }

    private fun art(c: Long, d: Long): androidx.compose.ui.graphics.ImageBitmap {
        val b = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = android.graphics.Paint(1)
        p.color = c.toInt(); cv.drawRoundRect(8f, 8f, 184f, 184f, 44f, 44f, p); p.color = d.toInt(); cv.drawCircle(96f, 96f, 46f, p)
        return b.asImageBitmap()
    }
    private fun card(name: String, min: Int, kanji: String, c: Long, d: Long) = art(c, d).let {
        Recents.Item(name, name, System.currentTimeMillis() - min * 60_000L, it, Recents.hue(it.asAndroidBitmap()), kanji)
    }
    private fun cards() = listOf(
        card("WhatsApp", 2, "話", 0xFF25D366, 0xFFFFFFFF), card("YouTube", 9, "映", 0xFFFFFFFF, 0xFFFF0000), card("Spotify", 24, "音", 0xFF1ED760, 0xFF000000),
        card("Claude", 41, "仕", 0xFFD97757, 0xFFFFFFFF), card("Arts & Culture Something Long", 70, "写", 0xFF3355EE, 0xFFFFFFFF), card("Threads", 150, "応", 0xFF000000, 0xFFFFFFFF),
        card("Obsidian", 300, "仕", 0xFF7C3AED, 0xFFEEEEEE), card("Notes", 400, "応", 0xFFFFFFFF, 0xFFDDDDDD),
    )
    @Composable private fun Rec() = RecentsScreen(cards(), true, Ram(11_800_000_000L, 3_300_000_000L), { if (it == "WhatsApp") 3 else if (it == "Claude") 1 else 0 }, {}, {}, {}, {}, {}, {}, {}, {})
    @Test fun recents() = shot("recents") { Rec() }
    @Test fun recentsnight() = shot("recentsnight") { CompositionLocalProvider(LocalNight provides true) { Rec() } }

    private fun pop(pkg: String, app: String, who: String, text: String, face: Boolean, reply: Boolean = true) =
        MsgPop.Card("k", pkg, app, who, text, "11:32", if (face) art(0xFFAA7755, 0xFFFFDDBB) else null, reply)
    @Test fun msgpop() = shot("msgpop") {
        androidx.compose.foundation.layout.Column(Modifier.background(androidx.compose.ui.graphics.Color.Gray)) {
            Box(Modifier.size(390.dp, 50.dp))
            val list = listOf(
                pop("com.whatsapp", "WhatsApp", "María José", "Vamos a Santa Lucía mañana? Dice mi hermana que hay feria en el parque y que lleguemos temprano", false),
                pop("com.discord", "Discord", "render-crew with a very long channel name", "ok", true),
                pop("com.instagram.android", "Instagram", "someone", "that last everyday!!", false),
                pop("com.google.android.gm", "Gmail", "Residency", "Your application was received", false, reply = false),
                MsgPop.Card("k", "com.whatsapp", "WhatsApp", "Tía Carmen", "Incoming voice call", "11:32", null, false, listOf("Decline", "Answer")),
            )
            list.forEach { Box(Modifier.size(390.dp, MSG_POP_H.dp)) { MsgPopCard(it, {}, {}, {}) } }
        }
    }
    @Test fun settingsnight() = shot("settingsnight") { CompositionLocalProvider(LocalNight provides true) { PanelScreen {}; BarContent() } }
    @Test fun inboxnight() { mail(); shot("inboxnight") { CompositionLocalProvider(LocalNight provides true) { InboxScreen {}; BarContent() } } }
    @Test fun popnight() = shot("popnight", bar = false) { CompositionLocalProvider(LocalNight provides true) {
        Box(Modifier.size(390.dp, MSG_POP_H.dp)) { MsgPopCard(pop("com.whatsapp", "WhatsApp", "María José", "Vamos a Santa Lucía mañana?", false), {}, {}, {}) }
    } }
    @Test fun barnight() { SignalListener.waiting.value = 4; try { shot("barnight", bar = false) { CompositionLocalProvider(LocalNight provides true) { HomeScreen {}; BarContent() } } } finally { SignalListener.waiting.value = 0 } }
    @Test fun volume() = shot("volume", bar = false) {
        androidx.compose.foundation.layout.Row(Modifier.background(androidx.compose.ui.graphics.Color.Gray)) {
            for (n in listOf(false, true)) androidx.compose.ui.viewinterop.AndroidView({ VolumeView(it).apply { night = n; refresh() } }, Modifier.size(46.dp, 328.dp))
        }
    }
    @Test fun lockface() = shot("lockface", bar = false) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val face = androidx.compose.runtime.remember { LockFace(ctx) }
        androidx.compose.foundation.Canvas(androidx.compose.ui.Modifier.size(390.dp, 844.dp)) { drawContext.canvas.nativeCanvas.let { face.paint(it) } }
    }
    private fun sheet(name: String, id: String, night: Boolean = false) {
        Links.demo = listOf(Links.Dev("Xiaomi Buds 5", true, 80), Links.Dev("JBL Flip 6", false, null), Links.Dev("Xiaomi Smart Band 11", true, 64))
        Audio.demo = listOf(Audio.Out("Phone speaker", "PHONE", 2), Audio.Out("Xiaomi Buds 5", "BLUETOOTH", 8))
        Bt.found.value = listOf(Bt.Found(null, "Marshall Emberton", "TAP TO PAIR"))
        try { shot(name) { CompositionLocalProvider(LocalNight provides night) { PanelScreen(id) {} } } } finally { Links.demo = null; Audio.demo = null; Bt.found.value = emptyList() }
    }
    @Test fun outsheet() = sheet("outsheet", "out")
    @Test fun outnight() = sheet("outnight", "out", true)
    @Test fun btsheet() = sheet("btsheet", "bt")
    @Test fun datasheet() = sheet("datasheet", "data")
    @Test fun passsheet() = sheet("passsheet", "wifi|CASA PARAJE 5G")
    private fun timed(name: String, left: Long, label: String, night: Boolean = false, content: @Composable () -> Unit) {
        val now = System.currentTimeMillis()
        Timers.load(org.robolectric.RuntimeEnvironment.getApplication())
        Timers.list.value = listOf(Timers.T(1, now + left * 1000, label), Timers.T(2, now + 4181_000, "render"))
        try { shot(name) { CompositionLocalProvider(LocalNight provides night) { content() } } } finally { Timers.list.value = emptyList() }
    }
    @Test fun timerhome() = timed("timerhome", 581, "pasta") { HomeScreen {} }
    @Test fun timernight() = timed("timernight", 4181, "", true) { HomeScreen {} }
    @Test fun timerlong() = timed("timerlong", 2699, "sourdough") { HomeScreen {} }
    @Test fun timerup() = timed("timerup", -5, "pasta") { HomeScreen {} }
    @Test fun timersearch() = timed("timersearch", 581, "pasta") { SearchScreen {} }
    private fun charging(name: String, i: Charge.Info, night: Boolean = false) {
        Charge.now.value = i
        try { shot(name) { CompositionLocalProvider(LocalNight provides night) { HomeScreen {} } } } finally { Charge.now.value = null }
    }
    @Test fun charge() = charging("charge", Charge.Info(false, 65))
    @Test fun chargenight() = charging("chargenight", Charge.Info(false, 8), true)
    @Test fun chargefull() = charging("chargefull", Charge.Info(true, 0))
    @Test fun chargeslow() = charging("chargeslow", Charge.Info(false, null))
    @Test fun pcstamp() = shot("pcstamp", bar = false) {
        androidx.compose.foundation.layout.Column(Modifier.background(C.Paper).size(360.dp, 260.dp)) {
            val now = System.currentTimeMillis()
            for (h in listOf(0L, 5L, 200L)) PcStamp(now - h * 3_600_000L, now)
            PcStamp(0L, now)
        }
    }
    @Test fun robot() = shot("robot", bar = false) { RobotFrame(Robot.Scene("JOINING", "接続中", "Casa Castellanos 5G", false, C.Cyan)) { 0.4f } }

    @Test fun waiting() { SignalListener.waiting.value = 4; try { shot("waiting") { HomeScreen {} } } finally { SignalListener.waiting.value = 0 } }
    /** Three chats and a mail, as if they'd just come in. */
    private fun mail() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        fun one(id: Int, pkg: String, who: String, text: String): android.service.notification.StatusBarNotification {
            val go = android.app.PendingIntent.getActivity(app, id, android.content.Intent("x"), android.app.PendingIntent.FLAG_MUTABLE)
            val n = androidx.core.app.NotificationCompat.Builder(app, "c").setSmallIcon(android.R.drawable.ic_dialog_email).setContentTitle(who).setContentText(text)
                .addAction(androidx.core.app.NotificationCompat.Action.Builder(0, "Reply", go).addRemoteInput(androidx.core.app.RemoteInput.Builder("r").build()).build()).build()
            @Suppress("DEPRECATION")
            return android.service.notification.StatusBarNotification(pkg, pkg, id, null, 1, 1, 0, n, android.os.Process.myUserHandle(), System.currentTimeMillis())
        }
        SignalListener.items.value = listOf(
            one(1, "com.whatsapp", "María José", "Vamos a Santa Lucía mañana?"), one(2, "org.telegram.messenger", "Render bot", "Frame 240 done"),
            one(3, "com.instagram.android", "someone", "that last everyday!!"), one(4, "com.google.android.gm", "Residency", "Your application was received"),
        )
    }
    private object Rope : PanelRope { override fun nudge(dy: Float) {}; override fun let() {}; override fun close() {} }

    @Composable private fun Over(left: Boolean, pull: Float = 1f) = CompositionLocalProvider(LocalRope provides Rope) {
        Box(Modifier.size(2000.dp).background(androidx.compose.ui.graphics.Color(0xFF3A6E8F))); PanelHost(left, null, { pull }) {}
    }
    private fun key1() = SignalListener.items.value.first().key

    @Test fun overinbox() { mail(); shot("overinbox", bar = false) { Over(true) } }
    @Test fun overhalf() { mail(); shot("overhalf", bar = false) { Over(false, 0.5f) } }
    @Test @Config(qualifiers = "w890dp-h400dp-land-xhdpi") fun landinbox() { mail(); shot("landinbox", 890, 400, false) { Over(true) } }
    @Test @Config(qualifiers = "w890dp-h400dp-land-xhdpi") fun landsettings() = shot("landsettings", 890, 400, false) { Over(false) }
    @Test @Config(qualifiers = "w890dp-h400dp-land-xhdpi") fun landreply() { mail(); shot("landreply", 890, 400, false) { PanelHost(true, null, { 1f }, key1()) {} } }
    @Test @Config(qualifiers = "w890dp-h400dp-land-xhdpi") fun landtight() { mail(); shot("landtight", 890, 200, false) { CompositionLocalProvider(LocalU provides 0.96f) { ThreadOver(key1()) {} } } }
    @Test @Config(qualifiers = "w890dp-h400dp-land-xhdpi") fun landrecents() = shot("landrecents", 890, 400, false) { Rec() }
    @Test fun reply() { mail(); shot("reply", bar = false) { PanelHost(true, null, { 1f }, key1()) {} } }
    @Test fun clean1() = shot("clean1") { CleanFrame(null) { 0.4f } }
    @Test fun clean2() = shot("clean2") { CleanFrame(1_900_000_000L) { 0f } }
    @Test fun rambars() = shot("rambars") {
        androidx.compose.foundation.layout.Column {
            Box(Modifier.size(390.dp, 60.dp))
            for (f in listOf(6_000_000_000L, 2_500_000_000L, 900_000_000L)) { RamBar(Ram(11_800_000_000L, f), Modifier.size(378.dp, 50.dp)); Box(Modifier.size(390.dp, 8.dp)) }
        }
    }

    private fun year(): YearData {
        val start = java.time.LocalDate.of(2026, 1, 1)
        val wall = (0 until 24).map { art(0xFF000000 or (it * 0x9E3779L and 0xFFFFFF), 0xFF000000 or (it * 0x3C6EF3L and 0xFFFFFF)) }
        return YearData(
            2026, 2543, (0L until 360L).filter { it % 9 != 4L }.map { start.plusDays(it) }.toSet(), wall, 28140,
            listOf("Santa Lucía" to 210, "Madrid" to 84, "Tegucigalpa" to 31, "Antigua Guatemala" to 9, "Tallinn" to 4),
            1312, mapOf("WATER" to 12, "TEETH" to 31, "SKIN" to 5, "RED" to 9), 486, 301, 64, wall.take(9), listOf("The Strokes" to 6, "Bloc Party" to 4, "Interpol" to 3),
        )
    }
    private fun page(p: YearPage) = shot("year" + p.name.lowercase()) { YearFrame(p, year(), 2026) { 5f } }
    @Test fun yearcover() = page(YearPage.COVER)
    @Test fun yeareverydays() = page(YearPage.EVERYDAYS)
    @Test fun yearwall() = page(YearPage.WALL)
    @Test fun yearplaces() = page(YearPage.PLACES)
    @Test fun yearhabits() = page(YearPage.HABITS)
    @Test fun yearrecords() = page(YearPage.RECORDS)
    @Test fun yeardone() = page(YearPage.DONE)
    @Test fun yearposter() = page(YearPage.POSTER)
}
