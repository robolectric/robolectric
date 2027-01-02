package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.N_MR1;
import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.R;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static java.util.Arrays.stream;
import static org.robolectric.RuntimeEnvironment.getApiLevel;

import android.graphics.Point;
import android.graphics.Rect;
import android.util.MergedConfiguration;
import android.view.IWindow;
import android.view.IWindowSession;
import android.view.InsetsSourceControl;
import android.view.InsetsState;
import android.view.SurfaceControl;
import android.view.WindowManager;
import android.view.WindowRelayoutResult;
import android.window.ClientWindowFrames;
import java.lang.reflect.Array;
import javax.annotation.Nullable;
import org.robolectric.util.ReflectionHelpers;

/**
 * The arguments of {@link IWindowSession}'s {@code addToDisplay}, {@code addToDisplayAsUser} and
 * {@code relayout} methods, whose parameters change in most SDKs. The {@code out} arguments are for
 * the window manager to fill in, and are null if the method doesn't have them on the current SDK.
 */
final class WindowSessionArgs {
  final IWindow window;

  /** Null if the attributes didn't change since the last call. */
  @Nullable final WindowManager.LayoutParams attrs;

  /** The display to add the window to, or -1 for {@code relayout}. */
  int displayId = -1;

  /** The size the window asks for, or null for {@code addToDisplay}. */
  @Nullable Point requestedSize;

  @Nullable Rect outFrame;
  @Nullable Rect outContentInsets;
  @Nullable Rect outVisibleInsets;
  @Nullable Rect outStableInsets;
  @Nullable Rect outAttachedFrame;
  @Nullable InsetsState outInsetsState;
  @Nullable InsetsSourceControl[] outInsetsControls;
  @Nullable MergedConfiguration outMergedConfiguration;
  @Nullable SurfaceControl outSurfaceControl;

  private WindowSessionArgs(Object[] args) {
    window = (IWindow) args[0];
    attrs = findLast(WindowManager.LayoutParams.class, args);
  }

  /**
   * Reads the arguments of {@code addToDisplay} and {@code addToDisplayAsUser}.
   *
   * @param result the result to fill in, on the SDKs that return it instead of taking it as an
   *     argument
   */
  static WindowSessionArgs forAddToDisplay(Object[] args, @Nullable WindowRelayoutResult result) {
    WindowSessionArgs parsed = new WindowSessionArgs(args);
    parsed.displayId = (int) args[indexAfterSeq(3)];

    int sdk = getApiLevel();
    Rect[] rects = findAll(Rect.class, args);
    if (sdk <= R) {
      int i = 0;
      parsed.outFrame = sdk >= P ? rects[i++] : null;
      parsed.outContentInsets = rects[i++];
      parsed.outStableInsets = rects[i];
    } else {
      parsed.outAttachedFrame = rects.length > 0 ? rects[0] : null;
    }
    parsed.readSharedOutputs(args, result);
    return parsed;
  }

  /** Reads the arguments of {@code relayout} and {@code relayout2}. */
  static WindowSessionArgs forRelayout(Object[] args) {
    WindowSessionArgs parsed = new WindowSessionArgs(args);
    parsed.requestedSize = new Point((int) args[indexAfterSeq(2)], (int) args[indexAfterSeq(3)]);

    int sdk = getApiLevel();
    if (sdk <= R) {
      Rect[] rects = findAll(Rect.class, args);
      // The overscan insets were between the frame and the content insets until R.
      int i = sdk <= Q ? 2 : 1;
      parsed.outFrame = rects[0];
      parsed.outContentInsets = rects[i];
      parsed.outVisibleInsets = rects[i + 1];
      parsed.outStableInsets = rects[i + 2];
    }
    parsed.readSharedOutputs(args, null);
    return parsed;
  }

  private void readSharedOutputs(Object[] args, @Nullable WindowRelayoutResult result) {
    int sdk = getApiLevel();
    if (sdk >= Q) {
      // In S addToDisplay also has an input InsetsState, before this one.
      outInsetsState = findLast(InsetsState.class, args);
      // In R relayout also has the BLAST SurfaceControl, after this one.
      SurfaceControl[] surfaceControls = findAll(SurfaceControl.class, args);
      outSurfaceControl = surfaceControls.length > 0 ? surfaceControls[0] : null;
    }
    if (sdk >= R) {
      outInsetsControls = findLast(InsetsSourceControl[].class, args);
    }
    if (sdk > N_MR1) {
      outMergedConfiguration = findLast(MergedConfiguration.class, args);
    }
    if (sdk > R) {
      ClientWindowFrames frames = findLast(ClientWindowFrames.class, args);
      outFrame = frames == null ? null : frames.frame;
    }
    if (sdk > UPSIDE_DOWN_CAKE) {
      if (result == null) {
        result = findLast(WindowRelayoutResult.class, args);
      }
      if (result != null) {
        outFrame = result.frames.frame;
        outInsetsState = result.insetsState;
        outMergedConfiguration = result.mergedConfiguration;
        if (sdk <= BAKLAVA) {
          outSurfaceControl = ReflectionHelpers.getField(result, "surfaceControl");
        }
      }
    }
  }

  /** Returns an argument's index, given its index in S, which removed the second one, seq. */
  private static int indexAfterSeq(int index) {
    return getApiLevel() <= R ? index + 1 : index;
  }

  @Nullable
  private static <T> T findLast(Class<T> type, Object[] args) {
    T[] found = findAll(type, args);
    return found.length == 0 ? null : found[found.length - 1];
  }

  @SuppressWarnings("unchecked")
  private static <T> T[] findAll(Class<T> type, Object[] args) {
    return stream(args)
        .filter(type::isInstance)
        .toArray(length -> (T[]) Array.newInstance(type, length));
  }
}
