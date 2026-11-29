package org.robolectric;

import android.app.Activity;
import android.content.Intent;

public class CustomConstructorActivity extends Activity {
  private final int intValue;
  private final Intent factoryIntent;

  public CustomConstructorActivity(int intValue, Intent factoryIntent) {
    this.intValue = intValue;
    this.factoryIntent = factoryIntent;
  }

  public int getIntValue() {
    return intValue;
  }

  /** The intent the app's AppComponentFactory was given to make this instance. */
  public Intent getFactoryIntent() {
    return factoryIntent;
  }
}
