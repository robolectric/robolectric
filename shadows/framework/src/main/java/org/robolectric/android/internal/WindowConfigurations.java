package org.robolectric.android.internal;

import android.app.Activity;
import android.app.WindowConfiguration;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Rect;
import android.hardware.display.DisplayManagerGlobal;
import android.os.Build.VERSION_CODES;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.DisplayInfo;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.util.ReflectionHelpers;

/**
 * Computes the configuration the window manager gives windows: a window filling a display, a
 * freeform window, or one half of split screen.
 *
 * <p>Robolectric internal, do not use.
 */
public final class WindowConfigurations {
  /** The size of the divider between the halves of split screen, as on a device. */
  private static final int SPLIT_SCREEN_DIVIDER_SIZE_DP = 10;

  /** The smallest size of a freeform window whose activity doesn't declare one, as on a device. */
  private static final int DEFAULT_MINIMAL_SIZE_RESIZABLE_TASK_DP = 220;

  private static final Map<Integer, Float> splitScreenDividerPositions = new HashMap<>();
  private static final Map<Activity, Boolean> splitScreenActivities = new WeakHashMap<>();

  private WindowConfigurations() {}

  /** Forgets where the divider of split screen was moved and which activities are in it. */
  public static void reset() {
    splitScreenDividerPositions.clear();
    splitScreenActivities.clear();
  }

  /** Records that the activity is in the given half of the system's split screen. */
  public static void setSplitScreen(Activity activity, boolean topOrLeft) {
    splitScreenActivities.put(activity, topOrLeft);
  }

  /** Records that the activity is no longer in the system's split screen. */
  public static void clearSplitScreen(Activity activity) {
    splitScreenActivities.remove(activity);
  }

  /**
   * Returns which half of split screen the activity was recorded in, or null if it isn't in split
   * screen.
   */
  @Nullable
  public static Boolean getSplitScreenTopOrLeft(Activity activity) {
    return splitScreenActivities.get(activity);
  }

  /**
   * Moves the divider of split screen on the given display as when the user drags its middle to the
   * given fraction of the display's width, or of its height if it is portrait, and releases it. As
   * on a device, the divider snaps to the nearest position the system allows. Returns false if that
   * is past an edge of the display, which dismisses split screen.
   */
  public static boolean setSplitScreenDividerPosition(int displayId, float position) {
    DisplayInfo displayInfo = DisplayManagerGlobal.getInstance().getDisplayInfo(displayId);
    if (displayInfo == null) {
      return true;
    }
    int length = Math.max(displayInfo.logicalWidth, displayInfo.logicalHeight);
    int dividerStart =
        snapSplitScreenDivider(
            displayInfo,
            Math.round(length * position - getSplitScreenDividerSize(displayInfo) / 2f),
            /* canDismiss= */ true);
    if (dividerStart < 0 || dividerStart >= length) {
      splitScreenDividerPositions.remove(displayId);
      return false;
    }
    splitScreenDividerPositions.put(displayId, dividerStart / (float) length);
    return true;
  }

  /**
   * Returns where the divider of split screen starts once it is released at the given position, as
   * the system's DividerSnapAlgorithm decides: in the middle of the display, where one of the
   * activities gets a 16:9 window if that is at least the minimal size, or past an edge of the
   * display to dismiss split screen.
   */
  private static int snapSplitScreenDivider(
      DisplayInfo displayInfo, int position, boolean canDismiss) {
    int length = Math.max(displayInfo.logicalWidth, displayInfo.logicalHeight);
    int dividerSize = getSplitScreenDividerSize(displayInfo);
    int size =
        (int) Math.floor(9f / 16 * Math.min(displayInfo.logicalWidth, displayInfo.logicalHeight));
    boolean fitsMinimalSize =
        size
            >= Math.round(
                DEFAULT_MINIMAL_SIZE_RESIZABLE_TASK_DP
                    * displayInfo.logicalDensityDpi
                    / (float) DisplayMetrics.DENSITY_DEFAULT);
    // Before S, the divider has to get closer to an edge to dismiss split screen.
    float dismissDistanceMultiplier =
        RuntimeEnvironment.getApiLevel() >= VERSION_CODES.S ? 1 : 0.35f;
    int[] targets = {
      -dividerSize, size, length / 2 - dividerSize / 2, length - size - dividerSize, length
    };
    int snappedPosition = targets[2];
    float minDistance = Float.MAX_VALUE;
    for (int i = 0; i < targets.length; i++) {
      boolean dismisses = i == 0 || i == targets.length - 1;
      if (dismisses ? !canDismiss : (i != 2 && !fitsMinimalSize)) {
        continue;
      }
      float distance =
          Math.abs(position - targets[i]) / (dismisses ? dismissDistanceMultiplier : 1);
      if (distance < minDistance) {
        snappedPosition = targets[i];
        minDistance = distance;
      }
    }
    return snappedPosition;
  }

