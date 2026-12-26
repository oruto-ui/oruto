# Oruto Architecture

**Oruto** (`org.glavo.oruto`) is a pure-Java, cross-platform, low-footprint UI framework built on **Java 25** and **JPMS**.

---

## 1. Principles and Scope

### 1.1 Architectural Invariants

1. **Pure-Java Engine, Zero Bundled Native Binaries**: Font parsing, shaping and layout, core image codecs, 2D/3D software rasterization, layout, shader IR compilation, and reactive UI state are pure Java. Official native backends bind system libraries directly via Java 25 FFM and never bundle `.dll`, `.so`, or `.dylib` files.
2. **Strict Module Isolation (Enforced by `:oruto-arch-checks`)**:
   - **Core & SPI modules**: Depend only on `java.base` (zero `java.desktop`), avoid runtime reflection, and stay `Linker`-free. Safe `MemorySegment`, `Arena`, and `ValueLayout` operations are allowed; `Linker`, `SymbolLookup`, `FunctionDescriptor`, `AddressLayout`, and `MemorySegment.reinterpret` are forbidden.
   - **Native FFM backends**: May use FFM with canonical GraalVM `reachability-metadata.json`, while staying `java.desktop`-free and reflection-free.
   - **Optional JVM-only bridges** (such as planned `:oruto-webview-jcef`): Quarantined outside the core/AOT guardrail set so core and native FFM modules stay Tier-2 `native-image` clean.
3. **Zero Idle Cost & Deep Hibernation**: Zero periodic wakeups when idle or occluded; native listeners and timers detach when unsubscribed; `HIBERNATED` mode tears down swapchains, atlases, and GPU devices to **0 B** framework VRAM.
4. **Pluggable Backends**: Primary targets are Java 25 JVM and GraalVM `native-image` AOT. `PlatformHost`, `GpuHal`, `WebViewEngineProvider`, `SharedTextureOutputProvider`, `ControllerProvider`, and `ImageCodecRegistry` swap cleanly via explicit wiring or `ServiceLoader`.

### 1.2 Scope and Non-Goals

- **In Scope**: Reactive UI runtime, layout, typography, 2D/3D graphics, SVG, vector PDF, charts, lookless controls and themes, embedded WebViews, terminal UI, shared-texture output, build-time localization, DevTools, and headless testing.
- **Explicit Non-Goals**: Real-time audio DSP/plugins, camera/capture pipelines, video codec engines, and OS-restricted out-of-process widget archives (Apple WidgetKit / Android RemoteViews) belong in external libraries feeding Oruto through `Signal`s, `ExternalSurface` frames, or deep-link commands.

---

## 2. Module Topology and Platform Support

### 2.1 Layered Architecture

```text
┌─────────────────────────────────────────────────────────────────────────┐
│  App, Controls, Themes, Charts, 3D, WebView, TUI & Tooling              │
│  (app, widgets, theme-spectrum2, charts, 3d, webview, tui, devtools)    │
├─────────────────────────────────────────────────────────────────────────┤
│  Core UI Runtime (oruto-core: signals, layout, focus, input, animation) │
├─────────────────────────────────────────────────────────────────────────┤
│  Typography, Images, SVG & Localization (font, text, image, svg, i18n)  │
├═══════════════════[ Immutable Scene & Input Seam ]══════════════════════┤
│  Scene (oruto-scene) + Shader IR (oruto-shader) + PDF (oruto-print)     │
├───────────────────────────────────┬─────────────────────────────────────┤
│  CPU Rasterizer (oruto-render-cpu)│ GPU Batcher (oruto-render-gpu)      │
├───────────────────────────────────┴─────────────────────────────────────┤
│  Hosts & Backends: platform-{win32,macos,xdg,kms,web,wasm}              │
│    gpu-{d3d11,vulkan,metal,gl} | tui-native | output-spout | webview-*  │
├─────────────────────────────────────────────────────────────────────────┤
│  Foundation & Portable SPIs (oruto-base, oruto-spi)                     │
└─────────────────────────────────────────────────────────────────────────┘
```

