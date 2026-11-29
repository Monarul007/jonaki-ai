package com.offlinegemma.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The crop screen's maths, without a screen.
 *
 * Two things must hold or the crop is unusable: a dragged corner may never cross the one opposite it
 * (a negative rectangle crashes Bitmap.createBitmap), and a touch on the preview must map back to
 * the pixel it actually points at — otherwise the corner jumps away from the finger.
 */
class CropMathTest {

  private val photo = Size(3000f, 4000f)

  // ---- corner selection ----------------------------------------------------------------------

  @Test
  fun `each corner is picked by proximity`() {
    val r = Rect(100f, 100f, 900f, 900f)
    assertEquals(0, Crop.nearest(r, Offset(110f, 110f)))
    assertEquals(1, Crop.nearest(r, Offset(890f, 110f)))
    assertEquals(2, Crop.nearest(r, Offset(110f, 890f)))
    assertEquals(3, Crop.nearest(r, Offset(890f, 890f)))
  }

  // ---- moving a corner -----------------------------------------------------------------------

  @Test
  fun `dragging a corner past the opposite one cannot invert the rectangle`() {
    val r = Rect(100f, 100f, 900f, 900f)
    // Pull the top-left far past the bottom-right.
    val moved = Crop.move(r, Offset(2000f, 2000f), corner = 0, bounds = photo)
    assertTrue("left must stay before right", moved.left < moved.right)
    assertTrue("top must stay before bottom", moved.top < moved.bottom)
  }

  @Test
  fun `a corner cannot leave the photo`() {
    val r = Rect(100f, 100f, 900f, 900f)
    val moved = Crop.move(r, Offset(-500f, -500f), corner = 0, bounds = photo)
    assertEquals(0f, moved.left, 0.01f)
    assertEquals(0f, moved.top, 0.01f)
    val far = Crop.move(r, Offset(99999f, 99999f), corner = 3, bounds = photo)
    assertEquals(photo.width, far.right, 0.01f)
    assertEquals(photo.height, far.bottom, 0.01f)
  }

  @Test
  fun `only the grabbed corner moves`() {
    val r = Rect(100f, 200f, 900f, 800f)
    val moved = Crop.move(r, Offset(300f, 250f), corner = 0, bounds = photo)
    assertEquals(300f, moved.left, 0.01f)
    assertEquals(250f, moved.top, 0.01f)
    assertEquals(r.right, moved.right, 0.01f)
    assertEquals(r.bottom, moved.bottom, 0.01f)
  }

  // ---- screen <-> photo mapping --------------------------------------------------------------

  @Test
  fun `a fitted photo is centred and a touch maps back to its pixel`() {
    // A portrait phone showing a landscape photo: the fit is limited by width.
    val view = Size(1080f, 2400f)
    val scale = Crop.fitScale(photo, view)
    val offset = Crop.fitOffset(photo, view, scale)
    // The fitted photo is narrower than the view when width-limited, so it is centred horizontally.
    val drawnW = photo.width * scale
    assertEquals((1080f - drawnW) / 2f, offset.x, 0.01f)

    // The centre of the drawn photo must map to the centre of the photo.
    val centreTouch = Offset(offset.x + drawnW / 2f, offset.y + photo.height * scale / 2f)
    val p = Crop.toPhoto(centreTouch, scale, offset)
    assertEquals(photo.width / 2f, p.x, 1f)
    assertEquals(photo.height / 2f, p.y, 1f)
  }

  @Test
  fun `the whole photo is visible under Fit`() {
    val view = Size(1080f, 2400f)
    val scale = Crop.fitScale(photo, view)
    assertTrue("width must fit", photo.width * scale <= view.width + 0.01f)
    assertTrue("height must fit", photo.height * scale <= view.height + 0.01f)
  }
}
