package app.stupidgiant.launcher

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/** One album from the collection playlist. [year] is the first four characters of the release date. */
data class Album(
    val id: String,
    val name: String,
    val artist: String,
    val artistId: String,
    val year: String,
    val cover: String?,
    /** When it went into the collection playlist (ISO time from Spotify); "" if unknown. */
    val added: String = "",
)

data class NowPlaying(
    val title: String, val artist: String, val albumId: String?, val playing: Boolean,
    /** The cover Spotify itself hands over (works offline); the wall falls back to its own covers. */
    val art: ImageBitmap? = null,
)

/**
 * Spotify, through the Web API only (no SDK): PKCE login in the browser, the collection
 * playlist synced to a local cache (covers too, so the wall works offline), and playback
 * sent to this phone's Spotify app.
 */
object Spotify {
    const val REDIRECT = "sglauncher://spotify/callback"
    private const val SCOPES =
        "playlist-read-private playlist-read-collaborative user-read-playback-state user-modify-playback-state"
    private const val API = "https://api.spotify.com/v1"
    private const val TOKEN_URL = "https://accounts.spotify.com/api/token"

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val albums = MutableStateFlow<List<Album>>(emptyList())
    /** "" when idle, else SYNCING / OFFLINE / an error, shown under the header. */
    val status = MutableStateFlow("")
    val signedIn = MutableStateFlow(false)
    val now = MutableStateFlow<NowPlaying?>(null)
    /** Goes up after covers download, so tiles re-check the disk. */
    val coverTick = MutableStateFlow(0)
    /** Goes up when a favourite changes. */
    val favTick = MutableStateFlow(0)
    /**
     * Albums you've marked as downloaded in Spotify. Spotify's API can't say what's on the phone,
     * so this is your own mark (hold a CD → MARK OFFLINE); they get the NO SIGNAL sticker.
     */
    val offline = MutableStateFlow<Set<String>>(emptySet())
    /** IN THE BAG: the albums in the rotation playlist, in its order. */
    val bag = MutableStateFlow<List<Album>>(emptyList())
    /** Why the bag is empty, said on the wallet itself: "" when it loaded fine. */
    val bagStatus = MutableStateFlow("NOT SYNCED YET · TAP SG—CD · ↻")

    private var loaded = false
    var syncedThisLaunch = false

    private fun prefs(c: Context) = c.getSharedPreferences("spotify", Context.MODE_PRIVATE)

    fun clientId(c: Context): String = prefs(c).getString("client_id", null)?.takeIf { it.isNotBlank() } ?: Config.SPOTIFY_CLIENT_ID
    fun playlist(c: Context): String = prefs(c).getString("playlist", null)?.takeIf { it.isNotBlank() } ?: Config.ALBUMS_PLAYLIST
    /** The small rotation playlist (a handful of albums picked from the collection): IN THE BAG. */
    fun bagPlaylist(c: Context): String = prefs(c).getString("bag", null) ?: Config.BAG_PLAYLIST
    fun configured(c: Context) = clientId(c).isNotBlank() && playlist(c).isNotBlank()

    fun saveSetup(c: Context, clientId: String, playlist: String, bag: String) {
        prefs(c).edit().putString("client_id", clientId.trim()).putString("playlist", playlist.trim())
            .putString("bag", bag.trim()).apply()
    }

    /** Reads the cache from disk once. Call off the main thread. */
    fun init(c: Context) {
        signedIn.value = prefs(c).getString("refresh", null) != null
        if (!loaded) {
            loaded = true
            offline.value = prefs(c).getStringSet("offline", emptySet())?.toSet() ?: emptySet()
            if (albums.value.isEmpty()) albums.value = loadCache(c)
            if (bag.value.isEmpty()) bag.value = loadCache(c, "bag.json")
        }
    }

    fun signOut(c: Context) {
        prefs(c).edit().remove("access").remove("refresh").remove("expires").apply()
        signedIn.value = false
        now.value = null
    }

    // ---------------------------------------------------------------- login (PKCE)

