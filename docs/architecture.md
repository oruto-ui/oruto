# Oruto Architecture

**Oruto** (`org.glavo.oruto`) is a pure-Java, cross-platform, high-performance, low-footprint UI framework built on **Java 25** and **JPMS**.

---

## 1. Principles and Scope

### 1.1 Architectural Invariants
1. **Pure Java Engine, Zero Bundled Native Binaries**: Font parsing, text shaping/layout, core image codecs, 2D rasterization, layout, shader IR compilation, and reactive UI state are written in pure Java. Official desktop backends bind host OS libraries directly via Java 25 FFM—never bundling `.dll`, `.so`, or `.dylib` files.
2. **Strict Module Isolation (Enforced by `:oruto-arch-checks`)**:
   - **Core & SPI modules**: `java.base` only (zero `java.desktop`), zero runtime reflection, and **100% `Linker`-free** (safe `MemorySegment`/`Arena`/`ValueLayout` permitted; `Linker`, `SymbolLookup`, `FunctionDescriptor`, `AddressLayout`, and `MemorySegment.reinterpret` forbidden).
   - **Native FFM backends**: May use FFM with canonical GraalVM `reachability-metadata.json`, while remaining strictly `java.desktop`-free and reflection-free.
   - **Optional JVM-only bridges** (e.g., planned `:oruto-webview-jcef`): Explicitly quarantined outside the core/AOT guardrail set so core and native FFM modules stay Tier-2 `native-image` clean.
3. **Zero Idle Cost & Deep Hibernation**: Zero periodic wakeups when idle or occluded; native listeners/timers detach automatically when unsubscribed; `HIBERNATED` mode tears down swapchains, atlases, and GPU devices to **0 B framework VRAM**.
4. **Java 25 JVM First, Pluggable Backends**: Primary focus is Tier-1 desktop JVM + browser-presented JVM (`platform-web`) and Tier-2 GraalVM `native-image` AOT, while `PlatformHost`, `GpuHal`, `WebViewEngineProvider`, `SharedTextureOutputProvider`, `ControllerProvider`, and `ImageCodecRegistry` swap cleanly via explicit wiring or `ServiceLoader`.

### 1.2 Scope Boundaries
- **Core Engine**: Reactive UI runtime, layout, typography, 2D rendering, multi-modal input & focus, unified semantics, and host/GPU SPIs.
- **Optional Modules**: System & JCEF WebViews, DevTools/DCEVM hot reload, Spout2/shared texture outputs, headless test harness, build-time localization (`oruto-i18n`), and planned PDF printing (`oruto-print`) and Terminal UI (`oruto-tui`).
- **Explicit Non-Goals**: Real-time audio DSP/plugins (ASIO/CoreAudio/VST3), cameras/capture cards, video codec/OpenFX engines, and OS-restricted out-of-process widget archives (Apple WidgetKit / Android RemoteViews) belong in separate libraries feeding Oruto via `Signal`s, `ExternalSurface` frames, or deep-link commands.

### 1.3 Key Design Choices

| Subsystem | Approach | Primary Pitfall Avoided |
| :--- | :--- | :--- |
| **Components & State** | Build-once retained widget tree + push-pull unboxed `Signal`s + sparse property slots | No `javac` plugin; no per-frame widget rebuild GC churn; no heavyweight base class |
| **Controls & Theme** | Lookless `Control`/`Behavior`/`Skin` (`PartId` sub-parts); **WAI-ARIA APG / React Aria** behavior × **Adobe Spectrum 2–inspired** typed OKLCH tokens | No string CSS selector engine; no single-OS visual lock-in; no proprietary font assets |
| **Typography & Images** | Zero-copy `MemorySegment` fonts (`fontations` model; FreeType/HarfBuzz as oracles) + `harfrust`/`parley` layout + pluggable `ImageCodecRegistry` | No eager font object trees; no mutable `FT_Face` locking; no bloated built-in codec deps |
| **2D Graphics & Shaders** | GPUI analytical SDF fast-path + Vello Sparse Strips + single-source pure-Java **`oruto-shader` IR** -> open targets (SPIR-V/HLSL/MSL/WGSL) | No `Graphics2D` state leaks; no 4x MSAA VRAM tax; no external C++ shader toolchains (`slangc`/`dxc`) |

---

## 2. Module Topology and Portability

### 2.1 Layered Architecture

```text
┌─────────────────────────────────────────────────────────────────────────┐
│  Controls, Charts, 3D, WebView & Tooling (widgets/charts/3d/webview)    │
├─────────────────────────────────────────────────────────────────────────┤
│  Core UI Runtime (oruto-core: signals, layout, focus, input, animation) │
├─────────────────────────────────────────────────────────────────────────┤
│  Typography & Images (oruto-font, oruto-text, oruto-image)              │
├═══════════════════[ Immutable Scene & Input Seam ]══════════════════════┤
│  Scene (oruto-scene) + Shader IR (oruto-shader) + PDF (oruto-print)     │
├───────────────────────────────────┬─────────────────────────────────────┤
│  CPU Rasterizer (oruto-render-cpu)│ GPU Batcher (oruto-render-gpu)      │
├───────────────────────────────────┴─────────────────────────────────────┤
│  Host: platform-{win32,macos,xdg,kms,web} × gpu-{d3d11,vulkan,metal,gl} │
│            output-{spout,...} × webview-{system,jcef}                   │
├─────────────────────────────────────────────────────────────────────────┤
│  Foundation & Portable SPIs (oruto-base, oruto-spi)                     │
└─────────────────────────────────────────────────────────────────────────┘
```

