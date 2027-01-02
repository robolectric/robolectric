package org.robolectric.internal.dependency;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Strings;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Interner;
import com.google.common.collect.Interners;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.annotation.Nullable;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.robolectric.MavenRoboSettings;
import org.robolectric.util.Logger;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * This class is mainly responsible for fetching Android framework JAR dependencies from
 * MavenCentral. Initially the fetching was being done with maven-ant-tasks, but that dependency
 * become outdated and unmaintained and had security vulnerabilities.
 *
 * <p>There was an initial attempt to use maven-resolver for this, but that depends on a newer
 * version of Apache Http Client that is not compatible with the one expected to be on the classpath
 * for Android 16-18.
 *
 * <p>This uses only basic {@link java.net.HttpURLConnection} for fetching. In general using an HTTP
 * client library here could create conflicts with the ones in the Android system.
 *
 * @see <a href="https://maven.apache.org/ant-tasks/">maven-ant-tasks</a>
 * @see <a href="https://maven.apache.org/resolver/index.html">Maven Resolver</a>
 */
public class MavenDependencyResolver implements DependencyResolver {

  private static final Interner<String> DOWNLOAD_LOCKS = Interners.newWeakInterner();

  private static final String MAVEN_CENTRAL_URL = "https://repo1.maven.org/maven2";

  /**
   * Google's mirror of Maven Central, which serves the same files. Maven Central rate limits
   * downloads with 429 responses, for example when many CI jobs download the SDK jars at once.
   */
  private static final String MAVEN_CENTRAL_GOOGLE_MIRROR_URL =
      "https://maven-central.storage-download.googleapis.com/maven2";

  /** How long Gradle keeps the dependencies that it downloaded and that no build used. */
  private static final Duration UNUSED_VERSION_RETENTION = Duration.ofDays(30);

  private final MavenArtifactFetcher mavenArtifactFetcher;
  private final File localRepositoryDir;
  private final boolean usesGradleCache;

  public MavenDependencyResolver() {
    this(
        MavenRoboSettings.getMavenRepositoryUrl(),
        MavenRoboSettings.getMavenRepositoryId(),
        MavenRoboSettings.getMavenRepositoryUserName(),
        MavenRoboSettings.getMavenRepositoryPassword(),
        MavenRoboSettings.getMavenProxyHost(),
        MavenRoboSettings.getMavenProxyPort());
  }

  public MavenDependencyResolver(
      String repositoryUrl,
      String repositoryId,
      String repositoryUserName,
      String repositoryPassword,
      String proxyHost,
      int proxyPort) {
    this.localRepositoryDir = getLocalRepositoryDir();
    this.usesGradleCache = localRepositoryDir.equals(getGradleCacheDir());
    this.mavenArtifactFetcher =
        createMavenFetcher(
            repositoryUrl,
            repositoryUserName,
            repositoryPassword,
            proxyHost,
            proxyPort,
            localRepositoryDir,
            createExecutorService());
  }

  /**
   * Get an array of local artifact URLs for the given dependencies. The order of the URLs is
   * guaranteed to be the same as the input order of dependencies, i.e., urls[i] is the local
   * artifact URL for dependencies[i].
   */
  @SuppressWarnings("NewApi")
  public URL[] getLocalArtifactUrls(DependencyJar... dependencies) {
    List<MavenJarArtifact> artifacts = new ArrayList<>(dependencies.length);
    for (DependencyJar dependencyJar : dependencies) {
      artifacts.add(new MavenJarArtifact(dependencyJar));
    }
    URL[] urls = new URL[dependencies.length];
    List<MavenJarArtifact> artifactsToFetch = new ArrayList<>();
    try {
      for (int i = 0; i < artifacts.size(); i++) {
        MavenJarArtifact artifact = artifacts.get(i);
        File jar = new File(getDefaultMavenRepositoryDir(), artifact.jarPath());
        if (!usesGradleCache || !jar.exists()) {
          artifactsToFetch.add(artifact);
          jar = new File(localRepositoryDir, artifact.jarPath());
        }
        urls[i] = jar.toURI().toURL();
      }
    } catch (MalformedURLException e) {
      throw new AssertionError(e);
    }
    if (!artifactsToFetch.isEmpty()) {
      fetchArtifacts(artifactsToFetch);
    }
    return urls;
  }

