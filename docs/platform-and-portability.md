# Platform SPIs, Portability, and Security Contract

This specification defines the minimal `PlatformBackend` boundary versus optional capabilities, runtime portability across Java 25 / `native-image` / Android / WasmGC, the Linux Wayland/X11 and Vulkan WSI architecture decision, native callback failure and re-entrancy barriers, phased input routing, remote session topologies, and per-caller semantic security.

---

## 1. Minimal `PlatformBackend` vs. Optional Capabilities

### 1.1 Narrow Core Host SPI
To ensure headless test runners, server-side remote hosts, embedded framebuffers, and thin viewers carry zero dead weight, the mandatory `[host-contracts]` SPI is restricted to:
1. **Event-Loop & Timer Driving** — Waking the serial UI writer and scheduling delayed callbacks.
2. **Surface / Window Lifecycle** — Creating, sizing, hiding, closing, and presenting pixel or GPU surfaces.
3. **Core Input Delivery** — Forwarding pointer, key, focus, and baseline text/IME events.
4. **Baseline Environment Queries** — Reporting `renderScale`, viewport bounds, color profile, and basic accessibility preferences.

### 1.2 Explicit Capability Modeling and Honest Degradation
Optional features—file/URI portals, Passkeys/WebAuthn, biometrics, controller rumble, global system menus, `NSTouchBar`, taskbar progress, system tray, foldables, notifications, game `PointerLock`, and external automation—live behind **queried `PlatformCapability<C>` interfaces**:
- **Capability State Machine**: Every capability reports `SUPPORTED`, `UNAVAILABLE`, `TEMPORARILY_UNAVAILABLE`, `PERMISSION_DENIED`, or `REVOKED_AT_RUNTIME` with observable change notifications.
- **No Silent UX Distortion**: On single-surface hosts (Android phones, single-canvas Wasm), modal dialogs may project as in-surface modal sheets, **but non-modal multi-window requests must either project as non-modal floating panels or report `MultiWindowCapability.UNAVAILABLE` explicitly**—never silently converting a non-modal tool palette into a blocking modal dialog.

---

## 2. Multi-Target Portability and GraalVM `native-image` Matrix

### 2.1 Five Independent Portability Axes
Bytecode version, standard-library class availability, threading model, host event-loop ownership, and native ABI are decoupled:
- **Bytecode desugaring does not synthesize missing runtime classes**. Core modules (`base`, `media`, `scene`, `core`, `widgets`, `render-cpu`) access JDK 25 enhancements exclusively through small swappable runtime adapters:
  - **`ContextSlot<T>`**: Backed by `ScopedValue` on Java 25 JVMs, falling back to explicit call-context slots on Android ART and TeaVM WasmGC.
  - **`AsyncWorkExecutor`**: Backed by virtual threads on Java 25 JVMs, bounded worker pools on Android, and cooperative chunked tasks / Web Workers on Wasm.
  - **`ByteSlice`**: Backed by off-heap `MemorySegment` / `FileChannel.map` on desktop JVMs (isolating off-heap memory usage from FFM native function calls) and read-only heap/direct `ByteBuffer` wrappers on Android/Wasm.
  - **`SimdRasterKernel`**: Probed dynamically via a service/capability loader rather than relying solely on Multi-Release JAR version directories—because a Java 25 runtime launched **without** `--add-modules jdk.incubator.vector` still selects MR-JAR `25` classes and would fail to load if the scalar baseline were not independently loadable.

### 2.2 Target and GraalVM 25 FFM Support Matrix
JVM execution and GraalVM 25 Native Image AOT FFM support are tracked distinctly:

| Target Platform & Architecture | Desktop JVM (Java 25) | GraalVM 25 `native-image` (FFM) | Backend Tier Classification |
| :--- | :---: | :---: | :--- |
| **Linux `x86_64` & `AArch64`** | Supported | **Officially Supported** | Tier 1 — Verified Target |
| **Windows `x86_64`** | Supported | **Officially Supported** | Tier 1 — Verified Target |
| **macOS `AArch64` (Apple Silicon)** | Supported | **Officially Supported** | Tier 1 — Verified Target |
| **Windows `ARM64` & macOS `x86_64`** | Supported | Experimental / Toolchain-Dependent | Tier 2 — JVM Primary, AOT Experimental |
| **FreeBSD / OpenBSD / NetBSD** | Supported (FFM) | Planned / Community Toolchain | Tier 2 — JVM Verified First |
| **Android (`ART` D8/R8)** | N/A (Android SDK) | N/A (No FFM) | Tier 1 — Portable Core Subset |
| **Browser WasmGC (GraalVM WebImage / TeaVM)** | N/A (JS Interop) | WebImage Experimental / TeaVM | Tier 1 — Portable Core Subset |

- **Native Image Build Hygiene**: Build-time `org.graalvm.nativeimage.hosted.Feature` classes live in isolated compile-only/hosted packages (never leaking Graal SDK types into runtime APIs). Build-time registration of downcall/upcall `FunctionDescriptor`s via `RuntimeForeignAccess` is documented distinctly from runtime `--enable-native-access` module flags. `static final` `MethodHandle`s optimize call sites without assuming guaranteed AOT inlining of every native call.

### Failure Counterexample & Acceptance Criterion
- **Failure Counterexample**: Packaging `Vector` SIMD kernels solely under `META-INF/versions/25/` throws `NoClassDefFoundError: jdk/incubator/vector/VectorSpecies` when an app runs on standard JDK 25 without `--add-modules jdk.incubator.vector`.
- **Acceptance Criterion**: All portable core tests pass on JDK 25 *without* incubator flags, on Android D8/ART, on WasmGC, and under `native-image` on Tier 1 targets.

---

## 3. Linux / BSD Windowing and Vulkan WSI Architecture Decision

### 3.1 Why Pure `SocketChannel` Clients Cannot Directly Drive Vulkan WSI
Two OS-level constraints govern Wayland and X11 graphics on Linux and BSD:
1. **Ancillary File Descriptor (`SCM_RIGHTS`) Delivery**: Wayland interleaves `SCM_RIGHTS` file descriptors at arbitrary byte boundaries in the socket stream—required immediately upon connection for **`wl_keyboard.keymap`**, as well as `wl_data_offer` clipboard/DnD pipes and `DMA-BUF` sharing. Standard `java.nio.channels.SocketChannel.read` cannot surface `recvmsg` ancillary control messages (`msg_control`).
2. **Vulkan Native WSI Pointer Requirements**: `vkCreateWaylandSurfaceKHR` requires genuine C **`struct wl_display*` and `struct wl_surface*`** pointers owned by `libwayland-client`, and `vkCreateXcbSurfaceKHR` requires a genuine **`xcb_connection_t*`** owned by `libxcb`. Pure-Java socket wrappers or integer object IDs cannot be passed to the system Vulkan loader.

### 3.2 Normative Default vs. Optional Pure-Wire Research Path
- **Normative Default Backend (`platform-wayland` / `platform-x11`)**: Invokes host-installed **`libwayland-client.so`** and **`libxcb.so`** (plus `libxkbcommon.so` where present) **via Java 25 FFM** paired with build-time XML-generated Java protocol bindings. This **strictly preserves zero bundled native libraries**, lets the host C client library manage `recvmsg` fd queues safely, and yields valid `wl_display*` / `xcb_connection_t*` pointers directly usable by `libvulkan.so.1` WSI (making FFM mandatory on X11 whenever GPU Vulkan presentation is enabled).
- **Optional Pure-Wire Path**: A standalone pure-Java `recvmsg`/`sendmsg` wire-protocol transport (owning fd lifecycles, backpressure, and close cleanup explicitly) is scoped strictly as an optional `wl_shm` CPU-rasterizer path or future offscreen `DMA-BUF` export experiment—never blocking Tier 1 Vulkan desktop stability.