### 2.2 Acyclic Module Graph

Published projects live under `modules/` and internal tools under `internal/`.
Both use flat Gradle paths such as `:oruto-core` and `:oruto-arch-checks`.
The example projects use `:examples:common`, `:examples:gallery` and `:examples:chat`.
Run the gallery with `./gradlew :examples:gallery:runGallery` or launch the chat with `./gradlew :examples:chat:run`.

```text
Implemented — Core & Linker-Free (26 modules guarded by :oruto-arch-checks):
  spi             ──► base
  i18n            ──► base                 (build-time MF2/Fluent codegen)
  font / image    ──► base, spi
  text            ──► base, font, spi
  scene           ──► base, spi
  svg             ──► base, scene
  shader          ──► base
  print           ──► base, font, scene, spi (widget-free pure-Java vector PDF)
  render-cpu      ──► scene, spi
  render-gpu      ──► scene, spi
  core            ──► base, font, text, image, scene, spi
  widgets         ──► core
  theme-spectrum2 ──► widgets
  charts          ──► base, scene, text, core, widgets
  3d              ──► base, spi, scene, core (math, meshes, picking, SW/GPU Z-buffer, Viewport3D)
  devtools        ──► core, scene
  webview         ──► core, spi
  test            ──► core, render-cpu
  app             ──► core, widgets, svg, render-cpu, render-gpu, base, spi, font, text, image, scene
  tui             ──► base, spi, font, text, scene, core, widgets
  platform-web    ──► spi, scene, render-cpu, image
  examples/gallery ──► core, i18n, widgets, charts, 3d, print, devtools, webview, render-cpu, render-gpu, platform-web
  examples/common  ──► core, widgets, i18n, font, text, image
  examples/chat    ──► examples/common

Implemented — Native FFM Backends (11 modules guarded by :oruto-arch-checks):
  platform-{win32,macos,xdg,kms} ──► spi  (image where clipboard/tray needs PNG)
  gpu-{d3d11,vulkan,metal,gl}    ──► spi, shader
  tui-native                     ──► tui, win32-abi
  output-spout                   ──► spi
  webview-system                 ──► webview

Planned Optional Modules:
  webview-jcef    ──► webview              (JVM-only JBR/jcefmaven OSR bridge; isolated outside AOT/desktop-free set)
  remote-codec    ──► scene, spi           (portable SceneDelta wire codec)
```

- **Closed Seams**: `scene`, `render-*`, and `print` consume only positioned `GlyphRun`s + `FontResourceId`s (never `oruto-text` or `oruto-core`). Domain-specific extensions live behind type-safe `queryCapability(Class<C>)` queries so base SPI contracts stay lean.

### 2.3 Target Support Tiers

| Target Environment | Runtime Baseline | Backend Mechanism | Tier |
| :--- | :--- | :--- | :--- |
| **Windows (`x64`), Linux (`x64`/`AArch64`), macOS (`AArch64`)** | Java 25 JVM | Native FFM (`PlatformHost` × `GpuHal`) | **Tier 1** *(Implemented)* |
| **Browser-Presented JVM (`platform-web`)** | Java 25 JVM | Pure-Java HTTP/WS (`ServerSocketChannel` TCP/UDS; Raster + WebGPU) | **Tier 1** *(Implemented)* |
| **Standalone Desktop Binaries / BSD / Win `ARM64` / macOS `x64`** | GraalVM 25 `native-image` / JVM | Zero-reflection FFM + `reachability-metadata.json` | **Tier 2** *(Continuously guarded)* |
| **Mobile (`Android`), Browser (`WasmGC`), Embedded (`DRM/KMS`/`SDL3`)** | Embedded HotSpot / ART / WasmGC | Pluggable SPI adapters | **Tier 3** *(Planned)* |
| **Legacy Desktop OSes (e.g., Windows XP `x86`)** | Custom 32-bit Java 25 ports | `render-cpu` + Win32 GDI `BitBlt` (optional `D3D9` SPI) | **Tier 3 / Deferred** |

*Legacy-OS Note*: Future Windows XP `x86` support remains confined to backend modules—probing Win10+ DPI exports optionally (falling back to `GetDeviceCaps`/`AdjustWindowRectEx`) and adapting pointer-sized Win32 layouts to `ADDRESS.byteSize() == 4` without constraining Tier 1–2 defaults.

---

## 3. Execution Model, Reactivity, and Styling (`oruto-core`)

### 3.1 Thread Topology & Commit Pipeline
- **Merged Platform & UI Writer Thread**: The single serial UI writer runs directly on the OS platform thread (Win32 message pump, macOS AppKit Thread 0, XDG `poll` loop), avoiding cross-thread deadlocks on synchronous IME, accessibility, `WM_NCHITTEST`, and `NativeViewHost` commits.
- **Optional Dedicated Render Thread**: Published immutable `Scene` snapshots may rasterize/submit inline or on a dedicated render thread (`RenderThreadingMode`). Heavy I/O and decoding run on Java 25 virtual threads and marshal results back to the platform loop.
- **Logical Commits Independent of `VSync`**: Hidden windows and throttled sessions still process events, IME edits, and semantic queries immediately while coalescing presentation.
- **Strict 8-Phase Commit Cycle**: `1. Event/Async Batch` → `2. Reactive Propagation` → `3. Top-Down Structural Reconciliation` → `4. Style Resolution` → `5. Layout & Pixel Snap` → `6. Scene / Hit-Test / Semantics Projection` → `7. Atomic Publish` → `8. Post-Commit Effects`. Phase guards forbid illegal mid-commit mutations; transactional mounts and `ErrorBoundary` recover failed subtrees cleanly without corrupting sibling dirty state.
- **Frame Pacing & Lifecycle**: Supports `ON_DEMAND_VSYNC` *(default)*, `CAPPED(maxFps)`, `CONTINUOUS_VSYNC`, and `UNCAPPED`; pauses visual `FrameTicker`s when `OCCLUDED`; releases all swapchains, atlases, and GPU devices (`0 B` VRAM) when `HIBERNATED`.

