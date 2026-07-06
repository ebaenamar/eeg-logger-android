# EEG Logger Android

Android app for recording and tagging EEG data from the Muse 2 headset using [BrainFlow](https://brainflow.org/), a unified API for consumer-grade BCI devices.

## Features

- **BrainFlow integration** — replaces the discontinued libmuse SDK with BrainFlow's BoardShim API for reliable BLE connectivity on Android 13+
- **4-channel EEG streaming** — TP9, AF7, AF8, TP10 at 256 Hz (Muse 2 native rate)
- **Accelerometer & gyroscope** — 3-axis accel at 52 Hz via BrainFlow's auxiliary preset
- **Activity tagging** — select from preset activities or add custom tags that persist across sessions
- **Background recording** — foreground service keeps recording even when the app is minimized
- **CSV export** — timestamped CSV files with companion JSON metadata for downstream analysis
- **Live data display** — real-time EEG values with throttled UI updates to prevent freezing
- **Session metadata** — device info, Android version, BrainFlow version, sampling rate, sample count

## Requirements

- Android device running Android 12 (API 31) or higher
- Muse 2 headset (turned on and nearby)
- Bluetooth enabled
- Location permissions granted (required for BLE scanning on Android)
- ARM64 architecture (arm64-v8a) or ARMv7 (armeabi-v7a)

## Setup

### 1. BrainFlow AAR

The BrainFlow Android library (`brainflow-android.aar`) is included in `app/libs/`. No additional downloads needed.

### 2. Build

```bash
# Set JAVA_HOME to Android Studio's JDK
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"

# Build debug APK
./gradlew assembleDebug
```

The APK will be at `app/build/outputs/apk/debug/app-debug.apk`.

### 3. Install

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### 4. Run

1. Turn on your Muse 2 headset
2. Enable Bluetooth on your phone
3. Open EEG Logger
4. Grant Bluetooth and location permissions when prompted
5. Tap **Connect** — BrainFlow auto-discovers and connects to the nearest Muse 2

## Usage

1. **Connect** to the Muse 2
2. **Select an activity** from the dropdown (Meditation, Focused work, Relaxation, etc.)
3. **Add custom tags** — type a tag name and tap **Add Tag** to insert it into the activity list (saved across sessions)
4. Tap **Start Recording**
5. Perform your activity — the app can be minimized; recording continues in the background
6. Tap **Stop Recording** when done
7. Tap **Export CSV** to save the session data

## Data Format

### CSV (`muse_<activity>_<timestamp>.csv`)

| Column | Description |
|--------|-------------|
| `timestamp` | Unix timestamp (seconds, float) |
| `session_offset_ms` | Milliseconds since recording start |
| `activity_tag` | Activity label selected by the user |
| `tp9` | EEG channel TP9 (raw μV) |
| `af7` | EEG channel AF7 (raw μV) |
| `af8` | EEG channel AF8 (raw μV) |
| `tp10` | EEG channel TP10 (raw μV) |
| `accel_x` | Accelerometer X-axis |
| `accel_y` | Accelerometer Y-axis |
| `accel_z` | Accelerometer Z-axis |

### Metadata JSON (`muse_<activity>_<timestamp>_meta.json`)

```json
{
  "session_start": 1783102812315,
  "session_end": 1783102860492,
  "duration_ms": 48177,
  "activity_tag": "Meditation",
  "android_version": "13",
  "android_sdk_int": 33,
  "device_model": "motorola edge 20",
  "device_manufacturer": "motorola",
  "muse_name": "Muse 2",
  "muse_mac": "",
  "brainflow_version": "0.0.1",
  "sampling_rate": "256Hz",
  "sample_count": 840
}
```

Files are saved to `/Android/data/com.musetagger/files/Documents/` on the device.

## Analysis

The exported CSV is compatible with pandas, MATLAB, R, or any tool that reads CSV:

```python
import pandas as pd

df = pd.read_csv("muse_Meditation_20260703_142012.csv")
print(df.describe())

# Filter by activity tag
meditation = df[df.activity_tag == "Meditation"]
```

## Architecture

| File | Responsibility |
|------|---------------|
| `MuseConnectionManager.kt` | BrainFlow BoardShim lifecycle, BLE connection, dual-preset data polling (EEG + accel) |
| `MainActivity.kt` | UI, permissions, recording controls, tag management with SharedPreferences |
| `DataLogger.kt` | Sample collection, CSV export, metadata JSON generation |
| `RecordingService.kt` | Android foreground service for background EEG recording |

### BrainFlow Presets

The Muse 2 streams data in two presets via BrainFlow:

- **DEFAULT_PRESET** — EEG channels at 256 Hz
- **AUXILIARY_PRESET** — Accelerometer and gyroscope at 52 Hz

The app polls both presets independently in a single background thread, throttling UI updates to ~4 Hz to keep the interface responsive.

## Tested Devices

- Motorola Edge 20 (Android 13, SDK 33, arm64-v8a)
- Muse 2 headset

## Tech Stack

- **Kotlin** + AndroidX + Material 3
- **BrainFlow** Android AAR (BoardShim API)
- **ViewBinding** for UI
- **Foreground Service** for background recording
- **SharedPreferences** for tag persistence
- Min SDK 31, Target SDK 34, AGP 8.5.0, Gradle 8.7

## References

- [BrainFlow](https://brainflow.org/) — Unified BCI API
- [BrainFlow Supported Boards](https://brainflow.readthedocs.io/en/master/SupportedBoards.html)
- [BrainFlow GitHub](https://github.com/brainflow-dev/brainflow)

## License

MIT
