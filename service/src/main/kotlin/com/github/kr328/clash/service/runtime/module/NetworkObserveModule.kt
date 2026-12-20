package com.github.kr328.clash.service.runtime.module

import android.app.Service
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import androidx.core.content.getSystemService
import co.touchlab.kermit.Logger
import com.github.kr328.clash.core.ProxyCore
import com.github.kr328.clash.service.util.asSocketAddressText
import java.io.IOException

class NetworkObserveModule(service: Service) : Module<Network?>(service) {
  private val connectivity = service.getSystemService<ConnectivityManager>()!!
  private val physical =
    PhysicalNetwork<Network> { network ->
      try {
        connectivity.getLinkProperties(network)?.resolvers()
      } catch (e: SecurityException) {
        Logger.w("Cannot read initial DNS, waiting for link properties", e)
        null
      }
    }

  private fun LinkProperties.resolvers() = dnsServers.map { it.asSocketAddressText(53) }

  private val request =
    NetworkRequest.Builder()
      .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
      .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
      .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
      .build()

  private val callback =
    object : ConnectivityManager.NetworkCallback() {
      override fun onAvailable(network: Network) = physical.available(network)

      override fun onLost(network: Network) = physical.lost(network)

      override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
        physical.properties(network, linkProperties.resolvers())
      }
    }

  override suspend fun run() {
    val handler = Handler(service.mainLooper)
    try {
      // The application default can be Tabby's own VPN. Let Android rank physical links.
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        connectivity.registerBestMatchingNetworkCallback(request, callback, handler)
      } else {
        connectivity.requestNetwork(request, callback, handler)
      }
    } catch (e: RuntimeException) {
      Logger.w("Cannot observe the underlying network", e)
      return
    }
    try {
      physical.observe(underlying = { enqueueEvent(it) }) { servers, reset ->
        try {
          ProxyCore.notifyDnsChanged(servers, reset)
          Logger.d("Network update: resolvers=${servers.size}, reset=$reset")
          true
        } catch (e: IOException) {
          Logger.w("Concord network update failed, retrying", e)
          false
        }
      }
    } finally {
      try {
        connectivity.unregisterNetworkCallback(callback)
      } catch (e: RuntimeException) {
        Logger.w("Cannot unregister the network callback", e)
      }
    }
  }
}