### 3.2 Components, Reactivity, and Animations
- **Build-Once Components & Five Identities**: `Component.build(cx)` executes once per mount; dynamic inputs pass reactive `ReadableSignal<T>` handles (including inside `Show`, `Switch`, `KeyedEach`, `MovableContent`, and virtualized collections). Five orthogonal identities prevent async/recycling cross-talk: *Business Key*, *Persistent State Owner*, *Mount Identity & Generation (`MountGuard`)*, *Document/Edit Revision*, and *Commit Version / Surface Generation*.
- **Signals, `EffectScope`, & Retained `Environment`**: Unboxed push-pull `Signal`s dynamically unsubscribe unused conditional branches and evaluate diamonds glitch-free. `EffectScope` manages lifecycle cleanup; `LatestTaskSlot` supersedes stale intra-mount async work. Nodes retain immutable `Environment` snapshots for deferred callbacks.
- **Sparse Styling & Controllable Animations**: `Widget` stores optional properties sparsely; styling resolves `Target` value (`Theme < Variant < Pseudo-States (DISABLED, PRESSED, HOVERED, FOCUSED, FOCUS_VISIBLE, FOCUS_WITHIN) < Inline < Forced-Colors`) before interpolating `Presented` values via interruptible `SpringAnimation`, `Timeline`, `Tween`, `Sequence`/`Parallel`/`Stagger`, and FLIP transitions.

---

## 4. Layout, Writing Modes, and Lookless Controls (`oruto-core` & `oruto-widgets`)

- **Linear-Time Layout & Pixel Snapping**: Standard containers measure visible children once per commit; `IntrinsicQuery` is cached and strictly bounded against exponential re-measurement. Automatic `RelayoutBoundary` requires invariant geometry outputs (including baseline invariance). **Shared-edge pixel snapping** eliminates fractional-DPI 1px seams; `2×3` 2D affine transforms form the cross-platform baseline.
- **Orthogonal International Writing Modes**: Decouples `Locale`, `TextDirection` (`LTR`/`RTL`), and `WritingMode` (`HORIZONTAL_TB`, **`VERTICAL_LR`** for Traditional Mongolian/Manchu/Sibe, `VERTICAL_RL` for vertical CJK), transposing constraints at orthogonal boundaries and switching between `Alphabetic` and `Central` baselines.
- **64-Bit Virtualization**: `VirtualList`, `VirtualGrid`, `VirtualTable`, and `VirtualTree` use `double` scroll coordinates and keyed `ScrollAnchor`s (`AnchorGravity.END` stick-to-bottom, interaction-frozen sorting, marquee selection) within a bounded per-commit realization budget.
- **Lookless Controls & Spectrum 2–Inspired Default Theme**: Controls split headless `Behavior`/`SelectionModel` from replaceable `Skin`s with independently focusable/accessible **`PartId`** sub-parts (e.g., dual-thumb `RangeSlider`). Normative keyboard/ARIA semantics follow **WAI-ARIA APG / React Aria** with light OS etiquette, styled by strongly-typed OKLCH `Theme` tokens modeled after **Adobe Spectrum 2** (`FILL`/`OUTLINE`/`QUIET`, Light/Dark/High-Contrast, `COMPACT`/`COMFORTABLE`/`TOUCH` density with 44×44 dp touch slop, procedural vector icons, zero bundled proprietary fonts).

---

## 5. Typography, Rich Text, and Image Codecs (`oruto-font`, `oruto-text`, `oruto-image`)

### 5.1 Font Discovery, Formats, and Dynamic Multi-Font Fallback (`oruto-font` & `oruto-core`)
- **Implemented Baseline**: Lock-free, zero-copy OpenType/TrueType table readers over immutable `MemorySegment` views (`fontations` model; verified against FreeType/HarfBuzz oracles), streaming outlines via stateless `GlyphOutlineSink` and color glyphs via `ColrPainter`. Supports `TTF`/`OTF`/`TTC`/`OTC`, TrueType `glyf`, OpenType `CFF`/`CFF2`, **Variable Fonts** (`fvar`/`avar`/`gvar`+IUP/`HVAR`/`VVAR`/`MVAR`/CFF2 blend), **Color Fonts** (`COLRv0`/`COLRv1`, `CPAL`, `CBDT`/`CBLC`, `sbix`), `OS/2.fsType` licensing checks, and grapheme-cluster `FontFallbackChain`.
- `FontManager` maps font files on demand and caches directory metadata, including Unicode and code page ranges. System links, locale-sensitive generic families and per-codepoint fallback complement application fonts.
- Family matching considers width, slant and weight in that order. `FONT_STRETCH` selects a static width class or variable `wdth` coordinate. `FONT_OPTICAL_SIZING` binds `opsz` to the requested size. Explicit text variations take precedence. `FONT_SYNTHESIS` controls faux bold and oblique.
- **Web formats and subsetting**
  - Pure-Java **`WOFF`** & **`WOFF2`** decoding (Brotli + transformed `glyf`/`loca`/`hmtx` reconstruction) with CSS **`unicode-range`** lazy slice activation, plus `OS/2.fsType`-compliant **font subsetting** for vector PDF (`oruto-print`) and remote vector streaming.
    - Web fonts are limited to 128 MiB of decoded data. The internal RFC 7932 decoder adapts Google Brotli Java 0.1.2 (MIT) and loads the standard dictionary only on its first use.
    - Register CSS slices with `FontManager.registerWebFont`. Suppliers run on first matching character and must provide storage readable by all layout and render threads.
    - Subsets target pre-shaped text at default variation coordinates. TrueType supports dense or retained glyph IDs. CFF1 retains glyph slots and replaces unused programs with `endchar`. Subsetting rejects bitmap-only and no-subsetting fonts.

