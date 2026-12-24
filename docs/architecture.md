# Oruto Architecture

**Oruto** (`cloud.oruto`, https://oruto.cloud) is a pure-Java, cross-platform, high-performance, low-footprint UI framework built on **Java 25**.

---

## 1. Goals and Scope Boundaries

### 1.1 Core Goals
1. **Pure Java, Zero Bundled Native Libraries, & Pluggable Backends**
   - Font parsing, text shaping and layout, core image codec abstractions (with minimal built-in codecs and pluggable pure-Java providers such as `jwebp` for WebP), 2D vector/UI rasterization, layout calculation, and reactive state management are written entirely in pure Java.
   - Official distributions never bundle or extract custom `.dll`, `.so`, or `.dylib` files: default desktop backends invoke host OS libraries via the Java 25 FFM API (`java.lang.foreign`). Crucially, **FFM native linking (`Linker` / `SymbolLookup`) is never hardcoded into core or SPI contracts**, allowing any windowing or GPU backend to be replaced independently (e.g., Android SDK or embedded HotSpot mobile hosts, Wasm JS/WebGPU, pure UNIX sockets, embedded `DRM/KMS`, static-linked iOS `@CFunction`/JNI, `SDL3`/`LWJGL`, or `JavaFX`/`Swing` migration bridges).
2. **Zero `java.desktop` Dependency**
   - Core modules depend strictly on `java.base`—never on AWT, Swing, Java2D, or `javax.imageio`.
3. **Pragmatic Cross-Platform Reach (Java 25 JVM First)**
   - Treats **Java 25 JVM on desktop (Windows, Linux, macOS, BSD)**, **headless testing**, and **remote rendering** as primary targets, while keeping SPI boundaries clean for **GraalVM `native-image` (Tier 2)** and longer-term **mobile (embedded HotSpot or Android ART) and browser WasmGC (Tier 3+)** backends.
4. **Zero-Reflection, AOT-Ready Architecture (`native-image` Tier 2)**
   - Uses zero runtime reflection and zero dynamic bytecode generation from day one, keeping the codebase continuously compatible with GraalVM `native-image` standalone binaries and precomputed read-only image-heap lookup tables.
5. **High Performance & Low Resource Footprint**
   - Combines data-oriented storage, sparse widget properties, on-demand scheduling (zero periodic wakeups when idle), conservative dirty-region tracking, a low-memory **pure-Java CPU tile rasterizer**, and a **lightweight GPU instanced renderer**.
6. **Native Remote Rendering (Remote UI)**
   - Decouples application logic from presentation over a versioned scene and input protocol, allowing an application running on Machine A to render interactively on Machine B (a thin native viewer or browser Wasm client).

### 1.2 Scope Discipline and Explicit Non-Goals
To keep the framework lean rather than bloating into a monolithic OS layer, capabilities follow a three-ring boundary:
- **Core Engine**: Layout geometry (including foldable hinges), display media adaptation (SDR, wide-gamut/HDR, E-Ink, projectors), multi-modal input (mouse, touch, pen/eraser, trackpad, rotary, multi-axis controllers, haptics/rumble), rich text/IME, and unified semantics.
- **Optional Modules & Host Capabilities**: Features loaded only when needed—compile-time localization (`oruto-i18n`), paginated vector PDF printing (`oruto-print`), zero-bundle system browser embedding (`oruto-webview`), headless semantic testing (`oruto-test`), JBR DCEVM hot reload & inspector overlays (`oruto-devtools`), optional terminal character-grid UI (`oruto-tui`), sandboxed OS file portals, biometric/WebAuthn prompts, autofill, notifications, and deep-link commands.
- **Explicit Non-Goals (Out of Scope)**:
  1. *Hardware I/O, sensors, real-time DSP, & media decode/plugin engines*: Cameras, capture cards, microphones, low-latency audio DSP/plugins (ASIO/CoreAudio, VST3/CLAP), video codecs/OpenFX plugins, MIDI, GPS, barometers, NFC/serial/scanner hardware, and GPIO belong in separate FFM/off-heap libraries (such as `oruto-audio` or `oruto-device`), feeding Oruto via lock-free ring buffers, `Signal`s, or zero-copy `ExternalSurface` frames.
  2. *OS-restricted out-of-process widget archives*: Surfaces where host OSes forbid custom rendering pipelines (Apple WidgetKit / Dynamic Island Live Activities requiring serialized SwiftUI archives; Android `AppWidgets` requiring `RemoteViews` XML) integrate only via deep-link commands and system notifications.

---

## 2. Design Philosophy

Tailored to standard Java 25 (modern GC and JIT/AOT, no custom `javac` compiler plugin), Oruto combines ideas from modern declarative toolkits and proven desktop frameworks while avoiding their respective pitfalls:

| Layer | Architectural Approach | Pitfalls Avoided |
| :--- | :--- | :--- |
| **Components & Reactivity** | **Build-once retained widget tree** + **push-pull primitive `Signal`s** (SolidJS fine-grained subscriptions + JavaFX lazy invalidation) + **flat chained styling** (GPUI / CPUI style) | No custom compiler plugin (Compose); no nested generic wrapper heap bloat (SwiftUI on JVM); no immediate-mode per-frame UI re-execution GC churn |
| **Controls & Desktop UX** | **Thin base class + sparse property slots** (WPF `DependencyProperty` spirit) + **lookless controls with sub-part IDs** (`Control` / `Behavior` / `Skin`, **WAI-ARIA APG / React Aria** behavior + **Adobe Spectrum 2–inspired** typed theme tokens) + **zero-cloning tunneling/bubbling events** | No heavyweight god-class (`javafx.scene.Node`); no eager `Property` wrappers on static fields; no runtime string CSS selector matching; no mobile-first desktop bloat or single-OS visual lock-in |
| **Layout & Concurrency** | **Single-pass fast-path layout** (with bounded intrinsic queries) + **shared-edge pixel snapping** + **UI tree / Scene tree isolation** with decoupled logical commits and presentation | No unbounded multi-pass $O(2^N)$ layout blowups; no synchronous readback from UI logic into the render thread or remote viewer |
| **Fonts & Typography** | **Zero-copy immutable font views** (`fontations`: `read-fonts` / `skrifa` model over `MemorySegment` + stateless `GlyphOutlineSink` / `ColrPainter`) + **`harfrust` / `parley`-style shaping & layout** (verified against **FreeType / HarfBuzz** oracles) | No eager full-font object-tree heap bloat; no mutable `FT_Face` thread-safety hazards; no per-record wrapper allocations in hot table lookups (`cmap`/`hmtx`/`glyf`/`GSUB`) |
| **2D Graphics & Renderers** | **Standalone-capable 2D stack** (`kurbo`/`peniko` geometry & brushes + stateless `DisplayList` tape) -> **GPUI SDF fast-path** (95% UI primitives) + **Vello Sparse Strips** (`vello_cpu` / `vello_hybrid` shared analytical vector AA) + **pure-Java `oruto-shader` single-source IR & offline bundles** (`naga` + Impeller spirit) | Avoids `Graphics2D` mutable-state leaks; avoids Classic Vello heavy GPU-compute lock-in & VRAM bloat; avoids Impeller desktop `4x MSAA` VRAM tax, runtime shader compilation jank, and external C++ shader toolchains (`slangc`/`shaderc`/`dxc`/`SPIRV-Cross`) |

---

## 3. Module Topology and Portability

### 3.1 Layered Architecture
`oruto-scene` acts as the clean seam separating upper-level state, widgets, layout, typography, and image decoding from lower-level rasterization, GPU drivers, windowing shells, and network transport:

```text
┌─────────────────────────────────────────────────────────────────────────┐
│  Widgets, Theme, & Optional Extensions (widgets / i18n / print / test)  │
│  Lookless controls, virtualized lists/trees, rich text, themes,         │
│  build-time i18n, vector PDF print, headless tests, DCEVM DevTools      │
├─────────────────────────────────────────────────────────────────────────┤
│  Core UI Engine (oruto-core)                                            │
│  Thin Widget base & sparse storage, constraint layout, event routing,   │
│  FocusScope navigation, animations, versioned commit scheduler          │
├─────────────────────────────────────────────────────────────────────────┤
│  Pure Java Typography & Images (oruto-font, oruto-text, oruto-image)    │
│  oruto-font: zero-copy OpenType/TrueType tables, outlines, & fsType     │
│  oruto-text: Unicode tries, shaping, fallback, & TextLayoutResult       │
│  oruto-image: pluggable ImageCodec SPI (built-in PNG/QOI + e.g. jwebp)  │
├═══════════════════[ Versioned Scene & Input Seam ]══════════════════════┤
│  Retained Scene & DisplayLists (oruto-scene)                            │
│  Spatial layers/clips/transforms, resource refs, DisplayList fragments  │
├───────────────────────────────────┬─────────────────────────────────────┤
│  CPU Tile Rasterizer              │  GPU Batch & Strip Engine           │
│  (oruto-render-cpu)               │  (oruto-render-gpu + GpuHal SPI)    │
│  Pure-Java L1-tile 2D rasterizer  │  Pure-Java batcher -> pluggable HAL │
├───────────────────────────────────┴─────────────────────────────────────┤
│  Pluggable Platform & GPU Driver Backends (PlatformHost × GpuHal SPIs)  │
│  Default FFM (win32|macos|wayland|x11; vk|d3d11|mtl) | web-http/remote  │
│  Optional: android | wasm | pure-socket | drm-kms | ios-jni | fx/swing  │
├─────────────────────────────────────────────────────────────────────────┤
│  Foundation & Portable Contracts (oruto-base & host/surface/hal SPIs)   │
│  Geometry & color types, unboxed Signals, buffer pools, portable SPIs   │
└─────────────────────────────────────────────────────────────────────────┘
```

### 3.2 Acyclic Dependencies and Linker-Free Pluggable Backend Seams
To prevent circular dependencies—and to keep `core`, `render-gpu`, and thin remote viewers completely independent of how a target talks to native code—all host, surface, GPU HAL, resource, and session interfaces live in lightweight, **100% `Linker`-free (zero restricted native access)** contract packages:

```text
[host / surface / gpu-hal / resource / session contracts]  ──►  base
font          ──►  base, [resource-contracts]
text          ──►  base, font, [resource-contracts]
image         ──►  base, [resource-contracts]
scene         ──►  base, [resource-contracts]
core          ──►  base, font, text, image, scene, [host-contracts]
widgets       ──►  core
shader        ──►  base
render-cpu    ──►  scene, [resource-contracts], [surface-contracts]
render-gpu    ──►  scene, [resource-contracts], [surface-contracts], [gpu-hal-contracts]
gpu-*         ──►  [gpu-hal-contracts], [surface-contracts], shader
print         ──►  scene, font, [resource-contracts]
remote-codec  ──►  scene, [resource-contracts], [session-contracts]
platform-*    ──►  [host-contracts], [surface-contracts]
output-*      ──►  [gpu-hal-contracts], [surface-contracts]
test          ──►  core, render-cpu
devtools      ──►  core, scene
webview       ──►  core, [surface-contracts]
webview-system ──► webview   (zero-bundle native FFM: WebView2 / WKWebView / WebKitGTK)
webview-jcef  ──►  webview   (optional JVM-only JBR / jcefmaven OSR bridge; isolated outside java.desktop-free & zero-reflection core)
tui           ──►  core, widgets
```

- **Closed Font, Typography, Image, & Pagination Seams**: `oruto-font`, `oruto-text`, and `oruto-image` enforce strict compile-time separation: `oruto-font` parses OpenType/TrueType tables zero-copy (exposing raw `CBDT`/`CBLC`/`sbix` bitmap slices for `oruto-image` decoder callbacks and stateless `COLRv1` paint visitors without depending on `oruto-image` or `oruto-scene`), `oruto-text` layers Unicode tries, shaping, font fallback, and `TextLayoutResult` on top of `oruto-font`, and `oruto-image` hosts the pluggable `ImageCodecRegistry` SPI. `scene` and `render-*` consume only positioned **`GlyphRun`s + `FontResourceId`s** (defined in `[resource-contracts]`, resolving glyph outlines/rasters via `[resource-contracts]` backed by `oruto-font` or remote glyph atlases)—never depending on `oruto-text` (`TextLayoutResult` or rich-text editing models), which `core` or headless callers lower directly into `GlyphRun`s. Likewise, `oruto-print` depends only on `scene` and `font` (staying 100% `oruto-text`-free and widget-free): upper layers (`core` / `widgets`) implement a `PageableDocument` source that lays out non-virtualized page slices (all 10,000 rows of a table) and streams **per-page `Scene`s** into `PdfSceneBackend`.

- **Safe `MemorySegment` Only (Zero `Linker` / Restricted APIs) & Minimal `P0` SPIs**: `base`, `font`, `text`, `image`, `scene`, `shader`, `core`, `widgets`, `render-cpu`, `render-gpu` (batching, Vello Sparse Strips, LRU atlases, `PictureCache`), and all `[*-contracts]` may use the **safe `java.lang.foreign` memory subset** (`MemorySegment`, `ValueLayout`, `MemoryLayout`, `Arena`, `SegmentAllocator`—requiring zero `--enable-native-access`), while **strictly forbidding native interop and restricted APIs** (`Linker`, `SymbolLookup`, `FunctionDescriptor`, `MemorySegment.reinterpret`, `AddressLayout`). Shared or cross-thread `MemorySegment` inputs must never use confined `Arena`s, owned off-heap buffers (e.g., `PixelBuffer`) expose deterministic `AutoCloseable` / pool lifecycle semantics, and inner per-pixel/tile loops keep monomorphic storage to avoid Heap-vs-Native C2 megamorphic degradation. Low-level interop escape hatches (native window handles, external GPU devices) and all `P2`/`P3` domain extensions (HDR bypass, hardware video underlays, `Spout2`/`Syphon` export, E-Ink waveform hints, external-caret IME positioning) live behind type-safe **opaque capability queries (`queryCapability(Class<C>)`)** so `P0` core contracts stay lean and never bloat prematurely.
- **Orthogonal `PlatformHost` × `GpuHal` Pluggability**: Windowing/OS integration (`PlatformHost`), GPU driver submission (`GpuHal`), and optional providers (`ImageDecoder`, `WebViewProvider`, `SystemFontProvider`) swap independently at **coarse frame/batch boundaries** (incurring zero per-widget or per-pixel virtual-call overhead). Explicit builder wiring (`OrutoApp.builder().platform(...).gpuHal(...)`) enables full GraalVM `native-image` dead-code elimination of unused backends, falling back to `ServiceLoader` discovery when omitted.

### 3.3 Target Portability and Runtime Adapters
Oruto prioritizes **Java 25 JVM** as its unambiguous primary baseline. Core modules (`base`, `font`, `text`, `image`, `scene`, `core`, `widgets`, `render-cpu`) compile directly against **Java 25** (`java.base`)—using `ScopedValue`, Virtual Threads, `Float.float16ToFloat`, and modern language features natively without downgrading bytecode or maintaining Multi-Release JAR splits for legacy Android ART or WasmGC toolchains. Only a minimal set of runtime seams stays swappable for non-JVM or constrained hosts:
- **Safe `MemorySegment` Baseline (Zero Custom `ByteSlice` Wrapper)**: Core modules use standard Java 25 `MemorySegment` directly across heap `byte[]`/`int[]`, `ByteBuffer`, off-heap `Arena` buffers, and `FileChannel.map` (`mmap`) views. For Tier-3 runtimes lacking native `java.lang.foreign` support (such as Android ART or TeaVM WasmGC), a lightweight build-time bytecode-relocated shim over `byte[]`/`ByteBuffer` supplies the minimal safe memory subset without burdening Tier-1/Tier-2 hot paths with extra wrapper indirection.
- **`AsyncWorkExecutor`**: Defaults to Java 25 virtual threads on JVM, swappable for bounded worker pools or cooperative task queues on constrained runtimes.
- **`SimdRasterKernel`**: Discovered via runtime capability probing so scalar code loads cleanly on JDK 25 even when `--add-modules jdk.incubator.vector` is absent, with separate benchmarking across C2 JIT and `native-image`.

| Target Environment | JDK / Runtime Baseline | Default Backend Mechanism | Support Tier |
| :--- | :--- | :--- | :--- |
| **Linux (`x64`, `AArch64`), Windows (`x64`), macOS (`AArch64`)** | **Java 25 JVM** | Java 25 FFM *(replaceable via SPI)* | **Tier 1** (Primary development & release target) |
| **Web / Remote JVM Host (`platform-web` / `platform-remote`)** | **Java 25 JVM** *(browser acts as thin viewer)* | Pure-Java HTTP/WebSocket *(dirty-tile bitmap or `SceneDelta` + WebGPU/WebGL2)* | **Tier 1** *(P2 delivery)* |
| **Desktop Standalone Binaries (`Linux` / `Windows` / `macOS`)** | **GraalVM 25 `native-image`** | Java 25 FFM *(zero-reflection AOT)* | **Tier 2** (Continuously guarded from P0) |
| **Windows (`ARM64`), macOS (`x64`), FreeBSD / OpenBSD / NetBSD** | **Java 25 JVM** | Java 25 FFM or Pure-Socket / JNI SPI | **Tier 2** (JVM primary, AOT best-effort) |
| **Mobile / Android (`platform-android`)** | Embedded **HotSpot (Java 25)** *(preferred future path)* or Android ART | Native Surface / `GLES3` / Vulkan / Android SDK | **Tier 3 / Exploratory** *(not blocking P0–P1 core)* |
| **Browser WasmGC (`platform-wasm`)** | GraalVM WebImage (`svm-wasm`) / TeaVM WasmGC | JS / DOM / WebGPU / WebGL2 | **Tier 3 / Exploratory** *(not blocking P0–P1 core)* |
| **Legacy Desktop OSes (e.g., Windows XP `x86`)** | Custom **Java 25 JVM** ports *(32-bit / legacy OS)* | `render-cpu` + Win32 GDI `BitBlt` *(optional SPI: `D3D9`)* | **Tier 3 / Deferred** *(future backend work; never constrains Tier 1–2)* |
| **Alternative & Bridge Hosts *(SPI Extensions)*** | JVM / AOT / Mobile / Embedded | `JavaFX`/`Swing` bridges, `SDL3`/`LWJGL`, Linux `DRM/KMS`, iOS `@CFunction`/static JNI | **Extensible SPI** (Zero core changes required) |

*Deferred Legacy-OS Adaptation Notes*: Supporting legacy environments such as **Windows XP (`x86`, 32-bit)** on custom Java 25 ports stays isolated to backend modules without downgrading modern defaults—relying primarily on **`render-cpu` + Win32 `CreateDIBSection`/`BitBlt`** (with an optional `GpuHal` plugin such as `D3D9` if hardware acceleration is later desired). In `platform-win32`, future XP/`x86` enablement requires only: (1) probing Win10+ DPI exports (`SetProcessDpiAwarenessContext`, `GetDpiForWindow`, `GetDpiForSystem`, `AdjustWindowRectExForDpi`) optionally with fallback to `GetDeviceCaps(LOGPIXELSX)` and `AdjustWindowRectEx`, and (2) adapting pointer-sized Win32 types (`WPARAM`/`LPARAM`/`LRESULT`/`UINT_PTR`), struct offsets (`WNDCLASSEXW`/`MSG`/`PAINTSTRUCT`), and calling conventions to 32-bit `x86` (`ValueLayout.ADDRESS.byteSize() == 4`).

---

## 4. Execution Model: Thread Topology, Logical Commits, and Presentation

### 4.1 Thread Topology & Decoupling Logical Commits from `VSync`
- **Merged Platform & UI Writer Thread + Optional Render Thread**: Aligning with the modern industry convergence (GPUI, Compose, JavaFX, and Flutter 3.29–3.35+ after merging its Platform and UI threads), Oruto runs the **single serial UI writer directly on the OS Platform Main Thread** (macOS AppKit thread 0, Win32 `HWND` message-pump thread, Wayland/X11 event-loop thread). This eliminates cross-thread channel serialization and deadlocks for synchronous OS contracts (IME `TSF`/`NSTextInputClient`, accessibility queries, `WM_NCHITTEST`, and frame-synced `NativeViewHost` positioning).
  - **Render / Presentation Isolation**: Once a commit publishes an immutable `Retained Scene` snapshot, rasterization and GPU submission/swapchain `Present` may run on an **optional dedicated Render Thread** so GPU driver stalls or `Present` waits never block UI input or logical commits—while single-threaded hosts and `HeadlessTestPlatform` execute presentation inline on the same thread with zero synchronization overhead.
  - **Off-Thread Work & Modal OS Loops**: Heavy I/O, image decoding, syntax highlighting, and application logic run on `AsyncWorkExecutor` (Java 25 virtual threads / worker pools) and marshal state updates back to the UI writer. During Win32 modal resize/move loops (`WM_ENTERSIZEMOVE`), `WM_SIZE` / `WM_TIMER` callbacks continue driving live commits and redraws smoothly.
- **Logical Commits Never Wait for `VSync`**:
  - Hidden windows, system-tray apps, and remote sessions throttled to `5 FPS` still process commands, IME edits, window-close vetoes, and semantic queries immediately, skipping or coalescing pixel presentation.
  - Automated tests and AI agents await **a specific action's resulting `commitVersion`** (with explicit timeouts and blocker diagnostics) rather than "zero active animations," so an infinite loading spinner never hangs `await`.

```text
Event / Async Batch ──► Reactive Propagation ──► Structural Reconciliation ──► Style Resolution
                                                                                      │
Post-Commit Effects ◄── Atomic Publish ◄── Scene / Hit-Test / Semantics ◄── Layout ◄──┘
```

- **Strict Commit-Phase Invariants, Convergence, & Full Runtime Recovery**: Single-writer execution prevents thread races, while explicit phase guards prevent single-threaded re-entrancy corruption:

| Phase | Mutate Reactive State | Mutate Widget Tree | Rules & Convergence Guarantees |
| :--- | :---: | :---: | :--- |
| **1. Event / Async Batch** | Allowed | Queued / Dirty Flag | Mutates `Signal`s; marks dirty domains (`0` wakeups when clean & idle) |
| **2. Reactive Propagation** | **Forbidden** | **Forbidden** | Steps active tickers/springs; pulls dirty `Computed`s in topological order |
| **3. Structural Reconciliation** | **Local Init Only** | **Allowed (Top-Down)** | Reconciles `Show`, `Switch`, `KeyedEach`, `MovableContent`; `build(cx)` may allocate local state/subscriptions, **never mutating existing signals** (ensuring single-pass top-down convergence) |
| **4. Style Resolution** | **Forbidden** | **Forbidden** | Resolves Target & Presented style values without side effects |
| **5. Layout & Pixel Snap** | **Forbidden** | **Scoped Virtualization Only** | Realizes/recycles virtual slots strictly inside the active viewport subtree—never invalidating ancestors or already-measured siblings |
| **6. Scene / Hit-Test / Semantics** | **Forbidden** | **Forbidden** | Projects geometry & `DisplayList` refs into `Retained Scene` snapshots |
| **7. Atomic Publish** | **Forbidden** | **Forbidden** | Publishes `(commitVersion, Scene, Hit-Test Snapshot, optional Semantics)` |
| **8. Post-Commit Effects** | Next Batch | Next Batch | Runs `afterCommit` hooks with a bounded cascade cap to catch infinite loops |

  **Transactional Mount & `ErrorBoundary` Recovery**: New mounts stage `EffectScope`s tentatively—if `build(cx)` throws, partial subscriptions dispose immediately without attaching broken nodes. If a mounted subtree throws during phases `2–6`, the nearest `ErrorBoundary` unmounts that subtree (disposing its `EffectScope`, releasing pointer capture, and **restoring `FocusScope` to the nearest surviving focusable ancestor**), substitutes an inert fallback widget within a single bounded recovery step, and **preserves pending dirty flags on unrelated healthy subtrees** (retaining the last valid committed snapshot if root fallback fails).

### 4.2 Frame Pacing, Presentation Timing, Occlusion, and Deep Hibernation
Windows configure wakeup triggers, FPS caps, swapchain preferences, and in-flight frame depth (`1` or `2` to avoid triple-buffering lag):
- **`ON_DEMAND_VSYNC` *(default)***: Dormant when idle; aligns to monitor VSync (`60Hz–240Hz` VRR) when active.
- **`CAPPED(maxFps)`**: Coalesces presentation to an explicit ceiling (e.g., `30 FPS` battery-saver utilities, `5–10 FPS` E-Ink, or low-bandwidth remote sessions).
- **`CONTINUOUS_VSYNC`**: Wakes every refresh for active `FrameTicker` game/video views using a bounded fixed-timestep accumulator.
- **`UNCAPPED`**: Requests immediate presentation where supported (falling back to `FIFO` where required by Vulkan/OS) for latency testing and `oruto-devtools` benchmarks.
- **Hardware Presentation Timing Feedback**: Surfaces report OS presentation telemetry (`DXGI_FRAME_STATISTICS`, `MTLDrawable.addPresentedHandler`, Vulkan Display Timing / `VK_KHR_present_wait`, Wayland `wp-presentation-time` providing `actualPresentNanos`, `refreshIntervalNanos`, and `droppedFrameCount`) so NLEs, DAWs, and media players can lock `23.976` / `59.94 fps` video cadence to an external audio master clock.
- **Occlusion Gating & Zero-VRAM Deep Hibernation (`OCCLUDED → HIBERNATED`)**:
  - **`OCCLUDED` / Minimized**: Detected via macOS `NSWindow.occlusionState`, Win32 minimized / DWM cloaked / DXGI occlusion, and Wayland suspended frame callbacks—automatically pausing visual-only `FrameTicker`s (such as 120Hz music-player spectrum visualizers or fluid backdrops) for `0%` background UI CPU/GPU load.
  - **`HIBERNATED` (Background Launcher / Tray Mode)**: For apps like game launchers hiding to the tray while a game runs, hibernation destroys all swapchains, FBOs, `PictureCache`s, and GPU atlases, **optionally closes the entire `GpuHal` `Device` (`0 B` VRAM and zero discrete-GPU driver wake lock)**, purges decoded bitmap/layout caches, allows optional widget-tree dehydration down to lightweight `Persistent State Owner` tokens, and triggers heap compaction / OS page uncommit—transparently reconstructing the GPU context and UI on wakeup.

### 4.3 Backpressure, Coalescing, and Input Causality
- **Versioned Delta Recovery**: Every delta declares `(viewGeneration, baseVersion -> targetVersion)`. If a slow GPU or remote viewer falls behind (e.g., parked at `v9` while `v10` creates a node and `v11` recolors it), it either applies deltas in sequence before drawing once, receives a **coalesced delta `(v9 -> v11)`**, or falls back to a **full snapshot** when its memory budget fills. Non-droppable events (IME acks, announcements, resource releases) travel on reliable ordered records.
- **Co-Versioned Hit-Testing & Animation Consistency**: Pure drawing primitives lack disabled states, modal blocking, and part IDs. Each layout commit publishes a lightweight **Hit-Test Snapshot**, and pointer events carry `(viewGeneration, presentedCommitVersion, predictedScrollEpoch)`. To prevent mid-flight geometry drift under a single `commitVersion`, autonomous compositor-thread animations in **`P0`–`P1`** are restricted to **hit-test-invariant properties** (`opacity`, color, shader uniforms, or non-interactive `HitTestPolicy.PASSTHROUGH` effects); interactive geometric animations step through logical commits (until `P2+` adds `(presentedFrameId, sampledTransformSnapshot)` hit inversion). If a target retired or shifted between presentation and dispatch, the host cancels or resynchronizes rather than landing a stale click on the wrong item.

---

## 5. Component Model, Reactivity, and Styling (`oruto-core`)

### 5.1 Build-Once Components, Five Identities, and `EffectScope`
Component `build()` methods execute **once upon mount** rather than re-running every frame. Static properties store unboxed primitives directly; reactive bindings attach only where explicitly bound.

```java
public final class CounterCard extends Component {
    // Keyed component state survives DCEVM build() remounts and cross-window tab migration
    private final IntSignal count = state("count", () -> Signal.ofInt(0));

    @Override
    protected Widget build(BuildContext cx) {
        return Column.create()
            .style(s -> s.paddingInline(16).paddingBlock(12).gap(12).rounded(8).bg(Theme.SURFACE))
            .children(
                Text.bind(() -> "Clicked: " + count.get() + " times")
                    .style(s -> s.fontSize(15).weight(FontWeight.BOLD)),
                Row.create()
                    .style(s -> s.gap(8))
                    .children(
                        Button.of("Increment").onClick(e -> count.inc()),
                        Show.when(() -> count.get() >= 10, () -> Badge.of("Hot"))
                    )
            );
    }
}
```

- **Dynamic Props & Same-Key Item Updates**: Because `build()` runs only once per mount, dynamic component inputs and keyed collection builders pass reactive **`ReadableSignal<T>`** handles rather than static object snapshots—so updating `User(1, "Alice")` to `User(1, "Bob")` updates leaf bindings in place without remounting or trapping stale closures:

```java
KeyedEach.of(users, User::id, (user, index) ->
    Text.bind(() -> user.get().name())
);
```

- **Dynamic Structural Containers**: `Show.when(...)`, `Switch.of(...)`, `VirtualList.of(...)`, **`KeyedEach.of(...)`** (reconciling non-virtualized forms/lists by business key without losing focus or input), and **`MovableContent`** (reparenting live tabs across windows while preserving state).
- **Five Orthogonal Identities** (preventing cross-talk when virtualized cells recycle during async loads and active IME input):
  1. **Business Key** — Identifies the domain item across sorting and filtering.
  2. **Persistent State Owner** — Scopes state surviving unmount, tab tear-off, or compatible hot reload.
  3. **Mount Identity & Generation** — Increments whenever a pooled widget rebinds to a new key; every async callback, timer, and pointer capture checks `(mountId, mountGeneration)`.
  4. **Document & Edit Revision** — Versions text, selection, and composition state atomically.
  5. **Commit Version & Surface Generation** — Versions logical scene snapshots independently of swapchain recreation.
- **`EffectScope` & Intra-Mount Async Supersession**: Covers subscriptions created in `build()` *and* timers, animations, captures, and async tasks spawned in event handlers (`cx.scope()`), rolling back cleanly if `build()` throws and resolving active edits before cell pooling. While `mountGeneration` rejects callbacks after unmount/recycling, consecutive async operations **within the same mount** (e.g., an earlier slow search returning after a newer fast search) bind to a replaceable **`LatestTaskSlot` / restartable child `EffectScope`** carrying a monotonic per-slot `requestEpoch` that cancels and supersedes prior in-flight requests.

### 5.2 Glitch-Free Signals and Retained `Environment`
- **Verifiable Signal Rules**: Conditional reads (`flag.get() ? a.get() : b.get()`) dynamically unsubscribe unused branches on each evaluation. Reads within a batch see prior writes immediately; derived signals pull lazily in topological order so diamond graphs never observe mixed old/new states; cycles throw a clear diagnostic. Framework async APIs (`CompletableFuture` dialogs, clipboard, portals) marshal completions onto the UI writer and check `mountGeneration`.
- **Node-Retained `Environment` Snapshots**: Because Java 25 `ScopedValue` bindings exit when the synchronous call returns, mounted nodes retain an immutable reference to their inherited `Environment` (`Theme`, `Locale`, `WritingMode`, `A11yPreferences`) for deferred closures. Detached popups inherit logical theme/locale from their owner widget while reading `renderScale` and `hdrHeadroom` from their host surface.

### 5.3 Thin Base Class and Two-Phase Styling
- **Sparse Properties**: `Widget` holds only tree links, layout bounds, state bitmasks, and an optional sparse extension array—paying zero per-instance fields for unused transforms, shadows, drag handlers, or custom `StyleKey<T>` properties.
- **Two-Phase Target vs. Presented Style Resolution**:
  1. **Target Value**: Resolved first in priority order: `Inherited/Theme Default < Style Variant < Combined Pseudo-States (DISABLED, PRESSED, HOVERED, FOCUSED, FOCUS_VISIBLE) < Inline Binding / Override < Forced-Colors Policy`.
  2. **Presented Value**: If a `.transition(...)` applies, an `AnimationController` smoothly interpolates from the current **Presented Value** toward the new **Target Value** (so dynamic inline bindings trigger transitions rather than shadowing them, reversing smoothly on mid-flight interruption).

---

## 6. Layout, International Writing Modes, and Lookless Controls

### 6.1 Linear-Time Layout Guarantees, Bounded Queries, and Relayout Boundaries
To prevent nested multi-pass containers from degrading into $O(2^d)$ exponential measurement blowups even when individual queries are cached, layout enforces hard **$O(N)$ complexity invariants**:
- **Single-Measure Default & Non-Recursive `IntrinsicQuery` Budget**: Standard containers measure each visible child **at most once** per commit. Auto-sized Grid tracks, wrapped items, and orthogonal subtrees may request side-effect-free `IntrinsicQuery` probes cached by `(queryKind, constraints, contentRevision, fontRevision, envVersion)`, subject to **(a) a strict per-node distinct-evaluation cap per commit (`<= 2`: 1 intrinsic probe + 1 final layout)**, **(b) zero nested multi-constraint cross-axis trial layouts inside an active `IntrinsicQuery`** (descendants aggregate intrinsic sizes bottom-up in one pass), and **(c) a deterministic step-count subtree budget** (falling back deterministically to single-pass extrinsic/flex sizing with a `oruto-devtools` warning if exhausted). Custom `CustomLayout` implementations obey the same contract and publish **one final immutable geometry** per commit.
- **Exact `RelayoutBoundary` & `RepaintBoundary` Conditions**: Tight box constraints (`min == max`) alone do **not** suffice to halt layout invalidation—for example, changing the font of a fixed-size text box leaves its width and height unchanged while shifting its **baseline**, requiring a baseline-aligned parent `Row` to re-place siblings. A node qualifies automatically as a **`RelayoutBoundary`** **only when every geometry output consumed by its parent is invariant** (tight constraints or scroll-viewport clipping, **and** `!parentUsesBaseline` or fixed/suppressed baseline export, with ancestor `IntrinsicQuery` caches invalidated along their own dependency channel). Visual-only `.repaintBoundary()` nodes isolate `PAINT` invalidation without overriding layout geometry invariants.

### 6.2 Orthogonal Writing Modes (`RTL` and Vertical Traditional Mongolian)
`Locale`, inline `TextDirection` (`LTR` / `RTL`), and container `WritingMode` are decoupled—so a vertical document pane never forces surrounding toolbars, charts, or video controls to rotate:
- `HORIZONTAL_TB` + `LTR` (Latin, modern CJK, Cyrillic: inline `Left → Right`, block `Top → Bottom`)
- `HORIZONTAL_TB` + `RTL` (Arabic, Hebrew, Persian: inline `Right → Left`, block `Top → Bottom`)
- **`VERTICAL_LR` + `LTR`** (**Traditional Mongolian, Manchu, Sibe**: inline `Top → Bottom`, **block `Left → Right`**)
- `VERTICAL_RL` + `LTR` (Traditional vertical CJK: inline `Top → Bottom`, block `Right → Left`)

At orthogonal boundaries (e.g., a horizontal `300 × 80 dp` parent hosting a `VERTICAL_LR` child), constraints transpose automatically (`maxInline = 80, maxBlock = 300`). Horizontal modes align to the **`Alphabetic` baseline**; vertical modes switch to the **`Central` baseline** (matching OpenType `BASE`/`vhea` and the Mongolian *Nirugu* spine).

### 6.3 Shared-Edge Pixel Snapping, 64-Bit Virtualization, and Infinite 2D Canvases
- **Shared-Edge Snapping**: Rounding child widths independently causes 1px seams (`2 * round(10 * 1.25) = 26 px != round(20 * 1.25) = 25 px`). Layout snaps **shared ancestor edges** (`[0, 13, 25]` -> widths `13 px` and `12 px`), models `1 physical px` hairlines distinctly from `1 dp`, and freezes **2D affine transforms (`2×3`)** as the cross-platform baseline.
- **Budgeted Virtualization, 64-Bit Timelines, & Spatial 2D Culling**: `VirtualList`, **`VirtualGrid`** (2D icon/thumbnail grids with cross-viewport **rubber-band marquee selection**), `VirtualTree`, and `VirtualTable` (2D row/column virtualization with **interaction-frozen visual ordering** so live sorting never shifts rows beneath an active pointer press or open context menu) realize variable-size items within a bounded per-commit layout budget. Because `float32` loses 1px precision at large offsets (`Math.ulp(20_000_000f) == 2.0f`), scroll and NLE/DAW timeline coordinates use `double` (staying sub-sample exact across 24-hour `48 kHz` timelines exceeding `4 × 10^9` samples) and **`ScrollAnchor(businessKey, double intraItemOffsetDp, AnchorGravity)`**, converting only viewport-local offsets to `float`. **`AnchorGravity.END` (stick-to-bottom)** pins chat/AI timelines to new bottom messages while locking the reading anchor when scrolled up; freeform 2D pan/zoom workspaces (node compositors, CAD, whiteboards zooming `1%–3200%`) pair **2D spatial-index culling (R-Tree / Quadtree)** with tiled `PictureCache` layers.

### 6.4 Lookless Controls, Sub-Part Identity (`PartId`), and Default Theme System
- **Lookless Separation & `PartId`**: Controls separate headless state machines (`Behavior` / `SelectionModel`) from replaceable visual `Skin`s. `Skin`s may mount child widgets or emit `Scene` primitives directly while registering **typed `PartId`s** (e.g., `LOWER_THUMB` and `UPPER_THUMB` on a **Multi-Thumb Range Slider**)—giving each sub-part independent focus, touch slop, pseudo-states, and WAI-ARIA semantics. Controls support both controlled and uncontrolled values without validation writeback loops.
- **Standard Widget Library Baseline (`oruto-widgets`: React Aria Behavior × Spectrum 2–Inspired Default Theme)**:
  - *Normative Behavior & OS Etiquette*: Control state machines, roving-tabindex focus, modal focus trapping, keyboard navigation, and accessibility roles follow **WAI-ARIA APG / React Aria** strictly, paired with light host-OS conventions (primary modifier `Ctrl` vs. `Cmd`, dialog confirm/cancel button order, native titlebar button side) and logical `inline`/`block` layout so `RTL` and `VERTICAL_LR` Traditional Mongolian work out of the box.
  - *Spectrum 2–Inspired Typed Theme Tokens*: Rather than locking the toolkit to a mobile-first or single-OS aesthetic, `oruto-widgets` models its default visual language and strongly-typed `Environment` `Theme` tokens after **Adobe Spectrum 2**—featuring contrast-calibrated multi-surface grays and semantic accents (`accent`/`informative`/`positive`/`notice`/`negative` in Light, Dark, and High-Contrast Forced-Colors presets via OKLCH), crisp 2px offset focus rings, `FILL`/`OUTLINE`/`QUIET` control variants, and explicit density scales (**`COMPACT`** `24–28 dp` for dense productivity tools, Spectrum 2 desktop **`COMFORTABLE`** `32 dp`, and **`TOUCH`** `40 dp`, backed by invisible `44×44 dp` touch hit-test slop).
  - *Zero Proprietary Assets & Full Skinnability*: Uses host system font discovery (never bundling proprietary fonts such as Adobe Clean) and draws standard control micro-icons procedurally as vector `Path`s. Core theme state stays a compact, reflection-free typed token set (avoiding thousands of string-keyed CSS variables), while the Lookless `Skin` seam allows custom brand themes or optional Fluent / HIG / Adwaita / Material theme packs with zero control-logic duplication.

---

## 7. Typography, Rich Text Editing, IME, and Data Transfer

### 7.1 Zero-Copy Fonts (`oruto-font`), Typography (`oruto-text`), Image Codecs (`oruto-image`), and Script Standards
- **Zero-Copy Fonts (`oruto-font`), Staged Format Coverage, & Unicode Tries (`oruto-text`)**: Modeled architecturally after Google's **`fontations` (`read-fonts` + `skrifa`)** for fonts and **`harfrust` + `parley`** for shaping/layout—while using **FreeType** and **HarfBuzz** (and their test suites) as correctness oracles for malformed fonts, hinting tolerances, and complex-script shaping (with `write-fonts`/`klippa` and `hb-subset` guiding `P2` PDF subsetting). `oruto-font` parses OpenType/TrueType tables lock-free over immutable `MemorySegment` views (`mmap` or heap segments)—exposing metrics, `OS/2.fsType` licensing checks, and `GSUB`/`GPOS` table reads via primitive offset-based readers (`ValueLayout` big-endian) rather than allocating per-record Java objects on hot lookups (`cmap`, `hmtx`, `glyf`, `GSUB`/`GPOS`), streaming outlines through stateless `GlyphOutlineSink` (`OutlinePen`-style) callbacks, exposing raw embedded bitmap slices (`CBDT`/`CBLC`/`sbix`) for `oruto-image` decoder callbacks, and traversing `COLRv1` through stateless `ColrPainter` visitors without depending on `oruto-image` or `oruto-scene`. `oruto-text` builds on top of `oruto-font` with precompiled bit-packed tries for **UAX #9 (Bidi)**, **UAX #14 (Line Breaking)**, **UAX #29 (Graphemes)**, and **UAX #50 (Vertical Orientation)** stored in static lookup tables (and the read-only `native-image` heap when AOT-compiled). Format support is staged explicitly so `oruto-font` and `oruto-text` never block early milestones: **TrueType (`glyf`) + core OpenType `GSUB`/`GPOS`** in `P0`, **OpenType `CFF`/`CFF2` cubic outlines & Color Fonts (`COLRv0`/`COLRv1`, `CBDT`/`CBLC`, `sbix`) for native color emoji** in `P1`, and **Variable Fonts (`fvar`/`gvar`/`HVAR`)** in `P2`.
- **Pluggable Image Codec SPI (`oruto-image`: `ImageDecoder` / `ImageEncoder` / `ImageCodecRegistry`)**: A synchronous, stateless-plugin image layer over read-only `MemorySegment` inputs and `AutoCloseable` `PixelBuffer`s (explicit `PixelFormat`, `AlphaMode` `OPAQUE`/`PREMULTIPLIED`/`STRAIGHT`, row `strideBytes`, `ImageOrientation`, `ImageColorInfo` CICP/ICC, and poolable `PixelBufferAllocator`):
  - **Probing, Safety Guardrails, & Sessions**: Supports magic-byte probing, header-only `ImageHeader` inspection (explicitly distinguishing `ContainerKind`: `SINGLE`, `ANIMATED`, and `MULTI_IMAGE` such as `.ico`/`.icns` multi-resolution entries), `DecodeOptions` with target-size sub-sampling hints, optional `sourceRegion` tile decoding, pixel-bomb `maxDimension`/`maxPixelBytes` caps, and `CancellationToken` cooperative abort. `ImageDecodeSession` encapsulates animated frame disposal/blending (yielding composited `ImageFrame`s ready for upload), while `ImageEncoder` provides symmetric encoding for golden snapshots, clipboard, and Remote UI.
  - **Optional Incremental / Progressive Decoding**: Codecs may advertise `INCREMENTAL_DECODE` / `PROGRESSIVE_PASSES` via `IncrementalDecodeSession` (fed growing byte prefixes and reporting `NEED_MORE_DATA`, `HEADER_READY`, `PARTIAL_FRAME_READY` scanlines/rough passes, or `FRAME_COMPLETE`); simple codecs omit it and fall back cleanly to buffered decoding.
  - **Zero-Copy Container Auxiliary Items (Motion Photos, Gain Maps, Thumbnails)**: Containers expose embedded sub-streams via `AuxiliaryItemDescriptor` + zero-copy `MemorySegment` slices—unifying `MOTION_VIDEO` (Motion Photo embedded MP4/QuickTime streams + `presentationTimestampNanos` handed off to external video pipelines without bundling video codecs), `HDR_GAIN_MAP` (ISO 21496-1), `EMBEDDED_THUMBNAIL` (EXIF/HEIF), `DEPTH_MAP` / `ALPHA_MATTE`, and raw EXIF/XMP metadata blocks.
  - **Minimal Built-Ins & Scope Discipline**: `oruto-image` ships only minimal, zero-dependency built-in codecs (**`PNG`**, **`QOI`**, and optional baseline **`JPEG`**), while heavier or specialized formats—such as **`WebP` provided externally via `jwebp`**, `GIF`, `ICO`/`ICNS`, or full `ICC v4` / `HDR Gain Map` pipelines—plug in via explicit registration or `ServiceLoader`. Async scheduling, LRU caches, GPU atlas upload, and vector `SVG` (`DisplayList` emission) remain outside `oruto-image`.
- **Shared `TextLayoutResult` & Code/Long-Line Fast Paths**: Because `ffi` ligatures, multi-codepoint emoji, and Bidi split carets cannot be reconstructed from `glyphId[]` alone, paragraph shaping produces an immutable, versioned **`TextLayoutResult`** (clusters, caret stops, baselines, inline embeds, visual run order) driving rendering, `hitTest`, selection boxes, IME anchors, and screen-reader bounds. Paragraphs resolve UAX #9 levels, shape with font fallback (including OpenType `tnum` tabular figures for jitter-free live metrics), break lines (re-shaping split ligatures/joins at line edges), and reorder visually per line. Pure-ASCII monospace runs take a direct **monospace grid fast-path** (falling back seamlessly on lines with ligatures, CJK, or Bidi), while pathological multi-megabyte single lines (e.g., minified JSON/JS) use **bounded horizontal chunking** so layout never stalls.
- **Exact Script & OpenType Rules**:
  - **UAX #50 Vertical Orientation**: Both `Tu` and `Tr` (e.g., `U+30FC` `ー`) check the font's `GSUB` `vert` alternate **first**, falling back to upright (`0°`) or engine `90°` CW rotation only when absent. Engine-rotated runs never enable `vrt2`, preventing double `180°` rotation.
  - **Hebrew vs. Cursive Scripts**: Hebrew uses UAX #9 Bidi + `GPOS` (`mark`/`mkmk`) positioning without Arabic cursive joining. Arabic and **Traditional Mongolian (`U+1800..U+18AF`)** use dedicated cursive joining state machines—supporting `FVS1`–`FVS4` (`U+180B..180D, 180F`), **Unicode 16+ `MVS` (`U+180E`)** separated case suffixes, and legacy `NNBSP` (`U+202F`) compatibility.
  - **DPI-Adaptive Rasterization, Stem Darkening, & Terminal/Karaoke Typography**: Low-DPI screens (`< 1.5x`) apply vertical auto-hinting; HiDPI screens (`>= 2.0x`) use unhinted `1/4`-pixel subpixel positioning. Text blends in linear/perceptual space with **dark-theme stem darkening** so light-on-dark monospace fonts stay crisp over translucent Acrylic/Mica terminals (restricting dual-source LCD subpixel AA strictly to known opaque backgrounds). Terminal cell grids intercept Box-Drawing/Block (`U+2500..U+259F`), Braille (`U+2800..U+28FF`), and Powerline ranges for **procedural cell-snapped geometry** (zero 1px cell gaps, colored undercurls, and VSync-coalesced background PTY ingestion), while dual-pass sub-pixel `withClip` sweeps over a shared `TextLayoutResult` drive jitter-free karaoke lyrics.

### 7.2 Rich Text, Cross-Node Selection, Atomic IME, Autofill, and Data Transfer
- **Piece Table / Rope Editor & Cross-Widget `SelectionRegion`**:
  - Multi-line and code/rich-text editors use an immutable-snapshot Piece Table / Rope (propagating cross-chunk UAX #29 state such as Regional Indicator flag pairs), supporting multi-cursor / block selection, code-folding projections, background virtual-thread syntax highlighting, **inline atomic widget/image embeds**, paragraph virtualization, and **IME-isolated Undo/Redo** (recording finalized `CommitText` rather than intermediate `Preedit` steps).
  - Read-only and mixed content (chat transcripts, documentation panes, AI responses) wrap subtrees in a composable **`SelectionRegion`** coordinator, enabling continuous mouse drag-selection, `Shift+Arrow` / `Ctrl+A` expansion, and clean plain/rich copy extraction across multiple `Text`, bubble, and code-block widgets.
- **Versioned Atomic `TextInputSession`**:
  - Edit transactions carry `(sessionId, baseEditRevision, opSequence, replaceRange, preeditClauses, newSelection)` to atomically apply, deduplicate retries, or reject/resync stale edits across rapid focus changes and remote links.
  - While composition is active (`hasPreedit`), `Enter`/`Space`/`Escape` control candidate selection without submitting enclosing forms. Multi-clause preedits report exact **target-clause bounds** (shifting underlines to column edges in `VERTICAL_LR` Mongolian / `VERTICAL_RL` CJK).
  - **Exact Platform Offset Units**: Translated explicitly per API—**IBus** `SurroundingText` uses Unicode codepoints, **Wayland `text-input-v3`** uses UTF-8 bytes, **Android `InputConnection`** provides both UTF-16 and codepoint methods, and **Windows `TSF` / macOS `NSTextInputClient` / Wasm `EditContext`** use UTF-16 code units.
- **Autofill, Passkeys, & Delayed `DataTransfer`**:
  - `AutofillRole` (`USERNAME`, `CURRENT_PASSWORD`, `ONE_TIME_CODE`) bridges Android `AutofillManager`, Wasm `autocomplete` + WebAuthn, macOS `AuthenticationServices` + Keychain, Win32 FFM `WebAuthn.dll` + Vault, and Linux D-Bus `org.freedesktop.secrets`, while `PASSWORD` mode suspends IME personalization hints.
  - Clipboard and Drag-and-Drop share a multi-MIME **`DataTransfer`** (`text/plain`, sanitized `text/html`, `text/uri-list`, `image/png`, intra-process Java objects) backed by immutable copy-time snapshots, lazy `DataProvider` promises, async `CompletableFuture` reads, Linux/BSD middle-click **`PRIMARY` selection**, custom translucent drag previews, edge auto-scroll, `500 ms` spring-loaded targets, and chunked remote file drops.

---

## 8. 2D Graphics Engine, Scene Graph, Animations, and Color / HDR

### 8.1 Scene / `DisplayList` / Remote Separation and Resource Lifecycle
The lower graphics stack (`base` geometry/brushes + `font`/`text`/`image` + `scene` + `render-cpu` / `render-gpu` / `print`) is **completely decoupled from `Widget` and windowing concepts** (usable headlessly to replace `Graphics2D` / `BufferedImage`), and cleanly separates leaf drawing commands, retained spatial composition, and network encoding:

```text
Widget Tree (oruto-core: Layout, Hit-Test Snapshot, Focus, Semantics)
    │
    ▼
Retained Scene (oruto-scene: Transform / Clip / Layer / PictureCache / Scroll, Resource Refs)
    └──► DisplayList Fragments (Immutable, O(1)-reusable leaf 2D command tapes)
              ├──► CPU Renderer / GPU Renderer / PDF Backend (Zero-serialization in-memory access)
              └──► Remote Encoder (oruto-remote-codec: Wire serialization, capability & asset sync)
```

- **Geometry, Brushes, & Stateless `Canvas` (`kurbo` / `peniko` style)**: Immutable geometry (`Rect`, `RoundedRect`, `Circle`, `Affine`, Bézier `Path`), a pure-Java **Analytical Stroke Expander** (`LineCap`, `LineJoin`, `Dash`, variable-width pen strokes—identical across CPU, GPU, and PDF), and lexical `withClip` / `withTransform` / `withLayer` scopes recording into primitive-array `DisplayList` tapes (`int[] commands`, `float[] coords`).
- **Decoupled Frame Execution vs. Multi-Hold Resource Liveness (`OWNED` / `BORROWED`)**: Because staged frames can be coalesced without ever presenting, textures can be shared across multiple windows/sessions, GPU devices can be lost, and external GPU devices can be injected, **frame states** (`APPLIED → SUPERSEDED` | `SUBMITTED(deviceGen, queueFence) → PRESENTED` | `ABORTED`) are tracked separately from **resource reclamation**. A resource becomes **`RECLAIMABLE`** only when **(1) logical scene & cache pin-counts reach `0`**, **(2) all consumer leases across local window queues, active scanout/underlays, and connected `Remote Encoder` sessions reach `0`** (via advance, coalescing skip, or disconnect revocation), and **(3) every `(deviceGeneration, queue)` that recorded the resource has either signaled `completedFence >= lastUsedFence` or invalidated `deviceGeneration` upon device loss / `HIBERNATED` teardown**. Framework-**`OWNED`** resources then free their allocation, while **`BORROWED`** resources (injected devices / `ExternalSurface` frames) signal their release callback / `releaseSemaphore` without destroying foreign handles.

```java
DisplayList card = DisplayList.record(canvas -> {
    RoundedRect box = RoundedRect.of(0, 0, 240, 120, 12);
    canvas.drawShadow(box, Shadow.outer(0, 6, 16, Color.srgb(0, 0, 0, 0.18f)));
    canvas.fillRoundedRect(box, Gradient.linearOklab(0, 0, 240, 120, c1, c2));
    canvas.withClip(box, c -> {
        c.strokePath(wavePath, Stroke.width(2f).capRound(), Brush.solid(Color.WHITE));
        c.drawGlyphRuns(titleLayout.glyphRuns(), 16, 20, Brush.solid(Color.WHITE));
    });
});
```

### 8.2 Two-Track Graphics Pipeline (GPUI + Vello Sparse Strips + Pure-Java `oruto-shader`)
Rather than forcing every UI box through vector path winding (too slow) or relying on full GPU compute shaders / desktop `4x MSAA` framebuffers (high VRAM and hardware lock-in), Oruto combines three proven ideas:

```text
                      [ Flat DisplayList / Scene Primitives ]
                                         │
            ┌────────────────────────────┴────────────────────────────┐
            ▼ (~95% Structured UI Elements)                           ▼ (~5% Arbitrary Vector Paths)
  [ Analytical UI & Mesh Fast-Path (GPUI style) ]          [ Shared Sparse Strips (Vello style) ]
  BoxPrimitive (RRect + borders + analytical erf shadow),  Pure-Java stroke expansion & flattening ->
  GlyphRun (2D offsets + 0°/90°), Image, SpriteBatch,      4×4 micro-tile binning into compact Sparse
  2D TriangleMesh (Live2D/fluid), ExternalSurface          Strips with 256-level analytical area AA
            │                                                         │
            ├─────────────────────┐             ┌─────────────────────┘
            ▼                     ▼             ▼
   [ render-cpu (vello_cpu) ]     [ render-gpu (vello_hybrid + oruto-shader) ]
   • 32×32 L1-cache linear tiles  • Pure-Java structured Shader IR -> offline `.orutoshader` bundles
   • Front-to-back opaque culling   (SPIR-V binary / HLSL SM 5.0 / MSL / WGSL / ESSL + reflection):
   • SOA primitive arrays (0 GC)    zero external C++ shader compilers & Impeller-class PSO caching
   • Scalar baseline + Vector API • 1x framebuffer (zero 4x MSAA ~100 MiB 4K VRAM tax) on standard
                                    Vertex/Fragment pipelines (D3D11, Metal, Vulkan, GLES3, WebGL2/WebGPU)
```

- **Pure-Java Shader IR (`oruto-shader`), Impeller-Style Offline Bundles, & `GpuHal` Baseline**:
  - **Single-Source Pure-Java Shader IR (`oruto-shader`, `naga` + Impeller Spirit)**: Built-in GPU pipelines (analytical SDF boxes/shadows, glyphs, images/sprites, deformable 2D meshes/masks, Vello Sparse Strips + gradients, Kawase blur / optical glass, and YUV/HDR tone mapping) are authored once in a compact, strongly-typed, structured pure-Java 25 **Shader IR** (`Linker`-free, zero reflection, zero external `slangc`/`glslang`/`SPIRV-Cross`/`shaderc`/`dxc` binaries). The IR stays strictly scoped to the 2D UI and post-processing subset (`float`/`int`/`uint`/`bool`/`vec2..4`/`mat2..4`, `Texture2D`/`Sampler`, `UniformBlock`, structured `if`/`for`, `discard`, and standard math/sampling ops), enforces structured control-flow emission (`OpSelectionMerge`/`OpLoopMerge`), static type/binding/std140 validation, and deterministic static reflection metadata (uniform offsets, binding layouts, vertex attributes) packed alongside compiled backend payloads into compact Impeller-style **`.orutoshader`** offline bundles. Correctness is verified against multi-vendor hardware GPUs and optional CI `spirv-val` oracle checks (without requiring `spirv-val` for builds). In `P2`/`P3`, an optional pure-Java recursive-descent text frontend (WGSL/AGSL-style subset) and Gradle plugin can sit directly atop the same IR to compile user-authored `CustomShaderEffect`s offline with zero platform-specific compiler downloads.
  - **Open Target Emission, Proprietary Binary Boundary, & Pipeline Caching**: `oruto-shader` directly emits open, well-specified formats—**binary SPIR-V 1.1/1.3** (Vulkan), **HLSL SM 5.0** (D3D11), **MSL** (Metal), and **WGSL / ESSL 3.0** (WebGPU / GLES3)—explicitly avoiding proprietary binary encoders (DXBC and Apple Metal AIR/LLVM bitcode). Modern Windows defaults to **D3D11 (`D3D11.1/11.4 + DXGI Flip Model`)** for its low VRAM footprint, Flip Model / DirectComposition / HDR / `WARP` support, and system-provided `d3dcompiler_47.dll` (with optional Windows CI `.dxbc` precompilation and disk caching), while `D3D12` and legacy `D3D9` remain strictly optional `GpuHal` SPI backends. Likewise, macOS compiles emitted MSL via the OS Metal framework (or optional macOS CI `.metallib`) backed by `MTLBinaryArchive`, and Vulkan loads emitted SPIR-V binaries directly with disk-persisted **`VkPipelineCache`** and bounded upfront PSO warm-up to eliminate first-frame shader compilation jank.
  - **`GpuHal` Common Denominator & SOA Zero-Allocation Discipline**: `GpuHal` normalizes coordinate-origin conventions across D3D11/Metal/Vulkan/GLES3, degrades dual-source LCD blending cleanly on backends without `EXT_blend_func_extended`, and pairs with pure-Java **struct-of-arrays (SOA) primitive-array** storage (`int[]`, `float[]`, `byte[]`) across Sparse Strips flattening, 4×4 tile binning, sorting, and GPU batching so Java 25 achieves steady-state `0 B/frame` allocations without waiting on Valhalla value types.
- **Conservative Damage, `PictureCache` Layers, Deformable Meshes, & Custom Post-Effects**: Dirty regions union `oldBounds ∪ newBounds` plus stroke/shadow outsets, propagate upward across intersecting backdrop-blur kernels, and track **per-backbuffer swapchain history** (falling back to full redraw if buffer age is unknown). Offscreen `LayerNode`s allocate tight visible-intersection textures rather than full-window FBOs, while explicit **`PictureCache` raster/tile layers** keep stationary backdrops (NLE multi-track audio peak/RMS waveforms, filmstrips, dense node graphs) cached while `120Hz` playheads or dragged wires composite above them at near-zero cost. Indexed 2D **`TriangleMeshPrimitive`s** (with Additive/Multiply blends and dynamic alpha/luminance mask layers) power Live2D/Spine/Rive-class 2D avatar deformation and album-art fluid mesh backdrops directly on standard Vertex/Fragment & CPU pipelines; uniform time-series polylines take a direct ring-buffer strip fast-path; continuous 2D canvas zooming adapts curve-flattening tolerance dynamically; and `GpuHal` exposes an optional precompiled **`CustomShaderEffect` slot** (e.g., terminal CRT post-processing, skipped cleanly on `render-cpu`).
- **Zero-Copy GPU Interop, `ExternalSurface` Import, Virtual Outputs & Shared Texture Export (`Spout2` / `Syphon` / `DMA-BUF`), & Video Underlays**: Pro DCC/NLE apps can **inject an existing GPU `Device` / `Queue` into `GpuHal`** (or query underlying `VkDevice` / `MTLDevice` / `ID3D11Device` opaque capability descriptors and device UUIDs via `queryCapability(...)`) for same-device zero-copy compute rendering, or synchronize across APIs purely on the GPU via OS shared handles and timeline semaphores (DXGI NT Handle + Fence, `IOSurface` + `MTLSharedEvent`, `DMA-BUF` + Timeline Semaphore) without stalling the CPU. `ExternalSurface` supports both **zero-heap-copy CPU dirty-rect frame submission** (`MemorySegment`, including direct `MemorySegment.ofBuffer(ByteBuffer)` from OSR engines such as JCEF, plus optional `PET_POPUP` overlay rects) and symmetric **`SharedTextureImportCapability`** GPU imports (DXGI shared handles, `IOSurface`, `DMA-BUF`, planar **`NV12` (8-bit) / `P010` (10-bit HDR) YUV** with CICP matrix & range conversion) or punches **OS Hardware Compositor Underlays / Subsurfaces** (DirectComposition, `CAMetalLayer` / `AVSampleBufferDisplayLayer`, Wayland `zwp_linux_dmabuf_v1`, Android `SurfaceView`—dropping UI GPU load to `0%` when OSD controls fade). Conversely, headless **`VirtualOutputSurface`** targets and optional **`SharedTextureExportCapability`** plugins (`oruto-output-*`, zero cost when omitted) render clean premultiplied-alpha scenes without creating an OS window—powering zero-copy OBS/VJ overlays and external engine HUDs even while hidden or minimized, as well as deterministic offscreen video frame streams (`RGBA`/`NV12` to FFmpeg):
  - **Windows (`Spout2`, zero bundled `Spout.dll`)**: Pure-Java FFM implementation allocating `D3D11_RESOURCE_MISC_SHARED` textures (`IDXGIResource::GetSharedHandle`), publishing sender metadata through Spout2's open Win32 named shared-memory protocol (`SpoutSenderNames` + 280-byte `SharedTextureInfo` + mutex/frame-count signaling) and flushing `GpuRenderer.renderToTexture(...)` directly for `obs-spout2` / Resolume / TouchDesigner receivers.
  - **macOS (`Syphon` / `IOSurface`) & Linux/BSD (`DMA-BUF` / PipeWire)**: Export `IOSurface`-backed Metal textures (Syphon server registration) or Vulkan `VK_KHR_external_memory_fd` `DMA-BUF` handles over the same `SharedTextureExportCapability` SPI.

### 8.3 JavaFX-Grade Controllable Animations
Pairs 1-line `.transition(Spring.SNAPPY)` styling with explicit, unboxed **`AnimationController`**, **`Timeline` (`KeyFrame`s + cue callbacks)**, **`Tween`**, **velocity-preserving interruptible `SpringAnimation`**, **`Sequence` / `Parallel` / `Stagger`**, and single-layout **FLIP** transitions—supporting `play()`, `pause()`, `seek(fraction)` gesture scrubbing, `setRate(-1f)` reverse playback, automatic `EffectScope` disposal, and compositor promotion strictly for hit-test-invariant tracks (`opacity`, color, shader uniforms) in `P0`–`P1`.

### 8.4 Color / HDR, Native Materials, and Display Media
- **CPU Fallback, Cancellable Image Pipeline, & LRU Atlas Sharing**:
  - `render-cpu` serves both as the ultra-low-footprint primary renderer for lightweight utilities/servers and as an automatic fallback upon GPU device loss (keeping critical tools like system monitors operable during GPU driver resets); `render-gpu` shares paged Glyph, Image, and cached Path-Mask Atlases across compatible windows on the same `Device`.
  - Async image and thumbnail requests bind to `(EffectScope, targetSizePx)`—**cancelling queued decodes immediately** when virtualized cells recycle (`mountGeneration` change), **sub-sampling directly during decode** (e.g., DCT downscale rather than decoding `48 MP` photos for `96×96` file-manager thumbnails), and enforcing strict memory-budgeted **LRU eviction** across RAM caches and GPU Image Atlases.
- **Type-Safe Color, HDR Surfaces, & Reference Bypass Mode**:
  - Public `Color` APIs preserve type-safe channels and `ColorSpace` descriptors (`sRGB`, `Display P3`, `Rec.2020`, `Extended Linear sRGB / scRGB`, `Rec.2100 PQ` / `HLG`, perceptual **`OKLab` / `OKLCH`**, plus pure-Java CICP, ICC v2/v4, and **ISO 21496-1 HDR Gain Maps**), keeping 64-bit `float16` packing purely internal.
  - Because `RGB10A2` provides only 2-bit (4-level) alpha, it is used strictly for **opaque** wide-gamut surfaces; translucent windows and OS backdrop windows use `RGBA8` or `RGBA16_FLOAT`. HDR promotion uses hysteresis timers (preventing per-frame swapchain recreation), anchors linear `1.0` to the OS SDR reference white level (`~203 nits`), and applies live perceptual tone mapping across monitors.
  - For color-grading viewers, video scopes, and full-screen Clean Feed monitors, specific `ExternalSurface`s or reference windows can set **`ColorManagementPolicy.EXACT_BYPASS`**—disabling all framework tone mapping, gamut compression, and curve tweaks so ACES / OpenColorIO (OCIO) 3D-LUT shaders output bit-exact display-referred code values alongside properly white-balanced UI chrome.
- **Native OS Backdrops & In-Window Optical Glass**:
  - Behind-window backdrops bind **macOS 26+ `NSGlassEffectView` / `NSGlassEffectContainerView` (Liquid Glass)** (falling back to `NSVisualEffectView` Vibrancy), **Windows 11 DWM `Mica` / `Mica Alt` / `Acrylic`**, and **Wayland `ext-background-effect-v1`**; in-window floating bars can also use `render-gpu`'s cross-platform optical refraction glass shader.
- **E-Ink & Projectors (`DisplayMedium`)**: `E_PAPER` disables animations/blinking/subpixel AA, switches `ScrollNode` to **page-stepped scrolling**, applies monochrome solid-border themes with optional **Atkinson dithering**, and emits fast-ink (`A2`/`DU`) vs. full (`GC16`) waveform hints. `PROJECTION_HIGH_AMBIENT` boosts dark contrast, thickens thin font weights, and applies `overscan` insets.

---

## 9. Multi-Modal Input, Windowing, and Native Shell Integration

### 9.1 Unified Multi-Modal Input
- **Pointers, Stylus Erasers, Trackpads, & Haptics**: Unifies `MOUSE`, `TOUCH`, `PEN` (**`StylusTool.TIP` vs. `ERASER`**, barrel buttons, twist, proximity hover, and overridable pen-priority palm rejection), 6DoF spatial rays, and privacy-preserving transient gaze-pinch into `PointerEvent` with coalesced historical samples and zero sticky `:hover` on touch. Separates `stopPropagation()` from `preventDefault()` over a borrow-only `RoutedEventContext` cursor (`event.snapshot()` for async retention). Multi-touch Gesture Arena dispatches **`PointerCancel`** on scroll takeover while granting non-scrolling targets (such as soft-keyboard keys with multi-thumb rollover and **`HapticFeedback`** ticks) immediate `0 ms` press response; trackpads separate **`DIRECT`** contact from **`MOMENTUM`** inertia; small controls support `44×44 dp` touch hit-test slop bounded by clips/modals; games/3D views get **`PointerLock` raw mouse deltas** and layout-independent **`PhysicalKey` scancodes**.
- **Rotary, Multi-Axis Controllers, & Chorded Keymaps**: `RotaryEvent` handles dials and digital crowns; generalized `ControllerDevice` streams cover gamepads, 5-way switches, TV remotes, steering wheels, flight sticks, and **6DoF 3D SpaceMice**, driving both `FocusScope` 2D navigation and multi-channel **dual-motor + trigger rumble**. Keyboard routing supports **multi-stroke key chords** (e.g., `Ctrl+K, Ctrl+C`), modal key states, and declarative focus/context `when` predicates arbitrated cleanly after active IME preedit.

### 9.2 Default Desktop FFM Backends and Native Callback Safety
- **Why the Default Linux/BSD Backend Uses FFM `libwayland-client` & `libxcb`**: Wayland delivers `SCM_RIGHTS` file descriptors mid-stream (required immediately for `wl_keyboard.keymap` and clipboard pipes, which `java.nio.channels.SocketChannel` cannot read), and Vulkan WSI (`vkCreateWaylandSurfaceKHR` / `vkCreateXcbSurfaceKHR`) requires real C `wl_display*` / `xcb_connection_t*` pointers. Official zero-bundle desktop modules therefore bind **host-provided `libwayland-client.so` and `libxcb.so` via FFM** alongside XML-generated Java bindings—while allowing pure-socket X11/Wayland `wl_shm`, embedded `DRM/KMS`, or `SDL3`/JNI `PlatformHost` implementations to replace them cleanly via SPI.
- **Native Upcall & Re-Entrancy Safety (FFM / `@CEntryPoint` / JNI)**: Every native-to-Java callback boundary (FFM `upcallStub`, GraalVM `@CEntryPoint`, or JNI upcall) wraps an outer `Throwable` catch barrier (preventing uncaught exceptions from terminating the process) and drains in-flight OS callbacks/ref-counts before releasing native resources or closing FFM `Arena`s. Synchronous OS re-entrancy (Win32 `DoDragDrop`, TSF Document Locks, AppKit main-thread calls) reads immutable committed snapshots and queues writes without re-entering active layout passes. Built-in GraalVM `Feature` hooks register FFM/AOT descriptors automatically for active backend modules at build time.

### 9.3 Desktop Windowing, Merged Titlebars, Safe Geometry, and System Menus
- **Anchor-Relative & External-Caret Surfaces, `NEVER_ACTIVATE` Overlays, & Wake Locks**:
  - In-app popups position via parent-relative anchor rects and flip rules (`xdg_positioner`, OpenXR/WebXR panels), whereas **system-wide HUDs and out-of-process IME UIs** (macOS `InputMethodKit`, Linux Fcitx5/IBus frontends, or a single `native-image` + `render-cpu` daemon paired with a tiny IPC Win32 TSF stub) also support **external screen-caret anchoring** clamped to the target monitor's HiDPI work area and compositor-anchored Wayland **`zwp_input_method_popup_surface_v2` / `zwlr_layer_shell_v1` (`exclusive_zone`)** surfaces.
  - **`FocusPolicy.NEVER_ACTIVATE` & Atomic Resize**: Candidate bars, translation popups, and virtual keyboards accept clicks/touches **without stealing focus from target apps or swiping away fullscreen Spaces** (Win32 `WS_EX_NOACTIVATE` + `WM_MOUSEACTIVATE → MA_NOACTIVATE`, macOS `NSPanel` `NonActivatingPanel` + `CanJoinAllSpaces | FullScreenAuxiliary`, X11 `override_redirect`, Wayland `keyboard_interactivity = none`), committing **(position + size + pixel buffer) atomically** (`UpdateLayeredWindow` / synced surface transactions) for flicker-free per-keystroke resizing. On `platform-android`, roots mount inside any `ViewGroup` or **`InputMethodService`** (without requiring an `Activity`) and report dynamic `touchableRegion` insets.
  - Windows share GPU atlases and `mmap` fonts, support `Always-on-Top` / PiP utility levels, **per-pixel transparent frameless overlays with dynamic mouse click-through / `inputRegion` passthrough** (Win32 `WS_EX_LAYERED | WS_EX_TRANSPARENT`, macOS `ignoresMouseEvents`, Wayland `wl_surface.set_input_region`, X11 `XFixes`—powering desktop lyrics and VTube overlays), **Screen Wake Lock / Idle Sleep Inhibition** and **cursor auto-hide**, `CompletableFuture` non-blocking modality, and intra-process tab tear-off.
- **Merged Custom Titlebars (`TitlebarMode.MERGED`)**: Headers consume `WindowInsets.captionControls` and mark `DRAG_AREA` / `MAXIMIZE_BUTTON` roles—preserving Win11 `WS_OVERLAPPEDWINDOW` rounded shadows and returning **`HTMAXBUTTON` on `WM_NCHITTEST` to trigger native Win11 Snap Layouts**, centering real macOS Traffic Lights via `NSWindowStyleMaskFullSizeContentView`, and delegating Wayland `xdg_toplevel.move` / `show_window_menu` and X11 `_NET_WM_MOVERESIZE`.
- **`ViewportSafeGeometry`, Foldables, & Multi-Monitor HiDPI**: Exposes `safePadding`, exact `cutoutRects` (usable flanking space), `waterfallInsets`, `screenCornerRadii`, `systemGestureExclusionRects`, and foldable `DisplaySegments` (`hingeBounds`, `HALF_OPENED` postures). Supports true fractional HiDPI (Wayland `wp-fractional-scale-v1`, Win32 `PER_MONITOR_AWARE_V2` suggested rects without cross-screen ping-pong) and hot-unplug off-screen window recovery.
- **Taskbar, Modern Tray, Media Sessions, Global Menus, & Portals**: Bridges taskbar progress/badges/attention (`ITaskbarList3`, `NSDockTile`, D-Bus `LauncherEntry`, Wayland `xdg-activation-v1`), modern trays (`Shell_NotifyIconW`, variable-width dynamic-canvas macOS `NSStatusItem` for inline menu-bar lyrics/meters, D-Bus `StatusNotifierItem`), cross-platform **`MediaSessionHost`** (Windows **`SystemMediaTransportControls` / SMTC**, macOS **`MPNowPlayingInfoCenter` + `MPRemoteCommandCenter`**, Linux/BSD **`MPRIS2`**, Android `MediaSession`, Wasm `navigator.mediaSession`), **macOS global `NSMenu`** (per-window switching, windowless Dock residency, semantic `MenuRole`s `ABOUT`/`SETTINGS`/`SERVICES`/`HELP_SEARCH`, single-fire `performKeyEquivalent:` arbitration), contextual `Command` projections (`NSTouchBar`, `RadialController`, `Ctrl+K` palette), and zero-permission **OS Portals** (D-Bus `XDG Desktop Portal` for Files, `GlobalShortcuts`, and `ScreenCast`; `IFileDialog`; `NSOpenPanel`; Android SAF). Desktop surfaces also expose a `Linker`-free **read-only Native Handle capability query** (`surface.queryCapability(...)` returning primitive `long` `HWND` / `NSWindow*` / Wayland / X11 descriptors) so specialized apps like file managers can invoke host OS shell extensions (`IShellItemImageFactory`, `IContextMenu`, QuickLook) without coupling portable core APIs to FFM `Linker` or native bindings.

### 9.4 Hybrid Composition (`NativeViewHost`), `ExternalSurface` OSR, and Embedded Browser (`oruto-webview` / `oruto-webview-jcef`)
- **Two Orthogonal Composition Pipelines Behind One Browser API**: Embedded web and native content share one `Linker`-free, `java.desktop`-free **`oruto-webview`** control contract (`WebViewWidget`, `WebViewController`, `ServiceLoader`-discovered `WebViewEngineProvider`), while cleanly separating two distinct underlying presentation pipelines:
  1. **`NativeViewHost` (OS Child View & Compositor Layering)**: Used by OS engines that do not expose high-rate off-screen texture exports (`WKWebView`, Edge WebView2, `WebKitGTK 6.0`, native maps, PDFKit, and Web `<iframe>`). Prefers OS compositor visual trees—sandwiching **DirectComposition** (`ICoreWebView2CompositionController`) on Windows, **`NSView` / `CALayer`** on macOS, **Android Hybrid Composition**, and Z-indexed DOM **`<canvas>` + `<iframe>`** on `platform-web`/Wasm between Oruto's background and overlay layers; when falling back to windowed child `HWND` / X11 / Wayland subsurfaces, overlapping menus, tooltips, and dialogs automatically promote to native `PopupSurface`s (with optional modal snapshot-freeze/occlusion hiding) so child views never punch through UI popups. Presentation commits push device-pixel axis-aligned bounds, rectangular clips, and DPI scale synchronously (eliminating split-pane resize lag). Clicking the child view hands off OS focus and native IME while preempting app-global shortcuts (`Ctrl+K`, `Ctrl+Tab`, `F12`) via native accelerator hooks (`AcceleratorKeyPressed`, `performKeyEquivalent:`), and grafts the child view's native accessibility root beneath `NativeViewHost`'s semantic node.
  2. **`ExternalSurface` OSR (Scene-Composited Off-Screen Rendering)**: Renders external frames directly as first-class `Scene` nodes (`ExternalSurfaceId`), eliminating airspace restrictions completely so rounded clips, `OpticalGlassSpec` overlays, opacity/transform animations, in-window modals, **Live Web Mirroring**, and **Spout2 / Virtual Outputs** all work seamlessly over embedded web or 3D/video content. Accepts either **dirty-rect CPU buffers** (`MemorySegment.ofBuffer(ByteBuffer)` -> `GpuTexture.uploadRegion` / `render-cpu`, zero Java heap copies) or zero-copy GPU shared textures via **`SharedTextureImportCapability`** (DXGI shared handles, `IOSurface`, `DMA-BUF` with `BORROWED` fence-gated leases), alongside an optional **`PET_POPUP` overlay buffer** for HTML `<select>` dropdowns and datepickers. The portable **`OsrWebViewBridge`** maps Oruto pointer/wheel/key/DPI/cursor events and implements **`TextInputClient`** so native OS IME candidate windows anchor directly at the webpage's reported composition caret.
- **Zero-Bundle System WebView (`oruto-webview`) & Optional JCEF / JBR Adapter (`oruto-webview-jcef`)**:
  - *Zero-Bundle OS Engines (Default)*: Pure-Java FFM bindings to pre-installed OS engines with **zero bundled Chromium binaries**: Windows **Edge WebView2** (FFM COM locating the system-installed `EmbeddedBrowserWebView.dll` runtime directly), macOS **`WKWebView`** (`WebKit.framework` Objective-C FFM), Linux/BSD **`WebKitGTK 6.0`** (`libwebkitgtk-6.0.so` FFM), Android **`android.webkit.WebView`**, and `platform-web`/WasmGC **`<iframe>`**.
  - *Optional JCEF / JetBrains Runtime (JBR) OSR Bridge (`oruto-webview-jcef`)*: For applications requiring consistent cross-platform Chromium rendering or full scene compositing **without Oruto distributing or maintaining its own CEF binaries**, an optional JVM-only **`oruto-webview-jcef`** bridge plugs into the exact same `WebViewEngineProvider` and `ExternalSurface` OSR SPI—automatically detecting and supporting **JetBrains Runtime (JBR)**'s built-in `jcef` module, standalone **`jcefmaven`** (`jcef.api` + `jcefmaven`), standalone `jcef.jar`, and classpath / fat-JAR deployments. Because JCEF distributions expose conflicting JPMS module names (`jcef` vs. `jcef.api` vs. unnamed) while exporting the same `org.cef` package—and because upstream `org.cef.*` APIs require `java.awt.*`—`oruto-webview-jcef` is **strictly isolated outside the `java.desktop`-free and zero-reflection core/native-image guardrail set**, using dynamic `Module.addReads(...)` + `Proxy` + cached `MethodHandle` bindings with **zero compile-time JCEF JAR dependencies** and zero `--add-reads` CLI flags (while allowing apps to inject an existing `CefClient` to respect CEF's single-`CefApp`-per-process rule). It drives JCEF strictly in **headless OSR mode** (custom `CefRenderHandler` feeding `MemorySegment.ofBuffer(ByteBuffer)` dirty rects and `PET_POPUP` overlays directly into `ExternalFrameSource`, plus optional JBR accelerated-paint GPU handle import via `SharedTextureImportCapability` when available, never embedding a Swing/AWT `Canvas` into Oruto's native window) and guards macOS probing/execution against heavyweight `LWCToolkit` / `NSApplication` initialization conflicts with Oruto's `-XstartOnFirstThread` AppKit loop. The same `ExternalSurface` + `WebViewEngineProvider` seam keeps future pure-FFM `libcef` C-API backends equally pluggable with zero core changes.
  - *In-Memory URI Schemes, JS RPC, & Remote Proxy*: Intercepts custom schemes (`oruto://...` via `WKURLSchemeHandler`, WebView2 `WebResourceRequested`, `webkit_web_context_register_uri_scheme`, `CefSchemeHandlerFactory`, `WebViewAssetLoader`) to serve JAR / `native-image` assets without opening `localhost` TCP ports; exposes reflection-free `evaluateJs` / `postMessage` channels; mounts `NativeViewHost` WebViews / `<iframe>`s locally on `platform-remote` viewers while streaming `ExternalSurface` OSR frames directly (and degrades cleanly to `OSC 8` clickable links in `oruto-tui`).

---

## 10. Unified Semantics, I18n, Print, Remote UI, DevTools, and Games

### 10.1 Unified Semantics: Accessibility, `oruto-test`, and AI Agents
Screen readers, headless UI tests, command palettes, and AI agents share one lazily activated duplex **Semantic & Action Bus (`SemanticTreePatch` + `SemanticActionRequest` + `CommandRegistry`)**:
- **Zero Cost When Unsubscribed & Cold-Start Ready**: Allocates zero tree structures until a consumer attaches; exposes a lightweight activation landmark on Web `<canvas>` and stable synchronous-snapshot roots on native bridges (**Win32 UIA FFM COM VTables**, **macOS `NSAccessibility`**, **Linux/BSD pure-Java D-Bus `AT-SPI2`**, **Android `AccessibilityNodeProvider`**, **Wasm ARIA Overlay**), including `IVirtualizedItemProvider`-style keyed lookup to realize off-screen virtual row `#50,000` and full **Braille** compatibility.
- **Coordinate-Free Deterministic Testing (`oruto-test`)**: Mounts views on `HeadlessTestPlatform` without OS windows, GPUs, or screen readers—locating controls by `Role` + `name` or locale-invariant `testTag`, invoking `SemanticAction`s directly, stepping virtual clocks (`advanceTime`) with zero `Thread.sleep`, and running pixel-exact `render-cpu` golden snapshot checks.
- **Per-Caller Security & Opt-In AI Agent / MCP Control**: Differentiates permissions across local AT, tests, read-only viewers, remote controllers, deep links, and opt-in AI/MCP agents—discovering unopened menu `Command`s with typed schemas, re-verifying target `mountGeneration` and modal blocking at execution time, redacting `PASSWORD`/`@Sensitive` data across semantics/logs/streams, and measuring WCAG contrast against actual composited colors.

### 10.2 Localization (`oruto-i18n`) and Vector Printing (`oruto-print`)
- **Localization**: Session/subtree `Signal<Locale>` triggers in-place hot-switching, derives default `WritingMode`, maps OpenType `locl` tags, and reorders CJK/regional font fallback chains; presentation-only `FSI..PDI` Bidi isolates keep raw copy/search strings clean. Optional `oruto-i18n` compiles **ICU MessageFormat 2.0 / Fluent** bundles at build time into strongly-typed Java accessors and pruned plural rules (avoiding `ResourceBundle` reflection and ~15–20 MB `native-image` CLDR bloat).
- **Vector Printing**: Upper layers (`core` / `widgets`) expose `PageableDocument` sources that lay out non-virtualized paginated slices (streaming all 10,000 rows of a table with repeating headers rather than only visible viewport rows) as per-page `Scene`s into `oruto-print`'s widget-free **`PdfSceneBackend`**—honoring OpenType **`OS/2.fsType`** embedding licenses and submitting vector PDFs to OS print dialogs and pure-Java HTTP/IPP CUPS spools.

### 10.3 Remote UI, Terminal UI (`oruto-tui`), DevTools, and Game Hosting
- **Browser-Presented JVM Backend & Remote UI (`platform-web` / `platform-remote`)**: Keeps application logic on a local or server-side **Java 25 JVM** (preserving full filesystem, virtual-thread, database, and FFM access with zero WasmGC constraints—ideal for localhost tools, headless Linux/Docker/SSH GUIs, and zero-install cross-device access) while presenting interactively inside any standard browser or thin native viewer over a reflection-free pure-Java HTTP/1.1 + RFC 6455 WebSocket transport (`ServerSocketChannel` supporting both TCP and Unix Domain Sockets; zero Netty/Jetty/Spring). Supports progressive presentation tiers:
  1. *Dirty-Tile Raster Mode (`platform-web`)*: Reuses `render-cpu` + `SceneDamage` + `oruto-image` (PNG/QOI) to push only changed dirty rectangles to a tiny zero-build browser `<canvas>` client (`createImageBitmap`), achieving immediate pixel-exact parity with zero font-file export concerns.
  2. *Remote WebGPU & Vector Thin Viewer Modes (`platform-web` WebGPU / `oruto-remote-codec` + `platform-remote`)*: Streams compact binary `GpuHal` command batches (reusing server-side `GpuRenderer`, resident browser VRAM glyph/image atlases, and `oruto-shader`-emitted **WGSL** shaders over WebGPU with automatic fallback to Tier 1 raster) or portable versioned `SceneDelta` patches (never leaking pointers or enum ordinals, with content-hashed assets and `OS/2.fsType`-cleared glyph data—routing live high-bitrate video/audio over dedicated encoded media side-channels rather than UI asset chunks) for 60–120 fps hardware-accelerated browser/thin-viewer rendering, bounded client-side predicted scroll, and `0 ms` local IME (`EditContext` / positioned `<textarea>`).
  Both modes support **shared-screen mirroring** and **independent multi-tenant per-tab sessions** (distinct viewport widths, DPI scales, and `Locale`s) plus lazy browser ARIA DOM overlays from `SemanticsBus`. Local JVM launches **bind strictly to `127.0.0.1` on an ephemeral port by default** (or an explicit Unix Domain Socket) and enforce one-time startup tokens + WebSocket `Origin` checks to block CSRF / DNS-rebinding attacks from untrusted tabs.
- **Hybrid Native Window + Live Web Observation & Control (Opt-In Mirroring)**: Because `UiRuntime` publishes immutable versioned `Scene`s decoupled from presentation, any native desktop window (`Win32`/`XDG`/`macOS` on `D3D11`/`Vulkan`/`Metal`) can attach an opt-in Web mirror bridge with **zero GPU framebuffer readback** and **zero overhead when no Web viewer is connected**. Active viewers consume the same immutable `Scene` (and owned `PopupSurface` scenes) asynchronously via a separate `SlowConsumerChannel` and dedicated `ResourceLifecycleTracker` `ConsumerId` lease—never stalling or backpressuring native frame pacing—while delivering WebGPU batches or background-encoded dirty tiles. The native window stays the geometric source of truth (browsers scale/letterbox and inverse-map pointer coordinates without resizing the host window unless explicitly allowed). Security and concurrency guardrails require explicit opt-in activation (zero listening sockets by default), separate **`OBSERVE_ONLY`** vs. **`INTERACTIVE`** capability tokens (`127.0.0.1` + `Origin` checks + visible in-window indicator + `PASSWORD` redaction), an isolated remote `pointerId` namespace marshaled onto the host event loop to avoid local/remote input collisions, and explicit placeholder rendering for opaque OS `NativeViewHost` child slots.
- **Terminal UI (`oruto-tui`, optional P3 extension)**: Rather than quantizing pixel `Scene` coordinates onto a character grid, `oruto-tui` reuses `core` signals, Flexbox/Grid layout, `FocusScope`, `CommandRegistry`, `oruto-i18n`, unified semantics (`oruto-test` / AI agents), and Lookless `Behavior`s—swapping in integer-cell **`TerminalSkins`**, pure-Java **UAX #11 + UAX #29** monospace cell-width measurement, and a double-buffered **ANSI/VT Cell-Diff Renderer** (24-bit TrueColor with 256/16-color fallback, SGR mouse, `OSC 52` SSH clipboard, Kitty keyboard protocol, and optional Kitty/Sixel inline bitmaps) backed by minimal POSIX `termios`/`ioctl` and Win32 Console VT FFM calls with zero `ncurses` libraries. Pixel-only features (arbitrary rotations, optical blurs, `VERTICAL_LR` cursive Mongolian) remain explicitly scoped to GUI surfaces.
- **Hot Reload & Inspector (`oruto-devtools`)**: Optional `0-byte`-in-production module intercepting **JBR DCEVM** (`-XX:+AllowEnhancedClassRedefinition`) class and lambda redefinitions to reset `EffectScope`s and remount live `Component`s in place while preserving compatible state, focus, and scroll offsets (plus NIO asset/i18n hot reload). Includes a reflection-free `F12` overlay (box/baseline/touch-slop picker, dirty-tile flashing, commit/allocation HUD, style-precedence & signal provenance inspector, and one-click `RTL` / `VERTICAL_LR` Mongolian / `0.1x` slow-mo / RTT simulator).
- **Game & 3D Viewport Hosting**: Supports FXGL-class 2D/hybrid engines upward (`SpriteBatchPrimitive`, zero-copy `ExternalSurfacePrimitive`, `FrameTicker`, `PointerLock`, `PhysicalKey`, `ControllerDevice` rumble) and embeds inward into external LWJGL/`vulkan4j` games via **`EmbeddedPlatformHost`**.

---

## 11. Delivery Roadmap, Performance Budgets, and Verification

### 11.1 Phased Delivery Priorities (`P0`–`P3`)
While architectural seams accommodate specialized domains from day one so core contracts never require breaking retrofits, **full feature delivery** is strictly staged to keep execution focused:

| Priority | Scope of Full Feature Delivery |
| :--- | :--- |
| **`P0` — Architecture Foundation** | Signals, build-once component lifecycle & dynamic props, merged-thread phase-guarded commits, layout & exact `RelayoutBoundary`, events, `Retained Scene` & `DisplayList`, `oruto-font` TrueType `glyf` + `oruto-text` `TextLayoutResult` contract, `oruto-image` SPI (core data model, incremental/auxiliary contract hooks, + minimal PNG/QOI), focus, unified semantics, lean `P0` SPIs (`queryCapability` isolation), `render-cpu` SDF + Sparse Strips rasterizer, and `oruto-test` headless harness |
| **`P1` — Usable Desktop Framework (Tier 1 JVM)** | Windows / Linux / macOS Java 25 JVM backends (including occlusion gating & click-through overlays), native IME sessions, native accessibility bridges, OpenType `CFF` + Color Fonts (emoji), stem-darkened & procedural-terminal typography, core lookless controls, virtualized lists/tables/trees, **pure-Java `oruto-shader` IR & offline bundle pipeline + `render-gpu` + `GpuHal` (`vk`/`d3d11`/`mtl`)**, and multi-monitor fractional HiDPI |
| **`P2` — Extended Capabilities & Tier-2 AOT** | Full **GraalVM `native-image` (Tier 2)** polish & BSD/ARM64 desktop support, zero-VRAM `HIBERNATED` background trim, `TriangleMeshPrimitive` & mask layers, Variable Fonts (`fvar`/`gvar`) & complex script deepening, external image codec ecosystem (e.g., `jwebp` for WebP, progressive/auxiliary/ICO extractors, SVG, ICC), optional pure-Java shader text frontend & Gradle offline bundler plugin, cross-platform `MediaSessionHost`, browser-presented JVM backend & Remote UI (`platform-web` / `platform-remote`), vector PDF printing (`oruto-print`), DCEVM DevTools (`oruto-devtools`), `NativeViewHost` + `ExternalSurface` OSR, system WebView (`oruto-webview`), and optional JBR/`jcefmaven` OSR bridge (`oruto-webview-jcef`) |
| **`P3` — Specialized, Pro, & Tier-3+ Targets** | Mobile / Android (`platform-android` via embedded HotSpot or ART, including non-`Activity` `ViewGroup`/`InputMethodService` hosting), Browser WasmGC (`platform-wasm`), `NEVER_ACTIVATE` / external-caret / Wayland `input-method-v2` IME host overlays, HDR & `EXACT_BYPASS` reference color, hardware video underlays (`NV12`/`P010`), external GPU compute interop, headless `VirtualOutputSurface`, `SharedTextureExportCapability` (zero-bundle FFM `Spout2` / `Syphon` / `DMA-BUF`) & raw video frame export, `CustomShaderEffect`, Terminal UI (`oruto-tui`), game/3D engine integration, E-Paper / Projection media, and spatial XR panels |

*Early Architecture Guardrail*: Even though Remote UI and full `native-image` packaging complete in **`P2`**, minimal feasibility checks run during **`P0`** (see Prototypes #3 and #4 below) to guarantee `P0` core modules remain 100% `Linker`-free (zero restricted native access), reflection-free, and delta-streamable—without letting Tier-3 ART or WasmGC constraints slow down `P0`–`P1` delivery.

### 11.2 Reproducible Engineering Budgets
All performance claims are verified as concrete budgets under pinned hardware, resolution, scale, font set, and warm/cold profiles:
- **Idle Quiescence & Zero-VRAM Hibernation**: Zero periodic framework wakeups and zero scene/present submissions when idle or occluded; **`0 B` framework VRAM** (full swapchain/atlas/`GpuHal` device teardown) plus OS heap-page uncommit when `HIBERNATED` in the background.
- **Steady-State Allocations**: Zero heap bytes allocated per frame in the raster/GPU render loop and zero event-cloning allocations along steady-state pointer/scroll paths after warmup.
- **Explicit Memory Accounting**: Tracked separately across Java heap, `mmap` font slices, bounded atlases/queues, and swapchain surfaces (e.g., accounting explicitly for `~31.6 MiB` per `3840×2160` 4-byte surface alongside the CPU rasterizer's `16 KiB` L1 working tile).

### 11.3 Four `P0` Verification Prototypes (Pre-Freeze Gate) & `P1` Readiness Gate
Before freezing `P0` public APIs, internal bit-packing layouts, or wire schemas, four focused prototypes validate the highest-risk core contracts across automated semantic, pixel-reference, and native-host tests:

1. **Headless Core & State Torture Prototype** (`TextInput` + Multi-Thumb `RangeSlider` + `KeyedEach` / Variable-Height `VirtualList`): Proves branch unsubscription, glitch-free diamond signals, same-key reactive item updates, intra-mount `LatestTaskSlot` async supersession, phase-violation & baseline-`RelayoutBoundary` invariants, zero listener leaks across recycle cycles, and two-thumb `PartId` focus/semantics using only public SPIs.
2. **Pure-Java 2D Rasterizer & Typography Benchmark Prototype**: Validates the architecture's biggest technical bet—proving GPUI analytical SDF boxes/shadows + Vello Sparse Strips over SOA primitive arrays achieve pixel-exact reference output, steady-state `0 B/frame` heap allocations, and target L1 `32×32` tile throughput on Java 25 C2 JIT (and comparing scalar vs. `jdk.incubator.vector` performance on both JVM and `native-image`), alongside TrueType `glyf` + `TextLayoutResult` caret/`hitTest` round-trips and `ImageCodecRegistry` SPI decoding.
3. **Slow-Consumer, Device-Loss, & Resource-Liveness Simulator**: Proves delta coalescing and full-snapshot fallback converge identically with bounded memory under `500 ms` stalls, predicted-scroll clicks never hit shifted items, multi-hold resource liveness (`OWNED` vs. `BORROWED`, coalesced skips, disconnect lease revocation, and `deviceGeneration` loss recovery) never leaks or double-frees, and action awaits resolve while an infinite spinner runs.
4. **Single-Platform Desktop Host & Tier-2 `native-image` Smoke Prototype *(parallel with #1)***: Proves the merged Platform/UI Thread + optional Render Thread lifecycle on one primary desktop OS (Win32 or Linux Wayland), native callback exception barriers, Fence-gated post-close resource reclamation, `125%` shared-edge snapping with zero 1px seams, minimal anchored popup + pointer/keyboard input, `Linker`-free (zero restricted native access) core SPI compilation checks, and zero-reflection **GraalVM 25 `native-image`** build/startup smoke tests.

**`P1` Desktop Readiness Gate** *(validates full desktop OS integration before `P1` sign-off)*: Proves across Windows, Linux, and macOS that active IME `Enter` candidate selection never submits enclosing forms, mixed Bidi / ligature / Color Emoji / `VERTICAL_LR` Traditional Mongolian caret `hitTest` round-trips stay exact, cross-monitor fractional DPI dragging keeps popups and IME candidates aligned without ping-pong, `oruto-shader`-emitted `render-gpu` backends (`vk`/`d3d11`/`mtl`) match `render-cpu` reference output within tolerances, and native screen readers (UIA / `NSAccessibility` / `AT-SPI2`) realize off-screen virtual row `#50,000`.
