# Oruto Platform Notes & Capability Matrix

This document summarizes real platform capabilities, rendering paths, input semantics, and OS-specific limitations across all Oruto platform hosts.

## Capability Matrix

| Capability | Win32 | macOS | XDG Wayland | XDG X11 | KMS | Android | SDL3 | Web (JVM) | Wasm | Swing | TUI |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **GPU Backends** | D3D11 / Vulkan / GL 3.3 | Metal | Vulkan / GL 3.3 / GLES 3.0 | Vulkan / GL 3.3 / GLES 3.0 | GBM/EGL GLES 3.0 | Vulkan / GLES 3.0 | CPU only | WebGPU / WebGL2 | WebGPU / WebGL2 | CPU bridge | Cell grid |
| **Software Render / Rotation** | Yes / Yes | Yes / Yes | Yes / Yes | Yes / Yes | Yes / Yes | Yes / Yes | Yes / Yes | Raster PNG / Yes | Canvas 2D / Yes | Yes / Yes | ANSI/VT |
| **HiDPI / Fractional Scale** | Per-monitor | Retina | `wp_fractional_scale_v1` | XRandR/DPI | Config/EDID | Density DPI | Display scale | `devicePixelRatio` | `devicePixelRatio` | Component scale | 1× cells |
| **IME / Surrounding Text** | TSF/IMM32 | `NSTextInputClient` | `zwp_text_input_manager_v3` | XIM | None | Android Input | Driver-dependent | DOM IME | DOM IME | Swing IME | Limited |
| **Clipboard & Lazy MIME** | Yes (delayed render) | Yes | Yes | Yes (INCR) | No | Android bridge | Driver-dependent | Async Web API | Async Web API | AWT Clipboard | OSC 52 opt-in |
| **Primary Selection (Middle-Click)** | No | No | Optional (`zwp_primary_selection_device_manager_v1`) | Yes (`XA_PRIMARY`) | No | No | No | No | No | No | No |
| **Appearance / Accent / Text Scale** | Registry + DWM | AppKit | Portal D-Bus | Portal D-Bus | Default | Android config | SDL prefs | CSS media / root em | CSS media / root em | Default | Default |
| **App Menu / Tray / Notifications** | Tray | `AppMenuRole` relocation + Tray | SNI Tray + Portal | SNI Tray + Portal | No | No | Driver-dependent | Browser title | Browser title | Host JFrame | No |
| **File Dialogs** | Win32 IFileDialog | `NSOpenPanel` / `NSSavePanel` | XDG Portal | XDG Portal | Optional (`FileDialogHost`) | No | Driver-dependent | Browser picker | Browser picker | Host JFrame | Optional (`FileDialogHost`) |
| **PWA (Manifest / SW)** | — | — | — | — | — | — | — | Optional (`WebPWAConfig`) | Yes (`GenerateWasmPwaTask` + `WasmPWACapability`) | — | — |
| **Native Views / WebView** | WebView2 / OSR | `WKWebView` | — | WebKitGTK | No | No | No | Sandboxed `<iframe>` | Sandboxed `<iframe>` | No | No |
| **Controllers / Gamepad** | XInput / RawInput / GameInput | GameController | `evdev` / `inotify` | `evdev` / `inotify` | `evdev` / `libinput` | Gamepad / TV remote / rotary encoder | On-demand SDL3 | Gamepad API | Gamepad API | No | No |
| **Wake Lock (`DISPLAY`/`SYSTEM`)** | Distinct | Distinct | Idle inhibit | Idle inhibit | No | No | SDL idle inhibit | Screen Wake Lock | Screen Wake Lock | No | No |
| **Pointer Lock** | Yes | Yes | `zwp_pointer_constraints_v1` | Yes | No | No | Driver-dependent | Pointer Lock API | Pointer Lock API | No | No |

## Host-Specific Notes