  private static int getSplitScreenDividerSize(DisplayInfo displayInfo) {
    return Math.round(
        SPLIT_SCREEN_DIVIDER_SIZE_DP
            * displayInfo.logicalDensityDpi
            / (float) DisplayMetrics.DENSITY_DEFAULT);
  }

  /**
   * Returns what the configuration of a window filling the display overrides in the global
   * configuration, to apply with {@link Configuration#updateFrom}.
   *
   * <p>Returns null for the default display, a display that does not exist, and before O.
   */
  @Nullable
  public static Configuration getDisplayOverrideConfiguration(int displayId) {
    if (displayId == Display.DEFAULT_DISPLAY
        || displayId == Display.INVALID_DISPLAY
        || RuntimeEnvironment.getApiLevel() < VERSION_CODES.O) {
      return null;
    }
    DisplayInfo displayInfo = DisplayManagerGlobal.getInstance().getDisplayInfo(displayId);
    if (displayInfo == null) {
      return null;
    }
    Configuration configuration =
        createOverrideConfiguration(
            displayId,
            displayInfo,
            displayInfo.logicalWidth,
            displayInfo.logicalHeight,
            /* computeSmallestWidth= */ true);
    if (RuntimeEnvironment.getApiLevel() >= VERSION_CODES.P) {
      Rect bounds = new Rect(0, 0, displayInfo.logicalWidth, displayInfo.logicalHeight);
      setBounds(configuration.windowConfiguration, bounds, bounds);
    }
    return configuration;
  }

  /** Returns the configuration of a window filling the display, given the global configuration. */
  public static Configuration getDisplayConfiguration(
      int displayId, Configuration globalConfiguration) {
    return withOverride(globalConfiguration, getDisplayOverrideConfiguration(displayId));
  }

  /** Returns the display metrics of a window filling the display, given the global metrics. */
  @Nullable
  public static DisplayMetrics getDisplayMetrics(
      int displayId, @Nullable DisplayMetrics globalMetrics) {
    if (getDisplayOverrideConfiguration(displayId) == null) {
      return globalMetrics;
    }
    DisplayMetrics displayMetrics = new DisplayMetrics();
    DisplayManagerGlobal.getInstance().getRealDisplay(displayId).getMetrics(displayMetrics);
    return displayMetrics;
  }

  /** Returns the display metrics of a window with the given bounds, given the display's. */
  @Nullable
  public static DisplayMetrics getWindowMetrics(
      @Nullable DisplayMetrics displayMetrics, Rect windowBounds) {
    if (displayMetrics == null) {
      return null;
    }
    DisplayMetrics windowMetrics = new DisplayMetrics();
    windowMetrics.setTo(displayMetrics);
    windowMetrics.widthPixels = windowMetrics.noncompatWidthPixels = windowBounds.width();
    windowMetrics.heightPixels = windowMetrics.noncompatHeightPixels = windowBounds.height();
    return windowMetrics;
  }

  /**
   * Returns how the configuration of an activity in a freeform window with the given bounds on the
   * given display differs from the global configuration. Returns null for a display that does not
   * exist, and before P.
   */
  @Nullable
  public static Configuration getFreeformOverrideConfiguration(int displayId, Rect bounds) {
    return getWindowOverrideConfiguration(
        displayId, bounds, WindowConfiguration.WINDOWING_MODE_FREEFORM);
  }

