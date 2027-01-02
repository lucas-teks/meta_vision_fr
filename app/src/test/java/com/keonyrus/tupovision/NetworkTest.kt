package com.keonyrus.tupovision

import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkTest {
  private fun addresses(vararg text: String) = text.map { InetAddress.getByName(it) }

  @Test fun aBrokenIpv6NeverComesFirst() {
    assertEquals(addresses("192.0.2.1", "2001:db8::1", "192.0.2.2", "2001:db8::2"),
        ipv4First(addresses("2001:db8::1", "2001:db8::2", "192.0.2.1", "192.0.2.2")))
  }

  @Test fun noAddressIsLost() {
    assertEquals(addresses("2001:db8::1", "2001:db8::2"), ipv4First(addresses("2001:db8::1", "2001:db8::2")))
    assertEquals(addresses("192.0.2.1", "2001:db8::1", "192.0.2.2"),
        ipv4First(addresses("192.0.2.1", "192.0.2.2", "2001:db8::1")))
    assertEquals(emptyList<InetAddress>(), ipv4First(emptyList()))
  }

  @Test fun eachFaultHasItsOwnAdvice() {
    assertEquals(NetFault.NAME, netFault(UnknownHostException("host")))
    assertEquals(NetFault.SECURITY, netFault(SSLHandshakeException("date")))
    assertEquals(NetFault.SILENCE, netFault(SocketTimeoutException()))
    assertEquals(NetFault.SILENCE, netFault(ConnectException("refused")))
    assertEquals(NetFault.SILENCE, netFault(IOException("wrapped", ConnectException())))
  }

  @Test fun aFaultOfOurOwnIsNotBlamedOnTheNetwork() {
    assertEquals(NetFault.OTHER, netFault(IllegalStateException("bad list")))
  }
}
