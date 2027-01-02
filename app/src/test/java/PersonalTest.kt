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

class BankTest {
    private val credit = """
 Logo BAC Credomatic
BAC Credomatic Informa:

MASTERCARD 0000

Estimado cliente, notificamos que se ha realizado la siguiente
transacción con su tarjeta. A continuación el detalle de la misma.

Detalles del movimiento:

Comercio

Monto

MUSTIKA PEREMARKET ISE

EUR 24.22

Horario

2026/12/12-12:38:26

Tipo de compra

Estado

Tarjeta Presente

Aprobada
"""
    private val debitDeclined = """
BAC informa

Estimado cliente, notificamos que se ha realizado la siguiente
transacción con su tarjeta de Débito a nombre

JUAN PEREZ

Detalles del movimiento:

Comercio

Monto

V-Munamagi

EUR 46

Horario

2026/12/11-06:01:06

Tipo de Compra

Estado

Tarjeta Presente

Denegada por fondos insuficientes
"""

    @org.junit.Test fun readsACreditCardEmail() {
        val t = app.stupidgiant.launcher.Bank.parse(credit)!!
        org.junit.Assert.assertEquals("MASTERCARD 0000", t.card)
        org.junit.Assert.assertEquals("MUSTIKA PEREMARKET ISE", t.merchant)
        org.junit.Assert.assertEquals(24.22, t.amount, 0.001)
        org.junit.Assert.assertEquals("EUR", t.currency)
        org.junit.Assert.assertEquals(java.time.Instant.parse("2026-12-12T18:38:26Z"), t.at)
        org.junit.Assert.assertTrue(t.approved)
    }

    @org.junit.Test fun declinedDebitIsNotApproved() {
        val t = app.stupidgiant.launcher.Bank.parse(debitDeclined)!!
        org.junit.Assert.assertEquals("DEBIT", t.card)
        org.junit.Assert.assertEquals(46.0, t.amount, 0.001)
        org.junit.Assert.assertFalse(t.approved)
    }

    @org.junit.Test fun lempirasAndRides() {
        val t = app.stupidgiant.launcher.Bank.parse(credit.replace("EUR 24.22", "L 1,250.00").replace("MUSTIKA PEREMARKET ISE", "UBR* PENDING.UBER.COM"))!!
        org.junit.Assert.assertEquals("HNL", t.currency)
        org.junit.Assert.assertEquals(1250.0, t.amount, 0.001)
        org.junit.Assert.assertEquals("Uber", app.stupidgiant.launcher.Bank.ride(t.merchant))
        org.junit.Assert.assertNull(app.stupidgiant.launcher.Bank.ride("UBER EATS"))
        org.junit.Assert.assertNull(app.stupidgiant.launcher.Bank.parse("Código BAC se activó con éxito"))
    }

    @org.junit.Test fun cardRowsRoundTrip() {
        val rows = listOf(app.stupidgiant.launcher.Expense("bill/1797100706123", java.time.LocalDate.of(2026, 12, 12), false, "MUSTIKA PEREMARKET ISE", 2422, card = true))
        val note = app.stupidgiant.launcher.SpendNotes.render(java.time.YearMonth.of(2026, 12), rows)
        org.junit.Assert.assertTrue(note.contains("expense · card"))
        org.junit.Assert.assertEquals(rows, app.stupidgiant.launcher.SpendNotes.parse(note))
    }
}

class JournalLinesTest {
    private val at = java.time.LocalTime.of(14, 32)

    @org.junit.Test fun firstWordsGetTheHour() {
        org.junit.Assert.assertEquals("- 14:32 hello", app.stupidgiant.launcher.JournalLines.onType("", "hello", at))
    }

    @org.junit.Test fun enterStartsTheNextStampedLine() {
        val old = "- 14:30 a"
        org.junit.Assert.assertEquals("- 14:30 a\n- 14:32 ", app.stupidgiant.launcher.JournalLines.onType(old, old + "\n", at))
    }

    @org.junit.Test fun enterOnABareStampEndsTheList() {
        val old = "- 14:30 a\n- 14:31 "
        org.junit.Assert.assertEquals("- 14:30 a\n", app.stupidgiant.launcher.JournalLines.onType(old, old + "\n", at))
    }

    @org.junit.Test fun linesSplitIntoHourAndText() {
        val e = app.stupidgiant.launcher.JournalLines.entries("- 9:05 coffee\nplain line\n")
        org.junit.Assert.assertEquals("09:05", e[0].time)
        org.junit.Assert.assertEquals("coffee", e[0].text)
        org.junit.Assert.assertNull(e[1].time)
    }

