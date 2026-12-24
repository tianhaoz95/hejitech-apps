package com.hejitech.kiln.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.runtime.Attachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/** Home's "+" asks the conversation's composer to open the attach sheet once it's up. */
object AttachRequest { val open = kotlinx.coroutines.flow.MutableStateFlow(false) }

/**
 * The composer's "+" (decision #48): a sheet like the Claude app's. Recent photos in a row with the
 * camera first, then Photos, Files and Link. Drawn on Origami's paper.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachSheet(
    kiln: Kiln,
    onDismiss: () -> Unit,
    onCamera: () -> Unit,
    onPhotos: () -> Unit,
    onFiles: () -> Unit,
    onLink: () -> Unit,
    onRecent: (Uri) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var allowed by remember { mutableStateOf(canReadPhotos(context)) }
    val recent by produceState(emptyList<Uri>(), allowed) { value = if (allowed) withContext(Dispatchers.IO) { recentPhotos(context, 24) } else emptyList() }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = state,
        containerColor = K.panel, contentColor = K.text, scrimColor = K.scrim.copy(alpha = 0.35f),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(36.dp, 4.dp).clip(CircleShape).background(K.line)) },
    ) {
        Column(Modifier.fillMaxWidth().widthIn(max = 720.dp).align(Alignment.CenterHorizontally).navigationBarsPadding().padding(bottom = 10.dp)) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)) {
                item {
                    Tile(Modifier.clickable { onCamera() }) {
                        Icon(Icons.Outlined.CameraAlt, "Camera", tint = K.text, modifier = Modifier.size(28.dp))
                    }
                }
                if (!allowed) item {
                    Tile(Modifier.clickable { scope.launch { kiln.permissions.ensure(Manifest.permission.READ_MEDIA_IMAGES); allowed = canReadPhotos(context) } }) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Outlined.PhotoLibrary, null, tint = K.dim, modifier = Modifier.size(22.dp))
                            Text("Show recent", color = K.dim, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
                items(recent, key = { it.toString() }) { uri -> Tile(Modifier.clickable { onRecent(uri) }) { Thumb(uri) } }
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(K.line.copy(alpha = 0.7f)))
            Option(Icons.Outlined.CameraAlt, "Camera", "Take a photo", onCamera)
            Option(Icons.Outlined.PhotoLibrary, "Photos", "Choose up to 4", onPhotos)
            Option(Icons.Outlined.AttachFile, "Files", "PDFs, documents, anything: the agent reads them in its workspace", onFiles)
            Option(Icons.Outlined.Link, "Link", "A web page for the agent to look at", onLink)
        }
    }
}

@Composable
private fun Tile(modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.size(84.dp).clip(RoundedCornerShape(14.dp)).background(K.panel2), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun Option(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(K.panel2), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = K.text, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.padding(start = 14.dp).weight(1f)) {
            Text(title, color = K.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(sub, color = K.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Thumb(uri: Uri) {
    val context = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) { runCatching { context.contentResolver.loadThumbnail(uri, Size(240, 240), null).asImageBitmap() }.getOrNull() }
    }
    bmp?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
}

private fun canReadPhotos(context: android.content.Context) =
    context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
        (android.os.Build.VERSION.SDK_INT >= 34 && context.checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED)

private fun recentPhotos(context: android.content.Context, limit: Int): List<Uri> = runCatching {
    val base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val args = android.os.Bundle().apply {
        putStringArray(android.content.ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaStore.Images.Media.DATE_ADDED))
        putInt(android.content.ContentResolver.QUERY_ARG_SORT_DIRECTION, android.content.ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
        putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, limit)
    }
    context.contentResolver.query(base, arrayOf(MediaStore.Images.Media._ID), args, null)?.use { c ->
        buildList { while (c.moveToNext()) add(android.content.ContentUris.withAppendedId(base, c.getLong(0))) }
    }.orEmpty()
}.getOrDefault(emptyList())

/** A link to attach: typed, or the URL on the clipboard, filled in. */
@Composable
fun LinkDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    val context = LocalContext.current
    val clip = remember {
        runCatching {
            context.getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString()
        }.getOrNull()?.let { com.hejitech.kiln.runtime.Attachments.url(it) }.orEmpty()
    }
    var text by remember { mutableStateOf(clip) }
    val url = com.hejitech.kiln.runtime.Attachments.url(text)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().paper(18.dp, K.panel).padding(18.dp)) {
            Text("Attach a link", color = K.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Box(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.5.dp, if (url != null) K.ember else K.line, RoundedCornerShape(12.dp)).padding(12.dp)) {
                if (text.isEmpty()) Text("https://…", color = K.faint, fontSize = 15.sp)
                BasicTextField(
                    text, { text = it }, singleLine = true, textStyle = TextStyle(color = K.text, fontSize = 15.sp), cursorBrush = SolidColor(K.ember),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { url?.let(onAdd) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.End) {
                Text("Cancel", color = K.dim, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onDismiss).padding(horizontal = 14.dp, vertical = 10.dp))
                Spacer(Modifier.width(6.dp))
                Text("Attach", color = if (url != null) K.onEmber else K.faint, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (url != null) K.ember else K.panel2).clickable(enabled = url != null) { url?.let(onAdd) }.padding(horizontal = 16.dp, vertical = 10.dp))
            }
        }
    }
}

