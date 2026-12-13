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
}
