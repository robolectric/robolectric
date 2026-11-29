@file:Suppress("RestrictedApiAndroidX")

package org.robolectric.integrationtests.remotecompose

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.operations.paint.PaintBundle
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression
import androidx.compose.remote.creation.CreationDisplayInfo
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.profile.Profile

internal fun renderView(view: View, width: Int, height: Int): Bitmap {
  view.measure(
    MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
  )
  view.layout(0, 0, width, height)
  val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
  view.draw(Canvas(bitmap))
  return bitmap
}

internal fun dispatchClick(view: View, x: Float, y: Float) {
  val now = SystemClock.uptimeMillis()
  val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
  val up = MotionEvent.obtain(now, now + 10, MotionEvent.ACTION_UP, x, y, 0)
  try {
    view.dispatchTouchEvent(down)
    view.dispatchTouchEvent(up)
  } finally {
    down.recycle()
    up.recycle()
  }
}

internal fun findNodeByContentDescription(
  node: AccessibilityNodeInfo,
  description: String,
): AccessibilityNodeInfo? {
  var result: AccessibilityNodeInfo? =
    if (node.contentDescription?.toString() == description) node else null
  var index = 0
  while (result == null && index < node.childCount) {
    node.getChild(index)?.let { child ->
      result = findNodeByContentDescription(child, description)
    }
    index++
  }
  return result
}

/** Builds a 200x200 document with a 40px-wide red bar moving right at 100 px/sec on white. */
internal fun buildAnimatedBarDocument(profile: Profile): ByteArray {
  val writer = RemoteComposeWriter(CreationDisplayInfo(200, 200, 160), "anim-test", profile)
  writer.buffer.addPaint(PaintBundle().apply { setColor(Color.WHITE) })
  writer.drawRect(0f, 0f, 200f, 200f)
  val xStart =
    writer.floatExpression(RemoteContext.FLOAT_ANIMATION_TIME, 100f, AnimatedFloatExpression.MUL)
  val xEnd = writer.floatExpression(xStart, 40f, AnimatedFloatExpression.ADD)
  writer.buffer.addPaint(PaintBundle().apply { setColor(Color.RED) })
  writer.drawRect(xStart, 0f, xEnd, 200f)
  return writer.buffer.buffer.cloneBytes()
}
