package io.github.kopecmi8.hasstiles.ha

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import kotlin.coroutines.resume

/**
 * Finds Home Assistant instances on the current network by their mDNS (zeroconf) announcement,
 * `_home-assistant._tcp`, whose TXT record carries the instance's uuid. No token is sent, so this
 * is safe on any network; it lets the app send the token over plain http only to its own instance.
 */
object HaDiscovery {

    data class Instance(
        val uuid: String,
        val name: String,
        /** http://address:port as announced; the address to talk to this instance on this network. */
        val url: String,
        val internalUrl: String?,
        val externalUrl: String?,
        /** Every address it announced, as [HttpUrl.host] writes them; [url] uses one of them. */
        val hosts: Set<String> = emptySet(),
    ) {
        /** Whether [address] leads to the machine this instance runs on, on whatever port (a proxy's, say). */
        fun runsAt(address: String): Boolean {
            val host = address.toHttpUrlOrNull()?.host ?: return false
            return host in hosts || listOfNotNull(url, internalUrl).any { it.toHttpUrlOrNull()?.host == host }
        }

        /** [typed], an address of this instance's machine, at the host the machine has now. */
        fun urlAsTyped(typed: String): String {
            if (runsAt(typed)) return typed
            val host = url.toHttpUrlOrNull()?.host ?: return url
            return typed.toHttpUrlOrNull()?.newBuilder()?.host(host)?.build()?.toString()?.trimEnd('/') ?: url
        }
    }

    private const val TAG = "HaDiscovery"
    private const val SERVICE_TYPE = "_home-assistant._tcp"

    /** Instances found within [timeoutMs]; returns early once one with [uuid] turns up. */
    suspend fun discover(context: Context, timeoutMs: Long = 3_000, uuid: String? = null): List<Instance> {
        val nsd = context.applicationContext.getSystemService(NsdManager::class.java) ?: return emptyList()
        val found = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                found.trySend(info)
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.i(TAG, "Discovery failed to start: $errorCode")
                found.close()
            }

            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }

        val instances = mutableListOf<Instance>()
        try {
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            withTimeoutOrNull(timeoutMs) {
                for (info in found) {
                    val instance = resolve(nsd, info) ?: continue
                    if (instances.none { it.uuid == instance.uuid }) instances += instance
                    if (uuid != null && instance.uuid == uuid) break
                }
            }
        } catch (e: Exception) {
            Log.i(TAG, "Discovery failed: ${e.message}")
        } finally {
            runCatching { nsd.stopServiceDiscovery(listener) }
        }
        return instances
    }

    /** The instance with [uuid] if it is on this network. */
    suspend fun find(context: Context, uuid: String): Instance? =
        discover(context, uuid = uuid).firstOrNull { it.uuid == uuid }

    // resolveService is deprecated from API 34 in favor of a callback API that needs API 34; it
    // still works there, and resolving one service at a time keeps older versions happy.
    @Suppress("DEPRECATION")
    private suspend fun resolve(nsd: NsdManager, info: NsdServiceInfo): Instance? =
        suspendCancellableCoroutine { continuation ->
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    if (continuation.isActive) continuation.resume(null)
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    if (continuation.isActive) continuation.resume(serviceInfo.toInstance())
                }
            })
        }

    private fun NsdServiceInfo.toInstance(): Instance? {
        fun txt(key: String) = attributes[key]?.toString(Charsets.UTF_8)?.takeIf { it.isNotBlank() }
        val uuid = txt("uuid") ?: return null
        val address = address() ?: return null
        return Instance(
            uuid = uuid,
            name = txt("location_name") ?: serviceName,
            url = hostUrl(address, port),
            internalUrl = txt("internal_url"),
            externalUrl = txt("external_url"),
            hosts = addresses().mapNotNull { hostUrl(it, port).toHttpUrlOrNull()?.host }.toSet(),
        )
    }

    private fun hostUrl(address: InetAddress, port: Int): String {
        val host = if (address is Inet6Address) "[${address.hostAddress?.substringBefore('%')}]" else address.hostAddress
        return "http://$host:$port"
    }

    @Suppress("DEPRECATION")
    private fun NsdServiceInfo.addresses(): List<InetAddress> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) hostAddresses else listOfNotNull(host)

    private fun NsdServiceInfo.address(): InetAddress? {
        val all = addresses()
        return all.firstOrNull { it is Inet4Address } ?: all.firstOrNull { it is Inet6Address && !it.isLinkLocalAddress }
    }
}
