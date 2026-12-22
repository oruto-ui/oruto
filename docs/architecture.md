# Kala UI Architecture

`kala-ui` is a pure-Java, cross-platform, high-performance, low-footprint UI framework built on **Java 25**.

---

## 1. Goals and Core Constraints

1. **Pure Java Implementation & Zero Bundled Native Libraries**
   - Font parsing, text shaping and layout, image codecs, 2D software rasterization, layout calculation, and reactive state management are implemented entirely in pure Java.
   - Distributions never bundle or extract custom `.dll`, `.so`, or `.dylib` binaries. Desktop backends invoke OS-provided system libraries directly through the Java 25 `java.lang.foreign` (FFM) API or speak native wire protocols over sockets (e.g., Wayland and X11).
2. **Zero `java.desktop` Dependency**
   - Core modules depend strictly on `java.base`—never on AWT, Swing, Java2D, or `javax.imageio`—eliminating legacy desktop baggage and platform constraints.
3. **Broad Cross-Platform Reach**
   - A unified architecture targets **Windows, Linux, macOS, BSD (FreeBSD / OpenBSD / NetBSD), Android, WebAssembly (WasmGC)**, as well as **headless and remote rendering** environments.
4. **First-Class GraalVM `native-image` Support**
   - Strictly zero runtime reflection and zero dynamic bytecode generation dependencies across the stack.
   - Supports build-time precomputation of immutable lookup tables and centralized FFM signature registration, compiling down to fast-starting, low-footprint standalone native executables.
5. **High Performance & Low Resource Footprint**
   - Uses data-oriented memory layouts, sparse property storage, and primitive bit-packing to eliminate small-object allocation storms.
   - Uses `Pulse`-driven on-demand scheduling (0 FPS and 0% CPU when idle) paired with fine-grained damage tracking (dirty regions).
   - Provides both an **ultra-low-memory pure-Java CPU software rasterizer** and a **high-throughput lightweight GPU batching pipeline**.
6. **First-Class Remote Rendering (Remote UI)**
   - Decouples application logic from presentation through an incrementally serializable **Retained Scene Protocol**, natively supporting scenarios where Machine A runs application logic while Machine B (a thin native viewer or browser Wasm client) renders and handles interaction at low latency.

### Scope Boundaries and Explicit Non-Goals (Three-Ring Discipline)

To stay lean and maintainable rather than bloating into a monolithic OS abstraction layer, features are partitioned into three concentric rings:

- **Ring 1 — Core UI Engine**: Mechanisms that directly shape layout geometry (including foldable hinge segments), rendering and display media (`E_PAPER`, `PROJECTION`, wide-gamut/HDR), focus traversal, unified pointer/rotary/multi-axis controller input, haptics/rumble, text/IME, and accessibility (including native OS Braille bridge compatibility).
- **Ring 2 — Optional Companion Modules & Sparse `PlatformCapability` SPIs**: Capabilities tied to `kala-ui-scene` or native window handles without adding weight to `kala-ui-core`—including **`kala-ui-print`** (pure-Java vector PDF `Scene` output + native/IPP printing), **`kala-ui-i18n`**, **`kala-ui-devtools`**, sandboxed **OS File/URI Portals**, window-parented **Biometric authentication prompts**, **OS Notifications**, **App Intent / Deep-Link `Command` routing**, and a minimal `SystemSound.beep()` alert hook.
- **Ring 3 — Explicit Non-Goals (Out of Scope)**:
  1. *Hardware I/O, environmental sensors, & media capture/audio engines*: Cameras/IR/capture cards, microphones, low-latency PCM audio mixing, MIDI sequencers, GPS, barometers, proximity/ambient sensors, NFC/serial/magstripe readers, document scanners, and embedded GPIO/I2C belong in independent libraries (e.g., `kala-audio`, `kala-device`) that feed `kala-ui` via reactive `Signal`s or zero-copy `ExternalSurfacePrimitive` frames.
  2. *OS-restricted out-of-process widget archives*: Surfaces where host OSes prohibit third-party rendering loops (Apple WidgetKit / Dynamic Island Live Activities requiring serialized SwiftUI archives; Android `AppWidgets` requiring `RemoteViews` XML) are outside `kala-ui`'s renderer scope and integrate solely via deep-link `Command`s and notifications.

---

## 2. Design Philosophy (Layered Synthesis Model)

Tailored to standard Java 25 runtime characteristics (modern GC and JIT/AOT, no custom `javac` compiler plugin requirement, strict control over object headers and heap footprint), `kala-ui` synthesizes proven ideas from both modern declarative toolkits and battle-tested desktop frameworks while avoiding their respective pitfalls:

| Layer | Architectural Synthesis | Anti-Patterns Avoided |
| :--- | :--- | :--- |
| **Component & Reactivity** | **Build-once retained widget tree** + **push-pull primitive-specialized `Signal`s** (combining SolidJS fine-grained subscriptions with JavaFX lazy invalidation) + **flat chained styling** (GPUI / CPUI style) | Avoids Compose's reliance on a custom compiler plugin; avoids SwiftUI's nested generic wrapper heap bloat on the JVM; avoids immediate-mode per-frame UI re-execution GC churn and full-tree diffing |
| **Controls & Desktop Engineering** | **Ultra-thin base class + sparse property storage & value precedence stack** (inspired by WPF `DependencyProperty`) + **lightweight lookless controls** (`Control` / `Behavior` / primitive-emitting `Skin`) + **zero-allocation tunneling/bubbling event routing** | Avoids heavyweight god-classes (e.g., `javafx.scene.Node`), eager `Property` wrapper proliferation, runtime string-based CSS selector engines, and per-hop event object cloning |
| **Layout & Dual-Tree Concurrency** | **Single-pass constraint layout** (Compose style) + **physical pixel grid rounding (`snapToPixel`)** + **UI tree / Scene tree isolation with `Pulse` synchronization** (JavaFX Quantum / WinUI Visual Layer model) | Avoids multi-pass $O(2^N)$ layout blowups; forbids synchronous readback from the application layer into the rendering or remote layer |
| **Dual Rendering Backends** | **CPU path inspired by CPUI / Slint** (zero GPU driver context overhead, 0-redraw idle state, tile-based partial dirty-rect rasterization); **GPU path inspired by GPUI** (minimal SDF uber-shader + atlas instanced batching) | Avoids pure-CPU bottlenecks on heavy high-refresh animations while avoiding pure-GPU driver memory overhead (~30–100 MB) on lightweight tools and headless hosts |

---

## 3. Module Topology and Layering

`kala-ui-scene` (the retained scene graph and wire protocol layer) acts as the architectural seam decoupling upper-level state, widgets, layout, and media parsing from lower-level rasterization, GPU drivers, windowing shells, and network transport:

```text
┌─────────────────────────────────────────────────────────────────────────┐
│  Widgets, Theme, & Extensions (widgets / i18n / print / test / dev)     │
│  Lookless standard controls, anchor-virtualized lists/trees, rich text, │
│  typed themes, unified semantics, i18n, PDF print, headless test, DCEVM │
├─────────────────────────────────────────────────────────────────────────┤
│  Core UI Engine (kala-ui-core)                                          │
│  Thin Widget base & sparse storage, single-pass constraint layout,      │
│  zero-alloc event routing, FocusScope navigation, Pulse scheduler       │
├─────────────────────────────────────────────────────────────────────────┤
│  Pure Java Media Stack (kala-ui-media)                                  │
│  Zero-copy OpenType/TrueType parsing, text shaping & paragraph layout,  │
│  PNG / JPEG / WebP / GIF / QOI / SVG codecs                             │
├═════════════════════[ Scene Protocol Seam / In-Process or Network ]═════┤
│  Retained Scene & Protocol (kala-ui-scene)                              │
│  Structured UI primitive scene tree, dirty-region damage tracking,      │
│  compact binary ScenePatch serialization                                │
├───────────────────────────────────┬─────────────────────────────────────┤
│  CPU Rasterizer                   │  GPU Batch Renderer                 │
│  (kala-ui-render-cpu)             │  (kala-ui-render-gpu)               │
│  Tile-based pure-Java 2D software │  SDF uber-shader primitive batching │
│  rasterizer                       │  & dynamic glyph/image atlases      │
├───────────────────────────────────┴─────────────────────────────────────┤
│  Platform Backends (kala-ui-platform-*)                                 │
│  win32 | macos | wayland | x11 | android | wasm | remote-host / client  │
├─────────────────────────────────────────────────────────────────────────┤
│  Foundation & Primitives (kala-ui-base)                                 │
│  Bit-packed geometry primitives, color spaces, compact collections &    │
│  buffer pools, unboxed Signals, event-loop abstractions                 │
└─────────────────────────────────────────────────────────────────────────┘
```

### Module Dependency and Target Environment Matrix

| Module | Permitted JDK Modules | Uses FFM | Target Environments |
| :--- | :--- | :---: | :--- |
| `kala-ui-base` | `java.base` only | No | All targets (JVM / `native-image` / Android / Wasm) |
| `kala-ui-media` | `java.base` only | No (optional `MemorySegment` views) | All targets |
| `kala-ui-scene` | `java.base` only | No | All targets |
| `kala-ui-core` / `widgets` | `java.base` only | No | All targets (including headless remote hosts) |
| `kala-ui-i18n` *(optional)* | `java.base` only (+ Gradle build-time codegen) | No | All targets (pruned per-app locale tables) |
| `kala-ui-print` *(optional)* | `java.base` only (pure-Java vector PDF + IPP/OS print) | No | Desktop, Android, Wasm, & headless hosts |
| `kala-ui-test` *(optional, test)* | `java.base` only (headless semantic driver & virtual clock) | No | Headless JUnit CI (JVM / `native-image` / Wasm) |
| `kala-ui-devtools` *(optional, dev)* | `java.base` (optional `java.instrument` / `java.management` on JVM) | No | Dev JVM (JBR DCEVM), debug `native-image`, & Remote UI |
| `kala-ui-render-cpu` | `java.base` (optional MR-JAR `jdk.incubator.vector`) | No | Universal fallback & low-footprint primary renderer |
| `kala-ui-render-gpu` | `java.base` | No (backend injected by platform module) | Hardware-accelerated targets |
| `kala-ui-platform-win32` | `java.base` (`java.lang.foreign`) | **Yes** | Windows (x64 / ARM64) |
| `kala-ui-platform-macos` | `java.base` (`java.lang.foreign`) | **Yes** | macOS (ARM64 / x64) |
| `kala-ui-platform-wayland` | `java.base` (`UnixDomainSocketAddress` + minimal POSIX FFM) | **Minimal** | Linux / FreeBSD / OpenBSD / NetBSD |
| `kala-ui-platform-x11` | `java.base` (Sockets + optional POSIX SHM FFM) | **Optional** | Linux / BSD / Unix |
| `kala-ui-platform-android` | `java.base` + Android SDK Stubs | No | Android |
| `kala-ui-platform-wasm` | `java.base` + Wasm JS Interop API | No | Browser WasmGC (GraalVM WebImage / TeaVM) |
| `kala-ui-platform-remote` | `java.base` (optional `java.net.http` / NIO) | No | Remote hosts and thin viewers |

---

## 4. Pulse Lifecycle, Frame Pacing (`PresentMode`), and Unidirectional Pipeline

