package com.nghiastudio.audioeditor

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.nghiastudio.audioeditor.audio.NativeAudioEngine
import com.nghiastudio.audioeditor.ui.record.WaveformView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : AppCompatActivity() {

    private val sampleRate = 44100
    private val channelConfig = AudioFormat.CHANNEL_IN_MONO
    private val audioFormat = AudioFormat.ENCODING_PCM_16BIT

    private lateinit var nativeEngine: NativeAudioEngine
    private lateinit var waveformView: WaveformView
    private lateinit var statusText: TextView
    private lateinit var lastFileText: TextView
    private lateinit var btnStart: Button
    private lateinit var btnPause: Button
    private lateinit var btnStopSave: Button
    private lateinit var btnPlayLast: Button

    private var audioRecord: AudioRecord? = null
    private var recordingThread: Thread? = null
    private var mediaPlayer: MediaPlayer? = null

    private val isRecording = AtomicBoolean(false)
    private val isPaused = AtomicBoolean(false)
    private var currentOutputFile: File? = null
    private var lastSavedFile: File? = null

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startRecordingInternal()
        } else {
            statusText.text = "Trạng thái: Cần cấp quyền Micro để ghi âm."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        nativeEngine = NativeAudioEngine()
        waveformView = findViewById(R.id.waveformView)
        statusText = findViewById(R.id.statusText)
        lastFileText = findViewById(R.id.lastFileText)
        btnStart = findViewById(R.id.btnStart)
        btnPause = findViewById(R.id.btnPause)
        btnStopSave = findViewById(R.id.btnStopSave)
        btnPlayLast = findViewById(R.id.btnPlayLast)

        btnStart.setOnClickListener {
            if (isRecording.get()) return@setOnClickListener
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                startRecordingInternal()
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }

        btnPause.setOnClickListener {
            if (!isRecording.get()) return@setOnClickListener
            val nextPause = !isPaused.get()
            isPaused.set(nextPause)
            btnPause.text = if (nextPause) "Tiếp tục" else "Tạm dừng"
            statusText.text = if (nextPause) {
                "Trạng thái: Đã tạm dừng ghi âm"
            } else {
                "Trạng thái: Đang ghi âm..."
            }
        }

        btnStopSave.setOnClickListener {
            stopAndSaveRecording()
        }

        btnPlayLast.setOnClickListener {
            playLastSavedFile()
        }

        updateButtonsState(recording = false, hasSaved = false)
    }

    private fun startRecordingInternal() {
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
        if (minBuf <= 0) {
            statusText.text = "Trạng thái: Thiết bị không hỗ trợ cấu hình ghi âm này."
            return
        }

        val recordingsDir = File(filesDir, "recordings").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(recordingsDir, "nghia_studio_$stamp.wav")
        currentOutputFile = outFile

        val startedNative = nativeEngine.nativeStartWav(outFile.absolutePath, sampleRate, 1)
        if (!startedNative) {
            statusText.text = "Trạng thái: Không thể khởi tạo tệp WAV an toàn."
            return
        }

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            channelConfig,
            audioFormat,
            minBuf * 2
        )

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            nativeEngine.nativeFlushAndStopWav()
            statusText.text = "Trạng thái: Không thể mở bộ ghi âm hệ thống."
            return
        }

        audioRecord = recorder
        isRecording.set(true)
        isPaused.set(false)
        waveformView.clearWave()
        recorder.startRecording()
        updateButtonsState(recording = true, hasSaved = lastSavedFile != null)
        statusText.text = "Trạng thái: Đang ghi âm (44.1kHz PCM 16-bit)"

        recordingThread = Thread {
            val buffer = ShortArray(1024)
            while (isRecording.get()) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read > 0 && !isPaused.get()) {
                    val peak = nativeEngine.nativeWritePcm16AndGetPeak(buffer, read)
                    waveformView.addPeak(peak)
                }
            }
        }.apply { start() }
    }

    private fun stopAndSaveRecording() {
        if (!isRecording.get()) return
        isRecording.set(false)
        isPaused.set(false)

        try {
            recordingThread?.join(1500)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        recordingThread = null

        audioRecord?.apply {
            try {
                stop()
            } catch (_: IllegalStateException) {
            }
            release()
        }
        audioRecord = null

        nativeEngine.nativeFlushAndStopWav()

        val saved = currentOutputFile
        if (saved != null && saved.exists()) {
            lastSavedFile = saved
            lastFileText.text = "Bản ghi đã lưu: ${saved.name} (${saved.length()} bytes)"
            statusText.text = "Trạng thái: Đã lưu WAV an toàn"
        } else {
            statusText.text = "Trạng thái: Dừng ghi âm"
        }

        updateButtonsState(recording = false, hasSaved = lastSavedFile != null)
    }

    private fun playLastSavedFile() {
        val file = lastSavedFile ?: return
        if (!file.exists()) return
        mediaPlayer?.release()
        mediaPlayer = MediaPlayer().apply {
            setDataSource(file.absolutePath)
            prepare()
            start()
            statusText.text = "Trạng thái: Đang phát lại ${file.name}"
            setOnCompletionListener {
                statusText.text = "Trạng thái: Phát xong bản ghi"
            }
        }
    }

    private fun updateButtonsState(recording: Boolean, hasSaved: Boolean) {
        btnStart.isEnabled = !recording
        btnPause.isEnabled = recording
        btnPause.text = "Tạm dừng"
        btnStopSave.isEnabled = recording
        btnPlayLast.isEnabled = !recording && hasSaved
    }

    override fun onDestroy() {
        if (isRecording.get()) {
            stopAndSaveRecording()
        }
        mediaPlayer?.release()
        mediaPlayer = null
        super.onDestroy()
    }
}
