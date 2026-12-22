# Kala UI Core Architecture and Invariants

`kala-ui` is a pure-Java, cross-platform UI framework targeting **Java 25** as its primary desktop baseline while scaling across native executables (`native-image`), mobile (Android), WebAssembly (WasmGC), headless testing, and remote rendering.

This document defines the **normative system overview, scope boundaries, acyclic compile-time dependency graph, concurrency and state invariants, failure boundaries, reproducible performance budgets, and P0 verification prototypes**. Detailed subsystem contracts—each paired with explicit failure counterexamples and acceptance criteria—reside in five companion specifications:

- **[Identity, State, and Reactivity (`identity-and-state.md`)](./identity-and-state.md)** — Five orthogonal identities, keyed state retention, `EffectScope` lifecycles, verifiable `Signal` semantics, explicit `Environment` snapshots, and two-phase style target/transition resolution.
- **[Layout, Geometry, and Multi-Part Controls (`layout-and-parts.md`)](./layout-and-parts.md)** — Single-pass fast paths with bounded intrinsic queries, orthogonal writing-mode constraint transposition, budgeted in-layout virtualization, 64-bit scroll anchors, shared-edge pixel snapping, and sub-part control extensibility.
- **[Commit Protocol, Causality, and Rendering (`commit-and-rendering.md`)](./commit-and-rendering.md)** — Decoupled logical commits vs. surface presentation, versioned backpressure and snapshot recovery, co-versioned hit-test causality, conservative damage tracking, and color/HDR/display-medium management.
- **[Typography, Layout Results, and Atomic Editing (`text-and-editing.md`)](./text-and-editing.md)** — Read-only paragraph `TextLayoutResult` contracts, versioned atomic IME/programmatic editing, exact platform offset units, and normative Unicode/OpenType rules (`UAX #9`, `UAX #14`, `UAX #29`, `UAX #50`, `fsType`).
- **[Platform SPIs, Portability, and Security (`platform-and-portability.md`)](./platform-and-portability.md)** — Minimal `PlatformBackend` vs. optional capabilities, runtime portability abstractions, Linux FFM `libwayland-client`/`libxcb` WSI alignment, FFM upcall exception/re-entrancy barriers, and per-caller semantic authorization.
- **[Subsystem Blueprints and Native Platform Matrix (`subsystems-and-platform-matrix.md`)](./subsystems-and-platform-matrix.md)** — Per-platform native system API mapping (Win32, macOS 26+ Liquid Glass, Wayland/XCB/D-Bus, Android, WasmGC) and implementation notes for merged titlebars, animations, effects, E-Ink/foldables, DCEVM DevTools, and game/viewport hosting.

---

## 1. Core Goals and Three-Ring Scope Discipline

### 1.1 Foundational Commitments
1. **Zero `java.desktop` Dependency**: No module depends on AWT, Swing, Java2D, or `javax.imageio`.
2. **Zero Bundled Native Libraries**: Distributions never ship or extract custom `.dll`, `.so`, or `.dylib` binaries. Pure Java implements media parsing, text shaping, layout, state, and CPU software rasterization; desktop backends invoke OS-provided system libraries via FFM (`java.lang.foreign`).
3. **Build-Once Retained Tree with Fine-Grained Reactivity**: Components mount once per key binding; mutations propagate through fine-grained push-pull `Signal`s into an isolated retained scene without custom compiler plugins or runtime reflection.
4. **First-Class Semantics, Headless Testing, and Remote Capability**: Rendering, hit-testing, accessibility, deterministic testing, and remote streaming derive from versioned commits over a shared architectural seam.

### 1.2 Three-Ring Scope Boundaries and Explicit Non-Goals
- **Ring 1 — Core UI Engine**: Layout geometry (including foldable display segments), display media adaptation (`STANDARD`, `E_PAPER`, `PROJECTION_HIGH_AMBIENT`, WCG/HDR), focus and multi-modal input routing (pointer, stylus/eraser, phased trackpad, rotary, multi-axis controllers, haptics/rumble), text layout/editing/IME, and unified semantics.
- **Ring 2 — Optional Companion Modules & Sparse Host Capabilities**: Capabilities coupled to scene commits or native window handles without burdening headless or minimal builds—including build-time i18n (`kala-ui-i18n`), paginated vector PDF printing (`kala-ui-print`), headless deterministic test drivers (`kala-ui-test`), JBR DCEVM hot-reload and diagnostic overlays (`kala-ui-devtools`), sandboxed OS file/URI portals, window-parented biometric/WebAuthn prompts, autofill, system notifications, deep-link `Command` routing, and minimal alert beeps.
- **Ring 3 — Explicit Non-Goals (Out of Scope)**:
  1. *Hardware I/O, sensors, & media capture/audio engines*: Cameras, capture cards, microphones, PCM audio mixing, MIDI sequencers, GPS, barometers, NFC/serial/scanner hardware, and GPIO live in independent libraries, feeding `kala-ui` via `Signal`s or imported `ExternalSurfacePrimitive` frames.
  2. *OS-restricted out-of-process widget archives*: Surfaces prohibiting custom rendering pipelines (Apple WidgetKit / Dynamic Island Live Activities requiring serialized SwiftUI archives; Android `AppWidgets` requiring `RemoteViews` XML) integrate solely through deep-link commands and notifications.

