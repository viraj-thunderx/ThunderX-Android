package com.thunderx.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {
    private val bg = Color.rgb(12, 16, 25)
    private val panel = Color.rgb(25, 32, 45)
    private val accent = Color.rgb(80, 190, 255)
    private val white = Color.WHITE
    private val muted = Color.rgb(170, 184, 202)
    private val systemEq = SystemEqualizerController()
    private lateinit var audioPlayer: ThunderAudioPlayer
    private lateinit var playbackStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        audioPlayer = ThunderAudioPlayer(this)

        val scroll = ScrollView(this).apply { setBackgroundColor(bg) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 28, 20, 28)
        }
        scroll.addView(root)
        setContentView(scroll)

        val title = TextView(this).apply {
            text = "THUNDER X"
            textSize = 28f
            setTextColor(accent)
            gravity = Gravity.CENTER
        }
        root.addView(title, matchWrap())
        addText(root, "ADVANCED AUDIO CONTROL", 12f, muted, true)
        addText(root, "Thunder X Music Player", 22f, white, true)
        addButton(root, "फोनमधून गाणं निवडा") { openAudioPicker() }
        addButton(root, "प्ले थांबवा") { audioPlayer.stop(); playbackStatus.text = "प्ले थांबवला" }
        playbackStatus = addText(root, "गाणं निवडण्यासाठी वरचं बटण दाबा.", 13f, accent, false)

        addText(root, "16-Band Equalizer", 22f, white, true)
        val eqAvailable = systemEq.open()
        val statusMessage = if (eqAvailable) "Android EQ effect opened • ${systemEq.bandCount()} device bands • external audio routing not verified" else "Android system EQ unavailable • in-app player DSP is separate"
        val status = addText(root, statusMessage, 12f, muted, false)
        status.setPadding(0, 4, 0, 18)

        addToggle(root, "Master control (setup pending)", true)
        addToggle(root, "One-tap Bypass (setup pending)", false)
        addSlider(root, "Preamp (in-app player)", "-15 dB", "+15 dB", 15) { gain ->
            audioPlayer.setPreampDb(gain)
        }

        val bands = listOf(
            "25 Hz", "40 Hz", "63 Hz", "100 Hz",
            "160 Hz", "250 Hz", "400 Hz", "630 Hz",
            "1 kHz", "1.6 kHz", "2.5 kHz", "4 kHz",
            "6.3 kHz", "10 kHz", "12.5 kHz", "16 kHz"
        )
        val frequencies = intArrayOf(25, 40, 63, 100, 160, 250, 400, 630, 1000, 1600, 2500, 4000, 6300, 10000, 12500, 16000)
        bands.forEachIndexed { index, band ->
            addSlider(root, band, "-15 dB", "+15 dB", 15) { gain ->
                audioPlayer.setBandGainDb(index, gain)
                systemEq.setGainForFrequency(frequencies[index], gain)
            }
        }

        addText(root, "टीप: निवडलेल्या फाइलचा आवाज Thunder X च्या PCM प्लेयरमधून DSP करून वाजवला जातो. Spotify किंवा इतर ॲप्सचा आवाज यातून बदलत नाही. फोनवर प्रत्यक्ष चाचणी बाकी आहे. Master आणि Bypass नियंत्रणं अजून तयार नाहीत.", 13f, muted, false)
    }

    private fun openAudioPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
        }
        startActivityForResult(intent, PICK_AUDIO_REQUEST)
    }

    @Deprecated("Legacy activity result used for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_AUDIO_REQUEST && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            playbackStatus.text = "गाणं उघडत आहे..."
            audioPlayer.play(uri) { message ->
                runOnUiThread { playbackStatus.text = message }
            }
        }
    }

    override fun onDestroy() {
        audioPlayer.stop()
        systemEq.close()
        super.onDestroy()
    }

    private fun addButton(root: LinearLayout, label: String, action: () -> Unit) {
        val button = Button(this).apply {
            text = label
            setOnClickListener { action() }
        }
        val lp = matchWrap()
        lp.bottomMargin = 8
        root.addView(button, lp)
    }

    private fun addToggle(root: LinearLayout, label: String, checked: Boolean) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(14, 10, 14, 10)
            setBackgroundColor(panel)
        }
        val text = TextView(this).apply {
            this.text = label
            textSize = 16f
            setTextColor(white)
        }
        val toggle = Switch(this).apply {
            isChecked = checked
            setTextColor(white)
        }
        row.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(toggle)
        val lp = matchWrap()
        lp.bottomMargin = 10
        root.addView(row, lp)
    }

    private fun addSlider(root: LinearLayout, label: String, low: String, high: String, initial: Int, onGainChanged: ((Int) -> Unit)? = null) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14, 8, 14, 8)
            setBackgroundColor(panel)
        }
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val name = TextView(this).apply {
            text = label
            textSize = 14f
            setTextColor(white)
        }
        val value = TextView(this).apply {
            text = "0 dB"
            textSize = 14f
            setTextColor(accent)
            gravity = Gravity.END
        }
        line.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        line.addView(value, LinearLayout.LayoutParams(WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(line)
        val seek = SeekBar(this).apply {
            max = 30
            progress = initial
            progressTintList = android.content.res.ColorStateList.valueOf(accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(accent)
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                val gain = progress - 15
                value.text = "$gain dB"
                onGainChanged?.invoke(gain)
            }
            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) {}
        })
        card.addView(seek)
        val range = TextView(this).apply {
            text = "$low                                      $high"
            textSize = 10f
            setTextColor(muted)
        }
        card.addView(range)
        val lp = matchWrap()
        lp.bottomMargin = 8
        root.addView(card, lp)
    }

    private fun addText(root: LinearLayout, value: String, size: Float, color: Int, bold: Boolean): TextView {
        val view = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, 8, 0, 8)
        }
        root.addView(view, matchWrap())
        return view
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )

    companion object {
        private const val WRAP_CONTENT = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val PICK_AUDIO_REQUEST = 4107
    }
}