To achieve **zero idle CPU usage**, **lock-free concurrency between UI and rendering**, and **non-blocking remote streaming**, the upper **UI Widget Tree (running on the UI thread)** is strictly isolated from the lower **Retained Scene Tree (running on a dedicated render thread or remote client)** and synchronized unidirectionally on **`Pulse`s**.

Each window dynamically selects among four **`PresentMode`** frame-pacing strategies:
- **`ON_DEMAND_VSYNC` *(default)***: `0 FPS / 0% CPU` when idle; aligns strictly to per-monitor hardware VSync (including `120Hz` ProMotion and `240Hz` VRR) whenever dirty nodes or animations are active.
- **`CAPPED(maxFps)`**: Coalesces pulses to an explicit ceiling (e.g., `30/60 FPS` battery-saver utilities, `5–10 FPS` E-Ink panels, or bandwidth-throttled Remote UI sessions).
- **`CONTINUOUS_VSYNC`**: Wakes every display refresh for active `FrameTicker` game/video views while bounding swapchain queue depth (`MaxFrameLatency = 1`) to eliminate triple-buffering input lag.
- **`UNCAPPED`**: Bypasses vertical blanking waits (Vulkan `IMMEDIATE`/`MAILBOX`, DXGI `ALLOW_TEARING`, Metal `displaySyncEnabled = NO`, direct CPU blits) for ultra-low-latency workloads and `kala-ui-devtools` throughput benchmarking.

```text
[ Inter-Pulse Phase (UI Thread) ]
  Input Event / Timer / Async Task ──► Mutates Signal
    └──► Push Phase (Lazy Invalidation): propagates lightweight dirty bitmasks downstream
         (coalescing repeated mutations with zero eager recomputation) and requests the next
         VSync Pulse wakeup. When no dirty nodes or active animations exist: 0 FPS / 0% CPU.

[ Pulse Batch Phase (UI Thread) ]
  1. Tick & Animation    ──► Fires active continuous FrameTickers (frameNanos, deltaSeconds) if any,
                             and advances active transition and spring clocks
  2. Style & Signal Pull ──► Lazily evaluates invalidated computed signals and resolves
                             effective styles for dirty nodes via value precedence rules
  3. Measure & Layout    ──► Runs single-pass constraint layout along dirty relayout boundaries,
                             computing baseline offsets and physical pixel rounding (snapToPixel)
  4. Scene & Semantics  ──► Emits a compact batch of incremental changes (ScenePatch, plus
                             SemanticTreePatch lazily whenever any semantic consumer—A11y, test
                             harness, or automation/AI agent—is attached); UI thread is then free

[ Asynchronous Presentation Phase (Render Thread / Remote Client) ]
  ScenePatch Handoff
    ├──► Local CPU Render Thread: applies ScenePatch, computes minimal Dirty Rects, rasterizes
    │                             only intersecting screen tiles, and blits shared memory
    ├──► Local GPU Render Thread: applies ScenePatch, updates instance buffers and texture/glyph
    │                             atlases, and submits batched draw calls
    └──► Remote Network Channel:  encodes the exact same ScenePatch and incremental asset chunks
                                  into binary frames streamed asynchronously to the remote viewer
```

---

## 5. Key Subsystem Designs

### 5.1 Component Model, Sparse Properties, and Typed Styling (`kala-ui-core`)

#### 1. Build-Once Retained Tree, `Component` Mount Boundaries, & `EffectScope`
- Component builder methods and chained DSLs **execute once upon mount** rather than re-evaluating on every frame or state change.
- **`Component` boundaries & `EffectScope` lifecycle**: Composite views encapsulate reactive state (`Signal` fields or state slots) on a lightweight `Component` mount boundary whose `build()` method constructs its child subtree within a disposable **`EffectScope`**. Every `Signal` subscription and event listener registered during `build()` attaches to that `EffectScope`—guaranteeing zero listener leaks on dynamic unmount and enabling sub-millisecond state-preserving subtree remounting during **JBR DCEVM Hot Reload**.
- **Zero wrapper overhead for static properties**: The ~95% of properties that never change dynamically (fixed padding, corner radius, font size) are stored directly as unboxed primitives. Point-to-point subscription edges are allocated only when a property is explicitly bound to a `Signal` or computed supplier (with dependencies automatically tracked on initial evaluation via Java 25 `ScopedValue`).
- Dynamic structural control flow is expressed through explicit reactive containers (`Show.when(...)`, `Switch.of(...)`, `VirtualList.of(...)`) that mount and unmount localized subtrees.

```java
public Widget counterCard() {
    IntSignal count = Signal.ofInt(0);

    return Column.create()
        .style(s -> s.padding(16).gap(12).rounded(8).bg(Theme.SURFACE))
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
```

#### 2. Ultra-Thin Base Class & Sparse Property Storage
- **No god-class base node**: The base `Widget` class holds only tree topology references, layout bounds, compact state bitmasks (dirty flags and pseudo-states), and an optional reference to a sparse extension array.
- **Zero per-instance cost for defaults**: Low-frequency attributes and capabilities (2D affine transforms, drop shadows, drag-and-drop handlers, context menus, accessibility overrides, attached layout properties) consume zero fields on default instances and are allocated on demand in a compact `bitmask + popcount`-indexed sparse array.

#### 3. Strongly-Typed Styling & Value Precedence Stack
- **No runtime string CSS selector engine**: Styles are configured via flat, strongly-typed builders using flow-relative logical properties by default (e.g., `.paddingInline(16).paddingBlock(12).gap(8).hover(s -> s.bg(...))`, while retaining explicit physical `top/right/bottom/left` overrides). Theme tokens (`Theme`, base typography scale, `WritingMode`, and `TextDirection`) propagate cleanly via `ScopedValue` and sparse tree inheritance.
- **Deterministic value precedence**: Competing style sources resolve in strict priority order: `Theme Default < Style Variant < Pseudo-State (Disabled > Pressed > Hover > Focused) < Active Animation < Inline Binding/Override`, ensuring clean rollback when pseudo-states deactivate or animations finish.

### 5.2 Layout Engine, Writing Modes, Pixel Snapping, and Virtualization (`kala-ui-core` & `kala-ui-widgets`)

- **Orthogonal Writing Modes & Flow-Relative Logical Layout**:
  - Layout decouples logical text/UI flow from physical screen axes via two orthogonal dimensions: **`WritingMode`** and inline **`TextDirection`**:
    - `HORIZONTAL_TB` + `LTR` (Latin, modern CJK, Cyrillic: inline `Left → Right`, block `Top → Bottom`)
    - `HORIZONTAL_TB` + `RTL` (Arabic, Hebrew, Persian: inline `Right → Left`, block `Top → Bottom`)
    - **`VERTICAL_LR` + `LTR`** (**Traditional Mongolian, Manchu, Sibe**: inline `Top → Bottom`, **block `Left → Right`**)
    - `VERTICAL_RL` + `LTR` (Traditional vertical CJK: inline `Top → Bottom`, block `Right → Left`)
  - Constraints (`BoxConstraints(minInline, maxInline, minBlock, maxBlock)`), Flexbox, Grid, and standard widget interiors compute entirely in **flow-relative coordinates** (`inlineSize` / `blockSize`, `inlineStart` / `inlineEnd`, `blockStart` / `blockEnd`) and map once to physical `(x, y, width, height)` at layout commit time. As a result, entire widget hierarchies (buttons, menus, tabs, inputs, lists) automatically mirror for RTL or transpose vertically for Traditional Mongolian without separate widget implementations.
- **Single-Pass Constraint Layout & Dual-Mode Baselines**:
  - Parents pass logical `BoxConstraints` downward; children measure once and return their resolved logical size plus **mode-appropriate baseline offsets**—using the **`Alphabetic` baseline** in horizontal modes and switching automatically to the **`Central` baseline** (aligned to OpenType `BASE` / `vhea` metrics and the Traditional Mongolian *Nirugu* spine) in vertical modes.
  - For rare intrinsic sizing queries, per-frame cached `IntrinsicSize` hooks prevent exponential multi-pass measurement traps.
- **Physical Pixel Grid Alignment (`snapToPixel` / Layout Rounding)**:
  - On fractional HiDPI displays (e.g., `125%`, `150%`, `175%`), resolved physical coordinates and sizes round to physical pixel boundaries by default (`round(coord * scale) / scale`), keeping 1px borders, dividers, and glyph baselines crisp.
- **Anchor-Based Variable-Size Virtualization**:
  - `VirtualList`, `VirtualTree`, and `VirtualTable` virtualize along the active **logical block axis** (scrolling vertically in `HORIZONTAL_TB`, left-to-right in `VERTICAL_LR` Mongolian, and right-to-left in `VERTICAL_RL` CJK). They natively support cell pooling/recycling, pixel-smooth scrolling, and **variable-extent items** across hundreds of thousands of entries while maintaining a stable **viewport anchor** during dynamic mutations or resizes.

### 5.3 Unified Multi-Modal Input, Gesture Arena, Focus Scopes, and Contextual Commands

- **Unified Multi-Pointer Model (`MOUSE` | `TOUCH` | `PEN` | Spatial), Erasers, & Zero Sticky Hover**:
  - Unifies mouse, multi-touch, stylus, 6DoF spatial raycast pointers, and **privacy-preserving transient gaze-pinch pointers** (visionOS / Android XR / WebXR `transient-pointer` sequences that begin directly on pinch without exposing pre-pinch eye-gaze coordinates) into a single `PointerEvent` model carrying `pointerId`, `PointerKind`, pressure, tilt, and **coalesced high-rate historical samples** (essential for smooth 120Hz+ fling velocity fitting).
  - **Deep stylus & tail-eraser semantics**: `PointerKind.PEN` distinguishes tool subtypes (**`StylusTool.TIP` vs. `StylusTool.ERASER`** and barrel buttons), barrel twist (`barrelRotation`), tangential pressure, and **in-range proximity hover** (`inRange = true, pressure = 0` for brush/eraser cursor previews).
  - **Zero sticky `:hover` & pen-priority palm rejection**: `TOUCH` and transient gaze-pinch pointers never leave residual `:hover` pseudo-states active after lift/cancel (while compositor-driven gaze highlights leverage exported interactive/A11y bounds); when a `PEN` enters proximity, the Gesture Arena automatically dispatches **`PointerCancel`** to unlocked palm-contact `TOUCH` sequences.
  - **`PointerLock` (raw mouse deltas) & `PhysicalKey` scancodes**: Supports cursor locking with unaccelerated high-rate `(rawDeltaX, rawDeltaY)` motion (Win32 `WM_INPUT` `RAWMOUSE`, pure-Java Wayland `relative-pointer-v1` + `pointer-constraints-v1`, X11 `XI_RawMotion`, macOS `CGAssociateMouseAndMouseCursorPosition`, Android `requestPointerCapture`, Wasm `requestPointerLock`) for 3D camera controls and infinite-drag value scrubbers, paired with layout-independent **`PhysicalKey` scancodes** (`KEY_W/A/S/D` unaffected by AZERTY or active IME layouts) alongside `LogicalKey` symbols.
