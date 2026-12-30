package com.squareup.tools.maven.resolution

import com.squareup.tools.maven.resolution.ExemptionStatus.NoProxyConfigured
import com.squareup.tools.maven.resolution.ExemptionStatus.NotExempt
import com.squareup.tools.maven.resolution.ProxyConfig.ConfiguredProxy
import com.squareup.tools.maven.resolution.ProxyConfig.NoProxy
import java.lang.System.getenv
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Proxy.Type.HTTP
import java.net.URI
import java.net.URLDecoder
import java.util.regex.Pattern
import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

private val URL_PATTERN =
  Pattern.compile("^(https?)://(([^:@]+?)(?::([^@]+?))?@)?([^:]+)(?::(\\d+))?/?$")

object ProxyHelper {
  private val rootClient: OkHttpClient = OkHttpClient()
  private val config: ProxyConfig = createConfig(getenv("https_proxy") ?: getenv("HTTPS_PROXY"))

  internal fun createConfig(proxyAddress: String?): ProxyConfig {
    return proxyAddress?.run {
      try {
        val matcher = URL_PATTERN.matcher(proxyAddress)
        if (!matcher.matches()) throw IllegalStateException("Invalid URL")

        val protocol = matcher.group(1)!!
        // ignored wrapper group 2 is id and password together
        val username = matcher.group(3)?.let(::percentDecode)
        val password = matcher.group(4)?.let(::percentDecode)
        val hostname = matcher.group(5)!!
        val port = matcher.group(6)?.toInt() ?: if (isHttps(protocol)) 443 else 80

        if (username != null && password == null) {
          throw IllegalStateException("No password given for proxy")
        }
        if (username != null && isHttps(protocol)) {
          warn {
            "Not sending the login for proxy $hostname:$port, as encrypted connections to a proxy " +
              "are not supported. If the proxy accepts unencrypted ones, use an http:// address."
          }
        }

        ConfiguredProxy(protocol, username, password, hostname, port)
      } catch (e: java.lang.NumberFormatException) {
        ProxyConfig.Error("Error parsing port in: $proxyAddress $e")
      } catch (e: java.lang.IllegalStateException) {
        ProxyConfig.Error("${e.message}: $proxyAddress")
      }
    } ?: NoProxy
  }

  /** Returns [text] as it is if it has a percent sign that doesn't start a valid escape. */
  private fun percentDecode(text: String): String = try {
    // URLDecoder is for form data, where a plus sign is a space. In a URL's login it's a plus sign.
    URLDecoder.decode(text.replace("+", "%2B"), "UTF-8")
  } catch (e: IllegalArgumentException) {
    text
  }

  private fun isHttps(protocol: String?) = when (protocol) {
    "https" -> true
    "http" -> false
    else -> throw IllegalStateException("Invalid proxy protocol")
  }

  fun createProxyingClientFromEnv(url: String): OkHttpClient =
    createProxyingClient(config, url, getenv("no_proxy") ?: getenv("NO_PROXY"))

  internal fun createProxyingClient(
    config: ProxyConfig,
    url: String,
    noProxyUrl: String?
  ): OkHttpClient {
    val exemptResult = config.isExempt(url, noProxyUrl)
    if (exemptResult is NotExempt) {
      val builder = rootClient.newBuilder()
      builder.proxy(exemptResult.proxy)
      config.authenticator()?.let {
        builder.proxyAuthenticator(it)
        builder.addNetworkInterceptor(::withoutProxyLoginInTunnel)
      }
      return builder.build()
    }
    return rootClient
  }

  /**
   * Keeps the proxy's login from the repository. The proxy gets the login for an https URL in the
   * CONNECT, which interceptors don't see. Any https request they do see goes through the tunnel to
   * the repository, and may have been given the login by a redirect from http, or by a 407 that the
   * repository sent.
   */
  private fun withoutProxyLoginInTunnel(chain: Interceptor.Chain): Response {
    val request = chain.request()
    return chain.proceed(
      if (request.isHttps) request.newBuilder().removeHeader("Proxy-Authorization").build()
      else request
    )
  }
}

sealed class ProxyConfig {
  abstract fun isExempt(url: String, noProxyUrl: String?): ExemptionStatus
  abstract fun authenticator(): Authenticator?

  object NoProxy : ProxyConfig() {
    override fun isExempt(url: String, noProxyUrl: String?): ExemptionStatus = NoProxyConfigured
    override fun authenticator(): Authenticator? = null
  }

  data class Error(val errorMessage: String) : ProxyConfig() {
    override fun isExempt(url: String, noProxyUrl: String?): ExemptionStatus = NoProxyConfigured
    override fun authenticator(): Authenticator? = null
  }

  data class ConfiguredProxy(
    val protocol: String,
    val username: String?,
    val password: String?,
    val hostname: String,
    val port: Int
  ) : ProxyConfig() {
    override fun toString(): String {
      return "$protocol://$hostname:$port"
    }

    override fun isExempt(url: String, noProxyUrl: String?): ExemptionStatus {
      if (!noProxyUrl.isNullOrEmpty()) {
        val noProxyUrlArray: Array<String> = noProxyUrl.split(",".toRegex()).toTypedArray()
        val uri = URI(url)
        val host: String = uri.host
        for (i in noProxyUrlArray.indices) {
          if (noProxyUrlArray[i].startsWith(".")) {
            // This entry applies to sub-domains only.
            if (host.endsWith(noProxyUrlArray[i])) {
              return ExemptionStatus.Exempt(noProxyUrlArray[i])
            }
          } else {
            // This entry applies to the literal hostname and sub-domains.
            if (host == noProxyUrlArray[i] || host.endsWith(".${noProxyUrlArray[i]}")) {
              return ExemptionStatus.Exempt(noProxyUrlArray[i])
            }
          }
        }
      }
      return NotExempt(Proxy(HTTP, InetSocketAddress(hostname, port)))
    }

    /** Null for an https proxy: the connection to it isn't encrypted, so the login would leak. */
    override fun authenticator(): Authenticator? =
      if (username != null && password != null && protocol != "https") {
        info { "Setting proxy configuration for $this" }
        object : Authenticator {
          override fun authenticate(route: Route?, response: Response): Request? {
            val request = response.request
            // The proxy has already rejected this login, so sending it again won't help.
            if (request.header("Proxy-Authorization") != null) return null
            return request
              .newBuilder()
              .header("Proxy-Authorization", Credentials.basic(username, password))
              .build()
          }
        }
      } else null
  }
}

sealed class ExemptionStatus {
  object NoProxyConfigured : ExemptionStatus()
  data class Error(val errorMessage: String) : ExemptionStatus()
  data class Exempt(val url: String) : ExemptionStatus()
  data class NotExempt(val proxy: Proxy) : ExemptionStatus()
}
