# Oruto Platform Notes & Capability Matrix

This document summarizes platform capabilities, rendering paths, input semantics, and OS-specific constraints across all Oruto platform hosts.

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
| **File Dialogs** | Win32 `IFileDialog` | `NSOpenPanel` / `NSSavePanel` | XDG Portal | XDG Portal | Optional (`FileDialogHost`) | No | Driver-dependent | Browser picker | Browser picker | Host JFrame | Optional (`FileDialogHost`) |
| **PWA (Manifest / SW)** | — | — | — | — | — | — | — | Optional (`WebPWAConfig`) | Yes (`GenerateWasmPwaTask` + `WasmPWACapability`) | — | — |
| **Native Views / WebView** | WebView2 / OSR | `WKWebView` | — | WebKitGTK | No | No | No | Sandboxed `<iframe>` | Sandboxed `<iframe>` | No | No |
| **Controllers / Gamepad** | XInput / RawInput / GameInput | GameController | `evdev` / `inotify` | `evdev` / `inotify` | `evdev` / `libinput` | Gamepad / TV remote / rotary encoder | On-demand SDL3 | Gamepad API | Gamepad API | No | No |
| **Wake Lock (`DISPLAY`/`SYSTEM`)** | Distinct | Distinct | Idle inhibit | Idle inhibit | No | No | SDL idle inhibit | Screen Wake Lock | Screen Wake Lock | No | No |
| **Pointer Lock** | Yes | Yes | `zwp_pointer_constraints_v1` | Yes | No | No | Driver-dependent | Pointer Lock API | Pointer Lock API | No | No |

## Host-Specific Notes

- **Windows (`oruto-platform-win32`)**: 64-bit JVMs prefer D3D11 (flip-discard with WARP fallback), then Vulkan and OpenGL 3.3 Core. Windows 11 DWM exposes rounded corners, border colors, and dark titlebar synchronization through `WindowFrameStyleCapability`. 32-bit Windows uses `oruto-win32-abi` (`stdcall`) or `oruto-platform-sdl3` with CPU rendering.
- **macOS (`oruto-platform-macos`)**: `MacOSAppMenu` relocates `AppMenuRole.ABOUT`, `PREFERENCES`, `APPLICATION_SPECIFIC`, and `QUIT` into the system Application Menu (index 0) and removes any menus left empty.
- **XDG Wayland (`oruto-platform-xdg`)**: Wayland does not expose global window coordinates or client-side minimization acknowledgments. Primary selection is active only when the compositor advertises `zwp_primary_selection_device_manager_v1`.
- **XDG X11 (`oruto-platform-xdg`)**: Supports both `CLIPBOARD` (including ICCCM `INCR` transfers) and `XA_PRIMARY` for middle-click paste.
- **Direct Console (`oruto-platform-kms`)**: Drives a single full-screen DRM/KMS output on little-endian 64-bit Linux and FreeBSD. Software scanout rotation temporarily disables GBM/EGL zero-copy presentation for that frame. For file dialogs on KMS, TUI, or portal-less Linux, wrap the root in `FileDialogHost` from `oruto-widgets-filechooser` (`NATIVE_WITH_FALLBACK` or `BUILT_IN`).
- **Browser Hosts (`oruto-platform-web`, `oruto-platform-wasm`)**: Support `NORMAL` and `FULLSCREEN` window states subject to browser user activation. `WebMirrorRole.OBSERVE_ONLY` mirrors automatically trigger privacy redaction notifications. Over HTTPS or `localhost`, the same web build runs as both a browser tab and an installable PWA (`WebPWAConfig` for JVM Web; `GenerateWasmPwaTask` + `WasmPWACapability` for browser-local Wasm).
- **Swing Bridge (`oruto-platform-swing`)**: Isolates all `java.desktop` dependencies in an optional module; the Swing EDT owns UI mutations, input, and presentation callbacks.

## Keyboard Identity, Extended Keys, and Shortcuts

Oruto separates keyboard input into three layers across `HostKeyEvent` and `KeyEvent`:

1. **`PhysicalKey` (USB HID usage code)**: Layout-invariant across QWERTY, AZERTY, QWERTZ, Dvorak, Cyrillic, Greek, and JIS. Covers left/right modifiers, punctuation, ISO/JIS keys, Numpad, `F1`–`F24`, system/media keys, and CJK hardware keys.
2. **`LogicalKey`**: Layout-resolved character computed independently of `Ctrl`/`Meta` mangling, with automatic fallback to physical ASCII keys on non-Latin layouts for `KeyboardAccelerator.primaryChar(...)` and `KeyPattern.character(...)`.
3. **Committed Text (`text()` / `IMEEvent`)**: Final localized text including dead keys, AltGr, and IME composition.

| Feature | Win32 | macOS | XDG Wayland/X11 | KMS | SDL3 | Swing | Web / Wasm | Android | TUI |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **Normalized HID Scancode** | Set-1 + `E0` (`Win32Keymap`) | Carbon table (`MacOSKeymap`) | `LinuxEvdevKeymap` | `LinuxEvdevKeymap` | Native `SDL_Scancode` | AWT + location (`SwingKeyMapper`) | W3C `KeyboardEvent.code` | `AKEYCODE_*` (`AndroidKeyMapper`) | Subset |
| **Extended Function Keys** | `F1`–`F24` | `F1`–`F20` (Carbon limit) | `F1`–`F24` | `F1`–`F24` | `F1`–`F24` | `F1`–`F24` | `F1`–`F24` (browser may intercept `F5`/`F12`) | `F1`–`F12` | `F1`–`F12` + Kitty `F13`–`F24` |
| **Left/Right Modifiers** | Distinct (`E0`) | Distinct (`MacOSKeymap`) | Distinct (`LinuxEvdevKeymap`) | Distinct (`LinuxEvdevKeymap`) | Distinct | Distinct (`KEY_LOCATION_*`) | Distinct (`*Left`/`*Right`) | Distinct (`AMETA_*` / `KEYCODE_*`) | Merged |
| **AltGr Protection** | `rightAltDown` (`0x138`) + `Ctrl+Alt` | Right Option (`0x40`) | `ISO_Level3_Shift` (`Mod5`) | `Mod5` / `KEY_RIGHTALT` | Driver-dependent | `VK_ALT_GRAPH` | `AltGraph` state | `AMETA_ALT_RIGHT_ON` / `SYM` | Limited |

## Window Roles (`UTILITY` / `DIALOG`) and Modality

Opening a modal window via `WindowManager.open(WindowSpec)` is **asynchronous and non-blocking**—there are no nested `showAndWait()` event loops. Await dismissal through `ManagedWindow.whenClosed()`.

Modality uses two layers:
1. **Authoritative `WindowManager` Gate**: Tracks open modals in order, unwinds nested modals safely, blocks pointer/key/accelerator/focus/DND/close events on covered windows, cancels active captures and IME sessions on transition, and forwards attention requests to the active modal.
2. **OS-Native Hints**: Best-effort taskbar, owner, stacking, and input-disable hints across native hosts.

| Feature | Win32 | macOS | XDG Wayland | XDG X11 | SDL3 | Web / Wasm / Headless |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| **`WindowRole.UTILITY`** | `WS_EX_TOOLWINDOW` + owner `HWND` | `NSPanel` + `UtilityWindow` + floating | `xdg_toplevel.set_parent` (compositor-owned stacking) | `_NET_WM_WINDOW_TYPE_UTILITY` + `WM_TRANSIENT_FOR` | `utility` prop + `SDL_SetWindowParent` | Hint ignored; core gate applies |
| **`WindowRole.DIALOG`** | Omits min/max boxes + owner `HWND` | Omits miniaturize + child window | `xdg_toplevel.set_parent` | `_NET_WM_WINDOW_TYPE_DIALOG` + `WM_TRANSIENT_FOR` | `SDL_SetWindowParent` | Hint ignored |
| **Native Modality Hint** | `EnableWindow` driven by `WindowManager` | Child-window order + core gate | Optional `xdg_wm_dialog_v1` `set_modal()` (hint only) | `_NET_WM_STATE_MODAL` | Optional `SDL_SetWindowModal` | Core gate only |
| **Blocked-Click Attention** | `SetForegroundWindow` + `FlashWindowEx` | `makeKeyAndOrderFront:` + Dock bounce | `xdg_activation_v1` token | `_NET_WM_STATE_DEMANDS_ATTENTION` | `SDL_FlashWindow` | `requestWakeup()` |

