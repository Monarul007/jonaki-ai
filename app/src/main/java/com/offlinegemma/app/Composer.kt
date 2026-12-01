package com.offlinegemma.app

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.automirrored.rounded.MenuBook

/** The bottom of the chat: attachment previews, the message box, attach, talk and send buttons. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Composer(
  chat: ChatController,
  text: String,
  onText: (String) -> Unit,
  onSend: () -> Unit,
  onTalk: () -> Unit,
  onCamera: () -> Unit,
  sheetOpen: Boolean,
  onSheet: (Boolean) -> Unit,
  focusRequest: Int = 0,
) {
  val context = LocalContext.current
  val focus = remember { FocusRequester() }
  LaunchedEffect(focusRequest) {
    if (focusRequest > 0) runCatching { focus.requestFocus() }
  }

  val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
    uris.forEach { chat.addImage(it) }
    KeepAliveService.end(context)
  }
  val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
    uris.forEach { chat.addFile(it) }
    KeepAliveService.end(context)
  }

  if (sheetOpen) {
    ModalBottomSheet(onDismissRequest = { onSheet(false) }) {
      Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(bottom = 24.dp)) {
        Text("Add to your message", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
        SheetItem(Icons.Rounded.PhotoCamera, "Camera", "Take a photo") {
          onSheet(false)
          // The preview lives in this app. Launching the phone's camera app made MIUI's camera
          // booster SIGKILL us (model included) before the photo came back.
          onCamera()
        }
        SheetItem(Icons.Rounded.PhotoLibrary, "Photos", "Pick pictures or screenshots") {
          onSheet(false)
          KeepAliveService.begin(context, "Choosing photos")
          photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        SheetItem(Icons.Rounded.Description, "Files", "PDF, Word, PowerPoint, Excel, CSV, text, code") {
          onSheet(false)
          KeepAliveService.begin(context, "Choosing a file")
          files.launch(Attachments.DOC_MIME_TYPES)
        }
        val clipImage = remember { clipboardImage(context) }
        SheetItem(
          Icons.Rounded.ContentPaste,
          "Paste screenshot",
          if (clipImage != null) "Use the picture you copied" else "Copy a picture first, then come back",
          enabled = clipImage != null,
        ) {
          onSheet(false)
          clipImage?.let { chat.addImage(it) }
        }
      }
    }
  }

  Surface(color = MaterialTheme.colorScheme.surface) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
      AnimatedVisibility(chat.draft.isNotEmpty() || chat.importing) {
        LazyRow(
          Modifier.fillMaxWidth().padding(top = 8.dp),
          contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          items(chat.draft, key = { it.path }) { a -> DraftChip(a, onRemove = { chat.removeDraft(a) }) }
          if (chat.importing) item { Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp)) } }
        }
      }
      ToolChips(chat)
      Row(
        Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 2.dp, bottom = 10.dp),
        verticalAlignment = Alignment.Bottom,
      ) {
        IconButton(onClick = { onSheet(true) }, modifier = Modifier.size(56.dp), enabled = !chat.busyHere) {
          Icon(Icons.Rounded.Add, "Add photo or file")
        }
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = com.offlinegemma.app.ui.deskCardColor(),
          border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
          modifier = Modifier.weight(1f),
        ) {
          TextField(
            value = text,
            onValueChange = onText,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).focusRequester(focus),
            placeholder = {
              Text(
                when {
                  !chat.ready -> "Jonaki AI is waking up…"
                  // The model is busy: a new question waits for its turn in the queue.
                  chat.busy && !chat.busyHere -> "Answering in another chat… yours will wait its turn"
                  else -> "Ask Jonaki AI anything"
                },
              )
            },
            maxLines = 5,
            colors = TextFieldDefaults.colors(
              focusedContainerColor = Color.Transparent,
              unfocusedContainerColor = Color.Transparent,
              disabledContainerColor = Color.Transparent,
              focusedIndicatorColor = Color.Transparent,
              unfocusedIndicatorColor = Color.Transparent,
              disabledIndicatorColor = Color.Transparent,
            ),
            textStyle = MaterialTheme.typography.bodyLarge,
          )
        }
        Spacer(Modifier.size(8.dp))
        when {
          // This chat's question is waiting for its turn: the button cancels it.
          chat.waitingHere && !chat.busyHere && text.isBlank() -> FilledIconButton(
            onClick = { chat.cancelWaitingHere() },
            modifier = Modifier.size(56.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer),
          ) { Icon(Icons.Rounded.Stop, "Cancel the waiting question") }
          chat.busyHere && text.isBlank() && chat.draft.isEmpty() -> FilledIconButton(
            onClick = { chat.stop() },
            modifier = Modifier.size(56.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer),
          ) { Icon(Icons.Rounded.Stop, "Stop the answer") }
          text.isBlank() && chat.draft.isEmpty() -> Box(
            Modifier.size(56.dp).clip(CircleShape)
              .background(if (chat.ready) com.offlinegemma.app.ui.Brand.aurora else androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.surfaceContainerHigh))
              .clickable(enabled = chat.ready, onClick = onTalk),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              Icons.Rounded.GraphicEq,
              "Talk mode: speak with Jonaki AI",
              tint = if (chat.ready) Color.White else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            )
          }
          else -> FilledIconButton(
            onClick = onSend,
            enabled = chat.canAsk(),
            modifier = Modifier.size(56.dp),
          ) { Icon(Icons.AutoMirrored.Rounded.Send, "Send") }
        }
      }
    }
  }
}

@Composable
private fun SheetItem(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, enabled: Boolean = true, onClick: () -> Unit) {
  ListItem(
    headlineContent = { Text(title, style = MaterialTheme.typography.titleMedium) },
    supportingContent = { Text(body) },
    leadingContent = { com.offlinegemma.app.ui.IconTile(icon, MaterialTheme.colorScheme.primary, size = 44.dp, iconSize = 22.dp) },
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    modifier = Modifier
      .padding(horizontal = 8.dp)
      .clip(MaterialTheme.shapes.medium)
      .clickable(enabled = enabled, onClick = onClick)
      .alpha(if (enabled) 1f else 0.45f),
    tonalElevation = 0.dp,
  )
}

/**
 * What this chat may use, as chips above the message box. Any mix can be on; the choice stays with
 * this chat only, and a new chat starts from the defaults in Settings.
 */
