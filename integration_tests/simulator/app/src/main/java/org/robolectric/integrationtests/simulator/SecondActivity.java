package org.robolectric.integrationtests.simulator;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.widget.LinearLayout;

/** Second activity launched from {@link MainActivity}; tapping it finishes and returns. */
public class SecondActivity extends Activity {
  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    LinearLayout layout = new LinearLayout(this);
    layout.setId(android.R.id.content);
    layout.setBackgroundColor(Color.CYAN);
    layout.setOnClickListener(v -> finish());
    setContentView(layout);
  }
}