- **Zero-Allocation Routing, Gesture Arena, & Phased Trackpad Gestures**:
  - Supports full three-phase desktop routing: **`Filter / Capturing` (root → target, for parent gesture interception and global shortcuts) → `Target` → `Handler / Bubbling` (target → root)**, with `consume()` halting further propagation at any stage.
  - **Competitive gesture disambiguation**: Integrates multi-touch gesture recognizers (`Tap`, `LongPress`, `Pan`, `Pinch`, `Rotate`, `Ballistic Fling`) with pointer capture, emitting **`PointerCancel`** to provisionally pressed child targets whenever an ancestor `ScrollNode` or pan/pinch recognizer claims the gesture past touch slop.
  - **Phased precision trackpad streams**: Separates **`DIRECT` finger contact (`BEGAN → CHANGED → ENDED`)** from system **`MOMENTUM` inertia phases**—locking modifier-key intent at `BEGAN` (preventing post-swipe `Ctrl` zoom glitches), halting momentum immediately on finger re-contact, and surfacing continuous trackpad pinch-to-zoom, rotation, and navigation swipes rather than degrading trackpads to discrete wheel ticks.
  - **Zero event cloning**: Routing reuses a frame-scoped cursor (`RoutedEventContext`) that transforms local coordinates on the fly along the hit-test path, achieving **zero heap allocations** during steady-state pointer/touch motion and scrolling.
- **Touch Hit-Test Slop & Modality-Adaptive UX**:
  - **Visual vs. touch hit bounds**: Small desktop targets (compact icon buttons, thin splitters) can declare minimum touch hit sizes (e.g., `44×44 dp`); hit-testing automatically expands virtual bounds with nearest-center disambiguation when `PointerKind == TOUCH` without bloating desktop visual chrome, while exposing reactive `fine` / `coarse` pointer capability signals.
  - **Touch text selection**: Under touch interaction, editable text automatically presents draggable **selection handles** (oriented accurately for LTR, RTL, and `VERTICAL_LR` Traditional Mongolian) alongside a near-field floating action toolbar.
- **Focus Management, Multi-Axis Controllers, Rotary Input, & Writing-Mode-Aware Navigation**:
  - Supports `Tab` / `Shift+Tab` traversal rings, 2D directional spatial navigation, mnemonics, and nested `FocusScope`s (saving and restoring prior focus automatically across modal dialogs and docking panes).
  - **Rotary encoders & smart crowns (`RotaryEvent`)**: Models 1D continuous angular deltas with physical detent flags for embedded rotary dials, smartwatch digital crowns, and secondary scroll wheels.
  - **Multi-axis controllers, remotes, & haptics/rumble**: Generalizes controller input across gamepads, 5-way industrial switches, TV/media remotes, steering wheels, flight sticks, analog triggers, **6DoF 3D SpaceMice**, and XR controllers—(1) **Semantic UI navigation** maps D-Pads/switches, stick deadzones with auto-repeat, confirm/back/squeeze gestures, shoulder tab-switching, media keys, and right-stick scrolling into `FocusScope` 2D traversal and `UiAction`s; (2) **On-demand raw `ControllerDevice` streams** (`deviceType`, `float[] axes`, `long buttons`, optional 6DoF pose; zero polling when disconnected) pair with **semantic `HapticCue`s** and **multi-channel `ControllerRumble`** (low/high-frequency dual motors + left/right **Trigger Rumble** via Win32 `GameInput`/`XInput`, Linux pure-Java `evdev` `FF_RUMBLE`, macOS `CoreHaptics`/`GCDeviceHaptics`, Android `VibratorManager`, and Wasm `vibrationActuator`).
  - **Adaptive caret, arrow keys, & scroll wheel**: Text editing and widget navigation adapt automatically to `WritingMode` and Bidi runs—supporting Bidi caret affinity/split carets at LTR/RTL boundaries, rendering **horizontal carets** in vertical text (`VERTICAL_LR` / `VERTICAL_RL`) with accurate physical IME candidate anchoring, mapping physical arrow keys / D-Pads to visual directions (e.g., in `VERTICAL_LR` Mongolian, `Down`/`Up` move along the vertical line while `Right`/`Left` move to the next/previous column), and remapping vertical mouse-wheel deltas to block-axis horizontal scrolling in vertical scroll containers.
- **Declarative Contextual `Command`s & Auxiliary Hardware Surfaces (Menu Bar, Touch Bar, Media, & Dials)**:
  - Rather than coupling `Widget` to vendor-specific hardware fields, windows and `FocusScope`s declare sparse, reactive **`Command` / `CommandGroup`** descriptors (ID, localized title, icon, shortcut, enabled/value `Signal`s).
  - Platform capability bridges project the same declarative command tree onto native OS surfaces: **macOS global `NSMenu` and dynamic `NSTouchBar` controls**, **Windows taskbar thumbnail buttons and `RadialController` (Surface Dial)**, **OS-level Media Sessions** (Linux D-Bus `MPRIS2`, Windows `SMTC`, macOS `MPNowPlayingInfoCenter`, Web `MediaSession`), Linux D-Bus global menus, and built-in `Ctrl+K` / `Cmd+K` command palettes.
- **Lightweight Lookless Controls**:
  - Separates **headless interaction state machines** (`Behavior` / `Controller` / `SelectionModel`, managing keyboard/gamepad navigation, focus, and accessibility roles) from replaceable visual **`Skin`s**.
  - Unlike traditional toolkits where skins inflate deep wrapper-widget subtrees, `kala-ui` allows lightweight `Skin`s to **emit `kala-ui-scene` primitives directly**, combining full customizability with minimal node count.

### 5.4 Retained Scene Graph and First-Class UI Primitives (`kala-ui-scene`)

Because ~98% of UI rendering consists of structured primitives rather than arbitrary vector meshes, `kala-ui-scene` models high-frequency UI elements directly as first-class scene nodes:

- **Container & Effect Nodes**:
  - `TransformNode`: 2D affine transforms (translation, scaling, rotation)
  - `ClipNode`: Axis-aligned rectangle clips, rounded-rect clips, or vector path masks
  - `LayerNode`: Group opacity, blend modes, and backdrop blur filters
  - `ScrollNode`: Declarative scroll viewport and 2D offset (enabling compositor-thread and remote client-side predicted scrolling along either vertical or horizontal block axes)
- **Leaf Drawing Primitives**:
  - `BoxPrimitive`: Rectangles and rounded rectangles with built-in solid/linear/radial gradient fills, inner/outer borders, and analytical Gaussian box-shadow parameters
  - `GlyphRunPrimitive`: Font asset ID, point size / variation coordinates, shaped `glyphId[]` stream with **2D `(dx, dy)` glyph offsets** (supporting `GPOS` cursive attachment and mark positioning), **per-run `GlyphOrientation` (`UPRIGHT_0`, `ROTATED_CW_90`, `ROTATED_CCW_90`)** so 90°-rotated vertical runs (such as OpenType Traditional Mongolian or embedded Latin) batch directly in CPU caches and GPU Glyph Atlases without extra `TransformNode`s, plus fill color and text decorations
  - `ImagePrimitive`: Image asset ID, source crop rect, destination rect, sampling filter mode, and directional `autoMirror` flag for RTL iconography
  - `SpriteBatchPrimitive`: Single-node array-backed 2D sprite/tilemap batch referencing contiguous primitive arrays (atlas ID, source rects, 2D transforms/positions, and `64-bit` WCG/HDR tints)—enabling tens of thousands of sprites or scatter-plot points in one GPU instanced draw call or SIMD CPU blit path
  - `ExternalSurfacePrimitive`: Zero-copy imported hardware surface/texture slot (Windows DXGI Shared `HANDLE`, macOS `IOSurfaceRef`, Linux/BSD `DMA-BUF` fd, Android `HardwareBuffer` / `SurfaceTexture`, Wasm WebGPU `GPUTexture` / `GPUExternalTexture`, with tiled bitmap/stream fallback for CPU and remote modes) for embedding external 3D renderers and hardware-decoded video under standard `ClipNode` masks and translucent UI overlays
  - `PathPrimitive`: Arbitrary Bézier vector paths (fill, stroke, and optional RTL directional mirroring) for icons, charts, and custom 2D canvas drawing

### 5.5 Animation Engine, Transforms, Visual Effects, and Native Materials

1. **JavaFX-Grade Controllable Animations with Compositor Promotion**
   - **Implicit ergonomics + full explicit control**: Pairs 1-line style transitions (`.transition(Spring.SNAPPY)`) with explicit, scrubbable **`AnimationController`**, **`Timeline` (`KeyFrame`s + cue-point callbacks)**, **`Tween`**, **velocity-preserving interruptible `SpringAnimation`**, and **`Sequence` / `Parallel` / `Stagger`** combinators—supporting `play()`, `pause()`, `resume()`, `stop()`, **`seek(duration / fraction)`** (interactive gesture scrubbing), **`setRate(float)`** (reverse playback & time dilation), `cycleCount`, `autoReverse`, and **FLIP (`First-Last-Invert-Play`)** single-layout shared-element/list-reorder transitions.
   - **Unboxed & leak-proof**: Primitive-specialized tracks (`FloatSignal`, `IntSignal`, `OKLab` `Color64`) allocate zero boxed `Double`s; controllers bind automatically to their owning `Component`'s **`EffectScope`** so unmounted infinite animations never leak.
   - **Automatic compositor & remote promotion**: Animations targeting pure scene properties (`TransformNode`, `LayerNode` opacity, `BoxPrimitive` colors/shadows) promote automatically to the render thread and Remote UI viewer as compact declarative descriptors interpolated locally at `120Hz–240Hz` with zero per-frame network traffic, while `pause()` / `seek()` / `setRate()` synchronize instantly via tiny control patches.

2. **Logical UI Zoom vs. Visual Matrix Transforms**
   - **UI Layout Zoom** adjusts effective logical scale, reflowing layout and re-rasterizing vector glyphs at exact target pixel sizes with zero blur.
   - **Visual `TransformNode` matrices** (`2×3` affine + optional `3×3` 2.5D perspective homography) apply inverse-matrix coordinate mapping inside `RoutedEventContext` so hit-testing, touch slop, A11y bounds, and IME anchors remain exact on rotated/scaled subtrees, while **effective raster scale propagation** dynamically sharpens vector glyphs and SVG paths once a zoomed canvas settles.

3. **Analytical Shadows, Dual-Kawase Blurs, & Filter Effects**
   - **Zero-FBO analytical box shadows**: `BoxPrimitive` inner and outer shadows evaluate closed-form **rounded-rect SDF + Gaussian `erf` approximations** inline within a single GPU uber-shader pass or 1D `erf` LUT CPU edge-tile pass—requiring **zero offscreen render targets**.
   - **Layer & backdrop blurs**: `LayerNode` executes **Dual-Kawase downsampled pyramid blurs** (+ blue-noise dithering) on GPU and downsampled **O(1) 3-pass separable box blurs** on CPU, alongside color matrices, separable blend modes, and single-pass gradient alpha fade masks (degrading cleanly under `prefersReducedTransparency` or `E_PAPER`).

