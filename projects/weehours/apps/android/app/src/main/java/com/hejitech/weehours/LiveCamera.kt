package com.hejitech.weehours

import com.hejitech.weehours.core.Permission
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.hejitech.weehours.core.DerivedLog
import com.hejitech.weehours.core.LogEvent
import com.hejitech.weehours.core.Session
import java.io.File
import java.util.UUID

/** The entry that opened [session] (a bottle's start, a nap's start…): where a live card's photos go. */
fun DerivedLog.startEntry(session: Session?): LogEvent? =
    session?.startEvent?.let { id -> all.firstOrNull { it.id == id } }

/**
 * The camera on a live card (an open feed or nap, a running tummy time…): one tap opens the camera
 * and the shot goes on what's going on. The app declares CAMERA, so Android wants it granted before
 * another app may take the picture; without a camera app it falls back to the photo picker.
 */
@Composable
fun LiveCameraButton(model: AppModel, entryIds: List<UUID>, color: Color, modifier: Modifier = Modifier) {
    if (entryIds.isEmpty() || !model.can(Permission.PHOTOS)) return
    val context = LocalContext.current
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val ids by androidx.compose.runtime.rememberUpdatedState(entryIds)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) ids.forEach { model.attachPhotoFromUri(it, uri) }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val uri = pending?.let(Uri::parse)
        pending = null
        if (saved && uri != null) ids.forEach { model.attachPhotoFromUri(it, uri) }
    }
    fun openCamera() {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        pending = uri.toString()
        try {
            camera.launch(uri)
        } catch (_: ActivityNotFoundException) {
            pending = null
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openCamera()
        else picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    IconButton(
        onClick = {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openCamera()
            else permission.launch(Manifest.permission.CAMERA)
        },
        modifier = modifier.size(40.dp).semantics { contentDescription = "Take photo" }
    ) {
        Box(
            modifier = Modifier.size(36.dp).clip(CircleShape).background(color),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.PhotoCamera, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}