### 5.2 Shaping, Color Emoji, Inline Layout, and Raster Quality (`oruto-text` & `oruto-render-*`)
- **Implemented baseline** includes precompiled bit-packed Unicode tries (**UAX #9 Bidi**, **#14 Line Breaking**, **#29 Graphemes**, **#50 Vertical Orientation**), `GSUB` (Types 1–8), `GPOS` (Types 1–9) + `GDEF`, Arabic & **Traditional Mongolian** (`VERTICAL_LR`, `FVS1–4`, `MVS`, `NNBSP`), immutable shared **`TextLayoutResult`**, ASCII monospace fast-path, long-line chunking, `COLRv0`/`COLRv1` vector emoji, piece-table `TextEditor` (IME-isolated undo, async highlighting), `SelectionRegion`, and atomic versioned **`TextInputSession` / `ImeInputOptions`** (exact UTF-8/UTF-16/codepoint offsets per OS).
- The shaper orders combining marks within graphemes, filters glyphs with `GDEF`, and shares bounded contextual matching between substitution and positioning. Variable anchors and value records use the face's normalized coordinates.
- Emoji presentation and sequence coverage guide grapheme fallback. Color artwork supports bitmap strikes, foreground-aware CPAL v1 palette selection and variable COLRv1 paints.
- `RichTextWidget` resolves nested `TextSpan` overrides into one paragraph for wrapping, selection and inline links. It shares `FONT_FEATURES`, mixed-size baseline metrics, ellipsis, justification and decorations with plain text. Horizontal underlines skip descenders by default.
- Hangul uses a covered precomposed syllable or positional Jamo features. Indic and USE rules apply syllable-local OpenType substitutions and reorder marks while retaining source ranges. Results depend on the font's script coverage and features.
- Widgets use compact Thai, Lao, Khmer and Myanmar dictionaries with syllable fallback. Direct clients opt in with `TextLayoutEngine.withDefaultDictionaries()`. Manual soft hyphens are enabled by default. `Hyphens.AUTO` accepts language-specific patterns through `HyphenationProvider` and includes a small English pattern set.
- `appendRuby` keeps readings with their base and reserves space on the annotated side. `combineUpright` fits a short horizontal span into one vertical em.
- `configureText` selects optional vertical grid fitting up to 24 ppem and RGB or BGR horizontal LCD coverage up to 32 ppem below 1.5x scale. Leave LCD disabled for unknown panel layouts. Isolated layers, vertical text, WebGPU and unsupported devices use grayscale. Changing the policy requires a full repaint.
- **Further work** includes Apple AAT, OT-SVG, OpenType BASE and broader language-specific vocabulary and shaping conformance tests.

### 5.3 Pluggable Image Codecs (`oruto-image`)
- Stateless `ImageCodecRegistry` SPI over read-only `MemorySegment` inputs and poolable `AutoCloseable` `PixelBuffer`s (explicit `PixelFormat`, `AlphaMode`, orientation, CICP/ICC, pixel-bomb limits, `CancellationToken`). Ships minimal zero-dependency built-ins (**`PNG`**, **`QOI`**; external codecs like **`jwebp`** plug in via registration/`ServiceLoader`), plus optional **`IncrementalDecodeSession`** progressive decoding and zero-copy container auxiliary slices (`MOTION_VIDEO` Motion Photos, `HDR_GAIN_MAP`, `EMBEDDED_THUMBNAIL`, `DEPTH_MAP`, `ALPHA_MATTE`).

---

## 6. 2D Graphics Engine, Shader IR, and GPU Interop

### 6.1 Two-Track Rendering (`oruto-scene`, `oruto-render-cpu`, `oruto-render-gpu`)
The lower graphics stack (`base` + `font`/`text`/`image` + `scene` + `render-*`) is completely widget-free and usable headlessly:
- **Analytical UI Fast-Path (GPUI style, ~95% of UI)**: SDF rounded boxes, borders, analytical erf shadows, glyph runs, images/sprites, indexed 2D **`TriangleMesh`**es (with Additive/Multiply blends & mask layers), and **`OpticalGlassSpec`** liquid refraction glass.
- **Vello Sparse Strips (~5% arbitrary vector paths)**: Pure-Java stroke expansion (`StrokeExpander`) and curve flattening into 4×4 micro-tile Sparse Strips with 256-level analytical area AA, shared by **`render-cpu`** (32×32 L1 linear tiles, front-to-back culling) and **`render-gpu`** (1× framebuffer, zero 4× MSAA VRAM tax, standard Vertex/Fragment pipelines).
- **SOA Zero-Allocation & Resource Liveness**: Hot flattening, binning, and batching paths operate on primitive SOA arrays (`0 B/frame` steady-state allocations). `ResourceLifecycleTracker` decouples frame states from **`OWNED`/`BORROWED`** resource reclamation using multi-consumer leases (windows, scanout, mirror/remote sessions) and GPU queue fences.

See [Software rasterizer performance](software-rasterizer-performance.md) for CPU and software 3D benchmark commands, cache limits, parallelism and pixel accuracy checks.

### 6.2 Pure-Java Single-Source Shader Pipeline (`oruto-shader`)
- Built-in GPU pipelines are authored once in a compact, strongly-typed pure-Java 25 **Shader IR** (`naga` + Impeller spirit; `Linker`-free, zero reflection, zero external `slangc`/`dxc`/`glslang`/`SPIRV-Cross` binaries).
- Enforces structured control flow (`OpSelectionMerge`/`OpLoopMerge`), static binding/std140 validation, static reflection metadata, and Impeller-style offline **`.orutoshader`** bundles.
- Directly emits open formats—**binary SPIR-V 1.1/1.3** (Vulkan), **HLSL SM 5.0** (D3D11), **MSL** (Metal), **WGSL** (WebGPU), and **GLSL 330 Core / ESSL 300** (OpenGL 3.3 Core / OpenGL ES 3.0)—explicitly avoiding proprietary binary encoders (DXBC/AIR). Windows defaults to **D3D11** (`D3D11.1 + DXGI Flip Model` + `WARP` fallback; `D3D12`/`D3D9` remain optional SPIs); Vulkan persists `VkPipelineCache`, Metal supports `MTLBinaryArchive`, and OpenGL/GLES optionally caches program binaries.

### 6.3 Virtual Outputs, Shared Texture Interop, & Color / Materials
- **Headless Virtual Outputs (`VirtualOutputHost` / `VirtualOutputSurface`)**: Drives full `WindowHostSession`s with `Color.TRANSPARENT` premultiplied alpha and zero OS windows, exporting deterministic raw frames via `RawFrameSink` (e.g., PNG sequences or FFmpeg pipes).
- **Symmetric Zero-Copy GPU Texture Export & Import**:
  - **`SharedTextureExportCapability`** (`SharedRenderTarget` with GPU-side copy from private sRGB render target into typed UNORM export storage for tear-free cross-process reads) and symmetric **`SharedTextureImportCapability`** (`ImportedTexture`) operate across **D3D11** (`DXGI_SHARED_HANDLE`), **Metal** (`MACOS_IOSURFACE_ID`), and **Vulkan** (`LINUX_DMA_BUF_FD`).
  - **`:oruto-output-spout`**: Pure-Java FFM **Spout2** sender (`SharedTextureOutputProvider`, **zero bundled `Spout.dll`**) publishing `DXGI_SHARED_HANDLE` frames directly over Win32 named shared memory (`SpoutSenderNames`, 280-byte `SharedTextureInfo`, access mutex, frame-count semaphore) for OBS/Resolume/TouchDesigner. The same SPI accommodates future macOS `Syphon` and Linux `PipeWire` output plugins.
- **Native Backdrops & Color/HDR**: Behind-window OS backdrops bind Win11 DWM `Mica`/`Mica Alt`/`Acrylic`, macOS `NSGlassEffectView` / `NSVisualEffectView`, and Wayland `ext-background-effect-v1`. Public `Color` preserves `ColorSpace` metadata (`sRGB`, `Display P3`, `Rec.2020`, `OKLab`/`OKLCH`); planned `P3` extensions add HDR surface promotion (anchored to OS SDR white ~203 nits), `ColorManagementPolicy.EXACT_BYPASS` (for ACES/OCIO viewers), planar `NV12`/`P010` YUV underlays, and `DisplayMedium` (`E_PAPER` / `PROJECTION_HIGH_AMBIENT`).

---

## 7. Multi-Modal Input, Controllers, and Focus Architecture

### 7.1 Multi-Modal Input & Unified Controller Stack
- **Pointers, Touch, Stylus, & Keyboards**: Unified `PointerEvent` (mouse, touch, pen tip/eraser, scroll/momentum, coalesced history, borrow-only `RoutedEventContext` cursor, versioned hit-testing against committed `HitTestSnapshot` to reject stale speculative clicks) and `KeyEvent` (`PhysicalKey` scancodes, multi-stroke `KeyChordMatcher`).
- **Controllers (`org.glavo.oruto.spi.controller` + `ControllerRouter`)**:
  - Positional `GamepadButton` (`SOUTH`/`EAST`/`WEST`/`NORTH` avoiding Nintendo/Xbox label inversion), normalized `GamepadAxis` (`+Y` down), `ControllerGlyphStyle` (`XBOX`/`PLAYSTATION`/`NINTENDO`/`STEAM_DECK`/`GENERIC`), configurable `ConfirmButtonPolicy`, built-in SDL **`GameControllerDb`** (`gamecontrollerdb.txt` parser), **`RadialDeadzone`**, **`StickNavigationRepeater`**, and semantic **`UiNavigationAction`** (`UP`/`DOWN`/`LEFT`/`RIGHT`/`CONFIRM`/`CANCEL`/`PAGE_PREV`/`PAGE_NEXT`/etc.).
  - Zero-bundle native drivers with zero idle polling: **Win32** (`XInput` + `RawInput/HID` with `IG_` & Steam virtual-gamepad dedup + opportunistic `GameInput` probe), **macOS** (`GameController.framework` `GCController`), **Linux/BSD** (`evdev` + `inotify` + `EVIOCSFF` rumble inside `XdgEventLoop`), and **Web** (`navigator.getGamepads()` + `dual-rumble`).
  - Reactive **`Environment.INPUT_MODALITY`** (`MOUSE_KEYBOARD`/`TOUCH`/`GAMEPAD`) drives console-grade focus rings and dynamic glyph hint bars; `ServiceLoader`-discovered **`ControllerProvider`** (with `suppressesOsDrivers()`) enables optional external plugins such as native Steamworks `ISteamInput` Action Sets without bundling proprietary SDKs.

### 7.2 Focus Architecture *(Implemented Baseline + Planned Upgrades)*
Focus is governed by a single-writer, commit-synchronized **`FocusManager`** per window session treating keyboard, pointer, gamepad, accessibility, and embedded native views as one coherent state machine:
- **Implemented Baseline**:
  - `FocusTarget(Widget, @Nullable PartId)` validated against the committed `HitTestSnapshot`; `PseudoState.FOCUSED`, `FOCUS_VISIBLE`, and **`FOCUS_WITHIN`**; `FocusOrigin` (`POINTER`, `KEYBOARD`, `GAMEPAD`, `PROGRAMMATIC`, `ACCESSIBILITY`, `WINDOW_RESTORE`); sequential `Tab` traversal (`tabIndex` + `isTabStop` roving tabindex); 2D spatial directional navigation (`FocusDirection`) with nested `ScrollView`/`VirtualList` auto-reveal; `FocusScope.rememberLastFocus`, modal `trapFocus` & `HitTestSnapshot.isBlocked`; guarded `onUnmount` ancestor fallback; `Dialog` `MountGuard` save/restore; window deactivation focus restoration; business-keyed `FocusKey` persistence; IME session sync.
- **Remaining Optional Enhancements**:
  - Cross-boundary OS focus handoff for embedded `NativeViewHost` controls (e.g., WebView2 `MoveFocusRequested`), `FocusPolicy.NEVER_ACTIVATE` overlays, and explicit directional neighbor overrides.

---

## 8. Desktop Shell, Hybrid Composition, and Embedded Browsers

### Direct console presentation (`platform-kms`)

On little-endian 64-bit Linux and FreeBSD, `--platform=kms` selects one full-screen DRM output. XDG has higher priority during automatic desktop discovery. Set `ORUTO_KMS_DEVICE` to a card path, `ORUTO_KMS_CONNECTOR` to a connector such as `DP-1`, and `ORUTO_KMS_SCALE` to a positive logical scale to override discovery. The provider's `connector` option overrides the connector environment variable.

The host requires libdrm and access to a modesetting card. With libseat, it suspends input and restores the console on VT changes. Direct access requires device permissions and DRM master. Input uses libinput and optionally xkbcommon. Ctrl+Alt+Backspace requests close. With libseat, Ctrl+Alt+F1 through F12 request a session switch.

CPU presentation uses two mapped XRGB8888 dumb buffers. When GBM is available, open the GL or GLES device with `GpuHal.createDevice(surface)` so EGL uses the same display as the scanout window. The host retains the old buffer through page-flip completion and restores the saved controller before teardown. The console has no separate popup windows or live display reconfiguration.

### 8.1 Native Desktop Platforms (`platform-win32`, `platform-macos`, `platform-xdg`)
- **Zero-Bundle FFM & Callback Safety**: Windows (`user32`/`gdi32`/`dwmapi`/`shell32`/`imm32`/`uiautomationcore`/`hid`/`xinput`), macOS (`AppKit`/`Foundation`/`QuartzCore`/`CoreGraphics`/`IOKit`/`GameController`/`Carbon`), and Linux/BSD (`libwayland-client`, `libxcb`, POSIX `poll`/`pipe`/`evdev`/`inotify`, plus a **pure-Java D-Bus client** for XDG Desktop Portals, `StatusNotifierItem`, `FileManager1`, `UPower`, and lazy `AT-SPI2`). Every native upcall is guarded by an outer `Throwable` catch barrier and drains before closing `Arena`s.
- **Implemented Desktop Services**: Merged titlebars (`HTMAXBUTTON` Win11 Snap / macOS Traffic Lights / Wayland+X11 drag/menu), multi-monitor fractional HiDPI & `DisplayTopologyCapability`, `ScreenCaptureCapability`, `WindowPlacementCapability` (always-on-top, frameless click-through), `WindowBackdropCapability`, `TrayCapability`, `GlobalShortcutCapability`, `FileDialogCapability`, `DropTargetCapability`, multi-MIME `ClipboardCapability` (text/HTML/PNG/DIBV5 + zero-idle change listener), `DesktopLaunchCapability` (`openUri`/`openPath`/`revealInFileManager`), `SystemAppearanceCapability`, `SystemPowerCapability` (AC/battery/power-saver + `prefersReducedFrameRate()`), and read-only `NativeHandleCapability`.
- **Planned Desktop Extensions**: `FocusPolicy.NEVER_ACTIVATE` & external-caret IME overlays, `MediaSessionHost` (SMTC / NowPlaying / MPRIS2), OS autofill/WebAuthn, and foldable `ViewportSafeGeometry`.

### 8.2 Hybrid Composition & Embedded Browsers (`oruto-webview`, `oruto-webview-system`, `oruto-webview-jcef`)
Embedded content exposes one `Linker`-free, `java.desktop`-free **`oruto-webview`** contract (`WebViewWidget`, `WebViewController`, in-memory `WebResourceHandler` `oruto://...`, reflection-free `evaluateJs`/`postMessage`, `WebViewEngineProvider`), backed by two orthogonal presentation pipelines:
1. **`NativeViewHost` (OS Child View / Compositor Slot)**: Used by zero-bundle OS engines in **`:oruto-webview-system`**—**Edge WebView2** (locating pre-installed Evergreen `EmbeddedBrowserWebView.dll` via registry with zero bundled `WebView2Loader.dll`; in-memory `oruto://` responses via `SHCreateMemStream`), macOS **`WKWebView`** (`WebKit.framework`), Linux X11 **`WebKitGTK`** (optional runtime probe), plus `platform-web` DOM **`<iframe>`**. `NativeViewWidget` syncs snapped bounds, clip regions, and modal occlusion synchronously on `commit()`, promoting menus/popups to `PopupSurface`s and preempting host accelerators.
2. **`ExternalSurface` OSR (Scene-Composited Rendering)**: Renders external frames directly as `Scene` nodes (`ExternalSurfaceId`) with zero airspace restrictions—compatible with `RoundedRectClip`, `OpticalGlassSpec`, in-window modals, Live Web Mirroring, and Spout2. `ExternalSurfaceChannel` accepts zero-heap-copy CPU dirty-rect buffers (`MemorySegment.ofBuffer(ByteBuffer)` + `PET_POPUP` `<select>` overlays) or zero-copy GPU shared handles (`SharedTextureImportCapability`); `OsrWebViewHost` bridges pointer/wheel/key/cursor and `TextInputClient` native IME.
3. **Optional JVM-Only JCEF / JBR Bridge (`:oruto-webview-jcef`, *Planned*)**: Connects **JetBrains Runtime (JBR)**'s built-in `jcef` module, **`jcefmaven`** (`jcef.api` + `jcefmaven`), or classpath/fat-JAR builds into `ExternalSurface` OSR **without Oruto distributing CEF binaries**. Strictly isolated outside the `java.desktop`-free and zero-reflection core guardrail set, it uses zero-side-effect dynamic `Module.addReads(...)` + `Proxy` + cached `MethodHandle` bindings (zero compile-time JCEF JAR dependencies, zero `--add-reads` CLI flags, injectable `CefClient` for CEF's single-`CefApp` rule, and macOS AWT/AppKit probing protection).

