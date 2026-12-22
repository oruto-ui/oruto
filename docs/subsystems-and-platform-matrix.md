# Subsystem Implementation Notes and Native Platform Matrix

Complementing the normative P0/P1 contracts in [`architecture.md`](./architecture.md), this document records the **per-platform native system API matrix** and **subsystem implementation blueprints** (scene primitives, controllable animations, visual effects & native materials, multi-modal input & desktop shell integration, E-Ink/foldable ergonomics, DevTools/DCEVM hot reload, and game/viewport hosting). All capabilities below adhere strictly to the core invariants and staged P1/P2 rollout priorities.

---

## 1. Per-Platform System API Support Matrix (Zero Bundled Native Libraries)

All desktop integrations invoke **OS-installed libraries via Java 25 FFM** (or OS sockets/D-Bus where appropriate); Android uses the Android Java SDK; Wasm uses minimal JS/Web APIs. Every FFM callback passes through the mandatory outer `Throwable` barrier defined in [`platform-and-portability.md`](./platform-and-portability.md).

| Capability Domain | Windows (`platform-win32`) | macOS (`platform-macos`) | Linux & BSD (`wayland` / `x11`) | Android (`platform-android`) | Browser WasmGC (`platform-wasm`) |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Windowing & HiDPI** | `user32`, `shcore` (`PER_MONITOR_AWARE_V2`, `WM_DPICHANGED` suggested rect) | `libobjc` `AppKit` (`NSWindow`, `DidChangeBackingProperties`) | **FFM `libwayland-client`** (`xdg-shell`, `wp-fractional-scale-v1`, `wp-viewporter`) / **FFM `libxcb`** | `Activity`, `SurfaceView`, `Choreographer`, `Configuration` | `<canvas>`, `devicePixelRatio`, `ResizeObserver`, `requestAnimationFrame` |
| **CPU Presentation** | `gdi32` (`CreateDIBSection` / `SetDIBitsToDevice`) | `CoreGraphics` (`CGContext` / `CALayer` contents) | Wayland `wl_shm` (`memfd_create`/`shm_open` + `mmap`) / XCB `MIT-SHM` | `Surface.lockCanvas` / `Bitmap` | `Canvas2D` `putImageData` (or direct 2D path backend) |
| **GPU Backend** | `d3d11.dll` + `dxgi.dll` (or `vulkan-1.dll`) | `Metal.framework` + `CAMetalLayer` | `libvulkan.so.1` (`VkWaylandSurfaceCreateInfoKHR` / `VkXcbSurfaceCreateInfoKHR`) | `GLES30` / Vulkan `ANativeWindow` | WebGPU (`GPUTexture`) / WebGL2 |
| **Merged Titlebar Chrome** | `WS_OVERLAPPEDWINDOW` + `DwmExtendFrameIntoClientArea` + `WM_NCCALCSIZE` + `WM_NCHITTEST` (`HTCAPTION`, **`HTMAXBUTTON` for Win11 Snap Layouts**) | `NSWindowStyleMaskFullSizeContentView`, transparent titlebar, centered native Traffic Lights + `performWindowDragWithEvent:` | Wayland `xdg-decoration-v1` + `xdg_toplevel.move` / `resize` / `show_window_menu`; X11 `_NET_WM_MOVERESIZE` | Edge-to-edge `WindowCompat` + `WindowInsets` | Full-viewport canvas or PWA `window-controls-overlay` |
| **OS Backdrop Materials** | `dwmapi` `DWMWA_SYSTEMBACKDROP_TYPE` (**Mica**, **Mica Alt**, **Acrylic**) over `RGBA8`/`RGBA16F` | **macOS 26+ `NSGlassEffectView` / `NSGlassEffectContainerView` (Liquid Glass)**; fallback `NSVisualEffectView` Vibrancy | Wayland `ext-background-effect-v1` over premultiplied alpha swapchain | Android 12+ `RenderEffect` / window blur hints | CSS/Canvas backdrop or in-app GPU Optical Glass shader |
| **Color & HDR Output** | `IDXGIOutput6::GetDesc1`, `DisplayConfigGetDeviceInfo` (SDR white), `IDXGISwapChain4::SetColorSpace1` (`RGBA16F` scRGB / `PQ`) | `NSScreen` `colorSpace` & live EDR headroom (`CAMetalLayer` `RGBA16Float` + `ExtendedLinearDisplayP3`) | Wayland `color-management-v1` (`wp_image_description_v1`) + Vulkan HDR metadata; X11 `_ICC_PROFILE` & Depth 30 | `Display.isWideColorGamut()`, `getHdrSdrRatio()`, `COLOR_MODE_HDR` (`FP16`/`P3`/`PQ`) | `(color-gamut: p3)`, `(dynamic-range: high)`, WebGPU `rgba16float` `toneMapping: 'extended'` |
| **Pointer, Touch, Pen, & Lock** | **`WM_POINTER*`** (`GetPointerPenInfoHistory` `PEN_FLAG_ERASER`/`BARREL`), `WM_INPUT` `RAWMOUSE` (`PointerLock`) | `NSEvent` phased trackpad pan/pinch, `NSPointingDeviceTypePen`/`Eraser`, `CGAssociateMouseAndMouseCursorPosition` | Wayland `wl_touch`, `tablet-v2` (`pen`/`eraser`), `pointer-gestures-v1`, `relative-pointer-v1` + `pointer-constraints-v1`; XCB `XInput2` | `MotionEvent` historical samples, `TOOL_TYPE_STYLUS`/`ERASER`, `requestPointerCapture` | W3C `PointerEvent` (`button == 5` eraser, `twist`), `touch-action: none`, `requestPointerLock` |
| **Controllers & Haptics** | FFM `GameInput.dll` / `xinput1_4.dll` (axes + dual/trigger rumble), `RadialController` | `GameController.framework` (`GCController`), `CoreHaptics`, `NSHapticFeedbackManager` | Pure-Java NIO `/dev/input/event*` (`evdev` multi-axis + `FF_RUMBLE`) | `InputDevice` (`SOURCE_GAMEPAD`/`DPAD`/`ROTARY`), `VibratorManager` | W3C `Gamepad API` + `vibrationActuator`, optional WebHID |
| **Text Input & IME** | **`msctf.dll` TSF (`ITextStoreACP2` with Document Locks)** + `imm32.dll` fallback | `NSTextInputClient` (`firstRectForCharacterRange:` target-clause bounds + dead keys) | Wayland `zwp_text_input_v3` + **D-Bus `Fcitx5` / `IBus`** + Compose Key tables | `InputConnection` + `CursorAnchorInfo` + `WindowInsetsAnimation` | **W3C `EditContext` API** + caret-positioned transparent `<textarea>` fallback |
| **Autofill, Passkeys, & Auth** | FFM **`WebAuthn.dll`** (Windows Hello Passkeys), Credential Vault | `AuthenticationServices.framework` (Passkeys/Autofill), `LocalAuthentication` (Touch ID), Keychain | Pure-Java D-Bus `org.freedesktop.secrets` (GNOME Keyring / KDE Wallet / KeePassXC) | **`AutofillManager`** (`onProvideAutofillVirtualStructure`), `BiometricPrompt` | HTML `autocomplete`, **Credential Management API / WebAuthn** |
| **Semantics & Assistive Tech** | `UIAutomationCore.dll` static FFM COM VTables (`IRawElementProvider*`, `ITextProvider`, `IVirtualizedItemProvider`) | Dynamic ObjC proxy implementing `NSAccessibility` + `NSAccessibilityPostNotification` | Pure-Java D-Bus **`AT-SPI2`** (`Accessible`, `Component`, `Action`, `Text`, `Value` -> Orca / `BrlTTY`) | `AccessibilityNodeProvider` (`virtualViewId` mapping for TalkBack / `BrailleIme`) | Discoverable activation landmark + lazy positioned ARIA DOM overlay |
| **Shell, Menus, Tray, & Portals** | `ITaskbarList3` (progress/badges/thumb-buttons), Jump Lists, `Shell_NotifyIconW`, `IFileDialog`, Win32 Toast | Global `NSMenu` (`MenuRole` routing), runtime **`NSTouchBar`**, `NSDockTile`, `NSStatusItem`, `NSOpenPanel` | Pure-Java D-Bus: **`XDG Desktop Portal`**, `LauncherEntry`, **`StatusNotifierItem` + `dbusmenu`**, `MPRIS2`, Notifications | `NotificationManager`, `Storage Access Framework` (SAF), App Intents | `navigator.setAppBadge()`, `navigator.mediaSession`, File System Access API |

