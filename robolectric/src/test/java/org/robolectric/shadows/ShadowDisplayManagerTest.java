package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.O;
import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.R;
import static android.os.Build.VERSION_CODES.S;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.shadows.ShadowDisplayManagerTest.HideFromJB.getGlobal;
import static org.robolectric.shadows.ShadowLooper.shadowMainLooper;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.Presentation;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.display.BrightnessChangeEvent;
import android.hardware.display.BrightnessConfiguration;
import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManagerGlobal;
import android.hardware.display.VirtualDisplay;
import android.os.Process;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.Surface;
import android.view.WindowManager;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.junit.rules.SetSystemPropertyRule;
import org.robolectric.shadow.api.Shadow;

/** Tests for {@link ShadowDisplayManager}. */
@RunWith(AndroidJUnit4.class)
public class ShadowDisplayManagerTest {
  @Rule public SetSystemPropertyRule setSystemPropertyRule = new SetSystemPropertyRule();

  private DisplayManager instance;

  @Before
  public void setUp() throws Exception {
    instance =
        (DisplayManager)
            ApplicationProvider.getApplicationContext().getSystemService(Context.DISPLAY_SERVICE);
  }

  @Test
  public void getDisplayInfo_shouldReturnCopy() {
    DisplayInfo displayInfo = getGlobal().getDisplayInfo(Display.DEFAULT_DISPLAY);
    int origAppWidth = displayInfo.appWidth;
    displayInfo.appWidth++;
    assertThat(getGlobal().getDisplayInfo(Display.DEFAULT_DISPLAY).appWidth)
        .isEqualTo(origAppWidth);
  }

  @Test
  public void forNonexistentDisplay_getDisplayInfo_shouldReturnNull() {
    assertThat(getGlobal().getDisplayInfo(3)).isNull();
  }

  @Test
  public void forNonexistentDisplay_changeDisplay_shouldThrow() {
    try {
      ShadowDisplayManager.changeDisplay(3, "");
      fail("Expected Exception thrown");
    } catch (IllegalStateException e) {
      assertThat(e).hasMessageThat().contains("no display 3");
    }
  }

  @Test
  public void forNonexistentDisplay_removeDisplay_shouldThrow() {
    try {
      ShadowDisplayManager.removeDisplay(3);
      fail("Expected Exception thrown");
    } catch (IllegalStateException e) {
      assertThat(e).hasMessageThat().contains("no display 3");
    }
  }

  @Test
  public void addDisplay() {
    int displayId = ShadowDisplayManager.addDisplay("w100dp-h200dp");
    assertThat(displayId).isGreaterThan(0);

    DisplayInfo di = getGlobal().getDisplayInfo(displayId);
    assertThat(di.appWidth).isEqualTo(100);
    assertThat(di.appHeight).isEqualTo(200);

    Display display = instance.getDisplay(displayId);
    assertThat(display.getDisplayId()).isEqualTo(displayId);
    assertThat(display.getName()).isEqualTo("Built-in screen");
  }

  @Test
  public void addDisplay_withGivenType_shouldReflectInAddedDisplay() {
    int displayId = ShadowDisplayManager.addDisplay("w100dp-h200dp", Display.TYPE_EXTERNAL);

    assertThat(instance.getDisplay(displayId).getType()).isEqualTo(Display.TYPE_EXTERNAL);
  }

  @Test
  public void addDisplay_setsOwnerUid() {
    int displayId = ShadowDisplayManager.addDisplay("w100dp-h200dp", Display.TYPE_EXTERNAL);

    Display display = instance.getDisplay(displayId);
    assertThat(display.getOwnerUid()).isEqualTo(Process.myUid());
  }

  @Test
  public void addDisplay_withName_shouldReflectInAddedDisplay() {
    int displayId = ShadowDisplayManager.addDisplay("w100dp-h200dp", "VirtualDevice_1");
    assertThat(displayId).isGreaterThan(0);

    DisplayInfo di = getGlobal().getDisplayInfo(displayId);
    assertThat(di.appWidth).isEqualTo(100);
    assertThat(di.appHeight).isEqualTo(200);

    Display display = instance.getDisplay(displayId);
    assertThat(display.getDisplayId()).isEqualTo(displayId);
    assertThat(display.getName()).isEqualTo("VirtualDevice_1");
  }

  @Test
  @Config(minSdk = S)
  public void createWindowContext_onNonDefaultDisplay_hasThatDisplaysConfiguration() {
    Display display =
        instance.getDisplay(ShadowDisplayManager.addDisplay("w960dp-h540dp-land-xhdpi"));

    Context windowContext =
        ApplicationProvider.getApplicationContext()
            .createWindowContext(display, TYPE_APPLICATION_OVERLAY, null);

    Configuration configuration = windowContext.getResources().getConfiguration();
    assertThat(configuration.screenWidthDp).isEqualTo(960);
    assertThat(configuration.orientation).isEqualTo(Configuration.ORIENTATION_LANDSCAPE);
    assertThat(configuration.densityDpi).isEqualTo(DisplayMetrics.DENSITY_XHIGH);
    assertThat(
            windowContext
                .getSystemService(WindowManager.class)
                .getCurrentWindowMetrics()
                .getBounds())
        .isEqualTo(new Rect(0, 0, 1920, 1080));
  }

