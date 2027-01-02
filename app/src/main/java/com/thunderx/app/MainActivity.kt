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
    private lateinit var audioPlayer: ThunderAudioPlayer
    private lateinit var playbackStatus: TextView
    private lateinit var preferences: android.content.SharedPreferences
    private var masterEnabled = true
    private var bypassEnabled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferences = getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE)
        audioPlayer = ThunderAudioPlayer(this)

        masterEnabled = preferences.getBoolean(KEY_MASTER_ENABLED, true)
        bypassEnabled = preferences.getBoolean(KEY_BYPASS_ENABLED, false)
        audioPlayer.setDspEnabled(masterEnabled && !bypassEnabled)

        val savedPreamp = preferences.getInt(KEY_PREAMP_DB, 0).coerceIn(-15, 15)
        audioPlayer.setPreampDb(savedPreamp)
        val savedBands = IntArray(16) { index ->
            preferences.getInt(bandKey(index), 0).coerceIn(-15, 15).also {
                audioPlayer.setBandGainDb(index, it)
            }
        }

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
        addText(root, "In-app PCM DSP सक्रिय • फोनचा global/system EQ बदललेला नाही", 12f, muted, false)

        addToggle(root, "Master Control", masterEnabled) { enabled ->
            masterEnabled = enabled
            preferences.edit().putBoolean(KEY_MASTER_ENABLED, enabled).apply()
            audioPlayer.setDspEnabled(masterEnabled && !bypassEnabled)
        }
        addToggle(root, "One-tap Bypass", bypassEnabled) { enabled ->
            bypassEnabled = enabled
            preferences.edit().putBoolean(KEY_BYPASS_ENABLED, enabled).apply()
            audioPlayer.setDspEnabled(masterEnabled && !bypassEnabled)
        }

        val preampSlider = addSlider(
            root, "Preamp (in-app player)", "-15 dB", "+15 dB", savedPreamp + 15
        ) { gain ->
            preferences.edit().putInt(KEY_PREAMP_DB, gain).apply()
            audioPlayer.setPreampDb(gain)
        }

        val bands = listOf(
            "25 Hz", "40 Hz", "63 Hz", "100 Hz",
            "160 Hz", "250 Hz", "400 Hz", "630 Hz",
            "1 kHz", "1.6 kHz", "2.5 kHz", "4 kHz",
            "6.3 kHz", "10 kHz", "12.5 kHz", "16 kHz"
        )
        val bandSliders = bands.mapIndexed { index, band ->
            addSlider(root, band, "-15 dB", "+15 dB", savedBands[index] + 15) { gain ->
                preferences.edit().putInt(bandKey(index), gain).apply()
                audioPlayer.setBandGainDb(index, gain)
            }
        }

        addButton(root, "EQ Reset — Preamp आणि सर्व बँड 0 dB") {
            preampSlider.progress = 15
            bandSliders.forEach { it.progress = 15 }
            val editor = preferences.edit().putInt(KEY_PREAMP_DB, 0)
            bandSliders.indices.forEach { editor.putInt(bandKey(it), 0) }
            editor.apply()
            audioPlayer.resetEq()
        }

        addText(root, "टीप: निवडलेल्या फाइलचा आवाज Thunder X च्या PCM प्लेयरमधून DSP करून वाजवला जातो. Spotify किंवा इतर ॲप्सचा आवाज यातून बदलत नाही. फोनवर प्रत्यक्ष चाचणी बाकी आहे. Master Control आणि One-tap Bypass हे निवडलेल्या फाइलच्या DSP प्रक्रियेला नियंत्रित करतात.", 13f, muted, false)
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

    private fun addToggle(root: LinearLayout, label: String, checked: Boolean, onChanged: (Boolean) -> Unit) {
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
        toggle.setOnCheckedChangeListener { _, isChecked -> onChanged(isChecked) }
        row.addView(toggle)
        val lp = matchWrap()
        lp.bottomMargin = 10
        root.addView(row, lp)
    }

    private fun addSlider(
        root: LinearLayout,
        label: String,
        low: String,
        high: String,
        initial: Int,
        onGainChanged: ((Int) -> Unit)? = null
    ): SeekBar {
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
            progress = initial.coerceIn(0, 30)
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
        value.text = "${seek.progress - 15} dB"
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
        return seek
    }

    private fun bandKey(index: Int) = "eq_band_$index"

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
        private const val PREFERENCES_NAME = "thunder_x_audio_settings"
        private const val KEY_MASTER_ENABLED = "master_enabled"
        private const val KEY_BYPASS_ENABLED = "bypass_enabled"
        private const val KEY_PREAMP_DB = "preamp_db"
    }
}