## Controllers, Remotes, and Rotary Input

- **Linux KMS (`oruto-platform-kms`)**: Reuses `/dev/input` `inotify` hotplug and non-blocking `poll` (no background threads or idle wakeups) via `evdev` and `LinuxEvdevGamepadMapper` for gamepads, `REL_DIAL` rotary encoders, and remote keys (`KEY_OK`, `KEY_BACK`, `KEY_MENU`, channel keys).
- **Android (`oruto-platform-android`)**: Maps `SOURCE_ROTARY_ENCODER` + `AXIS_SCROLL` (Wear OS crowns, Automotive dials) to `ControllerKind.ROTARY` and Android TV remote keys to `ControllerKind.REMOTE`.
- **Windows (`oruto-platform-win32`)**: Maps consumer remote `WM_APPCOMMAND` events and resolves dynamic `GameControllerDB` mappings (including Bluetooth-to-USB fallback). Surface Dial requires WinRT interop and is intentionally left to optional `ControllerProvider` plugins.
- **Multi-Provider Coexistence (`ControllerSelectionPolicy`)**: `automatic()` resolves providers by device kind so an exclusive gamepad provider (such as SDL3) suppresses only native gamepads while keeping native rotary dials and remotes active. `CompositeControllerCapability` assigns session-unique device IDs and rolls back atomically on failure; `connectedControllersSignal()` exposes live hotplug and battery state declaratively.
- **Console Ergonomics**: `ConfirmButtonPolicy.AUTO_BY_GLYPH` picks east confirm on Nintendo layouts and south confirm on Xbox/PlayStation/Steam Deck. `WindowHostSession` hides the mouse cursor in `InputModality.GAMEPAD` (restored on mouse motion ≥ 4 dp or click; opt out via `setHideCursorInGamepadMode(false)`). `OSKHost` triggers on confirm by default, and `ControllerGlyph` / `GamepadPromptBar` render contextual prompts from `FocusedValues.GAMEPAD_HINTS`.

## System Audio and Media Tooling (`oruto-audio`, `oruto-audio-system`, `oruto-media-ffmpeg`)

- **`oruto-audio` (`Linker`-free)**: Pure-Java audio output contracts, lock-free ring buffer, WAV decoder, mixer, and `NullAudioBackendProvider`. Stays outside the `core`, `theme`, `widgets`, and `media` closures.
- **`oruto-audio-system` (optional FFM)**: Zero-bundle OS audio backends for **WASAPI** (Windows), **CoreAudio** (macOS), **PulseAudio/ALSA** (desktop Linux/FreeBSD), and **AAudio** (Android API 26+). Browser-local Wasm uses optional `WebAudioBackendProvider` from `oruto-audio-wasm`.
- **`oruto-media-ffmpeg` (`Linker`-free)**: Pure-Java `MediaToolProvider` wrapping user-installed `ffmpeg` and `ffprobe` executables for offline probing and transcoding.

## System Image Format Matrix (`oruto-image-system`)

`oruto-image-system` is an optional FFM plugin (`priority = -100`) that ships no native binaries. Deterministic pure-Java codecs (`oruto-image-png`, `oruto-image-qoi`, `oruto-image-jpeg` at `priority = 100`) take precedence automatically whenever present.

| Format | Windows (WIC) | macOS (ImageIO) | Android (`AImageDecoder`) | Linux (`GdkPixbuf`) |
| :--- | :--- | :--- | :--- | :--- |
| **BMP** | Built-in | Built-in | Built-in | Optional loader |
| **ICO** | Built-in (multi-image) | Built-in | Built-in | Optional loader |
| **GIF** | Built-in (animated) | Built-in (animated) | Built-in | Optional loader |
| **WebP** | Built-in (Win10+) | Built-in | Built-in | Optional loader |
| **AVIF** | Store extension required | Built-in (macOS 13+) | Built-in (API 31+) | Not bundled |
| **HEIF / HEIC** | Store extension required | Built-in | Built-in (API 30+) | Not bundled |
| **JPEG XL** | Store extension required | Built-in (macOS 14+) | Not guaranteed | Not bundled |
| **JPEG / PNG** | Fallback only | Fallback only | Fallback only | Fallback only |
