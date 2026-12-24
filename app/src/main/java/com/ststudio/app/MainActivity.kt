package com.ststudio.app

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.*
import android.os.Bundle
import android.os.Environment
import android.os.Process
import android.graphics.Color
import android.view.Gravity
import android.widget.*
import java.io.*

class MainActivity : Activity() {
    private val green = Color.rgb(35, 210, 125)
    private val bg = Color.rgb(9, 12, 11)
    private val white = Color.WHITE
    private var recorder: AudioRecord? = null
    private var player: AudioTrack? = null
    @Volatile private var running = false
    @Volatile private var gain = 1f
    @Volatile private var filterOn = false
    @Volatile private var echoOn = false
    @Volatile private var reverbOn = false
    @Volatile private var compressorOn = false
    private var worker: Thread? = null
    private val rate = 44100
    private val samples = ArrayList<Short>()
    private var savedFile: File? = null
    private lateinit var status: TextView
    private lateinit var saved: TextView
    private lateinit var recordButton: Button
    private lateinit var stopButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = Color.BLACK
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 10)
        makeUi()
    }

    private fun makeUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 22, 22, 18)
            setBackgroundColor(bg)
        }
        fun text(value: String, size: Float, color: Int = white) = TextView(this).apply {
            text = value; textSize = size; setTextColor(color); setPadding(0, 7, 0, 7)
        }
        root.addView(text("ST STUDIO", 29f, green))
        root.addView(text("MOBILE VOCAL RECORDING", 11f, Color.LTGRAY))
        root.addView(text("RECORDING", 17f))
        status = text("● READY", 14f, green)
        root.addView(status)
        recordButton = Button(this).apply { text = "●  START RECORDING"; setTextColor(Color.BLACK); setBackgroundColor(green) }
        stopButton = Button(this).apply { text = "■  STOP & SAVE"; isEnabled = false }
        root.addView(recordButton)
        root.addView(stopButton)
        root.addView(text("INPUT GAIN", 13f))
        val gainBar = SeekBar(this).apply {
            max = 200; progress = 100
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { gain = p / 100f }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        root.addView(gainBar)
        root.addView(text("REAL-TIME EFFECTS", 17f))
        addSwitch(root, "Tone filter", { filterOn = it })
        addSwitch(root, "Echo", { echoOn = it })
        addSwitch(root, "Reverb", { reverbOn = it })
        addSwitch(root, "Compressor", { compressorOn = it })
        root.addView(text("VOICE PRESETS", 17f))
        val presets = arrayOf("Natural", "Clean Studio", "Rap Vocal", "Warm", "Bright")
        root.addView(Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, presets)
        })
        root.addView(text("SAVED RECORDINGS", 17f))
        saved = text("No recording yet.", 12f, Color.LTGRAY)
        root.addView(saved)
        root.addView(Space(this), LinearLayout.LayoutParams(1, 0, 1f))
        root.addView(text("Use headphones to prevent audio feedback.", 11f, Color.GRAY))
        setContentView(ScrollView(this).apply { addView(root) })

        recordButton.setOnClickListener {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 10)
                return@setOnClickListener
            }
            try {
                startRecording()
                status.text = "● RECORDING"
                recordButton.isEnabled = false
                stopButton.isEnabled = true
            } catch (e: Exception) {
                status.text = "Microphone error: ${e.message}"
            }
        }
        stopButton.setOnClickListener { finishRecording() }
    }

    private fun addSwitch(root: LinearLayout, title: String, changed: (Boolean) -> Unit) {
        root.addView(Switch(this).apply {
            text = title; setTextColor(white)
            setOnCheckedChangeListener { _, checked -> changed(checked) }
        })
    }

    private fun startRecording() {
        val minIn = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val minOut = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minIn <= 0 || minOut <= 0) error("Audio device is not supported")
        val size = maxOf(minIn, minOut, 8192)
        val input = AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
        val output = AudioTrack(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
            AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            size, AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE)
        check(input.state == AudioRecord.STATE_INITIALIZED) { "Microphone unavailable" }
        check(output.state == AudioTrack.STATE_INITIALIZED) { "Audio output unavailable" }
        synchronized(samples) { samples.clear() }
        recorder = input; player = output
        running = true
        input.startRecording(); output.play()
        worker = Thread {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val buffer = ShortArray(1024)
            var lowPass = 0f
            var echoDelay = ShortArray(rate / 3)
            var echoIndex = 0
            var reverbA = 0f
            var reverbB = 0f
            while (running) {
                val count = input.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                if (count <= 0) continue
                val rendered = ShortArray(count)
                for (i in 0 until count) {
                    var x = buffer[i].toFloat() * gain
                    if (filterOn) {
                        lowPass += 0.22f * (x - lowPass)
                        x = lowPass
                    }
                    if (echoOn) {
                        val delayed = echoDelay[echoIndex].toFloat()
                        echoDelay[echoIndex] = x.toInt().coerceIn(-32768, 32767).toShort()
                        echoIndex = (echoIndex + 1) % echoDelay.size
                        x += delayed * 0.28f
                    }
                    if (reverbOn) {
                        val wet = reverbA * 0.55f + reverbB * 0.25f
                        reverbB = reverbA
                        reverbA = (x + wet * 0.35f).coerceIn(-32768f, 32767f)
                        x = x * 0.72f + wet * 0.28f
                    }
                    if (compressorOn) {
                        val magnitude = kotlin.math.abs(x)
                        if (magnitude > 9000f) x = kotlin.math.sign(x) * (9000f + (magnitude - 9000f) * 0.35f)
                    }
                    rendered[i] = x.toInt().coerceIn(-32768, 32767).toShort()
                }
                synchronized(samples) { for (i in 0 until count) samples.add(rendered[i]) }
                output.write(rendered, 0, count, AudioTrack.WRITE_BLOCKING)
            }
        }.apply { start() }
    }

    private fun finishRecording() {
        running = false
        try { worker?.join(1500) } catch (_: InterruptedException) {}
        try { recorder?.stop() } catch (_: Exception) {}
        try { player?.pause(); player?.flush(); player?.stop() } catch (_: Exception) {}
        recorder?.release(); player?.release()
        recorder = null; player = null; worker = null
        val folder = getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: filesDir
        savedFile = File(folder, "ST_STUDIO_${System.currentTimeMillis()}.wav")
        writeWav(savedFile!!)
        status.text = "● SAVED"
        saved.text = "Saved locally: ${savedFile!!.name}"
        recordButton.isEnabled = true; stopButton.isEnabled = false
    }

    private fun writeWav(file: File) {
        val data = synchronized(samples) {
            ByteArray(samples.size * 2).also { bytes ->
                for (i in samples.indices) {
                    val v = samples[i].toInt()
                    bytes[i * 2] = (v and 255).toByte()
                    bytes[i * 2 + 1] = ((v shr 8) and 255).toByte()
                }
            }
        }
        DataOutputStream(BufferedOutputStream(FileOutputStream(file))).use { out ->
            fun ascii(s: String) = out.writeBytes(s)
            fun le(v: Int) { out.writeByte(v); out.writeByte(v shr 8); out.writeByte(v shr 16); out.writeByte(v shr 24) }
            ascii("RIFF"); le(36 + data.size); ascii("WAVE"); ascii("fmt "); le(16)
            out.writeByte(1); out.writeByte(0) // PCM format
            out.writeByte(1); out.writeByte(0) // mono channel
            le(rate); le(rate * 2)
            out.writeByte(2); out.writeByte(0) // block align
            out.writeByte(16); out.writeByte(0) // 16-bit samples
            ascii("data"); le(data.size); out.write(data)
        }
    }

    override fun onDestroy() {
        if (running) finishRecording()
        super.onDestroy()
    }
}