*(Optional future Spatial 2D Panel backends target **OpenXR `XrCompositionLayerQuad`/`Cylinder`** via FFM `openxr_loader`, **Android XR**, and **WebXR Layers**, enabled by the anchor-relative sub-surface and transient-pointer contracts.)*

---

## 2. Scene Primitives, Visual Effects, and Controllable Animations

### 2.1 First-Class `kala-ui-scene` Nodes
- **Container & Modifier Nodes**: `TransformNode` (frozen `2×3` 2D affine baseline), `ClipNode` (axis-aligned rect, rounded rect, or path mask), `LayerNode` (isolated offscreen group opacity, separable blend modes, color matrix, Dual-Kawase / 3-pass box blur, and backdrop blur), and `ScrollNode` (2D viewport + prediction bounds).
- **Leaf Drawing Primitives**:
  - `BoxPrimitive`: Rounded rectangles with solid/linear/radial gradients, hairlines/borders, and **closed-form analytical SDF + Gaussian `erf` inner/outer shadows** (requiring zero offscreen FBOs).
  - `GlyphRunPrimitive`: Font asset handle, size/variation coords, `glyphId[]` with 2D `(dx, dy)` offsets, `GlyphOrientation` (`UPRIGHT_0`, `ROTATED_CW_90`, `ROTATED_CCW_90`), fill, and decorations.
  - `ImagePrimitive` & `PathPrimitive`: Content-hashed images and Bézier paths with optional RTL directional `autoMirror` flags.
  - `SpriteBatchPrimitive`: Single-node contiguous primitive-array batch (atlas ID, source rects, 2D transforms, tints) for high-density 2D games (FXGL-class) and scatter/flame-graph visualizations.
  - `ExternalSurfacePrimitive`: Hardware-synchronized imported surface (`DXGI HANDLE`, `IOSurfaceRef`, `DMA-BUF` fd, `HardwareBuffer`, WebGPU `GPUTexture`) with explicit fence/semaphore ownership and tiled bitmap fallback for CPU/remote paths.

