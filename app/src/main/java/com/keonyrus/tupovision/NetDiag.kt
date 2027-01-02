package com.keonyrus.tupovision

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import java.io.InterruptedIOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Why a request did not get an answer. [OTHER] is not about the network at all. */
enum class NetFault { NAME, SECURITY, SILENCE, OTHER }

fun netFault(error: Throwable): NetFault {
  val chain = generateSequence(error) { it.cause }.take(6).toList()
  return when {
    chain.any { it is UnknownHostException } -> NetFault.NAME
    chain.any { it is SSLException } -> NetFault.SECURITY
    chain.any { it is SocketException || it is InterruptedIOException } -> NetFault.SILENCE
    else -> NetFault.OTHER
  }
}

/**
 * A one-line picture of the network as this app sees it, written to the log when a request cannot
 * leave the phone. The app can be cut off while the browser is not: a VPN or DNS filter that only
 * covers some apps, or a saver mode that blocks apps that are not on screen.
 */
object NetDiag {
  private val HOSTS = listOf("auth.openai.com", "api.openai.com", "www.google.com")

  suspend fun report(context: Context): String =
      withContext(Dispatchers.IO) {
        val parts = ArrayList<String>()
        for (host in HOSTS) {
          val resolved = runCatching { InetAddress.getByName(host) }.isSuccess
          parts.add("$host " + if (resolved) "resolves" else "DOES NOT resolve")
        }
        runCatching {
          val connectivity = context.getSystemService(ConnectivityManager::class.java)
          val network = connectivity.activeNetwork
          val capabilities = network?.let { connectivity.getNetworkCapabilities(it) }
          val link = network?.let { connectivity.getLinkProperties(it) }
          val kind =
              when {
                capabilities == null -> "blocked for this app"
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                else -> "other"
              }
          parts.add("network: $kind")
          if (link != null && link.isPrivateDnsActive) {
            parts.add("Private DNS: " + (link.privateDnsServerName ?: "automatic"))
          }
          val saver =
              when (connectivity.restrictBackgroundStatus) {
                ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED -> "on"
                ConnectivityManager.RESTRICT_BACKGROUND_STATUS_WHITELISTED -> "on, this app exempt"
                else -> "off"
              }
          parts.add("data saver: $saver")
          val power = context.getSystemService(PowerManager::class.java)
          parts.add("battery saver: " + if (power.isPowerSaveMode) "on" else "off")
        }
        parts.joinToString("; ")
      }

  /**
   * What stands between this phone and Google, for the installer and the journal: short, and without
   * any network name or address. Opens a connection to Google and sends nothing through it.
   */
  suspend fun google(context: Context): String =
      withContext(Dispatchers.IO) {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = connectivity.activeNetwork
        val capabilities = network?.let { connectivity.getNetworkCapabilities(it) }
        val kind =
            when {
              capabilities == null -> "aucun réseau pour cette application"
              capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
              capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
              capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "données mobiles"
              else -> "autre réseau"
            }
        val checked = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val link = network?.let { connectivity.getLinkProperties(it) }
        val resolver =
            when {
              link?.isPrivateDnsActive != true -> "non"
              link.privateDnsServerName == null -> "automatique"
              else -> "personnalisé"
            }
        val found = runCatching { InetAddress.getAllByName(GEMINI_HOST).toList() }.getOrDefault(emptyList())
        listOf(
            kind,
            "Internet " + if (checked) "oui" else "non",
            "DNS privé $resolver",
            "Google trouvé " + if (found.isEmpty()) "non" else "oui",
            "IPv4 " + reach(found.firstOrNull { it is Inet4Address }),
            "IPv6 " + reach(found.firstOrNull { it !is Inet4Address }),
        ).joinToString(" · ")
      }

  private fun reach(address: InetAddress?): String {
    if (address == null) return "absent"
    return runCatching { Socket().use { it.connect(InetSocketAddress(address, 443), 3000) } }
        .fold({ "oui" }, { "non" })
  }
}