---

## 2. Canonical Litmus Scenario (The Five-Identity Stress Test)

Every subsystem contract must hold simultaneously under the following end-to-end scenario:

> A user is composing Chinese text via an uncommitted IME preedit inside **Row A** of a variable-height virtualized table. A background sort moves Row A off-screen, and the table recycles Row A's physical widget instance to display **Row B**. Concurrently, (1) a late IME commit from Row A's composition, (2) an asynchronous image decode started for Row A, and (3) a screen-reader action targeting Row A arrive—while the user drags the window onto a second monitor with a different DPI scale as the previous frame is still rendering on the GPU.

A single `nodeId` or focus pointer cannot resolve this safely. The architecture maintains **five independent, monotonically versioned identities** (specified in [`identity-and-state.md`](./identity-and-state.md)):
1. **Business Key** — Identifies the domain record (`Row A` vs. `Row B`).
2. **Persistent State Owner** — Owns state surviving recycling, tab tear-off, or view remounting.
3. **Mount Identity & Generation** — Uniquely identifies one lifetime binding of a widget instance to a key; recycling increments the generation and invalidates prior `EffectScope` callbacks.
4. **Document & Edit Revision** — Versions text content, selection, and active composition state for atomic accept/reject/deduplication.
5. **Logical Commit Version & Surface Generation** — Orders consistent layout/scene/hit-test/semantic snapshots independently of swapchain or GPU device recreation.

---

## 3. Acyclic Compile-Time Dependency Graph

Conceptual layering must never introduce cyclic dependencies between core widgets and platform implementations. In the graph below, `A -> B` means `A` depends on `B` at compile time, and bracketed names (`[...]`) denote implementation-free contract packages/modules:

```text
media                      -> base
scene                      -> base
[host-contracts]           -> base
[surface-contracts]        -> base
[resource-contracts]       -> base
[session-contracts]        -> base

core                       -> base, media, scene, [host-contracts]
widgets                    -> core

render-cpu                 -> scene, [resource-contracts], [surface-contracts]
render-gpu                 -> scene, [resource-contracts], [surface-contracts]
print                      -> scene, media, [resource-contracts]
remote-codec               -> scene, [resource-contracts], [session-contracts]

platform-*                 -> [host-contracts], [surface-contracts]
i18n                       -> base
test                       -> core, render-cpu
devtools                   -> core, scene

app-assembly / viewer      -> widgets (or remote-codec), platform-*, render-*
```

### Key Structural Rules
- **Thin Viewers & Print Consumers**: Renderers and remote viewers depend only on `scene` and `[resource-contracts]` (fonts, images, vector paths)—never pulling in `widgets` or application logic.
- **Portable Core Boundary**: `base`, `media`, `scene`, `core`, `widgets`, and `render-cpu` depend only on portable `java.base` subsets behind tiny runtime adapter interfaces (see [`platform-and-portability.md`](./platform-and-portability.md)). Desktop-only JDK APIs (`java.lang.foreign`, `MemorySegment` `mmap`, `ScopedValue`, virtual threads, optional Vector SIMD) live strictly in desktop platform or runtime provider modules.

---

## 4. Runtime Ownership, Concurrency, and Failure Invariants

1. **Single Serial Writer per UI Runtime**
   - Each UI runtime instance designates one serial writer context governing input dispatch, timers, UI tasks, reactive batches, layout, and logical commits.
   - Multiple desktop windows may share one event loop; multi-tenant remote sessions run isolated runtime writers; `EmbeddedPlatformHost` delegates tick driving to the host engine.
2. **Decoupling Logical Commits from Display Refresh (`VSync`)**
   - Logical state convergence, command execution, IME reconciliation, and semantic queries **must not block on display VSync**. Hidden windows, tray-resident apps, and `5 FPS`-throttled remote sessions execute logical commits immediately while skipping or coalescing surface presentation.
3. **Immutable / Leased Reader Snapshots**
   - Asynchronous render threads, print exporters, and network encoders observe only **complete logical commits**; shared primitive arrays and off-heap slices remain immutable under reader leases until the last consumer releases them.
4. **Input Causality Against Presented Visuals**
   - Pointer and touch events resolve against the **versioned Hit-Test Tree corresponding to the presented commit** observed by the user (accounting for bounded client-side predicted scroll), never blindly projecting stale coordinates onto newly mutated layouts.
