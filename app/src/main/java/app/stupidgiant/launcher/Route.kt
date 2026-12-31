package app.stupidgiant.launcher

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.media.AudioDeviceInfo
import android.media.MediaRoute2Info
import android.media.MediaRouter2
import android.media.RouteDiscoveryPreference
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.delay

/**
 * Moving the sound of other apps, the official way (Android 15+): "Change media output", a permission
 * Android only hands to apps that look after a watch or band. With it nothing of the phone's shows;
 * without it [Robot.sound] presses the phone's own list behind the curtain.
 */
internal object Route {
    private var router: Any? = null
    private var of = ""

    fun able(c: Context) = Build.VERSION.SDK_INT >= 35 && Api35.get(c, "android") != null

    /** True once the sound is really there. */
    suspend fun move(c: Context, o: Audio.Out): Boolean {
        if (Build.VERSION.SDK_INT < 35) return false
        for (pkg in listOfNotNull(playingApp(c), "android").distinct()) {
            val r = Api35.get(c, pkg) ?: continue
            var asked = false
            repeat(14) {
                if (!asked) asked = Api35.go(r, o)
                delay(150)
                if (Audio.isAt(Audio.current(c), o)) return true
            }
        }
        return false
    }

    @RequiresApi(35)
    private object Api35 {
        private val cb = object : MediaRouter2.RouteCallback() {}

        fun get(c: Context, pkg: String): MediaRouter2? {
            if (of == pkg) (router as? MediaRouter2)?.let { return it }
            return try {
                val app = c.applicationContext
                val r = MediaRouter2.getInstance(app, pkg, app.mainExecutor) { router = null; of = "" }
                (router as? MediaRouter2)?.let { old -> runCatching { old.unregisterRouteCallback(cb) } }
                r.registerRouteCallback(app.mainExecutor, cb, RouteDiscoveryPreference.Builder(listOf(MediaRoute2Info.FEATURE_LIVE_AUDIO), false).build())
                router = r; of = pkg
                r
            } catch (_: Throwable) { null }
        }

        fun go(r: MediaRouter2, o: Audio.Out): Boolean = try {
            val sys = r.systemController
            val to = (sys.transferableRoutes + sys.selectableRoutes + r.routes).firstOrNull { fits(it, o) }
            if (to != null) { r.transferTo(to); true } else false
        } catch (_: Throwable) { false }

        private fun fits(m: MediaRoute2Info, o: Audio.Out) = when (o.kind) {
            "PHONE" -> m.type == MediaRoute2Info.TYPE_BUILTIN_SPEAKER
            "BLUETOOTH" -> m.name.toString().equals(o.name, true)
            else -> m.type == o.type || m.name.toString().equals(o.name, true)
        }
    }
}

/** Asks for it, once: link one paired device as "watch", then the switch itself. */
class SoundPermit : ComponentActivity() {
    private val page = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { if (it.resultCode == RESULT_OK) next() else finish() }
    private var asked = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT < 35) { finish(); return }
        if (b == null) link()
    }

    @RequiresApi(35)
    private fun link() {
        val cdm = getSystemService(CompanionDeviceManager::class.java)
        if (cdm == null) { sorry(); return }
        if (runCatching { cdm.myAssociations.isNotEmpty() }.getOrDefault(false)) { next(); return }
        val d = Bt.bonded(this).let { l -> l.firstOrNull { Bt.name(it).lowercase().let { n -> "band" in n || "watch" in n } } ?: l.firstOrNull() }
        if (d == null) { Toast.makeText(this, "Pair a Bluetooth device first", Toast.LENGTH_LONG).show(); finish(); return }
        try {
            cdm.associate(
                AssociationRequest.Builder().setDeviceProfile(AssociationRequest.DEVICE_PROFILE_WATCH).setSingleDevice(true)
                    .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(d.address).build()).build(),
                mainExecutor,
                object : CompanionDeviceManager.Callback() {
                    override fun onAssociationPending(s: IntentSender) { try { page.launch(IntentSenderRequest.Builder(s).build()) } catch (_: Exception) { sorry() } }
                    override fun onAssociationCreated(i: AssociationInfo) { }
                    override fun onFailure(e: CharSequence?) { sorry() }
                },
            )
        } catch (_: Exception) { sorry() }
    }

    private fun next() {
        if (Route.able(this) || asked) { done(); return }
        asked = true
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_MEDIA_ROUTING_CONTROL, Uri.parse("package:$packageName")))
        } catch (_: Exception) { sorry() }
    }

    override fun onRestart() { super.onRestart(); if (asked) done() }

    private fun done() {
        Toast.makeText(this, if (Route.able(this)) "Sound is ours now" else "Not allowed yet. The helper keeps doing it", Toast.LENGTH_LONG).show()
        finish()
    }

    private fun sorry() {
        if (isFinishing) return
        Toast.makeText(this, "This phone won't allow it. The helper keeps doing it", Toast.LENGTH_LONG).show()
        finish()
    }
}

/** Looking for new Bluetooth devices and pairing with them, without the phone's page. */
@android.annotation.SuppressLint("MissingPermission")
internal object Bt {
    class Found(val device: BluetoothDevice?, val name: String, val state: String)

    val found = mutableStateOf<List<Found>>(emptyList())
    private var ear: BroadcastReceiver? = null

