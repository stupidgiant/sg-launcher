package app.stupidgiant.launcher

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class PersonalTest {
    @Test
    fun amounts() {
        assertEquals(1250L, cents("12,50")!!)
        assertEquals(5L, cents("0.05")!!)
        for (s in listOf("-2", "1.005", "NaN", "1,000.45", "")) assertNull(cents(s))
    }

    @Test
    fun weekRollover() {
        val start = LocalDate.of(2026, 12, 28)
        assertEquals(start, monday(start.plusDays(6)))
        assertEquals(start.plusDays(7), monday(start.plusDays(7)))
    }

    @Test
    fun filenames() {
        val d = LocalDate.of(2026, 11, 16)
        assertEquals(d, renderDate("11.16.26 render.jpg"))
        assertEquals(d, renderDate("2026-11-16.png"))
        assertNull(renderDate("02.30.26.jpg"))
        assertNull(renderDate("cover.png"))
    }
}