    fun login(c: Context) {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        val rnd = SecureRandom()
        val verifier = (1..64).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
        prefs(c).edit().putString("verifier", verifier).apply()
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()),
            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP,
        )
        val uri = Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
            .appendQueryParameter("client_id", clientId(c))
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("scope", SCOPES)
            .build()
        c.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun isRedirect(uri: Uri?) = uri != null && uri.scheme == "sglauncher" && uri.host == "spotify"

    /** The browser sends us back here with ?code=… after login. */
    suspend fun handleRedirect(c: Context, uri: Uri) = withContext(Dispatchers.IO) {
        val code = uri.getQueryParameter("code")
        if (code == null) {
            status.value = (uri.getQueryParameter("error") ?: "LOGIN CANCELLED").uppercase()
            return@withContext
        }
        val verifier = prefs(c).getString("verifier", null) ?: return@withContext
        try {
            val j = postForm(
                TOKEN_URL,
                mapOf(
                    "grant_type" to "authorization_code",
                    "code" to code,
                    "redirect_uri" to REDIRECT,
                    "client_id" to clientId(c),
                    "code_verifier" to verifier,
                ),
            )
            saveTokens(c, j)
            signedIn.value = true
            status.value = ""
            sync(c)
        } catch (e: Exception) {
            status.value = "LOGIN FAILED · ${e.message ?: ""}".uppercase().take(60)
        }
    }

    private fun saveTokens(c: Context, j: JSONObject) {
        val e = prefs(c).edit()
        e.putString("access", j.getString("access_token"))
        e.putLong("expires", System.currentTimeMillis() + j.optLong("expires_in", 3600) * 1000L - 60_000L)
        val refresh = j.optString("refresh_token", "")
        if (refresh.isNotEmpty()) e.putString("refresh", refresh)
        e.apply()
    }

    /** A valid access token, refreshed if needed. Null when signed out. */
    private fun token(c: Context, force: Boolean = false): String? {
        val p = prefs(c)
        val access = p.getString("access", null)
        if (!force && access != null && System.currentTimeMillis() < p.getLong("expires", 0L)) return access
        val refresh = p.getString("refresh", null) ?: return null
        val r = http(
            "POST", TOKEN_URL,
            body = form(mapOf("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to clientId(c))),
            form = true,
        )
        if (r.code == 400 || r.code == 401) {
            // refresh token revoked or expired: back to the CONNECT button
            signOut(c)
            return null
        }
        if (r.code !in 200..299) throw IOException("TOKEN ${r.code}")
        val j = JSONObject(r.body)
        saveTokens(c, j)
        return j.getString("access_token")
    }

    // ---------------------------------------------------------------- http

    private class Res(val code: Int, val body: String)

    private fun form(m: Map<String, String>) =
        m.entries.joinToString("&") { "${URLEncoder.encode(it.key, "UTF-8")}=${URLEncoder.encode(it.value, "UTF-8")}" }

    private fun http(method: String, url: String, token: String? = null, body: String? = null, form: Boolean = false): Res {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                val bytes = body.toByteArray()
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", if (form) "application/x-www-form-urlencoded" else "application/json")
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            val code = conn.responseCode
            val stream = if (code < 400) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            return Res(code, text)
        } finally {
            conn.disconnect()
        }
    }

    private fun postForm(url: String, m: Map<String, String>): JSONObject {
        val r = http("POST", url, body = form(m), form = true)
        if (r.code !in 200..299) {
            val msg = try { JSONObject(r.body).optString("error_description", r.body) } catch (e: Exception) { r.body }
            throw IOException(msg.ifBlank { "HTTP ${r.code}" })
        }
        return JSONObject(r.body)
    }

    /** Web API call; on 401 refreshes the token once and retries. [path] starts with "/". */
    private fun api(c: Context, method: String, path: String, body: String? = null): Res {
        val t = token(c) ?: throw IOException("SIGNED OUT")
        val r = http(method, API + path, t, body)
        if (r.code != 401) return r
        val t2 = token(c, force = true) ?: throw IOException("SIGNED OUT")
        return http(method, API + path, t2, body)
    }

    // ---------------------------------------------------------------- sync

    /** Accepts a share link, a spotify:playlist: URI or the bare ID. */
    fun playlistId(s: String): String {
        val t = s.trim()
        Regex("playlist[/:]([A-Za-z0-9]+)").find(t)?.let { return it.groupValues[1] }
        return t.substringBefore('?')
    }

    /** Every album in a playlist, one entry each, in playlist order. */
    private fun readAlbums(c: Context, playlist: String): List<Album> {
        val out = LinkedHashMap<String, Album>()
        var path: String? = "/playlists/${playlistId(playlist)}/items?limit=50"
        while (path != null) {
            val r = api(c, "GET", path)
            if (r.code !in 200..299) throw IOException("PLAYLIST ${r.code}")
            val j = JSONObject(r.body)
            val items = j.optJSONArray("items") ?: JSONArray()
            for (i in 0 until items.length()) {
                val entry = items.optJSONObject(i) ?: continue
                // the Feb 2026 API calls it "item"; older responses said "track"
                val t = entry.optJSONObject("item") ?: entry.optJSONObject("track") ?: continue
                val al = t.optJSONObject("album") ?: continue
                val id = al.optString("id")
                if (id.isEmpty() || out.containsKey(id)) continue
                val ar = al.optJSONArray("artists")?.optJSONObject(0)
                out[id] = Album(
                    id = id,
                    name = al.optString("name"),
                    artist = ar?.optString("name") ?: "",
                    artistId = ar?.optString("id") ?: "",
                    year = al.optString("release_date").take(4),
                    cover = pickImage(al.optJSONArray("images")),
                    added = entry.optString("added_at"),
                )
            }
            val next = j.optString("next", "")
            path = if (next.isEmpty() || next == "null") null else next.removePrefix(API)
        }
        return out.values.toList()
    }

    /** Reads the collection and the bag, caches both, then fetches any covers not on disk yet. */
    suspend fun sync(c: Context) = withContext(Dispatchers.IO) {
        if (!configured(c) || !signedIn.value) return@withContext
        syncedThisLaunch = true
        status.value = "SYNCING"
        try {
            val list = readAlbums(c, playlist(c))
            saveCache(c, list)
            albums.value = list
            val bagLink = bagPlaylist(c)
            bagStatus.value = "SYNCING"
            val inBag = if (bagLink.isBlank()) {
                bagStatus.value = "NO BAG PLAYLIST SET · HOLD SG—CD · ↻ TO ADD ONE"
                emptyList()
            } else try {
                readAlbums(c, bagLink).also { bagStatus.value = if (it.isEmpty()) "THE BAG PLAYLIST IS EMPTY" else "" }
            } catch (e: IOException) {
                val m = e.message ?: ""
                bagStatus.value = when {
                    "403" in m -> "SPOTIFY WON'T SHARE IT (403) · APPS CAN ONLY READ PLAYLISTS YOU CREATED"
                    "404" in m -> "PLAYLIST NOT FOUND (404) · CHECK THE LINK IN SETUP"
                    else -> "COULDN'T LOAD IT · ${m.uppercase()}"
                }
                bag.value
            }
            saveCache(c, inBag, "bag.json")
            bag.value = inBag
            if (status.value == "SYNCING") status.value = ""
            var n = 0
            for (a in inBag + list) {
                if (Covers.download(c, a)) {
                    n++
                    if (n % 12 == 0) coverTick.value++
                }
            }
            coverTick.value++
        } catch (e: java.net.UnknownHostException) {
            status.value = "OFFLINE · SHOWING CACHE"
            if (bag.value.isEmpty()) bagStatus.value = "OFFLINE · SYNC ONCE WITH A CONNECTION"
        } catch (e: Exception) {
            status.value = (e.message ?: "SYNC FAILED").uppercase().take(60)
        }
    }

    /** The smallest cover that is still at least 300 px, else whatever there is. */
    private fun pickImage(imgs: JSONArray?): String? {
        if (imgs == null || imgs.length() == 0) return null
        var best: String? = null
        var bestW = Int.MAX_VALUE
        for (k in 0 until imgs.length()) {
            val im = imgs.optJSONObject(k) ?: continue
            val w = im.optInt("width", 640)
            if (w in 300 until bestW) {
                bestW = w
                best = im.optString("url")
            }
        }
        return best ?: imgs.optJSONObject(0)?.optString("url")
    }

    private fun cacheFile(c: Context, name: String = "albums.json") = File(c.filesDir, name)

    private fun saveCache(c: Context, list: List<Album>, name: String = "albums.json") {
        val arr = JSONArray()
        for (a in list) {
            arr.put(
                JSONObject().put("id", a.id).put("name", a.name).put("artist", a.artist)
                    .put("artistId", a.artistId).put("year", a.year).put("cover", a.cover ?: "").put("added", a.added),
            )
        }
        cacheFile(c, name).writeText(arr.toString())
    }

    private fun loadCache(c: Context, name: String = "albums.json"): List<Album> = try {
        val arr = JSONArray(cacheFile(c, name).readText())
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Album(
                o.getString("id"), o.optString("name"), o.optString("artist"), o.optString("artistId"),
                o.optString("year"), o.optString("cover").ifEmpty { null }, o.optString("added"),
            )
        }
    } catch (e: Exception) {
        emptyList()
    }

    // ---------------------------------------------------------------- favourites

    /** The album a tap on the artist's stack plays: your pick, else the first one in the playlist. */
    fun favourite(c: Context, artistId: String, theirs: List<Album>): Album? {
        val id = prefs(c).getString("fav_$artistId", null)
        return theirs.firstOrNull { it.id == id } ?: theirs.firstOrNull()
    }

    fun toggleOffline(c: Context, a: Album) {
        val next = offline.value.toMutableSet().apply { if (!remove(a.id)) add(a.id) }.toSet()
        prefs(c).edit().putStringSet("offline", next).apply()
        offline.value = next
    }

    fun setFavourite(c: Context, a: Album) {
        prefs(c).edit().putString("fav_${a.artistId}", a.id).apply()
        favTick.value++
    }

    // ---------------------------------------------------------------- playback

    fun openInSpotify(c: Context, albumId: String) {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("spotify:album:$albumId")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            c.startActivity(i)
        } catch (e: ActivityNotFoundException) {
            c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://open.spotify.com/album/$albumId")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /**
     * Plays the album from the start on this phone. If Spotify isn't running yet the phone isn't
     * a "device" the API can see, so we open the album in Spotify and keep trying for a few seconds.
     */
    /** Sent back to the launcher once Spotify had to be woken up, so you land on the wall again. */
    const val OPEN_WALL = "app.stupidgiant.launcher.OPEN_WALL"

    suspend fun play(c: Context, a: Album) = withContext(Dispatchers.IO) {
        now.value = NowPlaying(a.name, a.artist, a.id, true)
        val body = JSONObject().put("context_uri", "spotify:album:${a.id}").toString()
        // 1. the Spotify app on this phone, straight through its media session: instant, and works with no signal
        if (SpotifyMedia.play(c, a.id) && started(c, a)) return@withContext
        val online = Signal.online(c)
        if (online && tryPlay(c, body)) return@withContext
        // 2. Spotify isn't running: wake it on the album, start it, then come straight back to the wall
        withContext(Dispatchers.Main) { openInSpotify(c, a.id) }
        repeat(6) {
            delay(1200)
            if ((SpotifyMedia.play(c, a.id) && started(c, a)) || (online && tryPlay(c, body))) {
                backToWall(c)
                return@withContext
            }
        }
    }

    /** Did the Spotify app actually move to [a]? (Some versions ignore play-from-link.) */
    private suspend fun started(c: Context, a: Album): Boolean {
        repeat(8) {
            delay(250)
            val n = SpotifyMedia.now(c, albums.value)
            if (n != null && n.playing && (n.albumId == a.id || n.title.equals(a.name, true))) {
                now.value = n.copy(albumId = a.id)
                return true
            }
        }
        return false
    }

    private fun backToWall(c: Context) {
        try {
            c.startActivity(
                Intent(c, MainActivity::class.java).setAction(OPEN_WALL)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            )
        } catch (_: Exception) {
        }
    }

    private fun tryPlay(c: Context, body: String): Boolean = try {
        val d = api(c, "GET", "/me/player/devices")
        val arr = if (d.code in 200..299) JSONObject(d.body).optJSONArray("devices") else null
        var phone: String? = null
        var active: String? = null
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (o.optString("type").equals("Smartphone", true) && phone == null) phone = o.optString("id")
                if (o.optBoolean("is_active")) active = o.optString("id")
            }
        }
        val target = phone ?: active
        if (target.isNullOrEmpty()) {
            false
        } else {
            api(c, "PUT", "/me/player/play?device_id=$target", body).code in 200..299
        }
    } catch (e: Exception) {
        false
    }

    suspend fun refreshNow(c: Context) = withContext(Dispatchers.IO) {
        // the Spotify app on this phone knows best, and needs no connection
        SpotifyMedia.now(c, albums.value)?.let { now.value = it; return@withContext }
        if (!signedIn.value) return@withContext
        try {
            val r = api(c, "GET", "/me/player/currently-playing")
            if (r.code == 204 || r.body.isBlank()) {
                now.value = null
                return@withContext
            }
            if (r.code !in 200..299) return@withContext
            val j = JSONObject(r.body)
            val item = j.optJSONObject("item") ?: return@withContext
            val al = item.optJSONObject("album")
            val artist = (al?.optJSONArray("artists") ?: item.optJSONArray("artists"))?.optJSONObject(0)?.optString("name") ?: ""
            now.value = NowPlaying(al?.optString("name") ?: item.optString("name"), artist, al?.optString("id"), j.optBoolean("is_playing"))
        } catch (e: Exception) {
            // offline: keep what we had
        }
    }

    suspend fun toggle(c: Context) = withContext(Dispatchers.IO) {
        val n = now.value ?: return@withContext
        if (SpotifyMedia.toggle(c, n.playing)) {
            now.value = n.copy(playing = !n.playing)
            return@withContext
        }
        val path = if (n.playing) "/me/player/pause" else "/me/player/play"
        try {
            if (api(c, "PUT", path, "{}").code in 200..299) now.value = n.copy(playing = !n.playing)
        } catch (e: Exception) {
        }
    }
}