### Failure Counterexample & Acceptance Criterion
- **Failure Counterexample**: Connecting to Wayland via `java.nio.channels.SocketChannel` silently drops the `SCM_RIGHTS` keymap fd on the first `wl_keyboard.keymap` event and fails `vkCreateWaylandSurfaceKHR` due to lacking a `wl_display*` pointer.
- **Acceptance Criterion**: `platform-wayland` via FFM `libwayland-client.so` receives XKB keymap fds, clipboard pipes, and presents hardware-accelerated Vulkan swapchain frames cleanly with zero bundled `.so` files.

---

## 4. Native Callback Failure Boundaries, Re-Entrancy, and Lifecycles

1. **Mandatory FFM Upcall Exception Barrier & `Arena` Drain Order**:
   - Per the JDK `Linker.upcallStub` specification, any uncaught Java `Throwable` escaping an FFM upcall terminates the JVM process immediately, and invoking a stub after its `Arena` closes triggers undefined behavior / native crashes.
   - **Generated Wrapper Rule**: Every FFM upcall stub targets a generated barrier method catching `Throwable`, logging to the runtime fault sink, and returning a safe platform error sentinel (`E_FAIL`, `0`, `FALSE`).
   - **Teardown Ordering**: Native COM/Objective-C/Wayland proxies may remain retained by OS accessibility or IME subsystems *after* a window closes. Teardown follows strict ordering: `mark tombstone -> unregister OS hooks -> drain in-flight upcalls / release OS ref-counts to zero -> close owning Arena`.
2. **OS Re-Entrancy and Lock Protocols**:
   - Native calls such as Win32 `DoDragDrop` spin nested OS modal loops; **Windows TSF (`ITextStoreACP2`)** enforces strict read/write **Document Locks**; and **macOS AppKit** mandates main-thread UI dispatch (`-XstartOnFirstThread` / main runloop).
   - Synchronous OS callbacks arriving while a commit or native call is on the stack **read only the last completed immutable commit/text snapshot** and enqueue write requests into the serial runtime queue—**never re-entering a half-finished layout or style pass**.
3. **Separated Process, Window, Surface, and Device Lifecycles**:
   - Models startup, activation, occlusion/hide, mobile suspend/resume, swapchain surface loss/recreation, GPU device reset, **asynchronous window-close veto** (prompting to save dirty documents before destroying the logical window), and process exit independently.
   - Application state restoration after mobile process death or restart reads from explicit document/state stores—never coupled to dev-only DCEVM hot-reload hooks.
   - All untrusted inputs (fonts, images, SVG paths, clipboard payloads, remote protocol frames) enforce strict byte-size, dimension, recursion-depth, and timeout quotas with fallback error placeholders.

---

## 5. Phased Input Routing, Remote Topologies, and Semantic Security

### 5.1 Input Routing Invariants
- **Orthogonal Event Controls**: Distinguishes `stopPropagation()`, `preventDefault()` (suppressing built-in control/browser default action while still allowing observers), pointer capture, gesture claiming, and `Command` execution.
- **Hit-Path Freeze & Borrowed Cursor Safety**: The hit-test path for a discrete dispatch is frozen at dispatch start; if an intermediate handler unmounts a downstream target, remaining unmounted hops are skipped safely. **`RoutedEventContext` is strictly borrowed for the synchronous duration of the listener**—retaining event data asynchronously requires calling `event.snapshot()`.
- **Per-Pointer Isolation & Fallbacks**: Multi-touch pointers track capture, cancellation, device disconnect, window blur, and cross-window DnD independently. Nested scroll containers hand off unconsumed displacement and fling velocity seamlessly, distinguishing user pan, programmatic `scrollTo`, and momentum. Touch hit-test slop never pierces ancestor `ClipNode`s or modal scrims; pen-proximity palm rejection remains an overridable policy so intentional simultaneous pen + touch gestures remain possible; legacy mice/trackpads without gesture phases degrade cleanly to discrete wheel steps. Wasm canvases define explicit boundaries for browser history navigation, DOM focus handoff, browser page zoom vs. canvas pinch-zoom, and touch-action capture.