    fun adapter(c: Context): BluetoothAdapter? = c.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
    fun name(d: BluetoothDevice) = runCatching { d.name }.getOrNull() ?: d.address
    fun bonded(c: Context): List<BluetoothDevice> = runCatching { adapter(c)?.bondedDevices?.toList() }.getOrNull() ?: emptyList()
    fun sounds(d: BluetoothDevice) = runCatching { d.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO }.getOrDefault(false)
    fun canScan(c: Context) = androidx.core.content.ContextCompat.checkSelfPermission(c, android.Manifest.permission.BLUETOOTH_SCAN) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun put(d: BluetoothDevice, state: String) {
        val f = Found(d, name(d), state)
        val at = found.value.indexOfFirst { it.device?.address == d.address }
        found.value = if (at < 0) found.value + f else found.value.toMutableList().also { it[at] = f }
    }

    fun look(c: Context) {
        stop(c)
        found.value = emptyList()
        val app = c.applicationContext
        val r = object : BroadcastReceiver() {
            override fun onReceive(x: Context, i: Intent) {
                @Suppress("DEPRECATION")
                val d = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                if (i.action == BluetoothDevice.ACTION_FOUND) {
                    // the ones without a name are other people's beacons
                    if (runCatching { d.name }.getOrNull().isNullOrBlank() || d.bondState == BluetoothDevice.BOND_BONDED) return
                    if (found.value.none { it.device?.address == d.address }) put(d, "TAP TO PAIR")
                } else if (found.value.any { it.device?.address == d.address }) when (i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, 0)) {
                    BluetoothDevice.BOND_BONDING -> put(d, "PAIRING…")
                    BluetoothDevice.BOND_BONDED -> put(d, "PAIRED ●")
                    BluetoothDevice.BOND_NONE -> put(d, "DIDN'T PAIR · TRY AGAIN")
                }
            }
        }
        val f = IntentFilter(BluetoothDevice.ACTION_FOUND).apply { addAction(BluetoothDevice.ACTION_NAME_CHANGED); addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED) }
        try {
            androidx.core.content.ContextCompat.registerReceiver(app, r, f, androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
            ear = r
            adapter(c)?.startDiscovery()
        } catch (_: Exception) {}
    }

    fun pair(c: Context, d: BluetoothDevice) {
        // looking and pairing at the same time makes pairing fail
        try { adapter(c)?.cancelDiscovery(); if (!d.createBond()) put(d, "DIDN'T PAIR · TRY AGAIN") } catch (_: Exception) {}
    }

    fun stop(c: Context) {
        ear?.let { r -> runCatching { c.applicationContext.unregisterReceiver(r) } }
        ear = null
        runCatching { adapter(c)?.cancelDiscovery() }
    }
}

/** The switches Android shows an app but won't let it touch: the helper presses them for us. */
internal object Flip {
    class One(
        val name: String, val jp: String, val page: String, val labels: List<String>,
        /** May press the page's top switch when no row has the name. */
        val top: Boolean = false,
        val on: (Context) -> Boolean?,
    )

    val all = mapOf(
        "bt" to One("BLUETOOTH", "接続", Settings.ACTION_BLUETOOTH_SETTINGS, listOf("bluetooth"), true) { Sys.bt(it) },
        "data" to One("DATA", "通信", Settings.ACTION_DATA_ROAMING_SETTINGS, listOf("mobile data", "datos móviles", "datos moviles", "use mobile data", "usar datos")) { c ->
            runCatching { c.getSystemService(android.telephony.TelephonyManager::class.java).isDataEnabled }.getOrNull()
        },
        "hotspot" to One("HOTSPOT", "共有", "android.settings.TETHER_SETTINGS", listOf("portable hotspot", "wi-fi hotspot", "zona wi-fi", "zona wifi", "punto de acceso", "hotspot")) { c ->
            runCatching { c.getSystemService(android.net.wifi.WifiManager::class.java).let { it.javaClass.getMethod("isWifiApEnabled").invoke(it) as Boolean } }.getOrNull()
        },
        "plane" to One("PLANE", "飛行", Settings.ACTION_AIRPLANE_MODE_SETTINGS, listOf("airplane mode", "aeroplane mode", "modo avión", "modo avion", "modo de avión")) {
            Settings.Global.getInt(it.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        },
        "gps" to One("GPS", "位置", Settings.ACTION_LOCATION_SOURCE_SETTINGS, listOf("location access", "use location", "acceso a la ubicación", "usar ubicación", "usar la ubicación", "location", "ubicación")) { c ->
            runCatching { c.getSystemService(android.location.LocationManager::class.java).isLocationEnabled }.getOrNull()
        },
        "nfc" to One("NFC", "決済", Settings.ACTION_NFC_SETTINGS, listOf("nfc", "use nfc", "usar nfc")) { c ->
            runCatching { android.nfc.NfcAdapter.getDefaultAdapter(c)?.isEnabled }.getOrNull()
        },
    )

    fun go(c: Context, id: String) {
        if (id == "wifi") { if (LockService.instance != null) Robot.flipWifi(c) else Sys.open(c, Settings.Panel.ACTION_WIFI); return }
        val one = all[id] ?: return
        if (LockService.instance != null) Robot.flip(c, one) else Sys.open(c, one.page)
    }
}
