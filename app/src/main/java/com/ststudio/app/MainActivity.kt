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
        val root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
        val header = LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL; setPadding(20,18,20,14) }
        header.addView(TextView(this).apply { text="ST  STUDIO"; textSize=23f; setTextColor(Color.WHITE); typeface=android.graphics.Typeface.DEFAULT_BOLD }, LinearLayout.LayoutParams(0,-2,1f))
        val settings = whiteButton("⚙")
        settings.setOnClickListener { showPage("SETTINGS") }
        header.addView(settings); root.addView(header)
        val pageTitle=TextView(this).apply { text="MY PROJECTS"; textSize=13f; letterSpacing=.12f; setTextColor(Color.LTGRAY); setPadding(20,10,20,10) }
        root.addView(pageTitle)
        val content=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(16,8,16,16) }
        root.addView(ScrollView(this).apply { addView(content) },LinearLayout.LayoutParams(-1,0,1f))
        fun card(name:String, date:String) {
            val c=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL; setPadding(14,14,8,14); setBackgroundColor(Color.rgb(20,20,20)) }
            val d=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
            d.addView(TextView(this).apply { text=name; textSize=16f; setTextColor(Color.WHITE); typeface=android.graphics.Typeface.DEFAULT_BOLD })
            d.addView(TextView(this).apply { text=date; textSize=11f; setTextColor(Color.GRAY) })
            c.addView(d,LinearLayout.LayoutParams(0,-2,1f))
            val open=whiteButton("OPEN"); open.setOnClickListener { showPage("STUDIO") }; c.addView(open)
            val del=whiteButton("×"); del.setOnClickListener { android.app.AlertDialog.Builder(this).setTitle("Delete project?").setMessage("Remove this project from the list?").setNegativeButton("CANCEL",null).setPositiveButton("DELETE") { _,_->content.removeView(c) }.show() }; c.addView(del)
            content.addView(c); content.addView(Space(this),LinearLayout.LayoutParams(1,10))
        }
        fun home() {
            pageTitle.text="MY PROJECTS"; content.removeAllViews()
            val n=whiteButton("+   NEW PROJECT"); n.setOnClickListener { card("Untitled Project","Just now"); showPage("STUDIO") }
            content.addView(n,LinearLayout.LayoutParams(-1,54))
            content.addView(TextView(this).apply { text="YOUR WORKSPACE"; textSize=11f; setTextColor(Color.GRAY); setPadding(2,18,0,8) })
            card("STUDIO SESSION","Local recording workspace")
        }
        fun studio() {
            pageTitle.text="STUDIO  /  MULTITRACK"; content.removeAllViews()
            content.addView(TextView(this).apply { text="Untitled Project"; textSize=21f; setTextColor(Color.WHITE); typeface=android.graphics.Typeface.DEFAULT_BOLD })
            content.addView(TextView(this).apply { text="44.1 kHz  •  WAV"; textSize=11f; setTextColor(Color.GRAY) })
            val timeline=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(12,14,12,14); setBackgroundColor(Color.rgb(19,19,19)) }
            timeline.addView(TextView(this).apply { text="TRACK 01     VOCAL"; setTextColor(Color.WHITE); textSize=12f })
            timeline.addView(TextView(this).apply { text="▂▅▃▆▂▇▃▅▂▆▃▅▇▂▅▃▆▂▇▃▅▂▆"; setTextColor(Color.WHITE); textSize=20f; setPadding(0,14,0,14) })
            timeline.addView(TextView(this).apply { text="00:00       00:15       00:30       00:45"; setTextColor(Color.GRAY); textSize=10f })
            content.addView(timeline,LinearLayout.LayoutParams(-1,-2))
            val row=LinearLayout(this).apply { gravity=Gravity.CENTER; setPadding(0,12,0,12) }
            for (s in listOf("↶","▶","↷")) { val q=whiteButton(s); q.setOnClickListener { status.text=if(s=="▶") "PLAYBACK CONTROL" else if(s=="↶") "UNDO" else "REDO" }; row.addView(q) }
            content.addView(row)
            recordButton=whiteButton("●  RECORD")
            recordButton.setOnClickListener {
                if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),10); return@setOnClickListener }
                try { startRecording(); status.text="● RECORDING"; recordButton.isEnabled=false; stopButton.isEnabled=true } catch(ex:Exception) { status.text="Microphone error" }
            }
            stopButton=whiteButton("■  STOP & SAVE"); stopButton.isEnabled=false; stopButton.setOnClickListener { finishRecording() }
            content.addView(recordButton,LinearLayout.LayoutParams(-1,52)); content.addView(stopButton,LinearLayout.LayoutParams(-1,48))
            status=TextView(this).apply { text="● READY"; setTextColor(Color.WHITE) }; saved=TextView(this).apply { text="No recording yet."; setTextColor(Color.GRAY) }
            content.addView(status); content.addView(saved)
            for (p in listOf("FX FILTER","AUTOTUNE","LYRICS","MIXER")) { val q=whiteButton(p); q.setOnClickListener { showPage(p) }; content.addView(q,LinearLayout.LayoutParams(-1,46)) }
        }
        fun tool(p:String) {
            pageTitle.text=p; content.removeAllViews()
            when(p) {
                "FX FILTER" -> { content.addView(TextView(this).apply { text="VOCAL EFFECTS"; textSize=19f; setTextColor(Color.WHITE) }); addSwitch(content,"Tone Filter",{filterOn=it}); addSwitch(content,"Echo",{echoOn=it}); addSwitch(content,"Reverb",{reverbOn=it}); addSwitch(content,"Compressor",{compressorOn=it}); content.addView(TextView(this).apply { text="INPUT GAIN"; setTextColor(Color.WHITE) }); content.addView(SeekBar(this).apply { max=200; progress=100; setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(s:SeekBar?,v:Int,u:Boolean){gain=v/100f}; override fun onStartTrackingTouch(s:SeekBar?){}; override fun onStopTrackingTouch(s:SeekBar?){} }) }) }
                "AUTOTUNE" -> content.addView(TextView(this).apply { text="Pitch correction is not implemented in this build yet."; setTextColor(Color.WHITE); textSize=15f })
                "LYRICS" -> { content.addView(TextView(this).apply { text="LYRICS / NOTES"; setTextColor(Color.WHITE); textSize=18f }); content.addView(EditText(this).apply { hint="Write your lyrics here…"; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE); minLines=10; setBackgroundColor(Color.rgb(22,22,22)) }) }
                "MIXER" -> { content.addView(TextView(this).apply { text="TRACK MIXER"; setTextColor(Color.WHITE); textSize=18f }); for(t in listOf("VOCAL","MASTER")) { content.addView(TextView(this).apply { text=t; setTextColor(Color.WHITE) }); content.addView(SeekBar(this).apply { max=100; progress=85 }) } }
                else -> content.addView(TextView(this).apply { text="ST STUDIO SETTINGS"; setTextColor(Color.WHITE); textSize=18f })
            }
        }
        showPage = { p -> when(p) { "HOME"->home(); "STUDIO"->studio(); else->tool(p) } }
        home()
        val nav=LinearLayout(this).apply { gravity=Gravity.CENTER; setPadding(8,6,8,6); setBackgroundColor(Color.rgb(12,12,12)) }
        for ((label,p) in listOf("＋" to "HOME","STUDIO" to "STUDIO","PROFILE" to "SETTINGS")) { val q=whiteButton(label); q.setOnClickListener { showPage(p) }; nav.addView(q,LinearLayout.LayoutParams(0,48,1f)) }
        root.addView(nav); setContentView(root)
    }

    private var showPage: ((String)->Unit) = {}
    private fun whiteButton(label:String):Button = Button(this).apply { text=label; textSize=12f; isAllCaps=false; setTextColor(Color.WHITE); setBackgroundColor(Color.rgb(38,38,38)) }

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
