package com.nghiastudio.audioeditor

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Bundle
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.nghiastudio.audioeditor.audio.NativeAudioEngine
import com.nghiastudio.audioeditor.ui.record.WaveformView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private val sampleRate = 44100
    private val channelConfig = AudioFormat.CHANNEL_IN_MONO
    private val audioFormat = AudioFormat.ENCODING_PCM_16BIT

    private lateinit var nativeEngine: NativeAudioEngine
    private lateinit var waveformView: WaveformView
    private lateinit var statusText: TextView
    private lateinit var lastFileText: TextView
    private lateinit var aiStatusText: TextView
    private lateinit var noiseValueText: TextView
    private lateinit var clarityValueText: TextView
    private lateinit var noiseSeekBar: SeekBar
    private lateinit var claritySeekBar: SeekBar
    private lateinit var btnStart: Button
    private lateinit var btnPause: Button
    private lateinit var btnStopSave: Button
    private lateinit var btnPlayLast: Button
    private lateinit var btnAiClean: Button
    private lateinit var btnCompareAB: Button

    private var audioRecord: AudioRecord? = null
    private var recordingThread: Thread? = null
    private var mediaPlayer: MediaPlayer? = null

    private val isRecording = AtomicBoolean(false)
    private val isPaused = AtomicBoolean(false)
    private var currentOutputFile: File? = null
    private var lastSavedFile: File? = null
    private var cleanedFile: File? = null
    private var playCleanedVersion = false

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

        val rootView = findViewById<android.view.View>(R.id.rootScrollView)
        ViewCompat.setOnApplyWindowInsetsListener(rootView) { v, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = sysBars.top + 16, bottom = sysBars.bottom + 20)
            insets
        }

        nativeEngine = NativeAudioEngine()
        waveformView = findViewById(R.id.waveformView)
        statusText = findViewById(R.id.statusText)
        lastFileText = findViewById(R.id.lastFileText)
        aiStatusText = findViewById(R.id.aiStatusText)
        noiseValueText = findViewById(R.id.noiseValueText)
        clarityValueText = findViewById(R.id.clarityValueText)
        noiseSeekBar = findViewById(R.id.noiseSeekBar)
        claritySeekBar = findViewById(R.id.claritySeekBar)
        btnStart = findViewById(R.id.btnStart)
        btnPause = findViewById(R.id.btnPause)
        btnStopSave = findViewById(R.id.btnStopSave)
        btnPlayLast = findViewById(R.id.btnPlayLast)
        btnAiClean = findViewById(R.id.btnAiClean)
        btnCompareAB = findViewById(R.id.btnCompareAB)

        val modelFile = File(filesDir, "models/deepfilternet3.onnx")
        val modelLoaded = nativeEngine.nativeLoadAiModel(modelFile.absolutePath)
        aiStatusText.text = if (modelLoaded) {
            "AI Lọc ồn: Đã nạp mô hình (${modelFile.name}) + C++ DSP sẵn sàng"
        } else {
            "AI Lọc ồn: Đang dùng C++ Offline Denoiser (lọc ồn nền/tiếng ù/rõ giọng)"
        }

        noiseSeekBar.progress = 75
        claritySeekBar.progress = 65
        updateSliderLabels()

        val seekListener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                updateSliderLabels()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        }
        noiseSeekBar.setOnSeekBarChangeListener(seekListener)
        claritySeekBar.setOnSeekBarChangeListener(seekListener)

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

        btnStopSave.setOnClickListener { stopAndSaveRecording() }
        btnPlayLast.setOnClickListener { playSelectedVersion() }
        btnAiClean.setOnClickListener { runAiCleanOnLastRecording() }
        btnCompareAB.setOnClickListener { toggleBeforeAfter() }

        updateButtonsState(recording = false, hasSaved = false, hasCleaned = false)
    }

    private fun updateSliderLabels() {
        noiseValueText.text = "Mức lọc ồn: ${noiseSeekBar.progress}%"
        clarityValueText.text = "Làm rõ giọng nói: ${claritySeekBar.progress}%"
    }

    private fun startRecordingInternal() {
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
        if (minBuf <= 0) {
            statusText.text = "Trạng thái: Thiết bị không hỗ trợ ghi âm."
            return
        }

        val recordingsDir = File(filesDir, "recordings").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(recordingsDir, "nghia_studio_$stamp.wav")
        currentOutputFile = outFile

        if (!nativeEngine.nativeStartWav(outFile.absolutePath, sampleRate, 1)) {
            statusText.text = "Trạng thái: Không thể khởi tạo tệp WAV."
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
            statusText.text = "Trạng thái: Không thể mở bộ ghi âm."
            return
        }

        audioRecord = recorder
        isRecording.set(true)
        isPaused.set(false)
        waveformView.clearWave()
        recorder.startRecording()
        updateButtonsState(recording = true, hasSaved = lastSavedFile != null, hasCleaned = cleanedFile != null)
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
            try { stop() } catch (_: IllegalStateException) {}
            release()
        }
        audioRecord = null

        nativeEngine.nativeFlushAndStopWav()

        val saved = currentOutputFile
        if (saved != null && saved.exists()) {
            lastSavedFile = saved
            cleanedFile = null
            playCleanedVersion = false
            btnCompareAB.text = "So sánh: GỐC (A)"
            lastFileText.text = "Bản gốc: ${saved.name} (${saved.length()} bytes)"
            statusText.text = "Trạng thái: Đã lưu WAV an toàn"
        } else {
            statusText.text = "Trạng thái: Dừng ghi âm"
        }

        updateButtonsState(recording = false, hasSaved = lastSavedFile != null, hasCleaned = false)
    }

    private fun runAiCleanOnLastRecording() {
        val src = lastSavedFile
        if (src == null || !src.exists()) {
            aiStatusText.text = "AI Lọc ồn: Hãy ghi âm và lưu WAV trước khi bấm AI CLEAN."
            return
        }

        btnAiClean.isEnabled = false
        aiStatusText.text = "AI Lọc ồn: Đang xử lý lọc tiếng ồn ngoại tuyến..."

        val outDir = File(filesDir, "cleaned").apply { mkdirs() }
        val outFile = File(outDir, src.nameWithoutExtension + "_ai_clean.wav")
        val nr = noiseSeekBar.progress / 100f
        val clarity = claritySeekBar.progress / 100f

        thread(start = true) {
            val code = nativeEngine.nativeRunAiCleanWav(
                src.absolutePath,
                outFile.absolutePath,
                nr,
                clarity
            )
            runOnUiThread {
                btnAiClean.isEnabled = true
                if (code > 0 && outFile.exists()) {
                    cleanedFile = outFile
                    playCleanedVersion = true
                    btnCompareAB.text = "So sánh: SAU LỌC (B)"
                    aiStatusText.text = "AI Lọc ồn: Hoàn tất -> ${outFile.name} (${outFile.length()} bytes)"
                    updateButtonsState(recording = false, hasSaved = true, hasCleaned = true)
                } else {
                    aiStatusText.text = "AI Lọc ồn: Không thể xử lý tệp WAV."
                }
            }
        }
    }

    private fun toggleBeforeAfter() {
        val cleaned = cleanedFile
        if (cleaned == null || !cleaned.exists()) {
            aiStatusText.text = "So sánh: Chưa có bản đã lọc. Hãy bấm AI CLEAN trước."
            return
        }
        playCleanedVersion = !playCleanedVersion
        if (playCleanedVersion) {
            btnCompareAB.text = "So sánh: SAU LỌC (B)"
            aiStatusText.text = "Đang chọn nghe bản SAU LỌC: ${cleaned.name}"
        } else {
            btnCompareAB.text = "So sánh: GỐC (A)"
            aiStatusText.text = "Đang chọn nghe bản GỐC: ${lastSavedFile?.name ?: ""}"
        }
    }

    private fun playSelectedVersion() {
        val target = if (playCleanedVersion && cleanedFile?.exists() == true) {
            cleanedFile
        } else {
            lastSavedFile
        }
        if (target == null || !target.exists()) return

        mediaPlayer?.release()
        mediaPlayer = MediaPlayer().apply {
            setDataSource(target.absolutePath)
            prepare()
            start()
            val label = if (target == cleanedFile) "SAU LỌC (B)" else "GỐC (A)"
            statusText.text = "Trạng thái: Đang phát [$label]${target.name}"
            setOnCompletionListener {
                statusText.text = "Trạng thái: Phát xong [$label]"
            }
        }
    }

    private fun updateButtonsState(recording: Boolean, hasSaved: Boolean, hasCleaned: Boolean) {
        btnStart.isEnabled = !recording
        btnPause.isEnabled = recording
        btnPause.text = "Tạm dừng"
        btnStopSave.isEnabled = recording
        btnPlayLast.isEnabled = !recording && hasSaved
        btnAiClean.isEnabled = !recording && hasSaved
        btnCompareAB.isEnabled = !recording && hasSaved && hasCleaned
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