  /**
   * Returns how the configuration of an activity in the system's split screen differs from the
   * global configuration. As the system does, the display is split along its longer side by a
   * divider, and the activity is in its top or left half, or in its bottom or right half. Returns
   * null for a display that does not exist, and before P.
   */
  @Nullable
  public static Configuration getSplitScreenOverrideConfiguration(
      int displayId, boolean topOrLeft) {
    if (RuntimeEnvironment.getApiLevel() < VERSION_CODES.P) {
      return null;
    }
    DisplayInfo displayInfo = DisplayManagerGlobal.getInstance().getDisplayInfo(displayId);
    if (displayInfo == null) {
      return null;
    }
    int width = displayInfo.logicalWidth;
    int height = displayInfo.logicalHeight;
    int dividerSize = getSplitScreenDividerSize(displayInfo);
    // As the system does, the divider keeps its ratio of the display when the display changes,
    // then snaps to the nearest position it can rest at.
    Float dividerPosition = splitScreenDividerPositions.get(displayId);
    int length = Math.max(width, height);
    int dividerStart =
        snapSplitScreenDivider(
            displayInfo,
            dividerPosition != null
                ? (int) (length * dividerPosition)
                : length / 2 - dividerSize / 2,
            /* canDismiss= */ false);
    Rect bounds = new Rect(0, 0, width, height);
    if (width > height) {
      if (topOrLeft) {
        bounds.right = dividerStart;
      } else {
        bounds.left = dividerStart + dividerSize;
      }
    } else {
      if (topOrLeft) {
        bounds.bottom = dividerStart;
      } else {
        bounds.top = dividerStart + dividerSize;
      }
    }
    return getWindowOverrideConfiguration(
        displayId, bounds, getSplitScreenWindowingMode(topOrLeft));
  }

  /**
   * Returns how the configuration of an activity differs from the global configuration if it keeps
   * its window on the given display: split screen keeps its half of the display, and freeform or
   * other multi-window modes keep their bounds. Returns null if its window fills the display.
   */
  @Nullable
  public static Configuration getCurrentWindowOverrideConfiguration(
      int displayId, Activity activity) {
    if (RuntimeEnvironment.getApiLevel() < VERSION_CODES.P) {
      return null;
    }
    Configuration activityConfiguration = activity.getResources().getConfiguration();
    WindowConfiguration windowConfiguration = activityConfiguration.windowConfiguration;
    int windowingMode = windowConfiguration.getWindowingMode();
    if (windowingMode == WindowConfiguration.WINDOWING_MODE_UNDEFINED
        || windowingMode == WindowConfiguration.WINDOWING_MODE_FULLSCREEN) {
      return null;
    }
    if (isInSplitScreen(activity)) {
      return getSplitScreenOverrideConfiguration(displayId, isInTopOrLeftOfSplitScreen(activity));
    }
    Rect bounds = windowConfiguration.getBounds();
    return bounds.isEmpty()
        ? null
        : getWindowOverrideConfiguration(displayId, bounds, windowingMode);
  }

  /**
   * Returns the configuration of an activity on the given display, given the global configuration,
   * if it keeps its window.
   */
  public static Configuration getActivityConfiguration(
      int displayId, Activity activity, Configuration globalConfiguration) {
    Configuration windowOverrideConfig = getCurrentWindowOverrideConfiguration(displayId, activity);
    return windowOverrideConfig != null
        ? withOverride(globalConfiguration, windowOverrideConfig)
        : getDisplayConfiguration(displayId, globalConfiguration);
  }

  /**
   * Returns the bounds of the window of an activity with the given configuration if it is in a
   * window of its own, such as a freeform window, split screen, or another multi-window mode, or
   * null if its window fills its display.
   */
  @Nullable
  public static Rect getWindowBounds(Configuration configuration) {
    if (RuntimeEnvironment.getApiLevel() < VERSION_CODES.P) {
      return null;
    }
    WindowConfiguration windowConfiguration = configuration.windowConfiguration;
    int windowingMode = windowConfiguration.getWindowingMode();
    if (windowingMode == WindowConfiguration.WINDOWING_MODE_UNDEFINED
        || windowingMode == WindowConfiguration.WINDOWING_MODE_FULLSCREEN) {
      return null;
    }
    Rect bounds = windowConfiguration.getBounds();
    return bounds.isEmpty() ? null : new Rect(bounds);
  }

  /** Returns whether an activity is in the system's split screen. */
  public static boolean isInSplitScreen(Activity activity) {
    return splitScreenActivities.containsKey(activity)
        && isInSplitScreen(activity.getResources().getConfiguration());
  }

  /** Returns whether an activity is in the top or left half of the system's split screen. */
  public static boolean isInTopOrLeftOfSplitScreen(Activity activity) {
    return isInSplitScreen(activity) && Boolean.TRUE.equals(splitScreenActivities.get(activity));
  }

  /** Returns whether an activity with the given configuration is in the system's split screen. */
  public static boolean isInSplitScreen(Configuration configuration) {
    if (RuntimeEnvironment.getApiLevel() < VERSION_CODES.P) {
      return false;
    }
    int windowingMode = configuration.windowConfiguration.getWindowingMode();
    return windowingMode == getSplitScreenWindowingMode(/* topOrLeft= */ true)
        || windowingMode == getSplitScreenWindowingMode(/* topOrLeft= */ false);
  }

