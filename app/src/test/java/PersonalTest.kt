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

class UsageTest {
    private val R = android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED
    private val P = android.app.usage.UsageEvents.Event.ACTIVITY_PAUSED
    private val S = android.app.usage.UsageEvents.Event.ACTIVITY_STOPPED
    private val OFF = android.app.usage.UsageEvents.Event.SCREEN_NON_INTERACTIVE
    private fun ev(p: String, c: String, t: Int, at: Long) = app.stupidgiant.launcher.Usage.Ev(p, c, t, at)

    @org.junit.Test fun countsOnlyTimeOnScreen() {
        val out = app.stupidgiant.launcher.Usage.foreground(
            start = 0, now = 1000,
            events = sequenceOf(
                ev("ig", "Main", P, 100),            // open since before the start: 100
                ev("ig", "Main", S, 110),
                ev("wa", "A", R, 200), ev("wa", "B", R, 250), ev("wa", "A", P, 260), ev("wa", "B", P, 300), // 100
                ev("yt", "Main", R, 400), ev(" ", "", OFF, 450),   // screen off: 50
                ev("yt", "Main", R, 900),                          // still open at now: 100
            ),
        )
        org.junit.Assert.assertEquals(mapOf("ig" to 100L, "wa" to 100L, "yt" to 150L), out)
    }
}

class ReceiptTest {
    private fun l(t: String, top: Int, left: Int = 0) = app.stupidgiant.launcher.Receipt.Line(t, top, top + 20, left)

    @org.junit.Test fun polishReceiptTakesSumaNotTax() {
        val f = app.stupidgiant.launcher.Receipt.parse(listOf(
            l("ŻABKA POLSKA", 0), l("08.12.2026 12:31", 30),
            l("Woda 1,5L", 60), l("3,49", 60, 300),
            l("SUMA PTU", 120), l("1,12", 120, 300),
            l("SUMA PLN", 150), l("14,97", 150, 300),
        ))!!
        org.junit.Assert.assertEquals(14.97, f.amount, 0.001)
        org.junit.Assert.assertEquals("PLN", f.currency)
        org.junit.Assert.assertEquals("Żabka Polska", f.shop)
    }

    @org.junit.Test fun noTotalWordFallsBackToBiggestAmount() {
        val f = app.stupidgiant.launcher.Receipt.parse(listOf(l("Cafe Rio", 0), l("2 x 2.50", 30), l("5.00 €", 60)))!!
        org.junit.Assert.assertEquals(5.0, f.amount, 0.001)
        org.junit.Assert.assertEquals("EUR", f.currency)
    }
}

class JournalNoteTest {
    private val note = "---\ntags:\n  - daily/log\n---\n\n\n# Journal\n---\nWednesday, December 9th, 2026\n#### To-do\n- [ ] milk\n"

    @org.junit.Test fun writesUnderJournalBeforeTheTodoList() {
        val out = app.stupidgiant.launcher.JournalNote.put(note, "Went to Tallinn old town.\nCold.")
        org.junit.Assert.assertEquals(
            "---\ntags:\n  - daily/log\n---\n\n\n# Journal\n---\nWednesday, December 9th, 2026\nWent to Tallinn old town.\nCold.\n\n#### To-do\n- [ ] milk\n",
            out,
        )
        org.junit.Assert.assertEquals("Went to Tallinn old town.\nCold.", app.stupidgiant.launcher.JournalNote.section(out))
        // writing again replaces, doesn't stack
        val again = app.stupidgiant.launcher.JournalNote.put(out, "Only this.")
        org.junit.Assert.assertEquals("Only this.", app.stupidgiant.launcher.JournalNote.section(again))
        org.junit.Assert.assertTrue(again.contains("#### To-do\n- [ ] milk"))
    }

    @org.junit.Test fun noteWithoutJournalHeadingGetsOne() {
        val out = app.stupidgiant.launcher.JournalNote.put("#### To-do\n- [ ] x\n", "Hi")
        org.junit.Assert.assertEquals("#### To-do\n- [ ] x\n\n#### Journal\nHi\n", out)
    }
}

class SpendNotesTest {
    @org.junit.Test fun roundTripsAMonth() {
        val rows = listOf(
            app.stupidgiant.launcher.Expense("bill/1765281060000", java.time.LocalDate.of(2026, 12, 9), false, "Żabka · 14.97 PLN", 352),
            app.stupidgiant.launcher.Expense("bill/1765290000000", java.time.LocalDate.of(2026, 12, 9), true, "Uber", 1240),
        )
        val note = app.stupidgiant.launcher.SpendNotes.render(java.time.YearMonth.of(2026, 12), rows)
        org.junit.Assert.assertTrue(note.contains("total: 15.92"))
        org.junit.Assert.assertEquals(rows.toSet(), app.stupidgiant.launcher.SpendNotes.parse(note).toSet())
    }
}
