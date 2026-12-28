package com.squareup.tools.maven.resolution

import com.google.common.truth.Truth.assertThat
import com.squareup.tools.maven.resolution.ProxyConfig.ConfiguredProxy
import java.io.IOException
import okhttp3.Credentials
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertThrows
import org.junit.Test

class HttpProxyTest {
  @Test fun testHttpProxyParsing() {
    val config = ProxyHelper.createConfig("http://www.myproxy.com")
    require(config is ConfiguredProxy) { "Should be a Configured Proxy" }
    assertThat(config.hostname).isEqualTo("www.myproxy.com")
    assertThat(config.port).isEqualTo(80)
  }

  @Test fun testHttpsProxyParsing() {
    val config = ProxyHelper.createConfig("https://www.myproxy.com")
    require(config is ConfiguredProxy) { "Should be a Configured Proxy" }
    assertThat(config.hostname).isEqualTo("www.myproxy.com")
    assertThat(config.port).isEqualTo(443)
  }

  @Test fun testProxyParsingError() {
    val config = ProxyHelper.createConfig("http:/www.myproxy.com")
    assertThat(config).isInstanceOf(ProxyConfig.Error::class.java)
  }

  @Test fun testProxyUserNamePassword() {
    val config = ProxyHelper.createConfig("https://userid:password@www.myproxy.com")
    assertThat(config).isInstanceOf(ConfiguredProxy::class.java)

    require(config is ConfiguredProxy) { "Incorrect proxy config type ${config.javaClass}" }
    assertThat(config.hostname).isEqualTo("www.myproxy.com")
    assertThat(config.port).isEqualTo(443)
    assertThat(config.username).isEqualTo("userid")
    assertThat(config.password).isEqualTo("password")
  }

  @Test fun testProxyExempt() {
    val config = ProxyHelper.createConfig("https://www.myproxy.com")
    val status = config.isExempt("http://www.cnn.com", ".cnn.com")
    assertThat(status).isInstanceOf(ExemptionStatus.Exempt::class.java)
  }

  @Test fun testProxyNotExempt() {
    val config = ProxyHelper.createConfig("https://www.myproxy.com")
    val status = config.isExempt("http://www.cnn.com", ".abcnews.com")
    assertThat(status).isInstanceOf(ExemptionStatus.NotExempt::class.java)
  }

  @Test fun testAuthenticator() {
    val config = ProxyHelper.createConfig("http://userid:password@www.myproxy.com")
    assertThat(config.authenticator()).isNotNull()
  }

  @Test fun testNoAuthenticator() {
    val config = ProxyHelper.createConfig("http://www.myproxy.com")
    assertThat(config.authenticator()).isNull()
  }

  @Test fun testNoAuthenticatorForHttpsProxy() {
    val config = ProxyHelper.createConfig("https://userid:password@www.myproxy.com")
    assertThat(config.authenticator()).isNull()
  }

  @Test fun testPercentEncodedLogin() {
    fun passwordFrom(encoded: String) =
      (ProxyHelper.createConfig("http://a%3Ab:$encoded@localhost:1") as ConfiguredProxy)
        .also { assertThat(it.username).isEqualTo("a:b") }
        .password
    assertThat(passwordFrom("p%40ss")).isEqualTo("p@ss")
    assertThat(passwordFrom("a+b")).isEqualTo("a+b")
    assertThat(passwordFrom("100%")).isEqualTo("100%")
    assertThat(passwordFrom("5%off")).isEqualTo("5%off")
  }

  @Test fun testProxyLoginForHttp() {
    loginProxy { reply("200 OK", "hello") }.use { proxy ->
      proxy.get("http://repo.test/file").use { response ->
        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("hello")
      }
    }
  }

  @Test fun testProxyLoginForHttps() {
    httpsRepository { reply("200 OK", "hello") }.use { repository ->
      loginProxy(repository).use { proxy ->
        proxy.get("https://repo.test/file").use { response ->
          assertThat(response.code).isEqualTo(200)
          assertThat(response.body.string()).isEqualTo("hello")
        }
        assertThat(proxy.requests.last()).startsWith("CONNECT repo.test:443 ")
      }
      assertThat(repository.requests.single()).doesNotContain("Proxy-Authorization")
    }
  }

