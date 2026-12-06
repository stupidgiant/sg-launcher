package app.stupidgiant.launcher

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import org.json.JSONArray

internal fun personal(c: Context) = c.getSharedPreferences("personal", 0)

internal fun get(c: Context, key: String) = personal(c).getString(key, "").orEmpty()

internal fun save(c: Context, key: String, value: String) {
    personal(c).edit().putString(key, value).apply()
}

private val hiddenTasks = mutableStateOf<Boolean?>(null)

fun quiet(c: Context) = hiddenTasks.value ?: (get(c, "quiet") == "true")

fun toggleQuiet(c: Context) {
    hiddenTasks.value = !quiet(c)
    save(c, "quiet", hiddenTasks.value.toString())
}

private val sources =
    linkedMapOf(
        "ID" to ("Papers" to 0xFF8294AD),
        "SG" to ("Launcher" to 0xFFFF7635),
        "=" to ("Calculate / convert" to 0xFFFFCA24),
        "APP" to ("Apps" to 0xFFBBDE18),
        "PIN" to ("Pinterest" to 0xFFEC3053),
        "ART" to ("ArtStation" to 0xFF00CFEA),
        "MET" to ("Arts & Culture" to 0xFFAB6CFF),
        "PLAY" to ("Play Store" to 0xFF00CFAB),
        "SET" to ("System settings" to 0xFF94735D),
        "FILE" to ("Files / folders" to 0xFFEB49BD),
        "WEB" to ("Google" to 0xFF467BFF),
        "MAP" to ("Maps" to 0xFF31AC46),
    )

fun group(kind: String) =
    when (kind) {
        "DIR" -> "FILE"
        "FX",
        "TIME" -> "="
        else -> kind
    }

fun sourceColor(kind: String) = Color(sources[kind]?.second ?: 0xFF888888)

fun sourceOrder(c: Context) =
    (get(c, "order").split(",").filter { it in sources } + sources.keys).distinct()

fun history(c: Context): List<String> {
    val a = JSONArray(get(c, "history").ifEmpty { "[]" })
    return List(a.length()) { a.getString(it) }
}

@Composable
internal fun Strip(label: String, color: Color = C.Paper, action: () -> Unit) {
    Box(
        Modifier.fillMaxWidth()
            .background(if (LocalNight.current) C.Panel else color)
            .clickable(onClick = action)
            .padding(14.u())
    ) {
        Txt(label, FArchivo, 16, C.Ink)
    }
}

@Composable
fun PersonalScreen(page: Screen, go: (Screen) -> Unit) {
    val c = LocalContext.current
    val title =
        when (page) {
            Screen.Journal -> "JOURNAL"
            Screen.Rides -> "RIDES"
            Screen.Spend -> "SPEND"
            Screen.Order -> "FIND / ORDER"
            else -> "LOG"
        }
    Column(
        Modifier.fillMaxSize()
            .padding(horizontal = 6.u())
            .padding(top = 40.u(), bottom = 22.u())
            .padding(bottom = keyboardUnits().coerceAtLeast(0f).toInt().u()),
        verticalArrangement = Arrangement.spacedBy(4.u()),
    ) {
        Box(
            Modifier.fillMaxWidth()
                .background(
                    if (LocalNight.current) C.Panel
                    else if (page == Screen.Order) C.Cyan else C.Lime
                )
                .padding(10.u())
        ) {
            Txt(title, FAnton, 42, C.Ink)
        }
        when (page) {
            Screen.Order -> {
                var order by remember { mutableStateOf(sourceOrder(c)) }
                Strip("CLEAR RECENT SEARCHES") {
                    save(c, "history", "[]")
                    android.widget.Toast.makeText(c, "History cleared", 0).show()
                }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.u())) {
                    itemsIndexed(order) { i, key ->
                        Row(Modifier.background(if (LocalNight.current) C.Panel else C.Paper)) {
                            Box(Modifier.width(8.u()).height(50.u()).background(sourceColor(key)))
                            Box(Modifier.weight(1f).padding(12.u())) {
                                Txt("${i+1}  ${sources.getValue(key).first}", FArchivo, 15, C.Ink)
                            }
                            for (d in listOf(-1, 1)) Box(Modifier.width(52.u())) {
                                if (i + d in order.indices)
                                    Strip(if (d < 0) "↑" else "↓", C.Cyan) {
                                        order =
                                            order.toMutableList().apply { add(i + d, removeAt(i)) }
                                        save(c, "order", order.joinToString(","))
                                    }
                            }
                        }
                    }
                }
                Strip("SEARCH", C.Cyan) { go(Screen.Search) }
            }
            Screen.Journal -> {
                var date by remember { mutableStateOf(LocalDate.now()) }
                Strip("$date   /   CHANGE DATE") {
                    android.app
                        .DatePickerDialog(
                            c,
                            { _, y, m, d -> date = LocalDate.of(y, m + 1, d) },
                            date.year,
                            date.monthValue - 1,
                            date.dayOfMonth,
                        )
                        .show()
                }
                Txt("DAILY NOTE  /  SAVED ON THIS PHONE", FMono, 10, C.Paper)
                key(date) {
                    val id = "note$date"
                    var words by remember { mutableStateOf(get(c, id)) }
                    BasicTextField(
                        words,
                        {
                            words = it
                            save(c, id, it)
                        },
                        Modifier.fillMaxWidth()
                            .weight(1f)
                            .background(if (LocalNight.current) C.Panel else C.Paper)
                            .padding(14.u()),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(ink()),
                        textStyle = TextStyle(color = ink(), fontFamily = FMono, fontSize = 16.sp),
                    )
                }
            }
            Screen.Rides, Screen.Spend -> Box(Modifier.weight(1f)) { Ledger(c, page == Screen.Rides) }
            else ->
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.u()),
                ) {
                    Strip("01    JOURNAL", C.Cyan) { go(Screen.Journal) }
                    Strip("02    SPEND", C.Orange) { go(Screen.Spend) }
                    Strip(if (quiet(c)) "SHOW TO-DOS" else "HIDE TO-DOS") { toggleQuiet(c) }
                    FolderControls(c)
                    Strip("SEARCH ORDER") { go(Screen.Order) }
                }
        }
        val child = page == Screen.Journal || page == Screen.Spend
        if (page == Screen.Rides) Strip("◀ PAGE 02") { go(Screen.Home2) }
        else if (page == Screen.Personal) Strip("◀ TODAY") { go(Screen.Today) }
        else Strip(if (child) "◀ LOG" else "◀ HOME") { go(if (child) Screen.Personal else Screen.Home) }
    }
}
