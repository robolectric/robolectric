package org.robolectric.shadows;

import android.graphics.Rect;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.robolectric.shadows.ActivityTaskSupervisor.Task;
import org.robolectric.shadows.ActivityTaskSupervisor.WindowingMode;

/**
 * AOSP N–R (API 24–30) {@code ActivityDisplay} -&gt; {@code ActivityStack} -&gt; {@code Task}
 * container hierarchy. API 24–28 uses single-resume; API 29–30 enables multi-resume across visible
 * stacks and displays.
 */
final class ActivityStackContainer implements ActivityTaskContainer {

  private final boolean multiResumeEnabled;
  private final List<Integer> displayOrder = new ArrayList<>();
  private final Map<Integer, ActivityDisplay> displays = new HashMap<>();
  private final Map<Task, ActivityStack> stackByTask = new IdentityHashMap<>();

  ActivityStackContainer(boolean multiResumeEnabled) {
    this.multiResumeEnabled = multiResumeEnabled;
  }

  @Override
  public boolean isMultiResumeEnabled() {
    return multiResumeEnabled;
  }

  @Override
  public boolean supportsSingleInstancePerTask() {
    return false;
  }

  @Override
  public List<Task> allTasksBottomToTop() {
    List<Task> result = new ArrayList<>();
    for (int displayId : displayOrder) {
      ActivityDisplay display = displays.get(displayId);
      if (display == null) {
        continue;
      }
      for (ActivityStack stack : display.stacks) {
        result.addAll(stack.tasks);
      }
    }
    return result;
  }

  @Override
  @Nullable
  public Task topTaskOnDisplay(int displayId) {
    ActivityDisplay display = displays.get(displayId);
    if (display == null) {
      return null;
    }
    for (int i = display.stacks.size() - 1; i >= 0; i--) {
      ActivityStack stack = display.stacks.get(i);
      for (int j = stack.tasks.size() - 1; j >= 0; j--) {
        Task task = stack.tasks.get(j);
        if (!task.isEmpty()) {
          return task;
        }
      }
    }
    return null;
  }

  @Override
  public void addTask(Task task) {
    ActivityDisplay display = getOrCreateDisplay(task.displayId);
    ActivityStack stack = new ActivityStack(task.windowingMode);
    display.stacks.add(stack);
    touchDisplay(task.displayId);
    stack.tasks.add(task);
    stackByTask.put(task, stack);
  }

  @Override
  public void attachSplitScreenPair(
      Task primaryTask, Task secondaryTask, int displayId, @Nullable Rect[] splitBounds) {
    ActivityStack primaryStack = stackByTask.get(primaryTask);
    if (primaryTask.windowingMode == WindowingMode.FULLSCREEN) {
      primaryTask.windowingMode = WindowingMode.MULTI_WINDOW;
      primaryTask.bounds = splitBounds != null ? splitBounds[0] : null;
      if (primaryStack != null) {
        primaryStack.windowingMode = WindowingMode.MULTI_WINDOW;
      }
    }
    ActivityStack secondaryStack = stackByTask.get(secondaryTask);
    if (secondaryTask.windowingMode == WindowingMode.MULTI_WINDOW && secondaryTask.bounds == null) {
      secondaryTask.bounds = splitBounds != null ? splitBounds[1] : null;
      if (secondaryStack != null) {
        secondaryStack.windowingMode = WindowingMode.MULTI_WINDOW;
      }
    }
  }

  @Override
  public void moveTaskToFront(Task task) {
    task.movedToBack = false;
    ActivityStack stack = stackByTask.get(task);
    ActivityDisplay display = displays.get(task.displayId);
    if (stack == null || display == null) {
      return;
    }
    stack.windowingMode = task.windowingMode;
    stack.tasks.remove(task);
    stack.tasks.add(task);
    display.stacks.remove(stack);
    display.stacks.add(stack);
    touchDisplay(task.displayId);
  }

