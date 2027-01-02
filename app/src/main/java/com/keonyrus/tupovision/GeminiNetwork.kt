package com.keonyrus.tupovision

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.InetAddress
import java.net.UnknownHostException
import okhttp3.Dns
import okhttp3.OkHttpClient

/**
 * Home routers often announce IPv6 without carrying it. A browser tries both kinds of address at
 * once; OkHttp 4 tries one after another, so the kind that nearly always works goes first.
 * Alternating reaches the other kind on the second try.
 */
internal fun ipv4First(found: List<InetAddress>): List<InetAddress> {
  val (four, six) = found.partition { it is Inet4Address }
  return (0 until maxOf(four.size, six.size)).flatMap { listOfNotNull(four.getOrNull(it), six.getOrNull(it)) }
}

/** Keep DNS and sockets on the same Android default network. Never bind the entire process:
 * the glasses can be using a separate local-only Wi-Fi link. Follow Android's VPN and DNS policy. */
class GeminiNetwork(context: Context) {
  private val manager = context.getSystemService(ConnectivityManager::class.java)

  fun route(client: OkHttpClient): OkHttpClient {
    val network = direct() ?: return client.newBuilder().dns(systemDns).build()
    return client.newBuilder()
        .dns(networkDns(network))
        .socketFactory(network.socketFactory)
        .build()
  }

  /** The network to hold on to, or null to follow Android's normal routing, as a VPN needs. */
  private fun direct(): Network? {
    val network = manager.activeNetwork ?: return null
    val capabilities = manager.getNetworkCapabilities(network) ?: return null
    if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return null
    return network.takeUnless { capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
  }

  private val systemDns = object : Dns {
    override fun lookup(hostname: String) = ipv4First(Dns.SYSTEM.lookup(hostname))
  }

  private fun networkDns(network: Network) = object : Dns {
    override fun lookup(hostname: String) = ipv4First(network.getAllByName(hostname).toList()).ifEmpty {
      throw UnknownHostException(hostname)
    }
  }
}
