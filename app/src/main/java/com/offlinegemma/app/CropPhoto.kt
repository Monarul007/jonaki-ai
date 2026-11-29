package com.offlinegemma.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.unit.dp
import android.graphics.Bitmap

/**
 * Trim a photo before it is attached.
 *
 * A page photographed off a desk has the desk in it: the margin, a hand, the edge of the next column.
 * The model's vision is capped at ~2500 patches, so anything spent on the desk is resolution the
 * Bengali text behind it does not get. Cropping is therefore not cosmetic — it is how a phone-sized
 * picture of a page becomes readable.
 *
 * The crop is applied to the full-resolution bitmap, not to the on-screen preview, so trimming does
 * not throw away pixels first. Four corners drag freely; [Reset] returns to a small inset, which is
 * the usual starting point for a page.
 */
@Composable
fun CropPhoto(
  photo: Bitmap,
  onDone: (Bitmap) -> Unit,
  onSkip: () -> Unit,
  onRetake: () -> Unit,
) {
  val context = LocalContext.current
  // The crop rectangle in the photo's own pixel space, so no scaling is lost. 8% inset by default:
  // enough to drop a margin or a sliver of desk, small enough to keep the page.
  var crop by remember(photo) {
    val ix = (photo.width * 0.06f).toInt()
    val iy = (photo.height * 0.06f).toInt()
    mutableStateOf(
      Rect(
        ix.toFloat(),
        iy.toFloat(),
        (photo.width - ix).toFloat(),
        (photo.height - iy).toFloat(),
      ),
    )
  }
  val image = remember(photo) { photo.asImageBitmap() }
  // Which corner the finger grabbed when the drag began. Held in a small state holder rather than a
  // top-level var: a file-level mutable would be shared by every crop screen that ever existed.
  val grabbed = remember { intArrayOf(-1) }

  Box(Modifier.fillMaxSize().background(Color.Black)) {
    Column(Modifier.fillMaxSize()) {
      Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TextButton(onClick = onRetake) { Text("Retake", color = Color.White) }
        Spacer(Modifier.weight(1f))
        Text(
          "Drag the corners to keep only the page",
          color = Color.White.copy(alpha = 0.8f),
          style = MaterialTheme.typography.labelMedium,
        )
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onSkip) { Text("Full photo", color = Color.White) }
      }

      Box(
        Modifier
          .fillMaxWidth()
          .weight(1f)
          .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
      ) {
        androidx.compose.foundation.Image(
          bitmap = image,
          contentDescription = "The photo you just took",
          contentScale = ContentScale.Fit,
          modifier = Modifier
            .fillMaxSize()
            .pointerInput(photo) {
              detectDragGestures(
                onDragStart = { start ->
                  // Pick the corner nearest the finger; the rest of the rectangle is fixed.
                  val s = size.toSize()
                  val scale = Crop.fitScale(Size(photo.width.toFloat(), photo.height.toFloat()), s)
                  val offset = Crop.fitOffset(Size(photo.width.toFloat(), photo.height.toFloat()), s, scale)
                  grabbed[0] = Crop.nearest(crop, Crop.toPhoto(start, scale, offset))
                },
                onDrag = { change, _ ->
                  change.consume()
                  val s = size.toSize()
                  val scale = Crop.fitScale(Size(photo.width.toFloat(), photo.height.toFloat()), s)
                  val offset = Crop.fitOffset(Size(photo.width.toFloat(), photo.height.toFloat()), s, scale)
                  val p = Crop.toPhoto(change.position, scale, offset)
                  crop = Crop.move(crop, p, grabbed[0], Size(photo.width.toFloat(), photo.height.toFloat()))
                },
              )
            },
        )
        Canvas(Modifier.fillMaxSize()) {
          // The photo is fitted, so the crop has to be drawn in the same fitted box.
          val scale = Crop.fitScale(Size(photo.width.toFloat(), photo.height.toFloat()), size)
          val offset = Crop.fitOffset(Size(photo.width.toFloat(), photo.height.toFloat()), size, scale)
          val r = Rect(
            offset.x + crop.left * scale,
            offset.y + crop.top * scale,
            offset.x + crop.right * scale,
            offset.y + crop.bottom * scale,
          )
          // Dim everything outside the crop, so the kept part is obvious.
          drawRect(Color.Black.copy(alpha = 0.55f), size = Size(size.width, r.top))
          drawRect(Color.Black.copy(alpha = 0.55f), topLeft = Offset(0f, r.bottom), size = Size(size.width, size.height - r.bottom))
          drawRect(Color.Black.copy(alpha = 0.55f), topLeft = Offset(0f, r.top), size = Size(r.left, r.height))
          drawRect(
            Color.Black.copy(alpha = 0.55f),
            topLeft = Offset(r.right, r.top),
            size = Size(size.width - r.right, r.height),
          )
          drawRect(Color.White, topLeft = r.topLeft, size = r.size, style = Stroke(width = 2.dp.toPx()))
          // Corner handles, so the touch target is visible.
          val h = 22.dp.toPx() / 2
          listOf(r.topLeft, r.topRight, r.bottomLeft, r.bottomRight).forEach { c ->
            drawCircle(Color.White, radius = h, center = c)
            drawCircle(Color.Black.copy(alpha = 0.35f), radius = h, center = c, style = Stroke(1.5.dp.toPx()))
          }
        }
      }

      Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TextButton(onClick = {
          val ix = (photo.width * 0.06f).toInt()
          val iy = (photo.height * 0.06f).toInt()
          crop = Rect(ix.toFloat(), iy.toFloat(), (photo.width - ix).toFloat(), (photo.height - iy).toFloat())
        }) { Text("Reset", color = Color.White) }
        Spacer(Modifier.weight(1f))
        Button(
          onClick = { onDone(cut(photo, crop)) },
          modifier = Modifier.height(48.dp),
          shape = RoundedCornerShape(24.dp),
        ) { Text("Use this part") }
      }
    }
  }
}