---

## 9. Semantics, Browser Presentation, Live Mirroring, and DevTools

- **Unified Semantics & Testing (`oruto-test`)**: Lazily activated semantic tree & action bus (zero cost when unsubscribed) powering Win32 UIA, macOS `NSAccessibility`, Linux D-Bus `AT-SPI2`, and browser ARIA overlays, alongside deterministic coordinate-free testing (`VirtualOutputHost`, `VirtualControllerCapability`, virtual clocks, golden CPU snapshots).
- **Browser-Presented JVM (`platform-web`) & Opt-In Native Web Mirroring**: Pure-Java `ServerSocketChannel` (TCP loopback `127.0.0.1` ephemeral port or Unix Domain Socket) HTTP/1.1 + RFC 6455 WebSocket transport with one-time auth tokens and `Origin` checks. Supports a three-tier presentation ladder: **WebGPU** (`oruto-shader` WGSL) → **WebGL2** (`oruto-shader` ESSL 300) → **Dirty-Tile Raster PNG**, sharing one binary `gpu_batch` command protocol and resident browser atlases (including mixed WebGPU+WebGL2 viewer broadcast). Any native desktop window can also attach opt-in **Live Web Mirroring** (`WebMirrorEndpoint` + `MirroringSurfacePresenter`): **0 GPU readback**, **0 overhead when unobserved**, independent `SlowConsumerChannel` & `ResourceLifecycleTracker` leases, separate **`OBSERVE_ONLY`** vs. **`INTERACTIVE`** tokens, host geometric authority (Fit/Letterbox), isolated remote `pointerId` namespace, and `NativeViewHost` placeholders.
- **DevTools & Hot Reload (`oruto-devtools`)**: Optional `F12` / `Alt+Shift+D` live inspector (tree/bounds picker, dirty-tile flashing, signal provenance, locale/writing-mode/RTL/slow-mo simulators) and reflection-free `HotReloadCoordinator` (compatible with JBR DCEVM class redefinition).