  private void fetchArtifacts(List<MavenJarArtifact> artifacts) {
    File lockFile = createLockFile();
    boolean canWriteLock = lockFile.exists() ? lockFile.canWrite() : localRepositoryDir.canWrite();
    // Populated caches still work when their lock file cannot be written.
    if (!canWriteLock && areCached(artifacts)) {
      return;
    }
    // File locks coordinate processes, but overlapping locks in the same JVM throw instead of wait.
    try {
      synchronized (DOWNLOAD_LOCKS.intern(lockFile.getCanonicalPath())) {
        try (RandomAccessFile raf = new RandomAccessFile(lockFile, "rw");
            FileChannel channel = raf.getChannel();
            FileLock ignored = channel.lock()) {
          boolean allCached = areCached(artifacts);
          for (MavenJarArtifact artifact : artifacts) {
            mavenArtifactFetcher.fetchArtifact(artifact);
          }
          if (usesGradleCache) {
            artifacts.forEach(this::recordUse);
            // Otherwise a cache that a build server restored with old times would lose SDKs that
            // this run still needs.
            if (!allCached) {
              deleteUnusedVersions(artifacts);
            }
          }
        }
      }
    } catch (IOException e) {
      throw new IllegalStateException("Couldn't create lock file " + lockFile, e);
    }
    // Keep the lock file: deleting it lets another process lock a different inode.
  }

  private boolean areCached(List<MavenJarArtifact> artifacts) {
    return artifacts.stream()
        .allMatch(artifact -> new File(localRepositoryDir, artifact.jarPath()).exists());
  }

  /** Stores the last use of a version as the modification time of its directory. */
  private void recordUse(MavenJarArtifact artifact) {
    getVersionDir(artifact).setLastModified(System.currentTimeMillis());
  }

  private File getVersionDir(MavenJarArtifact artifact) {
    return new File(localRepositoryDir, artifact.jarPath()).getParentFile();
  }

  /**
   * Deletes the versions of the given artifacts that haven't been used for a while, because Gradle
   * doesn't clean this directory.
   */
  private void deleteUnusedVersions(List<MavenJarArtifact> artifacts) {
    long now = System.currentTimeMillis();
    Set<File> artifactDirs = new HashSet<>();
    for (MavenJarArtifact artifact : artifacts) {
      artifactDirs.add(getVersionDir(artifact).getParentFile());
    }
    for (File artifactDir : artifactDirs) {
      for (File versionDir : listFiles(artifactDir)) {
        if (now - versionDir.lastModified() > UNUSED_VERSION_RETENTION.toMillis()) {
          for (File file : listFiles(versionDir)) {
            file.delete();
          }
          versionDir.delete();
        }
      }
    }
  }

  private static File[] listFiles(File dir) {
    File[] files = dir.listFiles();
    return files == null ? new File[0] : files;
  }

  protected File createLockFile() {
    try {
      Files.createDirectories(localRepositoryDir.toPath());
    } catch (IOException e) {
      throw new IllegalStateException(
          "Couldn't create repository directory " + localRepositoryDir, e);
    }
    return new File(localRepositoryDir, ".robolectric-download-lock");
  }

  @Override
  public URL getLocalArtifactUrl(DependencyJar dependency) {
    URL[] urls = getLocalArtifactUrls(dependency);
    if (urls.length > 0) {
      return urls[0];
    }
    return null;
  }