/** Album covers on disk (files/covers/<id>.jpg) plus a small memory cache. */
object Covers {
    private val mem = LruCache<String, ImageBitmap>(160)

    private fun file(c: Context, id: String) = File(File(c.filesDir, "covers").apply { mkdirs() }, "$id.jpg")

    fun cached(id: String): ImageBitmap? = mem.get(id)

    /** Call off the main thread. */
    fun load(c: Context, id: String): ImageBitmap? {
        mem.get(id)?.let { return it }
        val f = file(c, id)
        if (!f.exists()) return null
        val bmp = BitmapFactory.decodeFile(f.path) ?: return null
        return bmp.asImageBitmap().also { mem.put(id, it) }
    }

    /** True if a new file was saved. */
    fun download(c: Context, a: Album): Boolean {
        val url = a.cover ?: return false
        val f = file(c, a.id)
        if (f.exists() && f.length() > 0) return false
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            val tmp = File(f.path + ".part")
            conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            conn.disconnect()
            tmp.renameTo(f)
        } catch (e: Exception) {
            false
        }
    }
}

/**
 * Spotify's own media session on the phone, read through the notification listener (the same
 * permission the unread counts use). It needs no internet: play/pause, what's playing and its
 * cover all come straight from the Spotify app, so the wall keeps working with no signal.
 */