- **Windows (`oruto-platform-win32`)**: 64-bit JVMs prefer D3D11 (flip-discard with WARP fallback), then Vulkan and OpenGL 3.3 Core. Win11 DWM exposes `DWMWA_WINDOW_CORNER_PREFERENCE`, `DWMWA_BORDER_COLOR`, and dark titlebar synchronization via `WindowFrameStyleCapability`. 32-bit Windows uses `oruto-win32-abi` (`stdcall`) or `oruto-platform-sdl3` with CPU rendering.
- **macOS (`oruto-platform-macos`)**: `MacOSAppMenu` runs `MacOSMenuRelocator` to move `AppMenuRole.ABOUT`, `PREFERENCES`, `APPLICATION_SPECIFIC`, and `QUIT` into the system Application Menu (index 0) and removes emptied menus automatically.
- **XDG Wayland (`oruto-platform-xdg`)**: Wayland compositors do not expose global window coordinates or client-side window minimization acknowledgments. Primary selection is exposed only when the compositor advertises `zwp_primary_selection_device_manager_v1`.
- **XDG X11 (`oruto-platform-xdg`)**: Supports both `CLIPBOARD` (including ICCCM `INCR` transfers) and predefined atom `XA_PRIMARY` (`1`) for middle-click paste.
- **Direct Console (`oruto-platform-kms`)**: Single full-screen DRM/KMS output on little-endian 64-bit Linux/FreeBSD. Software scanout rotation disables GBM/EGL zero-copy presentation for that frame. Applications needing file open/save dialogs on KMS, TUI, or portal-less Linux can wrap their root in `FileDialogHost` from the optional `oruto-widgets-filechooser` module (`FileDialogPolicy.NATIVE_WITH_FALLBACK` or `BUILT_IN`).
- **Browser Hosts (`oruto-platform-web`, `oruto-platform-wasm`)**: Support only `NORMAL` and `FULLSCREEN` window states subject to user activation. `WebMirrorRole.OBSERVE_ONLY` mirrors trigger automatic privacy redaction notifications via `WebMirrorEndpoint`. Standard web builds can operate simultaneously as ordinary browser tabs and installable PWAs over HTTPS or `localhost`: `oruto-platform-web` serves optional manifest, icons, and a non-auth shell Service Worker via `WebPWAConfig`, while browser-local Wasm distributions use `GenerateWasmPwaTask` (content-hashed offline precaching with relative `./` scope) and `WasmPWACapability`.
- **Swing Bridge (`oruto-platform-swing`)**: Isolates all `java.desktop` dependencies in an optional module; the Swing EDT owns UI mutations, input, and presentation callbacks.

## Keyboard Identity, Extended Keys, & Layout Shortcuts

Oruto separates three keyboard layers in `HostKeyEvent` / `KeyEvent`:
1. **`PhysicalKey` (normalized USB HID usage code)**: invariant across QWERTY, AZERTY, QWERTZ, Dvorak, Cyrillic, Greek, and JIS. Uses positional modifiers (`SHIFT_LEFT`/`RIGHT`, `CONTROL_LEFT`/`RIGHT`, `ALT_LEFT`/`RIGHT`, `META_LEFT`/`RIGHT`), full punctuation, ISO/JIS keys, standalone Numpad, `F1`–`F24`, lock/system/menu keys, browser/media keys, and CJK hardware keys.
2. **`LogicalKey`**: layout-resolved symbol (`logicalCharacter` / `shiftedLogicalCharacter`) computed independently of `Ctrl`/`Meta` mangling, with automatic non-Latin fallback to physical ASCII keys for `KeyboardAccelerator.primaryChar(...)` and `KeyPattern.character(...)`.
3. **Committed text (`text()` / `IMEEvent`)**: final localized characters including dead keys, AltGr, and CJK IME composition.

| Feature | Win32 | macOS | XDG Wayland/X11 | KMS | SDL3 | Swing | Web / Wasm | Android | TUI |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **Normalized HID Scancode** | Set-1 + `E0` (`Win32Keymap`) | Carbon table (`MacOSKeymap`) | `LinuxEvdevKeymap` | `LinuxEvdevKeymap` | Native `SDL_Scancode` | AWT + location (`SwingKeyMapper`) | W3C `KeyboardEvent.code` | `AKEYCODE_*` table (`AndroidKeyMapper`) | Subset |
| **Extended Function Keys** | `F1`–`F24` | `F1`–`F20` (Carbon limit) | `F1`–`F24` | `F1`–`F24` | `F1`–`F24` | `F1`–`F24` | `F1`–`F24` (browser may intercept `F5`/`F12`) | `F1`–`F12` | `F1`–`F12` + Kitty `F13`–`F24` |
| **Left/Right Modifiers** | Distinct (`E0`) | Distinct (`MacOSKeymap`) | Distinct (`LinuxEvdevKeymap`) | Distinct (`LinuxEvdevKeymap`) | Distinct | Distinct (`KEY_LOCATION_*`) | Distinct (`*Left`/`*Right`) | Distinct (`AMETA_*` / `KEYCODE_*`) | Merged |
| **AltGr Protection** | `rightAltDown` (`0x138`) + `Ctrl+Alt` | Right Option (`0x40`) | `ISO_Level3_Shift` (`Mod5`) | `Mod5` / `KEY_RIGHTALT` | Driver-dependent | `VK_ALT_GRAPH` | `AltGraph` state | `AMETA_ALT_RIGHT_ON` / `SYM` | Limited |