  @Test fun testRejectedProxyLoginIsNotRetried() {
    FakeHttpServer { reply(PROXY_WANTS_LOGIN) }.use { proxy ->
      proxy.get("http://repo.test/file").use { assertThat(it.code).isEqualTo(407) }
      assertThat(proxy.requests.count { LOGIN in it }).isEqualTo(1)
    }
    FakeHttpServer { reply(PROXY_WANTS_LOGIN) }.use { proxy ->
      assertThrows(IOException::class.java) { proxy.get("https://repo.test/file") }
      assertThat(proxy.requests.count { LOGIN in it }).isEqualTo(1)
    }
  }

  @Test fun testRepositoryWantingLoginIsNotSentProxyLogin() {
    httpsRepository { reply(REPOSITORY_WANTS_LOGIN) }.use { repository ->
      loginProxy(repository).use { proxy ->
        proxy.get("https://repo.test/file").use { assertThat(it.code).isEqualTo(401) }
      }
      assertThat(repository.requests).hasSize(1)
      assertThat(repository.requests.single()).doesNotContain("Proxy-Authorization")
    }
  }

  @Test fun testRepositoryPosingAsProxyIsNotSentProxyLogin() {
    httpsRepository { reply(PROXY_WANTS_LOGIN) }.use { repository ->
      loginProxy(repository).use { proxy ->
        proxy.get("https://repo.test/file").use { assertThat(it.code).isEqualTo(407) }
      }
      repository.requests.forEach { assertThat(it).doesNotContain("Proxy-Authorization") }
    }
  }

  @Test fun testRedirectToHttpsRepositoryDropsProxyLogin() {
    httpsRepository { reply("200 OK", "hello") }.use { repository ->
      loginProxy(repository) { reply("302 Found\r\nLocation: https://repo.test/file") }.use { proxy ->
        proxy.get("http://repo.test/file").use { assertThat(it.code).isEqualTo(200) }
      }
      assertThat(repository.requests.single()).doesNotContain("Proxy-Authorization")
    }
  }

  private fun httpsRepository(respond: (String) -> String) =
    FakeHttpServer(sockets = TLS.context.serverSocketFactory, respond = respond)

  /**
   * A proxy that insists on [LOGIN]. After that it tunnels each CONNECT to [repository], and answers
   * any other request, which is for an http URL, with [respond].
   */
  private fun loginProxy(
    repository: FakeHttpServer? = null,
    respond: (String) -> String = { reply("500 Not expected") }
  ) = FakeHttpServer(tunnelTo = repository) { request ->
    when {
      LOGIN !in request -> reply(PROXY_WANTS_LOGIN)
      request.startsWith("CONNECT ") -> "HTTP/1.1 200 Connection established\r\n\r\n"
      else -> respond(request)
    }
  }

  private fun FakeHttpServer.get(url: String): Response {
    val config = ProxyHelper.createConfig("http://user:fake@127.0.0.1:$port")
    val client = ProxyHelper.createProxyingClient(config, url, noProxyUrl = null).newBuilder()
      .sslSocketFactory(TLS.context.socketFactory, TLS.trustManager)
      .hostnameVerifier { _, _ -> true }
      .build()
    return client.newCall(Request.Builder().url(url).build()).execute()
  }

  private fun reply(statusAndHeaders: String, body: String = "") =
    "HTTP/1.1 $statusAndHeaders\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"

  private companion object {
    val TLS by lazy { FakeTls() }
    val LOGIN = "Proxy-Authorization: ${Credentials.basic("user", "fake")}"
    const val PROXY_WANTS_LOGIN =
      "407 Proxy Authentication Required\r\nProxy-Authenticate: Basic realm=\"proxy\""
    const val REPOSITORY_WANTS_LOGIN =
      "401 Unauthorized\r\nWWW-Authenticate: Basic realm=\"repository\""
  }
}
