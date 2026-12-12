package com.horizon.camera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.CountDownTimer
import android.util.Log
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null

    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var camera: Camera? = null
    private var isTorchOn = false
    private var timerDurationMillis = 0L
    private var countdownTimer: CountDownTimer? = null

    private lateinit var previewView: PreviewView
    private lateinit var shutter: ImageButton
    private lateinit var torchButton: ImageButton
    private lateinit var countdownText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        previewView = findViewById(R.id.previewView)
        shutter = findViewById(R.id.shutter)
        torchButton = findViewById(R.id.torch)
        countdownText = findViewById(R.id.countdown)

        setupControls()

        if (allPermissionsGranted()) {
            startCamera()
        } else {
            ActivityCompat.requestPermissions(
                this, REQUIRED_PERMISSIONS, REQUEST_CODE_PERMISSIONS
            )
        }
    }

    private fun setupControls() {
        // Mode switch: PHOTO / VIDEO (MaterialButtonToggleGroup)
        findViewById<MaterialButtonToggleGroup>(R.id.modeToggle)
            .addOnButtonCheckedListener { _, checkedId, isChecked ->
                if (!isChecked) return@addOnButtonCheckedListener
                val videoMode = checkedId == R.id.mode_video
                if (recording != null && !videoMode) stopRecording()
                shutter.setBackgroundResource(
                    if (videoMode) R.drawable.shutter_video_bg else R.drawable.shutter_photo_bg
                )
            }

        // Shutter: capture photo or start/stop video
        shutter.setOnClickListener {
            if (isVideoMode()) toggleVideo() else capturePhoto()
        }

        // Flip front/back camera
        findViewById<ImageButton>(R.id.flip).setOnClickListener {
            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
                CameraSelector.LENS_FACING_FRONT
            else
                CameraSelector.LENS_FACING_BACK
            isTorchOn = false
            torchButton.alpha = 0.4f
            startCamera()
        }

        // Torch toggle
        torchButton.alpha = 0.4f
        torchButton.setOnClickListener {
            isTorchOn = !isTorchOn
            camera?.cameraControl?.enableTorch(isTorchOn)
            torchButton.alpha = if (isTorchOn) 1f else 0.4f
        }

        // 3s timer toggle
        val timerButton = findViewById<ImageButton>(R.id.timer)
        timerButton.alpha = 0.4f
        timerButton.setOnClickListener {
            timerDurationMillis = if (timerDurationMillis == 0L) 3000L else 0L
            timerButton.alpha = if (timerDurationMillis > 0) 1f else 0.4f
            Toast.makeText(this, if (timerDurationMillis > 0) "Timer: 3s" else "Timer off", Toast.LENGTH_SHORT).show()
        }
    }

    private fun isVideoMode(): Boolean =
        findViewById<MaterialButtonToggleGroup>(R.id.modeToggle).checkedButtonId == R.id.mode_video

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }

            imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()

            val recorder = Recorder.Builder()
                .setQualitySelector(
                    QualitySelector.from(
                        Quality.HIGHEST,
                        FallbackStrategy.higherQualityOrLowerThan(Quality.SD)
                    )
                )
                .build()
            videoCapture = VideoCapture.withOutput(recorder)

            val selector = CameraSelector.Builder()
                .requireLensFacing(lensFacing)
                .build()

            try {
                cameraProvider.unbindAll()
                camera = cameraProvider.bindToLifecycle(
                    this, selector, preview, imageCapture, videoCapture
                )
            } catch (e: Exception) {
                Log.e(TAG, "Camera bind failed", e)
                Toast.makeText(this, "Camera unavailable", Toast.LENGTH_SHORT).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun capturePhoto() {
        if (timerDurationMillis > 0) {
            startCountdown { doTakePhoto() }
        } else {
            doTakePhoto()
        }
    }

    private fun startCountdown(onFinish: () -> Unit) {
        countdownTimer?.cancel()
        countdownTimer = object : CountDownTimer(timerDurationMillis, 250) {
            override fun onTick(millisUntilFinished: Long) {
                countdownText.text = ((millisUntilFinished + 999) / 1000).toString()
            }

            override fun onFinish() {
                countdownText.text = ""
                onFinish()
            }
        }.start()
    }

    private fun doTakePhoto() {
        val imageCapture = imageCapture ?: return
        val photoFile = File(
            outputDirectory,
            "IMG_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + ".jpg"
        )
        val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()

        imageCapture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    Toast.makeText(baseContext, "Photo saved", Toast.LENGTH_SHORT).show()
                }

                override fun onError(exc: ImageCaptureException) {
                    Log.e(TAG, "Photo capture failed: ${exc.message}", exc)
                    Toast.makeText(baseContext, "Capture failed", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun toggleVideo() {
        if (recording != null) {
            stopRecording()
            return
        }
        val videoCapture = this.videoCapture ?: return
        val videoFile = File(
            outputDirectory,
            "VID_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + ".mp4"
        )

        val pendingRecording = videoCapture.output
            .createPendingRecording(this, FileOutputOptions.Builder(videoFile).build())

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) {
            pendingRecording.withAudioEnabled()
        }

        recording = pendingRecording
            .start(ContextCompat.getMainExecutor(this)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        Toast.makeText(this, "Recording started", Toast.LENGTH_SHORT).show()
                    }
                    is VideoRecordEvent.Finalize -> {
                        recording = null
                        if (!event.hasError()) {
                            Toast.makeText(this, "Video saved", Toast.LENGTH_SHORT).show()
                        } else {
                            Log.e(TAG, "Video error: ${event.error}")
                            Toast.makeText(this, "Recording failed", Toast.LENGTH_SHORT).show()
                        }
                    }
                    else -> {}
                }
            }
    }

    private fun stopRecording() {
        recording?.stop()
        recording = null
    }

    private val outputDirectory: File
        get() = File(filesDir, "Horizon").apply { mkdirs() }

    private fun allPermissionsGranted() = REQUIRED_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CODE_PERMISSIONS) {
            if (allPermissionsGranted()) startCamera() else {
                Toast.makeText(this, "Permissions not granted", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        countdownTimer?.cancel()
        recording?.stop()
    }

    companion object {
        private const val TAG = "HorizonCamera"
        private const val REQUEST_CODE_PERMISSIONS = 10
        private val REQUIRED_PERMISSIONS =
            mutableListOf(
                Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO
            ).apply {
                if (android.os.Build.VERSION.SDK_INT <= android.os.Build.VERSION_CODES.P) {
                    add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
            }.toTypedArray()
    }
}