4. **Native OS Backdrop Materials (Liquid Glass, Mica, Wayland Blur) & In-Window Optical Glass**
   - **Behind-window OS compositor materials (`WindowBackdrop`)**: Exposes premultiplied transparent root regions to host compositors—mounting **macOS 26+ `NSGlassEffectView` & `NSGlassEffectContainerView` (Liquid Glass** with live optical refraction, physical rim highlights, native `cornerRadius`, and `tintColor`, falling back automatically to `NSVisualEffectView` Vibrancy on earlier macOS), **Windows 11 DWM `DWMWA_SYSTEMBACKDROP_TYPE` (`Mica`, `Mica Alt`, `Acrylic`)**, and **pure-Java Wayland `ext-background-effect-v1.xml`**.
   - **In-window cross-platform optical glass (`SurfaceMaterial`)**: `kala-ui-render-gpu` includes an in-app optical glass shader (downsampled backdrop blur + SDF normal refraction + Fresnel specular rim) so floating toolbars and cards achieve consistent glass/acrylic depth across Windows, Linux, Android, and Wasm.

### 5.6 Data-Oriented Memory Model and Java 25 Optimizations (`kala-ui-base`)

1. **Primitive Bit-Packing (`64-bit` Wide-Gamut & HDR `Color`)**
   - 2D single-precision pairs (`Point`, `Size`, `Vec2`, `Constraints`) pack into a single `long`, avoiding heap boxing across method calls and array storage while aligning cleanly with future Project Valhalla value classes.
   - `Color` packs into a single unboxed **`64-bit long`**: **`3 × 16-bit IEEE 754 binary16` (`float16`) channels** (accelerated via `Float.floatToFloat16` / `float16ToFloat` hardware instructions) + **`12-bit` normalized alpha (`0..4095`)** + **`4-bit ColorSpaceTag`** (`16` built-in color spaces), losslessly representing negative out-of-gamut primaries, unbounded `> 1.0` HDR luminance, and perceptual spaces (`OKLab` / `OKLCH`) with zero heap allocation (alongside instant conversion from `32-bit` `0xAARRGGBB` sRGB constants).
2. **Flat Array Storage (Data-Oriented Layout)**
   - Dense numeric attributes for scene nodes, layout boxes, and shaped glyph runs live in contiguous primitive arrays (`float[]`, `int[]`, `long[]`) indexed by integer handles, maximizing CPU cache locality and minimizing GC reference graph traversal.
3. **Unboxed Primitive Signals**
   - `IntSignal`, `LongSignal`, `FloatSignal`, `DoubleSignal`, `BooleanSignal`, alongside generic `Signal<T>`, eliminate boxing overhead during animations and interactive dragging.
4. **Leveraging Java 25 Runtime Features**
   - Uses **`ScopedValue` (JEP 506)** to propagate pulse contexts, theme scopes, and reactive dependency trackers without `ThreadLocal` overhead.
   - Recommends **Compact Object Headers (`-XX:+UseCompactObjectHeaders`, JEP 519)** on HotSpot JVM deployments to shrink object heap footprint directly.
   - Reuses frame-scoped arenas and primitive buffer pools throughout layout and rasterization to maintain **zero steady-state per-frame heap allocations**.

### 5.7 Pure Java Media and Typography Stack (`kala-ui-media`)