  @Test
  @Config(minSdk = S, qualifiers = "w411dp-h891dp")
  public void createWindowContext_onDefaultDisplay_followsTheGlobalConfiguration() {
    Context windowContext =
        ApplicationProvider.getApplicationContext()
            .createWindowContext(
                instance.getDisplay(Display.DEFAULT_DISPLAY), TYPE_APPLICATION_OVERLAY, null);

    RuntimeEnvironment.setQualifiers("w673dp-h841dp");

    assertThat(windowContext.getResources().getConfiguration().screenWidthDp).isEqualTo(673);
  }

  @Test
  @Config(minSdk = S)
  public void presentation_onNonDefaultDisplay_hasThatDisplaysConfiguration() {
    Display display =
        instance.getDisplay(ShadowDisplayManager.addDisplay("w960dp-h540dp-land-xhdpi"));
    Activity activity = Robolectric.setupActivity(Activity.class);

    Presentation presentation = new Presentation(activity, display);

    Configuration configuration = presentation.getContext().getResources().getConfiguration();
    assertThat(configuration.screenWidthDp).isEqualTo(960);
    assertThat(configuration.densityDpi).isEqualTo(DisplayMetrics.DENSITY_XHIGH);
  }

  @Test
  @Config(minSdk = O)
  public void changeDisplay_withAnActivityOnIt_recreatesTheActivityAtTheNewSize() {
    int displayId = ShadowDisplayManager.addDisplay("w960dp-h540dp-land-xhdpi");

    try (ActivityController<Activity> controller =
        buildActivityOnDisplay(Activity.class, displayId).setup()) {
      Activity activity = controller.get();

      ShadowDisplayManager.changeDisplay(displayId, "w1280dp-h720dp-land-xhdpi");

      assertThat(controller.get()).isNotSameInstanceAs(activity);
      assertThat(controller.get().getResources().getConfiguration().screenWidthDp).isEqualTo(1280);
    }
  }

  @Test
  @Config(minSdk = O)
  public void changeDisplay_withLegacyConfigurationChange_showsTheRecreatedActivity() {
    setSystemPropertyRule.set("robolectric.useLegacyConfigurationChange", "true");
    int displayId = ShadowDisplayManager.addDisplay("w960dp-h540dp-land-xhdpi");

    try (ActivityController<Activity> controller =
        buildActivityOnDisplay(Activity.class, displayId).setup()) {
      Activity activity = controller.get();

      ShadowDisplayManager.changeDisplay(displayId, "w1280dp-h720dp-land-xhdpi");

      assertThat(controller.get()).isNotSameInstanceAs(activity);
      assertThat(controller.get().getWindow().getDecorView().isAttachedToWindow()).isTrue();
    }
  }

  @Test
  @Config(minSdk = O)
  public void changeDisplay_withAnActivityHandlingSizeChanges_resizesTheActivity() {
    int displayId = ShadowDisplayManager.addDisplay("w960dp-h540dp-land-xhdpi");
    handleSizeChanges(ConfigurationRecordingActivity.class);

    try (ActivityController<ConfigurationRecordingActivity> controller =
        buildActivityOnDisplay(ConfigurationRecordingActivity.class, displayId).setup()) {
      ConfigurationRecordingActivity activity = controller.get();

      ShadowDisplayManager.changeDisplay(displayId, "w1280dp-h720dp-land-xhdpi");

      assertThat(controller.get()).isSameInstanceAs(activity);
      assertThat(activity.lastConfiguration.screenWidthDp).isEqualTo(1280);
      assertThat(activity.getResources().getDisplayMetrics().widthPixels).isEqualTo(2560);
    }
  }

  @Test
  @Config(minSdk = O)
  public void changeDisplay_withoutChangingItsConfiguration_leavesActivitiesAlone() {
    int displayId = ShadowDisplayManager.addDisplay("w960dp-h540dp-land-xhdpi");
    handleSizeChanges(ConfigurationRecordingActivity.class);

    try (ActivityController<ConfigurationRecordingActivity> controller =
        buildActivityOnDisplay(ConfigurationRecordingActivity.class, displayId).setup()) {
      ConfigurationRecordingActivity activity = controller.get();

      shadowOf(instance.getDisplay(displayId)).setName("Renamed display");
      shadowMainLooper().idle();

      assertThat(controller.get()).isSameInstanceAs(activity);
      assertThat(activity.lastConfiguration).isNull();
    }
  }

  @Test
  @Config(minSdk = O)
  public void removeDisplay_withAnActivityOnIt_movesTheActivityToTheDefaultDisplay() {
    int displayId = ShadowDisplayManager.addDisplay("w960dp-h540dp-land-xhdpi");

    try (ActivityController<Activity> controller =
        buildActivityOnDisplay(Activity.class, displayId).setup()) {
      ShadowDisplayManager.removeDisplay(displayId);

      Activity activity = controller.get();
      assertThat(activity.getWindowManager().getDefaultDisplay().getDisplayId())
          .isEqualTo(Display.DEFAULT_DISPLAY);
      assertThat(activity.getResources().getConfiguration().screenWidthDp)
          .isEqualTo(
              ApplicationProvider.getApplicationContext()
                  .getResources()
                  .getConfiguration()
                  .screenWidthDp);
    }
  }

