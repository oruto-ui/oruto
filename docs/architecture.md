# Oruto Architecture

**Oruto** (`org.glavo.oruto`) is a pure-Java, cross-platform UI framework built on **Java 25** and **JPMS**.

---

## 1. Principles and Scope

### 1.1 Architectural Invariants

1. **Pure-Java Engine, No Bundled Native Libraries**: Font parsing, shaping, layout, image codecs, 2D/3D software rasterization, shader IR compilation, and reactive UI state are all implemented in Java. Official native backends bind system libraries directly through Java 25 FFM and never ship `.dll`, `.so`, or `.dylib` files.
2. **Strict Module Isolation (Enforced by `:oruto-arch-checks`)**:
   - **Core & SPI modules** depend only on `java.base`, avoid runtime reflection, and never touch the FFM `Linker`. Safe `MemorySegment`, `Arena`, and `ValueLayout` operations are allowed; `Linker`, `SymbolLookup`, `FunctionDescriptor`, `AddressLayout`, and `MemorySegment.reinterpret` are forbidden.
   - **Swing embedding** is isolated in the optional `oruto-platform-swing` module, the only module permitted to require `java.desktop`.
   - **Native FFM backends** bind OS libraries with checked-in GraalVM `reachability-metadata.json` while remaining free of `java.desktop` and reflection.
3. **Zero Idle Cost & Deep Hibernation**: Idle or occluded windows schedule no periodic wakeups, native listeners detach when unsubscribed, and `HIBERNATED` mode releases swapchains, atlases, and GPU devices down to **0 B** of framework VRAM.
4. **Pluggable Backends**: Primary targets are Java 25 JVM and GraalVM `native-image` AOT. Hosts, GPU backends, media/audio engines, PTYs, WebViews, shared-texture outputs, controllers, and image codecs can be wired explicitly or discovered via `ServiceLoader`.

### 1.2 Scope and Non-Goals

- **In Scope**: Reactive UI runtime, layout, typography, 2D/3D graphics, SVG, vector PDF, charts, lookless controls and themes, embedded WebViews, audio output (`oruto-audio`, `oruto-audio-system`), media playback and CLI tooling (`oruto-media`, `oruto-media-ffmpeg`), terminal UI, shared-texture output, build-time localization, DevTools, and headless testing.
- **Non-Goals**: Real-time audio DSP effect graphs, camera capture pipelines, in-process video codec engines, and out-of-process OS widget archives (Apple WidgetKit, Android RemoteViews). External libraries can integrate with Oruto via `Signal`s, `ExternalSurfaceChannel` frames, or deep links.

---

## 2. Module Topology and Platform Support

### 2.1 Layered Architecture

```text
┌─────────────────────────────────────────────────────────────────────────┐
│  Examples (common, gallery, chat, launcher, android-demo, tui-demo,     │
│            benchmark)                                                   │
├─────────────────────────────────────────────────────────────────────────┤
│  App, Controls, Themes, Charts, 3D, WebView, TUI & Tooling              │
│  (app, app-swing, app-wasm, widgets, theme-{spectrum2,material3,fluent2},│
│   charts, widgets-document, widgets-filechooser, 3d, particles, webview, │
│   tui, audio, media, media-ffmpeg, terminal, devtools)                   │
├─────────────────────────────────────────────────────────────────────────┤
│  Core UI Runtime (oruto-core: signals, layout, focus, input, animation) │
├─────────────────────────────────────────────────────────────────────────┤
│  Typography, Images, SVG & Localization (font, text, image, svg, i18n)  │
├═══════════════════[ Immutable Scene & Input Seam ]══════════════════════┤
│  Scene (oruto-scene) + Shader IR (oruto-shader) + PDF (oruto-print)     │
├───────────────────────────────────┬─────────────────────────────────────┤
│  CPU Rasterizer (oruto-render-cpu)│ GPU Batcher (oruto-render-gpu)      │
│  + opt. render-cpu-simd (Vector)  │                                     │
├───────────────────────────────────┴─────────────────────────────────────┤
│  Hosts & Backends: platform-{win32,macos,xdg,sdl3,kms,android,web,wasm} │
│    gpu-{d3d11,vulkan,metal,gl,web} | tui-native | output-spout          │
│    webview-system | audio-system | media-{mpv,system} | terminal-pty    │
│    image-system | platform-swing                                        │
│    ABI helpers (win32-abi, native-abi, macos-objc) & native-input       │
├─────────────────────────────────────────────────────────────────────────┤
│  Foundation & Portable SPIs (oruto-base, oruto-spi)                     │
└─────────────────────────────────────────────────────────────────────────┘
```

### 2.2 Module Graph and Repository Layout

`modules/` holds **74 published JPMS modules** plus `oruto-bom` (a Gradle platform BOM aligning all module versions). Verification and benchmark suites live under `internal/`. Both use flat Gradle paths such as `:oruto-core` and `:oruto-arch-checks`.

`examples/` contains `:examples:common` and six runnable applications (`gallery`, `launcher`, `chat`, `android-demo`, `tui-demo`, and `benchmark`).

