package com.musetagger

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import brainflow.BoardIds
import brainflow.BoardShim
import brainflow.BrainFlowInputParams
import brainflow.BrainFlowPresets
import java.util.concurrent.atomic.AtomicBoolean

enum class ConnState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED
}

data class EegSample(
    val timestamp: Double,
    val tp9: Double,
    val af7: Double,
    val af8: Double,
    val tp10: Double,
)

data class AccelSample(
    val timestamp: Double,
    val x: Double,
    val y: Double,
    val z: Double,
)

class MuseConnectionManager(private val context: Context) {

    companion object {
        private const val TAG = "MuseConnectionManager"
        private val BOARD_ID = BoardIds.MUSE_2_BOARD.get_code()
    }

    private val handler = Handler(Looper.getMainLooper())
    private var boardShim: BoardShim? = null
    private var pollThread: Thread? = null
    private val polling = AtomicBoolean(false)

    private var eegChannels: IntArray = intArrayOf()
    private var accelChannels: IntArray = intArrayOf()
    private var eegTimestampChannel: Int = -1
    private var accelTimestampChannel: Int = -1
    private var samplingRate: Int = 0
    private var accelSamplingRate: Int = 0
    private var hasAccel: Boolean = false

    var connState: ConnState = ConnState.DISCONNECTED
        private set

    var onConnectionStateChanged: ((ConnState) -> Unit)? = null
    var onEegData: ((EegSample) -> Unit)? = null
    var onAccelData: ((AccelSample) -> Unit)? = null
    var onUiUpdate: ((EegSample?) -> Unit)? = null
    var onBattery: ((Int) -> Unit)? = null
    var onError: ((String) -> Unit)? = null

    private var lastUiUpdate: Long = 0

    fun init() {
        try {
            BoardShim.enable_dev_board_logger()
            Log.i(TAG, "BrainFlow version: ${BoardShim.get_version()}")
        } catch (e: Exception) {
            Log.w(TAG, "Could not enable BrainFlow logger", e)
        }
    }

    fun isBluetoothEnabled(): Boolean {
        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return bm?.adapter?.isEnabled == true
    }

    fun connect(macAddress: String? = null) {
        if (connState != ConnState.DISCONNECTED) return

        try {
            BoardShim.release_all_sessions()
        } catch (e: Exception) {
            Log.w(TAG, "release_all_sessions failed", e)
        }

        setConnState(ConnState.CONNECTING)

        Thread(Runnable {
            try {
                val params = BrainFlowInputParams()
                params.timeout = 20
                if (!macAddress.isNullOrEmpty()) {
                    params.mac_address = macAddress
                }

                Log.i(TAG, "Creating BoardShim: boardId=$BOARD_ID, mac=$macAddress")
                val board = BoardShim(BOARD_ID, params)
                Log.i(TAG, "Preparing session...")
                board.prepare_session()
                Log.i(TAG, "Session prepared, starting stream...")
                board.start_stream()
                Log.i(TAG, "Stream started")

                boardShim = board
                samplingRate = BoardShim.get_sampling_rate(BOARD_ID)
                eegChannels = BoardShim.get_eeg_channels(BOARD_ID)
                eegTimestampChannel = BoardShim.get_timestamp_channel(BOARD_ID)
                try {
                    accelChannels = BoardShim.get_accel_channels(BOARD_ID, BrainFlowPresets.AUXILIARY_PRESET)
                    accelTimestampChannel = BoardShim.get_timestamp_channel(BOARD_ID, BrainFlowPresets.AUXILIARY_PRESET)
                    accelSamplingRate = BoardShim.get_sampling_rate(BOARD_ID, BrainFlowPresets.AUXILIARY_PRESET)
                    hasAccel = accelChannels.isNotEmpty()
                } catch (e: Exception) {
                    Log.w(TAG, "No accel channels for this board", e)
                    hasAccel = false
                }

                Log.i(TAG, "EEG: rate=$samplingRate, channels=${eegChannels.contentToString()}, ts=$eegTimestampChannel")
                Log.i(TAG, "Accel: rate=$accelSamplingRate, channels=${accelChannels.contentToString()}, ts=$accelTimestampChannel, enabled=$hasAccel")

                setConnState(ConnState.CONNECTED)
                startPolling()
            } catch (e: Exception) {
                Log.e(TAG, "Connection failed", e)
                setConnState(ConnState.DISCONNECTED)
                handler.post { onError?.invoke(e.message ?: "Connection failed") }
            }
        }, "BrainFlowConnect").start()
    }