### 2.2 Module Graph and Repository Layout

Published modules live under `modules/` and internal verification/benchmark projects under `internal/`, both using flat Gradle paths (for example, `:oruto-core` and `:oruto-arch-checks`). Examples live under `:examples:common`, `:examples:gallery`, and `:examples:chat`. Run `./gradlew :examples:gallery:runGallery`, `./gradlew :examples:chat:run`, or `./gradlew :oruto-tui:runTuiDemo`.

```text
Core & Linker-Free (28 modules and the gallery Wasm source set guarded by :oruto-arch-checks):
  base
  i18n             (standalone; build-time MF2/Fluent codegen + CLDR 48 plurals)
  spi              ──► base
  font             ──► base
  image            ──► base
  text             ──► base, font
  scene            ──► base, spi
  svg              ──► base, scene
  shader           ──► base
  print            ──► base, font, scene
  render-cpu       ──► scene
  render-gpu       ──► scene, spi
  core             ──► base, font, text, image, scene, render-cpu
  widgets          ──► core, svg
  theme-spectrum2  ──► widgets
  3d               ──► base, spi, scene, core            (JPMS: org.glavo.oruto.scene3d)
  charts           ──► base, scene, text, core, widgets, 3d
  devtools         ──► core, widgets
  webview          ──► core, spi
  test             ──► core, render-cpu, image
  app              ──► base, spi, font, text, image, scene, core, widgets, svg, render-cpu, render-gpu
  tui              ──► base, spi, font, text, scene, core, widgets
  gpu-web          ──► spi
  platform-web     ──► spi, image, shader, gpu-web
  platform-wasm    ──► spi, gpu-web (compile-only Web Image API)
  examples/common  ──► i18n, app
  examples/chat    ──► examples/common
  gallery (wasm)   ──► gallery classes, platform-wasm (compile-only Web Image API)
  examples/gallery ──► core, i18n, widgets, theme-spectrum2, charts, 3d, print,
                       devtools, webview, render-cpu, render-gpu, platform-web,
                       font, text, image, spi

Native FFM Backends (11 modules guarded by :oruto-arch-checks):
  platform-win32   ──► spi, win32-abi, font, image
  platform-macos   ──► spi
  platform-xdg     ──► spi, image
  platform-kms     ──► spi
  gpu-d3d11        ──► spi, shader
  gpu-vulkan       ──► spi, shader
  gpu-metal        ──► spi, shader
  gpu-gl           ──► spi, shader, win32-abi
  tui-native       ──► tui, win32-abi                    (JPMS: org.glavo.oruto.tui.nativeio)
  output-spout     ──► spi
  webview-system   ──► webview

Supporting & Internal Projects:
  win32-abi        (Windows x86 stdcall calling-convention helper)
  bom              (Gradle platform BOM aligning all published modules)
  internal/oruto-arch-checks, internal/oruto-benchmarks, internal/oruto-wasm-smoke

Planned Optional Modules:
  webview-jcef     ──► webview     (JVM-only JBR/jcefmaven OSR bridge; outside AOT/desktop-free set)
  remote-codec     ──► scene, spi  (portable SceneDelta wire codec)
```

- **Closed Seams**: `scene`, `render-*`, and `print` consume positioned `GlyphRun`s and `FontResourceId`s without depending on `oruto-text` or `oruto-core`. Optional host/surface extensions are exposed through type-safe `queryCapability(Class<C>)` lookups so base SPIs stay minimal.

### 2.3 Platform Support Tiers

