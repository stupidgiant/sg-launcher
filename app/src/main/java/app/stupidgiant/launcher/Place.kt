package app.stupidgiant.launcher

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Where you were today, written into the daily note's frontmatter when the launcher opens:
 *   location: [40.48012, -3.62041]   ← the format Obsidian Map View reads, so days show on the map
 *   place: Valdebebas, Madrid        ← readable name, when the phone can look it up
 * The first spot of the day sticks; it's never overwritten. Everything stays on the phone and in the vault.
 */
object Place {
    private val io = Executors.newSingleThreadExecutor()
    /** Callbacks land here, not on io, which is busy waiting for them. */
    private val cb = Executors.newSingleThreadExecutor()

    fun granted(c: Context) =
        c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Safe to call on every resume: it does nothing once today already has a location and a place. */
    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var lastTry = 0L

    fun stamp(c: Context) {
        val app = c.applicationContext
        if (!busy.compareAndSet(false, true)) return
        io.execute {
            try {
                val root = Vault.root(app) ?: return@execute
                val today = LocalDate.now()
                val f = Vault.daily(root, today, create = true) ?: return@execute
                Vault.ensureTodo(f)
                if (!granted(app)) return@execute
                val fm = Habits.read(f)
                val have = fm["location"].orEmpty().trim()
                if (have.isNotEmpty() && fm["place"].orEmpty().isNotBlank()) return@execute

                val coords: Pair<Double, Double> = if (have.isNotEmpty()) {
                    parse(have) ?: return@execute
                } else {
                    // no fix: wait 10 min before asking the GPS again, so opening the launcher stays light
                    if (System.currentTimeMillis() - lastTry < 10 * 60_000L) return@execute
                    lastTry = System.currentTimeMillis()
                    val loc = fix(app) ?: return@execute
                    val p = loc.latitude to loc.longitude
                    Habits.set(f, "location", "[%.5f, %.5f]".format(Locale.US, p.first, p.second))
                    p
                }
                // the name needs the internet; if it fails now it's tried again next time
                name(app, coords)?.let { Habits.set(f, "place", it) }
            } catch (_: Exception) {
            } finally { busy.set(false) }
        }
    }

    private fun parse(s: String): Pair<Double, Double>? {
        val n = Regex("""-?\d+(\.\d+)?""").findAll(s).map { it.value.toDouble() }.toList()
        return if (n.size >= 2) n[0] to n[1] else null
    }

    /** A fresh fix if one comes within 15 s, else the freshest the phone already has (under 6 h old). */
    @Suppress("MissingPermission")
    private fun fix(c: Context): Location? {
        val lm = c.getSystemService(LocationManager::class.java) ?: return null
        val providers = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        for (p in providers) {
            var got: Location? = null
            val latch = CountDownLatch(1)
            val cancel = CancellationSignal()
            try {
                lm.getCurrentLocation(p, cancel, cb) { got = it; latch.countDown() }
                if (!latch.await(15, TimeUnit.SECONDS)) cancel.cancel()
            } catch (_: Exception) {}
            got?.let { return it }
        }
        val cutoff = System.currentTimeMillis() - 6 * 3600_000L
        return providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .filter { it.time > cutoff }
            .maxByOrNull { it.time }
    }

    /** "Valdebebas, Madrid" — neighbourhood (or street) plus town. */
    private fun name(c: Context, p: Pair<Double, Double>): String? {
        if (!Geocoder.isPresent()) return null
        var out: String? = null
        try {
            val g = Geocoder(c, Locale.getDefault())
            fun pick(a: android.location.Address?) = a?.let {
                val near = it.subLocality ?: it.thoroughfare ?: it.featureName
                val town = it.locality ?: it.subAdminArea ?: it.adminArea
                listOfNotNull(near, town).distinct().joinToString(", ").ifBlank { null }
            }
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                val latch = CountDownLatch(1)
                g.getFromLocation(p.first, p.second, 1, object : Geocoder.GeocodeListener {
                    override fun onGeocode(list: MutableList<android.location.Address>) { out = pick(list.firstOrNull()); latch.countDown() }
                    override fun onError(errorMessage: String?) { latch.countDown() }
                })
                latch.await(10, TimeUnit.SECONDS)
            } else {
                @Suppress("DEPRECATION")
                out = pick(g.getFromLocation(p.first, p.second, 1)?.firstOrNull())
            }
        } catch (_: Exception) {}
        return out?.replace(":", " ")
    }
}
