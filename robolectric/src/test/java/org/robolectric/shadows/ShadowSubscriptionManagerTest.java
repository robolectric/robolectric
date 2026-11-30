package org.robolectric.shadows;

import static android.content.Context.TELEPHONY_SUBSCRIPTION_SERVICE;
import static android.os.Build.VERSION_CODES.CINNAMON_BUN;
import static android.os.Build.VERSION_CODES.N;
import static android.os.Build.VERSION_CODES.O;
import static android.os.Build.VERSION_CODES.O_MR1;
import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.R;
import static android.os.Build.VERSION_CODES.S_V2;
import static android.os.Build.VERSION_CODES.TIRAMISU;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static android.telephony.SubscriptionManager.INVALID_SIM_SLOT_INDEX;
import static androidx.test.core.app.ApplicationProvider.getApplicationContext;
import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Build.VERSION;
import android.os.DeadObjectException;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.android.internal.telephony.PhoneConstants;
import java.util.List;
import java.util.UUID;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.junit.rules.SetSystemPropertyRule;
import org.robolectric.shadows.ShadowSubscriptionManager.SubscriptionInfoBuilder;
import org.robolectric.util.reflector.ForType;

/** Test for {@link ShadowSubscriptionManager}. */
@RunWith(AndroidJUnit4.class)
@Config(minSdk = N)
public class ShadowSubscriptionManagerTest {
  @Rule public SetSystemPropertyRule setSystemPropertyRule = new SetSystemPropertyRule();

  private static final int SUBSCRIPTION_ID = 1;
  private static final int CARRIER_ID = 1989;

  private SubscriptionManager subscriptionManager;

  private final ShadowApplication shadowApplication =
      shadowOf((Application) getApplicationContext());

  @Before
  public void setUp() throws Exception {
    subscriptionManager =
        (SubscriptionManager)
            getApplicationContext().getSystemService(TELEPHONY_SUBSCRIPTION_SERVICE);
  }

  @Config(minSdk = R)
  @Test
  public void shouldGiveActiveDataSubscriptionId() {
    int testId = 42;
    ShadowSubscriptionManager.setActiveDataSubscriptionId(testId);
    assertThat(SubscriptionManager.getActiveDataSubscriptionId()).isEqualTo(testId);
  }

  @Test
  public void setDefaultSubscriptionId_updatesSub_broadcastsDefaultSubChanged() {
    ShadowSubscriptionManager.setDefaultSubscriptionId(SUBSCRIPTION_ID);

    assertThat(SubscriptionManager.getDefaultSubscriptionId()).isEqualTo(SUBSCRIPTION_ID);
    List<Intent> intents = shadowApplication.getBroadcastIntents();
    assertThat(intents).hasSize(1);
    assertSubscriptionBroadcastReceived(
        intents.get(0),
        SubscriptionManager.ACTION_DEFAULT_SUBSCRIPTION_CHANGED,
        /* expectedSubscriptionId= */ SUBSCRIPTION_ID,
        /* expectSubscriptionManagerExtra= */ VERSION.SDK_INT >= O);
  }

  @Test
  public void setDefaultDataSubscriptionId_updatesSub_broadcastsDefaultDataSubChanged() {
    ShadowSubscriptionManager.setDefaultDataSubscriptionId(SUBSCRIPTION_ID);

    assertThat(SubscriptionManager.getDefaultDataSubscriptionId()).isEqualTo(SUBSCRIPTION_ID);
    List<Intent> intents = shadowApplication.getBroadcastIntents();
    assertThat(intents).hasSize(1);
    assertSubscriptionBroadcastReceived(
        intents.get(0),
        TelephonyManager.ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED,
        /* expectedSubscriptionId= */ SUBSCRIPTION_ID,
        /* expectSubscriptionManagerExtra= */ VERSION.SDK_INT >= Q);
  }

  @Test
  public void setDefaultSmsSubscriptionId_updatesSub_broadcastsDefaultSmsSubChanged() {
    ShadowSubscriptionManager.setDefaultSmsSubscriptionId(SUBSCRIPTION_ID);

    assertThat(SubscriptionManager.getDefaultSmsSubscriptionId()).isEqualTo(SUBSCRIPTION_ID);
    List<Intent> intents = shadowApplication.getBroadcastIntents();
    assertThat(intents).hasSize(1);
    assertSubscriptionBroadcastReceived(
        intents.get(0),
        SubscriptionManager.ACTION_DEFAULT_SMS_SUBSCRIPTION_CHANGED,
        /* expectedSubscriptionId= */ SUBSCRIPTION_ID,
        /* expectSubscriptionManagerExtra= */ VERSION.SDK_INT >= O);
  }

  @Test
  public void setDefaultVoiceSubscriptionId_broadcastsDefaultVoiceSubChanged() {
    ShadowSubscriptionManager.setDefaultVoiceSubscriptionId(SUBSCRIPTION_ID);

    assertThat(SubscriptionManager.getDefaultVoiceSubscriptionId()).isEqualTo(SUBSCRIPTION_ID);
    List<Intent> intents = shadowApplication.getBroadcastIntents();
    assertThat(intents).hasSize(1);
    assertSubscriptionBroadcastReceived(
        intents.get(0),
        TelephonyManager.ACTION_DEFAULT_VOICE_SUBSCRIPTION_CHANGED,
        /* expectedSubscriptionId= */ SUBSCRIPTION_ID,
        /* expectSubscriptionManagerExtra= */ VERSION.SDK_INT >= Q);
  }

