package org.robolectric.android.controller;

import static com.google.common.base.Preconditions.checkState;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

public abstract class ComponentController<C extends ComponentController<C, T>, T> {
  protected final C myself;
  protected T component;
  protected final ShadowLooper shadowMainLooper;

  protected Intent intent;

  protected boolean attached;

  public ComponentController(T component, Intent intent) {
    this(component);
    this.intent = intent;
  }

  @SuppressWarnings("unchecked")
  public ComponentController(T component) {
    myself = (C) this;
    this.component = component;
    shadowMainLooper = Shadow.extract(Looper.getMainLooper());
  }

  public T get() {
    return component;
  }

  public abstract C create();

  public abstract C destroy();

  public Intent getIntent() {
    Intent intent =
        this.intent == null
            ? new Intent(RuntimeEnvironment.getApplication(), component.getClass())
            : this.intent;
    if (intent.getComponent() == null) {
      intent.setClass(RuntimeEnvironment.getApplication(), component.getClass());
    }
    return intent;
  }

  protected C invokeWhilePaused(
      final String methodName, final ClassParameter<?>... classParameters) {
    return invokeWhilePaused(
        () -> ReflectionHelpers.callInstanceMethod(component, methodName, classParameters));
  }

  protected C invokeWhilePaused(Runnable runnable) {
    if (ShadowLooper.looperMode() != LooperMode.Mode.LEGACY) {
      checkState(Looper.myLooper() == Looper.getMainLooper(), "Expecting to be on main thread!");
    }
    shadowMainLooper.runPaused(runnable);
    return myself;
  }

  void grantUriPermissionFromIntent(@Nullable Intent intent) {
    if (intent == null || !(component instanceof Context)) {
      return;
    }
    int grantFlags =
        intent.getFlags()
            & (Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
    if ((grantFlags
            & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        == 0) {
      return;
    }
    Context context = (Context) component;
    String targetPackage = context.getPackageName();
    if (targetPackage == null) {
      return;
    }
    grantUriPermissionFromIntent(context, targetPackage, intent, grantFlags);
  }

  private void grantUriPermissionFromIntent(
      Context context, String targetPackage, @Nullable Intent intent, int grantFlags) {
    if (intent == null) {
      return;
    }
    Uri data = intent.getData();
    if (data != null) {
      context.grantUriPermission(targetPackage, data, grantFlags);
    }
    ClipData clipData = intent.getClipData();
    if (clipData != null) {
      for (int i = 0; i < clipData.getItemCount(); i++) {
        ClipData.Item item = clipData.getItemAt(i);
        if (item == null) {
          continue;
        }
        Uri clipUri = item.getUri();
        if (clipUri != null) {
          context.grantUriPermission(targetPackage, clipUri, grantFlags);
        } else {
          grantUriPermissionFromIntent(context, targetPackage, item.getIntent(), grantFlags);
        }
      }
    }
  }
}