object SpotifyMedia {
    private const val PKG = "com.spotify.music"

    fun controller(c: Context): android.media.session.MediaController? {
        if (!SignalListener.enabled(c)) return null
        return try {
            val m = c.getSystemService(android.media.session.MediaSessionManager::class.java)
            m.getActiveSessions(android.content.ComponentName(c, SignalListener::class.java)).firstOrNull { it.packageName == PKG }
        } catch (e: Exception) {
            null
        }
    }

    /** What the Spotify app says is on, with its cover. [albumId] is matched against the collection. */
    fun now(c: Context, collection: List<Album>): NowPlaying? {
        val mc = controller(c) ?: return null
        val md = mc.metadata ?: return null
        val album = md.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM) ?: ""
        val artist = md.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM_ARTIST)?.takeIf { it.isNotBlank() }
            ?: md.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST) ?: ""
        if (album.isBlank() && artist.isBlank()) return null
        val art = md.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md.getBitmap(android.media.MediaMetadata.METADATA_KEY_ART)
        val playing = mc.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING
        val id = collection.firstOrNull { it.name.equals(album, true) && artist.contains(it.artist, true) }?.id
            ?: collection.firstOrNull { it.name.equals(album, true) }?.id
        return NowPlaying(album, artist, id, playing, art?.asImageBitmap())
    }

    /** Ask the Spotify app itself to play an album. Works offline for downloaded albums. */
    fun play(c: Context, albumId: String): Boolean {
        val mc = controller(c) ?: return false
        return try {
            mc.transportControls.playFromUri(Uri.parse("spotify:album:$albumId"), null)
            true
        } catch (e: Exception) {
            false
        }
    }

    fun toggle(c: Context, playing: Boolean): Boolean {
        val mc = controller(c) ?: return false
        if (playing) mc.transportControls.pause() else mc.transportControls.play()
        return true
    }
}

/** Is there a working connection right now (not just Wi-Fi with no internet behind it)? */
object Signal {
    fun online(c: Context): Boolean {
        val cm = c.getSystemService(android.net.ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
