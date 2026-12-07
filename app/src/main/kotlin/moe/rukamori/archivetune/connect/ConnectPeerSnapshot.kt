/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.connect

internal data class ConnectPeerSnapshot(
    val devices: List<ConnectDeviceInfo> = emptyList(),
    val activeDeviceId: String? = null,
    val states: Map<String, PlaybackState> = emptyMap(),
) {
    fun withDevices(devices: List<ConnectDeviceInfo>, activeDeviceId: String?): ConnectPeerSnapshot {
        val onlineIds = devices.filter { it.isOnline }.mapTo(mutableSetOf()) { it.deviceId }
        return ConnectPeerSnapshot(
            devices = devices,
            activeDeviceId = activeDeviceId?.takeIf { it in onlineIds },
            states = states.filterKeys { it in onlineIds },
        )
    }

    fun withState(state: PlaybackState): ConnectPeerSnapshot {
        if (devices.none { it.deviceId == state.deviceId && it.isOnline }) return this
        return copy(
            states = states + (state.deviceId to state),
            activeDeviceId = if (state.isActive) state.deviceId else activeDeviceId,
        )
    }

    fun offline(): ConnectPeerSnapshot =
        ConnectPeerSnapshot(devices = devices.map { it.copy(isOnline = false, isActive = false) })
}
