package com.hejitech.toddlercam.app.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.*
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.hejitech.toddlercam.core.CameraCaptureMode
import com.hejitech.toddlercam.core.CameraPosition
import com.hejitech.toddlercam.core.FaceEmojiType
import com.hejitech.toddlercam.core.ToddlerState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

data class CapturedKeepsakePhoto(
    val uri: Uri?,
    val bitmap: Bitmap,
    val thumbnailBytes: ByteArray,
    val timestamp: Long = System.currentTimeMillis()
)

class DualCameraManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private val _state = MutableStateFlow(ToddlerState())
    val state: StateFlow<ToddlerState> = _state.asStateFlow()

    private val _latestPhoto = MutableStateFlow<CapturedKeepsakePhoto?>(null)
    val latestPhoto: StateFlow<CapturedKeepsakePhoto?> = _latestPhoto.asStateFlow()

    private val _latestVideoUri = MutableStateFlow<Uri?>(null)
    val latestVideoUri: StateFlow<Uri?> = _latestVideoUri.asStateFlow()

    private val _isFlashActive = MutableStateFlow(false)
    val isFlashActive: StateFlow<Boolean> = _isFlashActive.asStateFlow()

    private val _isConcurrentCameraSupported = MutableStateFlow(false)
    val isConcurrentCameraSupported: StateFlow<Boolean> = _isConcurrentCameraSupported.asStateFlow()

    private var cameraProvider: ProcessCameraProvider? = null
    private var primaryImageCapture: ImageCapture? = null
    private var secondaryImageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null

    private var concurrentBackSelector: CameraSelector? = null
    private var concurrentFrontSelector: CameraSelector? = null

    var isDemoMode: Boolean = false
        private set

    private var boundLifecycleOwner: LifecycleOwner? = null
    private var primaryPreviewView: androidx.camera.view.PreviewView? = null
    private var secondaryPreviewView: androidx.camera.view.PreviewView? = null

    init {
        initCameraProvider()
    }

    private fun initCameraProvider() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            try {
                val provider = cameraProviderFuture.get()
                cameraProvider = provider
                val hasBack = provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                val hasFront = provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                isDemoMode = !(hasBack || hasFront)
                detectConcurrentCameras(provider)
            } catch (_: Exception) {
                isDemoMode = true
                _isConcurrentCameraSupported.value = false
            }
            rebindIfReady()
        }, ContextCompat.getMainExecutor(context))
    }

    private fun detectConcurrentCameras(provider: ProcessCameraProvider) {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT)) {
            _isConcurrentCameraSupported.value = false
            return
        }
        var backSel: CameraSelector? = null
        var frontSel: CameraSelector? = null
        for (cameraInfos in provider.availableConcurrentCameraInfos) {
            val back = cameraInfos.firstOrNull { it.lensFacing == CameraSelector.LENS_FACING_BACK }
            val front = cameraInfos.firstOrNull { it.lensFacing == CameraSelector.LENS_FACING_FRONT }
            if (back != null && front != null) {
                backSel = back.cameraSelector
                frontSel = front.cameraSelector
                break
            }
        }
        concurrentBackSelector = backSel
        concurrentFrontSelector = frontSel
        _isConcurrentCameraSupported.value = (backSel != null && frontSel != null)
    }

    fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: androidx.camera.view.PreviewView,
        pipPreviewView: androidx.camera.view.PreviewView? = secondaryPreviewView
    ) {
        boundLifecycleOwner = lifecycleOwner
        primaryPreviewView = previewView
        if (pipPreviewView != null) {
            secondaryPreviewView = pipPreviewView
        }
        rebindIfReady()
    }

    fun attachSecondaryPreview(pipPreviewView: androidx.camera.view.PreviewView?) {
        secondaryPreviewView = pipPreviewView
        rebindIfReady()
    }

    private fun rebindIfReady() {
        val provider = cameraProvider ?: return
        val lifecycleOwner = boundLifecycleOwner ?: return
        val mainPreview = primaryPreviewView ?: return
        if (isDemoMode) return

        // Stop any active video recording before rebinding camera pipelines.
        if (_state.value.isRecordingVideo) {
            stopVideoRecording()
        }

        val isFrontPrimary = _state.value.primaryPosition == CameraPosition.FRONT.rawValue
        val isVideoMode = _state.value.captureMode == CameraCaptureMode.VIDEO.rawValue

        if (!isVideoMode && _isConcurrentCameraSupported.value && secondaryPreviewView != null) {
            val backSel = concurrentBackSelector
            val frontSel = concurrentFrontSelector
            val pipPreview = secondaryPreviewView
            if (backSel != null && frontSel != null && pipPreview != null) {
                if (bindConcurrentPhotoMode(provider, lifecycleOwner, mainPreview, pipPreview, isFrontPrimary, backSel, frontSel)) {
                    return
                }
            }
        }

        bindSingleCameraMode(provider, lifecycleOwner, mainPreview, isFrontPrimary, isVideoMode)
    }

    private fun bindConcurrentPhotoMode(
        provider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        mainPreviewView: androidx.camera.view.PreviewView,
        pipPreviewView: androidx.camera.view.PreviewView,
        isFrontPrimary: Boolean,
        backSelector: CameraSelector,
        frontSelector: CameraSelector
    ): Boolean {
        return try {
            provider.unbindAll()
            videoCapture = null

            val primarySelector = if (isFrontPrimary) frontSelector else backSelector
            val secondarySelector = if (isFrontPrimary) backSelector else frontSelector

            val primaryPreview = Preview.Builder().build().also {
                it.surfaceProvider = mainPreviewView.surfaceProvider
            }
            val secondaryPreview = Preview.Builder().build().also {
                it.surfaceProvider = pipPreviewView.surfaceProvider
            }

            val mainCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()
            val pipCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()

            val primaryGroup = UseCaseGroup.Builder()
                .addUseCase(primaryPreview)
                .addUseCase(mainCapture)
                .build()
            val secondaryGroup = UseCaseGroup.Builder()
                .addUseCase(secondaryPreview)
                .addUseCase(pipCapture)
                .build()

            val primaryConfig = ConcurrentCamera.SingleCameraConfig(primarySelector, primaryGroup, lifecycleOwner)
            val secondaryConfig = ConcurrentCamera.SingleCameraConfig(secondarySelector, secondaryGroup, lifecycleOwner)

            provider.bindToLifecycle(listOf(primaryConfig, secondaryConfig))
            primaryImageCapture = mainCapture
            secondaryImageCapture = pipCapture
            true
        } catch (_: Exception) {
            secondaryImageCapture = null
            false
        }
    }

    private fun bindSingleCameraMode(
        provider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        previewView: androidx.camera.view.PreviewView,
        isFrontPrimary: Boolean,
        isVideoMode: Boolean
    ) {
        try {
            provider.unbindAll()
            secondaryImageCapture = null

            val selector = if (isFrontPrimary) {
                if (provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            } else {
                if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
            }

            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }

            if (isVideoMode) {
                primaryImageCapture = null
                val qualitySelector = QualitySelector.fromOrderedList(
                    listOf(Quality.HD, Quality.SD),
                    FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                )
                val recorder = Recorder.Builder()
                    .setQualitySelector(qualitySelector)
                    .build()
                val vidCap = VideoCapture.withOutput(recorder)
                videoCapture = vidCap
                provider.bindToLifecycle(lifecycleOwner, selector, preview, vidCap)
            } else {
                videoCapture = null
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                primaryImageCapture = capture
                provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
            }
        } catch (_: Exception) {
            isDemoMode = true
        }
    }

    fun swapCameras(lifecycleOwner: LifecycleOwner? = null, previewView: androidx.camera.view.PreviewView? = null) {
        val current = _state.value.primaryPosition
        val next = if (current == CameraPosition.BACK.rawValue) CameraPosition.FRONT.rawValue else CameraPosition.BACK.rawValue
        _state.value = _state.value.copy(primaryPosition = next, timestamp = System.currentTimeMillis())

        if (lifecycleOwner != null && previewView != null) {
            bindCamera(lifecycleOwner, previewView)
        } else {
            rebindIfReady()
        }
    }

    fun toggleToddlerLock(): Boolean {
        val next = !_state.value.isToddlerLocked
        _state.value = _state.value.copy(isToddlerLocked = next, timestamp = System.currentTimeMillis())
        return next
    }

    fun setFaceEmoji(emoji: FaceEmojiType?) {
        _state.value = _state.value.copy(
            activeFaceEmoji = emoji?.rawValue ?: "none",
            timestamp = System.currentTimeMillis()
        )
    }

    fun setCaptureMode(mode: CameraCaptureMode) {
        if (_state.value.captureMode == mode.rawValue) return
        if (_state.value.isRecordingVideo) {
            stopVideoRecording()
        }
        _state.value = _state.value.copy(
            captureMode = mode.rawValue,
            timestamp = System.currentTimeMillis()
        )
        rebindIfReady()
    }

    fun toggleCaptureMode() {
        val next = if (_state.value.captureMode == CameraCaptureMode.PHOTO.rawValue) {
            CameraCaptureMode.VIDEO
        } else {
            CameraCaptureMode.PHOTO
        }
        setCaptureMode(next)
    }

    // MARK: - Video Recording (CameraX VideoCapture)

    fun toggleVideoRecording(onFinished: ((Uri?) -> Unit)? = null) {
        if (_state.value.isRecordingVideo) {
            stopVideoRecording()
        } else {
            startVideoRecording(onFinished)
        }
    }

    @SuppressLint("MissingPermission")
    fun startVideoRecording(onFinished: ((Uri?) -> Unit)? = null) {
        if (_state.value.isRecordingVideo) return
        val vidCap = videoCapture ?: return

        val filename = "ToddlerCam_${System.currentTimeMillis()}.mp4"
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/ToddlerCam")
            }
        }

        val mediaStoreOptions = MediaStoreOutputOptions.Builder(
            context.contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        )
            .setContentValues(contentValues)
            .build()

        val hasAudioPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        var pending = vidCap.output.prepareRecording(context, mediaStoreOptions)
        if (hasAudioPermission) {
            pending = pending.withAudioEnabled()
        }

        activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    _state.value = _state.value.copy(
                        isRecordingVideo = true,
                        videoRecordingDurationSec = 0,
                        timestamp = System.currentTimeMillis()
                    )
                }
                is VideoRecordEvent.Status -> {
                    val secs = event.recordingStats.recordedDurationNanos / 1_000_000_000L
                    if (secs != _state.value.videoRecordingDurationSec) {
                        _state.value = _state.value.copy(videoRecordingDurationSec = secs)
                    }
                }
                is VideoRecordEvent.Finalize -> {
                    activeRecording = null
                    val savedUri = if (!event.hasError()) event.outputResults.outputUri else null
                    if (savedUri != null) {
                        _latestVideoUri.value = savedUri
                    }
                    _state.value = _state.value.copy(
                        isRecordingVideo = false,
                        videoRecordingDurationSec = 0,
                        timestamp = System.currentTimeMillis()
                    )
                    onFinished?.invoke(savedUri)
                }
            }
        }
    }

    fun stopVideoRecording() {
        activeRecording?.stop()
        activeRecording = null
    }

    // MARK: - Photo Capture (Concurrent Dual-Camera or Single-Camera Fallback)

    fun capturePhoto(onCaptured: (CapturedKeepsakePhoto) -> Unit) {
        if (_state.value.captureMode == CameraCaptureMode.VIDEO.rawValue) {
            toggleVideoRecording()
            return
        }

        // Trigger quick flash animation
        scope.launch {
            _isFlashActive.value = true
            delay(120)
            _isFlashActive.value = false
        }

        val mainCapture = primaryImageCapture
        val pipCapture = secondaryImageCapture
        if (mainCapture != null && !isDemoMode) {
            scope.launch(Dispatchers.Default) {
                val mainDeferred = async { takeSingleBitmap(mainCapture) }
                val pipDeferred = pipCapture?.let { async { takeSingleBitmap(it) } }

                val mainBitmap = mainDeferred.await()
                val pipBitmap = pipDeferred?.await()

                if (mainBitmap != null) {
                    val keepsake = generateCompositePhoto(mainBitmap, pipBitmap)
                    val savedUri = savePhotoToMediaStore(keepsake)
                    val finalPhoto = keepsake.copy(uri = savedUri)
                    _latestPhoto.value = finalPhoto
                    _state.value = _state.value.copy(lastPhotoTimestamp = finalPhoto.timestamp)
                    withContext(Dispatchers.Main) {
                        onCaptured(finalPhoto)
                    }
                } else {
                    generateFallbackPhoto(onCaptured)
                }
            }
        } else {
            generateFallbackPhoto(onCaptured)
        }
    }

    private suspend fun takeSingleBitmap(capture: ImageCapture): Bitmap? =
        suspendCancellableCoroutine { cont ->
            capture.takePicture(
                cameraExecutor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val bitmap = try {
                            imageProxyToBitmap(image, image.imageInfo.rotationDegrees)
                        } catch (_: Exception) {
                            null
                        } finally {
                            image.close()
                        }
                        if (cont.isActive) cont.resume(bitmap, onCancellation = null)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        if (cont.isActive) cont.resume(null, onCancellation = null)
                    }
                }
            )
        }

    private fun generateFallbackPhoto(onCaptured: (CapturedKeepsakePhoto) -> Unit) {
        scope.launch(Dispatchers.Default) {
            val simulated = generateSimulatedSceneBitmap()
            val keepsake = generateCompositePhoto(simulated, null)
            val savedUri = savePhotoToMediaStore(keepsake)
            val finalPhoto = keepsake.copy(uri = savedUri)
            _latestPhoto.value = finalPhoto
            _state.value = _state.value.copy(lastPhotoTimestamp = finalPhoto.timestamp)
            withContext(Dispatchers.Main) {
                onCaptured(finalPhoto)
            }
        }
    }

    private fun imageProxyToBitmap(image: ImageProxy, rotationDegrees: Int): Bitmap {
        val buffer = image.planes[0].buffer
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        val original = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        if (rotationDegrees == 0) return original

        val matrix = Matrix()
        matrix.postRotate(rotationDegrees.toFloat())
        return Bitmap.createBitmap(original, 0, 0, original.width, original.height, matrix, true)
    }

    private fun generateSimulatedSceneBitmap(): Bitmap {
        val width = 1200
        val height = 1600
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val shader = LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            intArrayOf(0xFFFFE0B2.toInt(), 0xFFFFCC80.toInt(), 0xFFFFB74D.toInt()),
            null,
            Shader.TileMode.CLAMP
        )
        paint.shader = shader
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null

        paint.color = 0xFFFFFFFF.toInt()
        paint.textSize = 64f
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("📸 ToddlerCam Keepsake", width / 2f, height / 2f - 40f, paint)

        paint.textSize = 36f
        paint.color = 0xFF424242.toInt()
        val dateStr = SimpleDateFormat("EEEE, MMM d, yyyy • h:mm a", Locale.getDefault()).format(Date())
        canvas.drawText(dateStr, width / 2f, height / 2f + 40f, paint)

        return bmp
    }

    private fun generateCompositePhoto(mainPhoto: Bitmap, pipPhoto: Bitmap?): CapturedKeepsakePhoto {
        val outWidth = 1200
        val outHeight = 1600
        val composite = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(composite)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // 1. Draw main photo aspect-fill
        val srcRect = calculateAspectFillRect(mainPhoto.width, mainPhoto.height, outWidth, outHeight)
        canvas.drawBitmap(mainPhoto, srcRect, Rect(0, 0, outWidth, outHeight), paint)

        // 2. Picture-in-Picture window (top right) — real secondary camera when concurrent, else placeholder
        val pipWidth = outWidth * 0.32f
        val pipHeight = pipWidth * 1.33f
        val pipRect = RectF(outWidth - pipWidth - 36f, 50f, outWidth - 36f, 50f + pipHeight)

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55000000
            maskFilter = BlurMaskFilter(16f, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawRoundRect(pipRect, 28f, 28f, shadowPaint)

        canvas.save()
        val path = Path().apply { addRoundRect(pipRect, 28f, 28f, Path.Direction.CW) }
        canvas.clipPath(path)

        if (pipPhoto != null) {
            val pipSrc = calculateAspectFillRect(
                pipPhoto.width,
                pipPhoto.height,
                pipWidth.toInt(),
                pipHeight.toInt()
            )
            canvas.drawBitmap(pipPhoto, pipSrc, pipRect, paint)
        } else {
            val pipFillPaint = Paint().apply { color = 0xFF37474F.toInt() }
            canvas.drawRect(pipRect, pipFillPaint)
            val pipTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 54f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("👶", pipRect.centerX(), pipRect.centerY() + 18f, pipTextPaint)
        }
        canvas.restore()

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFD54F.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 8f
        }
        canvas.drawRoundRect(pipRect, 28f, 28f, borderPaint)

        // 3. Active Face Emoji Overlay
        val currentEmojiRaw = _state.value.activeFaceEmoji
        val emojiType = FaceEmojiType.fromRaw(currentEmojiRaw)
        if (emojiType != null) {
            val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 140f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(emojiType.emoji, outWidth / 2f, 240f, emojiPaint)
        }

        // 4. Cheerful Date watermark at bottom
        val watermarkBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x99000000.toInt()
        }
        val watermarkRect = RectF(36f, outHeight - 110f, outWidth - 36f, outHeight - 36f)
        canvas.drawRoundRect(watermarkRect, 24f, 24f, watermarkBg)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 28f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val dateText = SimpleDateFormat("MMM d, yyyy • h:mm a", Locale.getDefault()).format(Date())
        val label = if (pipPhoto != null) "📸 ToddlerCam Dual Shot" else "📸 ToddlerCam"
        canvas.drawText("$label  •  $dateText", outWidth / 2f, outHeight - 62f, textPaint)

        // Create compressed 200x260 thumbnail for Wear OS
        val thumbBmp = Bitmap.createScaledBitmap(composite, 200, 260, true)
        val thumbStream = ByteArrayOutputStream()
        thumbBmp.compress(Bitmap.CompressFormat.JPEG, 70, thumbStream)
        val thumbBytes = thumbStream.toByteArray()

        return CapturedKeepsakePhoto(
            uri = null,
            bitmap = composite,
            thumbnailBytes = thumbBytes,
            timestamp = System.currentTimeMillis()
        )
    }

    private fun calculateAspectFillRect(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Rect {
        val srcRatio = srcW.toFloat() / srcH.toFloat()
        val dstRatio = dstW.toFloat() / dstH.toFloat()

        return if (srcRatio > dstRatio) {
            val newW = (srcH * dstRatio).toInt()
            val left = (srcW - newW) / 2
            Rect(left, 0, left + newW, srcH)
        } else {
            val newH = (srcW / dstRatio).toInt()
            val top = (srcH - newH) / 2
            Rect(0, top, srcW, top + newH)
        }
    }

    private fun savePhotoToMediaStore(photo: CapturedKeepsakePhoto): Uri? {
        val filename = "ToddlerCam_${System.currentTimeMillis()}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/ToddlerCam")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) {
            resolver.openOutputStream(uri)?.use { stream ->
                photo.bitmap.compress(Bitmap.CompressFormat.JPEG, 92, stream)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
        }
        return uri
    }

    fun release() {
        stopVideoRecording()
        cameraExecutor.shutdown()
        cameraProvider?.unbindAll()
    }
}
