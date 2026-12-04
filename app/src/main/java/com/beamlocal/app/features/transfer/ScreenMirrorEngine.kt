package com.beamlocal.app.features.transfer

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.WindowManager
import com.beamlocal.app.core.AppRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

object ScreenMirrorEngine {
    private const val TARGET_MAX_SHORT_SIDE = 540
    private const val MIN_FRAME_INTERVAL_MS = 75L // ~13 FPS over LAN
    private const val JPEG_QUALITY = 68
    private const val PC_DISCONNECT_TIMEOUT_MS = 16_000L

    private val _isMirroring = MutableStateFlow(false)
    val isMirroring: StateFlow<Boolean> = _isMirroring.asStateFlow()

    private val _statusText = MutableStateFlow("")
    val statusText: StateFlow<String> = _statusText.asStateFlow()

    private val frameLock = Object()
    @Volatile
    private var latestJpeg: ByteArray? = null
    private val frameSeq = AtomicLong(0L)
    private val activeViewers = AtomicInteger(0)

    private var appContextRef: Context? = null
    private var projection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var reusePaddedBitmap: Bitmap? = null
    private var lastEncodeMs: Long = 0L
    private var startedAtMs: Long = 0L
    private var sawPcDuringSession: Boolean = false

    private val watchdogRunnable = object : Runnable {
        override fun run() {
            if (!_isMirroring.value) return
            val server = AppRegistry.serverState.value
            if (!server.isRunning || server.isWaitingForNetwork) {
                stop(appContextRef, "PC Link disconnected")
                return
            }
            val now = System.currentTimeMillis()
            val lastPc = AppRegistry.lastPcActivityMs
            if (lastPc >= startedAtMs) {
                sawPcDuringSession = true
            }
            if (sawPcDuringSession && activeViewers.get() <= 0 && (now - lastPc) > PC_DISCONNECT_TIMEOUT_MS) {
                stop(appContextRef, "PC disconnected")
                return
            }
            captureHandler?.postDelayed(this, 3000L)
        }
    }