## Window Role (`UTILITY` / `DIALOG`) & Native Modality

Opening a modal top-level window via `WindowManager.open(WindowSpec)` is strictly **non-blocking and asynchronous** (no `showAndWait()` nested event loops). Callers await dismissal through `ManagedWindow.whenClosed()`.

Oruto enforces modality using a **dual-layer architecture**:
1. **Authoritative `WindowManager` Modal Gate**: Tracks open modals in opening order, safely unwinds nested modals (`MainA -> Modal1 -> Modal2`) without prematurely unblocking `MainA`, drops pointer/key/accelerator/focus/DND/user-close events on blocked windows, cancels active captures/popups/IME on transition, and dispatches `requestAttention()` to the blocking modal on blocked clicks.
2. **OS-Native Hints & Ownership**: Best-effort taskbar, stacking, owner, and input-disable hints across native hosts.

| Feature | Win32 | macOS | XDG Wayland | XDG X11 | SDL3 | Web / Wasm / Headless |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| **`WindowRole.UTILITY`** | `WS_EX_TOOLWINDOW` + owner `HWND` | `NSPanel` + `UtilityWindow` + floating | `xdg_toplevel.set_parent` (stacking is compositor-owned) | `_NET_WM_WINDOW_TYPE_UTILITY` + `WM_TRANSIENT_FOR` | `utility` create prop + `SDL_SetWindowParent` | Hint ignored; core gate applies |
| **`WindowRole.DIALOG`** | Omits min/max boxes + owner `HWND` | Omits miniaturize + child window | `xdg_toplevel.set_parent` | `_NET_WM_WINDOW_TYPE_DIALOG` + `WM_TRANSIENT_FOR` | `SDL_SetWindowParent` | Hint ignored |
| **Native Modality Hint** | `EnableWindow` driven by `WindowManager` | Child-window order + core gate | Optional `xdg_wm_dialog_v1` `set_modal()` (hint-only; core gate required) | `_NET_WM_STATE_MODAL` | Optional `SDL_SetWindowModal` | Core gate only |
| **Blocked-Click Attention** | `SetForegroundWindow` + `FlashWindowEx` | `makeKeyAndOrderFront:` + Dock bounce | `xdg_activation_v1` token | `_NET_WM_STATE_DEMANDS_ATTENTION` | `SDL_FlashWindow` | `requestWakeup()` |

## Rotary Encoders, Remotes, Gamepads & Multi-Provider Input