```text
Core & Linker-Free (51 published modules)
  base
  i18n                (standalone; build-time MF2/Fluent codegen + CLDR 48 plurals)
  spi                 ──► base
  font                ──► base
  image               ──► base                           (pure contracts & ImageCodecRegistry SPI)
  image-png           ──► image                          (pure-Java PNG Third Edition + APNG codec)
  image-qoi           ──► image                          (pure-Java QOI codec)
  image-jpeg          ──► image                          (pure-Java JPEG + EXIF + Ultra HDR gain map)
  text                ──► base, font
  scene               ──► base, spi                      (shared resource, stats & renderer SPIs)
  svg                 ──► base, scene
  shader              (standalone; pure-Java shader IR, bundles & target codegen)
  print               ──► base, font, scene
  render-cpu          ──► scene                          (provides SoftwareRendererProvider)
  render-cpu-simd     ──► render-cpu, jdk.incubator.vector (optional TileKernelProvider SIMD fast path)
  render-gpu          ──► scene, spi                     (provides GPUSceneRendererProvider)
  core                ──► base, font, text, image, scene (+ static optional svg for OpenType SVG glyphs)
  theme               ──► core                           (neutral tokens, skins, adaptive policies & Spectrum 2 baseline)
  widgets             ──► core, theme                    (lookless controls with Spectrum 2 default skins)
  widgets-svg         ──► widgets, svg
  widgets-collection  ──► widgets
  widgets-editor      ──► widgets
  widgets-document    ──► widgets, print                 (rich-text editing, pagination & PDF export)
  widgets-filechooser ──► core (+ impl theme, widgets, widgets-collection)
  widgets-osk         ──► core, theme, widgets           (non-transitive; on-screen keyboard & IME bar)
  widgets-docking     ──► widgets                        (cross-window docking workspace & state codec)
  theme-spectrum2     ──► widgets                        (7 official Spectrum 2 accents, DARKEST preset & extensions)
  theme-material3     ──► widgets (+ api image; HCT dynamic color, Expressive motion & MD3 components)
  theme-fluent2       ──► widgets                        (Fluent 2 skins, elevation borders & reactive Acrylic/Mica)
  3d                  ──► base, spi, scene, core         (JPMS: org.glavo.oruto.scene3d)
  canvas              ──► core                           (R-Tree 2D interactive canvas & minimap)
  particles           ──► core                           (2D particle simulation & batched mesh drawing)
  charts              ──► base, scene, text, core, theme
  charts-3d           ──► charts, 3d                     (JPMS: org.glavo.oruto.charts.scene3d)
  devtools            ──► core, widgets
  audio               ──► base, spi                      (audio contracts, ring buffer, WAV decoder, mixer & null fallback)
  media               ──► core, spi, image
  media-ffmpeg        ──► media                          (pure-Java, Linker-free FFmpeg/FFprobe CLI backend)
  terminal            ──► core
  webview             ──► core, spi
  test                ──► core, image (+ impl render-cpu, image-png)
  app                 ──► base, spi, font, text, image, scene, core, theme (discovers renderers via ServiceLoader)
  app-wasm            ──► core, scene, platform-wasm (+ impl app, render-cpu, render-gpu)
  android-entry       ──► (+ impl platform-android; compile-only GraalVM nativeimage)
  tui                 ──► base, spi, font, text, scene, core
  tui-widgets         ──► tui, widgets                   (TUI themes & widget skins)
  gpu-web             ──► spi
  platform-web        ──► spi, image, shader, gpu-web (+ impl image-png)
  platform-wasm       ──► spi, gpu-web                   (compile-only Web Image API)
  audio-wasm          ──► audio                            (optional Web Audio API backend; WebAudioBackendProvider)
  native-input        ──► spi                            (pure-Java evdev, XKB keysym & GameControllerDB helpers)

Optional Desktop Bridges (2 published modules)
  platform-swing      ──► spi, java.desktop
  app-swing           ──► app, platform-swing

Native FFM Backends (18 published modules)
  platform-win32      ──► spi, win32-abi, native-abi, font, image (+ impl image-png)
  platform-macos      ──► spi, macos-objc, native-abi
  platform-xdg        ──► spi, native-abi, image (+ impl image-png)
  platform-sdl3       ──► spi, native-abi
  platform-kms        ──► spi, native-abi
  platform-android    ──► spi, native-abi
  gpu-d3d11           ──► spi, shader, native-abi, win32-abi
  gpu-vulkan          ──► spi, shader, native-abi, win32-abi
  gpu-metal           ──► spi, shader, macos-objc, native-abi
  gpu-gl              ──► spi, shader, native-abi, win32-abi
  tui-native          ──► tui, native-abi, win32-abi     (JPMS: org.glavo.oruto.tui.nativeio)
  output-spout        ──► spi, native-abi, win32-abi
  webview-system      ──► webview, native-abi, win32-abi, macos-objc
  media-mpv           ──► media, native-abi, win32-abi
  media-system        ──► media, native-abi, win32-abi, macos-objc
  audio-system        ──► audio, native-abi, win32-abi     (WASAPI / CoreAudio / PulseAudio-ALSA / AAudio)
  terminal-pty        ──► terminal, native-abi, win32-abi
  image-system        ──► image, native-abi, win32-abi     (WIC / ImageIO / AImageDecoder / Linux fallback)

Native ABI Helpers (3 published modules — zero restricted calls; caller-supplied binders)
  win32-abi           (Windows x86 stdcall calling convention & COM vtable helpers)
  native-abi          (foreign call adapters, binder helpers & Native Image metadata serialization)
  macos-objc          (Objective-C runtime helpers shared by AppKit, Metal & AVFoundation)

Supporting & Internal Projects
  bom                 (Gradle platform BOM)
  examples/{common,gallery,launcher,chat,android-demo,tui-demo,benchmark}
  internal/{oruto-arch-checks,oruto-benchmarks,oruto-wasm-smoke,oruto-font-conformance}
```

- **Closed Seams**: `scene`, `render-*`, and `print` consume positioned `GlyphRun`s and `FontResourceId`s without depending on `oruto-text` or `oruto-core`. Optional host and surface capabilities are discovered via type-safe `queryCapability(Class<C>)` lookups so base SPIs stay small.
- **JPMS Naming Exceptions**: `oruto-3d` (`org.glavo.oruto.scene3d`), `oruto-charts-3d` (`org.glavo.oruto.charts.scene3d`), `oruto-tui-native` (`org.glavo.oruto.tui.nativeio`), and `oruto-native-abi` (`org.glavo.oruto.nativeabi`).

### 2.3 Deployment & Shrinkability Profiles

`ModuleShrinkabilityGuardrailsTest` enforces transitive JPMS closure boundaries so applications only include the subsystems they actually use:

| Profile | Gradle Dependencies | Omitted Subsystems |
| :--- | :--- | :--- |
| **Minimal Core / Custom Canvas / HUD** | `oruto-app`, `oruto-core`, `oruto-theme`, plus `runtimeOnly(oruto-render-cpu)` or `runtimeOnly(oruto-render-gpu)` | `oruto-widgets*`, `oruto-svg`, unused renderer, `oruto-charts*`, `oruto-3d` |
| **Pure Terminal TUI** | `oruto-core`, `oruto-theme`, `oruto-tui`, `runtimeOnly(oruto-tui-native)` | `oruto-render-cpu`, `oruto-render-gpu`, `oruto-widgets*`, `oruto-svg`, `oruto-3d` |
| **CPU-Only Desktop (Haiku / 32-bit Win32 / Headless)** | `oruto-app`, optional `oruto-widgets`, `runtimeOnly(oruto-render-cpu)`, `runtimeOnly(oruto-platform-sdl3)` | `oruto-render-gpu`, `oruto-shader`, `oruto-gpu-*`, `oruto-svg`, `oruto-charts-3d`, `oruto-3d` |
| **Lean Wasm / Android Mobile** | `oruto-app-wasm` (or `oruto-app` + `oruto-platform-android`), one renderer, core `oruto-widgets` | Unused renderer, `oruto-svg`, `oruto-widgets-editor`, `oruto-widgets-collection`, `oruto-charts*` |
| **Full Desktop Studio** | Full suite (as in `:examples:gallery`) | None |

### 2.4 Platform Support Tiers

| Target Environment | Runtime Baseline | Backend Mechanism | Tier |
| :--- | :--- | :--- | :--- |
| **Windows (`x64`), Linux (`x64`/`AArch64`), macOS (`AArch64`)** | Java 25 JVM | Native FFM (`PlatformHost` × `GPUBackend`) | **Tier 1** |
| **Browser-Presented JVM (`platform-web`)** | Java 25 JVM | Pure-Java HTTP/WS (TCP/UDS; WebGPU / WebGL2 / Raster) | **Tier 1** |
| **Linux/FreeBSD Console (`platform-kms`) & Terminals (`tui`)** | Java 25 JVM | DRM/KMS (`libdrm`/GBM/EGL) and ANSI/VT cell diffing (`tui-native`) | **Tier 1** |
| **SDL3 Desktop (`platform-sdl3`)** | Java 25 JVM (Haiku, 32/64-bit Windows, Linux/BSD, macOS) | SDL 3.2+ with CPU rendering | **Tier 2** |
| **Standalone Native Binaries, BSD, Windows `ARM64`, macOS `x64`** | GraalVM 25 `native-image` / JVM | Zero-reflection FFM + `reachability-metadata.json` | **Tier 2** |
| **32-Bit & Legacy Windows / macOS Fallbacks** | Java 25 JVM (`stdcall` FFM on Win32 x86) | `oruto-win32-abi` + classic OS probes + `render-cpu` / OpenGL 3.3 WGL | **Tier 2** |
| **Android API 26+ (`arm64-v8a`, `x86_64`)** | GraalVM 25 `native-image` (`--shared`) | `platform-android` FFM (`ALooper`/`AChoreographer`/`ANativeWindow`) + `android-entry` JNI shim | **Tier 2** |
| **Browser-Local (`platform-wasm`, `app-wasm`)** | GraalVM Web Image (WasmGC + JS) | Single canvas; WebGPU, WebGL2, or CPU (Canvas 2D) | **Tier 3** *(Experimental)* |

---

## 3. Core UI Runtime, Layout, and Controls

### 3.1 Sessions, Threading, and Commit Pipeline

Each `OrutoSession` owns its UI state and resource lifetimes; sessions can share fonts and preloaded immutable images through `SharedAppAssets`, and `RenderExecutor.sharedPool` bounds presentation workers while preserving per-lane serial order.

- **Single UI Writer**: All UI mutations run serially on the OS platform thread, preventing cross-thread deadlocks with synchronous IME, accessibility, hit testing, and native child views. Heavy I/O and decoding run on virtual threads, while immutable `Scene` snapshots present inline or on an optional render thread (`RenderThreadingMode`).
- **Incremental 8-Phase Commit**: Each commit processes only affected subtrees through a guarded cycle—*Event/Async Batch → Reactive Propagation → Reconciliation → Style → Layout & Pixel Snap → Scene / Hit-Test / Semantics → Atomic Publish → Post-Commit Effects*—decoupled from `VSync`.
- **Frame Pacing & Hibernation**: Supports `ON_DEMAND_VSYNC` *(default)*, `CAPPED`, `CONTINUOUS_VSYNC`, and `UNCAPPED`, with dynamic per-monitor intervals via `Surface.compositionIntervalNanos()`. Cancellable deadlines (`DeadlineScheduler`) run independently of frame ticks. Visual `FrameTicker`s pause when `OCCLUDED`; `HIBERNATED` releases swapchains, atlases, and GPU devices (**0 B** framework VRAM).

### 3.2 Declarative Model, Reactivity, and Motion

> **Declare with short immutable widgets. React with Signals. Command with Controllers. Retain with `*Widget` nodes. Render with Snapshots.**

- **Two-Layer Naming**: Public declarative specs use concise suffix-free names (`Box`, `Flex`, `Stack`, `Grid`, `Text`, `ActionButton`, `Dialog`, `VirtualTable`, etc.), with Java 25 `record` components implementing `View`. Mutable retained nodes used by skins, custom widgets, and tests use the `*Widget` suffix (`BoxWidget`, `TextWidget`, `DialogWidget`). No monolithic `*UI` facade classes exist; `DeclarativePruningGuardrailsTest` inspects classfile constant pools to keep unused widgets prunable by Shadow JAR and `native-image`.
- **Zero-Boxing Reactive Graph**: `Component.build(cx)` executes once per mount and binds dynamic state through an intrusive doubly-linked graph of unboxed `Signal`s, `EffectScope` (with per-run LIFO cleanup, explicit `watch`, `POST_COMMIT` `postEffect`/`postWatch`, and `Signal.computedWithPrevious`), `DeferredSignal`, `OptimisticSignal`, `Suspense` / `SuspenseList`, `MountGuard`, `LatestTaskSlot`, and `Environment` snapshots. Constant props create zero subscriptions.
- **Lifecycle, Hibernation, & Portals**: `Activity` decouples mounted state preservation from active effects, tickers, and accelerators (backing bounded LRU `KeepAliveController` caches on `Switch`/`Tabs` and `NavigationStack` back stacks). `Portal` / `PortalTarget` decouple logical ownership (`Environment`, `Activity`, error boundaries) from physical layout slots.
- **Transactional Controllers**: Single-target imperative handles (`ScrollController`, `DialogController`, `PopoverController`, `SheetController`, `TextInputController`, etc.) support pre-mount calls, enforce UI-thread ownership, reject dual-mount, and hand off atomically across `WidgetHost.replace()`. Retained widget setters either mutate live via `checkMutation()` or fail fast after mount via `checkBeforeMount()`.
- **Styling & Compositor Motion**: `Widget` resolves sparse styles in `Theme < Variant < Pseudo-States < Inline < Forced-Colors` order, including per-part control states. The compositor evaluates analytical springs, keyframes, tweens, and `ScrollExpression` graphs (`ScrollTransformTrack` / `ScrollOpacityTrack`) from the monotonic presentation clock without waking the UI thread, while hit testing samples the exact presented pose. `withAnimation` drives FLIP layout transitions, frozen exit overlays, and cross-tree shared-element transfers (`MovableContent`).

