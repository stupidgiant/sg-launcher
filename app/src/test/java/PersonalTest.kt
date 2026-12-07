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

class RefLinkTest {
    @org.junit.Test fun firstLinkMakesItsOwnSection() {
        val out = app.stupidgiant.launcher.Refs.linkUnderRef("#### To-do\n- [ ] x\n", "- 10:00 [[A]]")
        org.junit.Assert.assertEquals("#### To-do\n- [ ] x\n\n#### REF\n- 10:00 [[A]]\n", out)
    }

    @org.junit.Test fun laterLinksStayInTheRefSection() {
        val out = app.stupidgiant.launcher.Refs.linkUnderRef("#### REF\n- 10:00 [[A]]\n\n#### To-do\n- [ ] x\n", "- 11:00 [[B]]")
        org.junit.Assert.assertEquals("#### REF\n- 10:00 [[A]]\n- 11:00 [[B]]\n\n#### To-do\n- [ ] x\n", out)
    }
}
