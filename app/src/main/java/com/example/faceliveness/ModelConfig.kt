package com.example.faceliveness

object ModelConfig {
    // Must match the notebook model:
    const val INPUT_WIDTH = 224
    const val INPUT_HEIGHT = 224
    const val INPUT_CHANNELS = 3

    // Notebook labels: Fake = 0, Real = 1.
    // The sigmoid output is the probability of Real.
    //
    // IMPORTANT:
    // After running the notebook, replace 0.50f with the selected
    // best_threshold printed in the threshold-selection cell.
    const val REAL_THRESHOLD = 0.50f

    const val MODEL_ASSET_NAME = "face_liveness_model.tflite"
    const val ANALYSIS_INTERVAL_MS = 700L
}
