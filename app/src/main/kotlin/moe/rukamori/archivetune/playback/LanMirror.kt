package moe.rukamori.archivetune.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.utils.dataStore
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit

internal object LanMirror {
    val enabled = booleanPreferencesKey("lanMirrorEnabled")
    val address = stringPreferencesKey("lanMirrorAddress")
    const val DEFAULT = "http://192.168.178.53:8090"
    val client = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(500, TimeUnit.MILLISECONDS)
        .readTimeout(900, TimeUnit.MILLISECONDS)
        .build()
    private val probe = client.newBuilder().callTimeout(1200, TimeUnit.MILLISECONDS).build()

    fun url(base: String, kind: String, path: String): HttpUrl? {
        val root = base.toHttpUrlOrNull() ?: return null
        if (root.encodedPath != "/" || root.query != null || root.fragment != null ||
            root.username.isNotEmpty() || root.password.isNotEmpty()) return null
        val ip = root.host.split('.').map { it.toIntOrNull()?.takeIf { n -> n in 0..255 } ?: return null }
        if (ip.size != 4 || !(ip[0] == 10 || ip[0] == 172 && ip[1] in 16..31 ||
                ip[0] == 192 && ip[1] == 168)) return null
        if (kind !in listOf("flac", "lyrics-db") || path.length > 1024 ||
            path.split('/').any { !it.matches(Regex("[A-Za-z0-9_-][A-Za-z0-9_.-]*")) }) return null
        return root.newBuilder().addPathSegments("api/mirror/file/$kind/$path").build()
    }

    suspend fun base(context: Context): String? {
        val prefs = context.dataStore.data.first()
        if (prefs[enabled] != true) return null
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return null
        return prefs[address] ?: DEFAULT
    }

    fun read(request: Request, limit: Int): ByteArray? = try {
        probe.newCall(request).execute().use { response ->
            val body = response.body ?: return null
            if (!response.isSuccessful || body.contentLength() > limit ||
                body.source().request(limit + 1L)) null else body.bytes()
        }
    } catch (_: IOException) {
        null
    }

    suspend fun lyrics(context: Context, path: String, limit: Int): ByteArray? = withContext(Dispatchers.IO) {
        val root = base(context) ?: return@withContext null
        val url = url(root, "lyrics-db", path) ?: return@withContext null
        read(Request.Builder().url(url).build(), limit)
    }

    fun flac(root: String, id: String, cdOnly: Boolean): HttpUrl? {
        val url = url(root, "flac", "$id.flac") ?: return null
        val request = Request.Builder().url(url).header("Range", "bytes=0-41").build()
        return try {
            probe.newCall(request).execute().use {
                if (!it.isSuccessful) return null
                val stream = it.body?.source() ?: return null
                if (stream.readUtf8(4) != "fLaC" || stream.readByte().toInt() and 127 != 0) return null
                // STREAMINFO encodes bits per sample minus one across bytes 20 and 21.
                stream.skip(15)
                val depth = 1 + ((stream.readByte().toInt() and 1) shl 4) +
                    ((stream.readByte().toInt() and 255) shr 4)
                url.takeIf { depth in 16..24 && (!cdOnly || depth == 16) }
            }
        } catch (_: IOException) {
            null
        }
    }
}
