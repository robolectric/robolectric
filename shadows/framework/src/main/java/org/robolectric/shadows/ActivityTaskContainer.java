package org.robolectric.shadows;

import android.graphics.Rect;
import android.os.Build.VERSION_CODES;
import java.util.List;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;

/**
 * Container hierarchy abstraction for {@link ActivityTaskSupervisor}, matching the AOSP window
 * container model for the current API level:
 *
 * <ul>
 *   <li>API 24–30: {@link ActivityStackContainer} ({@code ActivityDisplay} -&gt; {@code
 *       ActivityStack} -&gt; {@code Task})
 *   <li>API 31+: {@link TaskDisplayAreaContainer} ({@code TaskDisplayArea} -&gt; root {@code Task}
 *       -&gt; leaf {@code Task})
 * </ul>
 */
interface ActivityTaskContainer {

  static ActivityTaskContainer create() {
    int apiLevel = RuntimeEnvironment.getApiLevel();
    if (apiLevel >= VERSION_CODES.S) {
      return new TaskDisplayAreaContainer();
    }
    return new ActivityStackContainer(apiLevel >= VERSION_CODES.Q);
  }

  boolean isMultiResumeEnabled();

  boolean supportsSingleInstancePerTask();

  /** Returns all tasks ordered bottom (index 0) to foreground/top (last index). */
  List<ActivityTaskSupervisor.Task> allTasksBottomToTop();

  @Nullable
  ActivityTaskSupervisor.Task topTaskOnDisplay(int displayId);

  void addTask(ActivityTaskSupervisor.Task task);

  void attachSplitScreenPair(
      ActivityTaskSupervisor.Task primaryTask,
      ActivityTaskSupervisor.Task secondaryTask,
      int displayId,
      @Nullable Rect[] splitBounds);

  void moveTaskToFront(ActivityTaskSupervisor.Task task);

  void sendTaskToBack(ActivityTaskSupervisor.Task task);

  void removeEmptyTask(ActivityTaskSupervisor.Task task);

  void computeVisibility();

  /**
   * Exits split-screen where only a single non-explicit multi-window task remains, returning the
   * tasks promoted back to {@link ActivityTaskSupervisor.WindowingMode#FULLSCREEN}.
   */
  List<ActivityTaskSupervisor.Task> exitSplitScreenIfNeeded();
}