    fun disconnect() {
        stopPolling()
        val board = boardShim
        boardShim = null
        if (board != null) {
            Thread(Runnable {
                try {
                    board.stop_stream()
                    board.release_session()
                } catch (e: Exception) {
                    Log.e(TAG, "Disconnect error", e)
                }
                try {
                    BoardShim.release_all_sessions()
                } catch (e: Exception) {
                    Log.w(TAG, "release_all_sessions after disconnect", e)
                }
                setConnState(ConnState.DISCONNECTED)
            }, "BrainFlowDisconnect").start()
        } else {
            try {
                BoardShim.release_all_sessions()
            } catch (e: Exception) {
                Log.w(TAG, "release_all_sessions (no board)", e)
            }
            setConnState(ConnState.DISCONNECTED)
        }
    }

    private fun startPolling() {
        polling.set(true)
        pollThread = Thread(Runnable {
            val pollIntervalMs = 50L
            while (polling.get()) {
                try {
                    val board = boardShim ?: break

                    // Read EEG data (default preset, 256Hz)
                    val eegCount = board.get_board_data_count()
                    if (eegCount > 0) {
                        val eegData = board.get_current_board_data(eegCount)
                        processEegData(eegData)
                    }

                    // Read accel data (auxiliary preset, 52Hz)
                    if (hasAccel) {
                        try {
                            val accelCount = board.get_board_data_count(BrainFlowPresets.AUXILIARY_PRESET)
                            if (accelCount > 0) {
                                val accelData = board.get_current_board_data(accelCount, BrainFlowPresets.AUXILIARY_PRESET)
                                processAccelData(accelData)
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "Accel poll error", e)
                        }
                    }

                    Thread.sleep(pollIntervalMs)
                } catch (e: Exception) {
                    Log.e(TAG, "Polling error", e)
                    break
                }
            }
        }, "BrainFlowPoll")
        pollThread?.start()
    }

    private fun stopPolling() {
        polling.set(false)
        pollThread?.interrupt()
        pollThread = null
    }

    private fun processEegData(data: Array<DoubleArray>) {
        if (data.isEmpty() || eegChannels.isEmpty()) return
        val numSamples = data[0].size
        var lastEeg: EegSample? = null

        for (i in 0 until numSamples) {
            val ts = if (eegTimestampChannel >= 0) data[eegTimestampChannel][i] else System.currentTimeMillis() / 1000.0
            lastEeg = EegSample(
                timestamp = ts,
                tp9 = data[eegChannels[0]][i],
                af7 = data[eegChannels[1]][i],
                af8 = data[eegChannels[2]][i],
                tp10 = data[eegChannels[3]][i],
            )
        }

        if (lastEeg != null) {
            onEegData?.invoke(lastEeg)

            val now = System.currentTimeMillis()
            if (now - lastUiUpdate > 250) {
                lastUiUpdate = now
                val uiEeg = lastEeg
                handler.post { onUiUpdate?.invoke(uiEeg) }
            }
        }
    }

    private fun processAccelData(data: Array<DoubleArray>) {
        if (data.isEmpty() || accelChannels.isEmpty()) return
        val numSamples = data[0].size
        var lastAccel: AccelSample? = null

        for (i in 0 until numSamples) {
            val ts = if (accelTimestampChannel >= 0) data[accelTimestampChannel][i] else System.currentTimeMillis() / 1000.0
            lastAccel = AccelSample(
                timestamp = ts,
                x = data[accelChannels[0]][i],
                y = data[accelChannels[1]][i],
                z = data[accelChannels[2]][i],
            )
        }

        if (lastAccel != null) {
            onAccelData?.invoke(lastAccel)
        }
    }

    private fun setConnState(state: ConnState) {
        connState = state
        handler.post { onConnectionStateChanged?.invoke(state) }
    }

    fun onPause() {
        // Keep session alive across activity pauses
    }

    fun getBoardData(maxSamples: Int): Array<DoubleArray>? {
        return try {
            boardShim?.get_current_board_data(maxSamples)
        } catch (e: Exception) {
            null
        }
    }

    fun getEegChannels(): IntArray = eegChannels
    fun getAccelChannels(): IntArray = accelChannels
    fun getTimestampChannel(): Int = eegTimestampChannel
    fun getSamplingRate(): Int = samplingRate
}