  @Test
  @Config(minSdk = O)
  public void removeDisplay_withAnActivityHandlingTheMove_movesItToTheDefaultDisplay() {
    int displayId = ShadowDisplayManager.addDisplay("w960dp-h540dp-land-xhdpi");
    handleSizeChanges(ConfigurationRecordingActivity.class);

    try (ActivityController<ConfigurationRecordingActivity> controller =
        buildActivityOnDisplay(ConfigurationRecordingActivity.class, displayId).setup()) {
      ConfigurationRecordingActivity activity = controller.get();

      ShadowDisplayManager.removeDisplay(displayId);

      Point defaultDisplaySize = new Point();
      ShadowDisplay.getDefaultDisplay().getRealSize(defaultDisplaySize);
      assertThat(controller.get()).isSameInstanceAs(activity);
      assertThat(activity.movedToDisplayId).isEqualTo(Display.DEFAULT_DISPLAY);
      assertThat(activity.getWindowManager().getDefaultDisplay().getDisplayId())
          .isEqualTo(Display.DEFAULT_DISPLAY);
      assertThat(activity.lastConfiguration.screenWidthDp)
          .isEqualTo(
              ApplicationProvider.getApplicationContext()
                  .getResources()
                  .getConfiguration()
                  .screenWidthDp);
      assertThat(activity.getWindow().getDecorView().getWidth()).isEqualTo(defaultDisplaySize.x);
    }
  }

  @Test
  @Config(minSdk = O)
  public void changeDisplay_whenActivityStopped_appliesLatestConfigurationOnRestart() {
    int displayId = ShadowDisplayManager.addDisplay("w960dp-h540dp-land-xhdpi");
    try (ActivityController<Activity> controller =
        buildActivityOnDisplay(Activity.class, displayId).setup()) {
      controller.pause().stop();
      Activity original = controller.get();

      ShadowDisplayManager.changeDisplay(displayId, "w1280dp-h720dp-land-xhdpi");
      assertThat(controller.get()).isSameInstanceAs(original);

      controller.restart();
      assertThat(controller.get()).isNotSameInstanceAs(original);
      assertThat(controller.get().getResources().getConfiguration().screenWidthDp).isEqualTo(1280);
    }
  }

  @Test
  @Config(minSdk = O)
  public void changeDisplay_whenStoppedAndReverted_doesNotRecreate() {
    int displayId = ShadowDisplayManager.addDisplay("w960dp-h540dp-land-xhdpi");
    try (ActivityController<Activity> controller =
        buildActivityOnDisplay(Activity.class, displayId).setup()) {
      controller.pause().stop();
      Activity original = controller.get();

      ShadowDisplayManager.changeDisplay(displayId, "w1280dp-h720dp-land-xhdpi");
      ShadowDisplayManager.changeDisplay(displayId, "w960dp-h540dp-land-xhdpi");
      controller.restart();

      assertThat(controller.get()).isSameInstanceAs(original);
      assertThat(controller.get().getResources().getConfiguration().screenWidthDp).isEqualTo(960);
    }
  }

  @Test
  @Config(minSdk = P)
  public void releaseVirtualDisplay_thatIsNotPublic_destroysTheActivitiesOnIt() {
    VirtualDisplay virtualDisplay =
        instance.createVirtualDisplay(
            "Private", 800, 600, DisplayMetrics.DENSITY_MEDIUM, null, /* flags= */ 0);

    try (ActivityController<Activity> controller =
        buildActivityOnDisplay(Activity.class, virtualDisplay.getDisplay().getDisplayId())
            .setup()) {
      virtualDisplay.release();
      shadowMainLooper().idle();

      assertThat(controller.get().isDestroyed()).isTrue();
    }
  }

  @Test
  @Config(minSdk = S)
  public void changeDisplay_withAWindowContextOnIt_updatesItsConfiguration() {
    Display display =
        instance.getDisplay(ShadowDisplayManager.addDisplay("w960dp-h540dp-land-xhdpi"));
    Context windowContext =
        ApplicationProvider.getApplicationContext()
            .createWindowContext(display, TYPE_APPLICATION_OVERLAY, null);

    ShadowDisplayManager.changeDisplay(display.getDisplayId(), "w1280dp-h720dp-land-xhdpi");

    assertThat(windowContext.getResources().getConfiguration().screenWidthDp).isEqualTo(1280);
  }

  @Test
  public void addDisplay_external_isAPresentationDisplay() {
    int displayId = ShadowDisplayManager.addDisplay("w1920dp-h1080dp-land", Display.TYPE_EXTERNAL);

    Display display = instance.getDisplay(displayId);
    assertThat(display.getType()).isEqualTo(Display.TYPE_EXTERNAL);
    assertThat(display.getFlags()).isEqualTo(Display.FLAG_PRESENTATION);
    assertThat(presentationDisplayIds()).containsExactly(displayId);
  }

  @Test
  public void changeDisplay_keepsWhatTheQualifiersDoNotDescribe() {
    int namedDisplayId = ShadowDisplayManager.addDisplay("w1920dp-h1080dp-land", "HDMI Screen");
    int externalDisplayId =
        ShadowDisplayManager.addDisplay("w1920dp-h1080dp-land", Display.TYPE_EXTERNAL);

    ShadowDisplayManager.changeDisplay(namedDisplayId, "w2560dp-h1440dp-land");
    ShadowDisplayManager.changeDisplay(externalDisplayId, "w2560dp-h1440dp-land");

    assertThat(instance.getDisplay(namedDisplayId).getName()).isEqualTo("HDMI Screen");
    Display externalDisplay = instance.getDisplay(externalDisplayId);
    assertThat(externalDisplay.getType()).isEqualTo(Display.TYPE_EXTERNAL);
    assertThat(externalDisplay.getFlags()).isEqualTo(Display.FLAG_PRESENTATION);
    assertThat(presentationDisplayIds()).containsExactly(externalDisplayId);
  }

