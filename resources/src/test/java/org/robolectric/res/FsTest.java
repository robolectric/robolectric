package org.robolectric.res;

import static com.google.common.truth.Truth.assertThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class FsTest {
  @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();

  @Test
  public void fromUrl_jarInDirectory_findsEntry() throws Exception {
    assertThat(readEntry(createJar("directory").toUri().toString())).isEqualTo("content");
  }

  @Test
  public void fromUrl_jarInDirectoryWithEscapedCharacters_findsEntry() throws Exception {
    Path jar = createJar("a directory with 100% #special characters");

    assertThat(readEntry(jar.toUri().toString())).isEqualTo("content");
  }

  @Test
  public void fromUrl_jarInDirectoryWithNonAsciiCharacters_findsEntry() throws Exception {
    Path jar = createJar("d\u00e9p\u00f4t");

    // This constructor leaves characters outside of ASCII as they are, Path.toUri() escapes them.
    URI unescaped = new URI("file", "", jar.toUri().getPath(), null, null);

    assertThat(readEntry(jar.toUri().toString())).isEqualTo("content");
    assertThat(readEntry(unescaped.toString())).isEqualTo("content");
  }

  @Test
  public void fromUrl_jarEntryNameWithEscapedCharacters_findsEntry() throws Exception {
    Path jar = createJar("directory");

    assertThat(read("jar:" + jar.toUri() + "!/res/an%20entry%20%231.txt")).isEqualTo("content");
  }

  @Test
  public void fromUrl_jarWithoutEntryName_returnsEmptyPath() throws Exception {
    Path jar = createJar("directory");

    assertThat(Fs.fromUrl(new URL("jar:" + jar.toUri() + "!/")).toString()).isEmpty();
  }

  private Path createJar(String directory) throws IOException {
    Path jar = temporaryFolder.newFolder(directory).toPath().resolve("test.jar");
    try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar))) {
      out.putNextEntry(new ZipEntry("res/entry.txt"));
      out.write("content".getBytes(UTF_8));
      out.putNextEntry(new ZipEntry("res/an entry #1.txt"));
      out.write("content".getBytes(UTF_8));
    }
    return jar;
  }

  private static String readEntry(String jarUri) throws IOException {
    return read("jar:" + jarUri + "!/res/entry.txt");
  }

  private static String read(String url) throws IOException {
    Path entry = Fs.fromUrl(new URL(url));
    return new String(Files.readAllBytes(entry), UTF_8);
  }
}
