package app.stupidgiant.launcher

import android.app.AlertDialog
import android.content.Context
import android.widget.EditText
import android.widget.LinearLayout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import java.math.BigDecimal
import java.time.LocalDate
import org.json.JSONObject

private val rides = mapOf("com.ubercab" to "Uber", "com.cabify.rider" to "Cabify")
private val revision = mutableIntStateOf(0)

private data class Expense(
    val id: String,
    val date: LocalDate,
    val ride: Boolean,
    val label: String,
    val amount: Long,
)

private fun entries(c: Context) =
    personal(c)
        .all
        .filterKeys { it.startsWith("bill/") }
        .map { (key, v) ->
            val j = JSONObject(v.toString())
            Expense(
                key,
                LocalDate.parse(j.getString("date")),
                j.getBoolean("ride"),
                j.getString("label"),
                j.getLong("amount"),
            )
        }
        .sortedByDescending { it.id }

internal fun monday(day: LocalDate) = day.minusDays(day.dayOfWeek.value - 1L)

private fun List<Expense>.week() = filter { monday(it.date) == monday(LocalDate.now()) }

private fun List<Expense>.rideTotal() = filter { it.ride }.sumOf { it.amount }

private fun limit(c: Context) = get(c, "rideLimit").toLongOrNull() ?: 0L

private fun money(n: Long) = BigDecimal.valueOf(n, 2).toPlainString()

internal fun cents(s: String): Long? =
    if (s.matches(Regex("[0-9]{1,8}([.,][0-9]{1,2})?")))
        BigDecimal(s.replace(',', '.')).movePointRight(2).longValueExact()
    else null

fun rideGate(c: Context, pkg: String, open: () -> Unit) {
    val name = rides[pkg]
    if (name == null || limit(c) == 0L) {
        open()
        return
    }
    val left = limit(c) - entries(c).week().rideTotal()
    if (left <= 0) {
        AlertDialog.Builder(c)
            .setTitle("Ride budget reached")
            .setMessage("Resets Monday. Emergency opens $name once. Log the fare later.")
            .setPositiveButton("Emergency") { _, _ -> open() }
            .setNegativeButton("Cancel", null)
            .show()
    } else bill(c, true, provider = name, open = open)
}

private fun bill(
    c: Context,
    ride: Boolean,
    old: Expense? = null,
    cap: Boolean = false,
    provider: String = "",
    open: (() -> Unit)? = null,
) {
    val form = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    val label =
        EditText(c).apply {
            setSingleLine()
            hint = "Description"
            setText(old?.label ?: provider)
        }
    if (!cap) form.addView(label)
    val cost =
        EditText(c).apply {
            hint = "Amount in EUR"
            keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789.,")
            if (old != null || cap) setText(money(old?.amount ?: limit(c)))
            setSelectAllOnFocus(true)
        }
    form.addView(cost)
    val dialog =
        AlertDialog.Builder(c)
            .setTitle(
                when {
                    cap -> "Weekly ride cap · 0 disables"
                    open != null -> "€${money(limit(c)-entries(c).week().rideTotal())} left"
                    ride -> "Ride"
                    else -> "Expense"
                }
            )
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton(if (open != null) "Log + open" else "Save", null)
    if (open != null)
        dialog
            .setMessage(
                "Enter an estimate. Edit or remove it in Spend later. Emergency skips logging once."
            )
            .setNeutralButton("Emergency") { _, _ -> open() }
    if (old != null)
        dialog.setNeutralButton("Remove") { _, _ ->
            AlertDialog.Builder(c)
                .setTitle("Remove this expense?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove") { _, _ ->
                    personal(c).edit().remove(old.id).apply()
                    revision.intValue++
                }
                .show()
        }
    val shown = dialog.show()
    shown.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val n = cents(cost.text.toString())
        if (n == null || (!cap && n == 0L)) {
            cost.error = "Enter an amount like 12.50"
            return@setOnClickListener
        }
        if (open != null && n > limit(c) - entries(c).week().rideTotal()) {
            cost.error = "Over this week's limit"
            return@setOnClickListener
        }
        if (cap) save(c, "rideLimit", n.toString())
        else {
            val j =
                JSONObject()
                    .put("date", (old?.date ?: LocalDate.now()).toString())
                    .put("ride", ride)
                    .put("amount", n)
                    .put(
                        "label",
                        label.text.toString().trim().ifEmpty { if (ride) "Ride" else "Expense" },
                    )
            save(c, old?.id ?: "bill/${System.currentTimeMillis()}", j.toString())
        }
        revision.intValue++
        shown.dismiss()
        open?.invoke()
    }
}

@Composable
fun Ledger(c: Context, ridesOnly: Boolean) {
    val all = remember(revision.intValue, ridesOnly) { entries(c).filter { !ridesOnly || it.ride } }
    val week = all.week()
    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.u())) {
        item {
            Txt(
                "SINCE ${monday(LocalDate.now())}   €${money(week.sumOf { it.amount })}",
                FMono,
                15,
                C.Paper,
            )
        }
        if (ridesOnly) {
            rides.forEach { (pkg, name) ->
                item {
                    Strip(name.uppercase(), if (name == "Uber") C.Paper else C.Cyan) {
                        if (!Apps.launchPkg(c, pkg)) openPlay(c, name)
                    }
                }
            }
            item {
                Strip(
                    "RIDES €${money(week.rideTotal())} / ${if(limit(c)==0L) "SET CAP" else "€"+money(limit(c))+"  · EDIT"}",
                    C.Orange,
                ) {
                    bill(c, true, cap = true)
                }
            }
            item { Txt("UBER + CABIFY / SG LAUNCHES / MANUAL EUR", FMono, 10, C.Paper) }
        } else item { Strip("+ EXPENSE", C.Lime) { bill(c, false) } }
        item { Strip("+ RIDE", C.Cyan) { bill(c, true) } }
        items(all) { e ->
            Strip(
                "${e.date}   €${money(e.amount)}   ${e.label.take(16)}",
                if (e.ride) C.Cyan else C.Paper,
            ) {
                bill(c, e.ride, e)
            }
        }
    }
}