#### Font & Text Engine
- **Zero-copy font table views**: Parsers operate over read-only byte slice abstractions. On desktop platforms, `FileChannel.map` (`MemorySegment` / `MappedByteBuffer`) memory-maps system `.ttf`, `.otf`, and `.ttc` files on demand without loading entire multi-megabyte CJK fonts into the Java heap.
- **Build-time precompiled Unicode tables**: Bidirectional text (**UAX #9**), line breaking (**UAX #14**), grapheme cluster segmentation (**UAX #29**), and vertical text orientation (**UAX #50**) compile into compact multi-level bit-packed tries that reside directly in the read-only image heap under `native-image`.
- **Bidirectional & Vertical Run Segmentation (UAX #9 + UAX #50)**:
  - Before OpenType shaping, paragraphs resolve logical-to-visual Bidi levels along the inline axis (**UAX #9**, naturally supporting mixed LTR/RTL runs in both horizontal and vertical lines).
  - In vertical writing modes (`VERTICAL_LR` and `VERTICAL_RL`), runs further segment by **UAX #50 `Vertical_Orientation` (`vo`)**:
    - **Upright runs (`U` / `Tu`)**: CJK ideographs and fullwidth punctuation remain upright (`0°`), applying `GSUB` `vert`/`vrt2` substitutions and `vmtx`/`VORG`/`vhea` vertical metrics.
    - **Rotated runs (`R` / `Tr`)**: **Traditional Mongolian** (whose standard OpenType font outlines are designed horizontally), embedded Latin, and embedded Arabic runs shape along their horizontal baseline first and rotate `90°` clockwise (`ROTATED_CW_90`) into the vertical inline flow.
- **Phased Text Shaping Pipeline**:
  1. **Foundation tier**: `cmap` character mapping, `hmtx`/`vmtx`/`VORG` horizontal & vertical metrics, `kern` kerning, `glyf` (TrueType) and `CFF`/`CFF2` (OpenType) outline extraction, and pure-Java analytical anti-aliased glyph rasterization (covering Latin scripts, symbols, and horizontal/vertical CJK typography).
  2. **Cursive Joining, Bidi, & Advanced OpenType tier**: Full `GSUB` / `GPOS` (`ccmp`, `isol`, `init`, `medi`, `fina`, `rlig`, `calt`, `vert`, `vrt2`, `curs`, `mark`, `mkmk`), **first-class cursive joining state machines for both RTL scripts (Arabic / Hebrew) and vertical Traditional Mongolian (`U+1800..U+18AF`)**—explicitly handling Free Variation Selectors (`FVS1`–`FVS4`, `U+180B..U+180F`), Mongolian Vowel Separator (`MVS`, `U+180E`), and Narrow No-Break Space (`NNBSP`, `U+202F`) case-suffix joining—plus `fvar`/`gvar` variable fonts and color emoji (`COLR` v0/v1, `CBDT`/`sbix`).
  3. **Extended complex script tier**: Remaining Universal Shaping Engine (USE) cluster state machines for Indic and Southeast Asian scripts.
- **DPI-Adaptive Hinting & Subpixel Positioning**: Enables vertical grid auto-hinting on low-DPI screens (`renderScale < 1.5`) to keep thin strokes crisp, transitioning automatically to unhinted `1/4`-pixel phase **subpixel positioning** on HiDPI (`renderScale >= 2.0` Retina/4K) for print-grade typographic smoothness.

#### Image, Vector, & Color Profile Codecs
- Streaming, low-memory pure-Java decoders for **PNG, JPEG, WebP, and GIF**, plus a lightweight **SVG** path/icon parser.
- Built-in ~200-line pure-Java **QOI (Quite OK Image)** lossless codec for ultra-fast local icon caching and low-CPU bitmap tile streaming in remote UI sessions.
- **Pure-Java color management & HDR gain maps**: Native parsing of **CICP (Coding-Independent Code Points)** tags, a lightweight pure-Java **ICC v2/v4** profile transformer (matrix/TRC curves and 3D CLUTs, completely avoiding `java.desktop`'s native `liblcms2`), and **ISO 21496-1 / Ultra HDR Gain Map** decoding for adaptive SDR/HDR photography.

### 5.8 Dual Rendering Backends (`kala-ui-render-*`)

1. **`kala-ui-render-cpu` (Pure-Java Tile-Based Software Rasterizer)**
   - Subdivides the target framebuffer into fixed L1-cache-friendly tiles (e.g., `32×32` pixels).
   - Bins scene primitives only for tiles intersecting the current frame's Dirty Rects, executing fast-path primitive fills, analytical anti-aliasing, and linear-light premultiplied alpha blending inside a reusable `16 KB` (`32×32` `float4`) L1 working buffer (with ordered/blue-noise dithering on writeback to eliminate 8-bit/10-bit banding).
   - Provides a portable `java.base` scalar baseline across all platforms (including Android and Wasm) alongside an optional Multi-Release JAR SIMD fast path powered by the Vector API on desktop JVMs and `native-image`.
   - **Strategic role**: Eliminates tens of megabytes of GPU driver context memory for lightweight desktop utilities, headless servers, BSD targets, and rapid bring-up on new platforms.

2. **`kala-ui-render-gpu` (Lightweight UI-Dedicated Hardware Pipeline)**
   - **Narrow 2D GPU abstraction**: Abstracts only five UI-specific concepts (`Device`, `SwapChainSurface`, `Buffer`, `TextureAtlas`, `UiPipeline`), keeping each platform's native graphics glue concise and maintainable.
   - Combines an SDF uber-shader with paged **Glyph Atlases** and **Image Cache Atlases** to pack rounded boxes, borders, analytical shadows, text runs, and images into unified instance buffers rendered in a handful of draw calls per frame.

### 5.9 Color Management, HDR, and Display Media Adaptation (E-Ink & Projectors)

To deliver accurate wide-gamut color, HDR, and specialized display ergonomics without imposing framebuffer memory taxes on standard SDR utility windows, `kala-ui` pairs an end-to-end color-managed pipeline with adaptive surface and medium profiles:

1. **First-Class Color Spaces & Perceptual Interpolation**
   - Supports standard & wide-gamut SDR (`sRGB`, `Linear sRGB`, `Display P3`, `Linear Display P3`, `Adobe RGB`, `Rec.709`, `Rec.2020`), HDR spaces (`Extended Linear sRGB / scRGB`, `Extended Linear P3`, `Rec.2100 PQ` ST.2084, `Rec.2100 HLG`), and perceptual **`OKLab` / `OKLCH`**.
   - Gradients, color transitions, and dynamic `Theme` palette derivation default to **`OKLab` / `OKLCH`** with perceptual gamut mapping—preventing muddy midpoints in gradients and deriving consistent WCAG contrast ratios automatically.

2. **Adaptive Three-Tier Surface Negotiation (Zero Memory Tax on SDR)**
   - **Tier 0 — Standard SDR (`RGBA8` / `BGRA8`, `4 bytes/pixel`)**: Active on standard sRGB monitors when the scene contains no wide-gamut or HDR nodes, minimizing RAM/VRAM footprint.
   - **Tier 1 — Wide-Gamut Band-Free SDR (`RGB10A2_UNORM` Display P3, `4 bytes/pixel`)**: Active on wide-gamut displays (modern Macs, P3 Windows laptops, Android OLEDs) without HDR headroom content, delivering full P3 saturation and 10-bit band-free dark gradients at the same `4 bytes/pixel` cost.
   - **Tier 2 — Mixed SDR + HDR Compositing (`RGBA16_FLOAT` Extended Linear / `RGB10A2` PQ)**: Promoted on demand only when the scene mounts HDR content (`hasHdrContent` flag) on an HDR-capable monitor (`hdrHeadroom > 1.0`).
     - **Relative linear SDR white anchoring**: Linear value `1.0` anchors strictly to the OS **SDR reference white level** (`sdrWhiteNits`, e.g., ~203 nits or the user's OS SDR brightness slider). Standard UI controls remain comfortable within `[0.0, 1.0]` while HDR images, gain maps, video frames, and specular accents illuminate `[1.0, hdrHeadroom]`.
     - **Live cross-monitor tone mapping**: Dragging a window between an HDR primary display and an SDR secondary display dynamically updates `hdrHeadroom`, applying smooth perceptual tone mapping and `OKLab` gamut compression without clipping highlights.

3. **Zero-Bundled-Library Native Color & HDR Integration**
   - **Windows (`platform-win32`)**: Queries monitor primaries, peak luminance, and OS SDR white level via FFM (`IDXGIOutput6::GetDesc1`, `DisplayConfigGetDeviceInfo`); promotes swapchains via `IDXGISwapChain4::SetColorSpace1` (`R16G16B16A16_FLOAT` scRGB or `RGB10A2` `G2084_P2020` PQ).
   - **macOS (`platform-macos`)**: Observes `NSScreen.colorSpace` and live `maximumExtendedDynamicRangeColorComponentValue` (EDR headroom) via Objective-C FFM; configures `CAMetalLayer` with `MTLPixelFormatRGBA16Float`, `ExtendedLinearDisplayP3`, and `wantsExtendedDynamicRangeContent = YES`.
   - **Linux & BSD (`platform-wayland` / `platform-x11`)**: Includes official Wayland **`color-management-v1.xml`** (`wp_color_manager_v1` / `wp_image_description_v1`) in the build-time pure-Java wire protocol generator (paired with Vulkan `VK_EXT_swapchain_colorspace` / `VK_EXT_hdr_metadata`), and reads X11 `_ICC_PROFILE` atoms with Depth 30 (`10-bit`) visuals.
   - **Android (`platform-android`)**: Queries `Display.isWideColorGamut()`, `getHdrCapabilities()`, and live `Display.getHdrSdrRatio()`, toggling `Window.setColorMode` (`WIDE_COLOR_GAMUT` / `HDR`) over `FP16` / `P3` / `BT2020_PQ` surfaces.
   - **WebAssembly (`platform-wasm`)**: Probes `(color-gamut: p3)` and `(dynamic-range: high)` media queries and configures WebGPU canvases with `colorSpace: 'display-p3'`, `format: 'rgba16float'`, and `toneMapping: { mode: 'extended' }`.
   - **Remote UI (`platform-remote`)**: Viewers report per-monitor `(gamut, sdrWhiteNits, hdrHeadroom, displayMedium)` to the host; `ScenePatch` preserves `64-bit Color` tags and CICP/ICC/GainMap image assets so final gamut conversion and HDR tone mapping execute natively on the viewer's display.

4. **Specialized Display Media Adaptation (`DisplayMedium`: E-Ink & Projectors)**
   - **`E_PAPER` (E-Ink / Bistable Monochrome & Grayscale Displays)**: Automatically disables transition animations, blinking carets, and smooth pixel scrolling in favor of **ghost-free page-stepped scrolling**; disables RGB subpixel AA, backdrop blurs, and translucent shadows; switches to crisp solid-border monochrome themes with optional 1-bit/4-bit **Atkinson dithering** in `kala-ui-render-cpu`; and emits partial fast-ink (`A2`/`DU` for low-latency pen/typing) vs. full ghost-clearing (`GC16`) refresh waveform hints.
   - **`PROJECTION_HIGH_AMBIENT` (Projectors & Sunlight-Readable Panels)**: Lifts dark-tone contrast separation, promotes minimum font stroke weights to prevent washed-out thin glyphs at distance, and honors `WindowInsets.overscan` safe margins.

### 5.10 Cross-Platform Windowing, Safe Geometry, Multi-Monitor HiDPI, and OS Integration (`kala-ui-platform-*`)

Every platform backend implements the unified `PlatformBackend` SPI (window lifecycle, heterogeneous multi-monitor & fractional HiDPI management, `PresentMode` pulse scheduling, native multi-touch/stylus/trackpad/rotary/controller streams, `HapticFeedback` & multi-channel rumble, contextual `Command` surface projections, **structured `ViewportSafeGeometry`**, **foldable `DisplaySegments` & `FoldPosture` (`hingeBounds`, occlusion, and `FLAT` vs. `HALF_OPENED` tabletop/book postures via Android `WindowInfoTracker` & Web `Viewport Segments` so `SplitView`s and popups never straddle physical creases)**, **IME & Autofill/Passkey integration**, clipboard/drag-and-drop, and OS dark/light theme & accent color observation).

- **Fine-Grained `ViewportSafeGeometry` (Cutouts, Waterfall Edges, & Rounded Corners)**:
  - Goes beyond coarse 4-edge rectangles by exposing `safePadding` (guaranteed unobstructed inner box), **`cutoutRects`** (exact camera punch-hole / notch / Dynamic Island rectangles so custom headers and game HUDs can utilize screen space flanking cutouts), **`waterfallInsets`** (curved waterfall display edges where backgrounds bleed full-width while interactive controls inset onto flat glass), **`screenCornerRadii`** (physical corner radii for concentric bottom bars), and **`systemGestureInsets` with automatic `systemGestureExclusionRects` writeback** (preventing edge sliders/drawers from accidentally triggering OS back-swipe exits).
- **Heterogeneous Multi-Monitor Management & True Fractional HiDPI**:
  - **Strict `dp` vs. physical `px` separation**: Never resorts to blurry 2x-render-then-downsample hacks on `125%` / `150%` displays; framebuffers allocate at exact physical pixel dimensions with `snapToPixel(coord, renderScale)`, backed on Wayland by pure-Java **`wp-fractional-scale-v1.xml` + `wp-viewporter.xml`**.
  - **Seamless cross-monitor dragging & hot-plug recovery**: Adopts `PER_MONITOR_AWARE_V2` suggested rects on Windows `WM_DPICHANGED` (eliminating cross-border resize ping-pong), observes macOS `DidChangeBackingProperties` and Wayland `wl_surface.enter/leave(wl_output)` to switch `renderScale`, VSync rate, and `hdrHeadroom` seamlessly, and **auto-recovers off-screen windows** onto the primary `workArea` whenever external monitors disconnect.

To remain strictly a fast, low-footprint **2D UI engine** while preserving zero-cost compatibility with strict windowing protocols (Wayland) and spatial panel environments (VR/MR), all surfaces uphold three core contracts:
1. **No global screen-coordinate assumptions (Anchor-Relative Sub-Surfaces)**: Popups, menus, tooltips, and child dialogs position declaratively via **parent-relative anchor rectangles, placement/flip rules, and optional logical elevation** rather than global `(screenX, screenY)` pixel coordinates—natively matching both Wayland `xdg_positioner` and spatial depth-offset layers.
2. **Premultiplied-alpha surfaces & dynamic `renderScale`**: Root surfaces support transparent/rounded compositor backgrounds and live `renderScale` updates (accommodating both cross-monitor DPI changes and viewing-distance PPD changes in spatial headsets).
3. **Compositor-direct 2D swapchains**: Surfaces submit directly to OS/XR 2D composition layers rather than resampled 3D meshes, keeping typography razor-sharp.

- **Windows (`platform-win32`)**
  - Direct FFM bindings to system `user32.dll`, `kernel32.dll`, `gdi32.dll`, `dwmapi.dll`, `shcore.dll`, `msctf.dll` (**modern `TSF` via static FFM COM VTables**), and `imm32.dll`, driving unified mouse, multi-touch, precision touchpad, and pen/eraser input (`GetPointerPenInfoHistory` `PEN_FLAG_ERASER` / `INVERTED` / `BARREL`) natively via **`WM_POINTER*`**; binds `xinput1_4.dll` / `GameInput.dll` via FFM for controllers and projects commands onto taskbar thumb-buttons / `RadialController` / `SMTC`.
  - CPU path presents zero-copy pixel buffers via `CreateDIBSection` / `SetDIBitsToDevice`; GPU path binds system-provided `d3d11.dll` + `dxgi.dll` (or `vulkan-1.dll`) via FFM.
- **macOS (`platform-macos`)**
  - FFM bindings to `libobjc.A.dylib` (`objc_getClass`, `sel_registerName`, `objc_msgSend`), `CoreFoundation`, and `CoreGraphics` to drive `NSApplication`, `NSWindow`, and `NSView` (handling phased trackpad `NSEvent` scrolling/magnification, `NSHapticFeedbackManager`, `NSPointingDeviceTypePen`/`Eraser`, `GameController.framework`, global `NSMenu`, runtime-detected **`NSTouchBar`** for Touch Bar Macs & iPad Sidecar, and full `NSTextInputClient` IME); GPU path targets `Metal.framework` and `CAMetalLayer`.
- **Linux & BSD (`platform-wayland` / `platform-x11`)**
  - **Pure-Java wire protocol clients**: Uses `java.nio.channels.SocketChannel` with native `UnixDomainSocketAddress` support, paired with build-time code generators reading official Wayland XML (`wayland.xml`, `xdg-shell.xml`, `text-input-unstable-v3.xml`, `tablet-v2.xml` with `zwp_tablet_tool_v2` pen/eraser/proximity, `pointer-gestures-unstable-v1.xml`, `wl_touch`, and `wl_pointer` `axis_source`) and XCB XML (`xproto.xml`, `shm.xml`, `xinput.xml` with **`XInput2`** multi-touch & tablet valuators) specifications to generate **100% pure-Java Wayland and X11 protocol clients**.
  - Connects directly to **`Fcitx5` and `IBus` over pure-Java D-Bus** for reliable X11/Wayland IME, reads gamepads and rumble via pure-Java NIO over `/dev/input/event*` (`evdev`), and exports global menus & `MPRIS2` media controls over D-Bus. Requires only minimal POSIX `libc` FFM calls (`memfd_create` / `shm_open`, `mmap`, and `sendmsg` `SCM_RIGHTS`), supporting Linux, FreeBSD, OpenBSD, and NetBSD without `libwayland-client.so` or `libX11.so`; GPU path binds `libvulkan.so.1` via FFM.
- **Android (`platform-android`)**
  - Pure-Java integration with Android `Activity` / `View` / `SurfaceView`, `Choreographer` frame callbacks, `WindowInsetsAnimation` (smooth virtual keyboard avoidance), multi-pointer `MotionEvent` (historical samples & `TOOL_TYPE_STYLUS` / `TOOL_TYPE_ERASER`), `InputDevice` (`SOURCE_GAMEPAD` / `SOURCE_DPAD` for handhelds & Android TV remotes), `HapticFeedbackConstants`, and `InputConnection` + `CursorAnchorInfo` IME APIs; renders via CPU `Bitmap`/`Surface` blits or `GLES30` / Vulkan.
- **WebAssembly (`platform-wasm`)**
  - Targets **WasmGC** via **GraalVM WebImage (`native-image --tool:svm-wasm`)** and **TeaVM WasmGC**.
  - Bridges browser `<canvas>` (WebGPU / WebGL2 / Canvas2D with `touch-action: none` to prevent browser scroll/zoom hijacking), `requestAnimationFrame`, W3C `PointerEvent` (`button == 5` stylus eraser, `twist`) / Keyboard Events, W3C `Gamepad API`, `navigator.mediaSession`, `visualViewport` virtual-keyboard insets, and **W3C `EditContext` API (with caret-positioned transparent `<textarea>` fallback)** for browser IME & clipboard integration.
- **Spatial / XR 2D Panels *(optional future backend: OpenXR / Android XR / WebXR Layers)***
  - Without introducing 3D layout overhead into `kala-ui-core`, the three surface contracts above allow rendering windows and anchor-relative popups directly into high-clarity compositor layers (**OpenXR `XrCompositionLayerQuad` / `Cylinder`** via FFM `openxr_loader`, **Android XR**, or **WebXR Layers**), including acting as a multi-window **Remote Spatial Viewer** for desktop workloads.

### 5.11 Multi-Window Lifecycle, Merged Titlebars, Taskbar/Tray, and System Menus

To deliver first-tier desktop polish without bundled native helpers, `kala-ui` models window chrome, multi-window coordination, shell integration, and global menu bars declaratively:

1. **Merged Custom Titlebars & Native Window Chrome Fusion (`TitlebarMode.MERGED`)**
   - Avoids naive undecorated popup hacks (`WS_POPUP` + manual Java coordinate dragging) that break OS window shadows, minimize animations, cross-DPI dragging, and window-manager tiling.
   - Widgets in custom headers declare `WindowChromeRole` hit regions (`DRAG_AREA`, `MINIMIZE_BUTTON`, `MAXIMIZE_BUTTON`, `CLOSE_BUTTON`) and consume reactive **`WindowInsets.captionControls`** safe insets:
     - **Windows 10/11**: Retains `WS_OVERLAPPEDWINDOW | WS_THICKFRAME` (preserving rounded corners, DWM shadows/animations, and optional **Mica / Acrylic** backdrop materials), strips the default title bar via `DwmExtendFrameIntoClientArea` + `WM_NCCALCSIZE`, and answers **`WM_NCHITTEST`** from cached hit regions—returning `HTCAPTION` over drag zones and **`HTMAXBUTTON`** over the maximize button so **Windows 11 Snap Layouts flyouts** trigger natively on custom-drawn titlebars.
     - **macOS**: Uses `NSWindowStyleMaskFullSizeContentView` with a transparent titlebar while **retaining real native Traffic Light buttons** (vertically centered inside custom header heights and exposed via `WindowInsets.captionControls`, preserving hover grouping, green-button screen-tiling menus, and `NSVisualEffectView` vibrancy) and delegating drags via `NSWindow performWindowDragWithEvent:`.
     - **Linux & BSD**: Negotiates Wayland CSD/SSD via `xdg-decoration-unstable-v1.xml`, delegates move/resize/window menu directly to the compositor (`xdg_toplevel.move`, `resize`, and **`show_window_menu`** on right-click while honoring desktop caption-button order), and sends X11 **`_NET_WM_MOVERESIZE`** client messages for native WM edge snapping.

2. **Multi-Window Architecture, Non-Blocking Modality, & Cross-Window Drag-and-Drop**
   - **Zero-duplication shared resources**: All windows in a process share a single GPU `Device`, shared Glyph and Image Cache Atlases, and `mmap` font tables while maintaining independent per-window `renderScale`, `hdrHeadroom`, and on-demand `Pulse` dirty states.
   - **Non-blocking asynchronous modality**: Prohibits re-entrant nested event loops (`showAndWait()`), expressing `WINDOW_MODAL` (macOS native Sheets / Wayland `xdg_toplevel.set_parent` & `xdg-dialog-v1`) and `APPLICATION_MODAL` workflows via `CompletableFuture<R>` and reactive state—remaining 100% compatible with single-threaded Wasm runtimes.
   - **Cross-window DnD & adaptive multi-surface projection**: Supports zero-serialization intra-process drag-and-drop (enabling browser/IDE-style **tab tear-off into new windows and re-docking**) alongside native OS inter-process DnD (Win32 OLE, macOS `NSDraggingInfo`, Wayland `wl_data_device`, X11 `XDND`, Web DnD). Secondary windows multiplex via `windowId` over Remote UI sessions and automatically project as **in-surface modal overlays** on single-surface hosts (Android phones and single-canvas Wasm).

3. **Taskbar, Dock, and Modern System Tray Integration**
   - **Progress, badges, & user attention**: Windows FFM `ITaskbarList3` (normal/paused/error progress bars & overlay badges) and `FlashWindowEx`; macOS `NSDockTile` progress/badges and `NSApp requestUserAttention:`; Linux/BSD pure-Java D-Bus **`com.canonical.Unity.LauncherEntry`** (progress & unread counts across KDE/GNOME) plus Wayland **`xdg-activation-v1.xml`** / X11 `_NET_WM_STATE_DEMANDS_ATTENTION`; Web `navigator.setAppBadge()`.
   - **App grouping & Jump Lists**: Explicit `appId` binding (Win32 `SetCurrentProcessExplicitAppUserModelID`, Wayland `set_app_id`, X11 `WM_CLASS`) and projection of declarative `CommandGroup`s onto Windows Jump Lists and macOS Dock context menus.
   - **System Tray / Status Notifier**: Win32 FFM `Shell_NotifyIconW` (anchoring custom `kala-ui` popups), macOS `NSStatusItem` (dark/light adaptive template icons & popovers), and Linux/BSD pure-Java D-Bus **`org.kde.StatusNotifierItem` + `dbusmenu`** (replacing legacy X11-only XEmbed trays).

4. **macOS System Menu Bar (`NSMenu`) & Semantic `MenuRole`s**
   - **Per-window menu switching & windowless Dock residency**: Dynamically updates the global `NSMenu` hierarchy as window focus changes and supports macOS's stay-alive-after-last-window-closed lifecycle (keeping the Dock icon and global menu active for `Cmd+N` / Preferences).
   - **Standard semantic `MenuRole` routing**: Commands tagged with `ABOUT`, `SETTINGS` (`Cmd+,`), `SERVICES`, `HIDE`, `QUIT`, `WINDOW_LIST`, or `HELP_SEARCH` automatically populate macOS's native **Application, Services, Window, and searchable Help** menus while mapping idiomatically to in-window menus on Windows and Linux.
   - **Single-fire accelerator arbitration**: Coordinates `performKeyEquivalent:` with `FocusScope` shortcut dispatch so `Cmd+Key` bindings never double-fire across native menu items and widget key listeners.

5. **Sandboxed Portals, Permissions, Biometrics, Notifications, & Vector Printing (`kala-ui-print`)**
   - **Portal-first sandboxing & `PermissionCapability`**: File/directory pickers and external URI launches prioritize zero-permission OS security portals (Linux/BSD pure-Java D-Bus **`org.freedesktop.portal.Desktop` XDG Portals**, Win32 `IFileDialog`, macOS `NSOpenPanel`, Android SAF, Web File System Access API), complemented by non-blocking `requestPermission(Window, Permission)` for gated capabilities (notifications, clipboard read).
   - **Window-bound Biometrics, Notifications, Intents, & System Beep**: Sparse SPIs bridge window-parented OS biometric verification (Windows Hello, macOS Touch ID, Android `BiometricPrompt`, WebAuthn), actionable native notifications (Win32 Toast, macOS `UNUserNotificationCenter`, Linux D-Bus `org.freedesktop.Notifications`, Android/Web), external App Intent / URL-scheme deep-link routing into `Command`s, and minimal `SystemSound.beep()` alert cues.
   - **Vector PDF Printing (`kala-ui-print`)**: Serializes paginated `kala-ui-scene` trees (preserving crisp vector paths, tables, and subsetted `RTL` / `VERTICAL_LR` Mongolian glyphs) through a pure-Java **`PdfSceneBackend`** into vector PDF streams handed directly to OS print dialogs and **pure-Java HTTP/IPP CUPS** print spools on Linux/BSD.

### 5.12 Text Input, Rich Text Editing, Data Transfer (Clipboard / DnD), and Autofill

Decoupled from raw physical `KeyEvent`s, text input operates through a stateful, duplex **`TextInputSession`** protocol between editable controls and `PlatformBackend`:

1. **Core `TextInputSession` Guarantees (`kala-ui-core`)**
   - **Monotonic `sessionId` isolation (race-free focus transitions)**: Focusing an editable widget opens a session with a monotonically increasing `sessionId`. Blurring atomically executes the control's commit/discard policy and resets the platform context; any late asynchronous `Preedit` or `CommitText` events carrying a stale `sessionId` (during rapid focus clicks or high-RTT remote sessions) are safely isolated and never leak into newly focused fields.
   - **Multi-clause styled `Preedit` & writing-mode-aware anchoring**: Composition strings carry segmented **clauses** (distinguishing unconverted thin underlines from the active **target converted clause** highlight and intra-preedit caret offset for Japanese and full-sentence Pinyin IMEs). Controls report exact physical **target-clause bounding boxes**, automatically shifting preedit underlines to column edges and guiding candidate popups beside/below vertical lines in `VERTICAL_LR` Traditional Mongolian and `VERTICAL_RL` CJK.
   - **`SurroundingText`, reconversion, & encoding boundary safety**: Supports context-sensitive IME prediction, **reconversion** of already-committed selections, and `deleteSurroundingText` mutations—centrally translating between **UTF-8 byte offsets** (Wayland / D-Bus), **UTF-16 code units** (Windows / macOS / Android / Wasm), and **UAX #29 grapheme clusters** so surrogate pairs, emoji, and Mongolian variation selectors are never split mid-codepoint.
   - **`TextInputPurpose` & secure `PASSWORD` isolation**: Declares input semantics (`DEFAULT`, `PASSWORD`, `NUMBER`, `DECIMAL`, `EMAIL`, `URL`, `SEARCH`) and `ImeAction`s; `PASSWORD` mode strictly instructs the OS to suspend IME dictionary learning and cloud prediction.

2. **Zero-Bundled-Library Native IME Bridges**
   - **Windows (`platform-win32` — Modern `TSF` + `imm32` Fallback)**: Implements **`ITextStoreACP2` (Text Services Framework)** using the same zero-C++ static FFM COM VTable pattern as UIA (with `imm32.dll` fallback for legacy third-party IMEs)—unlocking automatic touch-keyboard invocation on Windows tablets, `Win + .` emoji/clipboard history context, `Win + H` voice dictation, and selection reconversion.
   - **macOS (`platform-macos` — `NSTextInputClient`)**: Bridges `setMarkedText:selectedRange:replacementRange:`, `insertText:`, `attributedSubstringForProposedRange:`, and `firstRectForCharacterRange:` (returning Cocoa-flipped target-clause bounds) alongside dead-key accent composition.
   - **Linux & BSD (`platform-wayland` / `platform-x11` — Wayland `text-input-v3` + Pure-Java D-Bus `Fcitx5` / `IBus`)**: Combines generated pure-Java Wayland `zwp_text_input_v3` with direct **pure-Java D-Bus `Fcitx5` (`org.fcitx.Fcitx.InputContext1`) and `IBus` clients** (plus pure-Java Compose Key dead-key tables)—eliminating legacy X11 XIM thread hangs and `(0, 0)` candidate-window misplacement across X11 and lightweight Wayland compositors.
   - **Android (`platform-android` — `InputConnection` + `CursorAnchorInfo`)**: Synchronizes `setComposingText`, `commitText`, `deleteSurroundingTextInCodePoints`, and live character-bound matrices via `updateCursorAnchorInfo`.
   - **WebAssembly (`platform-wasm` — `EditContext` + Caret-Positioned `<textarea>`)**: Uses the modern canvas-native **W3C `EditContext` API** on supporting engines and falls back cleanly to a zero-chrome transparent `<textarea>` dynamically anchored at the physical caret rectangle `(x, y, lineHeight)` so desktop candidate popups never jump off-screen and mobile virtual keyboards work natively.
   - **Remote UI (`platform-remote` — `0ms` Local Candidate Popups)**: The viewer runs its local OS/browser IME with `0ms` candidate-window latency anchored to predicted caret bounds, streaming `sessionId`-sequenced multi-clause `Preedit` and `CommitText` frames reconciled smoothly as the host updates line-wrapped `CaretBounds`.

3. **System Password Managers, Autofill, & Passkeys (`AutofillRole` & `AutofillFormContext`)**
   - Sparse form annotations (`USERNAME`, `EMAIL`, `CURRENT_PASSWORD`, `NEW_PASSWORD`, `ONE_TIME_CODE`, `CREDIT_CARD`) group editable fields into `AutofillFormContext`s with zero-bundled-library native bridges: Android **`AutofillManager`** (`onProvideAutofillVirtualStructure` anchoring password-manager popups directly to virtual widget bounds), Wasm `autocomplete` + **Credential Management / WebAuthn**, macOS **`AuthenticationServices.framework`** (Passkeys & autofill) + Keychain, Windows FFM **`WebAuthn.dll` (Windows Hello Passkeys)** + Credential Vault, and Linux/BSD pure-Java D-Bus **`org.freedesktop.secrets` (Secret Service API)** across GNOME Keyring, KDE Wallet, and KeePassXC—enforcing strict masked-field redaction across logs, semantics, and encrypted Remote UI inputs.

4. **Rich Text Document Model, Inline Widget Embeds, & IME-Aware Undo/Redo**
   - **Piece Table / B-Tree Rope backing**: Multi-line rich-text and code editors build on an immutable-snapshot **Piece Table / Rope** indexed by lines, UTF-8/UTF-16 offsets, and UAX #29 grapheme clusters—delivering $O(\log N)$ mid-document edits, zero-copy snapshots for background virtual-thread syntax highlighting/spellcheck, and paragraph-level layout virtualization.
   - **Attributed spans & inline atomic widget embeds**: Supports arbitrary styled ranges (typography, `64-bit` colors, wavy diagnostic underlines, links) plus **inline atomic embeds** (emoji stickers, `@mention` tag chips, or arbitrary compact `Widget`s treated as `(inlineSize, blockSize, baselineOffset)` inline boxes across LTR, RTL Bidi, and `VERTICAL_LR` Mongolian flows).
   - **IME-aware transactional Undo/Redo**: Coalesces rapid typing into atomic undo transactions while strictly isolating intermediate IME `Preedit` mutations so only finalized `CommitText` edits enter the undo history.

5. **Multi-MIME Lazy Clipboard, Linux `PRIMARY` Selection, & Rich Drag-and-Drop**
   - **Shared multi-MIME `DataTransfer` with promise rendering**: Clipboard and drag-and-drop share a unified `DataTransfer` model supporting `text/plain`, sanitized `text/html` span round-tripping, `text/uri-list`, `image/png`, and zero-serialization intra-process Java object references. Writers register lazy `DataProvider` promises invoked only when a target actually pastes (Win32 `WM_RENDERFORMAT` / OLE `IDataObject`, macOS `NSPasteboardItemDataProvider`, Wayland `wl_data_source` pipe fd, X11 `SelectionRequest`), while reads return non-blocking `CompletableFuture`s (matching Wasm `navigator.clipboard` permissions and on-demand Remote UI pulls).
   - **Unix dual-selection semantics**: Natively supports both explicit `CLIPBOARD` (`Ctrl+C/V`) and Linux/BSD **`PRIMARY` selection** (select-to-copy, middle-click-to-paste via pure-Java Wayland `wp-primary-selection-v1` and X11 `PRIMARY`).
   - **Productivity Drag-and-Drop**: Supports custom translucent `kala-ui-scene` drag-preview surfaces (Wayland `start_drag` icon surface / Win32 / macOS drag images), distance-accelerated `ScrollNode` edge auto-scrolling, `500 ms` spring-loaded folder/tab auto-expansion, live modifier-driven `COPY / MOVE / LINK` insertion indicators, and flow-controlled chunked file-drop streaming in Remote UI.

### 5.13 Unified Semantics, Accessibility (A11y), Deterministic Testing, and AI Agent Control

OS screen readers, headless UI tests, command palettes, remote automation scripts, and AI agents all ask the exact same three questions: *"What semantic elements exist, what are their current states, and what actions can I invoke?"* Rather than building separate ad-hoc mechanisms, `kala-ui` unifies them onto a single **lazily activated duplex Semantic & Action Bus (`SemanticTreePatch` + `SemanticActionRequest` + `CommandRegistry`)**:

1. **Lazy Activation & Multi-Consumer Semantic Graph (Zero Cost When Unsubscribed)**
   - **Built-in semantics via Lookless Controls**: Standard widget `Behavior` state machines natively expose `Role` (`BUTTON`, `TEXT_BOX`, `TAB`, `COMBO_BOX`, `TREE_ITEM`, etc.), state flags (enabled, focused, checked, expanded, selected, busy), values/ranges, and executable **`SemanticAction`s** (`CLICK`, `FOCUS`, `SET_TEXT`, `SET_SELECTION`, `EXPAND`/`COLLAPSE`, `SCROLL_INTO_VIEW`) with zero boilerplate; custom overrides (`accessibleName`, locale-invariant **`semanticId` / `testTag`**, `liveRegion`, relationship edges) live in sparse capability slots.
   - **On-demand subscription**: While zero semantic consumers are attached, `kala-ui` allocates and diffs **zero** semantic tree structures. Attaching *any* consumer (an OS screen reader, `kala-ui-test`, a remote automation client, or an AI agent endpoint) materializes an initial snapshot and emits incremental **`SemanticTreePatch`** batches during step 4 of each `Pulse`.
   - **Virtualization-preserving & writing-mode-accurate**: Virtualized containers annotate visible items with `(posInSet, setSize)` and honor `SCROLL_INTO_VIEW` paging without de-virtualizing datasets; semantic text nodes expose logical reading order alongside exact character/grapheme physical `Character Extents` across RTL Bidi and `VERTICAL_LR` Traditional Mongolian columns (enabling native OS **refreshable Braille displays and Braille keyboards** via `UIA ITextProvider`, `NSAccessibility`, `AT-SPI2` `BrlTTY`, and Android `BrailleIme`).

2. **Coordinate-Free Deterministic UI Testing (`kala-ui-test`, No Screen Reader Required)**
   - Mounts components inside a pure-Java **`HeadlessTestPlatform`** (requiring zero OS windows, zero GPUs, and zero active OS screen readers) to run millisecond-speed deterministic JUnit suites:
     - **Role, name, & `testTag` locators**: Queries elements semantically (`byRole(Role.BUTTON, "Launch")` or locale-invariant `byTestTag("launch-btn")`) and dispatches `SemanticAction`s directly—never relying on brittle `(x, y)` pixel coordinates.
     - **Deterministic virtual clock**: Advances `Pulse` ticks, spring/timeline animations, and timers explicitly (`advanceTime(Duration.ofMillis(300))`) with **zero `Thread.sleep` flakiness**, while optionally invoking pure-Java **`kala-ui-render-cpu`** for pixel-exact golden snapshot regression tests in headless CI containers.

3. **Command Discovery, Scripted Remote Control, & Opt-In AI Agent / MCP Endpoint**
   - **Unified action & command discovery**: Combines the live semantic widget tree with the active **`CommandRegistry`** catalog—allowing `Ctrl+K` command palettes, scripts, and AI agents to discover and invoke even commands nested inside unopened submenus along with their typed parameter schemas.
   - **Structured AI Agent control (zero screenshot pixel-guessing)**: When explicitly enabled via an opt-in local socket / MCP adapter or in-process SDK, AI agents inspect compact semantic snapshots and execute atomic `SemanticAction` / `ExecuteCommand` requests synchronized to `Pulse` idle convergence—cutting token overhead and eliminating DPI/scroll misalignment.
   - **Security & privacy gate**: External automation endpoints are disabled by default; when authorized, **`TextInputPurpose.PASSWORD`** values remain strictly redacted and high-privilege commands support confirmation hooks.

4. **Zero-Bundled-Library Native OS Assistive Bridges**
   - **Windows (`platform-win32` — UI Automation via FFM COM VTables)**: Shared static COM VTable `MemorySegment`s (`IRawElementProviderSimple`, `Fragment`, `FragmentRoot`, `IInvokeProvider`, `IValueProvider`, `ITextProvider`) backed by build-time registered FFM `Linker.upcallStub`s and tiny off-heap node headers `(vtablePtr, refCount, windowId, nodeId)` via `UIAutomationCore.dll` (`WM_GETOBJECT`).
   - **macOS (`platform-macos` — `NSAccessibility` via Objective-C Runtime FFM)**: Lightweight Objective-C proxy class (`objc_allocateClassPair` / `class_addMethod`) holding `nodeId`, answering VoiceOver selectors via static FFM upcalls and posting `NSAccessibilityPostNotification` events.
   - **Linux & BSD (`platform-wayland` / `platform-x11` — Pure-Java D-Bus `AT-SPI2` Client)**: Pure-Java D-Bus wire protocol over `UnixDomainSocketAddress` generated from official AT-SPI2 introspection XML (`Accessible`, `Component`, `Action`, `Text`, `Value`) without `libatk` or `libdbus`.
   - **Android (`platform-android` — `AccessibilityNodeProvider`)**: Maps integer `nodeId`s 1:1 to Android `virtualViewId`s for TalkBack and Switch Access.
   - **WebAssembly (`platform-wasm` — Lazy ARIA Semantic DOM Overlay)**: Lazily mounts a transparent positioned HTML / Shadow DOM overlay over `<canvas>` for desktop screen readers and mobile touch-to-explore.
   - **Remote UI (`platform-remote` — Network-Transparent Semantics)**: Streams `SemanticTreePatch` deltas and routes `SemanticActionRequest`s over the wire for both remote viewer OS screen readers and headless remote automation controllers.

5. **Visual, Motion, and Cognitive Accessibility Signals**
   - `PlatformBackend` continuously syncs OS-level accessibility preferences into global reactive signals:
     - **`prefersReducedMotion`**: Automatically degrades spring/translation animations in the `Pulse` engine to instant transitions or subtle cross-fades.
     - **`highContrast` / `forcedColors`**: Switches `Theme` tokens to WCAG AAA high-contrast palettes with explicit solid borders and zero reliance on translucent shadows.
     - **`prefersReducedTransparency`**: Disables `LayerNode` backdrop blurs in favor of opaque surfaces (also saving memory and fill-rate).
     - **`textScaleFactor`**: Scales typography independently of physical monitor DPI `renderScale`, reflowing logical layouts cleanly without clipping.
   - **`:focus-visible` modality**: Distinguishes pointer focus from keyboard/switch navigation so high-contrast dual-ring focus indicators always appear during keyboard traversal.

### 5.14 Localization and Internationalization Architecture (`kala-ui-core` & `kala-ui-i18n`)

Localization splits strictly into a **zero-bloat reactive core contract** (built into `core` and `media`) and an **optional build-time compiled formatting module** (`kala-ui-i18n`):

1. **Core Reactive `Locale` & Typography Coupling (`kala-ui-core` & `kala-ui-media`)**
   - **Scoped reactive `Signal<Locale>` (no global `Locale.getDefault()` reliance)**: Each session or window owns an independent `Signal<Locale>` overridable per subtree via `ScopedValue`. Mutating the locale triggers **live in-place language hot-switching** on the next `Pulse` without restarting the app, destroying widget state, or polluting concurrent sessions on multi-tenant remote hosts.
   - **Automatic `WritingMode`, OpenType `locl`, & Font Fallback adaptation**: Unless explicitly overridden, `Locale` changes automatically derive default `WritingMode` and `TextDirection` (e.g., `ar`/`he`/`fa` → `HORIZONTAL_TB + RTL`; `mn-Mong` → `VERTICAL_LR + LTR`), map BCP 47 tags to **OpenType `GSUB` `locl` (Localized Forms)** language system tags, reorder system **Font Fallback chains** (preventing CJK Han-unification "ransom-note" glyph mismatches across `zh-Hans`, `zh-Hant-TW/HK`, `ja-JP`, and `ko-KR`, as well as Cyrillic/Turkic/Arabic regional forms), and apply locale-specific line-breaking tailoring (e.g., Japanese Kinsoku).
   - **Automatic Bidi interpolation isolation**: Dynamic message interpolation wraps arguments in Unicode bidirectional isolate controls (**`U+2068 FSI` ... `U+2069 PDI`**) by default so mixed LTR/RTL values (such as Latin filenames inside Arabic sentences) never corrupt surrounding punctuation or word order.
   - **Reflection-free `MessageSource` SPI**: Built-in control chrome (context menus, dialogs, pickers) and default accessibility role/action descriptions resolve through a minimal functional SPI.

2. **Optional Build-Time Compiled `kala-ui-i18n` Module**
   - **Zero `ResourceBundle` reflection & zero CLDR binary bloat**: Avoids legacy `java.util.ResourceBundle` lookup overhead and avoids bundling full JDK CLDR data (`-H:+IncludeAllLocales`, which adds ~15–20 MB to `native-image` binaries and bloats Wasm bundles).
   - **Compile-time strongly-typed messages & pruned plural rules**: Modeled on **ICU MessageFormat 2.0 (MF2) / Project Fluent** (natively supporting multi-way plural categories in Slavic/Arabic languages and grammatical variants). A Gradle build-time compiler validates resource files, generates **strongly-typed Java accessors** (catching missing keys or mismatched parameters at compile time), packs compact binary string tables, and emits pure-Java CLDR plural rules **pruned strictly to the application's enabled locales**—while providing a reflection-free streaming loader for external community language packs.

### 5.15 Remote Rendering Architecture (`kala-ui-platform-remote`)

Built directly on the unidirectional `ScenePatch` (and optional `SemanticTreePatch`) seam, any `kala-ui` application—including multi-window workflows multiplexed by `windowId`—can run remotely without modifying widget or application code:

1. **Session Negotiation**: The viewer connects to the host over TCP, Unix Domain Socket, WebSocket, or QUIC, advertising viewport dimensions, `renderScale`, preferred user `Locale`s, accessibility/automation capabilities, color profiles, and cached asset digests.
2. **Incremental Asset Streaming**:
   - Images are deduplicated by content hash (PNG/WebP for static assets; pure-Java QOI for low-latency dynamic bitmap updates).
   - Typography streams on-demand glyph outlines/atlas tiles or dynamically subsetted font chunks rather than multi-megabyte raw font files.
3. **Incremental Scene & Semantic Patching**: Each `Pulse` transmits only added/removed node IDs and mutated property deltas using compact variable-length binary encoding.
4. **Latency Hiding**:
   - **Client-side predicted compositing & touch physics**: `ScrollNode` translations (including **1:1 touch direct manipulation and ballistic fling momentum** on mobile/tablet viewers), cursor shape changes, and local hover/focus highlights apply immediately on the client compositor and reconcile smoothly with authoritative host frames.
   - **Cooperative remote IME & semantics**: The client performs native OS/browser IME composition locally (streaming `Preedit` text and caret bounds so candidate popups anchor with zero network lag) and bridges local screen readers or remote automation controllers via `SemanticTreePatch` / `SemanticActionRequest`.

### 5.16 Hot Reload (JBR DCEVM) and Lightweight Built-in DevTools (`kala-ui-devtools`)

Packaged as an optional development module (`0 bytes` in production distributions when omitted, and strictly reflection-free so the UI overlay also runs inside debug `native-image` and remote sessions), `kala-ui-devtools` provides instant hot reload and low-overhead diagnostics:

1. **State-Preserving Strong Hot Reload on JetBrains Runtime (JBR DCEVM)**
   - **First-class JBR DCEVM integration**: Engineered specifically around JetBrains Runtime's `-XX:+AllowEnhancedClassRedefinition` (supporting arbitrary additions/removals of methods, synthetic `lambda$build$N` closures, fields, and inner classes) as well as `HotswapAgent` and IDE JDWP HotSwap.
   - **Targeted redefinition interception**: A minimal `java.lang.instrument.ClassFileTransformer` intercepts `classBeingRedefined != null` and traces synthetic lambda or anonymous-class updates back to their enclosing `Component`, `Skin`, or `Theme` classes.
   - **Sub-millisecond in-place remounting**: Because live `Component` instances survive DCEVM redefinition on the heap with their `Signal` field values intact, the runtime calls `effectScope.dispose()` to detach stale lambda subscriptions, re-invokes the updated `this.build()`, reconciles focus, text selection, and `ScrollNode` / `VirtualList` scroll offsets by logical path/ID, and schedules a targeted `Pulse`—updating both local windows and attached Remote UI viewers in `< 1 ms` without losing application state.
   - **Live asset & i18n reload**: A pure-Java NIO `WatchService` monitors icons (PNG/SVG), fonts, shaders, and `kala-ui-i18n` files, invalidating asset caches and streaming incremental `ScenePatch` updates immediately on file save.

2. **Lightweight Built-in Diagnostic Overlay & Inspector**
   - Rendered directly via `kala-ui-scene` primitives and toggled via hotkey (e.g., `F12`) with zero external tool dependencies:
     - **Layout, writing-mode, & pixel-grid overlay**: Element picker displaying content/padding/gap boxes, logical `inline × block` vs. physical snapped pixel dimensions, `Alphabetic` and `Central` (Mongolian *Nirugu*) baselines, expanded `44×44 dp` touch hit-test slop, `FocusScope` 2D navigation arrows, and `A11yRole` badges.
     - **Dirty-rect & CPU tile paint flashing**: Flashes per-frame Dirty Rects and active `32×32` software rasterizer tiles to immediately expose rogue background signal mutations that violate the `0 FPS` idle guarantee.
     - **`Pulse` phase profiler & zero-allocation sentinel HUD**: Compact frame-timing bar splitting `Signal/Style Pull`, `Layout`, `Scene Sync`, and `Raster/GPU Submit` durations, plus thread allocation-byte monitoring on JVM dev runs that flags unexpected per-frame heap allocations during steady-state scrolling or animation.
     - **Style precedence & signal provenance inspector**: Shows per-widget sparse slot memory footprint, the winning/overridden layers of the style value-precedence stack, and causal upstream `Signal` invalidation traces (*"Why did this update?"*).
     - **One-click live environment simulator**: Hot-toggles `RTL` mirroring, `VERTICAL_LR` Traditional Mongolian vertical layout, `200%` `textScaleFactor`, `highContrast`, `prefersReducedMotion`, global **`0.1x` slow-motion animation time dilation**, `PresentMode.UNCAPPED` benchmarking, SDR/HDR headroom clamping, and simulated remote network latency / `ScenePatch` `KB/s` bandwidth telemetry without altering host OS settings.

### 5.17 Game Engine, 3D Viewport, and In-Game Overlay Foundations

Without adding a single byte of memory overhead or idle CPU cost to standard desktop applications, five zero-cost extension hooks allow `kala-ui` to serve both **as a foundation for 2D/hybrid game engines (FXGL-class) and DCC/level editors**, and **in reverse as an embeddable in-game UI overlay library (NoesisGUI / RmlUi-class)**:

1. **High-Throughput 2D Worlds (`SpriteBatchPrimitive`)**: 2D game engines and particle/tilemap systems update flat ECS arrays and submit them through a single `SpriteBatchPrimitive` node—bypassing per-entity widget overhead while leveraging `kala-ui`'s HDR bloom headroom, atlas management, and SIMD/GPU batching.
2. **Zero-Copy 3D & Video Viewports (`ExternalSurfacePrimitive`)**: External 3D engines (`vulkan4j`, LWJGL, native renderers) and hardware video decoders share GPU textures directly via OS handles (DXGI Shared Handle, `IOSurface`, `DMA-BUF`, `HardwareBuffer`, WebGPU `GPUTexture`) with zero `glReadPixels` CPU round-trips, composited seamlessly beneath `kala-ui` rounded clips and backdrop-blurred HUD controls.
3. **Reverse Hosting (`EmbeddedPlatformHost` SPI)**: Because `kala-ui-core` and `kala-ui-scene` are decoupled from OS window creation, an external full-screen 3D game engine can host `kala-ui` via `EmbeddedPlatformHost`—feeding input events and frame ticks while `kala-ui` renders complex HUDs, virtualized inventories, international typography (`RTL` / `VERTICAL_LR` Mongolian), full native IME composition, and screen-reader accessibility directly into the game's framebuffer.
4. **On-Demand Continuous Game Loop (`FrameTicker`)**: Active game views register a `FrameTicker(frameNanos, deltaSeconds)` to drive VSync / high-refresh VRR (`120Hz–240Hz+`) fixed-timestep loops; pausing or unmounting the view immediately restores the `0 FPS / 0% CPU` idle desktop mode.
5. **Game-Grade Input Pipeline**: Combines `PointerLock` raw mouse deltas, layout-independent `PhysicalKey` scancodes, multi-touch gesture arenas, and zero-bundled-library raw `GamepadState` + `HapticFeedback` rumble out of the box.

### 5.18 GraalVM `native-image` Constraints

- **Zero Reflection**: `Class.forName`, `Method.invoke`, and dynamic proxies are prohibited across core, media, and widget modules.
- **Constant FFM MethodHandles**: All FFM downcall `MethodHandle`s must be stored in `static final` fields so GraalVM AOT and HotSpot C2 inline them into direct native call instructions.
- **Zero-Config Automatic Registration**: Desktop FFM backend modules ship built-in `org.graalvm.nativeimage.hosted.Feature` implementations that register all required downcall and upcall `FunctionDescriptor`s (including window callbacks and static COM VTable / ObjC selector upcalls for `TSF` IME and accessibility) at build time via `RuntimeForeignAccess`.

---

## 6. Open Engineering Topics for Next Iteration

With layering, the reactive component model, international writing modes, `Pulse` dual-tree scheduling, dual rendering backends, color/HDR management, multi-modal input/IME/accessibility, DevTools hot reload, and game/viewport extensibility established, two engineering topics remain to finalize before module scaffolding:

1. **Multi-Target Toolchains & Bytecode Compatibility**:
   - Desktop JVMs, `native-image`, and GraalVM WebImage directly consume Java 25 bytecode. For Android (ART D8/R8) and TeaVM (WasmGC), decide whether FFM-free core modules undergo build-time bytecode desugaring/downgrading or adhere to a shared Java language subset.
2. **Remote Typography Transport Granularity**:
   - Decide whether to default to streaming individual glyph outlines/raster tiles on demand (zero startup wait, protects raw host font files) or dynamically generating OpenType font subsets (allowing browser clients to leverage native text rasterization), or negotiating per client capability during handshake.
