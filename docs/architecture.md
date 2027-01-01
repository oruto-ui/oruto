# Oruto Architecture

**Oruto** (`org.glavo.oruto`) is a pure-Java, cross-platform, low-footprint UI framework built on **Java 25** and **JPMS**.

---

## 1. Principles and Scope

### 1.1 Architectural Invariants

1. **Pure-Java Engine, Zero Bundled Native Binaries**: Font parsing, shaping and layout, pure-Java image codec plugins, 2D/3D software rasterization, layout, shader IR compilation, and reactive UI state are pure Java. Official native backends bind system libraries directly via Java 25 FFM and never bundle `.dll`, `.so`, or `.dylib` files.
2. **Strict Module Isolation (Enforced by `:oruto-arch-checks`)**:
   - **Core & SPI modules**: Depend only on `java.base` (zero `java.desktop`), avoid runtime reflection, and stay `Linker`-free. Safe `MemorySegment`, `Arena`, and `ValueLayout` operations are allowed; `Linker`, `SymbolLookup`, `FunctionDescriptor`, `AddressLayout`, and `MemorySegment.reinterpret` are forbidden.
   - **Swing embedding** lives in the optional `oruto-platform-swing` bridge. Only this adapter exposes `java.desktop` and it has a separate `checksDesktopBridges()` guardrail.
   - **Native FFM backends**: May use FFM with canonical GraalVM `reachability-metadata.json`, while staying `java.desktop`-free and reflection-free.
3. **Zero Idle Cost & Deep Hibernation**: Zero periodic wakeups when idle or occluded; native listeners and timers detach when unsubscribed; `HIBERNATED` mode releases swapchains, atlases, and GPU devices to **0 B** framework VRAM.
4. **Pluggable Backends**: Primary targets are Java 25 JVM and GraalVM `native-image` AOT. `PlatformHost`, `GPUBackend`, `MediaBackendProvider`, `TerminalPTYProvider`, `WebViewEngineProvider`, `SharedTextureOutputProvider`, `ControllerProvider`, and `ImageCodecRegistry` swap cleanly via explicit wiring or `ServiceLoader`.

### 1.2 Scope and Non-Goals

- **In Scope**: Reactive UI runtime, layout, typography, 2D/3D graphics, SVG, vector PDF, charts, lookless controls and themes, embedded WebViews, audio output (`oruto-audio`, `oruto-audio-system`), media playback and CLI tooling (`oruto-media`, `oruto-media-ffmpeg`), terminal UI, shared-texture output, build-time localization, DevTools, and headless testing.
- **Non-Goals**: Real-time audio DSP graphs/effects, camera/capture pipelines, in-process video codec engines, and OS-restricted out-of-process widget archives (Apple WidgetKit / Android RemoteViews) belong in external libraries feeding Oruto via `Signal`s, `ExternalSurfaceChannel` frames, or deep-link commands.

---

## 2. Module Topology and Platform Support

### 2.1 Layered Architecture

```text
┌─────────────────────────────────────────────────────────────────────────┐
│  Examples (common, gallery, chat, launcher, android-demo, tui-demo,     │
│            benchmark)                                                   │
├─────────────────────────────────────────────────────────────────────────┤
│  App, Controls, Themes, Charts, 3D, WebView, TUI & Tooling              │
│  (app, app-wasm, widgets, theme-{spectrum2,material3,fluent2}, charts,  │
│   widgets-document, widgets-filechooser, 3d, particles, webview, tui,   │
│   audio, media, media-ffmpeg, terminal, devtools)                       │
├─────────────────────────────────────────────────────────────────────────┤
│  Core UI Runtime (oruto-core: signals, layout, focus, input, animation) │
├─────────────────────────────────────────────────────────────────────────┤
│  Typography, Images, SVG & Localization (font, text, image, svg, i18n)  │
├═══════════════════[ Immutable Scene & Input Seam ]══════════════════════┤
│  Scene (oruto-scene) + Shader IR (oruto-shader) + PDF (oruto-print)     │
├───────────────────────────────────┬─────────────────────────────────────┤
│  CPU Rasterizer (oruto-render-cpu)│ GPU Batcher (oruto-render-gpu)      │
├───────────────────────────────────┴─────────────────────────────────────┤
│  Hosts & Backends: platform-{win32,macos,xdg,sdl3,kms,android,web,wasm} │
│    gpu-{d3d11,vulkan,metal,gl,web} | tui-native | output-spout          │
│    webview-system | audio-system | media-{mpv,system} | terminal-pty    │
│    image-system | platform-swing                                        │
│    ABI helpers (win32-abi, native-abi, macos-objc)                      │
├─────────────────────────────────────────────────────────────────────────┤
│  Foundation & Portable SPIs (oruto-base, oruto-spi)                     │
└─────────────────────────────────────────────────────────────────────────┘
```

### 2.2 Module Graph and Repository Layout

The `modules/` directory contains 70 published JPMS modules and the Gradle BOM. Verification and benchmark tools live under `internal/`. Both directories use flat Gradle paths such as `:oruto-core` and `:oruto-arch-checks`.

The seven projects under `examples/` include the shared `:examples:common` library and six runnable applications. The benchmark app compares representative rendering workloads and also supports a headless smoke test.

```sh
./gradlew :examples:gallery:runGallery
./gradlew :examples:chat:run
./gradlew :examples:launcher:run
./gradlew :examples:android-demo:run
./gradlew :examples:tui-demo:runTuiDemo
./gradlew :examples:benchmark:run
./gradlew :examples:benchmark:benchmarkHeadlessSmoke
```

```text
Core & Linker-Free (48 published modules)
  base
  i18n             (standalone; build-time MF2/Fluent codegen + CLDR 48 plurals)
  spi              ──► base
  font             ──► base
  image            ──► base                            (pure contracts & ImageCodecRegistry SPI)
  image-png        ──► image                           (pure-Java PNG Third Edition + APNG codec)
  image-qoi        ──► image                           (pure-Java QOI codec)
  image-jpeg       ──► image                           (pure-Java JPEG + EXIF + Ultra HDR gain map codec)
  text             ──► base, font
  scene            ──► base, spi                       (shared resource, stats & renderer provider SPIs)
  svg              ──► base, scene
  shader           (standalone; pure-Java shader IR, bundles & target codegen)
  print            ──► base, font, scene
  render-cpu       ──► scene                           (provides SoftwareRendererProvider)
  render-gpu       ──► scene, spi                      (provides GPUSceneRendererProvider)
  core             ──► base, font, text, image, scene (+ static optional svg for OpenType SVG glyphs)
  theme            ──► core                            (design-system-neutral tokens, skins, adaptive policies & Spectrum 2 default baseline)
  widgets          ──► core, theme                     (lookless controls with Spectrum 2 default visual skins)
  widgets-svg      ──► widgets, svg
  widgets-collection ──► widgets
  widgets-editor   ──► widgets
  widgets-document ──► widgets, print                (rich-text editing, pagination and PDF export)
  widgets-filechooser ──► core (+ impl theme, widgets, widgets-collection; pure-Java FileChooser & FileDialogHost)
  widgets-osk      ──► core, theme, widgets (non-transitive; optional on-screen keyboard & pluggable IME bar)
  widgets-docking  ──► widgets                         (optional cross-window docking workspace & JSON state codec)
  theme-spectrum2  ──► widgets                         (full Adobe Spectrum 2 accents, DARKEST preset & extensions)
  theme-material3  ──► widgets (+ api image; HCT dynamic color, Expressive motion & 26+ MD3 components)
  theme-fluent2    ──► widgets                         (Microsoft Fluent 2 skins, elevation borders & reactive Acrylic/Mica)
  3d               ──► base, spi, scene, core            (JPMS: org.glavo.oruto.scene3d)
  canvas           ──► core                              (optional R-Tree 2D interactive canvas & minimap)
  particles        ──► core                              (2D particle simulation and batched mesh drawing)
  charts           ──► base, scene, text, core, theme
  charts-3d        ──► charts, 3d                        (JPMS: org.glavo.oruto.charts.scene3d)
  devtools         ──► core, widgets
  audio            ──► base, spi                       (audio contracts, ring buffer, WAV decoder, mixer, null fallback)
  media            ──► core, spi, image
  media-ffmpeg     ──► media                           (pure-Java, Linker-free FFmpeg/FFprobe CLI backend)
  terminal         ──► core
  webview          ──► core, spi
  test             ──► core, image (+ impl render-cpu, image-png)
  app              ──► base, spi, font, text, image, scene, core, theme (discovers renderers via ServiceLoader)
  app-wasm         ──► core, scene, platform-wasm (+ impl app, render-cpu, render-gpu)
  android-entry    ──► (+ impl platform-android; compile-only GraalVM nativeimage)
  tui              ──► base, spi, font, text, scene, core
  tui-widgets      ──► tui, widgets                      (TUI themes & widget skins)
  gpu-web          ──► spi
  platform-web     ──► spi, image, shader, gpu-web (+ impl image-png)
  platform-wasm    ──► spi, gpu-web, audio (compile-only Web Image API; provides WebAudioBackendProvider)

Examples (7 projects plus the gallery Wasm source set)
  examples/common  ──► i18n, app (+ runtime image-png, image-qoi)
  examples/chat    ──► examples/common, widgets, widgets-editor, render-cpu (+ runtime render-gpu)
  examples/launcher ──► examples/common, widgets, widgets-collection, widgets-filechooser, 3d, charts,
                        terminal, theme-spectrum2, theme-material3, theme-fluent2
  examples/android-demo ──► examples/common, widgets, widgets-editor, theme-material3, platform-android
  examples/tui-demo ──► tui-widgets (+ runtime tui-native, win32-abi)
  examples/benchmark ──► examples/common, core, widgets, widgets-collection, widgets-svg, charts,
                       3d, svg, theme-fluent2, render-cpu (+ runtime render-gpu and platform-kms)
  examples/gallery ──► app, core, i18n, widgets, widgets-svg, widgets-collection, widgets-editor,
                       widgets-osk, widgets-document, theme-spectrum2, theme-material3, theme-fluent2,
                       charts, charts-3d, 3d, particles, print, devtools, media, terminal, webview,
                       render-cpu, render-gpu, platform-web, font, text, image, image-png, image-qoi, spi
                       (+ compile-only media-mpv with a desktop runtime provider)
  gallery (wasm)   ──► gallery classes, app-wasm (compile-only Web Image API)

Optional Desktop Bridge:
  platform-swing   ──► app, java.desktop

Native FFM Backends (18 published modules)
  platform-win32   ──► spi, win32-abi, native-abi, font, image (+ impl image-png)
  platform-macos   ──► spi, macos-objc, native-abi
  platform-xdg     ──► spi, native-abi, image (+ impl image-png)
  platform-sdl3    ──► spi
  platform-kms     ──► spi, native-abi
  platform-android ──► spi, native-abi
  gpu-d3d11        ──► spi, shader, native-abi
  gpu-vulkan       ──► spi, shader, native-abi
  gpu-metal        ──► spi, shader, macos-objc, native-abi
  gpu-gl           ──► spi, shader, win32-abi
  tui-native       ──► tui, win32-abi                    (JPMS: org.glavo.oruto.tui.nativeio)
  output-spout     ──► spi
  webview-system   ──► webview
  media-mpv        ──► media, native-abi              (optional desktop gallery runtime)
  media-system     ──► media, macos-objc              (optional desktop gallery runtime)
  audio-system     ──► audio                          (optional WASAPI / CoreAudio / PulseAudio-ALSA / AAudio backend)
  terminal-pty     ──► terminal, win32-abi         (optional desktop gallery runtime)
  image-system     ──► image                       (optional WIC / ImageIO / AImageDecoder / Linux codec fallback)

Native ABI Helpers (3 published modules)
  win32-abi        (Windows x86 stdcall calling convention)
  native-abi       (foreign call adapters and Native Image metadata serialization)
  macos-objc       (Objective-C runtime shared by AppKit, Metal and AVFoundation)

Supporting & Internal Projects
  bom              (Gradle platform BOM aligning all published modules)
  internal/oruto-arch-checks, internal/oruto-benchmarks, internal/oruto-wasm-smoke, internal/oruto-font-conformance
```