- **Linux KMS (`oruto-platform-kms`)**: Reuses `/dev/input` `inotify` hotplug and the non-blocking `poll` loop (zero background threads, zero idle wakeups) via pure-Java FFM `evdev` and shared `LinuxEvdevGamepadMapper` (full gamepads alongside `REL_DIAL` for `ControllerKind.ROTARY` and `KEY_OK`/`KEY_BACK`/`KEY_MENU`/`KEY_CHANNELUP`/`KEY_CHANNELDOWN` for `ControllerKind.REMOTE`), normalizing event timestamps to monotonic `System.nanoTime()`.
- **Android (`oruto-platform-android`)**: Maps `SOURCE_ROTARY_ENCODER` + `AXIS_SCROLL` (Wear OS crowns, Android Automotive dials) to `ControllerListener.onRotaryDelta(...)` (`ControllerKind.ROTARY`), and Android TV D-Pad/Back/Menu/Channel keys to `UINavigationAction` (`ControllerKind.REMOTE`), with monotonic `nanoTime()` timestamps for gamepad button and motion events.
- **Windows (`oruto-platform-win32`)**: `Win32RemoteCommands` maps consumer remote `WM_APPCOMMAND` codes cleanly without extra native dependencies, and `Win32HIDMapper` resolves dynamic `GameControllerDb.withBuiltins()` mappings (including Bluetooth-to-USB bus fallback and runtime `registerMapping`). Surface Dial (`IRadialControllerInterop`) requires WinRT interop and is intentionally left outside the default host so it can be supplied as an optional `ControllerProvider` plugin without pulling WinRT projection bloat.
- **Multi-Provider Coexistence (`ControllerSelectionPolicy`)**: `automatic()` resolves `ControllerProvider` implementations by category (`supportedKinds()` / `suppressedNativeKinds()`), so an exclusive gamepad provider (e.g., SDL3) suppresses only native `GAMEPAD` devices while leaving native `ROTARY` dials and `REMOTE` controls active alongside it. `CompositeControllerCapability` remaps per-driver local IDs into session-unique global IDs and rolls back atomically on partial listener failure. Applications can also opt into deterministic AOT-friendly wiring via `ControllerSelectionPolicy.withProviders(includeHostNative, providers...)` or custom filtering via `ControllerSelectionPolicy.combining(...)`, and observe live hot-plug/battery updates declaratively through `WindowHostSession.connectedControllersSignal()` / `ManagedWindow.connectedControllersSignal()`.
- **Console Ergonomics & Prompts**: `ConfirmButtonPolicy.AUTO_BY_GLYPH` (exposed via `Environment.CONFIRM_BUTTON_POLICY`) selects east confirm on Nintendo and south confirm on Xbox/PlayStation/Steam Deck. `WindowHostSession` automatically requests `CursorShape.NONE` in `InputModality.GAMEPAD` (restored on mouse movement `>= 4dp` or click; opt out via `setHideCursorInGamepadMode(false)`). `OSKHost` defaults to `OSKGamepadTriggerMode.ON_CONFIRM`, and `ControllerGlyph` / `GamepadPromptBar` render live vector prompts from merged `FocusedValues.GAMEPAD_HINTS`.

## System Audio & Media Tooling (`oruto-audio`, `oruto-audio-system`, `oruto-media-ffmpeg`)

- **`oruto-audio` (`Linker`-free)**: Pure-Java audio output contracts, lock-free ring buffer, WAV decoder, mixer, and `NullAudioBackendProvider` fallback. Stays outside `core`/`theme`/`widgets`/`media` transitive closures.
- **`oruto-audio-system` (optional FFM)**: Zero-bundle OS-native audio output backends dispatching to **WASAPI** (Windows), **CoreAudio** (macOS), **PulseAudio/ALSA** (desktop Linux/FreeBSD), and **AAudio** (Android API 26+). Browser-local Wasm builds use `WebAudioBackendProvider` from `oruto-platform-wasm`.
- **`oruto-media-ffmpeg` (`Linker`-free)**: Pure-Java `MediaToolProvider` delegating offline probing and transcoding to user-installed `ffmpeg`/`ffprobe` executables with strict JSON parsing.

## System Image Format Matrix (`oruto-image-system`)

`oruto-image-system` is an optional FFM plugin (`priority = -100`) with zero bundled native binaries. When deterministic pure-Java codecs (`oruto-image-png`, `oruto-image-qoi`, `oruto-image-jpeg` at `priority = 100`) are present on the classpath/module-path, they take precedence automatically.

| Format | Windows (WIC) | macOS (ImageIO) | Android (`AImageDecoder`) | Linux (`GdkPixbuf`) |
| --- | --- | --- | --- | --- |
| BMP | Built-in | Built-in | Built-in | Optional loader |
| ICO | Built-in (multi-image) | Built-in | Built-in | Optional loader |
| GIF | Built-in (animated) | Built-in (animated) | Built-in | Optional loader |
| WebP | Built-in (Win10+) | Built-in | Built-in | Optional loader |
| AVIF | Store extension required | Built-in (macOS 13+) | Built-in (API 31+) | Not bundled |
| HEIF / HEIC | Store extension required | Built-in | Built-in (API 30+) | Not bundled |
| JPEG XL | Store extension required | Built-in (macOS 14+) | Not guaranteed | Not bundled |
| JPEG / PNG | Fallback only | Fallback only | Fallback only | Fallback only |
