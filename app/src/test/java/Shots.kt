package app.stupidgiant.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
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

    private fun shot(name: String, content: @Composable () -> Unit) {
        var view: View? = null
        rule.mainClock.autoAdvance = false
        rule.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalU provides 1f) {
                Box(Modifier.size(390.dp, 844.dp).background(C.Ink)) { content(); BarContent() }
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
}
