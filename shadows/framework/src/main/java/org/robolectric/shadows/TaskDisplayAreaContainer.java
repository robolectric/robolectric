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
 * AOSP S+ (API 31+) {@code RootWindowContainer} -&gt; {@code TaskDisplayArea} -&gt; root {@code
 * Task} -&gt; leaf {@code Task} container hierarchy. Split-screen tasks are child leaf tasks under
 * a shared split-screen root {@code Task}, matching the removal of {@code ActivityStack} in Android
 * 12.
 */
final class TaskDisplayAreaContainer implements ActivityTaskContainer {

  private final List<Integer> displayOrder = new ArrayList<>();
  private final Map<Integer, TaskDisplayArea> displayAreas = new HashMap<>();
  private final Map<Task, TaskNode> rootNodeByTask = new IdentityHashMap<>();

  @Override
  public boolean isMultiResumeEnabled() {
    return true;
  }

  @Override
  public boolean supportsSingleInstancePerTask() {
    return true;
  }

  @Override
  public List<Task> allTasksBottomToTop() {
    List<Task> result = new ArrayList<>();
    for (int displayId : displayOrder) {
      TaskDisplayArea tda = displayAreas.get(displayId);
      if (tda == null) {
        continue;
      }
      for (TaskNode root : tda.rootTasks) {
        result.addAll(root.childTasks);
      }
    }
    return result;
  }

  @Override
  @Nullable
  public Task topTaskOnDisplay(int displayId) {
    TaskDisplayArea tda = displayAreas.get(displayId);
    if (tda == null) {
      return null;
    }
    for (int i = tda.rootTasks.size() - 1; i >= 0; i--) {
      TaskNode root = tda.rootTasks.get(i);
      for (int j = root.childTasks.size() - 1; j >= 0; j--) {
        Task task = root.childTasks.get(j);
        if (!task.isEmpty()) {
          return task;
        }
      }
    }
    return null;
  }

  @Override
  public void addTask(Task task) {
    TaskDisplayArea tda = getOrCreateDisplayArea(task.displayId);
    TaskNode root = new TaskNode(task.windowingMode, /* isSplitRoot= */ false);
    root.childTasks.add(task);
    tda.rootTasks.add(root);
    rootNodeByTask.put(task, root);
    touchDisplay(task.displayId);
  }

  @Override
  public void attachSplitScreenPair(
      Task primaryTask, Task secondaryTask, int displayId, @Nullable Rect[] splitBounds) {
    TaskDisplayArea tda = getOrCreateDisplayArea(displayId);
    TaskNode primaryNode = rootNodeByTask.get(primaryTask);
    TaskNode secondaryNode = rootNodeByTask.get(secondaryTask);
    if (primaryNode == null || secondaryNode == null) {
      return;
    }
    // If primary is already inside a split root, reparent secondary into the same split root.
    TaskNode splitRoot;
    if (primaryNode.isSplitRoot) {
      splitRoot = primaryNode;
      if (secondaryNode != splitRoot) {
        secondaryNode.childTasks.remove(secondaryTask);
        if (secondaryNode.childTasks.isEmpty()) {
          tda.rootTasks.remove(secondaryNode);
        }
        splitRoot.childTasks.add(secondaryTask);
        rootNodeByTask.put(secondaryTask, splitRoot);
      }
    } else {
      splitRoot = new TaskNode(WindowingMode.MULTI_WINDOW, /* isSplitRoot= */ true);
      int insertIndex = tda.rootTasks.indexOf(primaryNode);
      primaryNode.childTasks.remove(primaryTask);
      if (primaryNode.childTasks.isEmpty()) {
        tda.rootTasks.remove(primaryNode);
      }
      secondaryNode.childTasks.remove(secondaryTask);
      if (secondaryNode.childTasks.isEmpty()) {
        tda.rootTasks.remove(secondaryNode);
      }
      splitRoot.childTasks.add(primaryTask);
      splitRoot.childTasks.add(secondaryTask);
      if (insertIndex >= 0 && insertIndex <= tda.rootTasks.size()) {
        tda.rootTasks.add(insertIndex, splitRoot);
      } else {
        tda.rootTasks.add(splitRoot);
      }
      rootNodeByTask.put(primaryTask, splitRoot);
      rootNodeByTask.put(secondaryTask, splitRoot);
    }

    if (primaryTask.windowingMode == WindowingMode.FULLSCREEN) {
      primaryTask.windowingMode = WindowingMode.MULTI_WINDOW;
      primaryTask.bounds = splitBounds != null ? splitBounds[0] : null;
    }
    if (secondaryTask.windowingMode == WindowingMode.MULTI_WINDOW && secondaryTask.bounds == null) {
      secondaryTask.bounds = splitBounds != null ? splitBounds[1] : null;
    }
    touchDisplay(displayId);
  }