/**
 * The crop arithmetic, kept out of the composable so it can be tested on the JVM. A composable
 * cannot be unit-tested here, and these are the parts that silently produce a zero-width rectangle
 * or a corner that jumps away from the finger.
 */
internal object Crop {
  /** Index of the corner nearest [p]: 0 top-left, 1 top-right, 2 bottom-left, 3 bottom-right. */
  fun nearest(r: Rect, p: Offset): Int {
    val corners = listOf(r.topLeft, r.topRight, r.bottomLeft, r.bottomRight)
    return corners.indices.minByOrNull { (corners[it] - p).getDistance() } ?: 0
  }

  /** Moves one corner, keeping the rectangle at least [MIN_PX] and inside [bounds]. */
  fun move(r: Rect, p: Offset, corner: Int, bounds: Size): Rect {
    val x = p.x.coerceIn(0f, bounds.width)
    val y = p.y.coerceIn(0f, bounds.height)
    return when (corner) {
      0 -> Rect(x.coerceAtMost(r.right - MIN_PX), y.coerceAtMost(r.bottom - MIN_PX), r.right, r.bottom)
      1 -> Rect(r.left, y.coerceAtMost(r.bottom - MIN_PX), x.coerceAtLeast(r.left + MIN_PX), r.bottom)
      2 -> Rect(x.coerceAtMost(r.right - MIN_PX), r.top, r.right, y.coerceAtLeast(r.top + MIN_PX))
      3 -> Rect(r.left, r.top, x.coerceAtLeast(r.left + MIN_PX), y.coerceAtLeast(r.top + MIN_PX))
      else -> r
    }
  }

  /** ContentScale.Fit: the scale that makes the whole photo visible. */
  fun fitScale(photo: Size, view: Size): Float = minOf(view.width / photo.width, view.height / photo.height)

  /** Where the fitted photo starts, centred in the view. */
  fun fitOffset(photo: Size, view: Size, scale: Float): Offset =
    Offset((view.width - photo.width * scale) / 2f, (view.height - photo.height * scale) / 2f)

  /** A touch position on screen -> the pixel it points at in the photo. */
  fun toPhoto(p: Offset, scale: Float, offset: Offset): Offset =
    Offset((p.x - offset.x) / scale, (p.y - offset.y) / scale)

  /** The smallest crop allowed: a stray tap must not leave a sliver the model cannot read. */
  const val MIN_PX = 80f
}

/**
 * The cropped copy. Recycles the original when it produced a different bitmap, because a 12 MP photo
 * is ~48 MB of heap and this phone is also holding a 3.6 GB model.
 */
private fun cut(photo: Bitmap, r: Rect): Bitmap {
  val left = r.left.toInt().coerceIn(0, photo.width - 1)
  val top = r.top.toInt().coerceIn(0, photo.height - 1)
  val right = r.right.toInt().coerceIn(left + 1, photo.width)
  val bottom = r.bottom.toInt().coerceIn(top + 1, photo.height)
  val w = right - left
  val h = bottom - top
  if (w == photo.width && h == photo.height) return photo
  val out = Bitmap.createBitmap(photo, left, top, w, h)
  if (out !== photo) photo.recycle()
  return out
}