### 3.3 Layout, Writing Modes, and Adaptive Panes

- **Single-Pass Layout & Writing Modes**: Containers measure visible children at most once per commit using cached `IntrinsicKind` queries, baseline-aware `RelayoutBoundary` pruning, shared-edge pixel snapping, and `2×3` affine transforms. Layout decouples `Locale`, `TextDirection` (`LTR`/`RTL`), and `WritingMode` (`HORIZONTAL_TB`, `VERTICAL_LR`, `VERTICAL_RL`), transposing constraints across orthogonal axes.
- **Document & 2D Layout Primitives**: Includes CSS-style 2D `Grid` (`Fixed`/`Fr`/`Auto`/`MinMax` tracks, dense auto-flow, spanning, baselines), non-virtualized `FlowTable` (auto/fixed columns, `columnSpan`/`rowSpan`, collapsed hairline borders), `Wrap` (with `maxLines` and overflow slot), `AspectRatio`, `FractionallySizedBox`, `IndexedStack`, `ClipPath`, `SafeArea`, `ReadableStage`, `ResponsiveGrid`, `AdaptivePair`, and single-pass `ExclusionFlow` for floating obstacles and drop caps.
- **Scrolling & Virtualization**: `ScrollView`, `SliverViewport`, and virtualized collections (`VirtualList`, `VirtualGrid`, `VirtualTable`, `VirtualTree`) share `ScrollController`/`ScrollPosition` (`double` coordinates, keyed `ScrollAnchor`s), `ScrollDriver` (`ScrollPhysics`, `ScrollSnapPolicy`, `InertiaModifier`), four-phase `NestedScrollConnection`, and `AnchoredDragState`.
- **Responsive Windows & Adaptive Panes**: Windows publish physical `WindowSizeClass` (width breaks: `600`, `840`, `1200`, `1600` dp) and `WindowHeightSizeClass` (`480`, `900` dp), inherited by popups. `BreakpointSwitch.ofContext` reacts to local bounds plus environment (`InputModality`, `WritingMode`, `DisplayMedium`, `Theme`). `AdaptivePolicy.from(environment)` supplies theme-aware navigation rules (`DEFAULT`, `MATERIAL_3`, `FLUENT_2`, `SPECTRUM_2`, `APPLE_HIG`) for `AdaptiveScaffold`, `ListDetailPane`, and `InspectorPane`, integrating automatically with `WindowHostSession.pushBackHandler` so Back unwinds compact inspectors, detail views, and drawers in reverse order.

### 3.4 Controls, Directives, and Theme Architecture

- **Desktop Infrastructure & Optional Widgets**: Includes observable `UIAction`, `ShortcutOverrideEvent`, layered `InputMap` bindings, reactive `UndoStack`/`UndoGroup`, three-state `TextValidator`/`InputMask`, `SortFilterProxy`/`GroupedListProxy`, `BringIntoViewParticipant`, `EffectiveViewport`, scoped `KeyboardAccelerator`s, `Alt`-activated `AccessKey`/`KeyTip` overlays, and high-density `ButtonMatrix` controls. Heavy specialized modules—`oruto-widgets-docking`, `oruto-widgets-document`, `oruto-widgets-filechooser`, `oruto-widgets-osk`, `oruto-canvas`, and `oruto-particles`—remain strictly opt-in outside the core closure.
- **Directives, `InteractionSource`, & Universal Semantics**: Zero-wrapper `WidgetDirectives` (`clickable`, `combinedClickable`, `toggleable`, `selectable`, `autoFocus`, `clickOutside`, `longPress`, `observeSize`, `observeViewport`) pair with on-demand, zero-default-allocation `InteractionSource` / `Indication` (`Environment.INDICATION`). Any widget can register standard or custom semantic actions alongside `SemanticMergePolicy` (`MERGE_DESCENDANTS`, `CLEAR_AND_SET`) with both merged and unmerged semantic tree views.
- **Theme Architecture**:
  - **`oruto-theme` & `oruto-widgets`**: Expose design-system-neutral APIs with a cohesive **Spectrum 2 default visual baseline**, plus `Themes.darkOled()`, `Themes.ePaper()`, and high-contrast presets reactive to `DisplayCapabilities` and OS appearance (`accentColor`, `transparencyEnabled`, `dynamicScrollbars`).
  - **Optional Theme Packs**: `oruto-theme-spectrum2` adds the 7 official accents, `DARKEST` workstation palette, and `AdaptivePolicy.SPECTRUM_2`; `oruto-theme-material3` provides a pure-Java CAM16/HCT dynamic color engine, 9 scheme variants, `ImageSeedExtractor`, `M3Indication`, and MD3 components; `oruto-theme-fluent2` adds WinUI 3 skins, `Fluent2ElevationBorder`, reactive Mica/Acrylic degradation, and Fluent 2 components.

---

## 4. Typography, Rich Text, and Images

### 4.1 Fonts, Web Formats, and Subsetting (`oruto-font`, `oruto-core`)

