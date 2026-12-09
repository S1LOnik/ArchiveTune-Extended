/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.connect

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.InetAddresses
import android.os.Build

internal const val CONNECT_LOCAL_NETWORK_PERMISSION_MESSAGE =
    "Разрешите ArchiveTune доступ к локальной сети для подключения к ПК."

internal fun Context.missingConnectLocalNetworkPermission(host: String? = null): String? {
    if (Build.VERSION.SDK_INT < 37 ||
        applicationInfo.targetSdkVersion < 37 ||
        checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED
    ) return null

    if (host != null) {
        val name = host.trim().trimEnd('.').removeSurrounding("[", "]")
        if (name.equals("localhost", ignoreCase = true)) return null
        if (InetAddresses.isNumericAddress(name)) {
            val address = InetAddresses.parseNumericAddress(name)
            val bytes = address.address
            val isUniqueLocalIpv6 = bytes.size == 16 && (bytes[0].toInt() and 0xfe) == 0xfc
            if (!address.isSiteLocalAddress && !address.isLinkLocalAddress && !isUniqueLocalIpv6) return null
        } else if ('.' in name && !name.endsWith(".local", ignoreCase = true)) {
            return null
        }
    }

    return Manifest.permission.ACCESS_LOCAL_NETWORK
}