  @Override
  public void moveTaskToFront(Task task) {
    task.movedToBack = false;
    TaskNode root = rootNodeByTask.get(task);
    TaskDisplayArea tda = displayAreas.get(task.displayId);
    if (root == null || tda == null) {
      return;
    }
    if (!root.isSplitRoot) {
      root.windowingMode = task.windowingMode;
    }
    root.childTasks.remove(task);
    root.childTasks.add(task);
    tda.rootTasks.remove(root);
    tda.rootTasks.add(root);
    touchDisplay(task.displayId);
  }

  @Override
  public void sendTaskToBack(Task task) {
    TaskNode root = rootNodeByTask.get(task);
    TaskDisplayArea tda = displayAreas.get(task.displayId);
    if (root == null || tda == null) {
      return;
    }
    tda.rootTasks.remove(root);
    tda.rootTasks.add(0, root);
  }

  @Override
  public void removeEmptyTask(Task task) {
    TaskNode root = rootNodeByTask.remove(task);
    if (root == null) {
      return;
    }
    root.childTasks.remove(task);
    if (root.childTasks.isEmpty()) {
      TaskDisplayArea tda = displayAreas.get(task.displayId);
      if (tda != null) {
        tda.rootTasks.remove(root);
        if (tda.rootTasks.isEmpty()) {
          displayAreas.remove(task.displayId);
          displayOrder.remove(Integer.valueOf(task.displayId));
        }
      }
    }
  }

  @Override
  public void computeVisibility() {
    for (TaskDisplayArea tda : displayAreas.values()) {
      boolean occluded = false;
      for (int i = tda.rootTasks.size() - 1; i >= 0; i--) {
        TaskNode root = tda.rootTasks.get(i);
        if (!root.isSplitRoot && !root.childTasks.isEmpty()) {
          root.windowingMode = root.childTasks.get(root.childTasks.size() - 1).windowingMode;
        }
        boolean allMovedToBack = true;
        for (Task child : root.childTasks) {
          if (!child.movedToBack) {
            allMovedToBack = false;
            break;
          }
        }
        if (allMovedToBack) {
          for (Task child : root.childTasks) {
            child.visible = false;
          }
          continue;
        }
        boolean rootVisible;
        switch (root.windowingMode) {
          case PINNED:
            rootVisible = true;
            break;
          case FREEFORM:
            rootVisible = !occluded;
            break;
          case MULTI_WINDOW:
            rootVisible = !occluded;
            if (root.isSplitRoot) {
              occluded = true;
            }
            break;
          case FULLSCREEN:
          default:
            rootVisible = !occluded;
            occluded = true;
            break;
        }
        // Under a split root Task, all child leaf Tasks are visible together.
        for (Task child : root.childTasks) {
          child.visible = rootVisible && !child.movedToBack;
        }
      }
    }
  }

  @Override
  public List<Task> exitSplitScreenIfNeeded() {
    List<Task> promotedTasks = new ArrayList<>();
    for (TaskDisplayArea tda : displayAreas.values()) {
      for (int i = 0; i < tda.rootTasks.size(); i++) {
        TaskNode root = tda.rootTasks.get(i);
        if (!root.isSplitRoot || root.childTasks.size() != 1) {
          continue;
        }
        Task sole = root.childTasks.get(0);
        if (sole.explicitMultiWindow) {
          continue;
        }
        // Promote the sole surviving child leaf Task back to a FULLSCREEN root Task.
        TaskNode promoted = new TaskNode(WindowingMode.FULLSCREEN, /* isSplitRoot= */ false);
        promoted.childTasks.add(sole);
        tda.rootTasks.set(i, promoted);
        rootNodeByTask.put(sole, promoted);
        sole.windowingMode = WindowingMode.FULLSCREEN;
        sole.bounds = null;
        promotedTasks.add(sole);
      }
    }
    return promotedTasks;
  }

  private TaskDisplayArea getOrCreateDisplayArea(int displayId) {
    TaskDisplayArea tda = displayAreas.get(displayId);
    if (tda == null) {
      tda = new TaskDisplayArea();
      displayAreas.put(displayId, tda);
      displayOrder.add(displayId);
    }
    return tda;
  }

  private void touchDisplay(int displayId) {
    displayOrder.remove(Integer.valueOf(displayId));
    displayOrder.add(displayId);
  }

  private static final class TaskDisplayArea {
    final List<TaskNode> rootTasks = new ArrayList<>();
  }

  private static final class TaskNode {
    WindowingMode windowingMode;
    final boolean isSplitRoot;
    final List<Task> childTasks = new ArrayList<>();

    TaskNode(WindowingMode windowingMode, boolean isSplitRoot) {
      this.windowingMode = windowingMode;
      this.isSplitRoot = isSplitRoot;
    }
  }
}
