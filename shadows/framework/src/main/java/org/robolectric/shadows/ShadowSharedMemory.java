package org.robolectric.shadows;

import android.os.Build;
import android.os.SharedMemory;
import android.system.ErrnoException;
import android.system.OsConstants;
import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel.MapMode;
import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.ReflectorObject;
import org.robolectric.annotation.Resetter;
import org.robolectric.util.TempDirectory;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.ForType;

/**
 * A {@link SharedMemory} fake that uses a private temporary disk file for storage and Java's {@link
 * MappedByteBuffer} for the memory mappings.
 */
@Implements(
    value = SharedMemory.class,
    minSdk = Build.VERSION_CODES.O_MR1,
    /* not quite true, but this prevents a useless `shadowOf()` accessor showing
     * up, which would break people compiling against API 26 and earlier.
     */
    isInAndroidSdk = false)
public class ShadowSharedMemory {
  // A Parcel can outlive the sender. Keep the association even after close, when the OS may
  // reuse the descriptor number for an unrelated file.
  private static final Map<FileDescriptor, BackingFile> filesByFd = new ConcurrentHashMap<>();

  private static final class BackingFile {
    final File path;
    final RandomAccessFile handle;

    BackingFile(File path) throws IOException {
      this.path = path;
      handle = new RandomAccessFile(path, "rw");
    }

    void close() {
      try {
        handle.close();
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
  }

  private static final AtomicReference<ErrnoException> fakeCreateException =
      new AtomicReference<>();

  @ReflectorObject private SharedMemoryReflector sharedMemory;

  @Resetter
  public static void reset() {
    filesByFd.values().forEach(BackingFile::close);
    filesByFd.clear();
  }

  /** Close the host file before Android clears the descriptor in {@link SharedMemory#close()}. */
  @Implementation
  protected void close() {
    closeFile(sharedMemory.getFileDescriptor());
    sharedMemory.close();
  }

  static void closeFile(FileDescriptor fd) {
    BackingFile file = fd == null ? null : filesByFd.get(fd);
    if (file != null) {
      file.close();
    }
  }

  /**
   * Only works on {@link SharedMemory} instances from {@link SharedMemory#create}.
   *
   * <p>"prot" is ignored -- all mappings are read/write.
   */
  @Implementation
  protected ByteBuffer map(int prot, int offset, int length) throws ErrnoException {
    sharedMemory.checkOpen();
    BackingFile file = filesByFd.get(sharedMemory.getFileDescriptor());
    if (file == null) {
      throw new IllegalStateException("Cannot find the backing file from fd");
    }

    try {
      // It would be easy to support a MapMode.READ_ONLY type mapping as well except none of the
      // OsConstants fields are even initialized by robolectric and so "prot" is always zero!
      return file.handle.getChannel().map(MapMode.READ_WRITE, offset, length);
    } catch (IOException e) {
      throw new ErrnoException(e.getMessage(), OsConstants.EIO, e);
    }
  }

  @Implementation
  protected static void unmap(ByteBuffer mappedBuf) throws ErrnoException {
    if (mappedBuf instanceof MappedByteBuffer) {
      // There's no API to clean up a MappedByteBuffer other than GC so we've got nothing to do!
    } else {
      throw new IllegalArgumentException(
          "ByteBuffer wasn't created by #map(int, int, int); can't unmap");
    }
  }

  @Implementation
  protected static FileDescriptor nCreate(String name, int size) throws ErrnoException {
    maybeThrow(fakeCreateException);

    TempDirectory tempDirectory = RuntimeEnvironment.getTempDirectory();

    try {
      // Give each instance its own private file.
      File sharedMemoryFile =
          Files.createTempFile(
                  tempDirectory.createIfNotExists("SharedMemory"), "shmem-" + name, ".tmp")
              .toFile();
      BackingFile file = new BackingFile(sharedMemoryFile);
      FileDescriptor fd = register(file);
      file.handle.setLength(size);
      return fd;
    } catch (IOException e) {
      throw new RuntimeException("Unable to create file descriptor", e);
    }
  }

  private static FileDescriptor register(BackingFile file) throws IOException {
    FileDescriptor fd = file.handle.getFD();
    filesByFd.put(fd, file);
    return fd;
  }

  static boolean isSharedMemory(FileDescriptor fd) {
    return fd.valid() && filesByFd.containsKey(fd);
  }

  // Android duplicates the descriptor for every read. Reopen the same backing file so closing
  // a stream on one descriptor cannot close another reader's file.
  static FileDescriptor duplicate(FileDescriptor fd) {
    try {
      return register(new BackingFile(filesByFd.get(fd).path));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Implementation
  protected static int nGetSize(FileDescriptor fd) {
    BackingFile file = filesByFd.get(fd);
    return file == null ? 0 : (int) file.path.length();
  }

  @ForType(SharedMemory.class)
  private interface SharedMemoryReflector {
    @Accessor("mFileDescriptor")
    FileDescriptor getFileDescriptor();

    void checkOpen();

    @Direct
    void close();
  }

  /**
   * Causes subsequent calls to {@code SharedMemory.create()} to throw the specified exception, if
   * non-null. Pass null to restore create to normal operation.
   */
  public static void setCreateShouldThrow(ErrnoException e) {
    fakeCreateException.set(e);
  }

  private static void maybeThrow(AtomicReference<ErrnoException> exceptionRef)
      throws ErrnoException {
    ErrnoException exception = exceptionRef.get();
    if (exception != null) {
      throw exception;
    }
  }
}