| Target Environment | Runtime Baseline | Backend Mechanism | Tier |
| :--- | :--- | :--- | :--- |
| **Windows (`x64`), Linux (`x64`/`AArch64`), macOS (`AArch64`)** | Java 25 JVM | Native FFM (`PlatformHost` × `GpuHal`) | **Tier 1** |
| **Browser-Presented JVM (`platform-web`)** | Java 25 JVM | Pure-Java HTTP/WS (TCP/UDS; WebGPU / WebGL2 / Raster) | **Tier 1** |
| **Linux/FreeBSD Console (`platform-kms`) & Terminals (`tui`)** | Java 25 JVM | DRM/KMS (`libdrm`/GBM/EGL) and ANSI/VT cell-diff (`tui-native`) | **Tier 1** |
| **Standalone Native Binaries, BSD, Windows `ARM64`, macOS `x64`** | GraalVM 25 `native-image` / JVM | Zero-reflection FFM + `reachability-metadata.json` | **Tier 2** |
| **32-Bit & Older Desktop Windows / macOS Fallbacks** | Java 25 JVM (`stdcall` FFM on Win32 x86) | `oruto-win32-abi` + classic OS API probes + `render-cpu` / OpenGL 3.3 WGL | **Tier 2** |
| **Browser-local (`platform-wasm`)** | WasmGC and JavaScript | Single canvas, WebGPU with inline CPU fallback | **Tier 3** *(Experimental)* |
| **Mobile (`Android`), Embedded (`SDL3`)** | ART / Embedded JVM | Pluggable SPI adapters | **Tier 3** *(Planned)* |

---

## 3. Core UI Runtime, Layout, and Controls

- **Threading & Commit Pipeline**: A single serial UI writer runs on the OS platform thread to avoid cross-thread deadlocks on synchronous IME, accessibility, hit-testing, and `NativeViewHost` updates. Immutable `Scene` snapshots present inline or on an optional render thread (`RenderThreadingMode`), while heavy I/O and decoding use virtual threads. Each commit runs through a guarded 8-phase cycle (`Event/Async Batch` → `Reactive Propagation` → `Reconciliation` → `Style` → `Layout & Pixel Snap` → `Scene / Hit-Test / Semantics` → `Atomic Publish` → `Post-Commit Effects`) independently of `VSync`.
- **Frame Pacing & Lifecycle**: Supports `ON_DEMAND_VSYNC` *(default)*, `CAPPED`, `CONTINUOUS_VSYNC`, and `UNCAPPED`. Visual `FrameTicker`s pause when `OCCLUDED`; `HIBERNATED` releases swapchains, atlases, and GPU devices (**0 B** framework VRAM).
- **Reactivity & Styling**: `Component.build(cx)` executes once per mount and binds dynamic state via unboxed push-pull `Signal`s, `EffectScope`, `MountGuard`, `LatestTaskSlot`, and retained `Environment` snapshots. `Widget` stores style properties sparsely, resolving `Theme < Variant < Pseudo-States < Inline < Forced-Colors` and animating transitions with interruptible springs, timelines, tweens, and FLIP.
- **Layout & Writing Modes**: Standard containers measure visible children once per commit with cached `IntrinsicQuery` lookups, baseline-aware `RelayoutBoundary` pruning, shared-edge pixel snapping, and `2×3` affine transforms. Layout decouples `Locale`, `TextDirection` (`LTR`/`RTL`), and `WritingMode` (`HORIZONTAL_TB`, `VERTICAL_LR`, `VERTICAL_RL`), transposing constraints and baselines across orthogonal boundaries. Virtualized collections (`VirtualList`, `VirtualGrid`, `VirtualTable`, `VirtualTree`) use `double` scroll coordinates and keyed `ScrollAnchor`s.
- **Lookless Controls & Theme**: `oruto-widgets` separates headless `Behavior`/`SelectionModel` logic from replaceable `Skin`s with focusable/accessible `PartId` sub-parts following WAI-ARIA APG semantics. `oruto-theme-spectrum2` supplies typed OKLCH tokens, Light/Dark/High-Contrast appearances, density modes, and procedural vector icons without proprietary fonts.

---

## 4. Typography, Rich Text, and Images

### 4.1 Fonts, Web Formats, and Subsetting (`oruto-font`, `oruto-core`)

