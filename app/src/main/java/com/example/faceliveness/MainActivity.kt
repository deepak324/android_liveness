package com.example.faceliveness

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var tvCameraMode: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvProbability: TextView
    private lateinit var tvThreshold: TextView
    private lateinit var btnSwitchCamera: Button
    private lateinit var btnStartStop: Button
    private lateinit var thresholdSeekBar: SeekBar

    private lateinit var cameraExecutor: ExecutorService
    private var cameraProvider: ProcessCameraProvider? = null
    private var classifier: PadClassifier? = null

    private var useFrontCamera = true
    private var analysisEnabled = true
    private var currentThreshold = ModelConfig.REAL_THRESHOLD
    private var lastAnalysisTime = 0L

    private val isProcessing = AtomicBoolean(false)

    private val requestCameraPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startCamera()
            } else {
                tvStatus.text = "Camera permission is required."
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        previewView = findViewById(R.id.previewView)
        tvCameraMode = findViewById(R.id.tvCameraMode)
        tvStatus = findViewById(R.id.tvStatus)
        tvProbability = findViewById(R.id.tvProbability)
        tvThreshold = findViewById(R.id.tvThreshold)
        btnSwitchCamera = findViewById(R.id.btnSwitchCamera)
        btnStartStop = findViewById(R.id.btnStartStop)
        thresholdSeekBar = findViewById(R.id.thresholdSeekBar)

        cameraExecutor = Executors.newSingleThreadExecutor()

        try {
            classifier = PadClassifier(this)
            tvStatus.text = "Model loaded. Starting camera…"
        } catch (error: Exception) {
            tvStatus.text = "Model loading failed"
            tvProbability.text = error.message ?: "Check the TFLite model asset."
            btnSwitchCamera.isEnabled = false
            btnStartStop.isEnabled = false
            thresholdSeekBar.isEnabled = false
        }

        // SeekBar values 0..90 map to thresholds 0.05..0.95.
        val initialProgress = (
            ((currentThreshold - 0.05f) / 0.01f)
                .toInt()
                .coerceIn(0, 90)
            )
        thresholdSeekBar.progress = initialProgress
        updateThresholdLabel()

        thresholdSeekBar.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    seekBar: SeekBar?,
                    progress: Int,
                    fromUser: Boolean
                ) {
                    currentThreshold = 0.05f + progress * 0.01f
                    updateThresholdLabel()
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            }
        )

        btnSwitchCamera.setOnClickListener {
            useFrontCamera = !useFrontCamera
            updateCameraMode()
            startCamera()
        }

        btnStartStop.setOnClickListener {
            analysisEnabled = !analysisEnabled
            btnStartStop.text = if (analysisEnabled) {
                "Stop analysis"
            } else {
                "Start analysis"
            }
            if (!analysisEnabled) {
                tvStatus.text = "Analysis paused"
            } else {
                tvStatus.text = "Analysing camera frames…"
            }
        }

        updateCameraMode()

        if (classifier != null) {
            if (hasCameraPermission()) {
                startCamera()
            } else {
                requestCameraPermission.launch(Manifest.permission.CAMERA)
            }
        }
    }

    private fun updateThresholdLabel() {
        tvThreshold.text = "Decision threshold: %.2f".format(currentThreshold)
    }

    private fun updateCameraMode() {
        tvCameraMode.text = if (useFrontCamera) {
            "Front camera"
        } else {
            "Back camera"
        }
    }

    private fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun startCamera() {
        if (!hasCameraPermission() || classifier == null) return

        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            try {
                cameraProvider = cameraProviderFuture.get()
                bindCameraUseCases()
            } catch (error: Exception) {
                tvStatus.text = "Camera start failed: ${error.message}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindCameraUseCases() {
        val provider = cameraProvider ?: return

        val preview = Preview.Builder()
            .setTargetRotation(previewView.display.rotation)
            .build()
            .also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }

        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setTargetRotation(previewView.display.rotation)
            .build()

        analysis.setAnalyzer(cameraExecutor) { imageProxy ->
            analyzeFrame(imageProxy)
        }

        val selector = if (useFrontCamera) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }

        try {
            provider.unbindAll()
            provider.bindToLifecycle(
                this,
                selector,
                preview,
                analysis
            )
            tvStatus.text = if (analysisEnabled) {
                "Analysing camera frames…"
            } else {
                "Camera ready. Analysis paused."
            }
        } catch (error: Exception) {
            tvStatus.text = "Unable to bind camera: ${error.message}"
        }
    }

    private fun analyzeFrame(imageProxy: androidx.camera.core.ImageProxy) {
        try {
            if (!analysisEnabled) return

            val now = SystemClock.elapsedRealtime()
            if (now - lastAnalysisTime < ModelConfig.ANALYSIS_INTERVAL_MS) return
            if (!isProcessing.compareAndSet(false, true)) return

            lastAnalysisTime = now

            val bitmap = CameraFrameUtils.imageProxyToUprightBitmap(imageProxy)
            try {
                val probability = classifier?.predictRealProbability(bitmap)
                    ?: return

                runOnUiThread {
                    showPrediction(probability)
                }
            } finally {
                bitmap.recycle()
                isProcessing.set(false)
            }
        } catch (error: Exception) {
            runOnUiThread {
                tvStatus.text = "Frame error: ${error.message}"
            }
            isProcessing.set(false)
        } finally {
            imageProxy.close()
        }
    }

    private fun showPrediction(realProbability: Float) {
        val fakeProbability = 1.0f - realProbability
        val isReal = realProbability >= currentThreshold

        tvStatus.text = if (isReal) {
            "MODEL PREDICTION: REAL"
        } else {
            "MODEL PREDICTION: FAKE"
        }

        tvProbability.text =
            "Real: %.1f%%   |   Fake: %.1f%%".format(
                realProbability * 100f,
                fakeProbability * 100f
            )
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraProvider?.unbindAll()
        cameraExecutor.shutdown()
        classifier?.close()
        classifier = null
    }
}
