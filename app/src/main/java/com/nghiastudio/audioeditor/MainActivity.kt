package com.nghiastudio.audioeditor

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.app.AlertDialog
import android.widget.EditText
import android.widget.LinearLayout
import android.os.Environment
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import android.widget.Toast
import android.content.ContentValues
import android.provider.MediaStore
import android.os.Build
import android.net.Uri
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
import com.nghiastudio.audioeditor.audio.AudioDecoderHelper
import com.nghiastudio.audioeditor.audio.NativeAudioEngine
import com.nghiastudio.audioeditor.ui.record.WaveformView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.os.Handler
import android.os.Looper
import android.widget.ScrollView
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.provider.OpenableColumns
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : AppCompatActivity() {

    private val sampleRate = 44100
    private val channelConfig = AudioFormat.CHANNEL_IN_MONO
    private val audioFormat = AudioFormat.ENCODING_PCM_16BIT

    private lateinit var nativeEngine: NativeAudioEngine
    private lateinit var waveformView: WaveformView
    private lateinit var statusText: TextView
    private lateinit var lastFileText: TextView
    private lateinit var aiStatusText: TextView
    private lateinit var trackSummaryText: TextView
    private lateinit var dspStatusText: TextView

    private lateinit var noiseValueText: TextView
    private lateinit var clarityValueText: TextView
    private lateinit var voiceVolText: TextView
    private lateinit var bgmVolText: TextView
    private lateinit var bgmOffsetText: TextView
    private lateinit var bgmFadeText: TextView
    private lateinit var eqValueText: TextView
    private lateinit var compValueText: TextView
    private lateinit var deEssValueText: TextView
    private lateinit var limiterValueText: TextView
    private lateinit var buzzValueText: TextView

    private lateinit var noiseSeekBar: SeekBar
    private lateinit var claritySeekBar: SeekBar
    private lateinit var voiceVolSeekBar: SeekBar
    private lateinit var bgmVolSeekBar: SeekBar
    private lateinit var bgmOffsetSeekBar: SeekBar
    private lateinit var bgmFadeSeekBar: SeekBar
    private lateinit var eqSeekBar: SeekBar
    private lateinit var compSeekBar: SeekBar
    private lateinit var deEssSeekBar: SeekBar
    private lateinit var limiterSeekBar: SeekBar
    private lateinit var buzzSeekBar: SeekBar

    private lateinit var btnStart: Button
    private lateinit var btnPause: Button
    private lateinit var btnStopSave: Button
    private lateinit var btnPlayLast: Button
    private lateinit var btnAiClean: Button
    private lateinit var btnCompareAB: Button
    private lateinit var btnPickBgm: Button
    private lateinit var btnMixTracks: Button
    private lateinit var btnPlayMix: Button
    private lateinit var btnToggleDsp: Button
    private lateinit var btnToggleBuzz: Button
    private lateinit var btnApplyDsp: Button
    private lateinit var btnPlayDsp: Button

    private var audioRecord: AudioRecord? = null
    private var recordingThread: Thread? = null
    private var mediaPlayer: MediaPlayer? = null

    private val isRecording = AtomicBoolean(false)
    private val isPaused = AtomicBoolean(false)
    private var currentOutputFile: File? = null
    private var lastSavedFile: File? = null
    private var cleanedFile: File? = null
    private var bgmPcmFile: File? = null
    private var bgmLabel: String = "Chưa chọn nhạc nền"
    private var extraTrackCount: Int = 0
    private var mixedFile: File? = null
    private var dspMasterFile: File? = null
    private var chillPlayer: MediaPlayer? = null
    private var chillMusicUri: Uri? = null
    private var isChillPlaying: Boolean = false
    private val bgmDecodeGen = AtomicInteger(0)
    private val bgmMaxSeconds: Int = 240
    private var chillVolumePercent: Int = 60
    private var chillVolumeLabelView: TextView? = null
    private var chillVolumeSeekBarView: SeekBar? = null
    private var trackAPcmFile: File? = null
    private var trackBPcmFile: File? = null
    private var trackALabel: String = "Track 1: Chưa chọn"
    private var trackBLabel: String = "Track 2: Chưa chọn"
    private var dualMixedFile: File? = null
    private var dualStatusView: TextView? = null
    private var btnPickTrackAView: Button? = null
    private var btnPickTrackBView: Button? = null
    private var extraVoicePcmFile: File? = null
    private var extraVoiceLabel: String = "Chưa thêm bản ghi máy"
    private var isSyncingTeleprompterText: Boolean = false
    private var teleprompterEditField: EditText? = null

    private val pickChillAudioLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
            }
            chillMusicUri = uri
            startChillMusic(uri)
        }
    }
    private var playCleanedVersion = false
    private var dspEnabled = true
    private var buzzEnabled = false

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startRecordingInternal()
        else statusText.text = "Trạng thái: Cần cấp quyền Micro để ghi âm."
    }

    private val pickBgmLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        trackSummaryText.text = "Đa track: Đang giải mã nhạc nền..."
        val outPcm = File(filesDir, "tracks/bgm_current.pcm")
        thread(start = true) {
            val ok = AudioDecoderHelper.decodeUriToMonoPcm16(this, uri, outPcm, sampleRate)
            runOnUiThread {
                if (ok && outPcm.exists() && outPcm.length() > 0) {
                    bgmPcmFile = outPcm
                    val secApprox = outPcm.length() / (44100.0 * 2.0)
                    bgmLabel = String.format(Locale.US, "Nhạc nền OK (%.1fs)", secApprox)
                    updateTrackSummary()
                } else {
                    bgmPcmFile = null
                    bgmLabel = "Lỗi giải mã nhạc nền"
                    trackSummaryText.text = "Đa track: Không giải mã được tệp nhạc nền này, hãy thử tệp MP3/WAV khác."
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val rootView = findViewById<android.view.View>(R.id.rootScrollView)
        ViewCompat.setOnApplyWindowInsetsListener(rootView) { v, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = sysBars.top + 16, bottom = sysBars.bottom + 24)
            insets
        }

        nativeEngine = NativeAudioEngine()
        waveformView = findViewById(R.id.waveformView)
        statusText = findViewById(R.id.statusText)
        lastFileText = findViewById(R.id.lastFileText)
        aiStatusText = findViewById(R.id.aiStatusText)
        trackSummaryText = findViewById(R.id.trackSummaryText)
        dspStatusText = findViewById(R.id.dspStatusText)

        noiseValueText = findViewById(R.id.noiseValueText)
        clarityValueText = findViewById(R.id.clarityValueText)
        voiceVolText = findViewById(R.id.voiceVolText)
        bgmVolText = findViewById(R.id.bgmVolText)
        bgmOffsetText = findViewById(R.id.bgmOffsetText)
        bgmFadeText = findViewById(R.id.bgmFadeText)
        eqValueText = findViewById(R.id.eqValueText)
        compValueText = findViewById(R.id.compValueText)
        deEssValueText = findViewById(R.id.deEssValueText)
        limiterValueText = findViewById(R.id.limiterValueText)
        buzzValueText = findViewById(R.id.buzzValueText)

        noiseSeekBar = findViewById(R.id.noiseSeekBar)
        claritySeekBar = findViewById(R.id.claritySeekBar)
        voiceVolSeekBar = findViewById(R.id.voiceVolSeekBar)
        bgmVolSeekBar = findViewById(R.id.bgmVolSeekBar)
        bgmOffsetSeekBar = findViewById(R.id.bgmOffsetSeekBar)
        bgmFadeSeekBar = findViewById(R.id.bgmFadeSeekBar)
        eqSeekBar = findViewById(R.id.eqSeekBar)
        compSeekBar = findViewById(R.id.compSeekBar)
        deEssSeekBar = findViewById(R.id.deEssSeekBar)
        limiterSeekBar = findViewById(R.id.limiterSeekBar)
        buzzSeekBar = findViewById(R.id.buzzSeekBar)

        btnStart = findViewById(R.id.btnStart)
        btnPause = findViewById(R.id.btnPause)
        btnStopSave = findViewById(R.id.btnStopSave)
        btnPlayLast = findViewById(R.id.btnPlayLast)
        btnAiClean = findViewById(R.id.btnAiClean)
        btnCompareAB = findViewById(R.id.btnCompareAB)
        btnPickBgm = findViewById(R.id.btnPickBgm)
        btnMixTracks = findViewById(R.id.btnMixTracks)
        btnPlayMix = findViewById(R.id.btnPlayMix)
        btnToggleDsp = findViewById(R.id.btnToggleDsp)
        btnToggleBuzz = findViewById(R.id.btnToggleBuzz)
        btnApplyDsp = findViewById(R.id.btnApplyDsp)
        btnPlayDsp = findViewById(R.id.btnPlayDsp)

        noiseSeekBar.progress = 75
        claritySeekBar.progress = 65
        voiceVolSeekBar.progress = 100
        bgmVolSeekBar.progress = 30
        bgmOffsetSeekBar.progress = 0
        bgmFadeSeekBar.progress = 15
        eqSeekBar.progress = 60
        compSeekBar.progress = 55
        deEssSeekBar.progress = 65
        limiterSeekBar.progress = 92
        buzzSeekBar.progress = 60
        updateSliderLabels()
        updateTrackSummary()
        updateDspToggleLabel()
        updateBuzzToggleLabel()

        val seekListener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                updateSliderLabels()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        }
        listOf(
            noiseSeekBar, claritySeekBar, voiceVolSeekBar,
            bgmVolSeekBar, bgmOffsetSeekBar, bgmFadeSeekBar,
            eqSeekBar, compSeekBar, deEssSeekBar, limiterSeekBar, buzzSeekBar
        ).forEach { it.setOnSeekBarChangeListener(seekListener) }

        btnStart.setOnClickListener {
            if (isRecording.get()) return@setOnClickListener
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) startRecordingInternal()
            else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }

        btnPause.setOnClickListener {
            if (!isRecording.get()) return@setOnClickListener
            val nextPause = !isPaused.get()
            isPaused.set(nextPause)
            btnPause.text = if (nextPause) "Tiếp tục" else "Tạm dừng"
            statusText.text = if (nextPause) "Trạng thái: Đã tạm dừng ghi âm" else "Trạng thái: Đang ghi âm..."
        }

        btnStopSave.setOnClickListener { stopAndSaveRecording() }
        btnPlayLast.setOnClickListener { playSelectedVersion() }
        btnAiClean.setOnClickListener { runAiCleanOnLastRecording() }
        btnCompareAB.setOnClickListener { toggleBeforeAfter() }
        btnPickBgm.setOnClickListener { pickBgmLauncher.launch("audio/*") }
        btnMixTracks.setOnClickListener { mixAllTracks() }
        btnPlayMix.setOnClickListener { playMixedFile() }
        btnToggleDsp.setOnClickListener {
            dspEnabled = !dspEnabled
            updateDspToggleLabel()
        }
        btnToggleBuzz.setOnClickListener {
            buzzEnabled = !buzzEnabled
            updateBuzzToggleLabel()
        }
        btnApplyDsp.setOnClickListener { applyDspChain() }
        btnPlayDsp.setOnClickListener { playDspFile() }
        attachTrimAndExportButtons()
        attachChillMusicButtons()
        attachBuiltInTeleprompterSection()
        attachSeparateTwoTrackMixerSection()
        attachChillMusicVolumeControl()
        attachChillRestartButton()
        applyPinkWhiteTheme()
        applyRainbowBorderTheme()
        attachDeviceRecordingTrackButton()

        updateButtonsState(
            recording = false,
            hasSaved = false,
            hasCleaned = false,
            hasMix = false,
            hasDsp = false
        )
    }

    private fun updateSliderLabels() {
        noiseValueText.text = "Mức lọc ồn: ${noiseSeekBar.progress}%"
        clarityValueText.text = "Làm rõ giọng nói: ${claritySeekBar.progress}%"
        voiceVolText.text = "Âm lượng track giọng: ${voiceVolSeekBar.progress}%"
        bgmVolText.text = "Âm lượng nhạc nền: ${bgmVolSeekBar.progress}%"
        bgmOffsetText.text = "Vào nhạc nền sau: ${(bgmOffsetSeekBar.progress / 10f)}s"
        bgmFadeText.text = "Fade In/Out nhạc nền: ${(bgmFadeSeekBar.progress / 10f)}s"
        eqValueText.text = "EQ (Trầm/Trung/Cao): ${eqSeekBar.progress}%"
        compValueText.text = "Compressor (Nén giọng): ${compSeekBar.progress}%"
        deEssValueText.text = "De-esser (Giảm chói rít): ${deEssSeekBar.progress}%"
        val ceilVal = limiterSeekBar.progress.coerceIn(50, 99)
        limiterValueText.text = "Limiter trần đỉnh: $ceilVal%"
        buzzValueText.text = "Mức giảm mè (mục riêng): ${buzzSeekBar.progress}%"
    }

    private fun updateDspToggleLabel() {
        btnToggleDsp.text = if (dspEnabled) "DSP: BẬT" else "DSP: TẮT"
    }

    private fun updateBuzzToggleLabel() {
        btnToggleBuzz.text = if (buzzEnabled) "Giảm mè: BẬT" else "Giảm mè: TẮT"
    }

    private fun updateTrackSummary() {
        val mainSource = if (playCleanedVersion && cleanedFile?.exists() == true) {
            "Bản đã lọc (${cleanedFile?.name})"
        } else {
            lastSavedFile?.name ?: "Chưa có bản ghi"
        }
        trackSummaryText.text =
            "Track 1 (Giọng): $mainSource  |  Track 2:$bgmLabel | Track phụ: $extraTrackCount"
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
        updateButtonsState(
            recording = true,
            hasSaved = lastSavedFile != null,
            hasCleaned = cleanedFile != null,
            hasMix = mixedFile != null,
            hasDsp = dspMasterFile != null
        )
        statusText.text = "Trạng thái: Đang ghi âm (44.1kHz PCM 16-bit)"

        recordingThread = Thread {
            val buffer = ShortArray(1024)
            try {
                while (isRecording.get()) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read < 0) {
                        break
                    }
                    if (read > 0 && !isPaused.get()) {
                        val peak = nativeEngine.nativeWritePcm16AndGetPeak(buffer, read)
                        if (!isFinishing && !isDestroyed) {
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed) {
                                    waveformView.addPeak(peak)
                                }
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
                isRecording.set(false)
            }
        }.apply { start() }
    }

    private fun stopAndSaveRecording() {
        if (!isRecording.get()) return
        isRecording.set(false)
        isPaused.set(false)

        try { recordingThread?.join(1500) } catch (_: InterruptedException) {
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

        updateTrackSummary()
        updateButtonsState(
            recording = false,
            hasSaved = lastSavedFile != null,
            hasCleaned = false,
            hasMix = mixedFile != null,
            hasDsp = dspMasterFile != null
        )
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
                    updateTrackSummary()
                    updateButtonsState(
                        recording = false,
                        hasSaved = true,
                        hasCleaned = true,
                        hasMix = mixedFile != null,
                        hasDsp = dspMasterFile != null
                    )
                } else {
                    aiStatusText.text = "AI Lọc ồn: Không thể xử lý tệp WAV."
                }
            }
        }
    }

    private fun toggleBeforeAfter() {
        val cleaned = cleanedFile
        if (cleaned == null || !cleaned.exists()) {
            aiStatusText.text = "So sánh: Chưa có bản đã lọc."
            return
        }
        playCleanedVersion = !playCleanedVersion
        if (playCleanedVersion) {
            btnCompareAB.text = "So sánh: SAU LỌC (B)"
            aiStatusText.text = "Đang chọn bản SAU LỌC: ${cleaned.name}"
        } else {
            btnCompareAB.text = "So sánh: GỐC (A)"
            aiStatusText.text = "Đang chọn bản GỐC: ${lastSavedFile?.name ?: ""}"
        }
        updateTrackSummary()
    }

    private fun mixAllTracks() {
        val voiceSource = if (playCleanedVersion && cleanedFile?.exists() == true) {
            cleanedFile
        } else {
            lastSavedFile
        }
        if (voiceSource == null || !voiceSource.exists()) {
            trackSummaryText.text = "Đa track: Cần có ít nhất một bản ghi WAV để trộn."
            return
        }

        btnMixTracks.isEnabled = false
        trackSummaryText.text = "Đa track: Đang trộn các track trên C++..."

        val voicePcm = File(filesDir, "tracks/voice_track.pcm").apply { parentFile?.mkdirs() }
        val outWav = File(filesDir, "mix/nghia_studio_mix_stage3.wav").apply { parentFile?.mkdirs() }
        val voiceGain = voiceVolSeekBar.progress / 100f
        val bgmGain = bgmVolSeekBar.progress / 100f
        val bgmOffset = bgmOffsetSeekBar.progress / 10f
        val bgmFade = bgmFadeSeekBar.progress / 10f
        val validBgm = bgmPcmFile?.takeIf { it.exists() && it.length() >= 2 }
        val hasBgm = validBgm != null

        thread(start = true) {
            val voiceOk = AudioDecoderHelper.convertWavMonoPcm16ToRaw(voiceSource, voicePcm)
            if (!voiceOk) {
                runOnUiThread {
                    btnMixTracks.isEnabled = true
                    trackSummaryText.text = "Đa track: Lỗi chuyển đổi track giọng nói."
                }
                return@thread
            }

            val paths = mutableListOf(voicePcm.absolutePath)
            val gains = mutableListOf(voiceGain)
            val offsets = mutableListOf(0f)
            val trimsStart = mutableListOf(0f)
            val trimsEnd = mutableListOf(0f)
            val fadesIn = mutableListOf(0.05f)
            val fadesOut = mutableListOf(0.05f)

            if (hasBgm && validBgm != null) {
                paths.add(validBgm.absolutePath)
                gains.add(bgmGain)
                offsets.add(bgmOffset)
                trimsStart.add(0f)
                trimsEnd.add(0f)
                fadesIn.add(bgmFade)
                fadesOut.add(bgmFade)
            }

            val ok = nativeEngine.nativeMixTracksToWav(
                paths.toTypedArray(),
                gains.toFloatArray(),
                offsets.toFloatArray(),
                trimsStart.toFloatArray(),
                trimsEnd.toFloatArray(),
                fadesIn.toFloatArray(),
                fadesOut.toFloatArray(),
                outWav.absolutePath,
                sampleRate
            )

            runOnUiThread {
                btnMixTracks.isEnabled = true
                if (ok && outWav.exists()) {
                    mixedFile = outWav
                    extraTrackCount = if (hasBgm) 1 else 0
                    if (!hasBgm) {
                        bgmLabel = "Chưa có nhạc nền hợp lệ"
                        updateTrackSummary()
                    }
                    val bgmNote = if (hasBgm) "CÓ nhạc nền (${bgmVolSeekBar.progress}%)" else "CHƯA CÓ nhạc nền"
                    trackSummaryText.text =
                        "Đa track: Đã trộn ($bgmNote) -> ${outWav.name} (${outWav.length()} bytes)"
                    updateButtonsState(
                        recording = false,
                        hasSaved = true,
                        hasCleaned = cleanedFile != null,
                        hasMix = true,
                        hasDsp = dspMasterFile != null
                    )
                } else {
                    trackSummaryText.text = "Đa track: Trộn đa track thất bại."
                }
            }
        }
    }

    private fun applyDspChain() {
        val inputWav = when {
            mixedFile?.exists() == true -> mixedFile
            playCleanedVersion && cleanedFile?.exists() == true -> cleanedFile
            else -> lastSavedFile
        }
        if (inputWav == null || !inputWav.exists()) {
            dspStatusText.text = "DSP: Cần có bản ghi WAV hoặc bản trộn để xử lý."
            return
        }

        btnApplyDsp.isEnabled = false
        dspStatusText.text = "DSP: Đang chạy chuỗi EQ + Compressor + De-esser + Limiter..."

        val outWav = File(filesDir, "dsp/nghia_studio_dsp_master.wav").apply { parentFile?.mkdirs() }
        val enabledFlag = dspEnabled
        val eqAmt = eqSeekBar.progress / 100f
        val compAmt = compSeekBar.progress / 100f
        val deEssAmt = deEssSeekBar.progress / 100f
        val ceiling = limiterSeekBar.progress.coerceIn(50, 99) / 100f

        thread(start = true) {
            val buzzFlag = buzzEnabled
            val buzzAmt = buzzSeekBar.progress / 100f
            val ok = nativeEngine.nativeApplyDspChainWav(
                inputWav.absolutePath,
                outWav.absolutePath,
                enabledFlag,
                eqAmt,
                compAmt,
                deEssAmt,
                ceiling,
                buzzFlag,
                buzzAmt
            )
            runOnUiThread {
                btnApplyDsp.isEnabled = true
                if (ok && outWav.exists()) {
                    dspMasterFile = outWav
                    dspStatusText.text =
                        "DSP: Xong (DSP:${if (enabledFlag) "BẬT" else "TẮT"} | Giảm mè:${if (buzzEnabled) "BẬT" else "TẮT"}) -> ${outWav.name} (${outWav.length()} bytes)"
                    updateButtonsState(
                        recording = false,
                        hasSaved = true,
                        hasCleaned = cleanedFile != null,
                        hasMix = mixedFile != null,
                        hasDsp = true
                    )
                } else {
                    dspStatusText.text = "DSP: Xử lý chuỗi hiệu ứng thất bại."
                }
            }
        }
    }

    private fun playSelectedVersion() {
        val target = if (playCleanedVersion && cleanedFile?.exists() == true) {
            cleanedFile
        } else {
            lastSavedFile
        }
        if (target == null || !target.exists()) return
        playAudioFile(target, if (target == cleanedFile) "SAU LỌC (B)" else "GỐC (A)")
    }

    private fun playMixedFile() {
        val target = mixedFile ?: return
        if (!target.exists()) return
        playAudioFile(target, "BẢN TRỘN ĐA TRACK")
    }

    private fun playDspFile() {
        val target = dspMasterFile ?: return
        if (!target.exists()) return
        playAudioFile(target, "BẢN DSP MASTER")
    }

    private fun attachTrimAndExportButtons() {
        val parentView = btnPlayDsp.parent as? LinearLayout ?: return
        if (parentView.findViewWithTag<Button>("btn_trim_audio") != null) return

        val btnTrim = Button(this).apply {
            tag = "btn_trim_audio"
            text = "Cắt đoạn âm thanh (Giây)"
            isEnabled = true
            isClickable = true
            setOnClickListener {
                Toast.makeText(this@MainActivity, "Đang mở cắt đoạn...", Toast.LENGTH_SHORT).show()
                showTrimDialog()
            }
        }

        val btnExport = Button(this).apply {
            tag = "btn_export_audio"
            text = "Xuất file âm thanh"
            isEnabled = true
            isClickable = true
            setOnClickListener {
                Toast.makeText(this@MainActivity, "Đang xuất file...", Toast.LENGTH_SHORT).show()
                exportCurrentAudio()
            }
        }

        val idx = parentView.indexOfChild(btnPlayDsp)
        val insertAt = if (idx >= 0) idx + 1 else parentView.childCount
        parentView.addView(btnTrim, insertAt)
        parentView.addView(btnExport, insertAt + 1)
    }

    private fun resolveActiveAudioFile(): File? {
        val direct = listOfNotNull(
            dspMasterFile?.takeIf { it.exists() },
            mixedFile?.takeIf { it.exists() },
            cleanedFile?.takeIf { it.exists() },
            lastSavedFile?.takeIf { it.exists() }
        ).firstOrNull()
        if (direct != null) return direct

        val recDir = File(filesDir, "recordings")
        return recDir.listFiles { f -> f.isFile && f.extension.equals("wav", ignoreCase = true) }
            ?.maxByOrNull { it.lastModified() }
    }

    private fun showTrimDialog() {
        val src = resolveActiveAudioFile()
        if (src == null) {
            statusText.text = "Trạng thái: Chưa có file âm thanh để cắt"
            return
        }

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val etStart = EditText(this).apply {
            hint = "Bắt đầu (giây, vd: 0 hoặc 1.5)"
            setText("0")
        }
        val etEnd = EditText(this).apply {
            hint = "Kết thúc (giây, vd: 5 hoặc 10.0)"
            setText("5")
        }
        box.addView(etStart)
        box.addView(etEnd)

        AlertDialog.Builder(this)
            .setTitle("Cắt đoạn: ${src.name}")
            .setView(box)
            .setPositiveButton("Cắt & Nghe thử") { _, _ ->
                val startSec = etStart.text.toString().trim().toFloatOrNull()
                val endSec = etEnd.text.toString().trim().toFloatOrNull()
                if (startSec == null || endSec == null || startSec < 0f || endSec <= startSec) {
                    statusText.text = "Trạng thái: Mốc giây cắt không hợp lệ"
                    return@setPositiveButton
                }
                trimWavFile(src, startSec, endSec)
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun trimWavFile(src: File, startSec: Float, endSec: Float) {
        try {
            if (!src.exists() || src.length() <= 44L) {
                statusText.text = "Trạng thái: File WAV không hợp lệ để cắt"
                return
            }

            val header = ByteArray(44)
            FileInputStream(src).use { fis ->
                if (fis.read(header) != 44) {
                    statusText.text = "Trạng thái: Không đọc được header WAV"
                    return
                }
            }

            val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val channels = buf.getShort(22).toInt().coerceAtLeast(1)
            val fileSampleRate = buf.getInt(24).takeIf { it > 0 } ?: sampleRate
            val bitsPerSample = buf.getShort(34).toInt().takeIf { it > 0 } ?: 16
            val blockAlign = (channels * (bitsPerSample / 8)).coerceAtLeast(1)
            val bytesPerSec = (fileSampleRate * blockAlign).coerceAtLeast(1)

            val dataStartOffset = 44L
            val maxDataBytes = (src.length() - dataStartOffset).coerceAtLeast(0L)
            if (maxDataBytes <= blockAlign) {
                statusText.text = "Trạng thái: File không có dữ liệu âm thanh"
                return
            }

            val rawStart = (startSec * bytesPerSec).toLong()
            val rawEnd = (endSec * bytesPerSec).toLong().coerceAtMost(maxDataBytes)
            val alignedStart = ((rawStart / blockAlign) * blockAlign).coerceIn(0L, maxDataBytes - blockAlign)
            val alignedEnd = ((rawEnd / blockAlign) * blockAlign).coerceIn(alignedStart + blockAlign, maxDataBytes)
            val trimmedDataLen = (alignedEnd - alignedStart).toInt()

            val outDir = File(filesDir, "trimmed").apply { mkdirs() }
            val outFile = File(outDir, "trim_${System.currentTimeMillis()}_${src.nameWithoutExtension}.wav")

            val outHeader = header.copyOf()
            val outBuf = ByteBuffer.wrap(outHeader).order(ByteOrder.LITTLE_ENDIAN)
            outBuf.putInt(4, 36 + trimmedDataLen)
            outBuf.putInt(40, trimmedDataLen)

            val chunkBuf = ByteArray(8192)
            var remaining = trimmedDataLen

            FileInputStream(src).use { fis ->
                fis.skip(dataStartOffset + alignedStart)
                FileOutputStream(outFile).use { fos ->
                    fos.write(outHeader)
                    while (remaining > 0) {
                        val toRead = minOf(chunkBuf.size, remaining)
                        val readCount = fis.read(chunkBuf, 0, toRead)
                        if (readCount <= 0) break
                        fos.write(chunkBuf, 0, readCount)
                        remaining -= readCount
                    }
                    fos.flush()
                }
            }

            lastSavedFile = outFile
            statusText.text = "Trạng thái: Đã cắt [${startSec}s - ${endSec}s] -> ${outFile.name}"
            playAudioFile(outFile, "ĐOẠN ĐÃ CẮT")
        } catch (e: Exception) {
            statusText.text = "Trạng thái: Lỗi cắt file - ${e.message}"
        }
    }

    private fun exportCurrentAudio() {
        val src = resolveActiveAudioFile()
        if (src == null || !src.exists() || src.length() == 0L) {
            val msg = "Chưa có file âm thanh hợp lệ để xuất"
            statusText.text = "Trạng thái: $msg"
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            return
        }

        try {
            val appExportDir = File(filesDir, "exports").apply { mkdirs() }
            val stamp = System.currentTimeMillis()
            val exportName = "export_${stamp}_${src.nameWithoutExtension}.wav"
            val appExportFile = File(appExportDir, exportName)
            src.copyTo(appExportFile, overwrite = true)

            var savedToMediaStore = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, exportName)
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/NghiaStudio")
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        appExportFile.inputStream().use { input -> input.copyTo(out) }
                    }
                    values.clear()
                    values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                    contentResolver.update(uri, values, null, null)
                    savedToMediaStore = true
                }
            }

            val publicMusicDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "NghiaStudio"
            )
            var savedLegacy = false
            if (!savedToMediaStore && (publicMusicDir.exists() || publicMusicDir.mkdirs())) {
                val publicFile = File(publicMusicDir, exportName)
                appExportFile.copyTo(publicFile, overwrite = true)
                savedLegacy = publicFile.exists()
            }

            val locationText = when {
                savedToMediaStore -> "Music/NghiaStudio/$exportName"
                savedLegacy -> "${publicMusicDir.absolutePath}/$exportName"
                else -> appExportFile.absolutePath
            }
            val doneMsg = "Đã xuất: $locationText"
            statusText.text = "Trạng thái: $doneMsg"
            Toast.makeText(this, doneMsg, Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            val errMsg = "Lỗi xuất file: ${e.message ?: e.javaClass.simpleName}"
            statusText.text = "Trạng thái: $errMsg"
            Toast.makeText(this, errMsg, Toast.LENGTH_LONG).show()
        }
    }

    private val teleprompterHandler = Handler(Looper.getMainLooper())
    private var teleprompterAutoScroll = false
    private var teleprompterGlow = true
    private var teleprompterScrollBox: ScrollView? = null
    private val teleprompterScrollRunnable = object : Runnable {
        override fun run() {
            if (teleprompterAutoScroll) {
                teleprompterScrollBox?.smoothScrollBy(0, 2)
                teleprompterHandler.postDelayed(this, 35L)
            }
        }
    }

    private val pickDeviceRecordingLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        trackSummaryText.text = "Đa track: Đang nạp bản ghi âm từ máy..."
        val tracksDir = File(filesDir, "tracks").apply { mkdirs() }
        val outPcm = File(tracksDir, "device_voice_track.pcm")
        thread(start = true) {
            val ok = AudioDecoderHelper.decodeUriToMonoPcm16(this, uri, outPcm, sampleRate)
            runOnUiThread {
                if (ok && outPcm.exists() && outPcm.length() > 0L) {
                    extraVoicePcmFile = outPcm
                    extraVoiceLabel = "Bản ghi máy (${outPcm.length()}B)"
                    extraTrackCount = (if (bgmPcmFile?.exists() == true) 1 else 0) + 1
                    updateTrackSummary()
                    trackSummaryText.text =
                        "${trackSummaryText.text} | Đã thêm $extraVoiceLabel"
                } else {
                    trackSummaryText.text = "Đa track: Không thể đọc bản ghi âm đã chọn từ máy."
                }
            }
        }
    }

    private fun attachDeviceRecordingTrackButton() {
        val contentRoot = window?.decorView?.findViewById<android.view.ViewGroup>(android.R.id.content) ?: return
        if (contentRoot.findViewWithTag<android.view.View>("btn_add_device_recording") != null) return

        val pickBtn = contentRoot.findViewWithTag<android.view.View>("btn_pick_bgm")
            ?: runCatching { findViewById<Button>(R.id.btnPickBgm) }.getOrNull()
        val parentRow = pickBtn?.parent as? android.view.ViewGroup

        val addBtn = Button(this).apply {
            tag = "btn_add_device_recording"
            text = "Nạp ghi âm máy"
            textSize = 12f
            setOnClickListener {
                pickDeviceRecordingLauncher.launch("audio/*")
            }
        }

        if (parentRow is LinearLayout && parentRow.orientation == LinearLayout.HORIZONTAL) {
            addBtn.layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            ).apply {
                leftMargin = 8
            }
            parentRow.addView(addBtn)
        } else if (parentRow != null) {
            addBtn.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 10
            }
            val idx = parentRow.indexOfChild(pickBtn)
            if (idx >= 0) parentRow.addView(addBtn, idx + 1) else parentRow.addView(addBtn)
        }
    }

    private val pickDualTrackALauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        dualStatusView?.text = "Trộn 2 track riêng: Đang giải mã Track 1..."
        val outPcm = File(filesDir, "tracks/dual_track_a.pcm").apply { parentFile?.mkdirs() }
        thread(start = true) {
            val ok = AudioDecoderHelper.decodeUriToMonoPcm16(this, uri, outPcm, sampleRate)
            runOnUiThread {
                if (ok && outPcm.exists() && outPcm.length() > 0L) {
                    trackAPcmFile = outPcm
                    trackALabel = "Track 1: Đã nạp (${outPcm.length()}B)"
                    btnPickTrackAView?.text = "Chọn Track 1 ✓"
                    refreshDualTrackStatus()
                } else {
                    dualStatusView?.text = "Trộn 2 track riêng: Không giải mã được Track 1."
                }
            }
        }
    }

    private val pickDualTrackBLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        dualStatusView?.text = "Trộn 2 track riêng: Đang giải mã Track 2..."
        val outPcm = File(filesDir, "tracks/dual_track_b.pcm").apply { parentFile?.mkdirs() }
        thread(start = true) {
            val ok = AudioDecoderHelper.decodeUriToMonoPcm16(this, uri, outPcm, sampleRate)
            runOnUiThread {
                if (ok && outPcm.exists() && outPcm.length() > 0L) {
                    trackBPcmFile = outPcm
                    trackBLabel = "Track 2: Đã nạp (${outPcm.length()}B)"
                    btnPickTrackBView?.text = "Chọn Track 2 ✓"
                    refreshDualTrackStatus()
                } else {
                    dualStatusView?.text = "Trộn 2 track riêng: Không giải mã được Track 2."
                }
            }
        }
    }

    private fun refreshDualTrackStatus() {
        val mixInfo = dualMixedFile?.takeIf { it.exists() }?.let { " | File: ${it.name}" } ?: ""
        dualStatusView?.text = "Trộn 2 track riêng: $trackALabel | $trackBLabel$mixInfo"
    }

    private fun mixTwoSeparateTracks() {
        val aFile = trackAPcmFile?.takeIf { it.exists() && it.length() > 0L }
        val bFile = trackBPcmFile?.takeIf { it.exists() && it.length() > 0L }
        if (aFile == null || bFile == null) {
            dualStatusView?.text = "Trộn 2 track riêng: Cần chọn đủ cả Track 1 và Track 2."
            return
        }

        val outWav = File(filesDir, "mix/nghia_studio_dual_2tracks.wav").apply { parentFile?.mkdirs() }
        val gainA = runCatching { voiceVolSeekBar.progress / 100f }.getOrDefault(1.0f)
        val gainB = runCatching { bgmVolSeekBar.progress / 100f }.getOrDefault(0.5f)
        val offsetB = runCatching { bgmOffsetSeekBar.progress / 10f }.getOrDefault(0.0f)
        val fadeB = runCatching { bgmFadeSeekBar.progress / 10f }.getOrDefault(1.0f)

        dualStatusView?.text = "Trộn 2 track riêng: Đang trộn 2 track độc lập..."
        thread(start = true) {
            val paths = arrayOf(aFile.absolutePath, bFile.absolutePath)
            val gains = floatArrayOf(gainA, gainB)
            val offsets = floatArrayOf(0f, offsetB)
            val trimsStart = floatArrayOf(0f, 0f)
            val trimsEnd = floatArrayOf(0f, 0f)
            val fadesIn = floatArrayOf(0.05f, fadeB)
            val fadesOut = floatArrayOf(0.05f, fadeB)

            val ok = nativeEngine.nativeMixTracksToWav(
                paths,
                gains,
                offsets,
                trimsStart,
                trimsEnd,
                fadesIn,
                fadesOut,
                outWav.absolutePath,
                sampleRate
            )
            runOnUiThread {
                if (ok && outWav.exists()) {
                    dualMixedFile = outWav
                    refreshDualTrackStatus()
                    statusText.text = "Trạng thái: Đã trộn xong 2 track riêng -> ${outWav.name}"
                } else {
                    dualStatusView?.text = "Trộn 2 track riêng: Trộn 2 track thất bại."
                }
            }
        }
    }

    private fun exportDualMixedWav() {
        val src = dualMixedFile
        if (src == null || !src.exists() || src.length() == 0L) {
            val msg = "Chưa có file trộn 2 track riêng để xuất."
            dualStatusView?.text = "Trộn 2 track riêng: $msg"
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            return
        }

        try {
            val appExports = File(filesDir, "exports").apply { mkdirs() }
            val stamp = System.currentTimeMillis()
            val outName = "dual_2tracks_${stamp}.wav"
            val localCopy = File(appExports, outName)
            src.copyTo(localCopy, overwrite = true)

            var savedMediaStore = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, outName)
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/NghiaStudio")
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        localCopy.inputStream().use { input -> input.copyTo(out) }
                    }
                    values.clear()
                    values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                    contentResolver.update(uri, values, null, null)
                    savedMediaStore = true
                }
            }

            val publicDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "NghiaStudio"
            )
            var savedLegacy = false
            if (!savedMediaStore && (publicDir.exists() || publicDir.mkdirs())) {
                val pubFile = File(publicDir, outName)
                localCopy.copyTo(pubFile, overwrite = true)
                savedLegacy = pubFile.exists()
            }

            val whereText = when {
                savedMediaStore -> "Music/NghiaStudio/$outName"
                savedLegacy -> "${publicDir.absolutePath}/$outName"
                else -> localCopy.absolutePath
            }
            val doneMsg = "Đã xuất 2 track: $whereText"
            dualStatusView?.text = "Trộn 2 track riêng: $doneMsg"
            statusText.text = "Trạng thái: $doneMsg"
            Toast.makeText(this, doneMsg, Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            val errMsg = "Lỗi xuất 2 track: ${e.message ?: e.javaClass.simpleName}"
            dualStatusView?.text = "Trộn 2 track riêng: $errMsg"
            Toast.makeText(this, errMsg, Toast.LENGTH_SHORT).show()
        }
    }

    private fun restartChillMusic() {
        val uri = chillMusicUri
        val player = chillPlayer
        if (player == null && uri == null) {
            pickChillAudioLauncher.launch(arrayOf("audio/*"))
            return
        }
        try {
            if (player != null) {
                player.seekTo(0)
                runCatching { applyChillVolumeToPlayer() }
                player.start()
                isChillPlaying = true
                val msg = "Đã quay lại từ đầu nhạc chill"
                statusText.text = "Trạng thái: $msg"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            } else if (uri != null) {
                startChillMusic(uri)
            }
        } catch (e: Exception) {
            val err = "Lỗi quay lại từ đầu nhạc chill: ${e.message ?: e.javaClass.simpleName}"
            statusText.text = "Trạng thái: $err"
            Toast.makeText(this, err, Toast.LENGTH_SHORT).show()
        }
    }

    private fun applyPinkWhiteThemeRecursive(view: View, depth: Int = 0) {
        val cardBg = Color.parseColor("#FFF5F8")
        val softPink = Color.parseColor("#FCE7F3")
        val borderPink = Color.parseColor("#F472B6")
        val textPrimary = Color.parseColor("#3B1D2A")
        val textSecondary = Color.parseColor("#7A495D")
        val btnBg = Color.parseColor("#FFFFFF")

        when (view) {
            is ScrollView -> {
                view.setBackgroundColor(Color.parseColor("#FFF9FB"))
            }
            is Button -> {
                view.backgroundTintList = ColorStateList.valueOf(btnBg)
                view.background = GradientDrawable().apply {
                    setColor(btnBg)
                    cornerRadius = 14f
                    setStroke(2, borderPink)
                }
                view.setTextColor(textPrimary)
            }
            is EditText -> {
                view.background = GradientDrawable().apply {
                    setColor(Color.parseColor("#FFFFFF"))
                    cornerRadius = 14f
                    setStroke(3, Color.parseColor("#EC4899"))
                }
                view.setTextColor(textPrimary)
                view.setHintTextColor(textSecondary)
            }
            is TextView -> {
                val isHeader = view.textSize >= 15f
                view.setTextColor(if (isHeader) Color.parseColor("#9D174D") else textPrimary)
                if (view.background != null && view.tag == null && depth > 1) {
                    view.background = GradientDrawable().apply {
                        setColor(softPink)
                        cornerRadius = 12f
                    }
                }
            }
            is ViewGroup -> {
                val tagStr = view.tag as? String
                if (tagStr != null) {
                    view.background = GradientDrawable().apply {
                        setColor(cardBg)
                        cornerRadius = 18f
                        setStroke(2, borderPink)
                    }
                }
            }
        }

        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                applyPinkWhiteThemeRecursive(view.getChildAt(i), depth + 1)
            }
        }
    }

    private fun makeMultiColorBorderDrawable(
        widthPx: Int,
        heightPx: Int,
        fillColor: Int,
        radiusPx: Float,
        strokePx: Float,
        phaseShift: Int = 0
    ): BitmapDrawable? {
        if (widthPx <= 4 || heightPx <= 4) return null
        val palette = intArrayOf(
            Color.parseColor("#FF4D8D"),
            Color.parseColor("#A855F7"),
            Color.parseColor("#3B82F6"),
            Color.parseColor("#06B6D4"),
            Color.parseColor("#10B981"),
            Color.parseColor("#F59E0B"),
            Color.parseColor("#FF4D8D")
        )
        val rotated = IntArray(palette.size) { i ->
            palette[(i + phaseShift) % (palette.size - 1)]
        }
        rotated[rotated.lastIndex] = rotated[0]

        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val half = strokePx / 2f
        val rect = RectF(half, half, widthPx - half, heightPx - half)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokePx
            shader = LinearGradient(
                0f,
                0f,
                widthPx.toFloat(),
                heightPx.toFloat(),
                rotated,
                null,
                Shader.TileMode.CLAMP
            )
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = fillColor
        }
        val innerRect = RectF(strokePx, strokePx, widthPx - strokePx, heightPx - strokePx)
        canvas.drawRoundRect(innerRect, (radiusPx - strokePx).coerceAtLeast(4f), (radiusPx - strokePx).coerceAtLeast(4f), fillPaint)
        canvas.drawRoundRect(rect, radiusPx, radiusPx, borderPaint)
        return BitmapDrawable(resources, bmp)
    }

    private fun applyRainbowBorderRecursive(view: View, indexRef: IntArray) {
        val idx = indexRef[0]++
        val isCard = view is ViewGroup && (view.tag as? String) != null
        val isBtn = view is Button
        val isEdit = view is EditText

        if (isCard || isBtn || isEdit) {
            val fillColor = when {
                isEdit -> Color.parseColor("#FFFFFF")
                isBtn -> Color.parseColor("#FFFDFD")
                else -> Color.parseColor("#FFF5F8")
            }
            val radiusPx = if (isCard) 22f else 16f
            val strokePx = if (isCard || isEdit) 4f else 3f

            if (view.background == null) {
                view.background = GradientDrawable().apply {
                    setColor(fillColor)
                    cornerRadius = radiusPx
                    setStroke(strokePx.toInt(), Color.parseColor("#EC4899"))
                }
            }

            val applyNow = Runnable {
                val bd = makeMultiColorBorderDrawable(
                    view.width,
                    view.height,
                    fillColor,
                    radiusPx,
                    strokePx,
                    idx
                )
                if (bd != null) {
                    view.background = bd
                }
            }

            if (view.width > 0 && view.height > 0) {
                applyNow.run()
            } else {
                view.post(applyNow)
            }
        }

        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                applyRainbowBorderRecursive(view.getChildAt(i), indexRef)
            }
        }
    }

    private fun buildBgmCacheKey(uri: android.net.Uri): String {
        var name = uri.lastPathSegment ?: "bgm"
        var size = -1L
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !c.isNull(nameIdx)) name = c.getString(nameIdx)
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
                }
            }
        }
        val raw = "${uri}|${name}|${size}|${sampleRate}|${bgmMaxSeconds}"
        val digest = java.security.MessageDigest.getInstance("MD5").digest(raw.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun trimPcmFileToMaxSeconds(pcmFile: File, maxSeconds: Int) {
        if (!pcmFile.exists() || maxSeconds <= 0) return
        val maxBytes = maxSeconds.toLong() * sampleRate.toLong() * 2L
        if (pcmFile.length() <= maxBytes) return
        val tmp = File(pcmFile.parentFile, "${pcmFile.name}.trim_tmp")
        BufferedInputStream(pcmFile.inputStream(), 32768).use { input ->
            BufferedOutputStream(tmp.outputStream(), 32768).use { out ->
                val buf = ByteArray(32768)
                var remaining = maxBytes
                while (remaining > 0L) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val read = input.read(buf, 0, toRead)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    remaining -= read
                }
                out.flush()
            }
        }
        if (tmp.exists() && tmp.length() > 0L) {
            pcmFile.delete()
            tmp.renameTo(pcmFile)
        } else {
            tmp.delete()
        }
    }

    private fun applyRainbowBorderTheme() {
        val contentRoot = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return
        contentRoot.post {
            applyRainbowBorderRecursive(contentRoot, intArrayOf(0))
        }
    }

    private fun applyPinkWhiteTheme() {
        val contentRoot = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return
        contentRoot.post { applyPinkWhiteThemeRecursive(contentRoot) }
    }

    private fun attachChillRestartButton() {
        val contentRoot = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return
        if (contentRoot.findViewWithTag<Button>("btn_chill_restart") != null) return

        val btnRestart = Button(this).apply {
            tag = "btn_chill_restart"
            text = "Quay lại từ đầu nhạc chill"
            textSize = 12f
            isEnabled = true
            isClickable = true
            setOnClickListener { restartChillMusic() }
        }

        val toggleBtn = contentRoot.findViewWithTag<Button>("btn_chill_toggle")
        val parent = toggleBtn?.parent as? ViewGroup
        if (parent != null && toggleBtn != null) {
            val idx = parent.indexOfChild(toggleBtn)
            if (parent is LinearLayout && parent.orientation == LinearLayout.HORIZONTAL) {
                btnRestart.layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply { leftMargin = 6 }
                parent.addView(btnRestart, (idx + 1).coerceAtMost(parent.childCount))
                return
            }
            parent.addView(btnRestart, (idx + 1).coerceAtMost(parent.childCount))
            return
        }

        val volumeBox = contentRoot.findViewWithTag<android.view.View>("chill_volume_box")
        val volParent = volumeBox?.parent as? ViewGroup
        if (volParent != null && volumeBox != null) {
            val idx = volParent.indexOfChild(volumeBox)
            volParent.addView(btnRestart, (idx + 1).coerceAtMost(volParent.childCount))
            return
        }

        val scrollParent = findFirstScrollView(contentRoot)
        val container = scrollParent?.getChildAt(0) as? ViewGroup
        container?.addView(btnRestart)
    }

    private fun applyChillVolumeToPlayer() {
        val vol = (chillVolumePercent.coerceIn(0, 100)) / 100f
        runCatching { chillPlayer?.setVolume(vol, vol) }
        chillVolumeLabelView?.text = "Âm lượng nhạc chill: $chillVolumePercent%"
    }

    private fun attachChillMusicVolumeControl() {
        val contentRoot = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return
        if (contentRoot.findViewWithTag<View>("chill_volume_box") != null) return

        val scrollParent = findFirstScrollView(contentRoot)
        val container = scrollParent?.getChildAt(0) as? ViewGroup ?: return

        val box = LinearLayout(this).apply {
            tag = "chill_volume_box"
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#121824"))
                cornerRadius = 16f
                setStroke(2, Color.parseColor("#25324B"))
            }
            setPadding(20, 14, 20, 14)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 14
            }
        }

        val label = TextView(this).apply {
            text = "Âm lượng nhạc chill: $chillVolumePercent%"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 12f
        }

        val seekBar = SeekBar(this).apply {
            max = 100
            progress = chillVolumePercent
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 8
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    chillVolumePercent = progress
                    applyChillVolumeToPlayer()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        }

        chillVolumeLabelView = label
        chillVolumeSeekBarView = seekBar

        box.addView(label)
        box.addView(seekBar)

        val chillToggle = contentRoot.findViewWithTag<View>("btn_chill_toggle")
        val chillParent = chillToggle?.parent as? ViewGroup
        if (chillParent != null) {
            val idx = chillParent.indexOfChild(chillToggle)
            if (idx >= 0) {
                chillParent.addView(box, idx + 1)
                return
            }
        }
        container.addView(box)
    }

    private fun attachSeparateTwoTrackMixerSection() {
        val contentRoot = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return
        if (contentRoot.findViewWithTag<View>("dual_two_track_mixer_box") != null) return

        val scrollParent = findFirstScrollView(contentRoot)
        val container = scrollParent?.getChildAt(0) as? ViewGroup ?: return

        val box = LinearLayout(this).apply {
            tag = "dual_two_track_mixer_box"
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#121824"))
                cornerRadius = 18f
                setStroke(2, Color.parseColor("#25324B"))
            }
            setPadding(20, 18, 20, 18)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 18
            }
        }

        val header = TextView(this).apply {
            text = "TRỘN 2 TRACK RIÊNG"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

        val pickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 10
            }
        }

        val btnPickA = Button(this).apply {
            text = "Chọn Track 1"
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = 6
            }
            setOnClickListener { pickDualTrackALauncher.launch("audio/*") }
        }

        val btnPickB = Button(this).apply {
            text = "Chọn Track 2"
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = 6
            }
            setOnClickListener { pickDualTrackBLauncher.launch("audio/*") }
        }
        btnPickTrackAView = btnPickA
        btnPickTrackBView = btnPickB

        pickRow.addView(btnPickA)
        pickRow.addView(btnPickB)

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 10
            }
        }

        val btnMixTwo = Button(this).apply {
            text = "Trộn 2 track"
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = 6
            }
            setOnClickListener { mixTwoSeparateTracks() }
        }

        val btnPlayTwo = Button(this).apply {
            text = "Nghe 2 track"
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = 6
            }
            setOnClickListener {
                val out = dualMixedFile
                if (out != null && out.exists()) {
                    playAudioFile(out, "2 TRACK RIÊNG")
                } else {
                    dualStatusView?.text = "Trộn 2 track riêng: Chưa có bản trộn 2 track."
                }
            }
        }

        val btnExportTwo = Button(this).apply {
            text = "Xuất 2 track"
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = 6
            }
            setOnClickListener { exportDualMixedWav() }
        }

        actionRow.addView(btnMixTwo)
        actionRow.addView(btnPlayTwo)
        actionRow.addView(btnExportTwo)

        val statusTv = TextView(this).apply {
            text = "Trộn 2 track riêng: $trackALabel | $trackBLabel"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 12f
            setPadding(16, 12, 16, 12)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0B0F17"))
                cornerRadius = 12f
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 10
            }
        }
        dualStatusView = statusTv

        box.addView(header)
        box.addView(pickRow)
        box.addView(actionRow)
        box.addView(statusTv)
        container.addView(box)
    }

    private fun attachBuiltInTeleprompterSection() {
        val contentRoot = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) ?: return
        val existing = contentRoot.findViewWithTag<View>("teleprompter_built_in_box")
        if (existing != null) {
            (existing.parent as? ViewGroup)?.removeView(existing)
        }

        val scrollParent = findFirstScrollView(contentRoot)
        val container = scrollParent?.getChildAt(0) as? ViewGroup ?: return

        val section = LinearLayout(this).apply {
            tag = "teleprompter_built_in_box"
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#121824"))
                cornerRadius = 20f
                setStroke(2, Color.parseColor("#25324B"))
            }
            setPadding(24, 20, 24, 20)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 24
            }
        }

        val titleView = TextView(this).apply {
            text = "Khung nhắc chữ tự cuộn"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

        val defaultScript = """Chào mừng các bạn đã quay trở lại với góc nhỏ bình yên tối nay...
Hãy hít một hơi thật sâu, thả lỏng đôi vai và để những bộn bề ngoài kia chậm lại.""".trimIndent() +
            "Hãy hít một hơi thật sâu, thả lỏng đôi vai và để những bộn bề ngoài kia chậm lại."

        val displayView = TextView(this).apply {
            text = defaultScript
            setTextColor(Color.parseColor("#FACC15"))
            textSize = 18f
            setLineSpacing(8f, 1.25f)
            setShadowLayer(16f, 0f, 0f, Color.parseColor("#F59E0B"))
            setPadding(20, 18, 20, 18)
        }

        // 1. Khung cuộn chữ nằm ở trên cùng
        val displayScroll = ScrollView(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0B0F17"))
                cornerRadius = 16f
                setStroke(2, Color.parseColor("#334155"))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                260
            ).apply {
                topMargin = 12
            }
            addView(displayView)
        }
        teleprompterScrollBox = displayScroll

        // 2. Hàng nút Tự cuộn / Phát sáng
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 12
            }
        }

        val btnAutoScroll = Button(this).apply {
            text = "Tự cuộn: Tắt"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = 8
            }
            setOnClickListener {
                teleprompterAutoScroll = !teleprompterAutoScroll
                text = if (teleprompterAutoScroll) "Tự cuộn: Bật" else "Tự cuộn: Tắt"
                teleprompterHandler.removeCallbacks(teleprompterScrollRunnable)
                if (teleprompterAutoScroll) {
                    teleprompterHandler.post(teleprompterScrollRunnable)
                }
            }
        }

        val btnGlow = Button(this).apply {
            text = "Phát sáng: Bật"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = 8
            }
            setOnClickListener {
                teleprompterGlow = !teleprompterGlow
                text = if (teleprompterGlow) "Phát sáng: Bật" else "Phát sáng: Tắt"
                if (teleprompterGlow) {
                    displayView.setTextColor(Color.parseColor("#FACC15"))
                    displayView.setShadowLayer(16f, 0f, 0f, Color.parseColor("#F59E0B"))
                } else {
                    displayView.setTextColor(Color.parseColor("#F8FAFC"))
                    displayView.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
                }
            }
        }

        btnRow.addView(btnAutoScroll)
        btnRow.addView(btnGlow)

        // 3. Hàng nút Bật / Tắt: Bản ghi | Nhạc chill | Bản trộn
        val quickToggleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 10
            }
        }

        val btnToggleRecording = Button(this).apply {
            text = "Bản ghi: Bật/Tắt"
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = 6
            }
            setOnClickListener {
                val active = mediaPlayer
                if (active != null && active.isPlaying) {
                    active.pause()
                    statusText.text = "Trạng thái: Đã tắt phát bản ghi"
                } else {
                    val target = cleanedFile?.takeIf { it.exists() } ?: lastSavedFile?.takeIf { it.exists() }
                    if (target != null) {
                        playAudioFile(target, "BẢN GHI")
                    } else {
                        statusText.text = "Trạng thái: Chưa có bản ghi"
                    }
                }
            }
        }

        val btnToggleChillQuick = Button(this).apply {
            text = "Nhạc chill: Bật/Tắt"
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = 3
                rightMargin = 3
            }
            setOnClickListener {
                toggleChillMusic()
            }
        }

        val btnToggleMixQuick = Button(this).apply {
            text = "Bản trộn: Bật/Tắt"
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = 6
            }
            setOnClickListener {
                val active = mediaPlayer
                if (active != null && active.isPlaying) {
                    active.pause()
                    statusText.text = "Trạng thái: Đã tắt phát bản trộn"
                } else {
                    val mixTarget = mixedFile?.takeIf { it.exists() }
                    if (mixTarget != null) {
                        playAudioFile(mixTarget, "BẢN TRỘN")
                    } else {
                        statusText.text = "Trạng thái: Chưa có bản trộn"
                    }
                }
            }
        }

        quickToggleRow.addView(btnToggleRecording)
        quickToggleRow.addView(btnToggleChillQuick)
        quickToggleRow.addView(btnToggleMixQuick)

        // 4. Ô sửa chữ đặt ở dưới cùng
        val editBox = EditText(this).apply {
            hint = "Sửa chữ đọc ở dưới cùng..."
            setText(defaultScript)
            setTextColor(Color.parseColor("#F8FAFC"))
            setHintTextColor(Color.parseColor("#94A3B8"))
            textSize = 14f
            gravity = Gravity.START or Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 2
            maxLines = 4
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1A2334"))
                cornerRadius = 14f
                setStroke(2, Color.parseColor("#38BDF8"))
            }
            setPadding(20, 14, 20, 14)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 12
            }
            var clearedOnTap = false
            val clearScriptOnTap = {
                if (!clearedOnTap) {
                    clearedOnTap = true
                    if (teleprompterAutoScroll) {
                        teleprompterAutoScroll = false
                        btnAutoScroll.text = "Tự cuộn: Tắt"
                        teleprompterHandler.removeCallbacks(teleprompterScrollRunnable)
                    }
                    text?.clear()
                    displayView.text = ""
                }
            }
            setOnClickListener { clearScriptOnTap() }
            setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) clearScriptOnTap()
            }

            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    displayView.text = s?.toString() ?: ""
                }
            })
        }

        section.addView(titleView)
        section.addView(displayScroll)
        section.addView(btnRow)
        section.addView(quickToggleRow)
        section.addView(editBox)
        section.layoutParams = (section.layoutParams as? LinearLayout.LayoutParams)?.apply {
            topMargin = 0
            bottomMargin = 18
        } ?: LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = 18
        }
        container.addView(section, 0)
    }

    private fun findFirstScrollView(view: View): ScrollView? {
        if (view is ScrollView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val res = findFirstScrollView(view.getChildAt(i))
                if (res != null) return res
            }
        }
        return null
    }

    private fun attachQuickTeleprompterEditor() {
        val root = window?.decorView?.findViewById<View>(android.R.id.content) ?: return
        if (root.findViewWithTag<EditText>("teleprompter_quick_edit") != null) return

        val targetTextView = findTeleprompterTextView(root) ?: return
        val parentGroup = targetTextView.parent as? ViewGroup ?: return

        val editBox = EditText(this).apply {
            tag = "teleprompter_quick_edit"
            hint = "Sửa nhanh lời đọc ngay tại đây..."
            setText(targetTextView.text)
            setTextColor(Color.parseColor("#F8FAFC"))
            setHintTextColor(Color.parseColor("#94A3B8"))
            textSize = 14f
            gravity = Gravity.START or Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 2
            maxLines = 4
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_ALWAYS
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#161D2B"))
                cornerRadius = 18f
                setStroke(2, Color.parseColor("#38BDF8"))
            }
            setPadding(24, 16, 24, 16)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = 12
            }

            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    if (isSyncingTeleprompterText) return
                    isSyncingTeleprompterText = true
                    targetTextView.text = s?.toString() ?: ""
                    isSyncingTeleprompterText = false
                }
            })
        }

        val childIndex = parentGroup.indexOfChild(targetTextView)
        if (childIndex >= 0) {
            parentGroup.addView(editBox, childIndex)
        } else {
            parentGroup.addView(editBox)
        }
        teleprompterEditField = editBox
    }

    private fun findTeleprompterTextView(view: View): TextView? {
        val allTextViews = mutableListOf<TextView>()
        collectTextViews(view, allTextViews)

        val hasTeleprompterSection = allTextViews.any { tv ->
            val t = tv.text?.toString().orEmpty()
            t.contains("Tự cuộn", ignoreCase = true) ||
                t.contains("Phát sáng", ignoreCase = true) ||
                t.contains("px/s", ignoreCase = true) ||
                t.contains("nhắc chữ", ignoreCase = true)
        }
        if (!hasTeleprompterSection) return null

        return allTextViews.lastOrNull { tv ->
            if (tv.tag == "teleprompter_quick_edit") return@lastOrNull false
            val t = tv.text?.toString().orEmpty().trim()
            val isHeaderOrStatus = t.startsWith("NGHĨA STUDIO", ignoreCase = true) ||
                t.startsWith("Giai đoạn", ignoreCase = true) ||
                t.startsWith("Trạng thái:", ignoreCase = true) ||
                t.startsWith("Bản gốc:", ignoreCase = true) ||
                t.startsWith("AI Lọc ồn:", ignoreCase = true) ||
                t.startsWith("ĐA TRACK", ignoreCase = true) ||
                t.contains("Tự cuộn", ignoreCase = true) ||
                t.contains("Phát sáng", ignoreCase = true)
            !isHeaderOrStatus && t.length >= 25
        }
    }

    private fun collectTextViews(view: View, out: MutableList<TextView>) {
        if (view is TextView) {
            out.add(view)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                collectTextViews(view.getChildAt(i), out)
            }
        }
    }

    private fun attachChillMusicButtons() {
        val parentView = btnPlayDsp.parent as? LinearLayout ?: return
        if (parentView.findViewWithTag<Button>("btn_chill_pick") != null) return

        val btnPickChill = Button(this).apply {
            tag = "btn_chill_pick"
            text = "Chọn nhạc chill (nghe tai nghe)"
            isEnabled = true
            isClickable = true
            setOnClickListener {
                pickChillAudioLauncher.launch(arrayOf("audio/*"))
            }
        }

        val btnToggleChill = Button(this).apply {
            tag = "btn_chill_toggle"
            text = "Bật / Tắt nhạc chill"
            isEnabled = true
            isClickable = true
            setOnClickListener {
                toggleChillMusic()
            }
        }

        val idx = parentView.indexOfChild(btnPlayDsp)
        val insertAt = if (idx >= 0) idx + 1 else parentView.childCount
        parentView.addView(btnPickChill, insertAt)
        parentView.addView(btnToggleChill, insertAt + 1)
    }

    private fun startChillMusic(uri: Uri) {
        try {
            chillPlayer?.release()
            chillPlayer = MediaPlayer().apply {
                setDataSource(this@MainActivity, uri)
                isLooping = true
                prepare()
                applyChillVolumeToPlayer()
                start()
            }
            isChillPlaying = true
            val msg = "Đang bật nhạc chill hỗ trợ ghi âm (không trộn vào file)"
            statusText.text = "Trạng thái: $msg"
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            isChillPlaying = false
            val err = "Lỗi mở nhạc chill: ${e.message ?: e.javaClass.simpleName}"
            statusText.text = "Trạng thái: $err"
            Toast.makeText(this, err, Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleChillMusic() {
        val player = chillPlayer
        if (player == null || chillMusicUri == null) {
            pickChillAudioLauncher.launch(arrayOf("audio/*"))
            return
        }
        try {
            if (player.isPlaying) {
                player.pause()
                isChillPlaying = false
                val msg = "Đã tạm dừng nhạc chill"
                statusText.text = "Trạng thái: $msg"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            } else {
                player.start()
                isChillPlaying = true
                val msg = "Đang phát lại nhạc chill"
                statusText.text = "Trạng thái: $msg"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            val err = "Lỗi điều khiển nhạc chill: ${e.message ?: e.javaClass.simpleName}"
            statusText.text = "Trạng thái: $err"
            Toast.makeText(this, err, Toast.LENGTH_SHORT).show()
        }
    }

    private fun playAudioFile(file: File, label: String) {
        mediaPlayer?.release()
        mediaPlayer = MediaPlayer().apply {
            setDataSource(file.absolutePath)
            prepare()
            start()
            statusText.text = "Trạng thái: Đang phát [$label] ${file.name}"
            setOnCompletionListener {
                statusText.text = "Trạng thái: Phát xong [$label]"
            }
        }
    }

    private fun updateButtonsState(
        recording: Boolean,
        hasSaved: Boolean,
        hasCleaned: Boolean,
        hasMix: Boolean,
        hasDsp: Boolean
    ) {
        btnStart.isEnabled = !recording
        btnPause.isEnabled = recording
        btnPause.text = "Tạm dừng"
        btnStopSave.isEnabled = recording
        btnPlayLast.isEnabled = !recording && hasSaved
        btnAiClean.isEnabled = !recording && hasSaved
        btnCompareAB.isEnabled = !recording && hasSaved && hasCleaned
        btnPickBgm.isEnabled = !recording
        btnMixTracks.isEnabled = !recording && (hasSaved || (extraVoicePcmFile?.exists() == true) || (bgmPcmFile?.exists() == true))
        btnPlayMix.isEnabled = !recording && hasMix
        btnToggleDsp.isEnabled = !recording
        btnToggleBuzz.isEnabled = !recording
        btnApplyDsp.isEnabled = !recording && hasSaved
        btnPlayDsp.isEnabled = !recording && hasDsp
    }

    override fun onDestroy() {
        if (isRecording.get()) stopAndSaveRecording()
        mediaPlayer?.release()
        mediaPlayer = null
        super.onDestroy()
    }
}