  @Test
  @Config(minSdk = P)
  public void createVirtualDisplay_withThePresentationFlag_isAPresentationDisplay() {
    VirtualDisplay virtualDisplay =
        instance.createVirtualDisplay(
            "Presentation",
            800,
            600,
            DisplayMetrics.DENSITY_MEDIUM,
            null,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION);

    Display display = virtualDisplay.getDisplay();
    assertThat(display.getFlags()).isEqualTo(Display.FLAG_PRESENTATION);
    assertThat(presentationDisplayIds()).containsExactly(display.getDisplayId());
  }

  @Test
  @Config(minSdk = P)
  public void createVirtualDisplay_thatIsNotPublic_isPrivate() {
    VirtualDisplay virtualDisplay =
        instance.createVirtualDisplay(
            "Private", 800, 600, DisplayMetrics.DENSITY_MEDIUM, null, /* flags= */ 0);

    assertThat(virtualDisplay.getDisplay().getFlags()).isEqualTo(Display.FLAG_PRIVATE);
    assertThat(presentationDisplayIds()).isEmpty();
  }

  @Test
  @Config(minSdk = S)
  public void createVirtualDisplay_thatIsTrusted_isTrusted() {
    VirtualDisplay virtualDisplay =
        instance.createVirtualDisplay(
            "Trusted",
            800,
            600,
            DisplayMetrics.DENSITY_MEDIUM,
            null,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED);

    assertThat(virtualDisplay.getDisplay().getFlags()).isEqualTo(Display.FLAG_TRUSTED);
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE)
  public void createVirtualDisplay_thatIsTrustedWithItsOwnFocus_hasItsOwnFocus() {
    VirtualDisplay virtualDisplay =
        instance.createVirtualDisplay(
            "Own focus",
            800,
            600,
            DisplayMetrics.DENSITY_MEDIUM,
            null,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_FOCUS
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_STEAL_TOP_FOCUS_DISABLED);

    assertThat(virtualDisplay.getDisplay().getFlags())
        .isEqualTo(
            Display.FLAG_TRUSTED | Display.FLAG_OWN_FOCUS | Display.FLAG_STEAL_TOP_FOCUS_DISABLED);
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE)
  public void createVirtualDisplay_thatIsUntrustedWithItsOwnFocus_doesNotHaveItsOwnFocus() {
    VirtualDisplay virtualDisplay =
        instance.createVirtualDisplay(
            "Untrusted own focus",
            800,
            600,
            DisplayMetrics.DENSITY_MEDIUM,
            null,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_FOCUS
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_STEAL_TOP_FOCUS_DISABLED);

    assertThat(virtualDisplay.getDisplay().getFlags()).isEqualTo(0);
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE)
  public void createVirtualDisplay_thatDisablesStealingTopFocusWithoutItsOwnFocus_canStealIt() {
    VirtualDisplay virtualDisplay =
        instance.createVirtualDisplay(
            "Steal top focus disabled",
            800,
            600,
            DisplayMetrics.DENSITY_MEDIUM,
            null,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_STEAL_TOP_FOCUS_DISABLED);

    assertThat(virtualDisplay.getDisplay().getFlags()).isEqualTo(Display.FLAG_TRUSTED);
  }

