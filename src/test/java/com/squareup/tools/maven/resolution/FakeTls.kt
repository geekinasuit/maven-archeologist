package com.squareup.tools.maven.resolution

import java.io.File
import java.nio.file.Files
import java.security.KeyStore
import java.util.concurrent.TimeUnit.SECONDS
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** TLS with a new self-signed certificate, for a [FakeHttpServer] and a client that trusts it. */
internal class FakeTls {
  private val keyStore = generateKeyStore()

  val trustManager: X509TrustManager =
    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
      .apply { init(keyStore) }
      .trustManagers.filterIsInstance<X509TrustManager>().single()

  val context: SSLContext = SSLContext.getInstance("TLS").apply {
    val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
    keys.init(keyStore, PASSWORD.toCharArray())
    init(keys.keyManagers, arrayOf(trustManager), null)
  }

  /** The JDK has no public API for making a certificate, so this runs its keytool. */
  private fun generateKeyStore(): KeyStore {
    val dir = Files.createTempDirectory("fake-tls-").toFile()
    try {
      val file = File(dir, "keys.p12")
      val keytool = ProcessBuilder(
        "${System.getProperty("java.home")}/bin/keytool", "-genkeypair", "-alias", "fake",
        "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=localhost", "-storetype", "PKCS12",
        "-storepass", PASSWORD, "-keystore", file.path
      ).redirectErrorStream(true).redirectOutput(File(dir, "log")).start()
      check(keytool.waitFor(30, SECONDS) && keytool.exitValue() == 0) {
        "keytool failed: ${File(dir, "log").readText()}"
      }
      return KeyStore.getInstance("PKCS12").apply {
        file.inputStream().use { load(it, PASSWORD.toCharArray()) }
      }
    } finally {
      dir.deleteRecursively()
    }
  }

  private companion object {
    const val PASSWORD = "not-a-secret"
  }
}
