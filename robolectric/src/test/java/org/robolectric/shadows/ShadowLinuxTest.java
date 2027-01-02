package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.O;
import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.io.File;
import java.io.FileDescriptor;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

/** Unit tests for {@link ShadowLinux} and {@link ShadowPosix}. */
@RunWith(AndroidJUnit4.class)
public final class ShadowLinuxTest {

  @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();

  @Test
  public void readlink_symlink_returnsTargetPath() throws Exception {
    Path target = temporaryFolder.newFile("target.txt").toPath();
    Path link = temporaryFolder.getRoot().toPath().resolve("link.txt");
    Files.createSymbolicLink(link, target);

    assertThat(Os.readlink(link.toString())).isEqualTo(target.toString());
  }

  @Test
  public void readlink_regularFile_throwsEinval() throws Exception {
    Path regularFile = temporaryFolder.newFile("regular.txt").toPath();

    ErrnoException exception =
        assertThrows(ErrnoException.class, () -> Os.readlink(regularFile.toString()));
    assertThat(exception.errno).isEqualTo(OsConstants.EINVAL);
  }

  @Test
  public void readlink_nonExistentPath_throwsEnoent() {
    Path missing = temporaryFolder.getRoot().toPath().resolve("does_not_exist");

    ErrnoException exception =
        assertThrows(ErrnoException.class, () -> Os.readlink(missing.toString()));
    assertThat(exception.errno).isEqualTo(OsConstants.ENOENT);
  }

  @Test
  public void readlink_nullPath_throwsEfault() {
    ErrnoException exception = assertThrows(ErrnoException.class, () -> Os.readlink(null));
    assertThat(exception.errno).isEqualTo(OsConstants.EFAULT);
  }

  @Test
  public void symlink_createsSymbolicLinkReadableByReadlink() throws Exception {
    Path target = temporaryFolder.newFile("symlink_target.txt").toPath();
    Path link = temporaryFolder.getRoot().toPath().resolve("created_link.txt");

    Os.symlink(target.toString(), link.toString());

    assertThat(Files.isSymbolicLink(link)).isTrue();
    assertThat(Os.readlink(link.toString())).isEqualTo(target.toString());
  }

  @Test
  public void symlink_existingTarget_throwsEexist() throws Exception {
    Path target = temporaryFolder.newFile("target2.txt").toPath();
    Path existing = temporaryFolder.newFile("existing.txt").toPath();

    ErrnoException exception =
        assertThrows(
            ErrnoException.class, () -> Os.symlink(target.toString(), existing.toString()));
    assertThat(exception.errno).isEqualTo(OsConstants.EEXIST);
  }

  @Test
  public void symlink_nullPath_throwsEfault() {
    ErrnoException exception = assertThrows(ErrnoException.class, () -> Os.symlink(null, "/tmp/x"));
    assertThat(exception.errno).isEqualTo(OsConstants.EFAULT);
  }

  @Test
  @Config(minSdk = O)
  public void strerror_knownErrno_returnsItsMessage() {
    assertThat(Os.strerror(OsConstants.ENOENT)).isEqualTo("No such file or directory");
    assertThat(Os.strerror(OsConstants.EACCES)).isEqualTo("Permission denied");
    assertThat(Os.strerror(OsConstants.ECONNREFUSED)).isEqualTo("Connection refused");
  }

  @Test
  @Config(minSdk = O)
  public void strerror_unknownErrno_isUnknownError() {
    assertThat(Os.strerror(9999)).isEqualTo("Unknown error 9999");
  }

  @Test
  @Config(minSdk = O)
  public void write_byteArray_appendsToTheFile() throws Exception {
    File file = temporaryFolder.newFile();
    FileDescriptor fd = openForWriting(file);

    assertThat(Os.write(fd, new byte[] {0, 1, 2, 3}, 1, 2)).isEqualTo(2);
    assertThat(Os.write(fd, new byte[] {4}, 0, 1)).isEqualTo(1);

    assertThat(Files.readAllBytes(file.toPath())).isEqualTo(new byte[] {1, 2, 4});
  }

  @Test
  @Config(minSdk = O)
  public void write_byteBuffer_writesWhatRemainsAndAdvancesIt() throws Exception {
    ByteBuffer heap = ByteBuffer.wrap(new byte[] {0, 1, 2, 3});
    ByteBuffer direct = ByteBuffer.allocateDirect(4);
    direct.put(new byte[] {0, 1, 2, 3});
    for (ByteBuffer buffer : new ByteBuffer[] {heap, direct}) {
      File file = temporaryFolder.newFile();
      buffer.position(1);
      buffer.limit(3);

      assertThat(Os.write(openForWriting(file), buffer)).isEqualTo(2);

      assertThat(buffer.position()).isEqualTo(3);
      assertThat(Files.readAllBytes(file.toPath())).isEqualTo(new byte[] {1, 2});
    }
  }

  @Test
  @Config(minSdk = O)
  public void pwrite_writesAtTheOffset_andKeepsTheFilePosition() throws Exception {
    File file = temporaryFolder.newFile();
    FileDescriptor fd = openForWriting(file);
    byte[] bytes = {1, 2, 3, 4};
    Os.write(fd, bytes, 0, 4);

    assertThat(Os.pwrite(fd, new byte[] {9}, 0, 1, 1)).isEqualTo(1);
    Os.write(fd, new byte[] {5}, 0, 1);

    assertThat(Files.readAllBytes(file.toPath())).isEqualTo(new byte[] {1, 9, 3, 4, 5});
  }

  @Test
  @Config(minSdk = O)
  public void write_invalidFileDescriptor_throwsEbadf() {
    ErrnoException e =
        assertThrows(
            ErrnoException.class, () -> Os.write(new FileDescriptor(), new byte[] {1}, 0, 1));

    assertThat(e.errno).isEqualTo(OsConstants.EBADF);
  }

  private static FileDescriptor openForWriting(File file) throws ErrnoException {
    return Os.open(file.getPath(), OsConstants.O_WRONLY, 0600);
  }
}
