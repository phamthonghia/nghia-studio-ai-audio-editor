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
import com.nghiastudio.audioeditor.audio.AudioDecoderHelper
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
            "Track 1 (Giọng): $mainSource /vert{} Track 2:$bgmLabel | Track phụ: $extraTrackCount"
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
        btnMixTracks.isEnabled = !recording && hasSaved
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