- **Zero-Copy Font Engine**: Lock-free `MemorySegment` readers support `TTF`/`OTF`/`TTC`/`OTC`, `glyf`, `CFF`/`CFF2`, variable fonts, color fonts (`COLRv0`/`COLRv1`, `CPAL`, `CBDT`/`CBLC`, `sbix`), OpenType `BASE` 1.0/1.1 baselines, and `OS/2.fsType` permissions. `FontManager` maps faces on demand and builds grapheme-cluster fallback chains across weight, stretch, slant, and optical size.
- **OpenType SVG Glyphs**: Uses a bounded `SVG ` range directory (16 MiB decoded cap). `FontManager` tries COLR, then `SVGGlyphRenderer`, then bitmap strikes. `oruto-core` declares an optional `requires static org.glavo.oruto.svg`; when present at runtime, `OpenTypeSVGGlyphRenderer` activates automatically, sharing parsed XML across glyphs and resolving `var(--colorN)` against CPAL while keeping vector paths intact for PDF export.
- **Web Fonts & Subsetting**: Pure-Java `WOFF` and `WOFF2` decoding (internal RFC 7932 Brotli decoder, 128 MiB decoded cap) supports CSS `unicode-range` lazy loading via `FontManager.registerWebFont`. Static subsetting produces `OS/2.fsType`-compliant TrueType and CFF1 subsets for PDF export (`oruto-print`) and streaming.

### 4.2 Shaping, Micro-Typography, and Raster Quality (`oruto-text`, `oruto-render-*`)