  @Test
  @Config(minSdk = O)
  public void presentation_onAPrivateVirtualDisplay_showsAsAPrivatePresentation() {
    Surface surface = new Surface();
    VirtualDisplay virtualDisplay =
        instance.createVirtualDisplay(
            "Private", 800, 600, DisplayMetrics.DENSITY_MEDIUM, surface, /* flags= */ 0);
    // As Flutter shows a platform view, which failed in
    // https://github.com/robolectric/robolectric/issues/7663.
    Presentation presentation =
        new Presentation(ApplicationProvider.getApplicationContext(), virtualDisplay.getDisplay());
    presentation
        .getWindow()
        .setFlags(
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
    presentation.getWindow().setType(WindowManager.LayoutParams.TYPE_PRIVATE_PRESENTATION);

    presentation.show();
    assertThat(presentation.isShowing()).isTrue();

    presentation.dismiss();
    assertThat(presentation.isShowing()).isFalse();
    surface.release();
  }

  @Test
  @Config(minSdk = R)
  public void presentation_onAPrivateVirtualDisplay_isAPrivatePresentationByDefault() {
    VirtualDisplay virtualDisplay =
        instance.createVirtualDisplay(
            "Private", 800, 600, DisplayMetrics.DENSITY_MEDIUM, null, /* flags= */ 0);

    Presentation presentation =
        new Presentation(ApplicationProvider.getApplicationContext(), virtualDisplay.getDisplay());

    assertThat(presentation.getWindow().getAttributes().type)
        .isEqualTo(WindowManager.LayoutParams.TYPE_PRIVATE_PRESENTATION);
  }

  @Test
  @Config(minSdk = R)
  public void presentation_onAPublicVirtualDisplay_isNotAPrivatePresentationByDefault() {
    VirtualDisplay virtualDisplay =
        instance.createVirtualDisplay(
            "Public",
            800,
            600,
            DisplayMetrics.DENSITY_MEDIUM,
            null,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION);

    Presentation presentation =
        new Presentation(ApplicationProvider.getApplicationContext(), virtualDisplay.getDisplay());

    assertThat(presentation.getWindow().getAttributes().type)
        .isEqualTo(WindowManager.LayoutParams.TYPE_PRESENTATION);
  }

  @Test
  public void addDisplay_shouldNotifyListeners() {
    List<String> events = new ArrayList<>();
    instance.registerDisplayListener(new MyDisplayListener(events), null);
    int displayId = ShadowDisplayManager.addDisplay("w100dp-h200dp");
    assertThat(events).containsExactly("Added " + displayId);
  }

  @Test
  public void changeDisplay_shouldUpdateSmallestAndLargestNominalWidthAndHeight() {
    Point smallest = new Point();
    Point largest = new Point();

    ShadowDisplay.getDefaultDisplay().getCurrentSizeRange(smallest, largest);
    assertThat(smallest).isEqualTo(new Point(320, 320));
    assertThat(largest).isEqualTo(new Point(470, 470));

    Display display = ShadowDisplay.getDefaultDisplay();
    ShadowDisplay shadowDisplay = Shadow.extract(display);
    shadowDisplay.setWidth(display.getWidth() - 10);
    shadowDisplay.setHeight(display.getHeight() - 10);

    ShadowDisplay.getDefaultDisplay().getCurrentSizeRange(smallest, largest);
    assertThat(smallest).isEqualTo(new Point(310, 310));
    assertThat(largest).isEqualTo(new Point(460, 460));
  }

  @Test
  public void withQualifiers_changeDisplay_shouldUpdateSmallestAndLargestNominalWidthAndHeight() {
    Point smallest = new Point();
    Point largest = new Point();

    Display display = ShadowDisplay.getDefaultDisplay();
    display.getCurrentSizeRange(smallest, largest);
    assertThat(smallest).isEqualTo(new Point(320, 320));
    assertThat(largest).isEqualTo(new Point(470, 470));

    ShadowDisplayManager.changeDisplay(display.getDisplayId(), "w310dp-h460dp");

    display.getCurrentSizeRange(smallest, largest);
    assertThat(smallest).isEqualTo(new Point(310, 310));
    assertThat(largest).isEqualTo(new Point(460, 460));
  }

  @Test
  public void changeAndRemoveDisplay_shouldNotifyListeners() {
    List<String> events = new ArrayList<>();
    instance.registerDisplayListener(new MyDisplayListener(events), null);
    int displayId = ShadowDisplayManager.addDisplay("w100dp-h200dp");

    ShadowDisplayManager.changeDisplay(displayId, "w300dp-h400dp");

    Display display = getGlobal().getRealDisplay(displayId);
    assertThat(display.getWidth()).isEqualTo(300);
    assertThat(display.getHeight()).isEqualTo(400);
    assertThat(display.getOrientation()).isEqualTo(Surface.ROTATION_0);

    ShadowDisplayManager.removeDisplay(displayId);

    assertThat(events)
        .containsExactly("Added " + displayId, "Changed " + displayId, "Removed " + displayId);
  }

  @Test
  public void changeDisplay_shouldAllowPartialChanges() {
    List<String> events = new ArrayList<>();
    instance.registerDisplayListener(new MyDisplayListener(events), null);
    int displayId = ShadowDisplayManager.addDisplay("w100dp-h200dp");

    ShadowDisplayManager.changeDisplay(displayId, "+h201dp-land");

    Display display = getGlobal().getRealDisplay(displayId);
    assertThat(display.getWidth()).isEqualTo(201);
    assertThat(display.getHeight()).isEqualTo(100);
    assertThat(display.getOrientation()).isEqualTo(Surface.ROTATION_90);

    assertThat(events).containsExactly("Added " + displayId, "Changed " + displayId);
  }

  @Test
  @Config(minSdk = Config.OLDEST_SDK)
  public void modeBuilder_setsModeParameters() {
    int modeId = 5;
    int width = 500;
    int height = 1000;
    float refreshRate = 60.f;
    Display.Mode mode =
        ShadowDisplayManager.ModeBuilder.modeBuilder(modeId)
            .setWidth(width)
            .setHeight(height)
            .setRefreshRate(refreshRate)
            .build();
    assertThat(mode.getPhysicalWidth()).isEqualTo(width);
    assertThat(mode.getPhysicalHeight()).isEqualTo(height);
    assertThat(mode.getModeId()).isEqualTo(modeId);
    assertThat(mode.getRefreshRate()).isEqualTo(refreshRate);
  }

  @Test
  @Config(minSdk = Config.OLDEST_SDK)
  public void setSupportedModes_addsOneDisplayMode() {
    List<String> events = new ArrayList<>();
    instance.registerDisplayListener(new MyDisplayListener(events), /* handler= */ null);
    int displayId = ShadowDisplayManager.addDisplay(/* qualifiersStr= */ "w100dp-h200dp");

    Display.Mode mode =
        ShadowDisplayManager.ModeBuilder.modeBuilder(0)
            .setWidth(500)
            .setHeight(500)
            .setRefreshRate(60)
            .build();
    ShadowDisplayManager.setSupportedModes(displayId, mode);

    Display.Mode[] modes = getGlobal().getRealDisplay(displayId).getSupportedModes();
    assertThat(modes).hasLength(1);
    assertThat(modes).asList().containsExactly(mode);

    assertThat(events).containsExactly("Added " + displayId, "Changed " + displayId);
  }

  @Test
  @Config(minSdk = Config.OLDEST_SDK)
  public void setSupportedModes_addsMultipleDisplayModes() {
    List<String> events = new ArrayList<>();
    instance.registerDisplayListener(new MyDisplayListener(events), /* handler= */ null);
    int displayId = ShadowDisplayManager.addDisplay(/* qualifiersStr= */ "w100dp-h200dp");

    Display.Mode[] modesToSet =
        new Display.Mode[] {
          ShadowDisplayManager.ModeBuilder.modeBuilder(0)
              .setWidth(500)
              .setHeight(500)
              .setRefreshRate(60)
              .build(),
          ShadowDisplayManager.ModeBuilder.modeBuilder(0)
              .setWidth(1000)
              .setHeight(1500)
              .setRefreshRate(120)
              .build()
        };
    ShadowDisplayManager.setSupportedModes(displayId, modesToSet);

    Display.Mode[] modes = getGlobal().getRealDisplay(displayId).getSupportedModes();
    assertThat(modes).hasLength(modesToSet.length);
    assertThat(modes).asList().containsExactlyElementsIn(modesToSet);

    assertThat(events).containsExactly("Added " + displayId, "Changed " + displayId);
  }

  @Test
  public void getSupportedModes_defaultDisplay_hasItsMode() {
    Display display = getGlobal().getRealDisplay(Display.DEFAULT_DISPLAY);

    assertThat(display.getSupportedModes()).asList().containsExactly(display.getMode());
    assertThat(display.getMode().getRefreshRate()).isEqualTo(60f);
  }

  @Test
  public void getSupportedModes_addedDisplay_hasItsMode() {
    int displayId = ShadowDisplayManager.addDisplay(/* qualifiersStr= */ "w100dp-h200dp");
    Display display = getGlobal().getRealDisplay(displayId);

    assertThat(display.getSupportedModes()).asList().containsExactly(display.getMode());
  }

  @Test
  public void getSupportedModes_afterChangeDisplay_hasTheNewSize() {
    int displayId = ShadowDisplayManager.addDisplay(/* qualifiersStr= */ "w100dp-h200dp");

    ShadowDisplayManager.changeDisplay(displayId, "w300dp-h400dp");

    Display display = getGlobal().getRealDisplay(displayId);
    Point size = new Point();
    display.getRealSize(size);
    Display.Mode[] modes = display.getSupportedModes();
    assertThat(modes).hasLength(1);
    assertThat(modes[0].getPhysicalWidth()).isEqualTo(size.x);
    assertThat(modes[0].getPhysicalHeight()).isEqualTo(size.y);
  }

  @Test
  @Config(minSdk = P)
  public void getSaturationLevel_defaultValue_shouldReturnOne() {
    assertThat(shadowOf(instance).getSaturationLevel()).isEqualTo(1.0f);
  }

  @Test
  @Config(minSdk = P)
  public void getSaturationLevel_setToZero_shouldReturnZero() {
    instance.setSaturationLevel(0.0f);
    assertThat(shadowOf(instance).getSaturationLevel()).isEqualTo(0.0f);
  }

  @Test
  @Config(minSdk = P)
  public void getSaturationLevel_setToHalf_shouldReturnHalf() {
    instance.setSaturationLevel(0.5f);
    assertThat(shadowOf(instance).getSaturationLevel()).isEqualTo(0.5f);
  }

  @Test
  @Config(minSdk = P)
  public void getSaturationLevel_setToOne_shouldReturnOne() {
    instance.setSaturationLevel(0.0f);
    instance.setSaturationLevel(1.0f);
    assertThat(shadowOf(instance).getSaturationLevel()).isEqualTo(1.0f);
  }

  @Test
  @Config(minSdk = P)
  public void getSaturationLevel_setToZeroViaShadow_shouldReturnZero() {
    shadowOf(instance).setSaturationLevel(0.0f);
    assertThat(shadowOf(instance).getSaturationLevel()).isEqualTo(0.0f);
  }

  @Test
  @Config(minSdk = P)
  public void getSaturationLevel_setToHalfViaShadow_shouldReturnHalf() {
    shadowOf(instance).setSaturationLevel(0.5f);
    assertThat(shadowOf(instance).getSaturationLevel()).isEqualTo(0.5f);
  }

  @Test
  @Config(minSdk = P)
  public void getSaturationLevel_setToOneViaShadow_shouldReturnOne() {
    shadowOf(instance).setSaturationLevel(0.0f);
    shadowOf(instance).setSaturationLevel(1.0f);
    assertThat(shadowOf(instance).getSaturationLevel()).isEqualTo(1.0f);
  }

  @Test
  @Config(minSdk = P)
  public void setSaturationLevel_setToValueGreaterThanOne_shouldThrow() {
    try {
      instance.setSaturationLevel(1.1f);
      fail("Expected IllegalArgumentException thrown");
    } catch (IllegalArgumentException expected) {
    }
  }

  @Test
  @Config(minSdk = P)
  public void setSaturationLevel_setToNegativeValue_shouldThrow() {
    try {
      instance.setSaturationLevel(-0.1f);
      fail("Expected IllegalArgumentException thrown");
    } catch (IllegalArgumentException expected) {
    }
  }

  @Test
  @Config(minSdk = P)
  public void setSaturationLevel_setToValueGreaterThanOneViaShadow_shouldThrow() {
    try {
      shadowOf(instance).setSaturationLevel(1.1f);
      fail("Expected IllegalArgumentException thrown");
    } catch (IllegalArgumentException expected) {
    }
  }

  @Test
  @Config(minSdk = P)
  public void setSaturationLevel_setToNegativeValueViaShadow_shouldThrow() {
    try {
      shadowOf(instance).setSaturationLevel(-0.1f);
      fail("Expected IllegalArgumentException thrown");
    } catch (IllegalArgumentException expected) {
    }
  }

  @Test
  @Config(minSdk = P)
  public void getDefaultBrightnessConfiguration_notSetViaShadow_shouldReturnNull() {
    assertThat(instance.getDefaultBrightnessConfiguration()).isNull();
  }

  @Test
  @Config(minSdk = P)
  public void getDefaultBrightnessConfiguration_setViaShadow_shouldReturnValueSet() {
    BrightnessConfiguration config =
        new BrightnessConfiguration.Builder(
                /* lux= */ new float[] {0.0f, 5000.0f}, /* nits= */ new float[] {2.0f, 400.0f})
            .build();
    ShadowDisplayManager.setDefaultBrightnessConfiguration(config);
    assertThat(instance.getDefaultBrightnessConfiguration()).isEqualTo(config);
  }

  @Test
  @Config(minSdk = P)
  public void getBrightnessConfiguration_unset_shouldReturnDefault() {
    BrightnessConfiguration config =
        new BrightnessConfiguration.Builder(
                /* lux= */ new float[] {0.0f, 5000.0f}, /* nits= */ new float[] {2.0f, 400.0f})
            .build();
    ShadowDisplayManager.setDefaultBrightnessConfiguration(config);
    assertThat(instance.getBrightnessConfiguration()).isEqualTo(config);
  }

  @Test
  @Config(minSdk = P)
  public void getBrightnessConfiguration_setToNull_shouldReturnDefault() {
    BrightnessConfiguration config =
        new BrightnessConfiguration.Builder(
                /* lux= */ new float[] {0.0f, 5000.0f}, /* nits= */ new float[] {2.0f, 400.0f})
            .build();
    ShadowDisplayManager.setDefaultBrightnessConfiguration(config);
    instance.setBrightnessConfiguration(null);
    assertThat(instance.getBrightnessConfiguration()).isEqualTo(config);
  }

  @Test
  @Config(minSdk = P)
  public void getBrightnessConfiguration_setToValue_shouldReturnValue() {
    BrightnessConfiguration defaultConfig =
        new BrightnessConfiguration.Builder(
                /* lux= */ new float[] {0.0f, 5000.0f}, /* nits= */ new float[] {2.0f, 400.0f})
            .build();
    BrightnessConfiguration setConfig =
        new BrightnessConfiguration.Builder(
                /* lux= */ new float[] {0.0f, 2500.0f, 6000.0f},
                /* nits= */ new float[] {10.0f, 300.0f, 450.0f})
            .build();
    ShadowDisplayManager.setDefaultBrightnessConfiguration(defaultConfig);
    instance.setBrightnessConfiguration(setConfig);
    assertThat(instance.getBrightnessConfiguration()).isEqualTo(setConfig);
  }

  @Test
  @Config(minSdk = P)
  public void getBrightnessEvent_unset_shouldReturnEmpty() {
    assertThat(instance.getBrightnessEvents()).isEmpty();
  }

  @Test
  @Config(minSdk = Q)
  public void getBrightnessEvent_setToValue_shouldReturnValue() {
    List<BrightnessChangeEvent> events = new ArrayList<>();
    events.add(
        new BrightnessChangeEventBuilder()
            .setBrightness(230)
            .setTimeStamp(999123L)
            .setPackageName("somepackage.com")
            .setUserId(0)
            .setLuxValues(new float[] {1.0f, 2.0f, 3.0f, 4.0f})
            .setLuxTimestamps(new long[] {1000L, 2000L, 3000L, 4000L})
            .setBatteryLevel(0.8f)
            .setPowerBrightnessFactor(1.0f)
            .setNightMode(false)
            .setColorTemperature(0)
            .setLastBrightness(100)
            .setIsDefaultBrightnessConfig(true)
            .setUserBrightnessPoint(false)
            .setColorValues(new long[] {35L, 45L, 25L, 10L}, 10000L)
            .build());
    events.add(
        new BrightnessChangeEventBuilder()
            .setBrightness(1000)
            .setTimeStamp(1000123L)
            .setPackageName("anotherpackage.com")
            .setUserId(0)
            .setLuxValues(new float[] {1.0f, 2.0f, 3.0f, 4.0f})
            .setLuxTimestamps(new long[] {1000L, 2000L, 3000L, 4000L})
            .setBatteryLevel(0.8f)
            .setPowerBrightnessFactor(1.0f)
            .setNightMode(false)
            .setColorTemperature(0)
            .setLastBrightness(300)
            .setIsDefaultBrightnessConfig(true)
            .setUserBrightnessPoint(true)
            .setColorValues(new long[] {35L, 45L, 25L, 10L}, 10000L)
            .build());

    ShadowDisplayManager.setBrightnessEvents(events);
    assertThat(instance.getBrightnessEvents()).containsExactlyElementsIn(events);
  }

  @Test
  public void setNaturallyPortrait_setPortrait_isRotatedWhenLandscape() {
    ShadowDisplayManager.setNaturallyPortrait(Display.DEFAULT_DISPLAY, true);

    ShadowDisplayManager.changeDisplay(Display.DEFAULT_DISPLAY, "land");

    assertThat(ShadowDisplay.getDefaultDisplay().getRotation()).isEqualTo(Surface.ROTATION_90);
  }

  @Test
  public void setNaturallyPortrait_setPortraitWhenLandscape_isRotated() {
    ShadowDisplayManager.changeDisplay(Display.DEFAULT_DISPLAY, "land");

    ShadowDisplayManager.setNaturallyPortrait(Display.DEFAULT_DISPLAY, true);

    assertThat(ShadowDisplay.getDefaultDisplay().getRotation()).isEqualTo(Surface.ROTATION_90);
  }

  @Test
  public void setNaturallyPortrait_setLandscape_isNotRotatedWhenLandscape() {
    ShadowDisplayManager.setNaturallyPortrait(Display.DEFAULT_DISPLAY, false);

    ShadowDisplayManager.changeDisplay(Display.DEFAULT_DISPLAY, "land");

    assertThat(ShadowDisplay.getDefaultDisplay().getRotation()).isEqualTo(Surface.ROTATION_0);
  }

  @Test
  public void setNaturallyPortrait_setLandscape_isRotatedWhenPortrait() {
    ShadowDisplayManager.setNaturallyPortrait(Display.DEFAULT_DISPLAY, false);

    ShadowDisplayManager.changeDisplay(Display.DEFAULT_DISPLAY, "port");

    assertThat(ShadowDisplay.getDefaultDisplay().getRotation()).isEqualTo(Surface.ROTATION_90);
  }

  @Test
  public void setNaturallyPortrait_setLandscapeWhenLandscape_isNotRotated() {
    ShadowDisplayManager.changeDisplay(Display.DEFAULT_DISPLAY, "land");

    ShadowDisplayManager.setNaturallyPortrait(Display.DEFAULT_DISPLAY, false);

    assertThat(ShadowDisplay.getDefaultDisplay().getRotation()).isEqualTo(Surface.ROTATION_0);
  }

  @Test
  @Config(minSdk = O)
  public void displayManager_activityContextEnabled_differentInstancesRetrieveDisplays() {
    setSystemPropertyRule.set("robolectric.createActivityContexts", "true");

    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      DisplayManager applicationDisplayManager =
          ApplicationProvider.getApplicationContext().getSystemService(DisplayManager.class);
      Activity activity = controller.get();
      DisplayManager activityDisplayManager = activity.getSystemService(DisplayManager.class);

      assertThat(applicationDisplayManager).isNotSameInstanceAs(activityDisplayManager);

      Display[] applicationDisplays =
          Objects.requireNonNull(applicationDisplayManager).getDisplays();
      Display[] activityDisplays = Objects.requireNonNull(activityDisplayManager).getDisplays();

      assertThat(activityDisplays.length).isEqualTo(applicationDisplays.length);

      for (int i = 0; i < applicationDisplays.length; i++) {
        Display appDisplay = applicationDisplays[i];
        Display actDisplay = activityDisplays[i];

        assertThat(actDisplay.getDisplayId()).isEqualTo(appDisplay.getDisplayId());
        assertThat(actDisplay.getWidth()).isEqualTo(appDisplay.getWidth());
        assertThat(actDisplay.getHeight()).isEqualTo(appDisplay.getHeight());
      }
    }
  }

