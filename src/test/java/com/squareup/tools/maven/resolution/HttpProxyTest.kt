package com.squareup.tools.maven.resolution

import com.google.common.truth.Truth.assertThat
import com.squareup.tools.maven.resolution.ProxyConfig.ConfiguredProxy
import java.io.IOException
import okhttp3.Credentials
import okhttp3.Protocol.HTTP_1_1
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
    val config = ProxyHelper.createConfig("https://userid:password@www.myproxy.com")
    assertThat(config.authenticator()).isNotNull()
  }

  @Test fun testNoAuthenticator() {
    val config = ProxyHelper.createConfig("https://www.myproxy.com")
    assertThat(config.authenticator()).isNull()
  }

  @Test fun testProxyLoginForHttp() {
    FakeProxy { if (LOGIN in it) reply("200 OK", "hello") else reply(LOGIN_REQUIRED) }.use { proxy ->
      proxy.get("http://repo.test/file").use { response ->
        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("hello")
      }
    }
  }

  @Test fun testProxyLoginForHttps() {
    // Refuses the tunnel once logged in, as there is no TLS server here to connect it to.
    FakeProxy { reply(if (LOGIN in it) "502 Bad Gateway" else LOGIN_REQUIRED) }.use { proxy ->
      assertThrows(IOException::class.java) { proxy.get("https://repo.test/file") }
      assertThat(proxy.requests.last()).startsWith("CONNECT repo.test:443 ")
      assertThat(proxy.requests.last()).contains(LOGIN)
    }
  }

  @Test fun testRejectedProxyLoginIsNotRetried() {
    FakeProxy { reply(LOGIN_REQUIRED) }.use { proxy ->
      proxy.get("http://repo.test/file").use { assertThat(it.code).isEqualTo(407) }
      assertThat(proxy.requests.count { LOGIN in it }).isEqualTo(1)
    }
    FakeProxy { reply(LOGIN_REQUIRED) }.use { proxy ->
      assertThrows(IOException::class.java) { proxy.get("https://repo.test/file") }
      assertThat(proxy.requests.count { LOGIN in it }).isEqualTo(1)
    }
  }

  @Test fun testProxyLoginIsNotSentWhenRepositoryWantsLogin() {
    FakeProxy { reply("401 Unauthorized\r\nWWW-Authenticate: Basic realm=\"repo\"") }.use { proxy ->
      proxy.get("http://repo.test/file").use { assertThat(it.code).isEqualTo(401) }
      assertThat(proxy.requests).hasSize(1)
      assertThat(proxy.requests.single()).doesNotContain("Proxy-Authorization")
    }
  }

  @Test fun testProxyLoginIsNotSentThroughHttpsTunnel() {
    val authenticator = ProxyHelper.createConfig("http://user:fake@127.0.0.1:1").authenticator()!!
    fun answerTo(request: Request) = authenticator.authenticate(
      null,
      Response.Builder().request(request).protocol(HTTP_1_1).code(407).message("").build()
    )
    val get = Request.Builder().url("https://repo.test/file").build()
    val connect = Request.Builder().url("https://repo.test/").method("CONNECT", null).build()
    // Only the repository can answer a GET for an https URL; the proxy only ever sees the CONNECT.
    assertThat(answerTo(get)).isNull()
    assertThat(answerTo(connect)!!.header("Proxy-Authorization")).isNotNull()
  }

  private fun FakeProxy.get(url: String): Response {
    val config = ProxyHelper.createConfig("http://user:fake@127.0.0.1:$port")
    val client = ProxyHelper.createProxyingClient(config, url, noProxyUrl = null)
    return client.newCall(Request.Builder().url(url).build()).execute()
  }

  private fun reply(statusAndHeaders: String, body: String = "") =
    "HTTP/1.1 $statusAndHeaders\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"

  private companion object {
    val LOGIN = "Proxy-Authorization: ${Credentials.basic("user", "fake")}"
    const val LOGIN_REQUIRED =
      "407 Proxy Authentication Required\r\nProxy-Authenticate: Basic realm=\"proxy\""
  }
}