- **Closed Seams**: `scene`, `render-*`, and `print` consume positioned `GlyphRun`s and `FontResourceId`s without depending on `oruto-text` or `oruto-core`. Optional host and surface extensions are exposed via type-safe `queryCapability(Class<C>)` lookups so base SPIs stay minimal.
- **JPMS naming exceptions** include `oruto-3d` (`org.glavo.oruto.scene3d`), `oruto-charts-3d` (`org.glavo.oruto.charts.scene3d`), `oruto-tui-native` (`org.glavo.oruto.tui.nativeio`), and `oruto-native-abi` (`org.glavo.oruto.nativeabi`).

### 2.3 Deployment & Shrinkability Profiles

`ModuleShrinkabilityGuardrailsTest` enforces transitive JPMS closure boundaries so applications only ship the modules they need:

| Profile | Gradle Dependencies | Omitted Heavy Subsystems |
| :--- | :--- | :--- |
| **Minimal Core / Custom Canvas / Embedded HUD** | `oruto-app`, `oruto-core`, `oruto-theme`, plus `runtimeOnly(oruto-render-cpu)` or `runtimeOnly(oruto-render-gpu)` | `oruto-widgets*`, `oruto-svg`, unused renderer, `oruto-charts*`, `oruto-3d` |
| **Pure Terminal TUI** | `oruto-core`, `oruto-theme`, `oruto-tui`, `runtimeOnly(oruto-tui-native)` | `oruto-render-cpu`, `oruto-render-gpu`, `oruto-widgets*`, `oruto-svg`, `oruto-3d` |
| **Lightweight CPU-Only Desktop (Haiku / 32-bit Windows / Headless)** | `oruto-app`, `oruto-widgets` (optional), `runtimeOnly(oruto-render-cpu)`, `runtimeOnly(oruto-platform-sdl3)` | `oruto-render-gpu`, `oruto-shader`, `oruto-gpu-*`, `oruto-svg`, `oruto-charts-3d`, `oruto-3d` |
| **Lean Wasm / Android Mobile** | `oruto-app-wasm` (or `oruto-app` + `oruto-platform-android`), selected renderer (`oruto-render-gpu` or `oruto-render-cpu`), core `oruto-widgets` | Unused renderer, `oruto-svg`, `oruto-widgets-editor`, `oruto-widgets-collection`, `oruto-charts*` |
| **Full Desktop Studio (Gallery)** | Full suite (`oruto-app`, `oruto-widgets*`, `oruto-charts*`, `oruto-3d`, `oruto-particles`, `oruto-render-cpu`, `oruto-render-gpu`, themes, media, webview, terminal, devtools) | None |

### 2.4 Platform Support Tiers

| Target Environment | Runtime Baseline | Backend Mechanism | Tier |
| :--- | :--- | :--- | :--- |
| **Windows (`x64`), Linux (`x64`/`AArch64`), macOS (`AArch64`)** | Java 25 JVM | Native FFM (`PlatformHost` × `GPUBackend`) | **Tier 1** |
| **Browser-Presented JVM (`platform-web`)** | Java 25 JVM | Pure-Java HTTP/WS (TCP/UDS; WebGPU / WebGL2 / Raster) | **Tier 1** |
| **SDL3 desktop (`platform-sdl3`)** | Java 25 JVM on Haiku, Windows (including 32-bit JVMs with the default C ABI), Linux/BSD and macOS | SDL 3.2+ with CPU rendering | **Tier 2** *(Optional native host)* |
| **Linux/FreeBSD Console (`platform-kms`) & Terminals (`tui`)** | Java 25 JVM | DRM/KMS (`libdrm`/GBM/EGL) and ANSI/VT cell-diff (`tui-native`) | **Tier 1** |
| **Standalone Native Binaries, BSD, Windows `ARM64`, macOS `x64`** | GraalVM 25 `native-image` / JVM | Zero-reflection FFM + `reachability-metadata.json` | **Tier 2** |
| **32-Bit & Older Desktop Windows / macOS Fallbacks** | Java 25 JVM (`stdcall` FFM on Win32 x86) | `oruto-win32-abi` + classic OS API probes + `render-cpu` / OpenGL 3.3 WGL | **Tier 2** |
| **Android API 26+ (`arm64-v8a`, `x86_64`)** | GraalVM 25 `native-image` (`--shared`) | `platform-android` FFM (`ALooper`/`AChoreographer`/`ANativeWindow`) + `android-entry` JNI shim | **Tier 2** |
| **Browser-Local (`platform-wasm`, `app-wasm`)** | GraalVM Web Image (WasmGC + JS) | Single canvas; WebGPU, WebGL2, or CPU (Canvas 2D) | **Tier 3** *(Experimental)* |

---

## 3. Core UI Runtime, Layout, and Controls

A window publishes `WindowSizeClass` and `WindowHeightSizeClass` before mounting the root. Width thresholds are 600, 840, 1200 and 1600 logical pixels. Height thresholds are 480 and 900. These classes follow the physical axes even in vertical writing modes. Resizing within a class only changes layout unless another environment value changes. Popups inherit the owner's classes.

Use `SafeArea` to consume selected system insets once, `ReadableStage` to limit reading width, `Wrap` for flowing runs, `ResponsiveGrid` for equal tracks and `AdaptivePair` for two retained panes. They follow logical writing axes and measure each child at most once per pass. Intrinsic queries can supply preferred sizes before that measurement.

Use `BreakpointSwitch.ofContext` for structural changes. Its `AdaptiveContext` combines local width and height with the inherited environment, including `InputModality`, `WritingMode`, text direction and `DisplayMedium`. An unbounded axis uses the last finite local extent, then the viewport or a representative window class size. The switch seeds its first branch at mount and observes signals read by the classifier, including a dynamic `Theme`. It reconciles changed keys after layout. Keep shared state outside replaceable branches.

Each `OrutoSession` owns its UI state and resource lifetime. Sessions may share fonts and immutable image preloads through `SharedAppAssets`, which must outlive them. `RenderExecutor.sharedPool` bounds the number of presentation workers while preserving serial order for each lane. A host can close one session while others continue rendering.