  /**
   * Returns whether an activity with the given configuration is in the top or left half of split
   * screen.
   */
  public static boolean isInTopOrLeftOfSplitScreen(Configuration configuration) {
    if (!isInSplitScreen(configuration)) {
      return false;
    }
    WindowConfiguration windowConfiguration = configuration.windowConfiguration;
    if (RuntimeEnvironment.getApiLevel() >= VERSION_CODES.S_V2) {
      Rect bounds = windowConfiguration.getBounds();
      return bounds.left == 0 && bounds.top == 0;
    }
    return windowConfiguration.getWindowingMode()
        == getSplitScreenWindowingMode(/* topOrLeft= */ true);
  }

  /**
   * Returns the windowing mode of the system's split screen: the primary and secondary split screen
   * modes before S_V2, and multi-window mode after, when split screen moved to Shell.
   */
  private static int getSplitScreenWindowingMode(boolean topOrLeft) {
    if (RuntimeEnvironment.getApiLevel() >= VERSION_CODES.S_V2) {
      return WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW;
    }
    return ReflectionHelpers.getStaticField(
        WindowConfiguration.class,
        topOrLeft
            ? "WINDOWING_MODE_SPLIT_SCREEN_PRIMARY"
            : "WINDOWING_MODE_SPLIT_SCREEN_SECONDARY");
  }

  /**
   * Returns how the configuration of an activity in a window with the given bounds and windowing
   * mode on the given display differs from the global configuration. Returns null for a display
   * that does not exist, and before P.
   */
  @Nullable
  public static Configuration getWindowOverrideConfiguration(
      int displayId, Rect bounds, int windowingMode) {
    if (RuntimeEnvironment.getApiLevel() < VERSION_CODES.P) {
      return null;
    }
    DisplayInfo displayInfo = DisplayManagerGlobal.getInstance().getDisplayInfo(displayId);
    if (displayInfo == null) {
      return null;
    }
    Configuration configuration =
        createOverrideConfiguration(
            displayId,
            displayInfo,
            bounds.width(),
            bounds.height(),
            isFloatingWindowingMode(windowingMode));
    setBounds(
        configuration.windowConfiguration,
        bounds,
        new Rect(0, 0, displayInfo.logicalWidth, displayInfo.logicalHeight));
    configuration.windowConfiguration.setWindowingMode(windowingMode);
    return configuration;
  }

  /**
   * Returns whether the device supports freeform window management on the given display, matching
   * AOSP's {@code mSupportsFreeformWindowManagement} check.
   */
  public static boolean supportsFreeformWindowManagement(Context context, int displayId) {
    return hasFreeformFeatureOrDevSetting(context) || isFreeformDisplayArea(context, displayId);
  }

  /**
   * Returns whether the display area launches tasks in freeform windowing mode by default, matching
   * AOSP's {@code TaskDisplayArea.inFreeformWindowingMode()}.
   */
  public static boolean isFreeformDisplayArea(Context context, int displayId) {
    if (RuntimeEnvironment.getApiLevel() >= VERSION_CODES.P) {
      Configuration globalConfig =
          RuntimeEnvironment.getApplication() != null
              ? RuntimeEnvironment.getApplication().getResources().getConfiguration()
              : context.getResources().getConfiguration();
      Configuration displayConfig = getDisplayConfiguration(displayId, globalConfig);
      if (displayConfig.windowConfiguration.getWindowingMode()
          == WindowConfiguration.WINDOWING_MODE_FREEFORM) {
        return true;
      }
    }
    if (isExternalDesktopDisplay(context, displayId)) {
      return true;
    }
    if (!hasFreeformFeatureOrDevSetting(context)) {
      return false;
    }
    PackageManager packageManager = context.getPackageManager();
    if (packageManager != null && packageManager.hasSystemFeature(PackageManager.FEATURE_PC)) {
      return true;
    }
    return getIntegerResource(
            "config_windowManagerDefaultWindowingMode",
            WindowConfiguration.WINDOWING_MODE_UNDEFINED)
        == WindowConfiguration.WINDOWING_MODE_FREEFORM;
  }

