package com.squareup.tools.maven.resolution

import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * A loopback HTTP proxy which never forwards anything. It records the request line and headers of
 * each request in [requests], and sends back whatever [respond] returns for them.
 */
internal class FakeProxy(private val respond: (request: String) -> String) : Closeable {
  private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
  val requests: MutableList<String> = CopyOnWriteArrayList()
  val port: Int get() = server.localPort

  init {
    thread(isDaemon = true) {
      while (!server.isClosed) {
        try {
          server.accept().use(::handle)
        } catch (e: IOException) {
          // Either this proxy was closed, or the client hung up. The loop condition decides.
        }
      }
    }
  }

  private fun handle(client: Socket) {
    client.soTimeout = 5_000
    val request = StringBuilder()
    while (!request.endsWith("\r\n\r\n")) {
      val next = client.getInputStream().read()
      if (next < 0) return
      request.append(next.toChar())
    }
    requests.add(request.toString())
    client.getOutputStream().write(respond(request.toString()).toByteArray())
  }

  override fun close() = server.close()
}
