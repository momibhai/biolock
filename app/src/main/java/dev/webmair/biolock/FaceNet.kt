package dev.webmair.biolock

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.sqrt

/**
 * Wraps a MobileFaceNet .tflite model.
 * Input: 112x112 RGB face crop. Output: a 192-float "signature" of the face.
 * Two faces are the same person when their signatures are close (cosine similarity).
 */
class FaceNet(context: Context) {

    companion object {
        const val MODEL_FILE = "mobilefacenet.tflite"
        // Same person if cosine similarity is above this. Tunable.
        const val MATCH_THRESHOLD = 0.55f
    }

    private val interpreter: Interpreter
    private val outputLength: Int
    private val inputSize: Int

    init {
        val options = Interpreter.Options().apply { setNumThreads(4) }
        interpreter = Interpreter(loadModel(context), options)
        val inShape = interpreter.getInputTensor(0).shape()   // [1, H, W, 3]
        inputSize = inShape[1]
        val outShape = interpreter.getOutputTensor(0).shape() // [1, N]
        outputLength = outShape[outShape.size - 1]
    }

    private fun loadModel(context: Context): MappedByteBuffer {
        val afd = context.assets.openFd(MODEL_FILE)
        FileInputStream(afd.fileDescriptor).use { input ->
            val channel = input.channel
            return channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength)
        }
    }

    /** Run the model on a face bitmap and return its normalized signature. */
    fun embed(face: Bitmap): FloatArray {
        val resized = Bitmap.createScaledBitmap(face, inputSize, inputSize, true)
        val input = toBuffer(resized)
        val output = Array(1) { FloatArray(outputLength) }
        interpreter.run(input, output)
        return l2Normalize(output[0])
    }

    private fun toBuffer(bitmap: Bitmap): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(4 * inputSize * inputSize * 3)
        buffer.order(ByteOrder.nativeOrder())
        val pixels = IntArray(inputSize * inputSize)
        bitmap.getPixels(pixels, 0, inputSize, 0, 0, inputSize, inputSize)
        for (p in pixels) {
            val r = (p shr 16 and 0xFF).toFloat()
            val g = (p shr 8 and 0xFF).toFloat()
            val b = (p and 0xFF).toFloat()
            // MobileFaceNet expects values scaled to roughly [-1, 1]
            buffer.putFloat((r - 127.5f) / 128f)
            buffer.putFloat((g - 127.5f) / 128f)
            buffer.putFloat((b - 127.5f) / 128f)
        }
        buffer.rewind()
        return buffer
    }

    private fun l2Normalize(v: FloatArray): FloatArray {
        var sum = 0f
        for (x in v) sum += x * x
        val norm = sqrt(sum.toDouble()).toFloat().coerceAtLeast(1e-10f)
        return FloatArray(v.size) { v[it] / norm }
    }
}

/** Cosine similarity of two normalized signatures (1.0 = identical). */
fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
    if (a.size != b.size) return -1f
    var dot = 0f
    for (i in a.indices) dot += a[i] * b[i]
    return dot
}
