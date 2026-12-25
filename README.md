# MyScreenReader

A native Kotlin + Jetpack Compose Android Screen Reader for blind and low-vision users, featuring fully customizable gestures, a no-code automation builder (Record Mode + Build by Steps), English & Telugu Text-to-Speech, voice commands, and on-device Camera Tactile Exploration (Feel Objects, Walking Obstacle Guide, and Book OCR Word-Touch Reader).

## Project Folder Structure

```
MyScreenReader/
├── .github/workflows/build.yml           # Automatic GitHub Actions APK build
├── app/
│   ├── build.gradle.kts                  # Android app dependencies & config
│   └── src/main/
│       ├── AndroidManifest.xml           # Permissions, Queries, AccessibilityService, FileProvider
│       ├── java/com/example/
│       │   ├── MyScreenReaderApp.kt      # Application singleton
│       │   ├── MainActivity.kt           # Edge-to-edge Compose host
│       │   ├── di/AppContainer.kt        # Shared dependency container
│       │   ├── data/
│       │   │   ├── PreferencesRepository.kt  # DataStore + Moshi JSON import/export
│       │   │   ├── DeviceInfoProvider.kt     # Apps, Contacts, Battery, Time, Location
│       │   │   └── model/                    # Gesture, Automation, Speech & Camera models
│       │   ├── core/
│       │   │   ├── TtsManager.kt                 # Android TextToSpeech (English & Telugu)
│       │   │   ├── HapticAudioEngine.kt          # Stereo AudioTrack tones & Vibrator patterns
│       │   │   ├── GestureRecognitionEngine.kt   # Multi-finger, swipe, circle, L, V, checkmark
│       │   │   ├── SensorGestureDetector.kt      # Shake, double shake, tilt left/right, flip
│       │   │   ├── VoiceCommandManager.kt        # Offline-preferred SpeechRecognizer + wake word
│       │   │   ├── AutomationRecorder.kt         # Touch percentage & wait-time recorder
│       │   │   └── AccessibilityActionExecutor.kt # Executes built-in & custom routines
│       │   ├── service/
│       │   │   └── ScreenReaderAccessibilityService.kt  # Real Android AccessibilityService
│       │   ├── camera/
│       │   │   └── CameraTactileAnalyzer.kt      # CameraX + ML Kit Object, Labeling & OCR
│       │   └── ui/
│       │       ├── theme/                # High-contrast obsidian/amber/teal theme & fonts
│       │       ├── components/           # Accessible beacon, banner & action cards
│       │       ├── navigation/           # Adaptive NavigationBar / NavigationRail
│       │       ├── MainViewModel.kt      # StateFlow state coordinator
│       │       └── screens/              # Home, Gestures, Automations, Camera, Settings, Permissions
│       └── res/
│           ├── font/                     # Atkinson Hyperlegible & Space Grotesk
│           ├── values/strings.xml        # Plain-language strings
│           └── xml/accessibility_service_config.xml
└── gradle/libs.versions.toml
```

## Android Restrictions & How We Handle Them

1. **Custom drawn shapes (Circle, V, Checkmark) inside other apps**: Android restricts raw multi-touch interception over third-party apps. Standard Accessibility gestures (1/2/3/4-finger taps, swipes, L-shape, Reverse-L) work across all apps via `onGesture`, phone motion gestures (Shake, Tilt, Flip) work anywhere, and all drawn shapes work inside the in-app Gesture Test Pad.
2. **Continuous background wake-word listening**: Android restricts always-on background microphone access for battery & privacy. Trigger voice commands anytime with the Voice Cmd button, Shake, or any assigned gesture.
3. **True hardware depth sensor**: Most phones lack an exposed LiDAR depth camera. Proximity is estimated from on-device ML Kit bounding-box coverage plus surface flatness analysis for blank walls.
4. **System-wide brightness**: Changing brightness across all apps requires the special `Modify System Settings` toggle. Without it, MyScreenReader safely adjusts its own window brightness.
5. **Telugu Speech Voice**: MyScreenReader switches Android TTS to `te-IN` when Telugu is selected. If missing on a phone, open Phone TTS Settings (linked directly from the Settings screen) and download Telugu once.

