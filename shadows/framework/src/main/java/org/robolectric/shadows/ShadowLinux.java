package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.N_MR1;
import static android.os.Build.VERSION_CODES.R;

import android.os.Build;
import android.system.ErrnoException;
import android.system.OsConstants;
import android.system.StructStat;
import android.util.Log;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.AsynchronousCloseException;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotLinkException;
import java.nio.file.Path;
import java.time.Duration;
import libcore.io.Linux;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

@Implements(value = Linux.class, minSdk = Build.VERSION_CODES.O, isInAndroidSdk = false)
public class ShadowLinux {

  @Implementation
  public void mkdir(String path, int mode) throws ErrnoException {
    new File(path).mkdirs();
  }

  @Implementation
  public StructStat stat(String path) throws ErrnoException {
    int mode = ShadowOsConstants.getMode(path);
    long size = 0;
    long modifiedTime = 0;
    if (path != null) {
      File file = new File(path);
      size = file.length();
      modifiedTime = Duration.ofMillis(file.lastModified()).toSeconds();
    }
    return new StructStat(
        0, // st_dev
        0, // st_ino
        mode, // st_mode
        0, // st_nlink
        0, // st_uid
        0, // st_gid
        0, // st_rdev
        size, // st_size
        0, // st_atime
        modifiedTime, // st_mtime
        0, // st_ctime,
        0, // st_blksize
        0 // st_blocks
        );
  }

  @Implementation
  protected StructStat lstat(String path) throws ErrnoException {
    return stat(path);
  }

  @Implementation(maxSdk = N_MR1)
  protected StructStat fstat(String path) throws ErrnoException {
    return stat(path);
  }

  @Implementation
  protected StructStat fstat(FileDescriptor fd) throws ErrnoException {
    return stat(null);
  }

  @Implementation
  protected FileDescriptor open(String path, int flags, int mode) throws ErrnoException {
    try {
      RandomAccessFile randomAccessFile = new RandomAccessFile(path, modeToString(mode));
      return randomAccessFile.getFD();
    } catch (IOException e) {
      Log.e("ShadowLinux", "open failed for " + path, e);
      throw new ErrnoException("open", OsConstants.EIO);
    }
  }

  @Implementation(minSdk = R)
  protected FileDescriptor memfd_create(String name, int flags) throws ErrnoException {
    try {
      File tempFile = File.createTempFile(name, /* suffix= */ "robo_memfd");
      tempFile.deleteOnExit();
      RandomAccessFile randomAccessFile = new RandomAccessFile(tempFile, /* mode= */ "rw");
      return randomAccessFile.getFD();
    } catch (IOException e) {
      throw new ErrnoException("memfd_create", OsConstants.EIO, e);
    }
  }

  @Implementation
  protected int pread(FileDescriptor fd, byte[] bytes, int byteOffset, int byteCount, long offset)
      throws ErrnoException, InterruptedIOException {
    // explicitly do not close the opened InputStream here, as java's FileDescriptor will close
    // and become invalid
    try {
      FileInputStream is = new FileInputStream(fd);
      FileChannel channel = is.getChannel();
      ByteBuffer buf = ByteBuffer.wrap(bytes, byteOffset, byteCount);
      return channel.read(buf, offset);
    } catch (AsynchronousCloseException e) {
      throw new InterruptedIOException(e.getMessage());
    } catch (IOException e) {
      // Most likely EIO
      throw new ErrnoException("pread", OsConstants.EIO, e);
    }
  }

  @Implementation
  protected String readlink(String path) throws ErrnoException {
    return readlinkPath(path);
  }

  @Implementation
  protected void symlink(String oldPath, String newPath) throws ErrnoException {
    symlinkPath(oldPath, newPath);
  }

  static String readlinkPath(String path) throws ErrnoException {
    if (path == null) {
      throw new ErrnoException("readlink", OsConstants.EFAULT);
    }
    try {
      return Files.readSymbolicLink(Path.of(path)).toString();
    } catch (NoSuchFileException e) {
      throw new ErrnoException("readlink", OsConstants.ENOENT, e);
    } catch (NotLinkException e) {
      throw new ErrnoException("readlink", OsConstants.EINVAL, e);
    } catch (AccessDeniedException e) {
      throw new ErrnoException("readlink", OsConstants.EACCES, e);
    } catch (InvalidPathException e) {
      throw new ErrnoException("readlink", OsConstants.EINVAL, e);
    } catch (IOException e) {
      throw new ErrnoException("readlink", OsConstants.EIO, e);
    }
  }

  static void symlinkPath(String oldPath, String newPath) throws ErrnoException {
    if (oldPath == null || newPath == null) {
      throw new ErrnoException("symlink", OsConstants.EFAULT);
    }
    try {
      Files.createSymbolicLink(Path.of(newPath), Path.of(oldPath));
    } catch (FileAlreadyExistsException e) {
      throw new ErrnoException("symlink", OsConstants.EEXIST, e);
    } catch (NoSuchFileException e) {
      throw new ErrnoException("symlink", OsConstants.ENOENT, e);
    } catch (AccessDeniedException e) {
      throw new ErrnoException("symlink", OsConstants.EACCES, e);
    } catch (InvalidPathException e) {
      throw new ErrnoException("symlink", OsConstants.EINVAL, e);
    } catch (IOException e) {
      throw new ErrnoException("symlink", OsConstants.EIO, e);
    }
  }

  private static String modeToString(int mode) {
    if (mode == OsConstants.O_RDONLY) {
      return "r";
    }
    return "rw";
  }
}
