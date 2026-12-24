package org.robolectric.shadows;

import static android.os.Parcelable.PARCELABLE_WRITE_RETURN_VALUE;
import static com.google.common.truth.Truth.assertThat;
import static java.nio.charset.Charset.defaultCharset;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertThrows;
import static org.junit.Assume.assumeThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.google.common.io.Files;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.concurrent.atomic.AtomicBoolean;
import org.hamcrest.Matchers;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.shadows.ShadowParcelFileDescriptor.FileDescriptorFromParcelUnavailableException;
import org.robolectric.util.ReflectionHelpers;

@RunWith(AndroidJUnit4.class)
public class ShadowParcelFileDescriptorTest {

  private static final int READ_ONLY_FILE_CONTENTS = 42;

  private File file;
  private File readOnlyFile;
  private ParcelFileDescriptor pfd;

  @Before
  public void setUp() throws Exception {
    file = new File(ApplicationProvider.getApplicationContext().getFilesDir(), "test");
    FileOutputStream os = new FileOutputStream(file);
    os.close();
    readOnlyFile =
        new File(ApplicationProvider.getApplicationContext().getFilesDir(), "test_readonly");
    os = new FileOutputStream(readOnlyFile);
    os.write(READ_ONLY_FILE_CONTENTS);
    os.close();
    assertThat(readOnlyFile.setReadOnly()).isTrue();
  }

  @After
  public void tearDown() throws Exception {
    if (pfd != null) {
      pfd.close();
    }
  }

