package com.example.faceliveness

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

class PadClassifier(context: Context) : AutoCloseable {

    private val interpreter: Interpreter

    init {
        val modelBuffer = loadModelFile(context, ModelConfig.MODEL_ASSET_NAME)
        val options = Interpreter.Options().apply {
            setNumThreads(4)
        }
        interpreter = Interpreter(modelBuffer, options)

        val inputShape = interpreter.getInputTensor(0).shape()
        val outputShape = interpreter.getOutputTensor(0).shape()

        require(inputShape.contentEquals(
            intArrayOf(1, 224, 224, 3)
        )) {
            "Unexpected model input shape: ${inputShape.contentToString()}"
        }

        require(outputShape.contentEquals(
            intArrayOf(1, 1)
        )) {
            "Unexpected model output shape: ${outputShape.contentToString()}"
        }

        require(interpreter.getInputTensor(0).dataType().name == "FLOAT32") {
            "Expected FLOAT32 input tensor."
        }
        require(interpreter.getOutputTensor(0).dataType().name == "FLOAT32") {
            "Expected FLOAT32 output tensor."
        }
    }

    @Synchronized
    fun predictRealProbability(bitmap: Bitmap): Float {
        val resized = Bitmap.createScaledBitmap(
            bitmap,
            ModelConfig.INPUT_WIDTH,
            ModelConfig.INPUT_HEIGHT,
            true
        )

        val input = ByteBuffer.allocateDirect(
            1 * ModelConfig.INPUT_WIDTH *
                ModelConfig.INPUT_HEIGHT *
                ModelConfig.INPUT_CHANNELS * 4
        ).order(ByteOrder.nativeOrder())

        val pixels = IntArray(
            ModelConfig.INPUT_WIDTH * ModelConfig.INPUT_HEIGHT
        )
        resized.getPixels(
            pixels,
            0,
            ModelConfig.INPUT_WIDTH,
            0,
            0,
            ModelConfig.INPUT_WIDTH,
            ModelConfig.INPUT_HEIGHT
        )

        // Match tf.keras.applications.mobilenet_v2.preprocess_input:
        // RGB values are mapped from [0,255] to [-1,1].
        for (pixel in pixels) {
            val red = (pixel shr 16) and 0xFF
            val green = (pixel shr 8) and 0xFF
            val blue = pixel and 0xFF

            input.putFloat(red / 127.5f - 1.0f)
            input.putFloat(green / 127.5f - 1.0f)
            input.putFloat(blue / 127.5f - 1.0f)
        }

        input.rewind()

        val output = Array(1) { FloatArray(1) }
        interpreter.run(input, output)

        resized.recycle()
        return output[0][0].coerceIn(0.0f, 1.0f)
    }

    private fun loadModelFile(
        context: Context,
        assetName: String
    ): ByteBuffer {
        val fileDescriptor = context.assets.openFd(assetName)
        FileInputStream(fileDescriptor.fileDescriptor).use { inputStream ->
            val fileChannel = inputStream.channel
            return fileChannel.map(
                FileChannel.MapMode.READ_ONLY,
                fileDescriptor.startOffset,
                fileDescriptor.declaredLength
            )
        }
    }

    override fun close() {
        interpreter.close()
    }
}
