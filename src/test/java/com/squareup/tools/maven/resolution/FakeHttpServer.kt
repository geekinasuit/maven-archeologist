package com.squareup.tools.maven.resolution

import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ServerSocketFactory
import kotlin.concurrent.thread

/**
 * A loopback server for one request per connection. It records the request line and headers of each
 * request in [requests], and sends back whatever [respond] returns for them.
 *
 * It can stand in for a proxy: when [respond] accepts a CONNECT with a 200, the rest of the
 * connection is forwarded to [tunnelTo], whatever host the CONNECT asked for.
 */
internal class FakeHttpServer(
  sockets: ServerSocketFactory = ServerSocketFactory.getDefault(),
  private val tunnelTo: FakeHttpServer? = null,
  private val respond: (request: String) -> String
) : Closeable {
  private val server = sockets.createServerSocket(0, 50, LOOPBACK)
  val requests: MutableList<String> = CopyOnWriteArrayList()
  val port: Int get() = server.localPort

  init {
    thread(isDaemon = true) {
      while (!server.isClosed) {
        try {
          server.accept().use(::handle)
        } catch (e: IOException) {
          // Either this server was closed, or the client hung up. The loop condition decides.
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
    val response = respond(request.toString())
    client.getOutputStream().write(response.toByteArray())
    if (tunnelTo != null && request.startsWith("CONNECT ") && response.startsWith("HTTP/1.1 200")) {
      Socket(LOOPBACK, tunnelTo.port).use { target -> forward(client, target) }
    }
  }

  private fun forward(client: Socket, target: Socket) {
    thread(isDaemon = true) {
      try {
        client.getInputStream().copyTo(target.getOutputStream())
      } catch (e: IOException) {
        // One side hung up.
      }
    }
    target.getInputStream().copyTo(client.getOutputStream())
  }

  override fun close() = server.close()

  private companion object {
    val LOOPBACK: InetAddress = InetAddress.getLoopbackAddress()
  }
}