- **Zero-Copy Font Engine**: Lock-free readers over immutable `MemorySegment` views handle `TTF`/`OTF`/`TTC`/`OTC`, `glyf`, `CFF`/`CFF2`, variable fonts, color fonts (`COLRv0`/`COLRv1`, `CPAL`, `CBDT`/`CBLC`, `sbix`), and `OS/2.fsType` checks. `FontManager` maps files on demand, caches directory metadata, matches width/slant/weight (`FONT_STRETCH`, `FONT_OPTICAL_SIZING`, `FONT_SYNTHESIS`), and builds grapheme-cluster fallback chains with system font links.
- **Web Fonts (`WOFF`/`WOFF2`)**: Pure-Java `WOFF` and `WOFF2` decoding (internal RFC 7932 Brotli decoder adapted from Google Brotli Java 0.1.2, MIT; lazy dictionary load; 128 MiB decoded cap) supports CSS `unicode-range` lazy loading via `FontManager.registerWebFont`. Registered suppliers must return storage readable across layout and render threads.
- **Static Subsetting**: Produces `OS/2.fsType`-compliant subsets at default variation coordinates for PDF export (`oruto-print`) and remote streaming. TrueType supports dense or retained glyph IDs; CFF1 retains glyph slots and replaces unused charstrings with `endchar`; bitmap-only and no-subsetting fonts are rejected.

### 4.2 Shaping, Inline Layout, and Raster Quality (`oruto-text`, `oruto-render-*`)

