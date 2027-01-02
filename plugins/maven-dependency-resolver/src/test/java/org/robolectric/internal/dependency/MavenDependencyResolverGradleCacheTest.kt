package org.robolectric.internal.dependency

import com.google.common.hash.Hashing
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.MoreExecutors
import java.io.File
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

/** Tests where [MavenDependencyResolver] keeps its downloads when Gradle runs the tests. */
@RunWith(JUnit4::class)
class MavenDependencyResolverGradleCacheTest {
  @get:Rule val temporaryFolder = TemporaryFolder()

  private val savedProperties = PROPERTIES.associateWith { System.getProperty(it) }
  private lateinit var remote: File
  private lateinit var mavenLocal: File
  private lateinit var gradleCaches: File
  private lateinit var robolectricCache: File

  @Before
  fun setUp() {
    val home = temporaryFolder.newFolder("home")
    remote = temporaryFolder.newFolder("remote")
    mavenLocal = File(home, ".m2/repository")
    gradleCaches = File(home, ".gradle/caches").apply { mkdirs() }
    robolectricCache = File(gradleCaches, "robolectric")
    System.setProperty("user.home", home.path)
    System.setProperty("org.gradle.test.worker", "1")
    System.clearProperty("maven.repo.local")
  }

  @After
  fun tearDown() {
    for ((name, value) in savedProperties) {
      if (value == null) System.clearProperty(name) else System.setProperty(name, value)
    }
  }

  @Test
  fun gradle_downloadsToGradleCache() {
    addRemoteArtifact(JAR)

    assertThat(resolve(JAR)).isEqualTo(jarIn(robolectricCache, JAR))
    assertThat(jarIn(robolectricCache, JAR).readText()).isEqualTo(CONTENTS)
    assertThat(mavenLocal.exists()).isFalse()
  }

  @Test
  fun gradle_usesJarInMavenLocal() {
    addJar(mavenLocal, JAR)

    assertThat(resolve(JAR)).isEqualTo(jarIn(mavenLocal, JAR))
    assertThat(robolectricCache.exists()).isFalse()
  }

  @Test
  fun gradle_mixesMavenLocalAndDownloadsInOrder() {
    addJar(mavenLocal, OTHER_JAR)
    addRemoteArtifact(JAR)

    val urls = TestResolver().getLocalArtifactUrls(JAR, OTHER_JAR)

    assertThat(urls.map { File(it.toURI()) })
      .containsExactly(jarIn(robolectricCache, JAR), jarIn(mavenLocal, OTHER_JAR))
      .inOrder()
  }

  @Test
  fun notGradle_downloadsToMavenLocal() {
    System.clearProperty("org.gradle.test.worker")
    addRemoteArtifact(JAR)

    assertThat(resolve(JAR)).isEqualTo(jarIn(mavenLocal, JAR))
    assertThat(robolectricCache.exists()).isFalse()
  }

  @Test
  fun gradleWithoutCache_downloadsToMavenLocal() {
    assertThat(gradleCaches.delete()).isTrue()
    addRemoteArtifact(JAR)

    assertThat(resolve(JAR)).isEqualTo(jarIn(mavenLocal, JAR))
  }

  @Test
  fun gradle_configuredRepositoryIsUsed() {
    val configured = temporaryFolder.newFolder("configured")
    System.setProperty("maven.repo.local", configured.path)
    addRemoteArtifact(JAR)

    assertThat(resolve(JAR)).isEqualTo(jarIn(configured, JAR))
    assertThat(robolectricCache.exists()).isFalse()
  }

  @Test
  fun gradle_deletesVersionsThatWereNotUsedForAMonth() {
    val unused = addJar(robolectricCache, OTHER_JAR, unusedDays = 31)
    val recent = addJar(robolectricCache, RECENT_JAR, unusedDays = 29)
    addRemoteArtifact(JAR)

    resolve(JAR)

    assertThat(unused.parentFile.exists()).isFalse()
    assertThat(recent.exists()).isTrue()
  }

  @Test
  fun gradle_keepsUnusedVersionsIfNothingIsDownloaded() {
    val unused = addJar(robolectricCache, OTHER_JAR, unusedDays = 31)
    addJar(robolectricCache, JAR)

    resolve(JAR)

    assertThat(unused.exists()).isTrue()
  }

  @Test
  fun gradle_keepsVersionThatIsUsedAgain() {
    val jar = addJar(robolectricCache, OTHER_JAR, unusedDays = 31)
    addRemoteArtifact(JAR)

    resolve(OTHER_JAR)
    resolve(JAR)

    assertThat(jar.exists()).isTrue()
  }

  @Test
  fun mavenLocal_keepsUnusedVersions() {
    System.clearProperty("org.gradle.test.worker")
    val unused = addJar(mavenLocal, OTHER_JAR, unusedDays = 31)
    addRemoteArtifact(JAR)

    resolve(JAR)

    assertThat(unused.exists()).isTrue()
  }

  private fun resolve(dependency: DependencyJar) =
    File(TestResolver().getLocalArtifactUrl(dependency).toURI())

  private fun jarIn(repository: File, dependency: DependencyJar) =
    File(repository, MavenJarArtifact(dependency).jarPath())

  private fun addJar(repository: File, dependency: DependencyJar, unusedDays: Long = 0): File {
    val jar = jarIn(repository, dependency)
    jar.parentFile.mkdirs()
    jar.writeText(CONTENTS)
    val lastUse = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(unusedDays)
    assertThat(jar.parentFile.setLastModified(lastUse)).isTrue()
    return jar
  }

  private fun addRemoteArtifact(dependency: DependencyJar) {
    val artifact = MavenJarArtifact(dependency)
    val sha512 = Hashing.sha512().hashString(CONTENTS, UTF_8).toString()
    addJar(remote, dependency)
    File(remote, artifact.pomPath()).writeText(CONTENTS)
    File(remote, artifact.jarSha512Path()).writeText(sha512)
    File(remote, artifact.pomSha512Path()).writeText(sha512)
  }

  private inner class TestResolver :
    MavenDependencyResolver(remote.toURI().toString(), null, null, null, null, 0) {
    // Ignores the GRADLE_USER_HOME environment variable of the build that runs this test.
    override fun getGradleUserHome(): File = gradleCaches.parentFile

    override fun createExecutorService(): ExecutorService = MoreExecutors.newDirectExecutorService()
  }

  private companion object {
    const val CONTENTS = "contents"
    val PROPERTIES = listOf("user.home", "org.gradle.test.worker", "maven.repo.local")
    val JAR = DependencyJar("org.robolectric", "android-all-instrumented", "3")
    val RECENT_JAR = DependencyJar("org.robolectric", "android-all-instrumented", "2")
    val OTHER_JAR = DependencyJar("org.robolectric", "android-all-instrumented", "1")
  }
}
