package dev.clashdev.game.lan

import android.content.Context
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

data class LanPeer(
    val serviceName: String,
    val playerId: String,
    val chiefName: String,
    val villageName: String,
    val crestId: String,
    val thLevel: Int,
    val bdsScore: Int,
    val shieldUntilEpochMs: Long,
    val protoVer: Int,
    val engineVer: Int,
    val cfgHash8: String,
    val host: String,
    val port: Int,
)

/**
 * Automatic `_clashdev._tcp` mDNS registration & peer discovery via `NsdManager` (SPEC §25.1, §25.8).
 */
class LanDiscovery(
    private val context: Context,
) {
    private val nsdManager: NsdManager? =
        context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val multicastLock: WifiManager.MulticastLock? =
        (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
            ?.createMulticastLock("ClashDevLan")
            ?.apply { setReferenceCounted(false) }

    private val callbackExecutor = Executors.newSingleThreadExecutor()
    private val peersByServiceName = ConcurrentHashMap<String, LanPeer>()
    private val _peers = MutableStateFlow<List<LanPeer>>(emptyList())
    val peers: StateFlow<List<LanPeer>> = _peers.asStateFlow()

    private var localPlayerId: String = ""
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var lastRegisteredKey: String = ""
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    private val api34Callbacks = ConcurrentHashMap<String, Any>()
    private val resolveLock = Any()
    private val legacyResolveQueue = ArrayDeque<NsdServiceInfo>()
    private var legacyResolving: Boolean = false

    fun hasLocalNetworkPermission(): Boolean {
        if (Build.VERSION.SDK_INT < 37) {
            return true
        }
        return ContextCompat.checkSelfPermission(context, LOCAL_NETWORK_PERMISSION) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun setMulticastLockHeld(held: Boolean) {
        val lock = multicastLock ?: return
        try {
            if (held) {
                if (!lock.isHeld) lock.acquire()
            } else {
                if (lock.isHeld) lock.release()
            }
        } catch (_: Throwable) {
        }
    }

    fun registerService(
        port: Int,
        playerId: String,
        chiefName: String,
        villageName: String,
        crestId: String,
        thLevel: Int,
        bdsScore: Int,
        shieldUntilEpochMs: Long,
        protoVer: Int,
        engineVer: Int,
        cfgHash8: String,
    ) {
        val manager = nsdManager ?: return
        if (port <= 0 || playerId.isEmpty() || !hasLocalNetworkPermission()) return
        val regKey = "$port|$playerId|$chiefName|$villageName|$crestId|$thLevel|$bdsScore|$shieldUntilEpochMs|$protoVer|$engineVer|$cfgHash8"
        if (regKey == lastRegisteredKey && registrationListener != null) {
            return
        }
        unregisterService()

        val shortId = playerId.replace("-", "").take(8)
        val info = NsdServiceInfo().apply {
            serviceName = "ClashDev-$shortId"
            serviceType = SERVICE_TYPE
            setPort(port)
            setAttrBounded(this, "chief_name", chiefName)
            setAttrBounded(this, "village_name", villageName)
            setAttrBounded(this, "crest_id", crestId)
            setAttrBounded(this, "th_level", thLevel.toString())
            setAttrBounded(this, "bds_score", bdsScore.toString())
            setAttrBounded(this, "shield_until_epoch", shieldUntilEpochMs.toString())
            setAttrBounded(this, "player_id", playerId)
            setAttrBounded(this, "proto_ver", protoVer.toString())
            setAttrBounded(this, "engine_ver", engineVer.toString())
            setAttrBounded(this, "cfg_hash8", cfgHash8)
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(nsdServiceInfo: NsdServiceInfo) {}
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(arg0: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        registrationListener = listener
        lastRegisteredKey = regKey
        runCatching {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            registrationListener = null
            lastRegisteredKey = ""
        }
    }

    fun unregisterService() {
        val manager = nsdManager
        val listener = registrationListener
        registrationListener = null
        lastRegisteredKey = ""
        if (manager != null && listener != null) {
            try {
                manager.unregisterService(listener)
            } catch (_: Throwable) {
            }
        }
    }

    fun startDiscovery(myPlayerId: String) {
        val manager = nsdManager ?: return
        localPlayerId = myPlayerId
        if (!hasLocalNetworkPermission()) return
        if (discoveryListener != null) return

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                val type = serviceInfo.serviceType ?: ""
                if (!type.contains("_clashdev")) return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    subscribeApi34(manager, serviceInfo)
                } else {
                    enqueueLegacyResolve(manager, serviceInfo)
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    unsubscribeApi34(manager, serviceInfo.serviceName)
                }
                peersByServiceName.remove(serviceInfo.serviceName)
                publishPeers()
            }

            override fun onDiscoveryStopped(serviceType: String) {}

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                stopDiscovery()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        discoveryListener = listener
        runCatching {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            discoveryListener = null
        }
    }

    fun stopDiscovery() {
        val manager = nsdManager
        val listener = discoveryListener
        discoveryListener = null
        if (manager != null && listener != null) {
            try {
                manager.stopServiceDiscovery(listener)
            } catch (_: Throwable) {
            }
        }
        if (manager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            unsubscribeAllApi34(manager)
        }
        synchronized(resolveLock) {
            legacyResolveQueue.clear()
            legacyResolving = false
        }
        peersByServiceName.clear()
        publishPeers()
    }

    fun stopAll() {
        setMulticastLockHeld(false)
        stopDiscovery()
        unregisterService()
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun subscribeApi34(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        val key = serviceInfo.serviceName
        unsubscribeApi34(manager, key)
        val callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {}

            override fun onServiceUpdated(updatedInfo: NsdServiceInfo) {
                val hostAddr = updatedInfo.hostAddresses
                    .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                    ?.hostAddress
                    ?: updatedInfo.hostAddresses.firstOrNull()?.hostAddress
                    ?: return
                val peer = parsePeer(updatedInfo, hostAddr) ?: return
                if (peer.playerId == localPlayerId) return
                peersByServiceName[peer.serviceName] = peer
                publishPeers()
            }

            override fun onServiceLost() {
                peersByServiceName.remove(key)
                publishPeers()
            }

            override fun onServiceInfoCallbackUnregistered() {}
        }
        api34Callbacks[key] = callback
        runCatching {
            manager.registerServiceInfoCallback(serviceInfo, callbackExecutor, callback)
        }.onFailure {
            api34Callbacks.remove(key)
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun unsubscribeApi34(manager: NsdManager, serviceName: String) {
        val prev = api34Callbacks.remove(serviceName) as? NsdManager.ServiceInfoCallback ?: return
        try {
            manager.unregisterServiceInfoCallback(prev)
        } catch (_: Throwable) {
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun unsubscribeAllApi34(manager: NsdManager) {
        val callbacks = api34Callbacks.values.toList()
        api34Callbacks.clear()
        callbacks.forEach { cb ->
            (cb as? NsdManager.ServiceInfoCallback)?.let {
                try {
                    manager.unregisterServiceInfoCallback(it)
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun enqueueLegacyResolve(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        val shouldStart = synchronized(resolveLock) {
            legacyResolveQueue.addLast(serviceInfo)
            if (!legacyResolving) {
                legacyResolving = true
                true
            } else {
                false
            }
        }
        if (shouldStart) {
            resolveNextLegacy(manager)
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveNextLegacy(manager: NsdManager) {
        val next = synchronized(resolveLock) {
            if (legacyResolveQueue.isEmpty()) {
                legacyResolving = false
                null
            } else {
                legacyResolveQueue.removeFirst()
            }
        } ?: return

        runCatching {
            manager.resolveService(
                next,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        resolveNextLegacy(manager)
                    }

                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        val hostAddr = resolved.host?.hostAddress
                        if (!hostAddr.isNullOrEmpty()) {
                            val peer = parsePeer(resolved, hostAddr)
                            if (peer != null && peer.playerId != localPlayerId) {
                                peersByServiceName[peer.serviceName] = peer
                                publishPeers()
                            }
                        }
                        resolveNextLegacy(manager)
                    }
                },
            )
        }.onFailure {
            resolveNextLegacy(manager)
        }
    }

    private fun parsePeer(info: NsdServiceInfo, host: String): LanPeer? {
        val attrs = info.attributes ?: return null
        fun attr(key: String): String? =
            attrs[key]?.let { String(it, StandardCharsets.UTF_8) }

        val playerId = attr("player_id") ?: return null
        val chiefName = attr("chief_name") ?: return null
        val villageName = attr("village_name") ?: return null
        val crestId = attr("crest_id") ?: "shield_01"
        val thLevel = attr("th_level")?.toIntOrNull() ?: 1
        val bdsScore = attr("bds_score")?.toIntOrNull() ?: 0
        val shieldUntil = attr("shield_until_epoch")?.toLongOrNull() ?: 0L
        val protoVer = attr("proto_ver")?.toIntOrNull() ?: 1
        val engineVer = attr("engine_ver")?.toIntOrNull() ?: 1
        val cfgHash8 = attr("cfg_hash8") ?: ""

        if (info.port <= 0) return null
        return LanPeer(
            serviceName = info.serviceName,
            playerId = playerId,
            chiefName = chiefName,
            villageName = villageName,
            crestId = crestId,
            thLevel = thLevel,
            bdsScore = bdsScore,
            shieldUntilEpochMs = shieldUntil,
            protoVer = protoVer,
            engineVer = engineVer,
            cfgHash8 = cfgHash8,
            host = host,
            port = info.port,
        )
    }

    private fun publishPeers() {
        _peers.value = peersByServiceName.values
            .sortedWith(compareBy<LanPeer> { it.villageName }.thenBy { it.playerId })
    }

    private fun setAttrBounded(info: NsdServiceInfo, key: String, value: String) {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        val trimmed = if (bytes.size <= 250) value else String(bytes, 0, 250, StandardCharsets.UTF_8)
        info.setAttribute(key, trimmed)
    }

    companion object {
        const val SERVICE_TYPE = "_clashdev._tcp"
        const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
    }
}