### 5.2 Remote UI Session Topologies
Remote rendering explicitly distinguishes two operating modes:
1. **Shared-Screen Mirroring**: Multiple viewers observe one shared session geometry (with explicit primary-controller input arbitration, read-only observers, and directional clipboard policy).
2. **Independent Multi-Tenant Sessions**: Two users with different viewport sizes, `Locale`s, `WritingMode`s, or `textScaleFactor`s run **separate logical UI runtime instances**—never attempting to share a single pre-laid-out geometry tree.

### 5.3 Shared Semantic Graph: Discovery, Virtualized Realization, Authorization, and Redaction
1. **Cold-Start Discovery & Synchronous Queries**:
   - On Web/Wasm, an otherwise empty `<canvas>` exposes a lightweight, focusable/discoverable **semantic activation landmark** (Flutter Web pattern) so browser assistive tech can detect and wake full ARIA overlay synchronization on demand.
   - Native OS bridges maintain a stable root accessible object answering synchronous OS queries directly from the latest committed semantic snapshot (returning typed stale/element-not-available codes for retired generations) with deterministic ordering/coalescing of focus and live-region events.
2. **Off-Screen Virtualized Item Realization**:
   - Exposing `posInSet` / `setSize` on visible rows alone cannot jump to unmounted row `#50,000`. Virtualized containers implement **semantic item-lookup and realization hooks** (mapping to Windows UIA `IItemContainerProvider` / `IVirtualizedItemProvider` and AT-SPI2 / Android equivalents) to locate items by key/index, materialize lightweight off-screen placeholders or scroll them into view, and notify retirement. Keyboard focus, assistive cursor focus, selection, and `activeDescendant` are tracked distinctly.
3. **Per-Caller Authorization & Execution Re-Verification**:
   - Differentiates visible fields, scope, and permitted operations by caller class: **Local OS Assistive Tech**, **`kala-ui-test` Harness**, **Read-Only Remote Viewer**, **Interactive Remote Controller**, **External Deep-Link**, and **Opt-In MCP / AI Agent**.
   - Handshake capabilities govern transport negotiation only; **every incoming `SemanticActionRequest` or `ExecuteCommand` re-verifies target `(mountId, mountGeneration)`, active modal blocking, enabled state, and caller authorization at execution time**, supporting explicit user-confirmation gates for destructive/privileged commands and authenticated, encrypted, revocable remote sessions.
4. **Sensitive Data Redaction & Empirical Contrast Verification**:
   - Defines strict redaction boundaries for `PASSWORD`, `ONE_TIME_CODE`, autofill credentials, and custom `@Sensitive` fields across semantic trees, `SurroundingText`, `CLIPBOARD`, Linux `PRIMARY` selection, logs, DevTools overlays, screen recordings, and remote streams—separating data required by an authorized local input target from diagnostic/automation readback (noting Android `IME_FLAG_NO_PERSONALIZED_LEARNING` is advisory, and modeling `WebAuthn` accurately as credential verification that may use a local PIN/authenticator).
   - Accessibility preferences (`forcedColors`, `prefersReducedMotion`, `textScaleFactor`, `prefersReducedTransparency`) resolve per surface/session; WCAG contrast targets are verified empirically against **actual composited foreground/background colors, interactive states, and font sizes** rather than assumed from `OKLab` interpolation alone.

### Failure Counterexample & Acceptance Criterion
- **Failure Counterexample**: An uncaught `NullPointerException` inside a Win32 `WM_NCHITTEST` or UIA FFM upcall crashes the entire JVM process, or an AI agent invokes a `Delete Profile` button currently covered by a modal confirmation dialog using its cached `nodeId`.
- **Acceptance Criterion**: Fault-injection tests throwing exceptions inside FFM upcalls log the fault and return safe OS error codes without crashing the JVM; action execution rejects any `SemanticActionRequest` targeting a node outside the topmost active modal scope or belonging to a retired `mountGeneration`.