- **Shaping & Rich Text**: Precompiled Unicode tries (UAX #9, #14, #29, #50) and OpenType `GSUB`/`GPOS`/`GDEF` shaping cover Latin, RTL/Arabic, CJK, Traditional Mongolian (`VERTICAL_LR`, `FVS1–4`, `MVS`, `NNBSP`), Hangul, Indic/USE scripts, and color/bitmap emoji. `RichTextWidget` supports nested spans, OpenType features, mixed baselines, descender-skipping underlines, ruby (`appendRuby`), and upright vertical spans (`combineUpright`). Complex-script line breaking includes compact Thai/Lao/Khmer/Myanmar dictionaries (opt in via `TextLayoutEngine.withDefaultDictionaries()` for direct callers) plus soft hyphens and pluggable `Hyphens.AUTO` hyphenation. Piece-table `TextEditor` provides IME-isolated undo and versioned `TextInputSession`s.
- **Raster Policy & Gaps**: `configureText` enables vertical grid fitting up to 24 ppem and horizontal RGB/BGR LCD coverage up to 32 ppem below 1.5× scale. Leave LCD disabled for unknown panel layouts; isolated layers, vertical text, WebGPU, and unsupported devices fall back to grayscale, and policy changes require a full repaint. Apple AAT, OT-SVG, and OpenType `BASE` remain unimplemented.

### 4.3 Pluggable Image Codecs (`oruto-image`)

- Stateless `ImageCodecRegistry` decodes read-only `MemorySegment` inputs into poolable `PixelBuffer`s with explicit pixel, alpha, color, and orientation metadata, pixel-bomb limits, and cancellation.
- Ships zero-dependency built-in `PNG` and `QOI` codecs; external codecs register directly or via `ServiceLoader`. Supports progressive `IncrementalDecodeSession` decoding and zero-copy auxiliary container slices (motion video, HDR gain maps, thumbnails, depth maps, alpha mattes).

---

## 5. Graphics, Shaders, 3D, and Printing

### 5.1 Rendering, SVG, 3D, and PDF

The graphics stack (`base`, `font`, `text`, `image`, `scene`, `svg`, `shader`, `print`, `render-*`, `3d`) is widget-free and usable headlessly:

- **Two-Track 2D Pipeline**: Analytical SDF primitives (rounded boxes, borders, erf shadows, glyph runs, images, indexed `TriangleMesh`es, `OpticalGlassSpec`) handle typical UI; arbitrary paths flatten in pure Java into 4×4 Sparse Strips with 256-level analytical AA, shared by `oruto-render-cpu` (32×32 tiles, front-to-back culling) and `oruto-render-gpu` (1× framebuffer, no 4× MSAA). Hot paths use primitive SOA arrays for zero steady-state frame allocations, and `ResourceLifecycleTracker` coordinates `OWNED`/`BORROWED` leases and GPU fences.
- **SVG, 3D, and PDF**: `oruto-svg` compiles SVG into `oruto-scene`; `oruto-3d` provides 3D math, meshes, picking, `Software3dRasterizer`, hardware Z-buffered `Gpu3dSceneRenderer` (`Gpu3dCapability`, `Oruto3dShaders`), and `Viewport3D`; `oruto-print` exports vector PDF 1.7 directly from immutable scenes.

See [Software rasterizer performance](software-rasterizer-performance.md) for JMH commands, parallelism rules, cache limits, and precision invariants.

### 5.2 Shader Pipeline and GPU Backends (`oruto-shader`, `oruto-gpu-*`)

- **Pure-Java Shader IR**: Built-in 2D and 3D shaders are authored once in a strongly-typed pure-Java IR (structured control flow, static std140/binding validation, reflection, `.orutoshader` bundles) with zero external shader compiler binaries, emitting open targets: binary **SPIR-V 1.1/1.3**, **HLSL SM 5.0**, **MSL**, **WGSL**, and **GLSL 330 Core / ESSL 300**.
- **Backend Selection & Fallbacks**: 64-bit Windows prefers D3D11 (flip-discard with sequential-flip, legacy DXGI, and WARP fallbacks), then Vulkan and OpenGL 3.3 Core; 32-bit Windows uses `render-cpu` or WGL OpenGL 3.3 Core. macOS probes Metal and falls back to `render-cpu` / `CALayer`. Linux/BSD support Vulkan, OpenGL 3.3 Core, and GLES 3.0 (including borrowed GBM/EGL displays for `platform-kms`). Backends support driver pipeline/binary caches.

### 5.3 Virtual Outputs, Shared Textures, and Color

- **Virtual Outputs**: `VirtualOutputHost` runs full `WindowHostSession`s headlessly with premultiplied `Color.TRANSPARENT`, exporting deterministic frames to `RawFrameSink`.
- **Shared Textures & Backdrops**: Symmetric `SharedTextureExportCapability` and `SharedTextureImportCapability` work across D3D11 (`DXGI_SHARED_HANDLE`), Metal (`MACOS_IOSURFACE_ID`), and Vulkan (`LINUX_DMA_BUF_FD`). `:oruto-output-spout` implements a pure-Java FFM **Spout2** sender on 64-bit Windows with zero bundled `Spout.dll`. Native backdrops bind Win11 DWM Mica/Acrylic, macOS glass/vibrancy views, and Wayland background effects; `Color` preserves `ColorSpace` metadata (`sRGB`, `Display P3`, `Rec.2020`, `OKLab`/`OKLCH`).

---

## 6. Input, Controllers, and Focus

- **Pointers, Keyboards, & Controllers**: Unified `PointerEvent` and `KeyEvent` streams route against versioned `HitTestSnapshot`s. `ControllerRouter` normalizes positional gamepad buttons, axes, deadzones, stick repeaters, and SDL `GameControllerDb` mappings across zero-bundle, zero-idle-poll Win32 (`XInput`/`RawInput`/`GameInput`), macOS (`GameController`), Linux/BSD (`evdev`/`inotify`), and Web drivers. Reactive `Environment.INPUT_MODALITY` updates focus rings and glyph hints; `ServiceLoader` `ControllerProvider`s allow external plugins to override OS drivers without bundling proprietary SDKs.
- **Focus Architecture**: A single-writer `FocusManager` per window validates `FocusTarget(Widget, @Nullable PartId)` against `HitTestSnapshot`, maintaining `FOCUSED`, `FOCUS_VISIBLE`, `FOCUS_WITHIN`, and `EDITED` states. It supports sequential `Tab` order, 2D spatial traversal, explicit `FocusNeighbors`, `FocusBoundaryPolicy` (`WRAP`/`CLAMP`/`EXIT_TO_PARENT`), `VirtualFocusHost`, automatic scroll reveal, `FocusScope` traps/memory/inertness, `MountGuard` teardown/dialog/window restoration, `OverlayCapability` non-activating overlays, and IME sync.

---

## 7. Platform Hosts, Embedded Browsers, and Tooling

### 7.1 Native Desktop Hosts (`platform-win32`, `platform-macos`, `platform-xdg`)

- **Zero-Bundle FFM & Safety**: Binds system libraries directly on Windows, macOS, and Linux/BSD (Wayland, XCB, POSIX `poll`/`evdev`/`inotify`, plus a pure-Java D-Bus client for XDG Portals, `StatusNotifierItem`, `FileManager1`, `UPower`, and lazy `AT-SPI2`). Every native upcall runs inside an outer `Throwable` catch barrier and drains before closing `Arena`s.
- **Capabilities & Legacy Fallbacks**: Optional capabilities expose merged titlebars, multi-monitor HiDPI/topology, screen capture, window placement and non-activating overlays, backdrops, system tray, global shortcuts, file dialogs, drag-and-drop, multi-MIME clipboard, desktop launch/reveal, appearance, power state, and read-only native handles. `platform-win32` (with `oruto-win32-abi`) supports 32-bit and 64-bit layouts, requires `stdcall` linker support on 32-bit Windows, and falls back to classic Win32 and legacy registry APIs; `platform-macos` probes optional AppKit/WebKit/Metal APIs and falls back to `CALayer` and `NSVisualEffectView`.

### 7.2 Direct Console and Terminal Hosts (`platform-kms`, `oruto-tui`, `oruto-tui-native`)

- **Direct Console (`platform-kms`)**: On little-endian 64-bit Linux and FreeBSD, `--platform=kms` drives a single full-screen DRM/KMS output (ranked below XDG in automatic discovery). Override discovery with `ORUTO_KMS_DEVICE`, `ORUTO_KMS_CONNECTOR` (overridden by the provider `connector` option), and positive `ORUTO_KMS_SCALE`.
  - Requires `libdrm` and a modesetting card; uses `libseat` when available for VT handoff/restoration (otherwise direct permissions and DRM master), plus `libinput` and optional `xkbcommon`. `Ctrl+Alt+Backspace` requests close; with `libseat`, `Ctrl+Alt+F1..F12` request VT switches.
  - CPU presentation double-buffers `XRGB8888` dumb buffers; with GBM available, `GpuHal.createDevice(surface)` binds EGL to the scanout GBM display. Retains the active buffer through page-flip completion and restores the saved CRTC on teardown. Separate popup windows and live display reconfiguration are unsupported.
- **Terminal UI (`oruto-tui`, `oruto-tui-native`)**: Renders scenes to terminal cell grids via ANSI/VT diffing (`TuiPlatformHostProvider`, `TuiSceneRenderer`, `VtInputParser`), backed by native POSIX termios and Win32 console VT transports that probe VT support and restore console state on failure.

### 7.3 Embedded Browsers (`oruto-webview`, `oruto-webview-system`)

`oruto-webview` defines a `Linker`-free, `java.desktop`-free contract (`WebViewWidget`, `WebViewController`, in-memory `oruto://` `WebResourceHandler`, `evaluateJs`/`postMessage`, `WebViewEngineProvider`) with two composition paths:

1. **`NativeViewHost` (platform child view)**: `:oruto-webview-system` provides Edge **WebView2** (probing Evergreen `EmbeddedBrowserWebView.dll` without bundling `WebView2Loader.dll`), macOS **`WKWebView`** and Linux X11 **`WebKitGTK`**. Web and DOM-backed Wasm windows use the `web-iframe` engine. `NativeViewWidget` syncs bounds, clips and modal occlusion on `commit()`.
2. **`ExternalSurface` OSR (Scene-Composited)**: Renders external frames as `Scene` nodes without airspace restrictions—supporting rounded clips, `OpticalGlassSpec`, modals, Live Web Mirroring, and Spout2—using zero-copy CPU dirty-rect buffers (with `PET_POPUP` overlays) or imported GPU shared textures, with `OsrWebViewHost` forwarding input and native IME.
3. **Planned `:oruto-webview-jcef`**: Optional JVM-only bridge connecting JetBrains Runtime `jcef` or `jcefmaven` into `ExternalSurface` OSR without bundling CEF binaries, isolated outside the AOT/desktop-free guardrail set.

The iframe engine accepts HTTP(S) URLs, `about:blank` and inline HTML. Web serves inline documents with a separate sandbox policy until navigation or removal. Wasm uses `srcdoc`, which inherits the embedding page's content security policy. Sites can disallow framing. The browser engine supports `postMessage` and rejects `evaluateJs`. Frame messages carry `{id: Number(window.name), channel, payload}` with string channels and payloads. Child documents should verify the parent window, expected origin and slot ID before accepting messages.

### 7.4 Browser Presentation, Mirroring, Semantics, and Tooling

- **Browser-local execution (`platform-wasm`)**: `WasmCanvas.open(id)` binds one CSS-sized canvas to the browser's frame scheduler. Call `requestWebGpu` or `requestWebGl2` before mounting the inline `WindowHostSession` or during software presentation to use `GpuRenderer` with a browser device. The shared `gpu-web` encoder feeds the same JavaScript renderer as the JVM browser client. The local path needs no network transport for commands. The gallery prefers authorized local fonts with on-demand application fallbacks by default. Builds can also require system access or disable it entirely. It loads WGSL or ESSL 300 on demand. Automatic selection tries WebGPU, then WebGL2, then software presentation. WebGL2 uses asynchronous fences and recreates GPU resources after context restoration. A new device can be requested without remounting the UI. `WasmResources.fetch` loads binary assets asynchronously. The [browser-local gallery](../examples/gallery/README.md) runs from static files built by `:examples:gallery:webDist`.
- **Browser Presentation (`platform-web`) & Live Mirroring**: Pure-Java `ServerSocketChannel` (loopback TCP or Unix Domain Socket) HTTP/1.1 + WebSocket server with one-time tokens and `Origin` checks, using a **WebGPU** (WGSL) → **WebGL2** (ESSL 300) → **Dirty-Tile Raster PNG** ladder over a shared binary `gpu_batch` protocol. Any native window can attach opt-in **Live Web Mirroring** (`WebMirrorEndpoint` + `MirroringSurfacePresenter`) with zero GPU readback, zero idle cost when unobserved, independent `SlowConsumerChannel` leases, `OBSERVE_ONLY`/`INTERACTIVE` tokens, and `NativeViewHost` placeholders.
- **Semantics, Testing, DevTools, & Localization**: A lazily activated semantic tree backs Win32 UIA, macOS `NSAccessibility`, Linux D-Bus `AT-SPI2`, and browser ARIA overlays, paired with deterministic headless testing (`oruto-test`). `oruto-devtools` adds an optional live inspector (`F12` / `Alt+Shift+D`) and reflection-free `HotReloadCoordinator` (JBR DCEVM-compatible). `oruto-app` (`OrutoApp`) handles standard app bootstrap, and `oruto-i18n` compiles localization bundles with CLDR 48 plurals at build time (see [oruto-i18n README](../modules/oruto-i18n/README.md)).

---

## 8. Budgets, Packaging, and Roadmap

### 8.1 Engineering Budgets

- **Idle & Background**: `0` periodic wakeups when idle or occluded; **0 B** framework VRAM in `HIBERNATED` mode.
- **Steady-State Render Path**: `0 B/frame` heap allocations in hot flattening, binning, and batching loops after warmup.
- **Explicit Memory Accounting**: Separately bounded across Java heap, `mmap` font slices, LRU glyph/path/GPU atlases, and swapchain surfaces.

### 8.2 Guardrails, Packaging, and Runtime Tuning

- **Static Guardrails (`:oruto-arch-checks`)**: Runs in `< 1s` on OpenJDK 25 during `./gradlew check --configuration-cache`. Enforces module isolation, bans `invokeWithArguments` and uncached downcalls in native backends, validates every `META-INF/native-image/org.glavo.oruto/<module>/reachability-metadata.json` (schema, C ABI types, uniqueness, coverage of all 11 native backends and classpath resources), and requires constant `Class` literals for `ServiceLoader` calls with public zero-arg providers.
- **Fast Regular Checks**: Neither `./gradlew check` nor `.github/workflows/ci.yml` invokes `native-image`.
- **Experimental Web Image**: `./gradlew :oruto-wasm-smoke:wasmSmoke --configuration-cache` checks two software-rendered frames on both the JVM and Node.js. Use Oracle GraalVM with [Web Image](https://www.graalvm.org/latest/reference-manual/web-image/) (`GRAALVM_HOME` or `-Poruto.wasm.graalHome`), Binaryen's `wasm-as` on `PATH` or `-Poruto.wasm.binaryenBin`, and Node.js 24 or newer. The regular check runs only the JVM reference. The generated WasmGC module requires its JavaScript launcher.
- **Opt-In GraalVM 25 Native Binary**: With `GRAALVM_HOME` set (or via `.github/workflows/native-image.yml` manually / on `v*` tags), run:
  ```sh
  ./gradlew :examples:gallery:buildNativeImage -Poruto.native.quick=true -Poruto.native.threads=4
  ```
  (or `:examples:chat:buildNativeImage`). The gallery binary is written to `examples/gallery/build/native/`. On Windows, `oruto-gallery.exe` links with the GUI subsystem (no console) by default; pass `-Poruto.native.console=true` to attach a console for `--help` and diagnostics. Both tasks accept extra `native-image` flags before `-jar` via `-Poruto.native.args="..."` (space-separated, quoted for embedded spaces; changes invalidate Gradle up-to-date checks).
- **Fast Local `jlink` Bundle (OpenJDK 25)**: Run `./gradlew :examples:gallery:buildJlinkImage` to build a `java.desktop`-free custom runtime (`java.base,java.net.http,jdk.management`) under `examples/gallery/build/jlink/oruto-gallery/` with `run-oruto-gallery.bat` and `run-oruto-gallery.sh`.
- **Compact Desktop JVM Flags**: Interactive gallery launches (`runGallery` and `jlink` launchers) use:
  ```text
  -XX:InitialHeapSize=16m -XX:MinHeapFreeRatio=15 -XX:MaxHeapFreeRatio=35 -XX:G1PeriodicGCInterval=15000
  ```
  returning unused heap during idle periods while leaving the maximum heap elastic.

### 8.3 Planned and Exploratory Work

- **Optional Modules**: `:oruto-webview-jcef` (JVM-only JBR/`jcefmaven` OSR bridge) and `:oruto-remote-codec` (portable `SceneDelta` wire codec).
- **Typography**: Apple AAT, OT-SVG, OpenType `BASE`, and expanded language dictionaries and shaping conformance tests.
- **Graphics & Output**: HDR surface promotion, `ColorManagementPolicy.EXACT_BYPASS`, planar `NV12`/`P010` YUV underlays, `DisplayMedium` (`E_PAPER` / high-ambient projection), and macOS `Syphon` / Linux `PipeWire` shared-texture outputs.
- **Desktop & Focus**: Cross-boundary `NativeViewHost` focus handoff, general `FocusPolicy.NEVER_ACTIVATE`, external-caret IME overlays, `MediaSessionHost` (SMTC / NowPlaying / MPRIS2), OS autofill/WebAuthn, and foldable `ViewportSafeGeometry`.
- **Tier-3 Targets**: Android and SDL3 SPI adapters.