  @Override
  public void sendTaskToBack(Task task) {
    ActivityStack stack = stackByTask.get(task);
    ActivityDisplay display = displays.get(task.displayId);
    if (stack == null || display == null) {
      return;
    }
    stack.tasks.remove(task);
    stack.tasks.add(0, task);
    display.stacks.remove(stack);
    display.stacks.add(0, stack);
  }

  @Override
  public void removeEmptyTask(Task task) {
    ActivityStack stack = stackByTask.remove(task);
    if (stack == null) {
      return;
    }
    stack.tasks.remove(task);
    if (stack.tasks.isEmpty()) {
      ActivityDisplay display = displays.get(task.displayId);
      if (display != null) {
        display.stacks.remove(stack);
        if (display.stacks.isEmpty()) {
          displays.remove(task.displayId);
          displayOrder.remove(Integer.valueOf(task.displayId));
        }
      }
    }
  }

  @Override
  public void computeVisibility() {
    for (ActivityDisplay display : displays.values()) {
      boolean occluded = false;
      int multiWindowCount = 0;
      for (int i = display.stacks.size() - 1; i >= 0; i--) {
        ActivityStack stack = display.stacks.get(i);
        // Keep stack windowing mode aligned with its top task (e.g., PiP expansion).
        if (!stack.tasks.isEmpty()) {
          stack.windowingMode = stack.tasks.get(stack.tasks.size() - 1).windowingMode;
        }
        boolean allMovedToBack = true;
        for (Task task : stack.tasks) {
          if (!task.movedToBack) {
            allMovedToBack = false;
            break;
          }
        }
        if (allMovedToBack) {
          for (Task task : stack.tasks) {
            task.visible = false;
          }
          continue;
        }
        boolean stackVisible;
        switch (stack.windowingMode) {
          case PINNED:
            stackVisible = true;
            break;
          case FREEFORM:
            stackVisible = !occluded;
            break;
          case MULTI_WINDOW:
            stackVisible = !occluded && multiWindowCount < 2;
            multiWindowCount++;
            if (multiWindowCount >= 2) {
              occluded = true;
            }
            break;
          case FULLSCREEN:
          default:
            stackVisible = !occluded;
            occluded = true;
            break;
        }
        for (Task task : stack.tasks) {
          task.visible = stackVisible && !task.movedToBack;
        }
      }
    }
  }

  @Override
  public List<Task> exitSplitScreenIfNeeded() {
    List<Task> promoted = new ArrayList<>();
    for (ActivityDisplay display : displays.values()) {
      List<ActivityStack> multiWindowStacks = new ArrayList<>();
      for (ActivityStack stack : display.stacks) {
        if (stack.windowingMode == WindowingMode.MULTI_WINDOW) {
          multiWindowStacks.add(stack);
        }
      }
      if (multiWindowStacks.size() == 1) {
        ActivityStack soleStack = multiWindowStacks.get(0);
        if (soleStack.tasks.size() == 1) {
          Task soleTask = soleStack.tasks.get(0);
          if (!soleTask.explicitMultiWindow) {
            soleStack.windowingMode = WindowingMode.FULLSCREEN;
            soleTask.windowingMode = WindowingMode.FULLSCREEN;
            soleTask.bounds = null;
            promoted.add(soleTask);
          }
        }
      }
    }
    return promoted;
  }

  private ActivityDisplay getOrCreateDisplay(int displayId) {
    ActivityDisplay display = displays.get(displayId);
    if (display == null) {
      display = new ActivityDisplay();
      displays.put(displayId, display);
      displayOrder.add(displayId);
    }
    return display;
  }

  private void touchDisplay(int displayId) {
    displayOrder.remove(Integer.valueOf(displayId));
    displayOrder.add(displayId);
  }

  private static final class ActivityDisplay {
    final List<ActivityStack> stacks = new ArrayList<>();
  }

  private static final class ActivityStack {
    WindowingMode windowingMode;
    final List<Task> tasks = new ArrayList<>();

    ActivityStack(WindowingMode windowingMode) {
      this.windowingMode = windowingMode;
    }
  }
}
