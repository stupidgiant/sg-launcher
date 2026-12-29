package app.stupidgiant.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.roundToInt

/** How long until the battery is full: the phone's own estimate, or ours when it doesn't give one. */
object Charge {
    /** [minutes] null = plugged in, but it's too early to say. */
    class Info(val full: Boolean, val minutes: Int?) {
        val left get() = minutes?.let { if (it >= 60) "${it / 60}H%02d".format(it % 60) else "${it}M" }
        fun at(now: LocalTime = LocalTime.now()) = minutes?.let { now.plusMinutes(it.toLong()).let { t -> "%02d:%02d".format(t.hour, t.minute) } }
    }

    /** Null while running on the battery. */
    val now = mutableStateOf<Info?>(null)
    private var amps = 0.0

    fun update(c: Context, i: Intent) {
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        if (!plugged) { amps = 0.0; now.value = null; return }
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100f / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        if (status == BatteryManager.BATTERY_STATUS_FULL || level >= 100f) { now.value = Info(true, 0); return }
        // plugged in without gaining (a weak port, or the phone holding at 80%): no promise to make
        if (status != BatteryManager.BATTERY_STATUS_CHARGING) { amps = 0.0; now.value = Info(false, null); return }
        val bm = c.getSystemService(BatteryManager::class.java)
        val own = runCatching { bm.computeChargeTimeRemaining() }.getOrDefault(-1L)
        now.value = Info(false, if (own > 0) (own / 60_000L).toInt().coerceAtLeast(1) else {
            val flow = abs(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW).toDouble()).let { if (it > 1e8) 0.0 else if (it < 20_000) it * 1000 else it }
            // the current jumps around: lean on what it has been
            amps = if (amps == 0.0) flow else amps * 0.7 + flow * 0.3
            guess(level, bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER).toDouble(), amps)
        })
    }

    /** From the charge in it now and the current going in (both micro). The last fifth goes in at under half speed. */
    internal fun guess(level: Float, charge: Double, flow: Double): Int? {
        if (level < 1f || charge <= 0 || flow < 50_000) return null
        val one = charge / level // one percent
        val quick = (80f - level).coerceAtLeast(0f) * one / flow
        val slow = (100f - maxOf(level, 80f)) * one / (flow * if (level < 80f) 0.45 else 0.8)
        return ((quick + slow) * 60).roundToInt().takeIf { it in 1..900 }
    }
}

/** The charging state, kept fresh while this is on screen. */
@Composable
internal fun rememberCharge(): Charge.Info? {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val r = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = Charge.update(ctx, i) }
        var up = false
        fun listen(on: Boolean) {
            if (on == up) return
            up = on
            if (on) ctx.registerReceiver(r, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { Charge.update(ctx, it) } else ctx.unregisterReceiver(r)
        }
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_START) listen(true) else if (e == Lifecycle.Event.ON_STOP) listen(false) }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); listen(false) }
    }
    return Charge.now.value
}
