package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.O;
import static com.google.common.truth.Truth.assertThat;

import android.system.Os;
import android.system.OsConstants;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

@RunWith(AndroidJUnit4.class)
@Config(minSdk = O)
public class ShadowLinuxTest {

  @Test
  public void strerror_knownErrno_returnsItsMessage() {
    assertThat(Os.strerror(OsConstants.ENOENT)).isEqualTo("No such file or directory");
    assertThat(Os.strerror(OsConstants.EACCES)).isEqualTo("Permission denied");
    assertThat(Os.strerror(OsConstants.ECONNREFUSED)).isEqualTo("Connection refused");
  }

  @Test
  public void strerror_unknownErrno_isUnknownError() {
    assertThat(Os.strerror(9999)).isEqualTo("Unknown error 9999");
  }
}