---

## 10. Current Status, Budgets, and Roadmap

### 10.1 Implementation Matrix

| Area | Status | Key Modules |
| :--- | :--- | :--- |
| Core runtime, signals, layout, animations, Spectrum 2 controls, pickers, `CommandPalette`, `Autocomplete`, dynamic `Tabs`, DnD, `VirtualTable` pinning/editing, `WindowManager`, `WindowInitialPlacement` | **Implemented** | `base`, `spi`, `core`, `widgets` |
| Pure-Java fonts (glyf/CFF/Variable/COLR/WOFF2/subsetting), Unicode shaping, Mongolian/RTL, image SPI | **Implemented** | `font`, `text`, `image` |
| Scene graph, CPU tile rasterizer, pure-Java Shader IR (`SPIR-V`/`HLSL`/`MSL`/`WGSL`/`GLSL 330`/`ESSL 300`), GPU renderer (`D3D11`/`Vulkan`/`Metal`/`OpenGL 3.3`/`GLES 3.0`), hardware Z-buffered 3D (`Gpu3dCapability`, `Oruto3dShaders`) | **Implemented** | `scene`, `shader`, `render-cpu`, `render-gpu`, `gpu-*` |
| Pure-Java vector PDF printing, Plotly-style interactive charts, pure-Java 3D scene graph / software Z-buffer / `Viewport3D` | **Implemented** | `print`, `charts`, `3d` |
| Native desktop hosts (Win32, macOS, Wayland+XCB+D-Bus), utilities, multi-vendor gamepads | **Implemented** | `platform-{win32,macos,xdg}` |
| Browser-presented JVM (`WebGPU -> WebGL2 -> Raster PNG` ladder) & opt-in Native Web Mirroring | **Implemented** | `platform-web` |
| Headless virtual outputs, GPU shared texture export/import, zero-`Spout.dll` Spout2 | **Implemented** | `spi`, `core`, `gpu-*`, `output-spout` |
| Hybrid composition (`NativeViewHost` & `ExternalSurface` OSR) + zero-bundle system WebViews | **Implemented** | `webview`, `webview-system` |
| DevTools, headless test harness, architecture & AOT metadata guardrails, 3-OS CI, opt-in GraalVM 25 `native-image.yml`, gallery and chat examples | **Implemented** | `devtools`, `test`, `arch-checks`, `examples/gallery`, `examples/chat` |
| Optional JCEF / JBR OSR bridge (`:oruto-webview-jcef`) | **Planned (Next)** | `webview-jcef` |
| Browser-grade typography (Section 5: `FontManager`/`mmap`, `GSUB 5–8`/`GPOS 3–8`, Indic/USE, `WOFF2`, `CBDT`/`sbix`, hinting) | **Phases 1–3, web fonts and static subsetting** | `font`, `text`, `core`, `render-*`, `platform-*` |
| Build-time localization, CLDR plurals and live locale changes | **Implemented** | `i18n`, `examples/gallery`, `examples/chat` |
| Terminal UI (`oruto-tui`), HDR / `EXACT_BYPASS` / YUV underlays, `Syphon`/`PipeWire`, `MediaSessionHost`, Tier-3 targets | **Planned / Exploratory** | Optional SPI extensions |

