package com.musetagger

import android.content.Context
import android.os.Build
import android.os.Environment
import android.util.Log
import java.io.File
import java.io.FileWriter
import java.io.PrintWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SessionMetadata(
    val sessionStart: Long,
    val sessionEnd: Long,
    val activityTag: String,
    val androidVersion: String,
    val androidSdkInt: Int,
    val deviceModel: String,
    val deviceManufacturer: String,
    val museName: String,
    val museMac: String,
    val brainflowVersion: String,
    val samplingRate: String,
)

data class TaggedSample(
    val timestamp: Double,
    val sessionOffsetMs: Long,
    val activityTag: String,
    val tp9: Double,
    val af7: Double,
    val af8: Double,
    val tp10: Double,
    val accelX: Double,
    val accelY: Double,
    val accelZ: Double,
)

class DataLogger(private val context: Context) {

    companion object {
        private const val TAG = "DataLogger"
        private const val CSV_HEADER = "timestamp,session_offset_ms,activity_tag," +
            "tp9,af7,af8,tp10," +
            "accel_x,accel_y,accel_z"
    }

    private val samples = mutableListOf<TaggedSample>()
    private var isRecording = false
    private var currentActivityTag: String = ""
    private var sessionStartTime: Long = 0L
    private var currentMuseName: String = ""
    private var currentMuseMac: String = ""

    var onSampleCountChanged: ((Int) -> Unit)? = null

    val sampleCount: Int get() = samples.size

    private var lastCountUpdate: Long = 0

    fun setMuseInfo(name: String, mac: String) {
        currentMuseName = name
        currentMuseMac = mac
    }

    fun startRecording(activityTag: String) {
        if (isRecording) return
        isRecording = true
        currentActivityTag = activityTag
        sessionStartTime = System.currentTimeMillis()
        samples.clear()
        Log.i(TAG, "Recording started: activity=$activityTag")
    }

    fun stopRecording(): SessionMetadata {
        isRecording = false
        val metadata = SessionMetadata(
            sessionStart = sessionStartTime,
            sessionEnd = System.currentTimeMillis(),
            activityTag = currentActivityTag,
            androidVersion = Build.VERSION.RELEASE,
            androidSdkInt = Build.VERSION.SDK_INT,
            deviceModel = Build.MODEL,
            deviceManufacturer = Build.MANUFACTURER,
            museName = currentMuseName,
            museMac = currentMuseMac,
            brainflowVersion = try { brainflow.BoardShim.get_version() } catch (e: Exception) { "unknown" },
            samplingRate = "256Hz",
        )
        Log.i(TAG, "Recording stopped: ${samples.size} samples, activity=${currentActivityTag}")
        return metadata
    }

    fun isCurrentlyRecording(): Boolean = isRecording

    fun addSample(
        eeg: EegSample,
        accel: AccelSample?,
    ) {
        if (!isRecording) return

        val sample = TaggedSample(
            timestamp = eeg.timestamp,
            sessionOffsetMs = System.currentTimeMillis() - sessionStartTime,
            activityTag = currentActivityTag,
            tp9 = eeg.tp9,
            af7 = eeg.af7,
            af8 = eeg.af8,
            tp10 = eeg.tp10,
            accelX = accel?.x ?: Double.NaN,
            accelY = accel?.y ?: Double.NaN,
            accelZ = accel?.z ?: Double.NaN,
        )
        samples.add(sample)
        val now = System.currentTimeMillis()
        if (now - lastCountUpdate > 500) {
            lastCountUpdate = now
            onSampleCountChanged?.invoke(samples.size)
        }
    }

    fun exportToCsv(metadata: SessionMetadata): File? {
        if (samples.isEmpty()) return null

        val dateStr = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(metadata.sessionStart))
        val safeActivity = metadata.activityTag.replace(Regex("[^a-zA-Z0-9]"), "_")
        val fileName = "muse_${safeActivity}_${dateStr}.csv"
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
            ?: context.filesDir
        val csvFile = File(dir, fileName)
        val metaFile = File(dir, fileName.replace(".csv", "_meta.json"))

        // Write CSV data
        PrintWriter(FileWriter(csvFile)).use { writer ->
            writer.println(CSV_HEADER)
            for (s in samples) {
                writer.println(
                    String.format(Locale.US, "%.6f,%d,%s,",
                        s.timestamp, s.sessionOffsetMs, s.activityTag) +
                    String.format(Locale.US, "%.4f,%.4f,%.4f,%.4f,",
                        s.tp9, s.af7, s.af8, s.tp10) +
                    "${s.accelX},${s.accelY},${s.accelZ}"
                )
            }
        }

        // Write metadata JSON
        PrintWriter(FileWriter(metaFile)).use { writer ->
            writer.println("{")
            writer.println("  \"session_start\": ${metadata.sessionStart},")
            writer.println("  \"session_end\": ${metadata.sessionEnd},")
            writer.println("  \"duration_ms\": ${metadata.sessionEnd - metadata.sessionStart},")
            writer.println("  \"activity_tag\": \"${metadata.activityTag}\",")
            writer.println("  \"android_version\": \"${metadata.androidVersion}\",")
            writer.println("  \"android_sdk_int\": ${metadata.androidSdkInt},")
            writer.println("  \"device_model\": \"${metadata.deviceModel}\",")
            writer.println("  \"device_manufacturer\": \"${metadata.deviceManufacturer}\",")
            writer.println("  \"muse_name\": \"${metadata.museName}\",")
            writer.println("  \"muse_mac\": \"${metadata.museMac}\",")
            writer.println("  \"brainflow_version\": \"${metadata.brainflowVersion}\",")
            writer.println("  \"sampling_rate\": \"${metadata.samplingRate}\",")
            writer.println("  \"sample_count\": ${samples.size}")
            writer.println("}")
        }

        Log.i(TAG, "Exported ${samples.size} samples to ${csvFile.absolutePath}")
        Log.i(TAG, "Metadata written to ${metaFile.absolutePath}")
        return csvFile
    }

    fun clear() {
        samples.clear()
        onSampleCountChanged?.invoke(0)
    }
}