## Step-by-Step Guide (Simple English)

### 1. Create a GitHub Repository
1. Go to [github.com](https://github.com) and sign in (or create a free account).
2. Click the **+** icon at the top right and choose **New repository**.
3. Type the name `MyScreenReader`, keep it **Public** (or Private), and click **Create repository**.

### 2. Upload Your Project Files
1. Export or unzip this project folder on your computer (or push directly using Git / AI Studio GitHub button).
2. On your GitHub repository page, click **uploading an existing file**, drag all files and folders (make sure `.github/workflows/build.yml` is included), and click **Commit changes**.

### 3. One-Time Setup: Fixed Signing Key (`DEBUG_KEYSTORE_BASE64`)
So every future APK has the exact same signature and can **update cleanly over your installed app without uninstalling**, create one fixed debug keystore once and store it in GitHub Secrets:

1. On any computer (or terminal with Java/JDK installed), run:
   ```bash
   keytool -genkeypair -v \
     -keystore debug.keystore \
     -storepass android \
     -alias androiddebugkey \
     -keypass android \
     -keyalg RSA \
     -keysize 2048 \
     -validity 10000 \
     -dname "CN=Android Debug,O=Android,C=US"
   ```
2. Convert `debug.keystore` into a single-line base64 string:
   - **Linux / macOS**:
     ```bash
     base64 -w 0 debug.keystore > debug.keystore.b64
     ```
     *(On macOS, use `base64 -i debug.keystore | tr -d '\n' > debug.keystore.b64`.)*
   - **Windows PowerShell**:
     ```powershell
     [Convert]::ToBase64String([IO.File]::ReadAllBytes("debug.keystore")) | Set-Content debug.keystore.b64
     ```
3. Open your GitHub repository → **Settings** → **Secrets and variables** → **Actions** → **New repository secret**.
4. Name: `DEBUG_KEYSTORE_BASE64`
5. Secret value: paste the full contents of `debug.keystore.b64`, then click **Add secret**.
6. Keep your `debug.keystore` file private (never commit it to GitHub).

### 4. Automatic Release & First Install
1. Open your repository on GitHub and click **Actions** → **Build & Release Android APK**.
2. Wait 3–5 minutes for the green checkmark.
3. On the right side of your repo page, click **Releases** → latest release (e.g. `v3`).
4. Download **`MyScreenReader.apk`** directly (no ZIP needed!). The Actions artifact is also kept as a backup.
5. Install `MyScreenReader.apk` on your phone (allow **Install unknown apps** if asked).

### 5. Easy In-App Updates (No More Manual Downloads!)
1. Whenever a new release is pushed (with `versionCode` increased by 1 in `app/build.gradle.kts` and `versionName` updated), GitHub Actions automatically creates tag `v<versionCode>` with `MyScreenReader.apk`.
2. Open **MyScreenReader** → **Settings** tab → tap **Check for Update**.
3. The app checks `https://api.github.com/repos/pgnane002-cloud/my-screen-reader/releases/latest`, speaks the result aloud, and shows **Download and Install Update** if a newer build exists.
4. Progress is spoken at **25%, 50%, 75%, and 100%**, then the Android installer opens automatically.

### 6. Turn On the Accessibility Service
1. On the **Home** screen, tap **Turn On MyScreenReader**.
2. In Phone Settings → **Accessibility** → **Installed apps** (or Downloaded apps), tap **MyScreenReader**.
3. Switch **Use MyScreenReader** **ON** and tap **Allow**.
4. *(Optional)* Return to the app and open **Permissions & Limits** to allow Camera, Microphone, Location, Contacts, and Install App Updates.