- **Threading & Incremental Commit Pipeline**: A single serial UI writer runs on the OS platform thread to avoid cross-thread deadlocks on synchronous IME, accessibility, hit-testing, and `NativeViewHostCapability` updates. Immutable `Scene` snapshots present inline or on an optional render thread (`RenderThreadingMode`), while heavy I/O and decoding use virtual threads. Each commit runs through a guarded 8-phase cycle (`Event/Async Batch` → `Reactive Propagation` → `Reconciliation` → `Style` → `Layout & Pixel Snap` → `Scene / Hit-Test / Semantics` → `Atomic Publish` → `Post-Commit Effects`) incrementally over affected widget subtrees, independently of `VSync`.
- **Frame Pacing, Deadlines & Lifecycle**: Supports `ON_DEMAND_VSYNC` *(default)*, `CAPPED`, `CONTINUOUS_VSYNC`, and `UNCAPPED`, with dynamic per-monitor composition pacing via `Surface.compositionIntervalNanos()` derived from `DisplayCapabilities` refresh rates. Cancellable UI deadlines (`DeadlineScheduler`) run independently of animation frames. Visual `FrameTicker`s pause when `OCCLUDED`; `HIBERNATED` releases swapchains, atlases, and GPU devices (**0 B** framework VRAM).
- **Reactivity, Lifecycle, Styling & Animations**: `Component.build(cx)` runs once per mount and binds dynamic state via an intrusive zero-map doubly-linked reactive graph of unboxed push-pull `Signal`s, `EffectScope` (with per-run LIFO cleanup, explicit `watch`, `POST_COMMIT` `postEffect`/`postWatch`, and `Signal.computedWithPrevious`), `DeferredSignal`, `OptimisticSignal`, `Suspense` / `SuspenseList`, `MountGuard`, `LatestTaskSlot`, and retained `Environment` snapshots. `Activity` / `ActivityWidget` decouples mounted state preservation from active effects, tickers, and accelerators (backing bounded LRU `KeepAliveController` caches on `Switch` and `Tabs`, plus `NavigationStack` back stacks), while declarative `Portal` / `PortalTarget` decouples logical ownership (`Environment`, `Activity` hibernation, error boundaries) from physical layout slots. `Widget` stores styles sparsely, resolving `Theme < Variant < Pseudo-States < Inline < Forced-Colors`, including state-dependent styling of individual control parts. The compositor evaluates analytical springs, keyframes and tweens from the monotonic presentation clock. Eligible style opacity and transform transitions run independently of UI commits. Hit testing uses the presented transform and clip samples.
- **Declarative motion** groups changes under `withAnimation`. FLIP projects the prior visual bounds onto the new layout and animates back to identity. Interruptions retain position and velocity. Exit transitions keep only a frozen scene fragment with its resource leases. One deadline retires the earliest expired overlay. Cross-tree shared elements can pair a source snapshot with a new mount or fly the original `MovableContent` between containers.
- **Layout, Writing Modes & Scrolling**: Containers measure visible children once per commit with cached `IntrinsicKind` queries through `IntrinsicContext`, baseline-aware `RelayoutBoundary` pruning, shared-edge pixel snapping, and `2×3` affine transforms. Layout decouples `Locale`, `TextDirection` (`LTR`/`RTL`), and `WritingMode` (`HORIZONTAL_TB`, `VERTICAL_LR`, `VERTICAL_RL`), transposing constraints across orthogonal boundaries. `ScrollView` and virtualized collections (`VirtualList`, `VirtualGrid`, `VirtualTable`, `VirtualTree`) share unified `ScrollController`/`ScrollPosition` state with `double` scroll coordinates and keyed `ScrollAnchor`s. `ScrollDriver` applies `ScrollPhysics` and `ScrollSnapPolicy` across these viewports. Declarative `SliverViewport` composes `SliverBox`, `SliverList`, `SliverGrid`, `SliverHeader`, and `SliverSection` under one scroll position.
- **Gesture Arena**: Per-pointer arbitration coordinates Tap, DirectionalDrag, LongPress, SerialTap, Scale and drag-and-drop. Exclusive captures protect direct manipulation. Winning gestures cancel interruptible presses. Mount identity and surface generation guard deferred callbacks.
- **Professional Desktop Infrastructure & Optional Modules**: First-class observable `UIAction` synchronizes `ActionButton`, `Menu`, `CommandBar`, `CommandPalette`, and `AppMenuItem` (with `AppMenuRole` relocation on macOS via internal `MacOSMenuRelocator`), and bridges into semantic command dispatch via `UIAction.bindToCommandRegistry(CommandRegistry, EffectScope)`. `ShortcutOverrideEvent` lets focused controls (including `TerminalWidget`) preempt window-scoped shortcuts alongside `AcceleratorConflictPolicy`. Layered `InputMap` keybinding tables drive `TextInput`, `TextEditorWidget` (Standard/macOS/Emacs presets), `FormControl`, `SliderWidget`, `ButtonMatrixWidget`, and `PopupChoice`. `org.glavo.oruto.core.undo` supplies reactive `UndoCommand`/`UndoStack`/`UndoGroup` (integrated into `TextInput` with edit coalescing and password exemption, `TextEditorWidget` / `PieceTableDocument`, `FocusedValues` switching, and `UndoActions`). Form controls add three-state `TextValidator` / `InputMask` (IME-safe with blur fixup) and `NumberField` `WheelFocusPolicy.STRONG_FOCUS` / `adaptiveStep`, paired with `SortFilterProxy` and `GroupedListProxy` in `oruto-widgets-collection`. Optional isolated modules `oruto-widgets-docking` (immutable `DockLayout`, `MovableContent` cross-window tear-off, zero-reflection `DockStateCodec` with multi-monitor clamping) and `oruto-canvas` (`oruto-core`-only R-Tree `SpatialIndex`, LOD, `ignoreTransform`, multi-viewport `CanvasView` & `CanvasMinimap`) stay strictly excluded from core/app/widgets closures via `ModuleShrinkabilityGuardrailsTest`.
- **Compositor Scroll Expressions & Inertia (`oruto-scene`, `oruto-core`)**: Strongly-typed, reflection-free `ScrollExpression` graphs drive `ScrollTransformTrack` and `ScrollOpacityTrack` directly inside `EvaluatedPose.sample(scene, now)` with zero idle frame wakeups and synchronized hit testing, backing `Widget.scrollDriven*` and `ParallaxBox`. `InertiaModifier` hooks directly into `ScrollDriver` to customize fling endpoints and spring settle curves.
- **Document editing and particles** are optional modules. `oruto-widgets-document` provides `RichDocumentEditor`, structured edits through `DocumentTransaction`, HTML clipboard support, pagination and PDF export. `oruto-particles` provides a `ParticleLayer` that draws a `ParticleSystemController` simulation as a single `TriangleMesh`.
- **Tree Protocols, Keyboard Discovery & Lookless Controls**: Containers implement `BringIntoViewParticipant` to handle bubbling `BringIntoViewEvent` requests from focused widgets. Opt-in `EffectiveViewport` snapshots report clipped visibility to subscribers such as `VideoWidget.pauseWhenOffscreen`. Structured `KeyboardAccelerator` declarations unify scoped routing, tooltips, menu labels, and `SemanticNode.acceleratorKey()`, paired with `Alt`-activated `AccessKey` / `KeyTip` overlays (also rendered in `oruto-tui`). `oruto-widgets` adds `CommandBar` / `CommandBarFlyout`, `TeachingTip`, `Tabs` anti-misclick close-width lock and sliding pill indicator, `NumberField` `BigDecimal` arithmetic evaluation, `ButtonMatrix` / `ButtonMatrixWidget` (high-density single-`Control` `SubPart` grid with row width weights, `SEPARATED`/`CONNECTED` styles, `NONE`/`SINGLE`/`MULTIPLE` selection, hold-to-repeat, and per-cell `PartDisplayListCache` partial invalidation), and top-level unclipped dual-ring focus visuals with owner-subtree theme inheritance for native popups.
- **Interactive Directives, `InteractionSource` & Universal Semantics**: Zero-wrapper `WidgetDirective`s in `WidgetDirectives` provide `clickable`, `combinedClickable`, `toggleable`, `triStateToggleable`, `selectable`, `autoFocus`, `clickOutside`, `longPress`, `observeSize`, and `observeViewport`, paired with `Widget.onSlotRecycle` for virtual slot state reset. `org.glavo.oruto.core.interaction` introduces on-demand, zero-default-allocation synchronous `InteractionSource` / `MutableInteractionSource` (`PressInteraction`, `HoverInteraction`, `FocusInteraction`, `DragInteraction` with optional `PartId` scoping and same-frame down+up integrity) and theme-neutral `Indication` (`Environment.INDICATION`), while `PseudoState`-only skins remain allocation-free. Any `Widget` can register standard (`SemanticActionHandler`, `CLICK`, `LONG_CLICK`, `CUSTOM`) and custom (`SemanticCustomAction`) semantic actions alongside `SemanticMergePolicy` (`MERGE_DESCENDANTS`, `CLEAR_AND_SET`), with merged (AT default) and unmerged (`SemanticsBus.unmergedNodes()`) tree views.
- Optional `oruto-widgets-osk` provides a theme-aware on-screen keyboard (`OSKKeyboard`, `OSKHost`, `OSKLayouts`, `OSKTriggerPolicy`) built on `ButtonMatrixWidget` (non-transitive `widgets` dependency) with a pluggable `OSKInputMethodEngine` candidate bar, gamepad/rotary navigation, and e-paper awareness. Optional `oruto-widgets-filechooser` provides an async virtual-thread `FileChooser` (`FileSystemSource`, `LocalFileSystemSource.rooted(jailRoot)`) and `FileDialogHost` (`FileDialogPolicy.NATIVE_WITH_FALLBACK` / `BUILT_IN`) implementing `FileDialogCapability` for DRM/KMS, TUI, and cross-platform consistency.
- **Theme Architecture (Spectrum 2 Default Baseline + Optional Full Design-System Modules)**:
  - `oruto-theme` and `oruto-widgets` keep public APIs design-system-neutral while following a **Spectrum 2 default visual baseline** so applications look cohesive out of the box without pulling extra theme modules. `Themes` provides Light, Dark, High-Contrast, `Themes.darkOled()`, and `Themes.ePaper()` presets reactive to `DisplayCapabilities` (`DisplayMedium.STANDARD`, `OLED`, `E_PAPER`). `Theme` supports typed immutable extensions (`extension`, `withExtension`), custom appearance resolvers (`withAppearanceResolver`), and `Environment.INDICATION`, paired with cross-platform `SystemAppearance.accentColor`, `transparencyEnabled`, `dynamicScrollbars`, and corresponding `Environment` keys.
  - `oruto-theme-spectrum2` is the full Adobe Spectrum 2 extension pack supplying the 7 official `Spectrum2Accent` ramps, `Spectrum2Appearance.DARKEST` workstation preset, `AdaptivePolicy.SPECTRUM_2`, and Spectrum 2-specific controls/customizations beyond the neutral default baseline.
  - `oruto-theme-material3` provides a pure-Java CAM16/HCT dynamic color engine, 9 official MD3 scheme variants, `ImageSeedExtractor`, 46-role color tokens, shape/type/elevation/motion scales, 21 MD3 control skin registrations, unified `M3Indication` (`M3StateLayer` / `M3Ripple`), and 26 declarative components including `M3AdaptiveNavigationScaffold`, `M3Dialog`, `M3Text`, and gesture-driven `M3BottomSheet`.
  - Optional `oruto-theme-fluent2` delivers Light/Dark/High-Contrast and dynamic-accent themes with `AdaptivePolicy.FLUENT_2`, the full 20-control skin suite, 1px top-light gradient `Fluent2ElevationBorder` strokes, reactive `Fluent2Surface` (under `.component`) / `Fluent2Acrylic` (Mica/Acrylic live auto-degradation on unfocused, battery-saver, or disabled-transparency states), 8-step `Fluent2TypeScale` / `Fluent2Text`, and WinUI 3 declarative components (`Fluent2Card`, `Fluent2SettingsCard`, `Fluent2InfoBar`, `Fluent2Expander`, `Fluent2NavItem`).

