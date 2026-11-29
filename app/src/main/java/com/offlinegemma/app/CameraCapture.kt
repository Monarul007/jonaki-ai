package com.offlinegemma.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.concurrent.Executors

/**
 * A camera inside the app.
 *
 * The phone's own camera app must not be used here: on Xiaomi/Redmi, opening it starts the
 * vendor "camera boost" killer, which SIGKILLs every background process - including this app,
 * even while it holds a foreground service. The model then had to be reloaded (20+ seconds)
 * and the photo was left behind. Keeping the preview in our own foreground process avoids
 * that entirely.
 */
@Composable
fun CameraCapture(onPhoto: (Bitmap) -> Unit, onClose: () -> Unit) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  var granted by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED,
    )
  }
  val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
  LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
  BackHandler(onBack = onClose)

  // Hold the screen in the orientation it opened in. This is a page scanner: a photo taken while the
  // phone is turning comes out rotated, and the preview jumping from portrait to landscape mid-shoot
  // makes framing a page impossible.
  DisposableEffect(Unit) {
    val activity = context as? android.app.Activity
    val before = activity?.requestedOrientation
    activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LOCKED
    onDispose {
      if (before != null) activity?.requestedOrientation = before
    }
  }

  if (!granted) {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(32.dp),
      ) {
        Text(
          "Jonaki AI needs the camera to take a photo. Pictures stay on this phone.",
          color = Color.White,
          textAlign = TextAlign.Center,
          style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.size(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          TextButton(onClick = onClose) { Text("Cancel", color = Color.White) }
          Button(onClick = { ask.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
        }
      }
    }
    return
  }

  val previewView = remember {
    PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
  }
  val capture = remember {
    ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
  }
  val worker = remember { Executors.newSingleThreadExecutor() }
  val main = remember { ContextCompat.getMainExecutor(context) }
  var lens by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
  var busy by remember { mutableStateOf(false) }
  var error by remember { mutableStateOf<String?>(null) }
  // The camera in use, and the zoom range it actually supports. The range is read from the bound
  // camera: a front lens or a fixed-focus sensor may not zoom at all, and the slider must not offer
  // a zoom the hardware will refuse.
  var camera by remember { mutableStateOf<Camera?>(null) }
  var zoom by remember { mutableStateOf(1f) }
  var minZoom by remember { mutableStateOf(1f) }
  var maxZoom by remember { mutableStateOf(1f) }

  // Apply zoom to the camera, not to the picture: this is the sensor's own zoom, so the captured
  // photo is what the preview showed at full resolution rather than a cropped, softer copy.
  fun applyZoom(to: Float) {
    val c = camera ?: return
    val target = to.coerceIn(minZoom, maxZoom)
    c.cameraControl.setZoomRatio(target)
    zoom = target
  }

  DisposableEffect(lifecycleOwner, lens) {
    val future = ProcessCameraProvider.getInstance(context)
    var provider: ProcessCameraProvider? = null
    future.addListener({
      runCatching {
        provider = future.get()
        val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
        capture.targetRotation = previewView.display?.rotation ?: Surface.ROTATION_0
        provider!!.unbindAll()
        val bound = provider!!.bindToLifecycle(
          lifecycleOwner,
          CameraSelector.Builder().requireLensFacing(lens).build(),
          preview,
          capture,
        )
        camera = bound
        // Read the real zoom range this camera exposes. 1.0 is the sensor's native field of view;
        // a lens that cannot zoom reports min == max == 1.0, and the control is then hidden rather
        // than offering a zoom the hardware would refuse.
        val state = bound.cameraInfo.zoomState.value
        minZoom = state?.minZoomRatio ?: 1f
        maxZoom = state?.maxZoomRatio ?: 1f
        // Start at the sensor's native view (1x), clamped to whatever this lens actually allows.
        val native = 1f.coerceIn(minZoom, maxZoom)
        zoom = native
        runCatching { bound.cameraControl.setZoomRatio(native) }
      }.onFailure { error = "The camera could not start: ${it.message}" }
    }, main)
    onDispose { runCatching { provider?.unbindAll() } }
  }

  fun shoot() {
    if (busy) return
    busy = true
    error = null
    // Read the rotation at the moment of the shot, not once at bind: the screen is locked while the
    // camera is open, but the device may have been held sideways when it opened.
    capture.targetRotation = previewView.display?.rotation ?: Surface.ROTATION_0
    capture.takePicture(worker, object : ImageCapture.OnImageCapturedCallback() {
      override fun onCaptureSuccess(image: ImageProxy) {
        val rotation = image.imageInfo.rotationDegrees
        val jpeg = image.planes.first().buffer.let { buf ->
          ByteArray(buf.remaining()).also { buf.get(it) }
        }
        image.close()
        val bitmap = runCatching { decodePhoto(jpeg, rotation) }.getOrNull()
        main.execute {
          busy = false
          if (bitmap != null) onPhoto(bitmap) else error = "The photo could not be read. Try again."
        }
      }

      override fun onError(exc: ImageCaptureException) {
        main.execute {
          busy = false
          error = exc.message ?: "The camera failed. Try again."
        }
      }
    })
  }

  Box(Modifier.fillMaxSize().background(Color.Black)) {
    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
    // Pinch to zoom, the same gesture as any camera app. The multiplier is applied to the ratio in
    // use, so pinching out and back in returns to where it started instead of drifting.
    Box(
      Modifier
        .fillMaxSize()
        .pointerInput(camera, minZoom, maxZoom) {
          detectTransformGestures { _, _, gestureZoom, _ ->
            if (camera == null || maxZoom <= minZoom) return@detectTransformGestures
            applyZoom(zoom * gestureZoom)
          }
        },
    )
    IconButton(
      onClick = onClose,
      modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp),
    ) { Icon(Icons.Rounded.Close, "Close the camera", tint = Color.White) }

    // The zoom control only appears when this lens can actually zoom. It shows the lens's real range
    // at each end and the current ratio in the middle, so the number on screen is the zoom in use.
    if (maxZoom > minZoom) {
      Column(
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .navigationBarsPadding()
          .padding(bottom = 118.dp)
          .fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Text(
          "${"%.1f".format(zoom)}×",
          color = Color.White,
          style = MaterialTheme.typography.labelLarge,
        )
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 36.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            "${"%.1f".format(minZoom)}×",
            color = Color.White.copy(alpha = 0.7f),
            style = MaterialTheme.typography.labelSmall,
          )
          Slider(
            value = zoom,
            onValueChange = ::applyZoom,
            valueRange = minZoom..maxZoom,
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
          )
          Text(
            "${"%.1f".format(maxZoom)}×",
            color = Color.White.copy(alpha = 0.7f),
            style = MaterialTheme.typography.labelSmall,
          )
        }
      }
    }

    if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)

    Column(
      modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      error?.let {
        Text(it, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp))
      }
      Row(
        horizontalArrangement = Arrangement.spacedBy(36.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Spacer(Modifier.size(56.dp))
        FilledIconButton(
          onClick = ::shoot,
          enabled = !busy,
          shape = CircleShape,
          modifier = Modifier.size(76.dp),
          colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = Color.White,
            contentColor = Color.Black,
          ),
        ) { Icon(Icons.Rounded.PhotoCamera, "Take the photo", Modifier.size(32.dp)) }
        IconButton(
          onClick = { lens = if (lens == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK },
          modifier = Modifier.size(56.dp),
        ) { Icon(Icons.Rounded.Cameraswitch, "Switch camera", tint = Color.White) }
      }
    }
  }
}

/** JPEG from the camera -> a small, upright bitmap (Gemma looks at 1024 px; bigger only costs memory). */
private fun decodePhoto(jpeg: ByteArray, rotation: Int): Bitmap? {
  val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
  BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
  if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
  var sample = 1
  while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
  val options = BitmapFactory.Options().apply { inSampleSize = sample }
  val raw = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options) ?: return null

  val longest = maxOf(raw.width, raw.height)
  val scaled = if (longest > MAX_SIDE) {
    val s = MAX_SIDE.toFloat() / longest
    Bitmap.createScaledBitmap(raw, (raw.width * s).toInt().coerceAtLeast(1), (raw.height * s).toInt().coerceAtLeast(1), true)
      .also { if (it !== raw) raw.recycle() }
  } else raw

  if (rotation == 0) return scaled
  val turned = Bitmap.createBitmap(
    scaled, 0, 0, scaled.width, scaled.height,
    Matrix().apply { postRotate(rotation.toFloat()) }, true,
  )
  if (turned !== scaled) scaled.recycle()
  return turned
}

private const val MAX_SIDE = 1024
