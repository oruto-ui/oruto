# Oruto on Android (API 26+)

Oruto targets Android API 26+ (`arm64-v8a` and `x86_64`) by compiling pure-Java Oruto applications into a **GraalVM 25 Native Image** shared library (`liboruto_app.so`) paired with a thin C11 JNI shim (`liboruto_android_jni.so`) and the lightweight `android/oruto-android-runtime` Activity library.

Zero JVM bytecode runs inside the APK, zero runtime reflection is required, and zero third-party native binaries are bundled—rendering binds preinstalled Android NDK system libraries (`libandroid.so`, `liblog.so`, `libvulkan.so`, `libEGL.so`, `libGLESv3.so`).

---

## 1. Architecture

```text
OrutoActivity / OrutoSurfaceView / OrutoInputConnection (Android Main thread)
        │  JNI (org.glavo.oruto.android.OrutoNativeBridge)
        ▼
oruto_android_jni.c (liboruto_android_jni.so, -landroid -llog)
        │  Stable C11 ABI (android/native/include/oruto_android_bridge.h)
        ▼
oruto-android-entry (@CEntryPoint exports inside GraalVM Isolate liboruto_app.so)
        │  AndroidNativeEntryBridge (narrow qualified-export facade)
        ▼
oruto-platform-android (dedicated Oruto-Android-UI ALooper + AChoreographer thread)
        │  ANativeWindow_acquire / release / setBuffersGeometry / lock / unlockAndPost
        ▼
Vulkan (VK_KHR_android_surface)  →  OpenGL ES 3.0 (EGL)  →  RGBA8 CPU fallback
```

Key design invariants:
- **Zero idle polling**: `ALooper_pollOnce(-1)` sleeps indefinitely when idle, occluded, or hibernated; `AChoreographer` callbacks are posted strictly on demand.
- **Synchronous `surfaceDestroyed` barrier**: `oruto_android_surface_destroyed` waits for `FramePump.hibernate()` and GPU swapchain teardown on `Oruto-Android-UI` before releasing `ANativeWindow*` and returning to Android's Main thread.
- **Activity recreation / process reuse**: `oruto_android_jni.c` keeps one process-wide `graal_isolate_t*` and spins up fresh `AndroidPlatformHost` sessions cleanly across repeated `onDestroy()` / `onCreate()` cycles.
- **Async outgoing bridge**: `OrutoAndroidCallbacks` upcalls are posted asynchronously onto Android's Main thread via `Handler(Looper.getMainLooper())`, avoiding AB-BA deadlocks with the synchronous destruction barrier.

---

## 2. Prerequisites

- **Desktop preview & CI**: Standard OpenJDK 25 only (Android SDK, NDK, and GraalVM are **not** required for `./gradlew check --configuration-cache`).
- **Android APK cross-build (opt-in)**:
  - **GraalVM 25** (`GRAALVM_HOME`)
  - **Android NDK r27+** (`ANDROID_NDK_HOME`)
  - **Android SDK API 26–35** (`ANDROID_HOME`, including `build-tools`, `platforms/android-35`, and `platform-tools/adb`)

---

## 3. Commands

### Rapid Desktop Preview & Headless Checks

```bash
# Run the touch-first showcase at phone aspect ratio (390x844)
./gradlew :examples:android-demo:run

# Run headless smoke + Android host lifecycle tests
./gradlew :examples:android-demo:check :oruto-platform-android:test --configuration-cache
```

### Opt-In Native Library & Signed Debug APK

```bash
# Cross-compile for ARM64 devices (default ABI: arm64-v8a)
./gradlew :examples:android-demo:buildAndroidApk -Poruto.android.abi=arm64-v8a

# Cross-compile for x86_64 local Android Emulator with quick build (-Ob)
./gradlew :examples:android-demo:buildAndroidApk \
    -Poruto.android.abi=x86_64 \
    -Poruto.android.api=26 \
    -Poruto.android.compileSdk=35 \
    -Poruto.android.quick=true
```

Outputs are written under:
- `examples/android-demo/build/android-native/jniLibs/<abi>/{liboruto_app.so,liboruto_android_jni.so}`
- `examples/android-demo/build/android/oruto-android-demo-<abi>.apk`

### Opt-In Emulator Smoke Test

With an emulator or device visible in `adb devices`:

```bash
./gradlew :examples:android-demo:androidEmulatorSmoke -Poruto.android.abi=x86_64
```

This task installs the APK, launches `OrutoDemoActivity`, exercises `KEYCODE_HOME` (background surface destruction) → relaunch (`surfaceGeneration` increment) → `KEYCODE_BACK`, fails on `FATAL EXCEPTION` / `SIGSEGV`, and reports APK size plus `dumpsys meminfo`.

---

## 4. Debugging & Diagnostics

```bash
adb logcat -s OrutoAndroid OrutoAndroidJni AndroidRuntime:E
```

Common pitfalls:
- **Blank screen after background/resume**: confirm `onSurfaceDestroyed` returned cleanly without timing out and that `surfaceGeneration` incremented on the next `onSurfaceCreated`.
- **Vulkan unavailable on emulator**: `oruto-gpu-vulkan` falls back cleanly to OpenGL ES 3.0 (`oruto-gpu-gl`), and finally to `ANativeWindow_lock` RGBA8 software presentation.
- **Unwind / JNI exceptions**: `oruto_android_jni.c` checks `ExceptionCheck` after every JNI upcall and clears/logs it to `OrutoAndroidJni` instead of aborting ART; `AndroidCEntryPoints` catches all `Throwable`s at every `@CEntryPoint`.

---

## 5. Roadmap

- Android `MediaPlayer` / `AHardwareBuffer` hardware-decoded media backend (`oruto-media`).
- Embedded native Android child views (`NativeViewContainerKind.ANDROID_VIEW`).
- Predictive back gesture progress animation (`OnBackAnimationCallback` on API 34+).
- Android `AccessibilityNodeProvider` tree projection wired from `OrutoActivity.onAccessibilityChanged`.