  private static boolean hasFreeformFeatureOrDevSetting(Context context) {
    PackageManager packageManager = context.getPackageManager();
    if (packageManager != null
        && packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)) {
      return true;
    }
    ContentResolver resolver = context.getContentResolver();
    return resolver != null
        && Settings.Global.getInt(
                resolver, Settings.Global.DEVELOPMENT_ENABLE_FREEFORM_WINDOWS_SUPPORT, 0)
            != 0;
  }

  private static boolean isExternalDesktopDisplay(Context context, int displayId) {
    if (displayId == Display.DEFAULT_DISPLAY
        || RuntimeEnvironment.getApiLevel() < VERSION_CODES.Q) {
      return false;
    }
    ContentResolver resolver = context.getContentResolver();
    return resolver != null
        && Settings.Global.getInt(
                resolver, Settings.Global.DEVELOPMENT_FORCE_DESKTOP_MODE_ON_EXTERNAL_DISPLAYS, 0)
            != 0;
  }

  private static boolean isFloatingWindowingMode(int windowingMode) {
    return windowingMode == WindowConfiguration.WINDOWING_MODE_FREEFORM
        || windowingMode == WindowConfiguration.WINDOWING_MODE_PINNED;
  }

  private static Configuration createOverrideConfiguration(
      int displayId,
      DisplayInfo displayInfo,
      int widthPx,
      int heightPx,
      boolean computeSmallestWidth) {
    Configuration configuration = new Configuration();
    configuration.unset();
    float density = displayInfo.logicalDensityDpi / (float) DisplayMetrics.DENSITY_DEFAULT;
    int widthDp = (int) (widthPx / density + 0.5f);
    int heightDp = (int) (heightPx / density + 0.5f);
    configuration.densityDpi = displayInfo.logicalDensityDpi;
    configuration.screenWidthDp = widthDp;
    configuration.screenHeightDp = heightDp;
    if (computeSmallestWidth) {
      // As TaskFragment#computeConfigResourceOverrides does, only displays and floating windows
      // compute smallestScreenWidthDp from their own bounds; split-screen inherits the display's.
      configuration.smallestScreenWidthDp = Math.min(widthDp, heightDp);
    }
    configuration.orientation =
        widthDp > heightDp
            ? Configuration.ORIENTATION_LANDSCAPE
            : Configuration.ORIENTATION_PORTRAIT;
    configuration.screenLayout =
        computeScreenLayout(widthDp, heightDp) | Configuration.SCREENLAYOUT_ROUND_NO;
    if (displayId != Display.DEFAULT_DISPLAY
        && RuntimeEnvironment.getApiLevel() < VERSION_CODES.S) {
      // Before S, resources on another display report that it has no touchscreen.
      configuration.touchscreen = Configuration.TOUCHSCREEN_NOTOUCH;
    }
    return configuration;
  }

  /**
   * Returns the screen layout size and long flags for a window of the given size, matching AOSP's
   * {@link Configuration#reduceScreenLayout}.
   */
  private static int computeScreenLayout(int widthDp, int heightDp) {
    int shortSide = Math.min(widthDp, heightDp);
    int longSide = Math.max(widthDp, heightDp);
    if (longSide < 470) {
      return Configuration.SCREENLAYOUT_SIZE_SMALL | Configuration.SCREENLAYOUT_LONG_NO;
    }
    int layoutSize;
    if (longSide >= 960 && shortSide >= 720) {
      layoutSize = Configuration.SCREENLAYOUT_SIZE_XLARGE;
    } else if (longSide >= 640 && shortSide >= 480) {
      layoutSize = Configuration.SCREENLAYOUT_SIZE_LARGE;
    } else {
      layoutSize = Configuration.SCREENLAYOUT_SIZE_NORMAL;
    }
    int layoutLong =
        ((longSide * 3) / 5) >= (shortSide - 1)
            ? Configuration.SCREENLAYOUT_LONG_YES
            : Configuration.SCREENLAYOUT_LONG_NO;
    return layoutSize | layoutLong;
  }

  private static int getIntegerResource(String name, int defaultValue) {
    Resources resources = Resources.getSystem();
    int id = resources.getIdentifier(name, "integer", "android");
    return id != 0 ? resources.getInteger(id) : defaultValue;
  }

  private static void setBounds(
      WindowConfiguration windowConfiguration, Rect bounds, Rect displayBounds) {
    windowConfiguration.setBounds(bounds);
    windowConfiguration.setAppBounds(bounds);
    if (RuntimeEnvironment.getApiLevel() >= VERSION_CODES.S
        && Boolean.parseBoolean(
            System.getProperty("robolectric.deviceconfig.useMaxBounds", "true"))) {
      windowConfiguration.setMaxBounds(displayBounds);
    }
  }

  private static Configuration withOverride(
      Configuration configuration, @Nullable Configuration overrideConfig) {
    if (overrideConfig == null) {
      return configuration;
    }
    Configuration result = new Configuration(configuration);
    result.updateFrom(overrideConfig);
    return result;
  }
}