#### Adaptive navigation and panes

`AdaptivePolicy.from(environment)` reads the active theme's navigation rules, pane thresholds and widths. A theme can attach a policy through `Theme.withExtension`. The built-in presets are `DEFAULT`, `MATERIAL_3`, `FLUENT_2`, `SPECTRUM_2` and `APPLE_HIG`. Material 3, Fluent 2 and Spectrum 2 install their presets automatically.

- `AdaptiveScaffold` presents destinations in a `BOTTOM_BAR`, `DRAWER`, `TOP_BAR`, `RAIL` or `SIDEBAR`. A context resolver takes precedence over a window class resolver, explicit breakpoints and the theme, in that order. Use `navigationBuilder` to render the active `AdaptiveNavigationSlot` with custom controls. The shell manages drawer visibility and safe insets.
- `ListDetailPane` displays a list or its selected detail on narrow screens and both on wide screens. It retains the split ratio when the panes collapse.
- `InspectorPane` adds a fixed or resizable supporting pane at logical start or end. A closed inspector reserves no space. In compact layouts it opens as a modal drawer or bottom sheet.

For a one-, two- or three-pane layout, build a `ListDetailPane` inside the scaffold and wrap the detail content in an `InspectorPane`. Each pane responds to its own space. `WindowHostSession.pushBackHandler` offers Back in reverse registration order. Adaptive drawers participate in this stack so Back closes the compact inspector, returns to the list, then closes an open navigation drawer before reaching the app. A docked inspector leaves Back untouched. Ordinary popups and overlays retain their dismissal priority.

---

## 4. Typography, Rich Text, and Images

### 4.1 Fonts, Web Formats, and Subsetting (`oruto-font`, `oruto-core`)

- **Zero-Copy Font Engine**: Lock-free readers over immutable `MemorySegment` views handle `TTF`/`OTF`/`TTC`/`OTC`, `glyf`, `CFF`/`CFF2`, variable fonts, color fonts (`COLRv0`/`COLRv1`, `CPAL`, `CBDT`/`CBLC`, `sbix`), and `OS/2.fsType` checks. `FontManager` maps files on demand, caches directory metadata, matches width/slant/weight (`FONT_STRETCH`, `FONT_OPTICAL_SIZING`, `FONT_SYNTHESIS`), and builds grapheme-cluster fallback chains with system font links.
- **OpenType SVG artwork** uses a bounded `SVG ` range directory with optional gzip compression (16 MiB decoded limit per document). `FontManager` tries COLR, then the installed `SVGGlyphRenderer`, then a bitmap strike. `oruto-core` declares a zero-reflection JPMS `requires static org.glavo.oruto.svg` optional dependency; `SVGGlyphRenderer.createDefault()` automatically activates the isolated `OpenTypeSVGGlyphRenderer` whenever `org.glavo.oruto.svg` is present at runtime and cleanly returns `null` when absent. Headless callers can still call `setSVGGlyphRenderer` to override or disable SVG rendering. The renderer shares parsed XML across glyphs, selects `#glyphN` and resolves `var(--colorN, fallback)` against CPAL and `currentColor` against the foreground. Supplying the color resolver in `PDFResources` keeps SVG paths vector-based in PDF.
- **Baseline coordinates** come from horizontal and vertical OpenType `BASE` 1.0 or 1.1 script records, with `DFLT` fallback and instance-specific variation deltas. `FontFace` returns unhinted design units.
- **Web Fonts (`WOFF`/`WOFF2`)**: Pure-Java `WOFF` and `WOFF2` decoding (internal RFC 7932 Brotli decoder adapted from Google Brotli Java 0.1.2, MIT; lazy dictionary load; 128 MiB decoded cap) supports CSS `unicode-range` lazy loading via `FontManager.registerWebFont`.
- **Static Subsetting**: Produces `OS/2.fsType`-compliant subsets at default variation coordinates for PDF export (`oruto-print`) and remote streaming (dense or retained glyph IDs for TrueType; retained slots with `endchar` replacement for CFF1; rejects bitmap-only and no-subsetting fonts).

### 4.2 Shaping, Inline Layout, and Raster Quality (`oruto-text`, `oruto-render-*`)