/**
 * Origami's own viewfinder: on our image there is no camera app to hand off to. The raw JPEG lands
 * in [dir]; the caller prepares it like a picked photo.
 */
@Composable
fun CameraCapture(dir: File, onShot: (File) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var front by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    val preview = remember { Preview.Builder().build() }
    val view = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    LaunchedEffect(front) {
        val provider = withContext(Dispatchers.IO) { ProcessCameraProvider.getInstance(context).get() }
        provider.unbindAll()
        preview.surfaceProvider = view.surfaceProvider
        runCatching { provider.bindToLifecycle(owner, if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA, preview, capture) }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() } }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView({ view }, Modifier.fillMaxSize())
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().systemBarsPadding().padding(bottom = 28.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Close, "Close", tint = Color.White)
                }
                Box(
                    Modifier.size(76.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape).padding(7.dp).clip(CircleShape)
                        .background(if (busy) Color.White.copy(alpha = 0.5f) else Color.White)
                        .clickable(enabled = !busy) {
                            busy = true
                            val out = File(dir.apply { mkdirs() }, "camera-${System.currentTimeMillis()}.jpg")
                            capture.takePicture(ImageCapture.OutputFileOptions.Builder(out).build(), Executors.newSingleThreadExecutor(),
                                object : ImageCapture.OnImageSavedCallback {
                                    override fun onImageSaved(r: ImageCapture.OutputFileResults) { view.post { onShot(out) } }
                                    override fun onError(e: ImageCaptureException) { view.post { busy = false } }
                                })
                        },
                )
                Box(Modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).clickable { front = !front }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Cameraswitch, "Switch camera", tint = Color.White)
                }
            }
        }
    }
}

/** An attachment waiting in the composer: a photo thumbnail, or a chip with its name; ✕ removes it. */
@Composable
fun AttachmentChip(a: Attachment, onRemove: () -> Unit, photo: @Composable (File) -> Unit) {
    Box {
        when (a) {
            is Attachment.Photo -> photo(a.file)
            is Attachment.Doc, is Attachment.Link -> Row(
                Modifier.height(64.dp).widthIn(max = 220.dp).clip(RoundedCornerShape(10.dp)).background(K.panel2).padding(start = 10.dp, end = 26.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (a is Attachment.Doc) Icons.Outlined.Description else Icons.Outlined.Link, null, tint = K.ember, modifier = Modifier.size(22.dp))
                Column(Modifier.padding(start = 8.dp)) {
                    if (a is Attachment.Doc) {
                        Text(a.name, color = K.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(com.hejitech.kiln.runtime.Attachments.size(a.bytes), color = K.dim, fontSize = 11.sp)
                    } else if (a is Attachment.Link) {
                        val u = Uri.parse(a.url)
                        Text(u.host.orEmpty().removePrefix("www."), color = K.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(u.path.orEmpty().ifEmpty { "/" }, color = K.dim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(3.dp).size(20.dp).clip(RoundedCornerShape(10.dp))
                .background(K.text.copy(alpha = 0.7f)).clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.Close, "Remove", tint = K.panel, modifier = Modifier.size(13.dp)) }
    }
}