    @org.junit.Test fun addAppendsAStampedLine() {
        org.junit.Assert.assertEquals("- 14:30 a\n- 14:32 b", app.stupidgiant.launcher.JournalLines.add("- 14:30 a\n", "b", at))
    }

    @org.junit.Test fun pcAndPhoneBothWrote() {
        val base = "- 09:00 coffee\n- 12:00 lunch"
        fun m(mine: String, theirs: String) = app.stupidgiant.launcher.JournalNote.merge(base, mine, theirs)
        // the PC's line lands at its hour, ours stays
        org.junit.Assert.assertEquals("- 09:00 coffee\n- 10:30 render\n- 12:00 lunch\n- 14:00 walk", m("$base\n- 14:00 walk", "- 09:00 coffee\n- 10:30 render\n- 12:00 lunch"))
        org.junit.Assert.assertEquals("$base\n- 14:00 walk\n- 15:00 scan", m("$base\n- 14:00 walk", "$base\n- 15:00 scan"))
        // only one side wrote
        org.junit.Assert.assertEquals("$base\nfree text", m(base, "$base\nfree text"))
        org.junit.Assert.assertEquals("$base\n- 14:00 ", m("$base\n- 14:00 ", base))
        // removed there, untouched here: stays removed; the line being typed isn't lost
        org.junit.Assert.assertEquals("- 09:00 coffee\n- 14:00 wa", m("$base\n- 14:00 wa", "- 09:00 coffee"))
    }

    @org.junit.Test fun todaysPiece() {
        val d = java.time.LocalDate.of(2027, 1, 2); val want = setOf(d); val old = d.minusDays(9)
        fun n(name: String, at: java.time.LocalDate, downloads: Boolean, deep: Boolean = false) = app.stupidgiant.launcher.TodayRender.counts(name, at, want, downloads, deep)
        // Downloads: anything that arrived today, or is named after today
        org.junit.Assert.assertTrue(n("pole loop.mp4", d, true))
        org.junit.Assert.assertTrue(n("01.01.27 - pole.mp4", d, true))
        org.junit.Assert.assertTrue(n("01.02.27 - pole.mp4", old, true))
        org.junit.Assert.assertFalse(n("pole loop.mp4", old, true))
        // a folder inside Downloads (Telegram and the like): dated names only
        org.junit.Assert.assertFalse(n("meme.mp4", d, true, true))
        org.junit.Assert.assertTrue(n("01.02.27 pole.mp4", d, true, true))
        // the Everydays folder: an old piece that was synced again isn't today's
        org.junit.Assert.assertFalse(n("11.16.26 - pole.png", d, false))
        org.junit.Assert.assertTrue(n("pole.png", d, false))
        fun f(name: String, video: Boolean, at: Long) = app.stupidgiant.launcher.TodayRender.Found(java.io.File(name), video, at)
        org.junit.Assert.assertEquals("01.02.27 a.mp4", app.stupidgiant.launcher.TodayRender.best(listOf(f("01.02.27 a.png", false, 9), f("meme.mp4", true, 8), f("01.02.27 a.mp4", true, 1)), want)?.file?.name)
    }

    @org.junit.Test fun chargeGuess() {
        // 50% of a 5400 mAh battery, 3 A going in
        val t = app.stupidgiant.launcher.Charge.guess(50f, 2_700_000.0, 3_000_000.0)!!
        org.junit.Assert.assertTrue("$t", t in 70..90)
        org.junit.Assert.assertNull(app.stupidgiant.launcher.Charge.guess(50f, 2_700_000.0, 0.0))
        org.junit.Assert.assertNull(app.stupidgiant.launcher.Charge.guess(50f, 0.0, 3_000_000.0))
    }

    @org.junit.Test fun bacLink() {
        val saved = "https://script.google.com/macros/s/AAA/dev?key=k1"
        val exec = "https://script.google.com/macros/s/BBB/exec"
        org.junit.Assert.assertTrue(Bank.isTest(saved))
        org.junit.Assert.assertNull(Bank.link(saved, ""))
        org.junit.Assert.assertEquals("$exec?key=k1", Bank.link(" $exec\n", saved))
        org.junit.Assert.assertEquals("$exec?key=k2", Bank.link("$exec?key=k2", saved))
        org.junit.Assert.assertNull(Bank.link(exec, ""))
        org.junit.Assert.assertNull(Bank.link("hello", saved))
    }
}
