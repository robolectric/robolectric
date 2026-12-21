package org.robolectric.shadows;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.robolectric.shadows.ActivityTaskSupervisor.Task;

/**
 * AOSP S+ (API 31+) {@code RootWindowContainer} -&gt; {@code TaskDisplayArea} -&gt; root {@code
 * Task} -&gt; leaf {@code Task} container hierarchy.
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
    TaskNode root = new TaskNode();
    root.childTasks.add(task);
    tda.rootTasks.add(root);
    rootNodeByTask.put(task, root);
    touchDisplay(task.displayId);
  }

  @Override
  public void moveTaskToFront(Task task) {
    task.movedToBack = false;
    TaskNode root = rootNodeByTask.get(task);
    TaskDisplayArea tda = displayAreas.get(task.displayId);
    if (root == null || tda == null) {
      return;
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
        boolean rootVisible = !occluded;
        occluded = true;
        for (Task child : root.childTasks) {
          child.visible = rootVisible && !child.movedToBack;
        }
      }
    }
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
    final List<Task> childTasks = new ArrayList<>();
  }
}