  // because we don't want DisplayManagerGlobal resolved as part of the test class.
  static class HideFromJB {
    public static DisplayManagerGlobal getGlobal() {
      return DisplayManagerGlobal.getInstance();
    }
  }

  private static class MyDisplayListener implements DisplayManager.DisplayListener {
    private final List<String> events;

    MyDisplayListener(List<String> events) {
      this.events = events;
    }

    @Override
    public void onDisplayAdded(int displayId) {
      events.add("Added " + displayId);
    }

    @Override
    public void onDisplayRemoved(int displayId) {
      events.add("Removed " + displayId);
    }

    @Override
    public void onDisplayChanged(int displayId) {
      events.add("Changed " + displayId);
    }
  }

  private List<Integer> presentationDisplayIds() {
    List<Integer> displayIds = new ArrayList<>();
    for (Display display : instance.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
      displayIds.add(display.getDisplayId());
    }
    return displayIds;
  }

  private static <T extends Activity> ActivityController<T> buildActivityOnDisplay(
      Class<T> activityClass, int displayId) {
    return Robolectric.buildActivity(
        activityClass, null, ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle());
  }

  private static void handleSizeChanges(Class<? extends Activity> activityClass) {
    Context context = ApplicationProvider.getApplicationContext();
    ActivityInfo activityInfo = new ActivityInfo();
    activityInfo.name = activityClass.getName();
    activityInfo.packageName = context.getPackageName();
    activityInfo.configChanges =
        ActivityInfo.CONFIG_SCREEN_SIZE
            | ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE
            | ActivityInfo.CONFIG_SCREEN_LAYOUT
            | ActivityInfo.CONFIG_ORIENTATION
            | ActivityInfo.CONFIG_DENSITY
            | ActivityInfo.CONFIG_TOUCHSCREEN;
    shadowOf(context.getPackageManager()).addOrUpdateActivity(activityInfo);
  }

  /** Records the configuration and the display it was last told about. */
  public static class ConfigurationRecordingActivity extends Activity {
    Configuration lastConfiguration;
    Integer movedToDisplayId;

    @Override
    public void onMovedToDisplay(int displayId, Configuration config) {
      super.onMovedToDisplay(displayId, config);
      movedToDisplayId = displayId;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
      super.onConfigurationChanged(newConfig);
      lastConfiguration = newConfig;
    }
  }
}