5. **Native Callback & Re-Entrancy Isolation**
   - Every FFM `upcallStub` wraps an outer `Throwable` barrier returning platform error codes so uncaught Java exceptions never terminate the JVM.
   - Synchronous OS re-entrancy (e.g., Win32 OLE drag loops, TSF document locks, synchronous A11y queries) reads the latest committed snapshot and queues mutations rather than re-entering an in-progress layout pass.

---

## 5. Reproducible Performance Budgets (Replacing Absolute Claims)

Engineering targets are defined as falsifiable budgets measured under pinned hardware, OS, font set, resolution, DPI scale, dataset size, and warm/cold state:

| Metric | Measurement Definition & Target Baseline |
| :--- | :--- |
| **Idle Quiescence** | **Zero periodic framework wakeups and zero scene/present submissions** when a window has no dirty signals, active animations, or `FrameTicker`s (excluding external OS/JVM background threads). |
| **Steady-State Frame Allocations** | **0 heap bytes allocated per frame** on the render path and bounded/zero allocations on steady-state scroll/pointer routing after warmup, verified via thread allocation counters in `kala-ui-devtools` and JMH/JFR suites. |
| **Memory Accounting** | Reported explicitly across **Java heap**, **off-heap mapped assets**, **atlas caches**, **in-flight commit queues**, and **swapchain surfaces** (noting that a single `3840 × 2160` 4-byte surface consumes `~31.6 MiB`, or `~94.9 MiB` triple-buffered, independent of the CPU rasterizer's `16 KiB` L1 working tile). |
| **Latency & Frame Percentiles** | Track cold-start time-to-interactive, `p50`/`p95`/`p99` commit and raster durations, local immediate feedback latency vs. remote host-ack reconciliation latency, and DCEVM subtree remount latency. |

---

## 6. Roadmap: Four P0 Verification Prototypes and Three-Tier Testing

Before freezing public APIs, internal bit-packing layouts, or wire encodings, four minimal prototypes must pass end-to-end verification:

| Order | Minimal Prototype | Mandatory Acceptance Criteria |
| :---: | :--- | :--- |
| **1** | **Headless Runtime + `TextInput` + Multi-Thumb `RangeSlider` + Variable-Height `VirtualList`** | Conditional `Signal` branch switching unsubscribes stale sources; diamond graphs exhibit zero intermediate glitches; repeated mount/unmount returns listener count to baseline. Sorting, cell recycling, hot remounting, and late async callbacks never mutate the wrong item. Both slider thumbs focus, overlap-disambiguate, and expose distinct semantics using only public extension contracts. |
| **2** | **Single Desktop Window with Live IME, Screen Reader, & Anchored Popups** | Pressing `Enter` to pick an IME candidate never submits the enclosing form; composition undo reverts one committed phrase. Mixed LTR/RTL Bidi, ligatures, multi-codepoint emoji, and vertical Traditional Mongolian carets round-trip accurately through `hitTest`. Adjacent boxes at `125%` scale show zero 1px seams; cross-monitor DPI dragging keeps popups and IME candidate windows aligned; screen readers locate and realize off-screen virtual row `#50,000`. |
| **3** | **In-Process Slow-Consumer & Disconnect/Reconnect Simulator** | Injects artificial consumer stalls, skipped draws, delta coalescing, asset eviction, and surface destruction/recreation. After catch-up, consumer state matches a fresh full snapshot identically with bounded queue memory. Clicks after predicted scroll never hit newly shifted targets; action completion predicates resolve deterministically even while an infinite spinner animation runs. |
| **4** | **Early Multi-Target Bring-Up *(parallel with #1)*** | Validates FFM `libwayland-client` keymap-fd + Vulkan WSI presentation on Linux, FFM upcall exception barriers, and post-close resource reclamation. Compiles and runs window creation, input, partial redraw, and teardown across Desktop JVM, GraalVM `native-image`, Android toolchain, and chosen WasmGC toolchain, recording the verified portability matrix. |

### Three Complementary Automated Test Tiers
1. **Semantic Intent Tier (`kala-ui-test`)**: Drives controls via `Role`, `name`, `testTag`, and `SemanticAction`s over virtual time.
2. **Synthetic Device & Deterministic Pixel Tier**: Injects raw pointer/touch/key/IME sequences under controlled virtual clocks (governing task queues, asset completion order, animation sampling, and simulated network RTT); compares incremental CPU dirty-tile output pixel-for-pixel against full-frame CPU reference renders, and validates GPU/typography outputs within explicit geometric and perceptual tolerances.
3. **Live Native Platform Tier**: Exercises real OS window managers, Wayland/X11 protocols, native IME engines (Chinese/Japanese/Mongolian), and OS assistive bridges.
