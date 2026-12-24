package com.ststudio.app

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.AudioManager
import android.os.Bundle
import android.os.Process
import android.widget.*
import android.graphics.Color
import java.io.*

class MainActivity : Activity() {
    private val green = Color.rgb(32, 190, 105)
    private var recorder: AudioRecord? = null
    private var track: AudioTrack? = null
    @Volatile private var running = false
    @Volatile private var tune = false
    @Volatile private var reverb = false
    @Volatile private var gain = 1.0f
    private var worker: Thread? = null
    private val sampleRate = 44100
    private var outputFile: File? = null
    private val pcm = ArrayList<Short>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(12, 35, 24)
        window.navigationBarColor = Color.BLACK
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 10)
        }
        buildUi()
    }

    private fun buildUi() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 28, 22, 20)
            setBackgroundColor(Color.rgb(9, 19, 14))
        }
        fun label(s:String, size:Float, color:Int=Color.WHITE) = TextView(this).apply {
            text=s; textSize=size; setTextColor(color); setPadding(0,8,0,8)
        }
        page.addView(label("ST STUDIO", 30f, green))
        page.addView(label("MOBILE RECORDING STUDIO  •  v1.0", 11f, Color.LTGRAY))
        page.addView(label("VOCAL RECORDING", 18f))
        page.addView(label("Gunakan earphone untuk menghindari feedback saat monitoring.", 13f, Color.LTGRAY))
        val status=label("● SIAP MEREKAM",14f,green)
        page.addView(status)
        val record=Button(this).apply { text="●  MULAI REKAM"; setTextColor(Color.WHITE); setBackgroundColor(green) }
        page.addView(record)
        val stop=Button(this).apply { text="■  STOP & SIMPAN"; isEnabled=false }
        page.addView(stop)
        page.addView(label("EFEK REAL-TIME",18f))
        val auto=Switch(this).apply { text="AutoTune (eksperimental)"; setTextColor(Color.WHITE); setOnCheckedChangeListener { _,v -> tune=v } }
        page.addView(auto)
        val echo=Switch(this).apply { text="Reverb sederhana"; setTextColor(Color.WHITE); setOnCheckedChangeListener { _,v -> reverb=v } }
        page.addView(echo)
        page.addView(label("Input gain",14f))
        val volume=SeekBar(this).apply { max=200; progress=100; setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
            override fun onProgressChanged(s:SeekBar?,p:Int,u:Boolean){ gain=p/100f }
            override fun onStartTrackingTouch(s:SeekBar?) {}
            override fun onStopTrackingTouch(s:SeekBar?) {}
        }) }
        page.addView(volume)
        page.addView(label("PRESET SUARA",18f))
        val presets=arrayOf("Natural Vocal","Studio Clean","Rap Vocal","Warm Vocal","Echo Vocal","Deep Voice")
        val spinner=Spinner(this).apply { adapter=ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,presets) }
        page.addView(spinner)
        page.addView(label("Preset dasar; efek lanjutan memerlukan implementasi DSP tambahan.",12f,Color.LTGRAY))
        page.addView(label("REKAMAN TERSIMPAN",18f))
        val fileLabel=label("Belum ada rekaman.",13f,Color.LTGRAY)
        page.addView(fileLabel)
        page.addView(Space(this), LinearLayout.LayoutParams(1,0,1f))
        page.addView(label("ST STUDIO  •  Audio diproses lokal di perangkat",11f,Color.GRAY))
        setContentView(page)

        record.setOnClickListener {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),10); return@setOnClickListener
            }
            try {
                startAudio()
                status.text="● SEDANG MEREKAM"; record.isEnabled=false; stop.isEnabled=true
            } catch (e:Exception) { status.text="Gagal membuka mikrofon: ${e.message}" }
        }
        stop.setOnClickListener {
            stopAudio()
            status.text="● REKAMAN SELESAI"; record.isEnabled=true; stop.isEnabled=false
            outputFile?.let { fileLabel.text="Tersimpan: ${it.name}\n${it.absolutePath}" }
        }
    }

    private fun startAudio() {
        val min=AudioRecord.getMinBufferSize(sampleRate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
        val outMin=AudioTrack.getMinBufferSize(sampleRate,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT)
        val size=maxOf(min,outMin,4096)
        recorder=AudioRecord(MediaRecorder.AudioSource.MIC,sampleRate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,size)
        track=AudioTrack(AudioManager.STREAM_MUSIC,sampleRate,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT,size,AudioTrack.MODE_STREAM)
        if(recorder?.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("Mikrofon tidak tersedia")
        pcm.clear(); running=true
        recorder!!.startRecording(); track!!.play()
        worker=Thread {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val buffer=ShortArray(1024)
            while(running) {
                val n=recorder?.read(buffer,0,buffer.size) ?: 0
                if(n>0) {
                    val processed=ShortArray(n)
                    synchronized(pcm) { for(i in 0 until n) pcm.add(buffer[i]) }
                    for(i in 0 until n) {
                        var x=(buffer[i]*gain).toInt().coerceIn(-32768,32767)
                        if(reverb && i>0) x=(x + processed[i-1]*0.18f).toInt().coerceIn(-32768,32767)
                        // Placeholder only: no pitch correction algorithm is applied here.
                        if(tune) x=x
                        processed[i]=x.toShort()
                    }
                    track?.write(processed,0,n)
                }
            }
        }.apply { start() }
    }

    private fun stopAudio() {
        running=false
        try { worker?.join(500) } catch (_:Exception) {}
        try { recorder?.stop() } catch (_:Exception) {}
        try { track?.stop() } catch (_:Exception) {}
        recorder?.release(); track?.release(); recorder=null; track=null
        val dir=getExternalFilesDir(android.os.Environment.DIRECTORY_MUSIC) ?: filesDir
        outputFile=File(dir,"ST_STUDIO_${System.currentTimeMillis()}.wav")
        writeWav(outputFile!!)
    }

    private fun writeWav(file:File) {
        val data:ByteArray
        synchronized(pcm) {
            val bytes=ByteArray(pcm.size*2)
            for(i in pcm.indices) {
                val v=pcm[i].toInt()
                bytes[i*2]=(v and 255).toByte(); bytes[i*2+1]=((v shr 8) and 255).toByte()
            }
            data=bytes
        }
        DataOutputStream(BufferedOutputStream(FileOutputStream(file))).use { o ->
            fun ascii(s:String){ o.writeBytes(s) }
            fun le(v:Int){ o.writeByte(v and 255); o.writeByte((v shr 8) and 255); o.writeByte((v shr 16) and 255); o.writeByte((v shr 24) and 255) }
            ascii("RIFF"); le(36+data.size); ascii("WAVE"); ascii("fmt "); le(16)
            o.writeByte(1); o.writeByte(0); o.writeByte(1); o.writeByte(0)
            le(sampleRate); le(sampleRate*2); o.writeByte(2); o.writeByte(0); o.writeByte(16); o.writeByte(0)
            ascii("data"); le(data.size); o.write(data)
        }
    }

    override fun onDestroy() { if(running) stopAudio(); super.onDestroy() }
}