- **Shaping & Rich Text**: Precompiled Unicode tries (UAX #9, #14, #29, #50) and OpenType `GSUB`/`GPOS`/`GDEF` cover Latin, RTL/Arabic, CJK, Traditional Mongolian (`VERTICAL_LR`, `FVS1–4`, `MVS`, `NNBSP`), Hangul, Indic/USE scripts, and color/bitmap emoji. `RichTextWidget` supports nested spans, mixed baselines (`TextBaseline`), descender-skipping underlines, ruby (`appendRuby`), upright vertical spans (`combineUpright`), and cross-line `InlineBoxStyle` backgrounds/borders (`SLICE`/`CLONE`).
- **Editorial Wrapping & Dictionaries**: `ParagraphFormat` adds `TextWrapMode` (`GREEDY`, `BALANCE`, bounded `PRETTY`), `TextAutospace.IDEOGRAPH_ALPHA_NUMERIC`, `TextSpacingTrim`, `firstLineIndent`, `wordSpacing`, `TabStops`, and `hangingPunctuation`. Pluggable `HyphenationDictionaryProvider` and `ComplexLineBreakServiceProvider` load via `ServiceLoader`, falling back to built-in English hyphenation and compact Thai/Lao/Khmer/Myanmar dictionaries.
- **Hinting & Coverage**:
  - `GlyphHintingMode.NATIVE` runs the TrueType v40 interpreter (`fpgm`/`prep`/`cvt `/`cvar`, bounded execution with graceful per-component/glyph fallback) and CFF1/CFF2 vertical stem fitting on a 26.6 device grid, while `AUTO_LIGHT` / `AUTO_VERTICAL` applies native smooth fitting for CFF and script-aware vertical fitting for TrueType.
  - CPU and GPU paths share identical device coverage masks: signed-area grayscale (with 4×4 oversampling for overlapping TrueType contours) and horizontal RGB/BGR LCD subpixel coverage (enabled up to 32 ppem below 1.5× scale when `DisplayCapabilities.resolveSubpixelLayout` permits; vertical text, WebGPU, isolated layers, and unsuitable panels fall back cleanly to grayscale).
  - Differential parity against FreeType and HarfBuzz is tracked in [oruto-font-conformance](../internal/oruto-font-conformance/README.md).

### 4.3 Pluggable Image Codecs (`oruto-image`, `oruto-image-*`)

`oruto-image` defines codec-free contracts (`PixelBuffer`, `ImageFormat`, `ImageCodecRegistry`, `GainMapComposer`, `IncrementalDecodeSession` with pixel-bomb limits and auxiliary container slices). Concrete codecs load via `ServiceLoader` or explicit AOT registration, ordered by descending priority:

- **`oruto-image-png`** *(pure Java, priority `100`)*: W3C PNG Third Edition (`mDCv`/`cLLi` HDR metadata, `pHYs`, bounded text chunks) and full APNG decode/encode.
- **`oruto-image-qoi`** *(pure Java, priority `100`)*: Lossless QOI decode/encode.
- **`oruto-image-jpeg`** *(pure Java, priority `100`)*: Baseline/progressive DCT (with 1/2, 1/4, 1/8 scaled IDCT), YCbCr/CMYK, EXIF orientation, ICC, and ISO 21496-1 / MPF Ultra HDR gain maps.
- **`oruto-image-system`** *(optional FFM, priority `-100`)*: Zero-bundle OS fallback (WIC, ImageIO, Android `AImageDecoder`, optional Linux probes) for formats such as BMP, ICO, GIF, WebP, AVIF, HEIF, and JPEG XL.

---

## 5. Graphics, Shaders, 3D, and Printing

### 5.1 Rendering, Caching, SVG, 3D, and PDF

The graphics stack (`base`, `font`, `text`, `image`, `scene`, `svg`, `shader`, `print`, `render-*`, `3d`) is widget-free and usable headlessly.

- **Two-Track 2D Pipeline**: Analytical SDF primitives (rounded boxes, borders, erf shadows, glyph runs, images, `NinePatch` expansions, indexed `TriangleMesh`es, `OpticalGlassSpec`) handle standard UI; arbitrary vector paths flatten in pure Java into 4×4 Sparse Strips with 256-level analytical AA. Both `oruto-render-cpu` (32×32 tiles, front-to-back culling, `SoftwareRegionSession` region streaming) and `oruto-render-gpu` (1× framebuffer, no 4× MSAA) share this pipeline with zero steady-state allocations and `ResourceLifecycleTracker` lease/fence coordination.
- **Fine-Grained Damage & Caching**: `DisplayList.diffDamage(...)` computes bounded multi-rectangle damage; controls support per-part invalidation (`PartDisplayListCache`). Widgets can opt into `RasterCachePolicy.STATIC_SUBTREE` for managed-heap LRU bitmap caching in `CPURenderer` (16 MiB default budget, dropped to `0 B` on `hibernate()`). Subtree snapshots expose vector-only `UIRuntime.captureSubtreeScene(...)` and pixel helpers (`snapshotWidgetPNG`) in `oruto-app`.
- **SVG, 3D, and PDF**: `oruto-svg` compiles SVG into `oruto-scene`; `oruto-3d` provides 3D math, meshes, picking, `Software3DRasterizer`, hardware Z-buffered `GPU3DSceneRenderer`, and `Viewport3D`; `oruto-print` exports vector PDF 1.7 directly from immutable scenes.

See [Software Rasterizer Performance](software-rasterizer-performance.md) for JMH suites, threading limits, and precision invariants.

### 5.2 Shader Pipeline and GPU Backends (`oruto-shader`, `oruto-gpu-*`)

- **Pure-Java Shader IR**: Built-in 2D and 3D shaders are authored once in a typed pure-Java IR (static std140/binding validation, `.orutoshader` bundles) with no external compiler binaries, emitting binary **SPIR-V 1.1/1.3**, **DXBC SM 5.0**, **HLSL SM 5.0**, **MSL**, **WGSL**, and **GLSL 330 Core / ESSL 300**.
- **Backend & Adapter Selection**: 64-bit Windows prefers D3D11 (with flip-discard, legacy DXGI, and WARP fallbacks), then Vulkan and OpenGL 3.3 Core; 32-bit Windows uses CPU or WGL OpenGL 3.3; macOS uses Metal with `CALayer`/CPU fallback; Linux/BSD use Vulkan, OpenGL 3.3, or GLES 3.0 (including GBM/EGL for `platform-kms`). `GPUAdapterInfo` exposes physical adapters independently of backend choice.
- **Runtime Switching (`oruto-app`)**: `AppContext` supports live backend and adapter switching (`switchGPU`, `switchBackend`, `switchToCPU`) synchronized behind each window's present barrier, retiring external 3D resources cleanly, rolling back automatically on failure, and propagating the selection to new windows.

### 5.3 Virtual Outputs, Shared Textures, and Color Management

- **Virtual Outputs & Shared Textures**: `VirtualOutputHost` renders headless transparent sessions to `RawFrameSink`. Symmetric `SharedTextureExportCapability` / `SharedTextureImportCapability` share GPU surfaces across D3D11 (`DXGI_SHARED_HANDLE`), Metal (`MACOS_IOSURFACE_ID`), and Vulkan (`LINUX_DMA_BUF_FD`). `:oruto-output-spout` provides a pure-Java FFM Spout2 sender on 64-bit Windows.
- **Backdrops**: Native backdrop capabilities bind Windows 11 DWM Mica/Acrylic, macOS vibrancy/glass views, and Wayland background effects.
- **Wide-Gamut & HDR Color**: `Color` tracks `ColorSpace` (`sRGB`, `Display P3`, `Rec.2020`, `EXTENDED_LINEAR_SRGB`, `PQ`, `HLG`, `OKLab`/`OKLCH`) with BT.2408, ACES Filmic, and hard-clip tone mapping, `GainMapComposer` for Ultra HDR reconstruction, and Display P3 PDF `CalRGB` export. Both renderers run color-managed FP16 pipelines (with zero-overhead SDR identity bypass), and `SwapchainColorController` promotes HDR/wide-gamut swapchains on demand across D3D11 scRGB, Metal EDR/P3, Vulkan `VK_EXT_swapchain_colorspace`, and WebGPU `rgba16float` with a 2-second demotion hysteresis timer.

---

## 6. Input, Controllers, and Focus

- **Pointers, Pen, & Pointer Lock**: Unified `PointerEvent` and `KeyEvent` streams route against versioned `HitTestSnapshot`s, arbitrated by a per-pointer Gesture Arena (Tap, DirectionalDrag, LongPress, SerialTap, Scale, drag-and-drop). Pen events preserve tip/eraser identity, pressure, tilt, twist, and relative motion. Focused windows can request unbounded relative motion through `PointerLockCapability` (used by `Viewport3D.pointerLockOnOrbit(true)`), automatically releasing on focus loss or teardown.
- **Layered Controller & Navigation Stack**:
  1. **`oruto-spi`**: Immutable `GamepadState` snapshots, `ControllerInputProfile` (deadzones, repeat timing, trigger hysteresis, scroll curve), semantic `HapticCue`s, and `ConfirmButtonPolicy.AUTO_BY_GLYPH`.
  2. **`oruto-core`**: Tree-routed `GamepadButtonEvent` / `GamepadAxisEvent` run ahead of `UINavigationEvent`, managed by `ControllerRouter` (D-pad/stick deduplication, trigger paging, synthetic release on focus loss or disconnect, sticky player slots).
  3. **`oruto-widgets` & `oruto-widgets-osk`**: `FocusEditable.EditModeTrigger` separates 1D rotary dials from 2D gamepad activation; right-stick scrolling respects scroll chaining and snap targets; `OSKHost` provides gamepad-driven on-screen keyboard entry; `WindowHostSession` hides the mouse cursor in `InputModality.GAMEPAD`, and `FocusedValues.GAMEPAD_HINTS` feeds vector `ControllerGlyph` / `GamepadPromptBar` prompts.
- **Focus Architecture**: One `FocusManager` per window validates `FocusTarget(Widget, @Nullable PartId)` against `HitTestSnapshot`, maintaining `FOCUSED`, `FOCUS_VISIBLE`, `FOCUS_WITHIN`, and `EDITED` states across `Tab` order, 2D spatial navigation, explicit `FocusNeighbors`, `VirtualFocusHost`, `FocusScopeConfig` traps/memory/inertness, `TabNavigationMode.ONCE`, auxiliary focus scopes, `FocusPolicy`, and non-activating overlays. Device-bound navigation groups let multiple controllers or rotary encoders operate independent subtrees concurrently.

---

## 7. Platform Hosts, Embedded Browsers, and Tooling

`WindowSpec` configures initial window state and size constraints; `ManagedWindow.windowState()` reports confirmed state transitions. `WakeLockCapability` issues independent `DISPLAY` and `SYSTEM` leases (automatically requested by `VideoWidget` while playing unless `keepScreenAwakeWhilePlaying(false)` is set).

### 7.1 Native Desktop, Swing, and SDL3 Hosts

- **Native Desktop (`platform-win32`, `platform-macos`, `platform-xdg`)**: Bind OS libraries directly via FFM (Win32/DWM/UIA, AppKit/Metal, Wayland/XCB/POSIX + pure-Java D-Bus for XDG Portals, SNI Tray, `UPower`, and lazy `AT-SPI2`). Every native upcall runs inside a `Throwable` barrier and drains before closing `Arena`s. See [Platform Notes & Capability Matrix](platform-notes.md) for host capabilities and caveats.
- **Swing Bridge (`oruto-platform-swing`)**: Embeds `OrutoPanel` inside existing Swing applications with shared `OrutoSwingContext` lifetimes; all UI work runs on the Swing EDT.
- **SDL3 Host (`platform-sdl3`)**: Uses the default C ABI on 32- and 64-bit JVMs (priority `70`, below dedicated desktop hosts and above KMS), providing a Haiku path and a 32-bit Windows fallback (`--platform=sdl3 --backend=cpu`). Configure library and driver selection via `sdl3.libraryPath`, `-Doruto.sdl3.library`, `ORUTO_SDL3_LIBRARY`, `sdl3.videoDriver`, `sdl3.rendererDriver`, and `sdl3.presentMode`.

### 7.2 Direct Console and Terminal Hosts (`platform-kms`, `oruto-tui`, `oruto-tui-native`)

- **Direct Console (`platform-kms`)**: Drives a full-screen DRM/KMS output on little-endian 64-bit Linux and FreeBSD (`--platform=kms`, configurable via `ORUTO_KMS_DEVICE`, `ORUTO_KMS_CONNECTOR`, `ORUTO_KMS_SCALE`) using `libdrm`, `libinput`, optional `xkbcommon`, and `libseat`, presenting `XRGB8888` dumb buffers or GBM/EGL surfaces and restoring the saved CRTC on exit.
- **Terminal UI (`oruto-tui`, `oruto-tui-native`)**: Renders scenes to terminal cell grids via ANSI/VT diffing (`TUISceneRenderer`, `VTInputParser`), backed by native POSIX termios and Win32 VT transports that restore console state on exit.

### 7.3 Embedded Browsers (`oruto-webview`, `oruto-webview-system`)

`oruto-webview` defines a `Linker`-free contract (`WebView`, `WebViewController`, `oruto://` `WebResourceHandler`, `evaluateJS`/`postMessage`) supporting two integration modes:

1. **Native Child View (`NativeViewHostCapability`)**: `:oruto-webview-system` binds Evergreen Edge **WebView2** (without bundling `WebView2Loader.dll`), macOS **`WKWebView`**, and Linux X11 **`WebKitGTK`**. Browser hosts use a sandboxed `web-iframe` engine (`postMessage` supported; `evaluateJS` rejected).
2. **Scene-Composited OSR (`ExternalSurfaceChannel`)**: Renders web frames directly into the Oruto scene without airspace limits (supporting rounded clips, glass effects, modals, Web Mirroring, and Spout2). On Windows, selecting `preferredEngineId("webview2-osr")` captures WebView2 via Windows Graphics Capture into pooled DXGI shared textures for zero-copy D3D11 sampling, falling back to cached BGRA snapshots on software or incompatible adapters.

### 7.4 Browser Presentation, Wasm, Accessibility, and Tooling

- **JVM Web Host (`platform-web`) & Live Mirroring**: Pure-Java HTTP/1.1 + WebSocket server (loopback TCP or Unix socket) with one-time tokens, `Origin` checks, optional multi-session isolation (`WebSessionHost`), and opt-in PWA delivery (`WebPWAConfig`). Presents over a **WebGPU → WebGL2 → Dirty-Region Planar+LZ4/Deflate Raster** ladder (unified Opcode 1 protocol with `CopyRect` scroll blits and parallel multi-rectangle encoding). Native windows can attach opt-in **Live Web Mirroring** (`WebMirrorEndpoint`) with zero GPU readback and zero idle cost when unobserved.
- **Browser-Local Wasm (`platform-wasm`, `app-wasm`)**: Compiles via GraalVM Web Image into a single browser canvas sharing the `gpu-web` renderer assets, with Canvas 2D software fallback, live backend switching, ARIA DOM projection, and offline PWA generation (`WasmPWACapability`). See [oruto-app-wasm README](../modules/oruto-app-wasm/README.md).
- **Accessibility, Testing, DevTools, & Localization**: A lazy semantic tree backs Win32 UIA, macOS `NSAccessibility`, Linux `AT-SPI2`, and browser ARIA overlays, paired with deterministic headless testing (`oruto-test`). `oruto-devtools` provides a live inspector (`F12` / `Alt+Shift+D`), hardware/display-medium simulation presets (`HardwareSimulationPreset`), and reflection-free `HotReloadCoordinator`. `oruto-i18n` compiles Fluent and MF2 catalogs with CLDR 48 plurals at build time (see [oruto-i18n README](../modules/oruto-i18n/README.md)).

### 7.5 Audio Output and Media Playback (`oruto-audio`, `oruto-media`)

- **Audio (`oruto-audio`, `oruto-audio-system`, `oruto-audio-wasm`)**: `oruto-audio` provides `Linker`-free audio contracts, a lock-free ring buffer, WAV decoding, mixing, and `NullAudioBackendProvider`. `oruto-audio-system` adds zero-bundle FFM backends for WASAPI, CoreAudio, PulseAudio/ALSA, and Android AAudio; `oruto-audio-wasm` registers `WebAudioBackendProvider` optionally for browser-local Wasm builds.
- **Media (`oruto-media`, `oruto-media-mpv`, `oruto-media-system`, `oruto-media-ffmpeg`)**: `MediaPlayer`, `Video`, `MediaControls`, and `MediaPlayerView` support ordered backend selection and live `switchBackend` preserving playback position:
  - **`web-video`**: Browser HTML `<video>` native view slot (plus deterministic synthetic preview in Gallery/Wasm).
  - **`oruto-media-mpv`** *(priority `200`)*: Probes system or user-supplied `libmpv` for software RGBA frames.
  - **`oruto-media-system`** *(priority `150`)*: Windows Media Foundation (D3D11 staging), macOS AVFoundation (IOSurface sharing), and Linux/FreeBSD GStreamer (`playbin`/`appsink`, excluding Android).
  - **`oruto-media-ffmpeg`**: Pure-Java, `Linker`-free `MediaToolProvider` wrapping external `ffmpeg`/`ffprobe` CLI binaries for probing and offline processing.

### 7.6 Embedded Terminals (`oruto-terminal`, `oruto-terminal-pty`)

`Terminal` embeds a VT emulator backed by `TerminalSession` (primary/alternate screens, bounded scrollback, compositor-driven cursor blink, coalesced reader updates). Transports include `ANSILogTransport` (appendable logs), `InMemoryTerminalPipe` (in-process guests such as `oruto-tui`), `DemoTerminalShell`, and opt-in `TerminalPTYProvider` (`oruto-terminal-pty`, using Windows ConPTY or POSIX PTY with `posix_spawn`).

### 7.7 Android Native Host (`platform-android`, `android-entry`, `android/oruto-android-runtime`)

Android API 26+ compiles apps into a GraalVM 25 Native Image shared library (`liboruto_app.so`) driven by a thin C11 JNI shim and `android/oruto-android-runtime`. `AndroidEventLoop` runs on a dedicated `ALooper` thread paced on demand by `AChoreographer`, rendering through Vulkan, OpenGL ES 3.0, or `ANativeWindow_lock` CPU fallback with a synchronous hibernation barrier on `surfaceDestroyed`. See [Oruto on Android](android.md).

---

## 8. Budgets, Guardrails, Packaging, and Roadmap

### 8.1 Engineering Budgets

- **Idle & Background**: `0` periodic wakeups when idle or occluded; **0 B** framework VRAM in `HIBERNATED` mode.
- **Steady-State Render Path**: `0 B/frame` heap allocations in hot flattening, binning, and batching loops after warmup.
- **Explicit Memory Accounting**: Separately bounded across Java heap, `mmap` font slices, LRU glyph/path/GPU atlases, and swapchain surfaces.

### 8.2 Guardrails, Packaging, and Runtime Tuning

- **Static Guardrails (`:oruto-arch-checks`)**: Run automatically during `./gradlew check --configuration-cache`, verifying linker-free/desktop-free isolation across 51 core modules, 7 examples, and the gallery Wasm source set; desktop bridge isolation (`oruto-platform-swing`); FFM hygiene (`invokeWithArguments`, cached downcalls, `reachability-metadata.json`) across all 21 FFM modules; constant `Class` literals for `ServiceLoader`; declarative pruning; and acronym casing.
- **GraalVM 25 Native Binary (Opt-In)**: With `GRAALVM_HOME` set (or via `.github/workflows/native-image.yml`), run:
  ```sh
  ./gradlew :examples:gallery:buildNativeImage -Poruto.native.quick=true -Poruto.native.threads=4
  ```
  Output lands under `examples/gallery/build/native/`. On Windows, binaries link as GUI subsystem executables by default (`-Poruto.native.console=true` attaches a console); pass extra flags via `-Poruto.native.args="..."`.
- **Experimental Web Image**: Requires Oracle GraalVM with Web Image (`GRAALVM_HOME` or `-Poruto.wasm.graalHome`), Binaryen's `wasm-as`, and Node.js 24+. Run `./gradlew :oruto-wasm-smoke:wasmSmoke --configuration-cache` for the headless WasmGC pixel check, or see [Gallery README](../examples/gallery/README.md) for `:examples:gallery:webDist`.
- **Local `jlink` Bundle (OpenJDK 25)**: `./gradlew :examples:gallery:buildJlinkImage` builds a `java.desktop`-free custom runtime (`java.base,java.net.http,jdk.management`) under `examples/gallery/build/jlink/oruto-gallery/`.
- **Compact Desktop JVM Flags**: Interactive gallery launches pass:
  ```text
  -XX:InitialHeapSize=16m -XX:MinHeapFreeRatio=15 -XX:MaxHeapFreeRatio=35 -XX:G1PeriodicGCInterval=15000
  ```
  returning unused heap when idle while keeping maximum heap elastic.

### 8.3 Planned and Exploratory Work

- **Optional Modules**: `:oruto-webview-jcef` (JVM-only JBR/`jcefmaven` OSR bridge, isolated outside the AOT/desktop-free set), `:oruto-remote-codec` (portable `SceneDelta` + content-addressed resource wire codec), and `:oruto-continuity` (multi-device display handoff, companion panels, and in-app input/clipboard relay; see [Multi-Device Continuity](multi-device-continuity.md)).
- **Typography**: Apple AAT support, broader language dictionaries, and continued shaping/raster parity.
- **Graphics & Output**: Layer/surface-level hardware plane and underlay offload planning (strictly unidirectional with zero GPU-to-CPU readback: DRM KMS hardware planes for planar `NV12`/`P010` YUV video and cursors, plus OS compositor sublayers such as DirectComposition overlays, Core Animation `CALayer`, and Wayland subsurfaces), pure-CPU heavy-effect acceleration (multi-level downsampled blur and optional Java Vector API SIMD fast paths with scalar fallback in `oruto-render-cpu`), opt-in lazy CPU-to-GPU hybrid presentation promotion/demotion, and macOS `Syphon` / Linux `PipeWire` shared-texture outputs.
- **Desktop & Focus**: Cross-boundary `NativeViewHostCapability` focus handoff, external-caret IME overlays, `MediaSessionHost` (SMTC / NowPlaying / MPRIS2), OS autofill/WebAuthn, and foldable `ViewportSafeGeometry`.