@Composable
private fun ToolChips(chat: ChatController) {
  val t = chat.tools
  val chips = listOf(
    Triple(Icons.Rounded.Language, "Web", t.web) to { on: Boolean -> chat.setTools(t.copy(web = on)) },
    Triple(Icons.AutoMirrored.Rounded.MenuBook, "Study files", t.study) to { on: Boolean -> chat.setTools(t.copy(study = on)) },
    Triple(Icons.Rounded.Build, "Agent", t.agent) to { on: Boolean -> chat.setTools(t.copy(agent = on)) },
    Triple(Icons.Rounded.Psychology, "Think", t.think) to { on: Boolean -> chat.setTools(t.copy(think = on)) },
  )
  LazyRow(
    Modifier.fillMaxWidth().padding(top = 6.dp),
    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    items(chips.size) { i ->
      val (info, set) = chips[i]
      val (icon, label, on) = info
      androidx.compose.material3.FilterChip(
        selected = on,
        onClick = { set(!on) },
        enabled = !chat.busyHere,
        label = { Text(label) },
        leadingIcon = { Icon(icon, null, Modifier.size(16.dp)) },
        // On must read as on at a glance: filled with the accent colour, off stays an outline.
        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
          selectedContainerColor = MaterialTheme.colorScheme.primary,
          selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
          selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
          containerColor = Color.Transparent,
        ),
        border = androidx.compose.material3.FilterChipDefaults.filterChipBorder(
          enabled = !chat.busyHere, selected = on,
          borderColor = MaterialTheme.colorScheme.outlineVariant,
          selectedBorderColor = Color.Transparent,
        ),
        modifier = Modifier.semantics { contentDescription = "$label ${if (on) "on" else "off"}" },
      )
    }
  }
}

private fun clipboardImage(context: Context): Uri? = runCatching {
  val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
  val clip = cm.primaryClip ?: return null
  val desc = clip.description
  (0 until clip.itemCount).firstNotNullOfOrNull { i ->
    clip.getItemAt(i).uri?.takeIf { uri ->
      (0 until desc.mimeTypeCount).any { desc.getMimeType(it).startsWith("image/") } ||
        context.contentResolver.getType(uri)?.startsWith("image/") == true
    }
  }
}.getOrNull()

/** A picture thumbnail or a file chip waiting to be sent, with an × to remove it. */
@Composable
private fun DraftChip(a: Attachment, onRemove: () -> Unit) {
  Box {
    AttachmentView(a, small = true)
    Surface(
      onClick = onRemove,
      shape = CircleShape,
      color = MaterialTheme.colorScheme.inverseSurface,
      contentColor = MaterialTheme.colorScheme.inverseOnSurface,
      modifier = Modifier.align(Alignment.TopEnd).padding(2.dp).size(22.dp),
    ) { Icon(Icons.Rounded.Close, "Remove ${a.name}", Modifier.padding(3.dp)) }
  }
}

/** Shows one attachment: a picture thumbnail, or a chip with the file name. */
@Composable
fun AttachmentView(a: Attachment, small: Boolean = false) {
  when (a.kind) {
    Attachment.Kind.IMAGE -> {
      val bmp = remember(a.path) {
        runCatching {
          val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }
          android.graphics.BitmapFactory.decodeFile(a.path, opts)?.asImageBitmap()
        }.getOrNull()
      }
      if (bmp != null) {
        Image(
          bmp,
          contentDescription = "Picture: ${a.name}",
          contentScale = ContentScale.Crop,
          modifier = Modifier.size(if (small) 64.dp else 160.dp).clip(MaterialTheme.shapes.medium),
        )
      }
    }
    else -> Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
      Row(Modifier.heightIn(min = if (small) 64.dp else 48.dp).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (a.kind == Attachment.Kind.AUDIO) Icons.Rounded.Mic else Icons.Rounded.Description, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        Spacer(Modifier.size(8.dp))
        Column {
          Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge, modifier = Modifier.widthIn(max = 180.dp))
          if (a.kind == Attachment.Kind.DOC) {
            Text("${a.chars} characters", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f))
          }
        }
      }
    }
  }
}