    @Synchronized
    fun start(context: Context, resultCode: Int, data: Intent): Boolean {
        stopInternal(stopService = false, reason = "")
        val app = context.applicationContext
        appContextRef = app

        val mpm = app.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            ?: return false

        val mp = runCatching { mpm.getMediaProjection(resultCode, data) }.getOrNull()
            ?: return false

        val (capW, capH, dpi) = computeCaptureDimensions(app)

        val thread = HandlerThread("GravitonScreenMirror").apply { start() }
        val handler = Handler(thread.looper)

        val cb = object : MediaProjection.Callback() {
            override fun onStop() {
                stop(app, "Screen sharing ended")
            }
        }
        // Mandatory on Android 14+: register callback BEFORE createVirtualDisplay
        mp.registerCallback(cb, handler)

        val reader = ImageReader.newInstance(capW, capH, PixelFormat.RGBA_8888, 2)
        reader.setOnImageAvailableListener({ r ->
            val img = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastEncodeMs < MIN_FRAME_INTERVAL_MS && latestJpeg != null) {
                    return@setOnImageAvailableListener
                }
                val bytes = encodeImageToJpeg(img, capW, capH)
                if (bytes != null && bytes.isNotEmpty()) {
                    lastEncodeMs = now
                    synchronized(frameLock) {
                        latestJpeg = bytes
                        frameSeq.incrementAndGet()
                        frameLock.notifyAll()
                    }
                }
            } catch (_: Exception) {
            } finally {
                runCatching { img.close() }
            }
        }, handler)

        val vd = runCatching {
            mp.createVirtualDisplay(
                "GravitonDropMirror",
                capW,
                capH,
                dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )
        }.getOrNull()

        if (vd == null) {
            runCatching { reader.close() }
            runCatching { mp.unregisterCallback(cb) }
            runCatching { mp.stop() }
            runCatching { thread.quitSafely() }
            return false
        }

        projection = mp
        projectionCallback = cb
        virtualDisplay = vd
        imageReader = reader
        captureThread = thread
        captureHandler = handler
        startedAtMs = System.currentTimeMillis()
        sawPcDuringSession = AppRegistry.lastPcActivityMs > 0L && (startedAtMs - AppRegistry.lastPcActivityMs) < 12_000L
        lastEncodeMs = 0L

        _isMirroring.value = true
        _statusText.value = "Live screen mirror active (${capW}x${capH})"
        AppRegistry.bumpStateVersion()

        handler.postDelayed(watchdogRunnable, 3000L)
        return true
    }

    fun stop(context: Context? = appContextRef, reason: String = "") {
        stopInternal(stopService = true, reason = reason, ctxOverride = context)
    }

    @Synchronized
    private fun stopInternal(stopService: Boolean, reason: String, ctxOverride: Context? = null) {
        val wasRunning = _isMirroring.value || projection != null
        captureHandler?.removeCallbacksAndMessages(null)

        runCatching { virtualDisplay?.release() }
        virtualDisplay = null

        runCatching { imageReader?.setOnImageAvailableListener(null, null) }
        runCatching { imageReader?.close() }
        imageReader = null

        val cb = projectionCallback
        val mp = projection
        projectionCallback = null
        projection = null
        if (mp != null) {
            if (cb != null) runCatching { mp.unregisterCallback(cb) }
            runCatching { mp.stop() }
        }

        runCatching { captureThread?.quitSafely() }
        captureThread = null
        captureHandler = null

        runCatching { reusePaddedBitmap?.recycle() }
        reusePaddedBitmap = null

        synchronized(frameLock) {
            latestJpeg = null
            frameSeq.incrementAndGet()
            frameLock.notifyAll()
        }

        _isMirroring.value = false
        _statusText.value = reason
        if (wasRunning) {
            AppRegistry.bumpStateVersion()
        }

        if (stopService) {
            val ctx = ctxOverride?.applicationContext ?: appContextRef
            if (ctx != null) {
                runCatching {
                    ctx.stopService(Intent(ctx, ScreenMirrorService::class.java))
                }
            }
        }
    }

    fun registerViewer() {
        activeViewers.incrementAndGet()
        sawPcDuringSession = true
        AppRegistry.touchPcActivity()
    }

    fun unregisterViewer() {
        val left = activeViewers.decrementAndGet()
        if (left < 0) activeViewers.set(0)
    }

    fun currentFrame(): ByteArray? = latestJpeg

    fun awaitNextFrame(lastSeq: Long, timeoutMs: Long = 1500L): Pair<Long, ByteArray?> {
        synchronized(frameLock) {
            if (!_isMirroring.value) return frameSeq.get() to null
            if (frameSeq.get() == lastSeq || latestJpeg == null) {
                runCatching { frameLock.wait(timeoutMs) }
            }
            if (!_isMirroring.value) return frameSeq.get() to null
            return frameSeq.get() to latestJpeg
        }
    }

    private fun computeCaptureDimensions(context: Context): Triple<Int, Int, Int> {
        val dm = context.resources.displayMetrics
        var rawW = dm.widthPixels.coerceAtLeast(360)
        var rawH = dm.heightPixels.coerceAtLeast(640)
        val dpi = dm.densityDpi.coerceIn(120, 480)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                val bounds = wm?.currentWindowMetrics?.bounds
                if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                    rawW = bounds.width()
                    rawH = bounds.height()
                }
            }
        }

        val shortSide = minOf(rawW, rawH)
        val scale = if (shortSide > TARGET_MAX_SHORT_SIDE) {
            TARGET_MAX_SHORT_SIDE.toFloat() / shortSide.toFloat()
        } else 1f

        val w = ((rawW * scale).toInt() and 1.inv()).coerceAtLeast(240)
        val h = ((rawH * scale).toInt() and 1.inv()).coerceAtLeast(240)
        return Triple(w, h, dpi)
    }

    private fun encodeImageToJpeg(image: android.media.Image, width: Int, height: Int): ByteArray? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer ?: return null
        val pixelStride = plane.pixelStride.coerceAtLeast(4)
        val rowStride = plane.rowStride
        val rowPadding = (rowStride - pixelStride * width).coerceAtLeast(0)
        val paddedWidth = width + rowPadding / pixelStride

        var padded = reusePaddedBitmap
        if (padded == null || padded.isRecycled || padded.width != paddedWidth || padded.height != height) {
            runCatching { padded?.recycle() }
            padded = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
            reusePaddedBitmap = padded
        }

        buffer.rewind()
        padded.copyPixelsFromBuffer(buffer)

        val out = ByteArrayOutputStream(32 * 1024)
        if (paddedWidth == width) {
            padded.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        } else {
            val cropped = Bitmap.createBitmap(padded, 0, 0, width, height)
            try {
                cropped.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            } finally {
                runCatching { cropped.recycle() }
            }
        }
        return out.toByteArray()
    }
}