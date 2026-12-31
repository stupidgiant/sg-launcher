package app.stupidgiant.launcher

import org.junit.Assert.*
import org.junit.Test

class ActionsTest {
    private fun first(q: String) = actionsFor(q).firstOrNull()

    @Test
    fun words() {
        assertEquals(Do.ALARMS, first("alarms")?.what)
        assertEquals(Do.ALARMS, first("Alar")?.what)
        assertEquals(Do.ALARMS, first("reloj")?.what)
        assertEquals(Do.TORCH, first("torch")?.what)
        assertTrue(actionsFor("al").isEmpty())
        assertTrue(actionsFor("blender").isEmpty())
    }

    @Test
    fun alarms() {
        for (s in listOf("alarm 7:30", "7:30 alarm", "set an alarm for 730", "alarma a las 7.30")) assertEquals(s, "ALARM 07:30", first(s)?.title)
        assertEquals("ALARM 19:00", first("alarm 7pm")?.title)
        assertEquals("ALARM 00:15", first("wake me at 12:15 am")?.title)
        assertNull(first("alarm 25"))
    }

    @Test
    fun timers() {
        assertEquals(600, first("timer 10")?.a)
        assertEquals(600, first("10 min timer")?.a)
        assertEquals(5400, first("timer 1h 30m")?.a)
        assertEquals(90, first("timer for 90s")?.a)
        assertNull(first("timer 0"))
    }

    @Test
    fun typos() {
        for (s in listOf("spotfy", "spotiffy", "spotufy", "sptoify")) assertTrue(s, typo(s, "spotify"))
        assertFalse(typo("maps", "mail"))
        assertFalse(typo("blender", "calendar"))
    }

    @Test
    fun numbers() {
        assertEquals(Do.DIAL, first("+504 9999 1234")?.what)
        assertNull(first("12*3"))
    }

    @Test
    fun timerNames() {
        for ((q, sec, name) in listOf(Triple("timer 10 pasta", 600, "pasta"), Triple("timer 1h 30m for the render", 5400, "render"), Triple("pizza timer 12 min", 720, "pizza"), Triple("timer 10 batch 2", 600, "batch 2"), Triple("timer 90s", 90, ""))) {
            assertEquals(q, sec, first(q)?.a); assertEquals(q, name, first(q)?.text)
        }
        assertEquals(listOf(300, 600, 900, 1800), actionsFor("timer").filter { it.what == Do.NEW_TIMER }.map { it.a })
        assertEquals("9:41", Timers.clock(581)); assertEquals("1:09:41", Timers.clock(4181))
    }

    @Test
    fun onTheSpot() {
        assertEquals("Buy milk at 7:30", first("todo Buy milk at 7:30")?.text)
        assertEquals(Do.LOG, first("log rendered the pole")?.what)
        assertEquals(1, actionsFor("log set an alarm for 7").size)
        assertEquals(40, first("brillo 40")?.a)
        assertNull(first("volume 400"))
        assertEquals(Do.WIFI, first("wifi")?.what)
        assertEquals(Do.BT, first("bluetooth")?.what); assertEquals(Do.PLANE, first("modo avion")?.what)
        // half a word must never lock the phone or flip a switch
        for (s in listOf("loc", "location", "wif", "rin", "sile", "blue", "hots", "dat", "gp")) assertTrue(s, actionsFor(s).none { it.sure })
    }

    private fun conv(q: String) = Convert.units(q).map { it.title }

    @Test
    fun units() {
        assertEquals(listOf("2.5 POUNDS"), conv("40 oz to libras"))
        assertEquals(listOf("2.5 POUNDS"), conv("40 onzas a libras"))
        assertTrue(Convert.units("40 oz")[0].sub.contains("2 LB 8 OZ"))
        assertEquals("2.5 POUNDS", conv("40oz")[0])
        assertEquals(listOf("0.0625".let { "0.06 POUNDS" }), conv("oz to lb"))
        assertEquals("2.27 KILOS", conv("5 libras")[0])
        assertEquals(listOf("236.6 MILLILITRES"), conv("8 oz to ml"))
        assertEquals(listOf("180.34 CENTIMETRES".let { "180.3 CENTIMETRES" }), conv("5'11 to cm"))
        assertEquals(listOf("180.3 CENTIMETRES"), conv("5 ft 11 in to cm"))
        assertEquals(listOf("2.83 KILOS"), conv("6 lb 4 oz to kg"))
        assertEquals(listOf("356 FAHRENHEIT"), conv("180 c"))
        assertEquals(listOf("-40 CELSIUS"), conv("-40 f"))
        assertEquals(listOf("25.4 CENTIMETRES"), conv("10 in to cm"))
        assertEquals(listOf("25.4 CENTIMETRES"), conv("10 in in cm"))
        assertEquals("2.76 POUNDS", conv("1.250 kg")[0])
        assertEquals(listOf("473.2 MILLILITRES"), conv("2 tazas en ml"))
        for (s in listOf("blender", "5 kg to cm", "10 min", "100 usd", "2+2", "maps to", "5 libras a euros")) assertEquals(s, emptyList<String>(), conv(s))
    }
}
