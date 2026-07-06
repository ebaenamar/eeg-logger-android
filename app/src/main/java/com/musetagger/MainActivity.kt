package com.musetagger

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import brainflow.BoardShim
import com.musetagger.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "MainActivity"
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var museManager: MuseConnectionManager
    private lateinit var dataLogger: DataLogger

    private var lastMetadata: SessionMetadata? = null
    private var lastAccel: AccelSample? = null

    private val defaultActivities = listOf(
        "Meditation",
        "Focused work",
        "Relaxation",
        "Reading",
        "Exercise",
        "Driving",
        "Resting",
        "Other",
    )
    private val activities = mutableListOf<String>()
    private lateinit var activityAdapter: ArrayAdapter<String>

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allGranted = results.values.all { it }
        if (allGranted) {
            Log.i(TAG, "All permissions granted")
        } else {
            Toast.makeText(this, "Bluetooth and location permissions are required", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        museManager = MuseConnectionManager(this)
        dataLogger = DataLogger(this)

        museManager.init()
        loadSavedTags()
        setupCallbacks()
        setupUI()
        ensurePermissions()
        updateDeviceInfo()
    }

    private fun setupCallbacks() {
        museManager.onConnectionStateChanged = { state ->
            updateConnectionStatus(state)
        }

        museManager.onUiUpdate = { sample ->
            if (sample != null) {
                binding.eegTp9.text = formatEeg(sample.tp9)
                binding.eegAf7.text = formatEeg(sample.af7)
                binding.eegAf8.text = formatEeg(sample.af8)
                binding.eegTp10.text = formatEeg(sample.tp10)
            }
        }

        museManager.onEegData = { sample ->
            if (dataLogger.isCurrentlyRecording()) {
                dataLogger.addSample(sample, lastAccel)
            }
        }

        museManager.onAccelData = { sample ->
            lastAccel = sample
        }

        museManager.onError = { msg ->
            runOnUiThread {
                Toast.makeText(this, "Error: $msg", Toast.LENGTH_LONG).show()
            }
        }

        dataLogger.onSampleCountChanged = { count ->
            runOnUiThread {
                binding.sampleCountText.text = getString(R.string.samples_collected, count)
            }
        }
    }

    private fun setupUI() {
        // Activity spinner with mutable list
        activityAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, activities)
        activityAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.activitySpinner.adapter = activityAdapter

        // Hide muse spinner (BrainFlow auto-discovers)
        binding.museSpinner.visibility = android.view.View.GONE
        binding.btnRefresh.visibility = android.view.View.GONE

        // Add custom tag button
        binding.btnAddTag.setOnClickListener {
            val tag = binding.customTagInput.text.toString().trim()
            if (tag.isNotEmpty()) {
                activities.add(tag)
                activityAdapter.notifyDataSetChanged()
                binding.activitySpinner.setSelection(activities.size - 1)
                binding.customTagInput.text.clear()
                saveTags()
                Toast.makeText(this, "Tag added: $tag", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnConnect.setOnClickListener {
            if (museManager.isBluetoothEnabled()) {
                dataLogger.setMuseInfo("Muse 2", "")
                museManager.connect()
                Toast.makeText(this, "Connecting to Muse 2…", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Enable Bluetooth", Toast.LENGTH_LONG).show()
            }
        }

        binding.btnDisconnect.setOnClickListener {
            museManager.disconnect()
        }

        binding.btnRecord.setOnClickListener {
            if (dataLogger.isCurrentlyRecording()) {
                val metadata = dataLogger.stopRecording()
                lastMetadata = metadata
                RecordingService.stop(this)
                binding.btnRecord.text = getString(R.string.start_recording)
                binding.btnRecord.setBackgroundColor(getColor(R.color.accent_green))
                Toast.makeText(this, "Recording stopped: ${dataLogger.sampleCount} samples", Toast.LENGTH_SHORT).show()
            } else {
                if (museManager.connState != ConnState.CONNECTED) {
                    Toast.makeText(this, "Connect to Muse first", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val activity = binding.activitySpinner.selectedItem as String
                dataLogger.startRecording(activity)
                RecordingService.start(this)
                binding.btnRecord.text = getString(R.string.stop_recording)
                binding.btnRecord.setBackgroundColor(getColor(R.color.accent_red))
                binding.sampleCountText.text = getString(R.string.samples_collected, 0)
            }
        }

        binding.btnExport.setOnClickListener {
            val metadata = lastMetadata
            if (metadata != null && dataLogger.sampleCount > 0) {
                val file = dataLogger.exportToCsv(metadata)
                if (file != null) {
                    Toast.makeText(this, getString(R.string.session_saved, file.absolutePath), Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, getString(R.string.no_data_to_export), Toast.LENGTH_SHORT).show()
                }
            } else {
                Toast.makeText(this, "Record a session first", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun updateConnectionStatus(state: ConnState) {
        runOnUiThread {
            when (state) {
                ConnState.DISCONNECTED -> {
                    binding.statusText.text = getString(R.string.status_disconnected)
                    binding.statusIndicator.background = getColor(R.color.accent_red).let { android.graphics.drawable.ColorDrawable(it) }
                    binding.btnConnect.isEnabled = true
                    binding.btnDisconnect.isEnabled = false
                }
                ConnState.CONNECTING -> {
                    binding.statusText.text = getString(R.string.status_connecting)
                    binding.statusIndicator.background = getColor(R.color.accent_amber).let { android.graphics.drawable.ColorDrawable(it) }
                    binding.btnConnect.isEnabled = false
                    binding.btnDisconnect.isEnabled = true
                }
                ConnState.CONNECTED -> {
                    binding.statusText.text = getString(R.string.status_connected)
                    binding.statusIndicator.background = getColor(R.color.accent_green).let { android.graphics.drawable.ColorDrawable(it) }
                    binding.btnConnect.isEnabled = false
                    binding.btnDisconnect.isEnabled = true
                }
            }
        }
    }

    private fun updateDeviceInfo() {
        val bfVersion = try { BoardShim.get_version() } catch (e: Exception) { "unknown" }
        val info = buildString {
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("BrainFlow: $bfVersion")
            appendLine("Sample rate: 256Hz (Muse 2)")
        }
        binding.deviceInfoText.text = info
    }

    private fun formatEeg(value: Double): String {
        return if (value.isNaN()) "—" else String.format("%8.1f", value)
    }

    private fun ensurePermissions() {
        val permissions = mutableListOf<String>()

        permissions.add(Manifest.permission.ACCESS_FINE_LOCATION)
        permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION)

        permissions.add(Manifest.permission.POST_NOTIFICATIONS)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions.add(Manifest.permission.BLUETOOTH_SCAN)
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
        }

        val toRequest = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (toRequest.isNotEmpty()) {
            permissionLauncher.launch(toRequest.toTypedArray())
        }
    }

    override fun onPause() {
        super.onPause()
        // Do NOT disconnect — keep recording in background via foreground service
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing && !dataLogger.isCurrentlyRecording()) {
            museManager.disconnect()
        }
    }

    private fun loadSavedTags() {
        val prefs = getSharedPreferences("musetagger", Context.MODE_PRIVATE)
        val savedTags = prefs.getStringSet("custom_tags", emptySet()) ?: emptySet()
        activities.clear()
        activities.addAll(defaultActivities)
        activities.addAll(savedTags)
    }

    private fun saveTags() {
        val prefs = getSharedPreferences("musetagger", Context.MODE_PRIVATE)
        val customTags = activities.filter { it !in defaultActivities }.toSet()
        prefs.edit().putStringSet("custom_tags", customTags).apply()
        Log.i(TAG, "Saved ${customTags.size} custom tags")
    }
}
