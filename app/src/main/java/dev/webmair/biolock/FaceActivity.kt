package dev.webmair.biolock

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.Bundle
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import dev.webmair.biolock.databinding.ActivityFaceBinding
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.sign

/**
 * NADRA-style guided face capture:
 *  1) ALIGN  — bring the face into the oval: centered, right distance, good light, looking straight.
 *  2) TURN1/TURN2 — a quick liveness check: turn the head to one side, then the other.
 *  3) HOLD   — look straight and hold still; then the signature is captured.
 */
class FaceActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_EMBEDDING = "embedding"
        private const val TAG = "FaceActivity"

        // Tunable gates
        private const val CENTER_TOL = 0.16f
        private const val SIZE_MIN = 0.42f
        private const val SIZE_MAX = 0.80f
        private const val POSE_TOL = 15f      // degrees for "looking straight"
        private const val TURN_ANGLE = 20f    // degrees to count as a head turn
        private const val DARK = 60
        private const val BRIGHT = 208
        private const val ALIGN_FRAMES = 5
        private const val HOLD_FRAMES = 6
    }

    private enum class Stage { ALIGN, TURN1, TURN2, HOLD }

    private lateinit var binding: ActivityFaceBinding
    private lateinit var faceNet: FaceNet
    private val cameraExecutor = Executors.newSingleThreadExecutor()

    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setMinFaceSize(0.2f)
            .build()
    )

    @Volatile private var stage = Stage.ALIGN
    @Volatile private var alignCount = 0
    @Volatile private var holdCount = 0
    @Volatile private var turnSign = 0f
    @Volatile private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityFaceBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.titleView.text = intent.getStringExtra(EXTRA_TITLE) ?: "Face verification"
        try {
            faceNet = FaceNet(this)
        } catch (e: Exception) {
            finishWith(null, "Face model failed to load: ${e.message}")
            return
        }
        startCamera()
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(binding.previewView.surfaceProvider)
            }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(cameraExecutor) { proxy -> analyze(proxy) }
            try {
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis)
            } catch (e: Exception) {
                finishWith(null, "Camera failed: ${e.message}")
            }
        }, androidx.core.content.ContextCompat.getMainExecutor(this))
    }

    @SuppressLint("UnsafeOptInUsageError")
    @androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
    private fun analyze(proxy: ImageProxy) {
        val media = proxy.image
        if (media == null || done) { proxy.close(); return }
        val rotation = proxy.imageInfo.rotationDegrees
        val rotated = rotation == 90 || rotation == 270
        val uw = if (rotated) proxy.height else proxy.width
        val uh = if (rotated) proxy.width else proxy.height
        val luma = avgCenterLuma(proxy)
        val input = InputImage.fromMediaImage(media, rotation)

        detector.process(input)
            .addOnSuccessListener { faces ->
                if (done) return@addOnSuccessListener
                if (faces.size != 1) {
                    reset()
                    ui(FaceOvalView.RingState.BAD,
                        if (faces.isEmpty()) "Bring your face into the circle" else "Only one face, please",
                        "Good light · no glasses · look straight")
                    proxy.close()
                    return@addOnSuccessListener
                }
                val face = faces[0]
                val box = face.boundingBox
                val cx = box.exactCenterX() / uw
                val cy = box.exactCenterY() / uh
                val sizeRatio = box.width().toFloat() / uw
                val yaw = face.headEulerAngleY
                val pitch = face.headEulerAngleX
                val centered = abs(cx - 0.5f) < CENTER_TOL && abs(cy - 0.5f) < CENTER_TOL
                val front = abs(yaw) < POSE_TOL && abs(pitch) < POSE_TOL

                val capture = step(face, centered, sizeRatio, front, yaw, luma)
                if (capture) {
                    done = true
                    captureAndFinish(proxy, rotation, box)
                } else {
                    proxy.close()
                }
            }
            .addOnFailureListener {
                Log.w(TAG, "detect failed", it)
                proxy.close()
            }
    }

    /** Advances the guided flow. Returns true when it's time to capture. */
    private fun step(
        face: Face, centered: Boolean, sizeRatio: Float, front: Boolean, yaw: Float, luma: Int
    ): Boolean {
        when (stage) {
            Stage.ALIGN -> {
                when {
                    !centered -> { alignCount = 0; ui(FaceOvalView.RingState.BAD, "Center your face in the circle", "Move so your face fills the oval") }
                    sizeRatio < SIZE_MIN -> { alignCount = 0; ui(FaceOvalView.RingState.WARN, "Move a little closer", "Bring the phone nearer") }
                    sizeRatio > SIZE_MAX -> { alignCount = 0; ui(FaceOvalView.RingState.WARN, "Move back a little", "Hold the phone a bit farther") }
                    luma < DARK -> { alignCount = 0; ui(FaceOvalView.RingState.BAD, "Need more light", "Face a window or a light") }
                    luma > BRIGHT -> { alignCount = 0; ui(FaceOvalView.RingState.BAD, "Too bright", "Reduce the light on your face") }
                    !front -> { alignCount = 0; ui(FaceOvalView.RingState.WARN, "Look straight at the camera", "Keep your head level") }
                    else -> {
                        alignCount++
                        ui(FaceOvalView.RingState.GOOD, "Good — hold still", "$alignCount / $ALIGN_FRAMES")
                        if (alignCount >= ALIGN_FRAMES) { stage = Stage.TURN1; ui(FaceOvalView.RingState.WARN, "Slowly turn your head to one side", "Liveness check") }
                    }
                }
            }
            Stage.TURN1 -> {
                if (abs(yaw) > TURN_ANGLE) {
                    turnSign = sign(yaw)
                    stage = Stage.TURN2
                    ui(FaceOvalView.RingState.WARN, "Now turn to the other side", "Almost there")
                } else {
                    ui(FaceOvalView.RingState.WARN, "Slowly turn your head to one side", "Liveness check")
                }
            }
            Stage.TURN2 -> {
                if (abs(yaw) > TURN_ANGLE && sign(yaw) == -turnSign) {
                    stage = Stage.HOLD; holdCount = 0
                    ui(FaceOvalView.RingState.WARN, "Now look straight and hold still", "")
                } else {
                    ui(FaceOvalView.RingState.WARN, "Now turn to the other side", "Almost there")
                }
            }
            Stage.HOLD -> {
                if (centered && sizeRatio in SIZE_MIN..SIZE_MAX && front && luma in DARK..BRIGHT) {
                    holdCount++
                    ui(FaceOvalView.RingState.GOOD, "Capturing… hold still", "$holdCount / $HOLD_FRAMES")
                    if (holdCount >= HOLD_FRAMES) return true
                } else {
                    holdCount = 0
                    ui(FaceOvalView.RingState.WARN, "Look straight and hold still", "")
                }
            }
        }
        return false
    }

    private fun reset() {
        stage = Stage.ALIGN; alignCount = 0; holdCount = 0; turnSign = 0f
    }

    private fun ui(ring: FaceOvalView.RingState, hint: String, sub: String) {
        runOnUiThread {
            binding.ovalView.ringState = ring
            binding.hintView.text = hint
            binding.subHintView.text = sub
        }
    }

    /** Average brightness of the central part of the frame (Y/luma plane). */
    private fun avgCenterLuma(proxy: ImageProxy): Int {
        return try {
            val y = proxy.planes[0]
            val buf = y.buffer
            val rowStride = y.rowStride
            val w = proxy.width
            val h = proxy.height
            val x0 = w / 4; val x1 = w * 3 / 4
            val y0 = h / 4; val y1 = h * 3 / 4
            var sum = 0L; var count = 0
            var row = y0
            while (row < y1) {
                var col = x0
                val base = row * rowStride
                while (col < x1) {
                    sum += (buf.get(base + col).toInt() and 0xFF)
                    count++
                    col += 8
                }
                row += 8
            }
            if (count == 0) 128 else (sum / count).toInt()
        } catch (e: Exception) {
            128
        }
    }

    private fun captureAndFinish(proxy: ImageProxy, rotation: Int, box: Rect) {
        try {
            val full = proxyToBitmap(proxy, rotation)
            val face = cropFace(full, box)
            val embedding = faceNet.embed(face)
            runOnUiThread { finishWith(embedding, null) }
        } catch (e: Exception) {
            runOnUiThread { finishWith(null, "Could not read the face: ${e.message}") }
        } finally {
            proxy.close()
        }
    }

    private fun cropFace(src: Bitmap, box: Rect): Bitmap {
        val margin = (box.width() * 0.2f).toInt()
        val left = (box.left - margin).coerceAtLeast(0)
        val top = (box.top - margin).coerceAtLeast(0)
        val right = (box.right + margin).coerceAtMost(src.width)
        val bottom = (box.bottom + margin).coerceAtMost(src.height)
        val w = (right - left).coerceAtLeast(1)
        val h = (bottom - top).coerceAtLeast(1)
        return Bitmap.createBitmap(src, left, top, w, h)
    }

    private fun proxyToBitmap(proxy: ImageProxy, rotation: Int): Bitmap {
        val nv21 = yuv420ToNv21(proxy)
        val yuv = YuvImage(nv21, ImageFormat.NV21, proxy.width, proxy.height, null)
        val out = ByteArrayOutputStream()
        yuv.compressToJpeg(Rect(0, 0, proxy.width, proxy.height), 95, out)
        val bytes = out.toByteArray()
        var bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        if (rotation != 0) {
            val m = Matrix().apply { postRotate(rotation.toFloat()) }
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        return bmp
    }

    private fun yuv420ToNv21(image: ImageProxy): ByteArray {
        val width = image.width
        val height = image.height
        val ySize = width * height
        val nv21 = ByteArray(ySize + 2 * (width / 2) * (height / 2))
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuffer = yPlane.buffer
        val yRowStride = yPlane.rowStride
        var pos = 0
        if (yRowStride == width) {
            yBuffer.get(nv21, 0, ySize); pos = ySize
        } else {
            val rowBytes = ByteArray(yRowStride)
            for (r in 0 until height) {
                yBuffer.position(r * yRowStride)
                yBuffer.get(rowBytes, 0, width)
                System.arraycopy(rowBytes, 0, nv21, pos, width)
                pos += width
            }
        }
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer
        val uRowStride = uPlane.rowStride
        val uPixStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixStride = vPlane.pixelStride
        val cw = width / 2
        val ch = height / 2
        for (r in 0 until ch) {
            for (c in 0 until cw) {
                nv21[pos++] = vBuffer.get(r * vRowStride + c * vPixStride)
                nv21[pos++] = uBuffer.get(r * uRowStride + c * uPixStride)
            }
        }
        return nv21
    }

    private fun finishWith(embedding: FloatArray?, error: String?) {
        val data = Intent()
        if (embedding != null) {
            data.putExtra(EXTRA_EMBEDDING, embedding)
            setResult(Activity.RESULT_OK, data)
        } else {
            data.putExtra("error", error ?: "Unknown error")
            setResult(Activity.RESULT_CANCELED, data)
        }
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
        detector.close()
    }
}