### 10.2 Engineering Budgets
- **Idle & Background**: `0` periodic wakeups when idle/occluded; **`0 B` framework VRAM** in `HIBERNATED` mode.
- **Steady-State Render Path**: `0 B/frame` heap allocations in hot flattening/binning/batching loops after warmup.
- **Explicit Memory Accounting**: Separately budgeted across Java heap, `mmap` font slices, bounded LRU atlases, and swapchain surfaces (`16 KiB` L1 CPU tile vs. explicit framebuffer size).

### 10.3 Tier-2 AOT & Minimal Runtime Packaging
- **Always-On Static Guardrails (`:oruto-arch-checks`)**: `AotMetadataGuardrailsTest` validates every `META-INF/native-image/org.glavo.oruto/<module>/reachability-metadata.json` schema/ABI signature/uniqueness, confirms all 11 native FFM backends declare foreign metadata, verifies classpath resources are covered by `resources` globs, and ensures `ServiceLoader` calls use constant `Class` literals with public zero-arg providers in `< 1s` on standard OpenJDK 25.
- **Regular `./gradlew check` stays fast**: Neither `./gradlew check` nor `.github/workflows/ci.yml` invokes `native-image`.
- **Opt-In GraalVM 25 Native Binary**: Run `./gradlew :examples:gallery:buildNativeImage -Poruto.native.quick=true -Poruto.native.threads=4` (or `:examples:chat:buildNativeImage`) with `GRAALVM_HOME` set, or trigger `.github/workflows/native-image.yml` manually / via `v*` release tags.
  The gallery binary is written to `examples/gallery/build/native/`. On Windows, `oruto-gallery.exe` launches without a console by default. Add `-Poruto.native.console=true` when building to see `--help` and diagnostics directly in a terminal.
  Both native image tasks accept extra options after the defaults and before `-jar`, for example `./gradlew :examples:gallery:buildNativeImage "-Poruto.native.args=-O3 -march=native"`.
  Separate options with spaces and use single or double quotes around values containing spaces, as in `"-Poruto.native.args=-Dapp.name='Oruto Gallery' -O2"`. Changing these options invalidates the task's up-to-date check.
- **Fast Local `jlink` Bundle (OpenJDK 25)**: Run `./gradlew :examples:gallery:buildJlinkImage` to build a `java.desktop`-free custom runtime (`java.base,java.net.http,jdk.management`) in seconds with launcher scripts using Oruto's compact G1 heap flags. Launch `run-oruto-gallery.bat` or `run-oruto-gallery.sh` in `examples/gallery/build/jlink/oruto-gallery/`.

### Compact desktop JVM settings

For interactive desktop launches with G1, the gallery uses
`-XX:InitialHeapSize=16m -XX:MinHeapFreeRatio=15 -XX:MaxHeapFreeRatio=35 -XX:G1PeriodicGCInterval=15000`.
These settings favor returning unused heap during idle periods while leaving the maximum heap elastic.