  @Test
  public void testOpens() throws Exception {
    pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE);
    assertThat(pfd).isNotNull();
    assertThat(pfd.getFileDescriptor().valid()).isTrue();
  }

  @Test
  public void testOpens_canReadReadOnlyFile() throws Exception {
    pfd = ParcelFileDescriptor.open(readOnlyFile, ParcelFileDescriptor.MODE_READ_ONLY);
    assertThat(pfd).isNotNull();
    assertThat(pfd.getFileDescriptor().valid()).isTrue();
    FileInputStream is = new FileInputStream(pfd.getFileDescriptor());
    assertThat(is.read()).isEqualTo(READ_ONLY_FILE_CONTENTS);
  }

  @Test
  public void testOpens_canWriteWritableFile() throws Exception {
    pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE);
    assertThat(pfd).isNotNull();
    assertThat(pfd.getFileDescriptor().valid()).isTrue();
    FileOutputStream os = new FileOutputStream(pfd.getFileDescriptor());
    os.write(5);
    os.close();
  }

  @Test
  public void testOpenWithOnCloseListener_nullHandler() {
    ParcelFileDescriptor.OnCloseListener onCloseListener = e -> {};
    assertThrows(
        IllegalArgumentException.class,
        () ->
            ParcelFileDescriptor.open(
                file, ParcelFileDescriptor.MODE_READ_WRITE, null, onCloseListener));
  }

  @Test
  public void testOpenWithOnCloseListener_nullOnCloseListener() {
    HandlerThread handlerThread = new HandlerThread("test");
    handlerThread.start();
    Handler handler = new Handler(handlerThread.getLooper());
    assertThrows(
        IllegalArgumentException.class,
        () -> ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE, handler, null));
    handlerThread.quit();
  }

  @Test
  public void testOpenWithOnCloseListener_callsListenerOnClose() throws Exception {
    HandlerThread handlerThread = new HandlerThread("test");
    handlerThread.start();
    Handler handler = new Handler(handlerThread.getLooper());
    final AtomicBoolean onCloseCalled = new AtomicBoolean(false);
    ParcelFileDescriptor.OnCloseListener onCloseListener = e -> onCloseCalled.set(true);
    pfd =
        ParcelFileDescriptor.open(
            file, ParcelFileDescriptor.MODE_READ_WRITE, handler, onCloseListener);
    assertThat(pfd).isNotNull();
    assertThat(pfd.getFileDescriptor().valid()).isTrue();
    pfd.close();
    shadowOf(handlerThread.getLooper()).idle();
    assertThat(onCloseCalled.get()).isTrue();
    handlerThread.quit();
  }

  @Test
  public void testStatSize_emptyFile() throws Exception {
    pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE);
    assertThat(pfd).isNotNull();
    assertThat(pfd.getFileDescriptor().valid()).isTrue();
    assertThat(pfd.getStatSize()).isEqualTo(0);
  }

  @Test
  public void testStatSize_writtenFile() throws Exception {
    pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE);
    assertThat(pfd).isNotNull();
    assertThat(pfd.getFileDescriptor().valid()).isTrue();
    FileOutputStream os = new FileOutputStream(pfd.getFileDescriptor());
    os.write(5);
    assertThat(pfd.getStatSize()).isEqualTo(1); // One byte.
    os.close();
  }

  @Test
  public void testAppend() throws Exception {
    pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE);
    assertThat(pfd).isNotNull();
    assertThat(pfd.getFileDescriptor().valid()).isTrue();
    FileOutputStream os = new FileOutputStream(pfd.getFileDescriptor());
    os.write(5);
    assertThat(pfd.getStatSize()).isEqualTo(1); // One byte.
    os.close();
    pfd.close();

    pfd =
        ParcelFileDescriptor.open(
            file, ParcelFileDescriptor.MODE_READ_WRITE | ParcelFileDescriptor.MODE_APPEND);
    assertThat(pfd).isNotNull();
    assertThat(pfd.getFileDescriptor().valid()).isTrue();
    os = new FileOutputStream(pfd.getFileDescriptor());
    os.write(5);
    assertThat(pfd.getStatSize()).isEqualTo(2); // Two bytes.
    os.close();
  }

  @Test
  public void testTruncate() throws Exception {
    pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE);
    assertThat(pfd).isNotNull();
    assertThat(pfd.getFileDescriptor().valid()).isTrue();
    FileOutputStream os = new FileOutputStream(pfd.getFileDescriptor());
    os.write(1);
    os.write(2);
    os.write(3);
    assertThat(pfd.getStatSize()).isEqualTo(3); // Three bytes.
    os.close();

    try (FileInputStream in = new FileInputStream(file)) {
      byte[] buffer = new byte[3];
      assertThat(in.read(buffer)).isEqualTo(3);
      assertThat(buffer).isEqualTo(new byte[] {1, 2, 3});
      assertThat(in.available()).isEqualTo(0);
    }

    pfd.close();
    pfd =
        ParcelFileDescriptor.open(
            file, ParcelFileDescriptor.MODE_READ_WRITE | ParcelFileDescriptor.MODE_TRUNCATE);
    assertThat(pfd).isNotNull();
    assertThat(pfd.getFileDescriptor().valid()).isTrue();
    os = new FileOutputStream(pfd.getFileDescriptor());
    os.write(4);
    assertThat(pfd.getStatSize()).isEqualTo(1); // One byte.
    os.close();

    try (FileInputStream in = new FileInputStream(file)) {
      assertThat(in.read()).isEqualTo(4);
      assertThat(in.available()).isEqualTo(0);
    }
  }

  @Test
  public void testWriteTwiceNoTruncate() throws Exception {
    pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE);
    assertThat(pfd).isNotNull();
    assertThat(pfd.getFileDescriptor().valid()).isTrue();
    FileOutputStream os = new FileOutputStream(pfd.getFileDescriptor());
    os.write(1);
    os.write(2);
    os.write(3);
    assertThat(pfd.getStatSize()).isEqualTo(3); // Three bytes.
    os.close();

    try (FileInputStream in = new FileInputStream(file)) {
      byte[] buffer = new byte[3];
      assertThat(in.read(buffer)).isEqualTo(3);
      assertThat(buffer).isEqualTo(new byte[] {1, 2, 3});
      assertThat(in.available()).isEqualTo(0);
    }
    pfd.close();

    pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE);
    assertThat(pfd).isNotNull();
    assertThat(pfd.getFileDescriptor().valid()).isTrue();
    os = new FileOutputStream(pfd.getFileDescriptor());
    os.write(4);
    assertThat(pfd.getStatSize()).isEqualTo(3); // One byte.
    os.close();

    try (FileInputStream in = new FileInputStream(file)) {
      byte[] buffer = new byte[3];
      assertThat(in.read(buffer)).isEqualTo(3);
      assertThat(buffer).isEqualTo(new byte[] {4, 2, 3});
      assertThat(in.available()).isEqualTo(0);
    }
  }

  @Test
  public void testCloses() throws Exception {
    pfd = ParcelFileDescriptor.open(file, -1);
    pfd.close();
    assertThat(pfd.getFileDescriptor().valid()).isFalse();
  }

  @Test
  public void testClose_twice() throws Exception {
    pfd = ParcelFileDescriptor.open(file, -1);
    pfd.close();
    assertThat(pfd.getFileDescriptor().valid()).isFalse();

    pfd.close();
    assertThat(pfd.getFileDescriptor().valid()).isFalse();
  }

  @Test
  public void testCloses_getStatSize_returnsInvalidLength() throws Exception {
    pfd = ParcelFileDescriptor.open(file, -1);
    pfd.close();
    assertThat(pfd.getStatSize()).isEqualTo(-1);
  }

  @Test
  public void testAutoCloseInputStream() throws Exception {
    pfd = ParcelFileDescriptor.open(file, -1);
    ParcelFileDescriptor.AutoCloseInputStream is =
        new ParcelFileDescriptor.AutoCloseInputStream(pfd);
    is.close();
    assertThat(pfd.getFileDescriptor().valid()).isFalse();
  }

  @Test
  public void testAutoCloseOutputStream() throws Exception {
    File f = new File(ApplicationProvider.getApplicationContext().getFilesDir(), "outfile");
    ParcelFileDescriptor pfd = ParcelFileDescriptor.open(f, -1);
    ParcelFileDescriptor.AutoCloseOutputStream os =
        new ParcelFileDescriptor.AutoCloseOutputStream(pfd);
    os.close();
    assertThat(pfd.getFileDescriptor().valid()).isFalse();
  }

  @Test
  public void testCreatePipe() throws IOException {
    createPipeAndRead();
  }

  private void createPipeAndRead() throws IOException {
    ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
    ParcelFileDescriptor readSide = pipe[0];
    ParcelFileDescriptor writeSide = pipe[1];
    byte[] dataToWrite = new byte[] {0, 1, 2, 3, 4};
    ParcelFileDescriptor.AutoCloseInputStream inputStream =
        new ParcelFileDescriptor.AutoCloseInputStream(readSide);
    ParcelFileDescriptor.AutoCloseOutputStream outputStream =
        new ParcelFileDescriptor.AutoCloseOutputStream(writeSide);
    outputStream.write(dataToWrite);
    byte[] read = new byte[dataToWrite.length];
    int byteCount = inputStream.read(read);
    inputStream.close();
    outputStream.close();
    assertThat(byteCount).isEqualTo(dataToWrite.length);
    assertThat(read).isEqualTo(dataToWrite);
  }

  @Test
  public void testCreatePipeTwice() throws IOException {
    createPipeAndRead();
    createPipeAndRead();
  }

  @Test
  public void testCreateSocketPair() throws IOException {
    assumeNativeSocketsAvailable();
    ParcelFileDescriptor[] pair = ParcelFileDescriptor.createSocketPair();
    try (ParcelFileDescriptor first = pair[0];
        ParcelFileDescriptor second = pair[1];
        FileInputStream firstInput = new FileInputStream(first.getFileDescriptor());
        FileOutputStream firstOutput = new FileOutputStream(first.getFileDescriptor());
        FileInputStream secondInput = new FileInputStream(second.getFileDescriptor());
        FileOutputStream secondOutput = new FileOutputStream(second.getFileDescriptor())) {
      assertThat(first.getFileDescriptor().valid()).isTrue();
      assertThat(second.getFileDescriptor().valid()).isTrue();
      assertThat(first.getFd()).isGreaterThan(0);
      assertThat(second.getFd()).isGreaterThan(0);
      assertThat(first.getStatSize()).isEqualTo(-1);

      byte[] ping = new byte[] {1, 2, 3, 4};
      firstOutput.write(ping);
      byte[] receivedPing = new byte[ping.length];
      assertThat(secondInput.read(receivedPing)).isEqualTo(ping.length);
      assertThat(receivedPing).isEqualTo(ping);

      byte[] pong = new byte[] {5, 6, 7};
      secondOutput.write(pong);
      byte[] receivedPong = new byte[pong.length];
      assertThat(firstInput.read(receivedPong)).isEqualTo(pong.length);
      assertThat(receivedPong).isEqualTo(pong);
    }
  }

  @Test
  public void testCreateSocketPair_closeOneSide_signalsEofToPeer() throws IOException {
    assumeNativeSocketsAvailable();
    ParcelFileDescriptor[] pair = ParcelFileDescriptor.createSocketPair();
    ParcelFileDescriptor first = pair[0];
    ParcelFileDescriptor second = pair[1];
    try (FileInputStream secondInput = new FileInputStream(second.getFileDescriptor())) {
      first.close();
      assertThat(first.getFileDescriptor().valid()).isFalse();
      assertThat(secondInput.read()).isEqualTo(-1);
    } finally {
      second.close();
    }
  }

  @Test
  public void testCreateSocketPair_shutdownWrite_signalsEofToPeer() throws Exception {
    assumeNativeSocketsAvailable();
    ParcelFileDescriptor[] pair = ParcelFileDescriptor.createSocketPair();
    try (ParcelFileDescriptor first = pair[0];
        ParcelFileDescriptor second = pair[1];
        FileInputStream secondInput = new FileInputStream(second.getFileDescriptor())) {
      Os.shutdown(first.getFileDescriptor(), OsConstants.SHUT_WR);
      assertThat(secondInput.read()).isEqualTo(-1);
    }
  }

  @Test
  public void socketpair_seqpacket_preservesMessageBoundaries() throws Exception {
    assumeNativeSocketsAvailable();
    FileDescriptor first = new FileDescriptor();
    FileDescriptor second = new FileDescriptor();
    Os.socketpair(OsConstants.AF_UNIX, OsConstants.SOCK_SEQPACKET, 0, first, second);
    try (FileOutputStream firstOutput = new FileOutputStream(first);
        FileInputStream secondInput = new FileInputStream(second)) {
      firstOutput.write(new byte[] {1, 2, 3});
      firstOutput.write(new byte[] {4, 5});
      byte[] buffer = new byte[16];
      // A stream socket would coalesce both writes into one 5-byte read.
      assertThat(secondInput.read(buffer)).isEqualTo(3);
      assertThat(secondInput.read(buffer)).isEqualTo(2);
    }
  }

  @Test
  public void socketpair_unsupportedDomain_throwsKernelErrno() {
    assumeNativeSocketsAvailable();
    ErrnoException e =
        assertThrows(
            ErrnoException.class,
            () ->
                Os.socketpair(
                    /* domain= */ 12345,
                    OsConstants.SOCK_STREAM,
                    0,
                    new FileDescriptor(),
                    new FileDescriptor()));
    assertThat(e.errno).isEqualTo(OsConstants.EAFNOSUPPORT);
  }

  @Test
  public void shutdown_invalidFd_isNoOp() throws Exception {
    Os.shutdown(new FileDescriptor(), OsConstants.SHUT_WR);
  }

  @Test
  public void testGetFd_canRead() throws IOException {
    assumeThat("Windows is an affront to decency.", File.separator, Matchers.equalTo("/"));

    pfd = ParcelFileDescriptor.open(readOnlyFile, ParcelFileDescriptor.MODE_READ_ONLY);
    int fd = pfd.getFd();
    assertThat(fd).isGreaterThan(0);

    final FileDescriptor fileDescriptor = pfd.getFileDescriptor();
    assertThat(fileDescriptor.valid()).isTrue();
    assertThat(fd).isEqualTo(ReflectionHelpers.getField(fileDescriptor, "fd"));

    FileInputStream is = new FileInputStream(fileDescriptor);
    assertThat(is.read()).isEqualTo(READ_ONLY_FILE_CONTENTS);
    is.close();
  }

  @Test
  public void testGetFd_alreadyClosed() throws Exception {
    pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE);
    assertThat(pfd).isNotNull();
    assertThat(pfd.getFileDescriptor().valid()).isTrue();

    pfd.close();

    assertThrows(IllegalStateException.class, () -> pfd.getFd());
  }

  @Test
  public void testCanMarshalUnmarshal_closedByFlagUponWrite() throws Exception {
    Files.asCharSink(file, defaultCharset()).write("foo");
    pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE);
    assertThat(file.delete()).isTrue();
    ParcelFileDescriptor clone = dupViaParcel(pfd, PARCELABLE_WRITE_RETURN_VALUE);
    assertThat(pfd.getFileDescriptor().valid()).isFalse();
    assertThat(readLine(clone.getFileDescriptor())).isEqualTo("foo");
  }

  @Test
  public void testCanMarshalUnmarshal_closedAfterWrite() throws Exception {
    Files.asCharSink(file, defaultCharset()).write("foo");
    pfd = ParcelFileDescriptor.open(file, 0);
    assertThat(file.delete()).isTrue();
    ParcelFileDescriptor clone = dupViaParcel(pfd, 0);
    assertThat(pfd.getFileDescriptor().valid()).isTrue();
    pfd.close();
    assertThat(readLine(clone.getFileDescriptor())).isEqualTo("foo");
  }

  @Test
  public void testCanMarshalUnmarshal_canClosePendingDup() throws Exception {
    Files.asCharSink(file, defaultCharset()).write("foo");
    pfd = ParcelFileDescriptor.open(file, 0);
    assertThat(file.delete()).isTrue();
    ParcelFileDescriptor clone = dupViaParcel(pfd, 0);
    clone.close();
    assertThat(readLine(pfd.getFileDescriptor())).isEqualTo("foo");
  }

  @Test
  public void testCanMarshalUnmarshal_marshalTwice() throws Exception {
    Files.asCharSink(file, defaultCharset()).write("bar");
    pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE);
    assertThat(file.delete()).isTrue();
    Parcel parcel = Parcel.obtain();
    pfd.writeToParcel(parcel, 0);
    parcel.setDataPosition(0);
    ParcelFileDescriptor clone1 = ParcelFileDescriptor.CREATOR.createFromParcel(parcel);
    parcel.setDataPosition(0);
    ParcelFileDescriptor clone2 = ParcelFileDescriptor.CREATOR.createFromParcel(parcel);
    pfd.close();
    assertThat(readLine(clone1.getFileDescriptor())).isEqualTo("bar");
    assertThrows(FileDescriptorFromParcelUnavailableException.class, clone2::getFileDescriptor);
    parcel.recycle();
  }

  @Test
  public void testCanMarshalUnmarshal_chained() throws Exception {
    Files.asCharSink(file, defaultCharset()).write("foo");
    pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE);
    assertThat(file.delete()).isTrue();

    ParcelFileDescriptor pfd2 = dupViaParcel(pfd, 0);
    ParcelFileDescriptor pfd3 = dupViaParcel(pfd2, 0);

    pfd.close(); // Makes our data available to anyone downstream on the chain.

    assertThat(readLine(pfd3.getFileDescriptor())).isEqualTo("foo");
    assertThrows(FileDescriptorFromParcelUnavailableException.class, pfd2::getFileDescriptor);
  }

  @Test
  public void testDup_retainsFd() throws Exception {
    ParcelFileDescriptor fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE);
    ParcelFileDescriptor dupFd = fd.dup();
    FileDescriptor fileDescriptor = fd.getFileDescriptor();
    FileDescriptor dupFileDescriptor = dupFd.getFileDescriptor();

    // The file descriptors should be valid, but they may not be the same.
    assertThat(fileDescriptor.valid()).isTrue();
    assertThat(dupFileDescriptor.valid()).isTrue();
  }

  @Test
  public void testDup_sameContents() throws Exception {
    Files.asCharSink(file, defaultCharset()).write("foo");
    ParcelFileDescriptor fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE);
    ParcelFileDescriptor dupFd = fd.dup();

    // Duplicated file descriptor should have the same contents.
    assertThat(readLine(fd.getFileDescriptor())).isEqualTo("foo");
    assertThat(readLine(dupFd.getFileDescriptor())).isEqualTo("foo");
  }

  @Test
  public void testDup_createPipe_independentClose() throws Exception {
    ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();

    // Write to the write side.
    ParcelFileDescriptor writeSide = pipe[1];
    byte[] dataToWrite = new byte[] {0, 1, 2, 3, 4};
    ParcelFileDescriptor.AutoCloseOutputStream outputStream =
        new ParcelFileDescriptor.AutoCloseOutputStream(writeSide);
    outputStream.write(dataToWrite);
    outputStream.close();

    // Prepare a dup of the read side.
    ParcelFileDescriptor readSide = pipe[0];
    ParcelFileDescriptor readSideDup = readSide.dup();

    // Close the read side.
    readSide.close();

    // The read side's dup is still open and can read.
    ParcelFileDescriptor.AutoCloseInputStream inputStream =
        new ParcelFileDescriptor.AutoCloseInputStream(readSideDup);
    byte[] read = new byte[dataToWrite.length];
    int byteCount = inputStream.read(read);
    inputStream.close();
    assertThat(byteCount).isEqualTo(dataToWrite.length);
    assertThat(read).isEqualTo(dataToWrite);
  }

  @Test
  public void testStaticDup_returnsFd() throws Exception {
    RandomAccessFile randomAccessFile = new RandomAccessFile(file, "rw");
    FileDescriptor fd = randomAccessFile.getFD();
    ParcelFileDescriptor dupFd = ParcelFileDescriptor.dup(fd);

    assertThat(fd.valid()).isTrue();
    assertThat(dupFd.getFileDescriptor().valid()).isTrue();
  }

  @Test
  public void testStaticDup_sameContent() throws Exception {
    ParcelFileDescriptor pfd = null;
    File tempFile = File.createTempFile("testFile", ".txt");
    String content = "abc123";
    Files.asCharSink(tempFile, UTF_8).write(content);

    try (FileInputStream fis = new FileInputStream(tempFile)) {
      FileDescriptor fd = fis.getFD();
      pfd = ParcelFileDescriptor.dup(fd);
      assertThat(readLine(pfd.getFileDescriptor())).isEqualTo(content);
      assertThat(readLine(fd)).isEqualTo(content);
    } finally {
      if (pfd != null) {
        pfd.close();
      }
    }

    tempFile.delete();
  }

  @Test
  public void testStaticDup_oldFilePositionDoesNotChange() throws Exception {
    ParcelFileDescriptor pfd = null;
    File tempFile = File.createTempFile("testFile", ".txt");
    String content = "abc123";
    Files.asCharSink(tempFile, UTF_8).write(content);

    try (FileInputStream fis = new FileInputStream(tempFile)) {
      FileDescriptor fd = fis.getFD();
      long oldFilePosition = getCurrentFilePosition(fd);
      pfd = ParcelFileDescriptor.dup(fd);
      long newFilePosition = getCurrentFilePosition(fd);

      assertThat(newFilePosition).isEqualTo(oldFilePosition);
    } finally {
      if (pfd != null) {
        pfd.close();
      }
    }

    tempFile.delete();
  }

  @Test
  public void testStaticDup_afterWrite() throws Exception {
    File tempFile = File.createTempFile("testFile", ".txt");
    RandomAccessFile randomAccessFile = new RandomAccessFile(tempFile, "rw");
    FileDescriptor fd = randomAccessFile.getFD();
    String content = "abc123";
    OutputStream writer = new FileOutputStream(fd);

    writer.write(content.getBytes(UTF_8));
    try (ParcelFileDescriptor pfd = ParcelFileDescriptor.dup(fd)) {
      assertThat(readLine(pfd.getFileDescriptor())).isEqualTo(content);
    } finally {
      writer.close();
    }
  }

  @Test
  public void testClose_afterDup_doesNotCloseOriginalFd() throws Exception {
    ParcelFileDescriptor pfd;
    File tempFile = File.createTempFile("testFile", ".txt");
    String content = "abc123";
    Files.asCharSink(tempFile, UTF_8).write(content);

    try (FileInputStream fis = new FileInputStream(tempFile)) {
      FileDescriptor fd = fis.getFD();
      pfd = ParcelFileDescriptor.dup(fd);
      pfd.close();
      assertThat(fd.valid()).isTrue();
    }
    tempFile.delete();
  }

  private static String readLine(FileDescriptor fd) throws IOException {
    try (BufferedReader reader =
        new BufferedReader(new InputStreamReader(new FileInputStream(fd), defaultCharset()))) {
      return reader.readLine();
    }
  }

  private static ParcelFileDescriptor dupViaParcel(ParcelFileDescriptor src, int flags) {
    Parcel parcel = Parcel.obtain();
    try {
      src.writeToParcel(parcel, flags);
      parcel.setDataPosition(0);
      return ParcelFileDescriptor.CREATOR.createFromParcel(parcel);
    } finally {
      parcel.recycle();
    }
  }

  private static long getCurrentFilePosition(FileDescriptor fd) throws IOException {
    FileInputStream is = new FileInputStream(fd);
    return is.getChannel().position();
  }

  /** Socket shadows call the host libc via the Foreign Function & Memory API (JDK 22+, Linux). */
  private static void assumeNativeSocketsAvailable() {
    assumeThat(System.getProperty("os.name"), Matchers.startsWith("Linux"));
    assumeThat(Runtime.version().feature(), Matchers.greaterThanOrEqualTo(22));
  }
}
