/*
 * Copyright 2020 Square Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
@file:JvmName("ResolutionTest")
package com.squareup.tools.maven.resolution

import com.google.common.truth.Truth.assertThat
import com.squareup.tools.maven.resolution.FetchStatus.ERROR
import com.squareup.tools.maven.resolution.FetchStatus.INVALID_HASH
import com.squareup.tools.maven.resolution.FetchStatus.RepositoryFetchStatus
import com.squareup.tools.maven.resolution.FetchStatus.RepositoryFetchStatus.FETCH_ERROR
import com.squareup.tools.maven.resolution.FetchStatus.RepositoryFetchStatus.NOT_FOUND
import com.squareup.tools.maven.resolution.FetchStatus.RepositoryFetchStatus.SUCCESSFUL
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.ConnectException
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import org.apache.maven.model.Repository
import org.apache.maven.model.RepositoryPolicy
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test

class ResolutionTest {
  private val orphanParent = """<parent>
      <groupId>foo.bar</groupId><artifactId>orphan-parent</artifactId><version>1</version>
      <relativePath/>
    </parent>"""
  private val bomImport = """<dependencyManagement><dependencies><dependency>
      <groupId>foo.bar</groupId><artifactId>imported-bom</artifactId><version>1</version>
      <type>pom</type><scope>import</scope>
    </dependency></dependencies></dependencyManagement>"""
  private val cacheDir = Files.createTempDirectory("resolution-test-")
  private val repoId = "fake-repo"
  private val repoUrl = "fake://repo"
  private val repositories = listOf(Repository().apply {
    id = repoId
    releases = RepositoryPolicy().apply { enabled = "true" }
    url = repoUrl
  })
  private val fakeFetcher = FakeFetcher(
      cacheDir = cacheDir,
      repositoriesContent = mapOf(repoId to mutableMapOf<String, String>()
        .fakeArtifact(
            repoUrl = "fake://repo",
            coordinate = "foo.bar:bar:1",
            suffix = "txt",
            pomContent = """<?xml version="1.0" encoding="UTF-8"?>
                <project><modelVersion>4.0.0</modelVersion>
                  <groupId>foo.bar</groupId>
                  <artifactId>bar</artifactId>
                  <version>1</version>
                  <packaging>txt</packaging> 
                </project>
                """.trimIndent(),
            fileContent = "bar\n",
            sourceContent = "sources",
            classifiedFiles = mapOf("extra" to ("extrastuff" to "bargle"))
        )
        .fakeArtifact(
          repoUrl = "fake://repo",
          coordinate = "foo.bar:baz:2",
          suffix = "txt",
          pomContent = """<?xml version="1.0" encoding="UTF-8"?>
                  <project><modelVersion>4.0.0</modelVersion>
                    <groupId>foo.bar</groupId>
                    <artifactId>baz</artifactId>
                    <version>2</version>
                    <packaging>txt</packaging> 
                  </project>
                  """.trimIndent(),
          fileContent = "baz\n"
        )
        .fakeArtifact(
          repoUrl = "fake://repo",
          coordinate = "foo.bar:system:2",
          suffix = "txt",
          pomContent = """<?xml version="1.0" encoding="UTF-8"?>
              <project><modelVersion>4.0.0</modelVersion>
                <groupId>foo.bar</groupId>
                <artifactId>system</artifactId>
                <version>2</version>
                <packaging>txt</packaging>
                <dependencies>
                  <dependency>
                    <groupId>some.random</groupId>
                    <artifactId>system-dependency</artifactId>
                    <version>1.0</version>
                    <scope>system</scope>
                    <systemPath>${"$"}{env.ANDROID_HOME}/platforms/android-29/android.jar</systemPath>
                  </dependency>
                </dependencies>
              </project>
              """.trimIndent(),
          fileContent = "baz\n"
        )
        .fakeArtifact(
          repoUrl = "fake://repo",
          coordinate = "foo.bar:bar-pom:1",
          suffix = "txt",
          pomContent = """<?xml version="1.0" encoding="UTF-8"?>
                  <project><modelVersion>4.0.0</modelVersion>
                    <groupId>foo.bar</groupId>
                    <artifactId>bar-pom</artifactId>
                    <version>1</version>
                    <packaging>pom</packaging> 
                  </project>
                  """.trimIndent()
        )
        .fakeArtifact(
          repoUrl = "fake://repo",
          coordinate = "foo.bar:bar-bom:1",
          suffix = "txt",
          pomContent = """<?xml version="1.0" encoding="UTF-8"?>
                  <project><modelVersion>4.0.0</modelVersion>
                    <groupId>foo.bar</groupId>
                    <artifactId>bar-bom</artifactId>
                    <version>1</version>
                    <packaging>bom</packaging>
                    <dependencies>
                      <groupId>foo.bar</groupId>
                      <artifactId>baz</artifactId>
                      <version>2</version>
                    </dependencies>
                  </project>
                  """.trimIndent()
        )
        .fakeArtifact(
          repoUrl = "fake://repo",
          coordinate = "foo.bar:managed-bom:1",
          suffix = "pom",
          pomContent = """<?xml version="1.0" encoding="UTF-8"?>
                  <project><modelVersion>4.0.0</modelVersion>
                    <groupId>foo.bar</groupId>
                    <artifactId>managed-bom</artifactId>
                    <version>1</version>
                    <packaging>pom</packaging>
                    <dependencyManagement>
                      <dependencies>
                        <dependency>
                          <groupId>foo.bar</groupId>
                          <artifactId>managed</artifactId>
                          <version>5</version>
                        </dependency>
                      </dependencies>
                    </dependencyManagement>
                  </project>
                  """.trimIndent()
        )
        .fakeArtifact(
          repoUrl = "fake://repo",
          coordinate = "foo.bar:parent:1",
          suffix = "pom",
          pomContent = """<?xml version="1.0" encoding="UTF-8"?>
                  <project><modelVersion>4.0.0</modelVersion>
                    <groupId>foo.bar</groupId>
                    <artifactId>parent</artifactId>
                    <version>1</version>
                    <packaging>pom</packaging>
                    <properties>
                      <baz.version>2</baz.version>
                    </properties>
                    <dependencyManagement>
                      <dependencies>
                        <dependency>
                          <groupId>foo.bar</groupId>
                          <artifactId>managed-bom</artifactId>
                          <version>1</version>
                          <type>pom</type>
                          <scope>import</scope>
                        </dependency>
                      </dependencies>
                    </dependencyManagement>
                  </project>
                  """.trimIndent()
        )
        .fakeArtifact(
          repoUrl = "fake://repo",
          coordinate = "foo.bar:child:1",
          suffix = "txt",
          pomContent = """<?xml version="1.0" encoding="UTF-8"?>
                  <project><modelVersion>4.0.0</modelVersion>
                    <parent>
                      <groupId>foo.bar</groupId>
                      <artifactId>parent</artifactId>
                      <version>1</version>
                      <relativePath/>
                    </parent>
                    <artifactId>child</artifactId>
                    <packaging>txt</packaging>
                    <dependencies>
                      <dependency>
                        <groupId>foo.bar</groupId>
                        <artifactId>baz</artifactId>
                        <version>${"$"}{baz.version}</version>
                      </dependency>
                      <dependency>
                        <groupId>foo.bar</groupId>
                        <artifactId>managed</artifactId>
                      </dependency>
                    </dependencies>
                  </project>
                  """.trimIndent(),
          fileContent = "child\n"
        )
      )
  )
  private val invalidHashFetcher = FakeFetcher(
    cacheDir = cacheDir,
    repositoriesContent = mapOf(repoId to mutableMapOf<String, String>()
      .fakeArtifact(
        repoUrl = "fake://repo",
        coordinate = "foo.bar:bar:1",
        suffix = "txt",
        pomContent = """<?xml version="1.0" encoding="UTF-8"?>
                  <project><modelVersion>4.0.0</modelVersion>
                    <groupId>foo.bar</groupId>
                    <artifactId>bar</artifactId>
                    <version>1</version>
                    <packaging>txt</packaging> 
                  </project>
                  """.trimIndent(),
        fileContent = "bar\n",
        sourceContent = "sources",
        realHash = false,
        classifiedFiles = mapOf("extra" to ("extrastuff" to "bargle"))
      )
    )
  )

  private val resolver = ArtifactResolver(
    cacheDir = cacheDir,
    fetcher = fakeFetcher,
    repositories = repositories
  )

  @After fun tearDown() {
    cacheDir.toFile().deleteRecursively()
    check(!cacheDir.exists) { "Failed to tear down and delete temp directory." }
  }

  @Test fun testBasicResolution() {
    val artifact = resolver.artifactFor("foo.bar:bar:1")
    assertThat(artifact.pom.localFile.exists).isFalse()
    val (status, resolved) = resolver.resolve(artifact)
    assertThat(status).isInstanceOf(SUCCESSFUL::class.java)
    assertThat(resolved).isNotNull()
    assertThat(resolved!!.pom.localFile.exists).isTrue()
    assertThat(resolved.pom.localFile.readText()).contains("<groupId>foo.bar</groupId>")
    assertThat(resolved.pom.localFile.readText()).contains("<artifactId>bar</artifactId>")
    assertThat(resolved.pom.localFile.readText()).contains("<version>1</version>")
  }

  @Test fun testPomOnlyResolution() {
    val artifact = resolver.artifactFor("foo.bar:bar-pom:1")
    assertThat(artifact.pom.localFile.exists).isFalse()
    val (status, resolved) = resolver.resolve(artifact)
    assertThat(status).isInstanceOf(SUCCESSFUL::class.java)
    assertThat(resolved).isNotNull()
    assertThat(resolved!!.pom.localFile.exists).isTrue()
    assertThat(resolved.pom.localFile).isEqualTo(resolved.main.localFile)
    assertThat(resolved.pom.localFile.readText()).contains("<groupId>foo.bar</groupId>")
    assertThat(resolved.pom.localFile.readText()).contains("<artifactId>bar-pom</artifactId>")
    assertThat(resolved.pom.localFile.readText()).contains("<version>1</version>")
    assertThat(resolved.pom.localFile.readText()).contains("<packaging>pom</packaging>")
  }

  @Test fun testBOMResolution() {
    val artifact = resolver.artifactFor("foo.bar:bar-bom:1")
    assertThat(artifact.pom.localFile.exists).isFalse()
    val (status, resolved) = resolver.resolve(artifact)
    assertThat(status).isInstanceOf(SUCCESSFUL::class.java)
    assertThat(resolved).isNotNull()
    assertThat(resolved!!.pom.localFile.exists).isTrue()
    assertThat(resolved.pom.localFile).isEqualTo(resolved.main.localFile)
    assertThat(resolved.pom.localFile.readText()).contains("<groupId>foo.bar</groupId>")
    assertThat(resolved.pom.localFile.readText()).contains("<artifactId>bar-bom</artifactId>")
    assertThat(resolved.pom.localFile.readText()).contains("<version>1</version>")
    assertThat(resolved.pom.localFile.readText()).contains("<packaging>bom</packaging>")
  }

  @Test fun testEffectiveModelResolution() {
    val (status, resolved) = resolver.resolve(resolver.artifactFor("foo.bar:child:1"))
    assertThat(status).isInstanceOf(SUCCESSFUL::class.java)
    val model = resolved!!.model
    assertThat(model.groupId).isEqualTo("foo.bar") // inherited from the parent
    assertThat(model.version).isEqualTo("1") // inherited from the parent
    assertThat(model.properties.getProperty("baz.version")).isEqualTo("2")
    val versions = model.dependencies.associate { it.artifactId to it.version }
    assertThat(versions).containsExactly(
      "baz", "2", // interpolated from the parent's property
      "managed", "5" // managed by the BOM the parent imports
    )
  }

  @Test fun testMissingParentFails() {
    val content = mutableMapOf<String, String>().fakePom("foo.bar:orphan:1", orphanParent)
    val (status, resolved) = resolverFor(content).resolve(resolver.artifactFor("foo.bar:orphan:1"))
    assertThat(resolved).isNull()
    assertThat(status).isInstanceOf(FETCH_ERROR::class.java)
    val message = (status as FETCH_ERROR).error!!.message
    assertThat(message).contains("foo.bar:orphan-parent:1")
    assertThat(message).contains("not found in any repository")
  }

  @Test fun testParentFetchErrorFails() {
    val content = mutableMapOf<String, String>()
      .fakePom("foo.bar:orphan:1", orphanParent)
      .fakePom("foo.bar:orphan-parent:1")
    val failures = mapOf(
      "$repoUrl/foo/bar/orphan-parent/1/orphan-parent-1.pom" to
        FETCH_ERROR(repository = repoId, message = "server on fire", responseCode = 503)
    )
    val (status, resolved) =
      resolverFor(content, failures).resolve(resolver.artifactFor("foo.bar:orphan:1"))
    assertThat(resolved).isNull()
    assertThat(status).isInstanceOf(FETCH_ERROR::class.java)
    val message = (status as FETCH_ERROR).error!!.message
    assertThat(message).contains("foo.bar:orphan-parent:1")
    assertThat(message).contains("$repoId: server on fire, response code 503")
  }

  @Test fun testMissingImportedBomFails() {
    val content = mutableMapOf<String, String>().fakePom("foo.bar:importer:1", bomImport)
    val (status, resolved) =
      resolverFor(content).resolve(resolver.artifactFor("foo.bar:importer:1"))
    assertThat(resolved).isNull()
    assertThat(status).isInstanceOf(FETCH_ERROR::class.java)
    assertThat((status as FETCH_ERROR).error!!.message).contains("foo.bar:imported-bom:1")
  }

  @Test fun testExceptionFetchingParentFails() {
    val content = mutableMapOf<String, String>().fakePom("foo.bar:orphan:1", orphanParent)
    val fetcher = FakeFetcher(cacheDir, mapOf(repoId to content))
    // Only parents and BOMs are fetched with fetchPom.
    val throwingFetcher = object : ArtifactFetcher by fetcher {
      override fun fetchPom(pom: PomFile, repositories: List<Repository>): FetchStatus =
        throw IOException("fetcher on fire")
    }
    val (status, resolved) =
      ArtifactResolver(cacheDir = cacheDir, fetcher = throwingFetcher, repositories = repositories)
        .resolve(resolver.artifactFor("foo.bar:orphan:1"))
    assertThat(resolved).isNull()
    assertThat(status).isInstanceOf(FETCH_ERROR::class.java)
    val message = (status as FETCH_ERROR).error!!.message
    assertThat(message).contains("foo.bar:orphan-parent:1")
    assertThat(message).contains("fetcher on fire")
  }

  @Test fun testParentFetchErrorGivesUnderlyingReason() {
    fun messageFor(parentStatus: FETCH_ERROR): String? {
      val content = mutableMapOf<String, String>().fakePom("foo.bar:orphan:1", orphanParent)
      val failures =
        mapOf("$repoUrl/foo/bar/orphan-parent/1/orphan-parent-1.pom" to parentStatus)
      val (status, _) =
        resolverFor(content, failures).resolve(resolver.artifactFor("foo.bar:orphan:1"))
      return (status as FETCH_ERROR).error!!.message
    }
    assertThat(messageFor(FETCH_ERROR(message = "Error fetching", error = IOException("disk full"))))
      .contains("disk full")
    assertThat(messageFor(FETCH_ERROR(error = SocketTimeoutException())))
      .contains("SocketTimeoutException")
  }

  @Test fun testLenientInvalidParentHashIsReported() {
    val content = mutableMapOf<String, String>()
      .fakePom("foo.bar:orphan:1", orphanParent)
      .fakePom("foo.bar:orphan-parent:1", realHash = false)
    val (status, resolved) = resolverFor(content).resolve(resolver.artifactFor("foo.bar:orphan:1"))
    assertThat(status).isInstanceOf(INVALID_HASH::class.java)
    assertThat(resolved).isNotNull()
  }

  @Test fun testLenientInvalidImportedBomHashIsReported() {
    val content = mutableMapOf<String, String>()
      .fakePom("foo.bar:importer:1", bomImport)
      .fakePom("foo.bar:imported-bom:1", realHash = false)
    val (status, resolved) =
      resolverFor(content).resolve(resolver.artifactFor("foo.bar:importer:1"))
    assertThat(status).isInstanceOf(INVALID_HASH::class.java)
    assertThat(resolved).isNotNull()
  }

  @Test fun testStrictInvalidParentHashFails() {
    val content = mutableMapOf<String, String>()
      .fakePom("foo.bar:orphan:1", orphanParent)
      .fakePom("foo.bar:orphan-parent:1", realHash = false)
    val (status, resolved) =
      resolverFor(content, strict = true).resolve(resolver.artifactFor("foo.bar:orphan:1"))
    assertThat(resolved).isNull()
    assertThat(status).isInstanceOf(FETCH_ERROR::class.java)
    val message = (status as FETCH_ERROR).error!!.message
    assertThat(message).contains("foo.bar:orphan-parent:1")
    assertThat(message).contains("hash validation")
  }

  private fun resolverFor(
    content: Map<String, String>,
    failures: Map<String, RepositoryFetchStatus> = mapOf(),
    strict: Boolean = false
  ) = ArtifactResolver(
    cacheDir = cacheDir,
    strictHashValidation = strict,
    fetcher = FakeFetcher(cacheDir, mapOf(repoId to content), failures),
    repositories = repositories
  )

  /** Adds a pom-packaged artifact, with [body] as the rest of its project element. */
  private fun MutableMap<String, String>.fakePom(
    coordinate: String,
    body: String = "",
    realHash: Boolean = true
  ): MutableMap<String, String> {
    val (groupId, artifactId, version) = coordinate.split(":")
    return fakeArtifact(
      repoUrl = repoUrl,
      coordinate = coordinate,
      suffix = "pom",
      pomContent = """<?xml version="1.0" encoding="UTF-8"?>
          <project><modelVersion>4.0.0</modelVersion>
            <groupId>$groupId</groupId>
            <artifactId>$artifactId</artifactId>
            <version>$version</version>
            <packaging>pom</packaging>
            $body
          </project>
          """.trimIndent(),
      realHash = realHash
    )
  }

  @Test fun testBasicResolutionFail() {
    val artifact = resolver.artifactFor("foo.bar:boq:1")
    val (status, resolved) = resolver.resolve(artifact)
    assertThat(status).isInstanceOf(NOT_FOUND::class.java)
    assertThat(resolved).isNull()
  }

  @Test fun testConnectionErrorsFail() {
    val badResolver = ArtifactResolver(
      cacheDir = cacheDir,
      fetcher = HttpArtifactFetcher(cacheDir),
      repositories = listOf(Repository().apply {
        id = repoId
        releases = RepositoryPolicy().apply { enabled = "true" }
        url = "https://localhost:443" // can't http connect to an ssh port.
      })
    )
    val artifact = badResolver.artifactFor("foo.bar:boq:1")
    assertThat(artifact.pom.localFile.exists).isFalse()
    val (status, resolved) = badResolver.resolve(artifact)
    assertThat(artifact.pom.localFile.exists).isFalse()
    assertThat(status).isInstanceOf(ERROR::class.java)
    assertThat(resolved).isNull()
    status as ERROR
    assertThat(status.errors).hasSize(1)
    val (_, fetchStatus) = status.errors.entries.first()
    assertThat(fetchStatus).isInstanceOf(FETCH_ERROR::class.java)
    fetchStatus as FETCH_ERROR
    val innerError = checkNotNull(fetchStatus.error)
    assertThat(innerError).isInstanceOf(ConnectException::class.java)
    assertThat(innerError.message).contains("Failed to connect to localhost")
    assertThat(innerError.message).contains(":443")
  }

  @Test fun testStrictInvalidHashesFail() {
    val fakeResolver = ArtifactResolver(
      cacheDir = cacheDir,
      strictHashValidation = true,
      fetcher = invalidHashFetcher,
      repositories = repositories
    )
    val artifact = fakeResolver.artifactFor("foo.bar:bar:1")
    assertThat(artifact.pom.localFile.exists).isFalse()
    val (status, resolved) = fakeResolver.resolve(artifact)
    assertThat(artifact.pom.localFile.exists).isFalse()
    assertThat(status).isInstanceOf(INVALID_HASH::class.java)
    assertThat(resolved).isNull()
  }

  @Test fun testLenientInvalidHashesFail() {
    val fakeResolver = ArtifactResolver(
      cacheDir = cacheDir,
      fetcher = invalidHashFetcher,
      repositories = repositories
    )
    val artifact = fakeResolver.artifactFor("foo.bar:bar:1")
    assertThat(artifact.pom.localFile.exists).isFalse()
    val (status, resolved) = fakeResolver.resolve(artifact)
    assertThat(artifact.pom.localFile.exists).isTrue()
    assertThat(status).isInstanceOf(INVALID_HASH::class.java)
    assertThat(resolved).isNotNull()
  }

  @Test fun testArtifactDownload() {
    val artifact = resolver.artifactFor("foo.bar:bar:1")
    assertThat(artifact.pom.localFile.exists).isFalse()
    val resolved = resolver.resolve(artifact).artifact
    assertThat(artifact.pom.localFile.exists).isTrue()
    requireNotNull(resolved)
    val mainStatus = resolver.downloadArtifact(resolved)
    assertThat(mainStatus).isInstanceOf(SUCCESSFUL::class.java)
  }

  @Test fun testSourcesDownload() {
    val artifact = resolver.artifactFor("foo.bar:bar:1")
    assertThat(artifact.pom.localFile.exists).isFalse()
    val resolved = resolver.resolve(artifact).artifact
    assertThat(artifact.pom.localFile.exists).isTrue()
    requireNotNull(resolved)
    val sourcesStatus = resolver.downloadSources(resolved)
    assertThat(sourcesStatus).isInstanceOf(SUCCESSFUL::class.java)
  }

  @Test fun testNoSourcesDownload() {
    val artifact = resolver.artifactFor("foo.bar:baz:2")
    assertThat(artifact.pom.localFile.exists).isFalse()
    val resolved = resolver.resolve(artifact).artifact
    assertThat(artifact.pom.localFile.exists).isTrue()
    requireNotNull(resolved)
    val sourcesStatus = resolver.downloadSources(resolved)
    assertThat(sourcesStatus).isInstanceOf(NOT_FOUND::class.java)
  }

  @Test fun testSubArtifactDownload() {
    val artifact = resolver.artifactFor("foo.bar:bar:1")
    assertThat(artifact.pom.localFile.exists).isFalse()
    val resolved = resolver.resolve(artifact).artifact
    assertThat(artifact.pom.localFile.exists).isTrue()
    requireNotNull(resolved)
    val classified = resolved.subArtifact("extra", "bargle")
    val classifiedStatus = resolver.downloadSubArtifact(classified)
    assertThat(classifiedStatus).isInstanceOf(SUCCESSFUL::class.java)
    assertThat(classified.localFile.toString())
      .isEqualTo("$cacheDir/foo/bar/bar/1/bar-1-extra.bargle")
    assertThat(classified.localFile.exists).isTrue()
  }

  @Test fun testSubArtifactNotFoundDownload() {
    val artifact = resolver.artifactFor("foo.bar:baz:2")
    assertThat(artifact.pom.localFile.exists).isFalse()
    val resolved = resolver.resolve(artifact).artifact
    assertThat(artifact.pom.localFile.exists).isTrue()
    requireNotNull(resolved)
    val classified = resolved.subArtifact("extra", "bargle")
    val classifiedStatus = resolver.downloadSubArtifact(classified)
    assertThat(classifiedStatus).isInstanceOf(NOT_FOUND::class.java)
  }

  @Test fun testSimpleDownload() {
    val (pom, file, sources) = resolver.download("foo.bar:bar:1", true)
    assertThat(pom.toString()).isEqualTo("$cacheDir/foo/bar/bar/1/bar-1.pom")
    assertThat(pom.exists).isTrue()
    assertThat(file.toString()).isEqualTo("$cacheDir/foo/bar/bar/1/bar-1.txt")
    assertThat(file.exists).isTrue()
    assertThat(sources).isNotNull()
    assertThat(sources!!.exists).isTrue()
    assertThat(sources.toString()).isEqualTo("$cacheDir/foo/bar/bar/1/bar-1-sources.jar")
  }

  @Test fun testSimpleDownloadNoSuchArtifact() {
    val e = assertThrows(IOException::class.java) { resolver.download("foo.bar:bar:9", true) }
    assertThat(e.message).contains("Could not resolve pom file for foo.bar:bar:9")
  }

  @Test fun testSimpleDownloadInvalidPomHashFails() {
    val content = mutableMapOf<String, String>().fakePom("foo.bar:lonely:1", realHash = false)
    assertDownloadKeepsFailing(content, "foo.bar:lonely:1", "lonely-1.pom")
  }

  @Test fun testSimpleDownloadInvalidParentHashFails() {
    val content = mutableMapOf<String, String>()
      .fakePom("foo.bar:orphan:1", orphanParent)
      .fakePom("foo.bar:orphan-parent:1", realHash = false)
    assertDownloadKeepsFailing(content, "foo.bar:orphan:1", "orphan-parent-1.pom")
  }

  @Test fun testSimpleDownloadInvalidImportedBomHashFails() {
    val content = mutableMapOf<String, String>()
      .fakePom("foo.bar:importer:1", bomImport)
      .fakePom("foo.bar:imported-bom:1", realHash = false)
    assertDownloadKeepsFailing(content, "foo.bar:importer:1", "imported-bom-1.pom")
  }

  @Test fun testSimpleDownloadInvalidMainHashFails() {
    val content = mutableMapOf<String, String>().fakeJar().withBadHash("jarred-1.jar")
    assertDownloadKeepsFailing(content, "foo.bar:jarred:1", "jarred-1.jar")
  }

  @Test fun testSimpleDownloadInvalidSourcesHashGivesNoSources() {
    val content = mutableMapOf<String, String>().fakeJar().withBadHash("jarred-1-sources.jar")
    repeat(2) {
      val (_, main, sources) = resolverFor(content).download("foo.bar:jarred:1", true)
      assertThat(main.exists).isTrue()
      assertThat(sources).isNull()
    }
  }

  @Test fun testSimpleDownloadInvalidPomHashFailsAfterAnotherFailure() {
    val content = mutableMapOf<String, String>()
      .fakePom("foo.bar:orphan:1", orphanParent, realHash = false)
    // The first failure is the missing parent. The bad POM must not be trusted once it turns up.
    assertThrows(IOException::class.java) {
      resolverFor(content).download("foo.bar:orphan:1", false)
    }
    content.fakePom("foo.bar:orphan-parent:1")
    assertDownloadKeepsFailing(content, "foo.bar:orphan:1", "orphan-1.pom")
  }

  @Test fun testSimpleDownloadDeletesInvalidPomWhenResolveThrows() {
    val content = mutableMapOf<String, String>().fakeJar().withBadHash("jarred-1.pom")
    val throwingResolver = ArtifactResolver(
      cacheDir = cacheDir,
      fetcher = FakeFetcher(cacheDir, mapOf(repoId to content)),
      repositories = repositories
    ) { throw IllegalStateException("interceptor on fire") }
    assertThrows(IllegalStateException::class.java) {
      throwingResolver.download("foo.bar:jarred:1", false)
    }
    assertThat(resolver.artifactFor("foo.bar:jarred:1").pom.localFile.exists).isFalse()
  }

  @Test fun testSimpleDownloadRecoversFromInvalidHash() {
    val content = mutableMapOf<String, String>()
      .fakePom("foo.bar:orphan:1", orphanParent)
      .fakePom("foo.bar:orphan-parent:1", realHash = false)
    assertDownloadKeepsFailing(content, "foo.bar:orphan:1", "orphan-parent-1.pom")
    // With no hash files to replace them, any bad ones left in the cache would still be used.
    content.keys.removeAll { it.endsWith("orphan-parent-1.pom.sha1") }
    content.keys.removeAll { it.endsWith("orphan-parent-1.pom.md5") }
    assertThat(resolverFor(content).download("foo.bar:orphan:1", false).pom.exists).isTrue()
  }

  @Test fun testStrictDownloadInvalidHashesFail() {
    for (badFile in listOf("jarred-1.pom", "jarred-1.module", "jarred-1.jar")) {
      val content = mutableMapOf<String, String>().fakeJar().withBadHash(badFile)
      assertDownloadKeepsFailing(content, "foo.bar:jarred:1", badFile, strict = true)
      cacheDir.resolve("foo").toFile().deleteRecursively()
    }
  }

  @Test fun testStrictInvalidPomHashesKeepFailing() {
    val badPom = mutableMapOf<String, String>().fakePom("foo.bar:lonely:1", realHash = false)
    val badParent = mutableMapOf<String, String>()
      .fakePom("foo.bar:orphan:1", orphanParent)
      .fakePom("foo.bar:orphan-parent:1", realHash = false)
    val badBom = mutableMapOf<String, String>()
      .fakePom("foo.bar:importer:1", bomImport)
      .fakePom("foo.bar:imported-bom:1", realHash = false)
    val badModule = mutableMapOf<String, String>().fakeJar().withBadHash("jarred-1.module")
    assertStrictResolveKeepsFailing(badPom, "foo.bar:lonely:1")
    assertStrictResolveKeepsFailing(badParent, "foo.bar:orphan:1")
    assertStrictResolveKeepsFailing(badBom, "foo.bar:importer:1")
    assertStrictResolveKeepsFailing(badModule, "foo.bar:jarred:1")
  }

  @Test fun testStrictInvalidArtifactHashesKeepFailing() {
    val content = mutableMapOf<String, String>().fakeJar()
      .withBadHash("jarred-1.jar")
      .withBadHash("jarred-1-sources.jar")
      .withBadHash("jarred-1-extra.zip")
    val strictResolver = resolverFor(content, strict = true)
    val resolved = strictResolver.resolve(resolver.artifactFor("foo.bar:jarred:1")).artifact!!
    val extra = resolved.subArtifact("extra", "zip")
    repeat(2) {
      assertThat(strictResolver.downloadArtifact(resolved)).isEqualTo(INVALID_HASH)
      assertThat(strictResolver.downloadSources(resolved)).isEqualTo(INVALID_HASH)
      assertThat(strictResolver.downloadSubArtifact(extra)).isEqualTo(INVALID_HASH)
    }
  }

  @Test fun testLenientInvalidArtifactHashKeepsFile() {
    val content = mutableMapOf<String, String>().fakeJar().withBadHash("jarred-1.jar")
    val lenientResolver = resolverFor(content)
    val resolved = lenientResolver.resolve(resolver.artifactFor("foo.bar:jarred:1")).artifact!!
    assertThat(lenientResolver.downloadArtifact(resolved)).isEqualTo(INVALID_HASH)
    assertThat(resolved.main.localFile.exists).isTrue()
  }

  /** Adds foo.bar:jarred:1, which has every kind of file, all with correct hashes. */
  private fun MutableMap<String, String>.fakeJar() = fakeArtifact(
    repoUrl = repoUrl,
    coordinate = "foo.bar:jarred:1",
    suffix = "jar",
    pomContent = """<?xml version="1.0" encoding="UTF-8"?>
        <project><modelVersion>4.0.0</modelVersion>
          <groupId>foo.bar</groupId><artifactId>jarred</artifactId><version>1</version>
        </project>
        """.trimIndent(),
    fileContent = "jar",
    gradleModuleContent = """{
        "formatVersion": "1.1",
        "component": { "group": "foo.bar", "module": "jarred", "version": "1" },
        "createdBy": { "fake": { "version": "1" } },
        "variants": []
      }""",
    sourceContent = "sources",
    classifiedFiles = mapOf("extra" to ("extrastuff" to "zip"))
  )

  private fun MutableMap<String, String>.withBadHash(fileName: String) = apply {
    val url = keys.single { it.endsWith("/$fileName") }
    put("$url.sha1", "badhash")
  }

  /** Asserts that [badFile] fails a download, and that leaving it cached doesn't fix the next one. */
  private fun assertDownloadKeepsFailing(
    content: Map<String, String>,
    coordinate: String,
    badFile: String,
    strict: Boolean = false
  ) = repeat(2) {
    val e = assertThrows(IOException::class.java) {
      resolverFor(content, strict = strict).download(coordinate, false)
    }
    assertThat(e.message).contains(coordinate)
    assertThat(e.message).contains(badFile)
    assertThat(e.message).contains("failed hash validation")
  }

  private fun assertStrictResolveKeepsFailing(content: Map<String, String>, coordinate: String) =
    repeat(2) {
      val (status, resolved) =
        resolverFor(content, strict = true).resolve(resolver.artifactFor(coordinate))
      assertThat(status).isNotInstanceOf(SUCCESSFUL::class.java)
      assertThat(resolved).isNull()
    }

  @Test fun testSimpleDownloadNoSources() {
    val (pom, file, sources) = resolver.download("foo.bar:baz:2", true)
    assertThat(pom.toString()).isEqualTo("$cacheDir/foo/bar/baz/2/baz-2.pom")
    assertThat(pom.exists).isTrue()
    assertThat(file.toString()).isEqualTo("$cacheDir/foo/bar/baz/2/baz-2.txt")
    assertThat(file.exists).isTrue()
    assertThat(sources).isNull()
  }

  @Test fun testFetchAvoidance() {
    assertThat(fakeFetcher.count).isEqualTo(0)
    resolver.download("foo.bar:bar:1", true)
    assertThat(fakeFetcher.count).isEqualTo(12)
    resolver.download("foo.bar:bar:1", true)
    assertThat(fakeFetcher.count).isEqualTo(12)
  }

  @Test fun testFetchAvoidanceNoSources() {
    assertThat(fakeFetcher.count).isEqualTo(0)
    resolver.download("foo.bar:bar:1", false)
    assertThat(fakeFetcher.count).isEqualTo(9)
    resolver.download("foo.bar:bar:1", true)
    assertThat(fakeFetcher.count).isEqualTo(12)
  }

  @Test fun testLegacySimpleDownloadNoSources() {
    val (pom, file) = resolver.download("foo.bar:baz:2")
    assertThat(pom.toString()).isEqualTo("$cacheDir/foo/bar/baz/2/baz-2.pom")
    assertThat(pom.exists).isTrue()
    assertThat(file.toString()).isEqualTo("$cacheDir/foo/bar/baz/2/baz-2.txt")
    assertThat(file.exists).isTrue()
  }

  @Test fun testInterception() {
    val count = AtomicInteger(0)
    val resolver = ArtifactResolver(
      cacheDir = cacheDir,
      fetcher = fakeFetcher,
      repositories = repositories
    ) { model ->
      model.apply {
        dependencies = dependencies.filter { dep -> dep.scope != "system" }
        count.incrementAndGet()
      }
    }
    val artifact = resolver.artifactFor("foo.bar:system:2")
    assertThat(artifact.pom.localFile.exists).isFalse()
    val (status, resolved) = resolver.resolve(artifact)
    assertThat(artifact.pom.localFile.exists).isTrue()
    assertThat(status).isInstanceOf(SUCCESSFUL::class.java)
    assertThat(resolved).isNotNull()
    assertThat(resolved!!.model.dependencies).hasSize(0)
    assertThat(count.get()).isEqualTo(1)
  }
}