### 2.2 In-Window Optical Glass vs. Display Media Adaptation
- **In-Window Optical Glass (`SurfaceMaterial`)**: For floating toolbars and cards over in-app scrolling content, `render-gpu` provides an optical glass pass (downsampled backdrop blur + SDF edge-normal refraction + Fresnel specular rim + blue-noise dithering), degrading deterministically to translucent/opaque fills on `render-cpu`, `prefersReducedTransparency`, or `E_PAPER`.
- **Specialized Display Media (`DisplayMedium`)**:
  - **`E_PAPER` (E-Ink)**: Suppresses transitions and caret blinking, switches `ScrollNode` to **page-stepped scrolling**, disables RGB subpixel AA and blurs/shadows, activates monochrome high-contrast borders with optional 1-bit/4-bit **Atkinson dithering**, and tags commits with partial fast-ink (`A2`/`DU`) vs. full ghost-clearing (`GC16`) waveform hints.
  - **`PROJECTION_HIGH_AMBIENT`**: Boosts dark-tone separation, promotes minimum font stroke weights, and applies `overscan` safe margins.

### 2.3 JavaFX-Grade Controllable Animation Engine
- Pairs 1-line implicit transitions (`.transition(Spring.SNAPPY)`) with explicit, scrubbable **`AnimationController`**, **`Timeline` (`KeyFrame`s + cue callbacks)**, **`Tween`**, **velocity-preserving interruptible `SpringAnimation`**, **`Sequence` / `Parallel` / `Stagger`**, and single-layout **FLIP** transitions.
- Supports `play()`, `pause()`, `resume()`, `stop()`, **`seek(duration / fraction)`** (interactive gesture scrubbing), **`setRate(float)`** (reverse playback & time dilation), `cycleCount`, and `autoReverse` over unboxed primitive tracks (`FloatSignal`, `IntSignal`, premultiplied `OKLab` `Color`), auto-disposed by the owning `Component`'s `EffectScope`.