- **Shaping & Rich Text**: Precompiled Unicode tries (UAX #9, #14, #29, #50) and OpenType `GSUB`/`GPOS`/`GDEF` shaping cover Latin, RTL/Arabic, CJK, Traditional Mongolian (`VERTICAL_LR`, `FVS1–4`, `MVS`, `NNBSP`), Hangul, Indic/USE scripts, and color/bitmap emoji. `RichTextWidget` supports nested spans, OpenType features, mixed baselines, descender-skipping underlines, ruby (`appendRuby`), and upright vertical spans (`combineUpright`). Complex-script line breaking includes compact Thai/Lao/Khmer/Myanmar dictionaries (opt in via `TextLayoutEngine.withDefaultDictionaries()` for direct callers), soft hyphens, and pluggable `Hyphens.AUTO` hyphenation. Piece-table `TextEditor` provides IME-isolated undo and versioned `TextInputSession`s.
- **Mixed-script alignment** uses `TextLayoutConstraints.withBaseline` to select an alphabetic, ideographic, hanging, central or mathematical reference. `TextBaseline.AUTO` preserves the horizontal alphabetic and vertical central defaults when there are no matching BASE coordinates. Explicit choices can fall back to font metrics. Line extents, glyph positions and decoration anchors share the resulting displacement.
- **Outline fitting** runs at physical ppem before CPU and GPU flattening. `GlyphHintingMode.NATIVE` consults the face policy, including `gasp`. The TrueType interpreter targets v40 smooth behavior and handles `fpgm`, `prep`, `cvt `, `cvar` and glyph instructions with bounded execution. `VariationCoordinates` retains normalized axis values in the glyph cache key. Native `gvar` interpolation uses 16.16 coordinates. Layout and unhinted outlines use the F2Dot14 view. CFF1/CFF2 align stems vertically. Smooth fitting uses 16.16 scales on both axes for axis-aligned hinted glyphs. It preserves fractional stem thickness and shares placements across hint and counter masks. Endpoints and cubic controls round down to the 26.6 grid in font coordinates before Y inversion. Layout advances are unchanged. Smooth fitting uses Private DICT blue zones or the ideographic em box for LanguageGroup 1 fonts without usable zones. Strong fitting snaps stem thickness to whole pixels. `OutlineHinting.AUTO_LIGHT` and `GlyphHintingMode.AUTO_VERTICAL` select native smooth fitting for CFF and script-specific automatic fitting for TrueType. Both produce device-grid contours before rasterization. TrueType fits explicit vertices before forming quadratic midpoints. Ideographic profiles fit both axes. Alphabetic profiles use reference heights, horizontal strokes and accent clearance. Unicode coverage and OpenType substitutions select the profile, with ideographic fitting as the fallback.
- **Raster outlines** use `FontFace.emitRasterOutline` at physical ppem. Upright unhinted grayscale masks at uniform scales up to 128 ppem use 26.6 device coordinates. TrueType scales explicit points before constructing implied midpoints. The fractional pen origin is independent of the outline grid. Design outlines and layout advances keep their original precision.
- **Program fallback** discards an invalid TrueType program before emitting geometry. A missing `CALL` operand in a simple component restores its unhinted points and curve flags. The parent retains its own placement and the remaining instruction budget. Other failures restore the whole glyph.
- **Device coverage** is shared by the CPU and GPU paths. Grayscale masks integrate signed area and use 4×4 samples for marked or coincident TrueType contours. Native horizontal LCD masks sample three pixel apertures centered at −21/64, 0 and +21/64 px. The compositor consumes these channels directly. Clipped or oversized glyphs use sparse strips instead.
- **Differential testing** lives in [oruto-font-conformance](../internal/oruto-font-conformance/README.md). Its isolated LWJGL classpath compares FreeType outlines and coverage, plus HarfBuzz glyphs, clusters and positions on bundled and synthetic fonts. System font collections, named designs and external HarfBuzz test trees are opt-in. The deterministic consistency sweep exercises unchanged font data and fresh versus reused layout workspaces.
- **Raster Policy**: `configureText` enables vertical grid fitting up to 24 ppem and horizontal RGB/BGR LCD coverage up to 32 ppem below 1.5× scale, resolved safely via `DisplayCapabilities.resolveSubpixelLayout` from reported `SubpixelLayout` and panel characteristics. Isolated layers, vertical text, WebGPU, OLED/e-paper media where inappropriate, and unsupported devices fall back to grayscale; policy changes require a full repaint.

### 4.3 Pluggable Image Codecs (`oruto-image`, `oruto-image-*`)

- `oruto-image` is a pure-contract, codec-free API and SPI module defining `PixelBuffer`, `ImageFormat`, `ImageHeader`, `ImageFrame`, `DecodeOptions`, `EncodeOptions`, `GainMapComposer`, `ImageCodecRegistry`, and `ImageCodecProvider` (ordered deterministically by descending `priority()` then ascending `id()`).
- Concrete codecs live in four independent plugin modules supporting both `ServiceLoader` discovery (`ImageCodecRegistry.createDefault()`) and explicit zero-`ServiceLoader` AOT registration (`ImageCodecRegistry.builder().register(...)`):
  - **`oruto-image-png`** *(pure Java, priority `100`)*: Full W3C PNG Third Edition (`mDCv`/`cLLi` HDR static metadata, `pHYs`, bounded `tEXt`/`zTXt`/`iTXt`) and complete APNG animation decode/encode.
  - **`oruto-image-qoi`** *(pure Java, priority `100`)*: Fast lossless QOI decode/encode.
  - **`oruto-image-jpeg`** *(pure Java, priority `100`)*: Baseline/progressive DCT decode (with 1/2, 1/4, 1/8 scaled IDCT), YCbCr/grayscale/CMYK conversion, baseline encode, EXIF orientation, multi-segment ICC, and ISO 21496-1 / MPF Ultra HDR gain-map extraction feeding `GainMapComposer`.
  - **`oruto-image-system`** *(optional FFM, priority `-100`)*: Zero-bundle fallback backed by Windows WIC, macOS ImageIO, Android `AImageDecoder`, and optional Linux `GdkPixbuf` loaders for formats such as BMP, ICO, GIF, WebP, AVIF, HEIF, and JPEG XL (automatically deferring to pure-Java codecs when present).
- Supports progressive `IncrementalDecodeSession` decoding, pixel-bomb limits, cancellation, and zero-copy auxiliary container slices (motion video, HDR gain maps, thumbnails, depth maps, alpha mattes). `oruto-core` resolves bitmap emoji decoders via `ImageCodecRegistry` so pure-vector and TUI builds can omit all image codecs cleanly.

---

## 5. Graphics, Shaders, 3D, and Printing

### 5.1 Rendering, SVG, 3D, and PDF

The graphics stack (`base`, `font`, `text`, `image`, `scene`, `svg`, `shader`, `print`, `render-*`, `3d`) is widget-free and usable headlessly:

- **Two-Track 2D Pipeline**: Analytical SDF primitives (rounded boxes, borders, erf shadows, glyph runs, images, indexed `TriangleMesh`es, `OpticalGlassSpec`) handle typical UI; arbitrary paths flatten in pure Java into 4×4 Sparse Strips with 256-level analytical AA, shared by `oruto-render-cpu` (32×32 tiles, front-to-back culling, `SoftwareRegionSession` region streaming with `IntDamageRegion` coalescing) and `oruto-render-gpu` (1× framebuffer, no 4× MSAA). Hot paths use primitive SOA arrays for zero steady-state frame allocations, and `ResourceLifecycleTracker` coordinates `OWNED`/`BORROWED` leases and GPU fences.
- **SVG, 3D, and PDF**: `oruto-svg` compiles SVG into `oruto-scene`; `oruto-3d` provides 3D math, meshes, picking, `Software3DRasterizer`, hardware Z-buffered `GPU3DSceneRenderer` (`GPU3DCapability`, `Oruto3DShaders`), and `Viewport3D`; `oruto-print` exports vector PDF 1.7 directly from immutable scenes.

See [Software rasterizer performance](software-rasterizer-performance.md) for JMH suites, parallelism rules, cache limits, and precision invariants.

### 5.2 Shader Pipeline and GPU Backends (`oruto-shader`, `oruto-gpu-*`)

- **Pure-Java Shader IR**: Built-in 2D and 3D shaders are authored once in a strongly-typed pure-Java IR (structured control flow, static std140/binding validation, reflection, `.orutoshader` bundles) with zero external shader compiler binaries, emitting binary **SPIR-V 1.1/1.3**, **HLSL SM 5.0**, **MSL**, **WGSL**, and **GLSL 330 Core / ESSL 300**.
- **Backend Selection & Fallbacks**: 64-bit Windows prefers D3D11 (flip-discard with sequential-flip, legacy DXGI, and WARP fallbacks), then Vulkan and OpenGL 3.3 Core; 32-bit Windows uses `render-cpu` or WGL OpenGL 3.3 Core. macOS probes Metal and falls back to `render-cpu` / `CALayer`. Linux/BSD support Vulkan, OpenGL 3.3 Core, and GLES 3.0 (including borrowed GBM/EGL displays for `platform-kms`). Backends support driver pipeline/binary caches.
- **Adapter Selection**: `GPUAdapterInfo` exposes vendor and device IDs, device kind and driver metadata. Applications can select a physical adapter independently of renderer selection. `HostEnvironmentInfo`, programmable selectors and ordered fallback chains support host, GPU, controller, codec and media choices before launch.
- **Runtime GPU & Adapter Switching (`oruto-app`)**: `AppContext` exposes `enumerateGPUAdapters()`, `activeBackendId()`, `activeBackendLabel()`, `activeGPUAdapter()`, `switchGPU(GPUAdapterInfo)`, `switchBackend(String)`, and `switchToCPU()`. Every switch executes behind each window's `WindowHostSession.runOnPresentBarrier(...)`, differentiates physical adapters by `(backendId, adapterIndex)`, releases external 3D resources for the retired `deviceGeneration`, atomically rolls back to the previous working backend (or CPU) on failure, synchronizes all open windows, and propagates the selection to newly opened secondary windows.

### 5.3 Virtual Outputs, Shared Textures, and Color

- **Virtual Outputs**: `VirtualOutputHost` runs full `WindowHostSession`s headlessly with premultiplied `Color.TRANSPARENT`, exporting deterministic frames to `RawFrameSink`.
- **Shared Textures, Backdrops, & Wide-Gamut / HDR Color**: Symmetric `SharedTextureExportCapability` and `SharedTextureImportCapability` work across D3D11 (`DXGI_SHARED_HANDLE`), Metal (`MACOS_IOSURFACE_ID`), and Vulkan (`LINUX_DMA_BUF_FD`). `:oruto-output-spout` implements a pure-Java FFM **Spout2** sender on 64-bit Windows with zero bundled `Spout.dll`. Native backdrops bind Win11 DWM Mica/Acrylic, macOS glass/vibrancy views, and Wayland background effects. `Color` preserves `ColorSpace` metadata (`sRGB`, `Display P3`, `Rec.2020`, `EXTENDED_LINEAR_SRGB`, `PQ`, `HLG`, `OKLab`/`OKLCH`) with BT.2408, ACES Filmic, and hard-clip tone/gamut mapping, `GainMapComposer` for UltraHDR / ISO 21496-1 reconstruction, Display P3 PDF `CalRGB` export, and cross-platform display color/HDR probing. Both CPU and GPU renderers run color-managed FP16 offscreen pipelines (`OUTPUT_RESOLVE` shader pass, `ColorManagementPolicy.MANAGED` / `EXACT_BYPASS`, zero-extra-pass SDR identity). `SwapchainColorCapability` promotes swapchains across D3D11 scRGB (`R16G16B16A16_FLOAT` with `sdrWhiteNits / 80` scaling), Metal (`DisplayP3` / `RGBA16Float` EDR), Vulkan (`VK_EXT_swapchain_colorspace` for scRGB, PQ10, and Display P3), and WebGPU (`display-p3` / `rgba16float` extended `toneMapping`), orchestrated on demand by `SwapchainColorController` with a 2-second one-shot demotion hysteresis deadline.

---

## 6. Input, Controllers, and Focus

Pen samples retain tip or eraser identity, normalized pressure, tilt on each axis and twist in radians through hit testing and pointer capture. Relative motion uses logical pixels and remains independent of the absolute position. Older event constructors supply neutral axes and infer pressure from the button mask.

A focused window can request unbounded mouse motion through `PointerLockCapability`. `WindowHostSession` tracks confirmation and revocation, suppresses cursor changes while locked and releases the constraint on focus loss or teardown. `Viewport3D.pointerLockOnOrbit(true)` opts into relative orbit and pan during mouse drags. Ordinary position-based dragging remains available when locking is unavailable or denied.

- **Pointers, Keyboards, & Controllers**: Unified `PointerEvent` and `KeyEvent` streams route against versioned `HitTestSnapshot`s. Oruto uses a 4-layer controller stack:
  1. **SPI State & Profiles (`oruto-spi`)**: Immutable `GamepadState` snapshots, `ControllerInputProfile` (anti-drift deadzones, modality wake threshold, hold-repeat timing, analog trigger hysteresis, scroll curve), semantic `HapticCue`s, and `ConfirmButtonPolicy.AUTO_BY_GLYPH` (resolving Nintendo east confirm vs. Xbox/PlayStation/Steam Deck south confirm via `Environment.CONFIRM_BUTTON_POLICY`).
  2. **Tree-Routed Raw Events & Router (`oruto-core`)**: Focus-chain `GamepadButtonEvent` and `GamepadAxisEvent` (supporting `preventDefault()`, used by `Viewport3DWidget` dual-stick orbit/pan/trigger zoom) run ahead of `UINavigationEvent` (`PRESSED`/`REPEAT`/`RELEASED`). `ControllerRouter` provides D-pad hold-repeat deduplicated with the left stick, trigger hysteresis (`PAGE_PREV`/`PAGE_NEXT`), synthetic neutral release on focus loss/modal blocking/disconnect, sticky zero-based player slots, and edit-mode cleanup on disconnect.
  3. **Ergonomic Control & OSK UX (`oruto-core`, `oruto-widgets`, `oruto-widgets-osk`)**: `FocusEditable.EditModeTrigger` decouples `ROTARY_ONLY` 1D dials from gamepad 2D activation (`ButtonMatrix`, `ComboBox`, `RadioGroup`, `SegmentedControl`, `Tabs`, `DatePicker`), while `ColorPicker` SV planes and `SplitPane` dividers support 2D/1D editing. Unhandled `CANCEL` routes through `WindowHostSession.dispatchBack()`. Right-stick scrolling applies a quadratic velocity curve, honors `canUserScroll()`/`scrollChaining`, and settles snap targets on neutral release. `OSKHost` defaults to `OSKGamepadTriggerMode.ON_CONFIRM`, intercepting navigation in `EventPhase.CAPTURING` while visible (D-pad cursor, `A` type/commit, `X` backspace, `Y` space, `LB`/`RB` caret or IME candidate cycling, `Start` submit & close, `B` cancel preedit or close while preserving `FOCUS_VISIBLE` on the text client).
  4. **Console Visuals (`oruto-core`, `oruto-widgets`)**: `WindowHostSession` hides the mouse cursor (`CursorShape.NONE`) in `InputModality.GAMEPAD` (configurable via `setHideCursorInGamepadMode`) and restores it on mouse movement `>= 4dp` or click. Additive `FocusedValues.GAMEPAD_HINTS` merges contextual prompts along the focus chain (innermost wins per trigger), rendered by pure-vector Lookless `ControllerGlyph` and auto-collapsing `GamepadPromptBar`. Zero-bundle, zero-idle-poll Win32 (`XInput`/`RawInput`/`GameInput`), macOS (`GameController`), Linux/BSD (`evdev`/`inotify`), and Web drivers coexist with `ServiceLoader` `ControllerProvider` overrides.
- **Focus Architecture**: A single-writer `FocusManager` per window validates `FocusTarget(Widget, @Nullable PartId)` against `HitTestSnapshot`, maintaining `FOCUSED`, `FOCUS_VISIBLE`, `FOCUS_WITHIN`, and `EDITED` states. It supports sequential `Tab` order, 2D spatial traversal, explicit `FocusNeighbors`, `FocusBoundaryPolicy` (`WRAP`/`CLAMP`/`EXIT_TO_PARENT`), `VirtualFocusHost`, automatic scroll reveal, `FocusScopeConfig` traps/memory/inertness, `MountGuard` restoration, `OverlayCapability` non-activating overlays, and IME sync. Device-bound navigation groups (`NavigationGroupId`, `NavigationInputChannel`, `RightStickBindingMode`, `DeviceMatcher`, `DeviceNavigationBindings`) allow multiple gamepads, rotary encoders, or dual-stick channels to drive independent subtrees with non-clobbering `EDITED` state and color-coded multi-ring focus overlays.

---

## 7. Platform Hosts, Embedded Browsers, and Tooling

`WindowSpec` supplies initial window state and logical client size constraints. `ManagedWindow.windowState()` reports the last state confirmed through `WindowStateCapability`. Leaving fullscreen restores the previous normal or maximized state. Attention requests and per-axis bounds depend on the window manager. Wayland does not acknowledge minimization. Browser windows support only normal and fullscreen transitions, subject to browser permission and user activation.

`WakeLockCapability` issues independent, closeable `DISPLAY` and `SYSTEM` leases. A display lease also inhibits idle system sleep. Releasing the last display lease preserves any remaining system request, and host shutdown revokes all leases. Win32 and macOS distinguish the two levels. SDL3, XDG and browser hosts use their available idle or screen inhibition mechanisms for both levels. A lease records application intent even when system policy denies the request. Video playback requests a display lease by default and releases it when playback stops or the view unmounts. Use `keepScreenAwakeWhilePlaying(false)` to opt out.

### 7.1 Native Desktop Hosts (`platform-win32`, `platform-macos`, `platform-xdg`)

- **Zero-Bundle FFM & Safety**: Binds system libraries directly on Windows, macOS, and Linux/BSD (Wayland, XCB, POSIX `poll`/`evdev`/`inotify`, plus a pure-Java D-Bus client for XDG Portals, `StatusNotifierItem`, `FileManager1`, `UPower`, and lazy `AT-SPI2`). See [Platform Notes & Capability Matrix](platform-notes.md) for host-by-host support details. Every native upcall runs inside an outer `Throwable` catch barrier and drains before closing `Arena`s.
- **Capabilities & Fallbacks**: Optional capabilities expose merged titlebars, window and application icons, multi-monitor HiDPI/topology, screen capture, window placement and non-activating overlays, `WindowFrameStyleCapability` (Win11 DWM corner preferences, border colors, and dark titlebar synchronization) and `WindowPresentationMode`, backdrops, system tray, global shortcuts, file dialogs, drag-and-drop, multi-MIME clipboard, desktop launch/reveal, appearance, power state, and read-only native handles. `platform-win32` (with `oruto-win32-abi`) supports 32-bit (`stdcall`) and 64-bit layouts with classic Win32 fallbacks; `platform-macos` probes optional AppKit/WebKit/Metal APIs and falls back to `CALayer` and `NSVisualEffectView`.

The optional `oruto-platform-swing` adapter embeds an `OrutoPanel` in an existing Swing hierarchy. `OrutoSwingContext` shares an application lifetime across panels. The Swing event dispatch thread owns UI mutations, input and presentation callbacks.

- **SDL3 desktop host** (`platform-sdl3`) uses the default C ABI on both 32-bit and 64-bit JVMs. Its priority of 70 places it below the dedicated desktop hosts and above KMS. It provides a Haiku desktop path and a fallback on 32-bit Windows without a stdcall extension. Select it with `--platform=sdl3 --backend=cpu`. Supply an SDL 3.2+ library through `sdl3.libraryPath`, `-Doruto.sdl3.library` or `ORUTO_SDL3_LIBRARY`, in that order, or use the platform loader.
- SDL video, windows, popups and presentation share one platform thread. The event pump waits for native events, cross-thread work or the next deadline. CPU presentation retains BGRA pixels between updates and uses a streaming texture or a window surface. Host options include `sdl3.videoDriver`, `sdl3.rendererDriver` and `sdl3.presentMode` (`auto`, `renderer` or `surface`).
- Driver support determines availability of text input, external drops, merged captions, multi-format clipboard, file dialogs and tray menus. SDL exposes display topology, HDR headroom, appearance, power snapshots and URL launch. File reveal opens the containing directory. The gamepad subsystem starts on first enumeration or listener attachment.

### 7.2 Direct Console and Terminal Hosts (`platform-kms`, `oruto-tui`, `oruto-tui-native`)

- **Direct Console (`platform-kms`)**: Drives a single full-screen DRM/KMS output on little-endian 64-bit Linux and FreeBSD (`--platform=kms`, ranked below XDG in automatic discovery; overridable via `ORUTO_KMS_DEVICE`, `ORUTO_KMS_CONNECTOR`, and `ORUTO_KMS_SCALE`). Uses `libdrm`, `libinput`, optional `xkbcommon`, and `libseat` (when available) for VT handoff/restoration, presenting double-buffered `XRGB8888` dumb buffers or GBM/EGL surfaces and restoring the saved CRTC on teardown. Separate popup windows and live display reconfiguration are unsupported.
- **Terminal UI (`oruto-tui`, `oruto-tui-native`)**: Renders scenes to terminal cell grids via ANSI/VT diffing (`TUIPlatformHostProvider`, `TUISceneRenderer`, `VtInputParser`), backed by native POSIX termios and Win32 console VT transports that restore console state on exit or failure.

### 7.3 Embedded Browsers (`oruto-webview`, `oruto-webview-system`)

`oruto-webview` defines a `Linker`-free, `java.desktop`-free contract (`WebView` / `WebViewWidget`, `WebViewController`, in-memory `oruto://` `WebResourceHandler`, `evaluateJs`/`postMessage`, `WebViewEngineProvider`) with two composition paths:

1. **`NativeViewHostCapability` (Platform Child View)**: `:oruto-webview-system` provides Edge **WebView2** (probing Evergreen `EmbeddedBrowserWebView.dll` without bundling `WebView2Loader.dll`), macOS **`WKWebView`**, and Linux X11 **`WebKitGTK`**. Browser hosts (`platform-web`, `platform-wasm`) use the sandboxed `web-iframe` engine (supporting HTTP(S), `about:blank`, inline HTML, and `postMessage`; `evaluateJs` is rejected). `NativeViewWidget` syncs bounds, clips, and modal occlusion on `commit()`.
2. **`ExternalSurfaceChannel` OSR (Scene-Composited)**: Renders external frames as `Scene` nodes without airspace restrictions—supporting rounded clips, `OpticalGlassSpec`, modals, Live Web Mirroring, and Spout2—using zero-copy CPU dirty-rect buffers (with `PET_POPUP` overlays) or imported GPU shared textures, with `OSRWebViewHostWidget` forwarding input and native IME.

On Windows, select `WebViewConfig.builder().preferredEngineId("webview2-osr")` for scene composition.
The default `webview2` provider keeps its native child window. The offscreen provider captures the
WebView2 composition visual through Windows Graphics Capture. Each captured frame is copied on the GPU
to a pooled DXGI shared texture. A compatible D3D11 renderer samples it directly and releases its lease
after the GPU fence. Software renderers and incompatible adapters request a cached BGRA snapshot on demand.
If sharing is unavailable or all four targets are in use, capture publishes pixels for that frame.
Gallery uses the same Markdown document and message bridge in both modes.

### 7.4 Browser Presentation, Mirroring, Semantics, and Tooling

In multi-session mode each authenticated browser connection receives a separate `WebSessionHost`, event loop, viewport and capability set. Input, clipboard requests, surfaces and pending operations stay local to that connection. Disconnecting one peer closes its application on the session thread.

- **Browser Presentation (`platform-web`), PWA, & Live Mirroring**: Pure-Java `ServerSocketChannel` (loopback TCP or Unix Domain Socket) HTTP/1.1 + WebSocket server with one-time tokens, `Origin` checks, optional favicons, and opt-in `WebPWAConfig` (serving `manifest.webmanifest`, PNG/maskable icons, and a shell Service Worker without caching authenticated HTML or WebSocket traffic), using a **WebGPU** (WGSL) → **WebGL2** (ESSL 300) → **Coalesced Dirty-Region Raster PNG** ladder over a shared binary `gpu_batch` protocol. Native windows can attach opt-in **Live Web Mirroring** (`WebMirrorEndpoint` + `MirroringSurfacePresenter`) with zero GPU readback, zero idle cost when unobserved, independent `SlowConsumerChannel` leases, `OBSERVE_ONLY`/`INTERACTIVE` tokens, and `NativeViewHostCapability` placeholders.
- **Browser-Local Execution (`platform-wasm`, `app-wasm`) & Offline PWA**: Runs inline inside a single browser canvas compiled with GraalVM Web Image, sharing `gpu-web` and the browser WebGPU/WebGL2 renderer assets with `platform-web` and falling back to region-streamed Canvas 2D software frames without remounting UI state. Supports live backend switching, WebGL2 context restoration, deferred font/asset loading, IME, clipboard, sandboxed iframes, a projected ARIA DOM tree, and `WasmPWACapability` paired with `GenerateWasmPwaTask` so standard static distributions (`webDist`) work both as ordinary web pages and as installable offline PWAs. See [oruto-app-wasm README](../modules/oruto-app-wasm/README.md) and [Gallery README](../examples/gallery/README.md).
- **Semantics, Testing, DevTools, & Localization**: A lazily activated semantic tree (supporting descendant merging, `clearAndSetSemantics`, custom actions, and unmerged inspection) backs Win32 UIA, macOS `NSAccessibility`, Linux D-Bus `AT-SPI2`, and browser ARIA overlays, paired with deterministic headless testing (`oruto-test`). `oruto-devtools` adds an optional live inspector (`F12` / `Alt+Shift+D`), hardware/display-medium simulation presets (`HardwareSimulationPreset`, e.g. `320×240 RGB565 + Rotary`, `E-Paper`, `720p Gamepad`, `90° Portrait`, with non-focus-stealing virtual rotary/D-pad controls), and reflection-free `HotReloadCoordinator` (JBR DCEVM-compatible). `oruto-app` (`OrutoApp`) handles standard app bootstrap, and `oruto-i18n` compiles localization bundles with CLDR 48 plurals at build time (see [oruto-i18n README](../modules/oruto-i18n/README.md)).

### 7.5 Audio Output and Media Playback (`oruto-audio`, `oruto-media`)

`oruto-audio` provides pure-Java, `Linker`-free low-latency audio output contracts (`AudioConfig`, `AudioDeviceInfo`, `AudioBackendProvider`, `AudioOutputSession`), a lock-free ring buffer, WAV decoding, mixing, and a null fallback (`NullAudioBackendProvider`). `oruto-audio-system` supplies optional OS-native FFM output backends (Windows WASAPI, macOS CoreAudio, Linux/FreeBSD PulseAudio/ALSA, and Android AAudio), while `oruto-platform-wasm` registers `WebAudioBackendProvider`.

`MediaPlayer` owns a generation-tagged decoder session. `Video` / `VideoWidget` presents the current frame, `MediaControls` exposes a skinnable, accessible toolbar, and `MediaPlayerView` combines them. Backend selectors and ordered fallback handle unavailable or unsupported sources. `switchBackend` preserves playback intent, position and live controls.

- **Browser**: `web-video` presents an HTML video element through a native view slot. The portable Gallery and Wasm build also support a deterministic synthetic preview.
- **libmpv**: `oruto-media-mpv` (priority 200) probes a user-supplied or system installation and renders software RGBA frames. Desktop Gallery diagnostics apply a library path only after a successful probe.
- **System**: `oruto-media-system` (priority 150) uses Windows Media Foundation and D3D11 staging, macOS AVFoundation with IOSurface sharing and lazy pixel readback, or GStreamer playbin and appsink on desktop Linux and FreeBSD (excluding Android). Codec availability depends on the host. Neither desktop provider bundles native binaries.
- **FFmpeg CLI**: `oruto-media-ffmpeg` provides a pure-Java, `Linker`-free `MediaToolProvider` wrapping external `ffmpeg`/`ffprobe` binaries for offline probing and processing pipelines.

### 7.6 Embedded Terminals (`oruto-terminal`, `oruto-terminal-pty`)

`Terminal` / `TerminalWidget` embeds a terminal emulator in an Oruto application. A `TerminalSession` parses streaming VT output from a `TerminalTransport` into primary and alternate screens with bounded scrollback. The view draws visible cells, sends keyboard, mouse and IME input, and keeps the cursor blink on the compositor. Reader notifications coalesce until the UI drains its snapshot. A one-shot deadline bounds synchronized output.

`TerminalPage` launches the host system shell automatically on desktop windows and authenticated loopback JVM Web sessions (closing the PTY process when leaving the room) and falls back transparently to the offline `DemoTerminalShell` whenever a host PTY is unavailable or disabled (including browser-local Wasm and headless previews). `AnsiLogTransport` accepts log streams and `InMemoryTerminalPipe` connects an in-process guest such as `oruto-tui`. A desktop application may opt into `TerminalPTYProvider` discovery (`native-pty` uses Windows ConPTY or a POSIX pseudo-terminal with `posix_spawn` and a controlling session). Non-loopback, Unix-socket, or unauthenticated Web listeners require `--enable-local-terminal`, and mirror observers retain read-only access.

### 7.7 Android Native Host (`platform-android`, `android-entry`, `android/oruto-android-runtime`)

Android API 26+ compiles Oruto apps into a GraalVM 25 Native Image shared library (`liboruto_app.so`) driven by a thin C11 JNI shim (`android/native/src/oruto_android_jni.c`) and the standalone `android/oruto-android-runtime` Activity library. `AndroidEventLoop` runs UI commits on a dedicated `Oruto-Android-UI` `ALooper` thread with on-demand `AChoreographer` pacing (zero idle wakeups). `AndroidWindowSurface` exposes `ANDROID_NATIVE_WINDOW` for Vulkan and OpenGL ES 3.0 plus an `ANativeWindow_lock` RGBA8 CPU fallback, enforcing a synchronous hibernation barrier before `ANativeWindow_release` on `surfaceDestroyed`. See [Oruto on Android](android.md) for opt-in cross-build and emulator smoke commands.

---

## 8. Budgets, Packaging, and Roadmap

### 8.1 Engineering Budgets

- **Idle & Background**: `0` periodic wakeups when idle or occluded; **0 B** framework VRAM in `HIBERNATED` mode.
- **Steady-State Render Path**: `0 B/frame` heap allocations in hot flattening, binning, and batching loops after warmup.
- **Explicit Memory Accounting**: Separately bounded across Java heap, `mmap` font slices, LRU glyph/path/GPU atlases, and swapchain surfaces.
- **9-Patch Images & Subtree Snapshots**: `NinePatch` / `Canvas.drawNinePatch(...)` expands directly to standard `Canvas.drawImage(...)` calls (zero new `DisplayListSink` opcodes), relying on `OrutoUIShaders.safeUV()` / `sampleImage()` texel-center clamping for magnified cropped slices and declarative `Image.ninePatch(NinePatch)` / `Box.ninePatchBackground(...)`. Subtree snapshots use a two-layer API: `oruto-core` exports vector-only `UIRuntime.captureSubtreeScene(...)` (producing an origin-shifted, pose-frozen `WidgetSnapshot` reused by `DragPreview.snapshot(...)`), while `oruto-app` layers `snapshotWidget(...)`, `snapshotWidgetPNG(...)`, and `snapshotWidgetToImage(...)` over alpha-aware `SoftwareRendererProvider.renderToBuffer(...)`.
- **Opt-In Static Subtree Raster Cache**: Widgets opt in via `Widget.cacheStaticRaster(true)` / `RasterCachePolicy.STATIC_SUBTREE`, projected onto `LayerSpec` hints. `CPURenderer` caches eligible layers in a lazily allocated, managed-heap LRU bitmap cache (default 16 MiB budget, 2048px / 8 MiB entry cap, 2-frame stability threshold, grayscale text AA, bypassed for rotation/shear/non-uniform scale/HDR/wide-gamut/lenses/composition slots/external surfaces) and drops all retained storage to `0 B` on `trimScratchMemory()` / `hibernate()`.
- **Multi-Rect Damage & Sub-Control Part Caching**: `DisplayList.diffDamage(DisplayList, Consumer<Rect>)` computes fine-grained multi-rectangle diffs (with containment deduplication and bounded `DamageRegion` residual splitting so crossing hairlines or narrow updates do not explode into full-viewport repaints). Controls invalidate individual parts via `Widget.invalidatePaint(Rect)`, `Control.invalidatePaint(PartId)`, and per-part `PartDisplayListCache`, while `CartesianChart` isolates background, crosshair, tooltip, and `ModeBar` layers into independent child display lists.

### 8.2 Guardrails, Packaging, and Runtime Tuning

- **Static guardrails** run in `:oruto-arch-checks` during `./gradlew check --configuration-cache`. The linker-free checks cover 48 published modules, 7 example projects and the gallery Wasm source set. Separate checks cover the `oruto-platform-swing` desktop bridge, 18 native backends and 3 ABI helpers (`oruto-win32-abi`, `oruto-native-abi` and `oruto-macos-objc`). The FFM checks scan all 21 modules in `oruto.ffmModules` for `invokeWithArguments` and uncached downcalls. Other checks validate native backend `reachability-metadata.json` files and classpath resources and require constant `Class` literals for `ServiceLoader` calls with public zero-argument providers.
- **Opt-In GraalVM 25 Native Binary**: With `GRAALVM_HOME` set (or via `.github/workflows/native-image.yml` on dispatch / `v*` tags), run:
  ```sh
  ./gradlew :examples:gallery:buildNativeImage -Poruto.native.quick=true -Poruto.native.threads=4
  ```
  (or `:examples:chat:buildNativeImage`). Output lands under `examples/gallery/build/native/`. On Windows, `oruto-gallery.exe` links as a GUI subsystem binary by default (`-Poruto.native.console=true` attaches a console); pass extra flags via `-Poruto.native.args="..."`.
- **Experimental Web Image**: Requires Oracle GraalVM with Web Image (`GRAALVM_HOME` or `-Poruto.wasm.graalHome`), Binaryen's `wasm-as` (`PATH` or `-Poruto.wasm.binaryenBin`), and Node.js 24+. Run `./gradlew :oruto-wasm-smoke:wasmSmoke --configuration-cache` for the headless WasmGC pixel check, or see [Gallery README](../examples/gallery/README.md) for `:examples:gallery:webDist` and browser smoke tests.
- **Local `jlink` Bundle (OpenJDK 25)**: `./gradlew :examples:gallery:buildJlinkImage` creates a `java.desktop`-free custom runtime (`java.base,java.net.http,jdk.management`) under `examples/gallery/build/jlink/oruto-gallery/` with `run-oruto-gallery.{bat,sh}`.
- **Compact Desktop JVM Flags**: Interactive gallery launches (`runGallery` and `jlink` launchers) use:
  ```text
  -XX:InitialHeapSize=16m -XX:MinHeapFreeRatio=15 -XX:MaxHeapFreeRatio=35 -XX:G1PeriodicGCInterval=15000
  ```
  returning unused heap when idle while leaving the maximum heap elastic.

### 8.3 Oruto 1.0 Declarative Programming Model

Oruto 1.0 organizes UI authoring around five clear pillars using a **Flutter-style two-layer naming convention**:

> **Declare with short immutable widgets. React with Signals. Command with Controllers. Retain with `*Widget` nodes. Render with Snapshots.**

- **Clean Short Declarative Names (`WidgetSpec` / `View`)**: Primary public UI descriptions take suffix-free names (`Box`, `Flex`, `Stack`, `Grid`, `FlowTable`, `Text`, `RichText`, `TextFlow`, `Image`, `ScrollView`, `VirtualList`, `Show`, `Switch`, `ForEach`, `ActionButton`, `Dialog`, `TextField`, `VirtualTable`, `VirtualGrid`, `VirtualTree`, `TextEditor`, `TextArea`, `SVGView`, `DockWorkspace`, `CanvasView`, `CanvasMinimap`). Java 25 `record` components implement `View extends WidgetSpec`, building lazily once per mount via `build(BuildContext)` while remaining freely shareable across sibling branches.
- **Uniform `*Widget` Retained Nodes**: Low-level mutable nodes used by skins, custom widgets, and tests uniformly carry the `*Widget` suffix (`BoxWidget`, `FlexWidget`, `TextWidget`, `ActionButtonWidget`, `DialogWidget`, `TextFieldWidget`, `VirtualTableWidget`, etc.).
- **Zero-boxing reactive props** use nine infrastructure types in `org.glavo.oruto.core.spec`. They are `AbstractWidgetSpec`, `WidgetModifiers`, `WidgetDirective`, `WidgetDirectives`, `Prop`, `BooleanProp`, `IntProp`, `FloatProp` and `DoubleProp`. Constant values create zero `EffectScope` subscriptions. Dynamic values merge into a single `StyleBuilder` or synchronize during `REACTIVE_PROPAGATION` through `CoreInternalAccess.applyReactiveProp(...)`.
- **Zero Monolithic `*UI` Facades (Prunable by Construction)**: Umbrella `*UI` namespaces (`CoreUI`, `UI`, `CollectionUI`, `EditorUI`, `SVGUI`, `DockingUI`, `CanvasUI`) are permanently eliminated and banned by `DeclarativePruningGuardrailsTest` in `:oruto-arch-checks`. Using Java 25's `java.lang.classfile.ClassFile` API, CI inspects `.class` constant pools to guarantee zero sibling fan-out so Shadow JAR `minimize()` and GraalVM `native-image` prune unused widgets cleanly.
- **Transactional Controllers (`ControllerAttachment<T>`)**: Single-target imperative handles (`ScrollController`, `DialogController`, `TypedDialogController`, `PopoverController`, `SheetController`, `DisclosureController`, `TeachingTipController`, `TextInputController`, `FormattedTextController`) support safe pre-mount calls, capture `MountId` at attach time for generation-safe detach, reject concurrent dual-mount in the same active tree, enforce UI thread ownership, and hand off seamlessly across `WidgetHost.replace()` (rolling back automatically if a sibling attach fails).
- **Retained-Widget Mutability Contract**: Public setters on retained `*Widget` and `Component` subclasses never silently drop post-mount calls. Live-mutable setters invoke `checkMutation()` and propagate state/invalidation immediately; build-once setters invoke `checkBeforeMount()` and fail fast with `IllegalStateException` after attachment.

### 8.4 Web-Grade Layout and Micro-Typography

Slices 107A–107D bring modern CSS-grade document layout and editorial typography to `oruto-text` and `oruto-core` with zero new `DisplayListSink` opcodes and zero new module dependencies:

- **2D `Grid` (`oruto-core`)**: Heterogeneous CSS-grade layout container (`Grid` / `GridWidget`, `GridTrack` `Fixed`/`Fr`/`Auto`/`MinMax`/`MinMaxFr`, `GridAutoFlow` `ROW`/`COLUMN`/`ROW_DENSE`/`COLUMN_DENSE`, `GridPlacement` spanning and alignment, baseline alignment, `WritingMode`/`RTL` mirroring). Enforces strictly one `LayoutContext.layout(...)` per child.
- **Document `FlowTable` (`oruto-core`)**: Non-virtualized HTML/CSS `table-layout: auto` / `fixed` tables (`FlowTable` / `FlowTableWidget`, `FlowTableRow`, `FlowTableCell`) supporting `columnSpan`/`rowSpan`, merged single-hairline collapsed borders via `UnderlayPainter`, header/zebra/cell fills, RTL column reversal, and single-pass measurement.
- **CJK Micro-Typography & Wrapping (`oruto-text` & `oruto-core`)**: `ParagraphFormat` extends `TextLayoutConstraints` (bit-identical by default) with `TextWrapMode` (`GREEDY`, `BALANCE` up to 6 lines, bounded Knuth-Plass-style `PRETTY`), `TextAutospace.IDEOGRAPH_ALPHA_NUMERIC` (`0.125 em` optical spacing without mutating UTF-16 offsets), `TextSpacingTrim` (`NONE`, `SPACE_FIRST`, `TRIM_START`), `firstLineIndent` (positive or negative hanging indent), `wordSpacing`, `TabStops`, and `hangingPunctuation`. Exposed across `Text`, `RichText`, `TextWidget`, and `RichTextWidget`.
- **Cross-Line Inline Boxes (`oruto-text` & `oruto-core`)**: `InlineBoxStyle` on `TextSpan` with `BoxDecorationBreak` (`SLICE` vs `CLONE`), reserving real layout padding via `TextStyle` inline start/end padding and painting rounded backgrounds/borders via `SceneProjector.Text` ahead of glyph runs (masked under `RedactionReasons`).
- **Editorial Exclusions & Pluggable Dictionaries (`oruto-text` & `oruto-core`)**: `LineExclusion` shifts soft-wrapped line bands around floating obstacles or drop-caps, exposed declaratively through single-pass `ExclusionFlow` / `ExclusionFlowWidget`. `HyphenationDictionaryProvider` and `ComplexLineBreakServiceProvider` register via `ServiceLoader` (`TextDictionaries`, declaring `uses` in `oruto-text/module-info.java` for GraalVM AOT compatibility), falling back to built-in `LiangHyphenator.ENGLISH` and `BuiltInComplexLineBreakProvider.INSTANCE`.

### 8.5 Planned and Exploratory Work

- **Optional Modules**: `:oruto-webview-jcef` (JVM-only JBR/`jcefmaven` OSR bridge, quarantined outside the AOT/desktop-free guardrail set) and `:oruto-remote-codec` (portable `SceneDelta` wire codec).
- **Typography**: Apple AAT, broader language dictionaries, and further shaping and raster parity work.
- **Graphics & Output**: planar `NV12`/`P010` YUV underlays, and macOS `Syphon` / Linux `PipeWire` shared-texture outputs.
- **Desktop & Focus**: Cross-boundary `NativeViewHostCapability` focus handoff, general `FocusPolicy.NEVER_ACTIVATE`, external-caret IME overlays, `MediaSessionHost` (SMTC / NowPlaying / MPRIS2), OS autofill/WebAuthn, and foldable `ViewportSafeGeometry`.
