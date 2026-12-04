package org.robolectric.shadows;

import static org.robolectric.util.reflector.Reflector.reflector;

import android.content.Context;
import android.media.AudioManager;
import android.media.MediaRouter.RouteInfo;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.ForType;

/**
 * Shadow for {@link RouteInfo}.
 *
 * <p>A route that plays locally, such as the device's speaker, reads and sets its volume through
 * the audio service, which Robolectric does not run, so its volume was always 0 of 0 and changes
 * were dropped. Here a local route's volume is its playback stream's volume in {@link
 * AudioManager}, as on a device. Remote routes are unchanged.
 */
@Implements(value = RouteInfo.class, isInAndroidSdk = false)
public class ShadowMediaRouteInfo {

  @RealObject private RouteInfo realRouteInfo;

  @Implementation
  protected int getVolume() {
    if (!isLocal()) {
      return reflector(RouteInfoReflector.class, realRouteInfo).getVolume();
    }
    return audioManager().getStreamVolume(realRouteInfo.getPlaybackStream());
  }

  @Implementation
  protected int getVolumeMax() {
    if (!isLocal()) {
      return reflector(RouteInfoReflector.class, realRouteInfo).getVolumeMax();
    }
    return audioManager().getStreamMaxVolume(realRouteInfo.getPlaybackStream());
  }

  @Implementation
  protected void requestSetVolume(int volume) {
    if (!isLocal()) {
      reflector(RouteInfoReflector.class, realRouteInfo).requestSetVolume(volume);
      return;
    }
    audioManager().setStreamVolume(realRouteInfo.getPlaybackStream(), volume, /* flags= */ 0);
  }

  /** As on a device, moves a local route's volume by {@code direction}, kept within its range. */
  @Implementation
  protected void requestUpdateVolume(int direction) {
    if (!isLocal()) {
      reflector(RouteInfoReflector.class, realRouteInfo).requestUpdateVolume(direction);
      return;
    }
    int volume = Math.max(0, Math.min(getVolume() + direction, getVolumeMax()));
    audioManager().setStreamVolume(realRouteInfo.getPlaybackStream(), volume, /* flags= */ 0);
  }

  private boolean isLocal() {
    return realRouteInfo.getPlaybackType() == RouteInfo.PLAYBACK_TYPE_LOCAL;
  }

  private static AudioManager audioManager() {
    return (AudioManager)
        RuntimeEnvironment.getApplication().getSystemService(Context.AUDIO_SERVICE);
  }

  @ForType(RouteInfo.class)
  interface RouteInfoReflector {
    @Direct
    int getVolume();

    @Direct
    int getVolumeMax();

    @Direct
    void requestSetVolume(int volume);

    @Direct
    void requestUpdateVolume(int direction);
  }
}
