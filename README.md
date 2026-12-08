# KB Offline Translate (LSPosed Module)

A universal **LSPosed / Xposed** module that adds **100% offline, on-device neural translation** to any Android keyboard (Gboard, Pixelboard, SwiftKey, HeliBoard, etc.) using **Google ML Kit On-Device Translation**.

## Features
- **Universal Keyboard Support:** Hooks `android.inputmethodservice.InputMethodService` and dynamically extends `onComputeInsets` `touchableRegion` so the floating Material 3 pill and bar work seamlessly over any keyboard without passing touches through.
- **100% Offline Translation:** Powered by Google ML Kit On-Device Translation (`~30 MB` downloadable language packs).
- **Inline Language Picker:** Switch Source/Target languages, swap directions (`⇄`), or undo (`↩`) directly from the floating bar inside any chatbox.
- **Adaptive Material 3 UI:** Automatically adapts to Light and Dark system themes.
- **Bypass Android 11+ Package Visibility:** Uses `ContentProvider` with a local loopback socket fallback (`TranslateServerService` on `127.0.0.1:47821`).

## Setup
1. Install the APK (`kb-offline-translate.apk`).
2. Enable **KB Offline Translate** in **LSPosed Manager** and select your keyboard(s) in its **Scope** (e.g., Gboard).
3. Force-stop your keyboard app once.
4. Open **KB Offline Translate** and download your required offline language packs (e.g., Bengali, English).
5. Open any keyboard, tap the floating **`✦ BN → EN`** pill, and tap **`✦ Translate`**!

## Building
- Standard Android Gradle project (`app/build.gradle.kts`), or build directly on-device with `fetch_deps.py` + `build_apk.py` using `aapt2`, `javac`, `d8`, and `apksigner`.