  /**
   * Locates the directory to download to. This is the local Maven repository, unless Gradle runs
   * the tests and no other repository is configured. Then it is a directory in Gradle's cache, so
   * that build servers that keep Gradle's cache between builds also keep the SDK jars.
   */
  protected File getLocalRepositoryDir() {
    String localRepoDir = System.getProperty("maven.repo.local");
    if (!Strings.isNullOrEmpty(localRepoDir)) {
      return new File(localRepoDir);
    }
    String settingsRepoDir = getLocalRepositoryFromSettings(getMavenHome());
    if (!Strings.isNullOrEmpty(settingsRepoDir)) {
      return new File(settingsRepoDir);
    }
    File gradleCacheDir = getGradleCacheDir();
    return gradleCacheDir != null ? gradleCacheDir : getDefaultMavenRepositoryDir();
  }

  private static File getMavenHome() {
    return new File(System.getProperty("user.home"), ".m2");
  }

  private static File getDefaultMavenRepositoryDir() {
    return new File(getMavenHome(), "repository");
  }

  /** Returns null if Gradle doesn't run the tests, or if its cache can't be used. */
  @Nullable
  private File getGradleCacheDir() {
    // Gradle sets this in the JVMs that run tests.
    if (System.getProperty("org.gradle.test.worker") == null) {
      return null;
    }
    File caches = new File(getGradleUserHome(), "caches");
    File gradleCacheDir = new File(caches, "robolectric");
    return gradleCacheDir.isDirectory() || caches.canWrite() ? gradleCacheDir : null;
  }

  @VisibleForTesting
  File getGradleUserHome() {
    String gradleUserHome = System.getenv("GRADLE_USER_HOME");
    return Strings.isNullOrEmpty(gradleUserHome)
        ? new File(System.getProperty("user.home"), ".gradle")
        : new File(gradleUserHome);
  }

  private String getLocalRepositoryFromSettings(File mavenHome) {
    File mavenSettings = new File(mavenHome, "settings.xml");
    if (!mavenSettings.exists() || !mavenSettings.isFile()) {
      return null;
    }
    try {
      DocumentBuilder builder = DocumentBuilderFactory.newInstance().newDocumentBuilder();
      Document document = builder.parse(mavenSettings);
      NodeList nodeList = document.getElementsByTagName("localRepository");

      if (nodeList.getLength() != 0) {
        Node node = nodeList.item(0);
        String repository = node.getTextContent();

        if (repository == null) {
          return null;
        }
        return repository.trim();
      }
    } catch (ParserConfigurationException | IOException | SAXException e) {
      Logger.error("Error reading settings.xml", e);
    }
    return null;
  }

  protected MavenArtifactFetcher createMavenFetcher(
      String repositoryUrl,
      String repositoryUserName,
      String repositoryPassword,
      String proxyHost,
      int proxyPort,
      File localRepositoryDir,
      ExecutorService executorService) {
    return new MavenArtifactFetcher(
        repositoryUrls(repositoryUrl, repositoryUserName),
        repositoryUserName,
        repositoryPassword,
        proxyHost,
        proxyPort,
        localRepositoryDir,
        executorService);
  }

  /**
   * Returns the repositories to fetch from. Maven Central falls back to Google's mirror of it. Any
   * other repository, or one with credentials, which shouldn't be sent to another host, is used
   * alone.
   */
  @VisibleForTesting
  static ImmutableList<String> repositoryUrls(String repositoryUrl, String repositoryUserName) {
    if (Strings.isNullOrEmpty(repositoryUserName)
        && stripTrailingSlash(repositoryUrl).equals(MAVEN_CENTRAL_URL)) {
      return ImmutableList.of(repositoryUrl, MAVEN_CENTRAL_GOOGLE_MIRROR_URL);
    }
    return ImmutableList.of(repositoryUrl);
  }

  private static String stripTrailingSlash(String url) {
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }

  protected ExecutorService createExecutorService() {
    return Executors.newFixedThreadPool(2);
  }
}
