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
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import dev.webmair.biolock.databinding.ActivityFaceBinding
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * Live front-camera screen. Finds the face in real time, and once it is steady,
 * computes its signature and hands it back to MainActivity.
 */
class FaceActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_EMBEDDING = "embedding"
        private const val TAG = "FaceActivity"
        private const val STABLE_FRAMES_NEEDED = 8
    }

    private lateinit var binding: ActivityFaceBinding
    private lateinit var faceNet: FaceNet
    private val cameraExecutor = Executors.newSingleThreadExecutor()

    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setMinFaceSize(0.25f)
            .build()
    )

    @Volatile private var stableCount = 0
    @Volatile private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityFaceBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.titleView.text = intent.getStringExtra(EXTRA_TITLE) ?: "Scan your face"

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

            val selector = CameraSelector.DEFAULT_FRONT_CAMERA

            try {
                provider.unbindAll()
                provider.bindToLifecycle(this, selector, preview, analysis)
            } catch (e: Exception) {
                finishWith(null, "Camera failed: ${e.message}")
            }
        }, androidx.core.content.ContextCompat.getMainExecutor(this))
    }

    @SuppressLint("UnsafeOptInUsageError")
    @androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
    private fun analyze(proxy: ImageProxy) {
        val media = proxy.image
        if (media == null || done) {
            proxy.close()
            return
        }
        val rotation = proxy.imageInfo.rotationDegrees
        val input = InputImage.fromMediaImage(media, rotation)

        detector.process(input)
            .addOnSuccessListener { faces ->
                if (done) return@addOnSuccessListener
                if (faces.size == 1) {
                    stableCount++
                    runOnUiThread { binding.hintView.text = "Hold still… ${stableCount}/$STABLE_FRAMES_NEEDED" }
                    if (stableCount >= STABLE_FRAMES_NEEDED) {
                        done = true
                        val box = faces[0].boundingBox
                        captureAndFinish(proxy, rotation, box)
                        return@addOnSuccessListener
                    }
                } else {
                    stableCount = 0
                    runOnUiThread {
                        binding.hintView.text =
                            if (faces.isEmpty()) "Looking for your face…" else "Only one face, please"
                    }
                }
                proxy.close()
            }
            .addOnFailureListener {
                Log.w(TAG, "detect failed", it)
                proxy.close()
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

    /** Convert a YUV camera frame to an upright RGB bitmap. */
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

        // Y
        val yBuffer = yPlane.buffer
        val yRowStride = yPlane.rowStride
        var pos = 0
        if (yRowStride == width) {
            yBuffer.get(nv21, 0, ySize)
            pos = ySize
        } else {
            val row = ByteArray(yRowStride)
            for (r in 0 until height) {
                yBuffer.position(r * yRowStride)
                yBuffer.get(row, 0, width)
                System.arraycopy(row, 0, nv21, pos, width)
                pos += width
            }
        }

        // VU interleaved for NV21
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
                val vIndex = r * vRowStride + c * vPixStride
                val uIndex = r * uRowStride + c * uPixStride
                nv21[pos++] = vBuffer.get(vIndex)
                nv21[pos++] = uBuffer.get(uIndex)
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
