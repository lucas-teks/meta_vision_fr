package com.keonyrus.tupovision

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.UnknownHostException
import okhttp3.Dns
import okhttp3.OkHttpClient

/** Keep DNS and sockets on the same Android default network. Never bind the entire process:
 * the glasses can be using a separate local-only Wi-Fi link. Follow Android's VPN and DNS policy. */
class GeminiNetwork(context: Context) {
  private val manager = context.getSystemService(ConnectivityManager::class.java)

  fun route(client: OkHttpClient): OkHttpClient {
    val network = manager.activeNetwork ?: return client
    val capabilities = manager.getNetworkCapabilities(network) ?: return client
    if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return client
    // Use Android's normal routing stack for VPNs.
    if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return client
    return client.newBuilder()
        .dns(networkDns(network))
        .socketFactory(network.socketFactory)
        .build()
  }

  private fun networkDns(network: Network) = object : Dns {
    override fun lookup(hostname: String) = network.getAllByName(hostname).toList().ifEmpty {
      throw UnknownHostException(hostname)
    }
  }
}