  /**
   * Asserts that the provided intent has the expected subscription broadcast action and includes
   * the given subscription ID.
   *
   * @param expectSubscriptionManagerExtra whether to check for the canonical {@link
   *     SubscriptionManager#EXTRA_SUBSCRIPTION_INDEX} in addition to the legacy extra {@link
   *     PhoneConstants#SUBSCRIPTION_KEY}.
   */
  private void assertSubscriptionBroadcastReceived(
      Intent actualIntent,
      String expectedAction,
      int expectedSubscriptionId,
      boolean expectSubscriptionManagerExtra) {
    assertThat(actualIntent.getAction()).isEqualTo(expectedAction);
    assertThat(actualIntent.hasExtra(PhoneConstants.SUBSCRIPTION_KEY)).isTrue();
    assertThat(
            actualIntent.getIntExtra(
                PhoneConstants.SUBSCRIPTION_KEY, SubscriptionManager.INVALID_SUBSCRIPTION_ID))
        .isEqualTo(expectedSubscriptionId);
    if (expectSubscriptionManagerExtra) {
      assertThat(actualIntent.hasExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX)).isTrue();
      assertThat(
              actualIntent.getIntExtra(
                  SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
                  SubscriptionManager.INVALID_SUBSCRIPTION_ID))
          .isEqualTo(expectedSubscriptionId);
    } else {
      assertThat(actualIntent.hasExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX)).isFalse();
    }
  }

  @Test
  public void addOnSubscriptionsChangedListener_shouldCallbackImmediately() {
    DummySubscriptionsChangedListener listener = new DummySubscriptionsChangedListener();
    shadowOf(subscriptionManager).addOnSubscriptionsChangedListener(listener);

    assertThat(listener.subscriptionChangedCount).isEqualTo(1);
  }

  @Test
  public void addOnSubscriptionsChangedListener_shouldAddListener() {
    DummySubscriptionsChangedListener listener = new DummySubscriptionsChangedListener();
    shadowOf(subscriptionManager).addOnSubscriptionsChangedListener(listener);

    shadowOf(subscriptionManager)
        .setActiveSubscriptionInfos(
            SubscriptionInfoBuilder.newBuilder().setId(123).buildSubscriptionInfo());

    assertThat(listener.subscriptionChangedCount).isEqualTo(2);
  }

  @Test
  public void
      addOnSubscriptionsChangedListener_whenHasExecutorParameter_shouldCallbackImmediately() {
    DummySubscriptionsChangedListener listener = new DummySubscriptionsChangedListener();
    shadowOf(subscriptionManager)
        .addOnSubscriptionsChangedListener(new Handler(Looper.getMainLooper())::post, listener);

    ShadowLooper.idleMainLooper();

    assertThat(listener.subscriptionChangedCount).isEqualTo(1);
  }

  @Test
  public void addOnSubscriptionsChangedListener_whenHasExecutorParameter_shouldAddListener() {
    DummySubscriptionsChangedListener listener = new DummySubscriptionsChangedListener();
    shadowOf(subscriptionManager)
        .addOnSubscriptionsChangedListener(new Handler(Looper.getMainLooper())::post, listener);

    shadowOf(subscriptionManager)
        .setActiveSubscriptionInfos(
            SubscriptionInfoBuilder.newBuilder().setId(123).buildSubscriptionInfo());

    ShadowLooper.idleMainLooper();

    assertThat(listener.subscriptionChangedCount).isEqualTo(2);
  }

  @Test
  public void removeOnSubscriptionsChangedListener_shouldRemoveListener() {
    DummySubscriptionsChangedListener listener = new DummySubscriptionsChangedListener();
    DummySubscriptionsChangedListener listener2 = new DummySubscriptionsChangedListener();
    shadowOf(subscriptionManager).addOnSubscriptionsChangedListener(listener);
    shadowOf(subscriptionManager).addOnSubscriptionsChangedListener(listener2);

    shadowOf(subscriptionManager).removeOnSubscriptionsChangedListener(listener);
    shadowOf(subscriptionManager)
        .setActiveSubscriptionInfos(
            SubscriptionInfoBuilder.newBuilder().setId(123).buildSubscriptionInfo());

    assertThat(listener.subscriptionChangedCount).isEqualTo(1);
    assertThat(listener2.subscriptionChangedCount).isEqualTo(2);
  }

  @Test
  public void hasOnSubscriptionsChangedListener_whenListenerNotExist_shouldReturnFalse() {
    DummySubscriptionsChangedListener listener = new DummySubscriptionsChangedListener();

    assertThat(shadowOf(subscriptionManager).hasOnSubscriptionsChangedListener(listener)).isFalse();
  }

  @Test
  public void hasOnSubscriptionsChangedListener_whenListenerExist_shouldReturnTrue() {
    DummySubscriptionsChangedListener listener = new DummySubscriptionsChangedListener();
    shadowOf(subscriptionManager).addOnSubscriptionsChangedListener(listener);

    assertThat(shadowOf(subscriptionManager).hasOnSubscriptionsChangedListener(listener)).isTrue();
  }

  @Test
  public void getActiveSubscriptionInfo_shouldReturnInfoWithSubId() {
    SubscriptionInfo expectedSubscriptionInfo =
        SubscriptionInfoBuilder.newBuilder().setId(123).buildSubscriptionInfo();
    shadowOf(subscriptionManager).setActiveSubscriptionInfos(expectedSubscriptionInfo);

    assertThat(shadowOf(subscriptionManager).getActiveSubscriptionInfo(123))
        .isSameInstanceAs(expectedSubscriptionInfo);
  }

  @Test
  public void getActiveSubscriptionInfo_shouldThrowExceptionWhenNoPermissions() {
    shadowOf(subscriptionManager).setReadPhoneStatePermission(false);
    assertThrows(
        SecurityException.class,
        () ->
            shadowOf(subscriptionManager)
                .getActiveSubscriptionInfo(SubscriptionManager.DEFAULT_SUBSCRIPTION_ID));
  }

  @Test
  public void getActiveSubscriptionInfoList_shouldReturnInfoList() {
    SubscriptionInfo expectedSubscriptionInfo =
        SubscriptionInfoBuilder.newBuilder().setId(123).buildSubscriptionInfo();
    shadowOf(subscriptionManager).setActiveSubscriptionInfos(expectedSubscriptionInfo);

    assertThat(shadowOf(subscriptionManager).getActiveSubscriptionInfoList())
        .containsExactly(expectedSubscriptionInfo);
  }

  @Test
  public void getActiveSubscriptionInfoList_shouldThrowExceptionWhenNoPermissions() {
    shadowOf(subscriptionManager).setReadPhoneStatePermission(false);
    assertThrows(
        SecurityException.class,
        () -> shadowOf(subscriptionManager).getActiveSubscriptionInfoList());
  }

  @Test
  public void getActiveSubscriptionInfoForSimSlotIndex_shouldReturnInfoWithSlotIndex() {
    SubscriptionInfo expectedSubscriptionInfo =
        SubscriptionInfoBuilder.newBuilder().setSimSlotIndex(123).buildSubscriptionInfo();
    shadowOf(subscriptionManager).setActiveSubscriptionInfos(expectedSubscriptionInfo);

    assertThat(shadowOf(subscriptionManager).getActiveSubscriptionInfoForSimSlotIndex(123))
        .isSameInstanceAs(expectedSubscriptionInfo);
  }

  @Test
  public void getActiveSubscriptionInfoForSimSlotIndex_shouldThrowExceptionWhenNoPermissions() {
    shadowOf(subscriptionManager).setReadPhoneStatePermission(false);
    assertThrows(
        SecurityException.class,
        () -> shadowOf(subscriptionManager).getActiveSubscriptionInfoForSimSlotIndex(123));
  }

  @Test
  public void getActiveSubscriptionInfo_shouldReturnNullForNullList() {
    shadowOf(subscriptionManager).setActiveSubscriptionInfoList(null);
    assertThat(shadowOf(subscriptionManager).getActiveSubscriptionInfo(123)).isNull();
  }

  @Test
  public void getActiveSubscriptionInfo_shouldReturnNullForNullVarargsList() {
    shadowOf(subscriptionManager).setActiveSubscriptionInfos((SubscriptionInfo[]) null);
    assertThat(shadowOf(subscriptionManager).getActiveSubscriptionInfo(123)).isNull();
  }

  @Test
  public void getActiveSubscriptionInfo_shouldReturnNullForEmptyList() {
    shadowOf(subscriptionManager).setActiveSubscriptionInfos();
    assertThat(shadowOf(subscriptionManager).getActiveSubscriptionInfo(123)).isNull();
  }

  @Test
  public void isNetworkRoaming_shouldReturnTrueIfSet() {
    shadowOf(subscriptionManager).setNetworkRoamingStatus(123, /* isNetworkRoaming= */ true);
    assertThat(shadowOf(subscriptionManager).isNetworkRoaming(123)).isTrue();
  }

  /** Multi act-asserts are discouraged but here we are testing the set+unset. */
  @Test
  public void isNetworkRoaming_shouldReturnFalseIfUnset() {
    shadowOf(subscriptionManager).setNetworkRoamingStatus(123, /* isNetworkRoaming= */ true);
    assertThat(shadowOf(subscriptionManager).isNetworkRoaming(123)).isTrue();

    shadowOf(subscriptionManager).setNetworkRoamingStatus(123, /* isNetworkRoaming= */ false);
    assertThat(shadowOf(subscriptionManager).isNetworkRoaming(123)).isFalse();
  }

  /** Multi act-asserts are discouraged but here we are testing the set+clear. */
  @Test
  public void isNetworkRoaming_shouldReturnFalseOnClear() {
    shadowOf(subscriptionManager).setNetworkRoamingStatus(123, /* isNetworkRoaming= */ true);
    assertThat(shadowOf(subscriptionManager).isNetworkRoaming(123)).isTrue();

    shadowOf(subscriptionManager).clearNetworkRoamingStatus();
    assertThat(shadowOf(subscriptionManager).isNetworkRoaming(123)).isFalse();
  }

  @Test
  public void getActiveSubscriptionInfoCount_shouldReturnZeroIfActiveSubscriptionInfoListNotSet() {
    shadowOf(subscriptionManager).setActiveSubscriptionInfoList(null);

    assertThat(shadowOf(subscriptionManager).getActiveSubscriptionInfoCount()).isEqualTo(0);
  }

  @Test
  public void getActiveSubscriptionInfoCount_shouldReturnSizeOfActiveSubscriptionInfosList() {
    SubscriptionInfo expectedSubscriptionInfo =
        SubscriptionInfoBuilder.newBuilder().setId(123).buildSubscriptionInfo();
    shadowOf(subscriptionManager).setActiveSubscriptionInfos(expectedSubscriptionInfo);

    assertThat(shadowOf(subscriptionManager).getActiveSubscriptionInfoCount()).isEqualTo(1);
  }

  @Test
  public void getActiveSubscriptionInfoCountMax_returnsSubscriptionListCount() {
    SubscriptionInfo subscriptionInfo =
        SubscriptionInfoBuilder.newBuilder().setId(123).buildSubscriptionInfo();
    shadowOf(subscriptionManager).setActiveSubscriptionInfos(subscriptionInfo);

    assertThat(subscriptionManager.getActiveSubscriptionInfoCountMax()).isEqualTo(1);
  }

  @Test
  public void getActiveSubscriptionInfoCountMax_nullInfoListIsZero() {
    shadowOf(subscriptionManager).setActiveSubscriptionInfoList(null);

    assertThat(subscriptionManager.getActiveSubscriptionInfoCountMax()).isEqualTo(0);
  }

  @Test
  public void getActiveSubscriptionInfoCountMax_shouldThrowExceptionWhenNoPermissions() {
    shadowOf(subscriptionManager).setReadPhoneStatePermission(false);
    assertThrows(
        SecurityException.class, () -> subscriptionManager.getActiveSubscriptionInfoCountMax());
  }

  @Test
  @Config(minSdk = O_MR1)
  public void getAccessibleSubscriptionInfoList() {
    SubscriptionInfo expectedSubscriptionInfo =
        SubscriptionInfoBuilder.newBuilder().setId(123).setIsEmbedded(true).buildSubscriptionInfo();

    // Default
    assertThat(shadowOf(subscriptionManager).getAccessibleSubscriptionInfoList()).isEmpty();

    // Null vararg
    shadowOf(subscriptionManager).setAccessibleSubscriptionInfos();
    assertThat(shadowOf(subscriptionManager).getAccessibleSubscriptionInfoList()).isEmpty();

    // A specific subscription
    shadowOf(subscriptionManager).setAccessibleSubscriptionInfos(expectedSubscriptionInfo);
    assertThat(shadowOf(subscriptionManager).getAccessibleSubscriptionInfoList())
        .containsExactly(expectedSubscriptionInfo);
  }

  @Test
  @Config(minSdk = O_MR1)
  public void setAccessibleSubscriptionInfoList_triggersSubscriptionsChanged() {
    DummySubscriptionsChangedListener listener = new DummySubscriptionsChangedListener();
    subscriptionManager.addOnSubscriptionsChangedListener(listener);
    // Invoked upon registration, but that's not important for this test
    int initialInvocationCount = listener.subscriptionChangedCount;

    shadowOf(subscriptionManager)
        .setAccessibleSubscriptionInfos(
            SubscriptionInfoBuilder.newBuilder()
                .setId(123)
                .setIsEmbedded(true)
                .buildSubscriptionInfo());

    assertThat(listener.subscriptionChangedCount - initialInvocationCount).isEqualTo(1);
  }

  @Test
  public void getAvailableSubscriptionInfoList() {
    SubscriptionInfo expectedSubscriptionInfo =
        SubscriptionInfoBuilder.newBuilder().setId(123).buildSubscriptionInfo();

    // default
    assertThat(shadowOf(subscriptionManager).getAvailableSubscriptionInfoList()).isEmpty();

    // null condition
    shadowOf(subscriptionManager).setAvailableSubscriptionInfos();
    assertThat(shadowOf(subscriptionManager).getAvailableSubscriptionInfoList()).isEmpty();

    // set a specific subscription
    shadowOf(subscriptionManager).setAvailableSubscriptionInfos(expectedSubscriptionInfo);
    assertThat(shadowOf(subscriptionManager).getAvailableSubscriptionInfoList()).hasSize(1);
    assertThat(shadowOf(subscriptionManager).getAvailableSubscriptionInfoList().get(0))
        .isSameInstanceAs(expectedSubscriptionInfo);
  }

  @Test
  public void getAllSubscriptionInfoList_default_isEmpty() {
    assertThat(shadowOf(subscriptionManager).getAllSubscriptionInfoList()).isEmpty();
  }

  @Test
  public void getAllSubscriptionInfoList_nullCondition_isEmpty() {
    shadowOf(subscriptionManager).setAllSubscriptionInfos();
    assertThat(shadowOf(subscriptionManager).getAllSubscriptionInfoList()).isEmpty();
  }

  @Test
  public void getAllSubscriptionInfoList_setSpecificSubscription_returnsList() {
    SubscriptionInfo expectedSubscriptionInfo =
        SubscriptionInfoBuilder.newBuilder().setId(123).buildSubscriptionInfo();
    shadowOf(subscriptionManager).setAllSubscriptionInfos(expectedSubscriptionInfo);
    assertThat(shadowOf(subscriptionManager).getAllSubscriptionInfoList()).hasSize(1);
    assertThat(shadowOf(subscriptionManager).getAllSubscriptionInfoList().get(0))
        .isSameInstanceAs(expectedSubscriptionInfo);
  }

  @Test
  public void setAvailableSubscriptionInfoList_triggersSubscriptionsChanged() {
    DummySubscriptionsChangedListener listener = new DummySubscriptionsChangedListener();
    subscriptionManager.addOnSubscriptionsChangedListener(listener);
    // Invoked upon registration, but that's not important for this test
    int initialInvocationCount = listener.subscriptionChangedCount;

    shadowOf(subscriptionManager)
        .setAvailableSubscriptionInfos(
            SubscriptionInfoBuilder.newBuilder().setId(123).buildSubscriptionInfo());

    assertThat(listener.subscriptionChangedCount - initialInvocationCount).isEqualTo(1);
  }

  @Test
  @Config(maxSdk = P)
  public void getPhoneId_shouldReturnPhoneIdIfSet() {
    ShadowSubscriptionManager.putPhoneId(123, 456);
    assertThat(SubscriptionManager.getPhoneId(123)).isEqualTo(456);
  }

  @Test
  @Config(maxSdk = P)
  public void getPhoneId_shouldReturnInvalidIfNotSet() {
    ShadowSubscriptionManager.putPhoneId(123, 456);
    assertThat(SubscriptionManager.getPhoneId(456))
        .isEqualTo(ShadowSubscriptionManager.INVALID_PHONE_INDEX);
  }

  @Test
  @Config(maxSdk = P)
  public void getPhoneId_shouldReturnInvalidIfRemoved() {
    ShadowSubscriptionManager.putPhoneId(123, 456);
    ShadowSubscriptionManager.removePhoneId(123);
    assertThat(SubscriptionManager.getPhoneId(123))
        .isEqualTo(ShadowSubscriptionManager.INVALID_PHONE_INDEX);
  }

  @Test
  @Config(maxSdk = P)
  public void getPhoneId_shouldReturnInvalidIfCleared() {
    ShadowSubscriptionManager.putPhoneId(123, 456);
    ShadowSubscriptionManager.clearPhoneIds();
    assertThat(SubscriptionManager.getPhoneId(123))
        .isEqualTo(ShadowSubscriptionManager.INVALID_PHONE_INDEX);
  }

  @Test
  @Config(maxSdk = P)
  public void getPhoneId_shouldReturnInvalidIfReset() {
    ShadowSubscriptionManager.putPhoneId(123, 456);
    ShadowSubscriptionManager.reset();
    assertThat(SubscriptionManager.getPhoneId(123))
        .isEqualTo(ShadowSubscriptionManager.INVALID_PHONE_INDEX);
  }

  @Test
  public void getSubId() {
    // Explicitly callable without any permissions.
    shadowOf(subscriptionManager).setReadPhoneStatePermission(false);

    assertThat(SubscriptionManager.getSubId(/* slotIndex= */ 0)).isNull();

    shadowOf(subscriptionManager)
        .setActiveSubscriptionInfos(
            SubscriptionInfoBuilder.newBuilder()
                .setId(123)
                .setSimSlotIndex(0)
                .buildSubscriptionInfo(),
            SubscriptionInfoBuilder.newBuilder()
                .setId(456)
                .setSimSlotIndex(1)
                .buildSubscriptionInfo());
    int[] subId = SubscriptionManager.getSubId(/* slotIndex= */ 0);
    assertThat(subId).hasLength(1);
    assertThat(subId[0]).isEqualTo(123);

    assertThat(SubscriptionManager.getSubId(/* slotIndex= */ 2)).isNull();
  }

  @Test
  @Config(minSdk = Q)
  public void getSubscriptionIds() {
    // Explicitly callable without any permissions.
    shadowOf(subscriptionManager).setReadPhoneStatePermission(false);

    assertThat(subscriptionManager.getSubscriptionIds(/* slotIndex= */ 0)).isNull();

    shadowOf(subscriptionManager)
        .setActiveSubscriptionInfos(
            SubscriptionInfoBuilder.newBuilder()
                .setId(123)
                .setSimSlotIndex(0)
                .buildSubscriptionInfo(),
            SubscriptionInfoBuilder.newBuilder()
                .setId(456)
                .setSimSlotIndex(1)
                .buildSubscriptionInfo());
    int[] subId = subscriptionManager.getSubscriptionIds(/* slotIndex= */ 0);
    assertThat(subId).hasLength(1);
    assertThat(subId[0]).isEqualTo(123);

    assertThat(subscriptionManager.getSubscriptionIds(/* slotIndex= */ 2)).isNull();
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE)
  public void getSubscriptionId() {
    // Explicitly callable without any permissions.
    shadowOf(subscriptionManager).setReadPhoneStatePermission(false);

    assertThat(SubscriptionManager.getSubscriptionId(/* slotIndex= */ 0))
        .isEqualTo(SubscriptionManager.INVALID_SUBSCRIPTION_ID);

    shadowOf(subscriptionManager)
        .setActiveSubscriptionInfos(
            SubscriptionInfoBuilder.newBuilder()
                .setId(123)
                .setSimSlotIndex(0)
                .buildSubscriptionInfo(),
            SubscriptionInfoBuilder.newBuilder()
                .setId(456)
                .setSimSlotIndex(1)
                .buildSubscriptionInfo());
    assertThat(SubscriptionManager.getSubscriptionId(/* slotIndex= */ 0)).isEqualTo(123);

    assertThat(SubscriptionManager.getSubscriptionId(/* slotIndex= */ 2))
        .isEqualTo(SubscriptionManager.INVALID_SUBSCRIPTION_ID);
  }

  @Test
  public void setMcc() {
    assertThat(
            ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
                .setMcc("123")
                .buildSubscriptionInfo()
                .getMcc())
        .isEqualTo(123);
  }

  @Test
  public void setMnc() {
    assertThat(
            ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
                .setMnc("123")
                .buildSubscriptionInfo()
                .getMnc())
        .isEqualTo(123);
  }

  @Test
  @Config(minSdk = TIRAMISU)
  public void getPhoneNumber_phoneNumberNotSet_returnsEmptyString() {
    assertThat(subscriptionManager.getPhoneNumber(SubscriptionManager.DEFAULT_SUBSCRIPTION_ID))
        .isEqualTo("");
  }

  @Test
  @Config(minSdk = TIRAMISU)
  public void getPhoneNumber_setPhoneNumber_returnsPhoneNumber() {
    shadowOf(subscriptionManager)
        .setPhoneNumber(SubscriptionManager.DEFAULT_SUBSCRIPTION_ID, "123");
    assertThat(subscriptionManager.getPhoneNumber(SubscriptionManager.DEFAULT_SUBSCRIPTION_ID))
        .isEqualTo("123");
  }

  @Test
  @Config(minSdk = TIRAMISU)
  public void getPhoneNumber_shouldThrowExceptionWhenNoPermissions() {
    shadowOf(subscriptionManager).setReadPhoneNumbersPermission(false);
    assertThrows(
        SecurityException.class,
        () ->
            shadowOf(subscriptionManager)
                .getPhoneNumber(SubscriptionManager.DEFAULT_SUBSCRIPTION_ID));
  }

  @Test
  @Config(minSdk = TIRAMISU)
  public void getPhoneNumberWithSource_phoneNumberNotSet_returnsEmptyString() {
    assertThat(
            subscriptionManager.getPhoneNumber(
                SubscriptionManager.DEFAULT_SUBSCRIPTION_ID,
                SubscriptionManager.PHONE_NUMBER_SOURCE_UICC))
        .isEqualTo("");
    assertThat(
            subscriptionManager.getPhoneNumber(
                SubscriptionManager.DEFAULT_SUBSCRIPTION_ID,
                SubscriptionManager.PHONE_NUMBER_SOURCE_CARRIER))
        .isEqualTo("");
    assertThat(
            subscriptionManager.getPhoneNumber(
                SubscriptionManager.DEFAULT_SUBSCRIPTION_ID,
                SubscriptionManager.PHONE_NUMBER_SOURCE_IMS))
        .isEqualTo("");
  }

  @Test
  @Config(minSdk = TIRAMISU)
  public void getPhoneNumberWithSource_setPhoneNumber_returnsPhoneNumber() {
    shadowOf(subscriptionManager)
        .setPhoneNumber(SubscriptionManager.DEFAULT_SUBSCRIPTION_ID, "123");
    assertThat(
            subscriptionManager.getPhoneNumber(
                SubscriptionManager.DEFAULT_SUBSCRIPTION_ID,
                SubscriptionManager.PHONE_NUMBER_SOURCE_UICC))
        .isEqualTo("123");
    assertThat(
            subscriptionManager.getPhoneNumber(
                SubscriptionManager.DEFAULT_SUBSCRIPTION_ID,
                SubscriptionManager.PHONE_NUMBER_SOURCE_CARRIER))
        .isEqualTo("123");
    assertThat(
            subscriptionManager.getPhoneNumber(
                SubscriptionManager.DEFAULT_SUBSCRIPTION_ID,
                SubscriptionManager.PHONE_NUMBER_SOURCE_IMS))
        .isEqualTo("123");
  }

  @Test
  @Config(minSdk = TIRAMISU)
  public void getPhoneNumberWithSource_setPhoneNumberWithSource_returnsSourceSpecificPhoneNumber() {
    shadowOf(subscriptionManager)
        .setPhoneNumber(SubscriptionManager.DEFAULT_SUBSCRIPTION_ID, "+52");
    shadowOf(subscriptionManager)
        .setPhoneNumber(
            SubscriptionManager.DEFAULT_SUBSCRIPTION_ID,
            SubscriptionManager.PHONE_NUMBER_SOURCE_IMS,
            "+525512345678");
    assertThat(subscriptionManager.getPhoneNumber(SubscriptionManager.DEFAULT_SUBSCRIPTION_ID))
        .isEqualTo("+52");
    assertThat(
            subscriptionManager.getPhoneNumber(
                SubscriptionManager.DEFAULT_SUBSCRIPTION_ID,
                SubscriptionManager.PHONE_NUMBER_SOURCE_UICC))
        .isEqualTo("+52");
    assertThat(
            subscriptionManager.getPhoneNumber(
                SubscriptionManager.DEFAULT_SUBSCRIPTION_ID,
                SubscriptionManager.PHONE_NUMBER_SOURCE_IMS))
        .isEqualTo("+525512345678");
  }

  @Test
  @Config(minSdk = Q)
  public void setIsOpportunistic_shouldReturnFalse() {
    assertThat(
            ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
                .setIsOpportunistic(false)
                .buildSubscriptionInfo()
                .isOpportunistic())
        .isFalse();
  }

  @Test
  @Config(minSdk = Q)
  public void setIsOpportunistic_shouldReturnTrue() {
    assertThat(
            ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
                .setIsOpportunistic(true)
                .buildSubscriptionInfo()
                .isOpportunistic())
        .isTrue();
  }

  @Test
  @Config(minSdk = CINNAMON_BUN)
  public void setIsPrivateNetwork_shouldReturnFalse() {
    SubscriptionInfo sub =
        ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setIsPrivateNetwork(false)
            .buildSubscriptionInfo();

    boolean result = reflector(SubscriptionInfoReflector.class, sub).isPrivateNetwork();

    assertThat(result).isFalse();
  }

  @Test
  @Config(minSdk = CINNAMON_BUN)
  public void setIsPrivateNetwork_shouldReturnTrue() {
    SubscriptionInfo sub =
        ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setIsPrivateNetwork(true)
            .buildSubscriptionInfo();

    boolean result = reflector(SubscriptionInfoReflector.class, sub).isPrivateNetwork();

    assertThat(result).isTrue();
  }

  @Test
  @Config(minSdk = Q)
  public void
      setOpportunistic_activeSubscription_isNotOpportunistic_shouldUpdateSubscriptionInfo() {
    SubscriptionInfo subscriptionInfo =
        ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(SUBSCRIPTION_ID)
            .setIsOpportunistic(false)
            .buildSubscriptionInfo();
    shadowOf(subscriptionManager).setActiveSubscriptionInfos(subscriptionInfo);

    boolean updated = subscriptionManager.setOpportunistic(true, SUBSCRIPTION_ID);

    assertThat(updated).isTrue();
    assertThat(subscriptionManager.getActiveSubscriptionInfo(SUBSCRIPTION_ID).isOpportunistic())
        .isTrue();
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE)
  public void setOpportunistic_allSubscriptions_isNotOpportunistic_shouldUpdateSubscriptionInfo() {
    SubscriptionInfo subscriptionInfo =
        ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(SUBSCRIPTION_ID)
            .setIsOpportunistic(false)
            .buildSubscriptionInfo();
    shadowOf(subscriptionManager).setAllSubscriptionInfos(subscriptionInfo);

    boolean updated = subscriptionManager.setOpportunistic(true, SUBSCRIPTION_ID);

    assertThat(updated).isTrue();
    assertThat(subscriptionManager.getAllSubscriptionInfoList().get(0).isOpportunistic()).isTrue();
  }

  @Test
  @Config(minSdk = Q)
  public void
      setOpportunistic_availableSubscriptions_isNotOpportunistic_shouldUpdateSubscriptionInfo() {
    SubscriptionInfo subscriptionInfo =
        ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(SUBSCRIPTION_ID)
            .setIsOpportunistic(false)
            .buildSubscriptionInfo();
    shadowOf(subscriptionManager).setAvailableSubscriptionInfos(subscriptionInfo);

    boolean updated = subscriptionManager.setOpportunistic(true, SUBSCRIPTION_ID);

    assertThat(updated).isTrue();
    assertThat(subscriptionManager.getAvailableSubscriptionInfoList().get(0).isOpportunistic())
        .isTrue();
  }

  @Test
  @Config(minSdk = Q)
  public void
      setOpportunistic_accessibleSubscriptions_isNotOpportunistic_shouldUpdateSubscriptionInfo() {
    SubscriptionInfo subscriptionInfo =
        ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(SUBSCRIPTION_ID)
            .setIsOpportunistic(false)
            .buildSubscriptionInfo();
    shadowOf(subscriptionManager).setAccessibleSubscriptionInfos(subscriptionInfo);

    boolean updated = subscriptionManager.setOpportunistic(true, SUBSCRIPTION_ID);

    assertThat(updated).isTrue();
    assertThat(subscriptionManager.getAccessibleSubscriptionInfoList().get(0).isOpportunistic())
        .isTrue();
  }

  @Test
  @Config(minSdk = Q)
  public void setOpportunistic_isNotOpportunistic_triggersSubscriptionsChanged() {
    DummySubscriptionsChangedListener listener = new DummySubscriptionsChangedListener();
    subscriptionManager.addOnSubscriptionsChangedListener(listener);
    SubscriptionInfo subscriptionInfo =
        ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(SUBSCRIPTION_ID)
            .setIsOpportunistic(false)
            .buildSubscriptionInfo();
    shadowOf(subscriptionManager).setAllSubscriptionInfos(subscriptionInfo);
    int initialInvocationCount = listener.subscriptionChangedCount;

    subscriptionManager.setOpportunistic(true, SUBSCRIPTION_ID);

    assertThat(listener.subscriptionChangedCount - initialInvocationCount).isEqualTo(1);
  }

  @Test
  @Config(minSdk = Q)
  public void setOpportunistic_isAlreadyOpportunistic_shouldNotUpdateSubscriptionInfo() {
    SubscriptionInfo subscriptionInfo =
        ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(SUBSCRIPTION_ID)
            .setIsOpportunistic(true)
            .buildSubscriptionInfo();
    shadowOf(subscriptionManager).setActiveSubscriptionInfos(subscriptionInfo);

    boolean updated = subscriptionManager.setOpportunistic(true, SUBSCRIPTION_ID);

    assertThat(updated).isFalse();
    assertThat(subscriptionManager.getActiveSubscriptionInfo(SUBSCRIPTION_ID).isOpportunistic())
        .isTrue();
  }

  @Test
  @Config(minSdk = Q)
  public void setOpportunistic_isAlreadyOpportunistic_shouldNotTriggerSubscriptionsChanged() {
    DummySubscriptionsChangedListener listener = new DummySubscriptionsChangedListener();
    subscriptionManager.addOnSubscriptionsChangedListener(listener);
    SubscriptionInfo subscriptionInfo =
        ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(SUBSCRIPTION_ID)
            .setIsOpportunistic(true)
            .buildSubscriptionInfo();
    shadowOf(subscriptionManager).setAccessibleSubscriptionInfos(subscriptionInfo);
    int initialInvocationCount = listener.subscriptionChangedCount;

    subscriptionManager.setOpportunistic(true, SUBSCRIPTION_ID);

    assertThat(listener.subscriptionChangedCount - initialInvocationCount).isEqualTo(0);
  }

  @Test
  @Config(minSdk = Q)
  public void setOpportunistic_subscriptionListIsNull_shouldUpdateNothing() {
    DummySubscriptionsChangedListener listener = new DummySubscriptionsChangedListener();
    subscriptionManager.addOnSubscriptionsChangedListener(listener);
    shadowOf(subscriptionManager).setActiveSubscriptionInfoList(null);
    int initialInvocationCount = listener.subscriptionChangedCount;

    boolean updated = subscriptionManager.setOpportunistic(true, SUBSCRIPTION_ID);

    assertThat(updated).isFalse();
    assertThat(listener.subscriptionChangedCount).isEqualTo(initialInvocationCount);
  }

  @Test
  @Config(minSdk = Q)
  public void subscriptionInfoBuilder_setCarrierId_returnsCarrierId() {
    SubscriptionInfo subscriptionInfo =
        ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setCarrierId(CARRIER_ID)
            .buildSubscriptionInfo();

    assertThat(subscriptionInfo.getCarrierId()).isEqualTo(CARRIER_ID);
  }

  @Test
  @Config(minSdk = Q)
  public void subscriptionInfoBuilder_setGroupUuid_returnsGroupUuid() {
    ParcelUuid groupUuid = new ParcelUuid(UUID.randomUUID());
    SubscriptionInfo subscriptionInfo =
        ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setGroupUuid(groupUuid)
            .buildSubscriptionInfo();

    assertThat(subscriptionInfo.getGroupUuid()).isEqualTo(groupUuid);
  }

  @Test
  @Config(minSdk = Q)
  public void subscriptionInfoBuilder_setGroupUuid_nullClearsGroupUuid() {
    SubscriptionInfo subscriptionInfo =
        ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setGroupUuid(new ParcelUuid(UUID.randomUUID()))
            .setGroupUuid(null)
            .buildSubscriptionInfo();

    assertThat(subscriptionInfo.getGroupUuid()).isNull();
  }

  @Test
  @Config(minSdk = Q)
  public void subscriptionInfoBuilder_setIsGroupDisabled_true_returnsTrue() {
    SubscriptionInfo subscriptionInfo =
        ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setIsGroupDisabled(true)
            .buildSubscriptionInfo();

    assertThat(subscriptionInfo.isGroupDisabled()).isTrue();
  }

  @Test
  @Config(minSdk = Q)
  public void subscriptionInfoBuilder_setIsGroupDisabled_false_returnsFalse() {
    SubscriptionInfo subscriptionInfo =
        ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setIsGroupDisabled(true)
            .setIsGroupDisabled(false)
            .buildSubscriptionInfo();

    assertThat(subscriptionInfo.isGroupDisabled()).isFalse();
  }

  @Test
  @Config(minSdk = TIRAMISU)
  public void subscriptionInfoBuilder_setPortIndex_returnsPortIndex() {
    SubscriptionInfo subscriptionInfo =
        ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setPortIndex(1)
            .buildSubscriptionInfo();

    assertThat(subscriptionInfo.getPortIndex()).isEqualTo(1);
  }

  @Test
  @Config(maxSdk = P)
  public void subscriptionInfoBuilder_setGroupUuid_preQ_throwsIllegalStateException() {
    SubscriptionInfoBuilder builder =
        ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder();
    ParcelUuid groupUuid = new ParcelUuid(UUID.randomUUID());

    assertThrows(IllegalStateException.class, () -> builder.setGroupUuid(groupUuid));
  }

  @Test
  @Config(maxSdk = P)
  public void subscriptionInfoBuilder_setIsGroupDisabled_preQ_throwsIllegalStateException() {
    SubscriptionInfoBuilder builder =
        ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder();

    assertThrows(IllegalStateException.class, () -> builder.setIsGroupDisabled(true));
  }

  @Test
  @Config(maxSdk = S_V2)
  public void subscriptionInfoBuilder_setPortIndex_preTiramisu_throwsIllegalStateException() {
    SubscriptionInfoBuilder builder =
        ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder();

    assertThrows(IllegalStateException.class, () -> builder.setPortIndex(1));
  }

  @Test
  @Config(minSdk = O)
  public void getSlotIndex_nullSubscriptionList_returnsInvalidSlotIndex() {
    assertThat(SubscriptionManager.getSlotIndex(/* subscriptionId= */ 2))
        .isEqualTo(INVALID_SIM_SLOT_INDEX);
  }

  @Test
  @Config(minSdk = O)
  public void getSlotIndex_unknownSubscriptionId_returnsInvalidSlotIndex() {
    new ShadowSubscriptionManager()
        .setActiveSubscriptionInfos(
            SubscriptionInfoBuilder.newBuilder()
                .setId(2)
                .setSimSlotIndex(0)
                .buildSubscriptionInfo());

    assertThat(SubscriptionManager.getSlotIndex(/* subscriptionId= */ 3))
        .isEqualTo(INVALID_SIM_SLOT_INDEX);
  }

  @Test
  @Config(minSdk = O)
  public void getSlotIndex_knownSubscriptionId_returnsMatchingSlotIndex() {
    new ShadowSubscriptionManager()
        .setActiveSubscriptionInfos(
            SubscriptionInfoBuilder.newBuilder()
                .setId(2)
                .setSimSlotIndex(1)
                .buildSubscriptionInfo());

    assertThat(SubscriptionManager.getSlotIndex(/* subscriptionId= */ 2)).isEqualTo(1);
  }

  private static class DummySubscriptionsChangedListener
      extends SubscriptionManager.OnSubscriptionsChangedListener {
    private int subscriptionChangedCount;

    @Override
    public void onSubscriptionsChanged() {
      subscriptionChangedCount++;
    }
  }

  @Test
  @Config(minSdk = O)
  public void
      subscriptionManager_activityContextEnabled_differentInstancesRetrieveDefaultSubscriptionInfo() {
    setSystemPropertyRule.set("robolectric.createActivityContexts", "true");

    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      SubscriptionManager applicationSubscriptionManager =
          (SubscriptionManager)
              RuntimeEnvironment.getApplication()
                  .getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
      Activity activity = controller.get();
      SubscriptionManager activitySubscriptionManager =
          (SubscriptionManager) activity.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);

      assertThat(applicationSubscriptionManager).isNotSameInstanceAs(activitySubscriptionManager);

      int defaultSubscriptionId = SubscriptionManager.getDefaultSubscriptionId();
      SubscriptionInfo applicationDefaultSubscriptionInfo =
          applicationSubscriptionManager.getActiveSubscriptionInfo(defaultSubscriptionId);
      SubscriptionInfo activityDefaultSubscriptionInfo =
          activitySubscriptionManager.getActiveSubscriptionInfo(defaultSubscriptionId);

      assertThat(applicationDefaultSubscriptionInfo).isEqualTo(activityDefaultSubscriptionInfo);
    }
  }

  @Test
  @Config(minSdk = TIRAMISU)
  public void getPhoneNumber_shouldThrowCustomException() {
    ShadowSubscriptionManager shadowSubscriptionManager = shadowOf(subscriptionManager);
    shadowSubscriptionManager.setThrowException(new RuntimeException("Test failure"));

    assertThrows(RuntimeException.class, () -> shadowSubscriptionManager.getPhoneNumber(1));
  }

  @Test
  @Config(minSdk = TIRAMISU)
  public void getPhoneNumber_shouldPreserveDeadObjectExceptionCause() {
    ShadowSubscriptionManager shadowSubscriptionManager = shadowOf(subscriptionManager);
    DeadObjectException cause = new DeadObjectException();
    shadowSubscriptionManager.setThrowException(new RuntimeException("IPC failure", cause));

    RuntimeException thrown =
        assertThrows(RuntimeException.class, () -> shadowSubscriptionManager.getPhoneNumber(1));
    assertThat(thrown).hasMessageThat().isEqualTo("IPC failure");
    assertThat(thrown).hasCauseThat().isSameInstanceAs(cause);
  }

  @Test
  public void getActiveSubscriptionInfo_shouldThrowCustomException() {
    ShadowSubscriptionManager shadowSubscriptionManager = shadowOf(subscriptionManager);
    shadowSubscriptionManager.setThrowException(new RuntimeException("Test failure"));

    assertThrows(
        RuntimeException.class, () -> shadowSubscriptionManager.getActiveSubscriptionInfo(1));
  }

  @Test
  public void getActiveSubscriptionInfoList_shouldThrowCustomException() {
    ShadowSubscriptionManager shadowSubscriptionManager = shadowOf(subscriptionManager);
    shadowSubscriptionManager.setThrowException(new RuntimeException("Test failure"));

    assertThrows(
        RuntimeException.class, () -> shadowSubscriptionManager.getActiveSubscriptionInfoList());
  }

  @Test
  public void getActiveSubscriptionInfoForSimSlotIndex_shouldThrowCustomException() {
    ShadowSubscriptionManager shadowSubscriptionManager = shadowOf(subscriptionManager);
    shadowSubscriptionManager.setThrowException(new RuntimeException("Test failure"));

    assertThrows(
        RuntimeException.class,
        () -> shadowSubscriptionManager.getActiveSubscriptionInfoForSimSlotIndex(1));
  }

  @ForType(SubscriptionInfo.class)
  private interface SubscriptionInfoReflector {
    boolean isPrivateNetwork();
  }
}