---

## 3. Fine-Grained Safe Geometry, Foldables, and Multi-Window UX

- **`ViewportSafeGeometry` & Foldables**: Exposes `safePadding`, exact **`cutoutRects`** (allowing headers/HUDs to utilize space flanking camera notches), **`waterfallInsets`** (curved display edges), **`screenCornerRadii`** (concentric corner matching), **`systemGestureInsets` + `systemGestureExclusionRects` writeback**, and **`DisplaySegments` / `FoldPosture`** (`hingeBounds`, occlusion, `FLAT` vs. `HALF_OPENED` tabletop/book split).
- **Multi-Window & Cross-Window DnD**: Shares GPU `Device`, glyph/image atlases, and `mmap` font slices across windows; uses `CompletableFuture`-based non-blocking modality (`WINDOW_MODAL` Sheets / `xdg-dialog-v1`); supports intra-process **tab tear-off and re-docking** alongside multi-MIME `DataTransfer` promise clipboard/DnD (`text/plain`, sanitized `text/html`, `text/uri-list`, `image/png`, Linux/BSD middle-click `PRIMARY` selection, spring-loaded targets, and flow-controlled remote file drops); and auto-recovers off-screen windows on monitor hot-unplug.

---

## 4. DevTools, JBR DCEVM Hot Reload, Testing, and Game Hosting

1. **`kala-ui-devtools` (Optional Dev Module, Zero Reflection)**:
   - **JBR DCEVM Hot Reload**: Intercepts `-XX:+AllowEnhancedClassRedefinition` (`ClassFileTransformer` `classBeingRedefined != null`), tracing synthetic lambdas/inner classes to enclosing `Component`, `Skin`, or `Theme` classes; resets `EffectScope`, re-runs `build()` on live instances with best-effort compatible state retention, reconciles focus/scroll by key/path, and watches assets/i18n bundles via NIO `WatchService`.
   - **In-Scene Diagnostic Overlay**: Element picker (logical `inline × block` vs. snapped `px`, `Alphabetic`/`Central` baselines, `44×44 dp` touch slop, `FocusScope` 2D arrows, semantic roles), dirty-rect & `32×32` CPU tile flashing, commit/raster phase timings & thread allocation-byte sentinel, style target/transition precedence & signal provenance inspector, and one-click environment simulator (`RTL`, `VERTICAL_LR` Mongolian, `200%` text scale, forced colors, `0.1x` slow-motion animations, `UNCAPPED` FPS, simulated remote RTT).
2. **Bidirectional Game & Editor Hosting**:
   - **Upward (FXGL-class 2D/Hybrid Engines & Editors)**: Combines `SpriteBatchPrimitive`, zero-copy `ExternalSurfacePrimitive` 3D viewports, bounded fixed-timestep `FrameTicker`, `PointerLock` raw mouse deltas, `PhysicalKey` scancodes, and multi-axis `ControllerDevice` + `Trigger Rumble`.
   - **Inward (`EmbeddedPlatformHost` In-Game UI Overlay)**: External LWJGL / `vulkan4j` / native game loops drive ticks and input into `kala-ui`, rendering rich HUDs, virtualized inventories, international typography, native IME, and screen-reader semantics directly into a host texture.
