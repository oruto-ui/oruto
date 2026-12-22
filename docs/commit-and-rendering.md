# Commit Protocol, Causality, and Rendering Contract

This specification defines the decoupling of logical commits from display refresh, versioned delta streaming and backpressure recovery, co-versioned hit-test causality, verifiable 2D rendering and damage rules, and color/HDR/display-medium management.

---

## 1. Decoupling Logical Commits from Surface Presentation

### 1.1 Independent Commit and Present Cadences
Logical progress must never stall waiting for a display vertical blanking interval (`VSync`), nor prevent automation from detecting action completion during continuous visual animations:
1. **Four Distinct Milestones**:
   - **Batch Evaluation** — Coalesces signal writes and input handlers on the serial runtime writer.
   - **Versioned Layout** — Computes geometry on demand when dirty or queried at an explicit revision.
   - **Logical Commit (`commitVersion`)** — Atomically publishes consistent `(Scene, HitTestTree, optional Semantics)` outputs. Hidden windows, tray-resident apps, and backgrounded tabs still execute logical commits for commands, close vetoes, IME resets, and semantic queries while skipping presentation.
   - **Surface Presentation** — Rasterizes and submits pixels to the OS swapchain or remote stream.
2. **Orthogonal Pacing Controls**: Separates **wakeup trigger** (`ON_DEMAND` vs. `CONTINUOUS` `FrameTicker`), **frame-rate cap** (e.g., `ON_DEMAND` capped at `30 FPS`, or `5 FPS` on E-Ink / low-bandwidth remote links), **swapchain present preference** (acknowledging that Vulkan guarantees only `FIFO`, while `MAILBOX` still flips at vblank and `IMMEDIATE` / DXGI `ALLOW_TEARING` may tear), and **max in-flight frames** (`1` or `2`), reporting the actually negotiated mode.
3. **Deterministic Completion Predicates**: Tests and AI/automation harnesses await **a specific action's resulting `commitVersion`, an explicit state predicate, or an observable presentation feedback token**—never relying on "global zero animations" (which hangs forever if an indeterminate spinner is visible). Awaits enforce explicit timeouts reporting pending blockers (e.g., `waiting on layout`, `surface occluded/destroyed`, `frame superseded`). Fixed-timestep game `FrameTicker`s maintain bounded accumulators with pause/resume hooks and max catch-up step caps.

### Failure Counterexample & Acceptance Criterion
- **Failure Counterexample**: Throttling a remote window to `5 FPS` delays an IME candidate commit or `ExecuteCommand` acknowledgement by `200 ms`, or a spinning loading indicator causes `kala-ui-test` `awaitAction()` to time out indefinitely.
- **Acceptance Criterion**: With presentation throttled to `5 FPS` (or window hidden) and an infinite spinner running, invoking a button `SemanticAction` completes its logical commit and resolves its action-specific await within a single scheduler turn without waiting for VSync.

---

## 2. Versioned Commit Streaming, Backpressure, and Resource Lifecycles

### 2.1 Base-to-Target Delta Protocol and Slow-Consumer Recovery
Suppose a slow GPU thread or remote viewer is parked at `v9`, commit `v10` creates node `N`, and commit `v11` mutates `N`'s fill color. Dropping `v10` and keeping only `v11` corrupts state (`N` does not exist), while unbounded buffering risks `OutOfMemoryError`.
1. **Explicit Version Spans**: Every delta frame declares `(viewGeneration, baseVersion -> targetVersion)`. When semantics activates lazily mid-session, it captures a full semantic snapshot at the current `commitVersion = K` and streams deltas strictly from `baseVersion >= K`.
2. **Atomic Reader Visibility & Bounded Coalescing**:
   - Readers observe only complete commits. A consumer behind by multiple commits either applies `[v9->v10, v10->v11]` sequentially before drawing **once**, receives a **coalesced delta `(v9 -> v11)`** synthesized against its last acknowledged `baseVersion`, or—when its per-consumer byte/latency budget overflows—switches automatically to a **fresh full snapshot at `vLatest`**.
   - **Non-Droppable Control Events**: One-shot semantic announcements, input/IME acknowledgements, focus handoffs, and resource-release notices travel on ordered reliable records that are never discarded by visual property coalescing.
3. **In-Process Leases vs. Portable Wire Protocol**:
   - **In-Process**: Permits read-only primitive array slices, shared memory pages, and ref-counted resource leases held immutable until reader release.
   - **Cross-Process / Network**: Uses a versioned binary schema with capability negotiation, content-addressed asset handles, snapshots, deltas, acks, and reconnect resumption—**never serializing OS handles, pointers, internal array indices, or Java enum ordinals**. Unsupported remote effects (e.g., custom GPU shaders) negotiate degraded vector fallbacks or localized host-side tile rasterization.
4. **Submission Lifecycle & Budgeted `ResourceManager`**:
   - Distinguishes **`APPLIED`** (merged into reader scene), **`SUBMITTED`** (queued to OS/GPU), **`PRESENTED`** (confirmed on screen where supported), and **`RECLAIMABLE`** (fences signaled; buffers safe to recycle). Version numbers never substitute for GPU fences/semaphores on `ExternalSurfacePrimitive` or swapchains.
   - A central **`ResourceManager`** enforces memory budgets, asset generations, LRU eviction, device-loss reconstruction, and error placeholders across fonts, decoded images, atlases, temporary blur targets, and remote caches, reclaiming data after window close only once the final reader/GPU fence completes.

### Failure Counterexample & Acceptance Criterion
- **Failure Counterexample**: Stalling a viewer for `500 ms` while `200` nodes mount and unmount either crashes with missing-node ID errors when patches drop or grows the outbound queue without bound.
- **Acceptance Criterion**: Under an injected `500 ms` consumer stall with capped queue memory, coalescing/snapshot fallback converges pixel-for-pixel and node-for-node with a freshly connected viewer once unblocked.

---

## 3. Co-Versioned Hit-Test Tree and Input Causality

### 3.1 Why Pure Drawing Primitives Are Insufficient for Interaction
If a remote viewer predictively scrolls three rows and clicks "Delete", or a user clicks mid-FLIP swap animation, resolving raw `(x, y)` coordinates against the host's *newest* layout can hit the wrong business item. Pure `BoxPrimitive`s lack `pointer-events: none` passthrough, disabled state, part identity, scroll limits, and modal scrim blocking—and interaction must remain exact when semantics is unsubscribed.

### 3.2 Causality Reconciliation Rules
1. **Co-Versioned Hit-Test Snapshot**: Each layout commit emits a compact **Hit-Test Tree** sharing exact coordinate transforms with caret, IME, and semantic bounds—encoding `(mountId, mountGeneration, partId)`, z-order, clip shapes, inverse local matrices, scroll clamping bounds, interactivity flags, and prediction-eligible scroll regions.
2. **Causality-Stamped Input**: Pointer/touch events carry `(viewGeneration, lastPresentedCommitVersion, predictedScrollEpoch / animationSampleTime)`. The host maintains a bounded ring buffer of recent Hit-Test snapshots (or equivalent inverse transforms) to verify target `(mountId, mountGeneration, partId)`, enabled state, and active modal scope:
   - If the targeted mount generation retired or moved incompatibly since `lastPresentedCommitVersion`, the host **cancels or resynchronizes** the interaction rather than landing a stale click on a newly shifted widget.
3. **Conservative Compositor Promotion**: Initial releases promote only non-interactive or visual-only animations (`opacity`, color, decorative transforms) to autonomous compositor threads; geometry-altering animations define a single authoritative clock owner for pause, interruption, UI-thread demotion, and completion callbacks. Client-side predicted scrolling clamps strictly to already-committed hit/paint bounds, showing non-clickable placeholders beyond committed margins until the host catches up.

### Failure Counterexample & Acceptance Criterion
- **Failure Counterexample**: User predictively scrolls a list and taps row `#5`, while a concurrent host push inserts a banner at the top; the tap executes the destructive button now occupying row `#5`'s old screen coordinates.
- **Acceptance Criterion**: Because the tap carries `presentedCommitVersion` prior to the banner insertion (and/or target identity mismatch on host re-verification), the stale tap never triggers the newly inserted element's action.

---

## 4. Verifiable Rendering, Conservative Damage, and Color / HDR Semantics

### 4.1 Normative 2D Rendering Model
1. **Deterministic Painter's Semantics**: Defines strict pre-order draw sequence, nested clip intersections, fill rules (`EVEN_ODD` / `NON_ZERO`), stroke joins/caps, image filter sampling, premultiplied linear-light alpha blending, and **true isolated group opacity** (`LayerNode` at `50%` opacity composites overlapping children into an offscreen group before applying `0.5` alpha—distinct from painting each child at `50%` individually).
2. **Recordable Custom Drawing**: Custom 2D `Canvas` widgets record into serializable `Scene` primitives (or explicit `ExternalSurfacePrimitive` textures)—never exposing opaque Java paint lambdas expected to magically execute across threads or networks.
3. **Conservative Damage Tracking**:
   - Dirty regions union **`oldTransformedBounds ∪ newTransformedBounds`** expanded by stroke widths, analytical shadow radii, and filter outsets.
   - **Backdrop Blur Propagation**: Any damage intersecting beneath a `LayerNode` with backdrop blur expands upward across that blur layer's sampling kernel radius.
   - **Multi-Buffer Swapchain History**: Tracks dirty rects **per swapchain backbuffer age** (e.g., unioning the last `N` frames' damage on double/triple-buffered DXGI/Vulkan/Wayland surfaces), falling back safely to a full-surface redraw whenever buffer age is unknown or invalidated.
4. **Task-Driven GPU Abstraction**: The GPU backend contract is sized around concrete required passes—instanced SDF/atlas primitives, stencil/alpha path masks, offscreen `LayerNode` groups, Dual-Kawase blur intermediates, backdrop region reads, external texture semaphore/fence sync, and **automatic device-lost surface rebuild or transparent `render-cpu` fallback**. Compatible windows sharing a GPU `Device` share glyph/image atlases.

### 4.2 Separated Color Value, Working Space, Surface Format, and Output
1. **Public Type Safety vs. Internal Storage**: Public `Color` APIs expose type-safe channels and explicit `ColorSpace` descriptors (including external ICC profiles referenced via side tables)—**removing claims of "lossless, unbounded" `float16` packing** (since IEEE `binary16` quantizes `0.1f -> 0.099975586f` and saturates above `65504.0`). Compact 64-bit encodings remain an internal fast-path representation for standard spaces.
2. **Alpha-Safe Surface Formats & Promotion Hysteresis**:
   - **`RGB10A2_UNORM` has only 2-bit (4-level) alpha** and is restricted strictly to **opaque** wide-gamut surfaces. Translucent windows, rounded cutout corners, and OS backdrop windows (`Mica`, `Liquid Glass`, Wayland blur) require `RGBA8` or `RGBA16_FLOAT`.
   - Defines explicit color conversions for untagged images (defaulting to `sRGB`), premultiplied `OKLab`/linear gradient interpolation (preventing dark fringes when fading to transparent), HDR-on-SDR perceptual tone mapping, and **hysteresis timers on swapchain promotion/demotion** so transient HDR popups never recreate swapchains every frame.

### Failure Counterexample & Acceptance Criterion
- **Failure Counterexample**: Selecting `RGB10A2` on a macOS Liquid Glass or Win11 Mica window quantizes window-edge anti-aliasing and backdrop blending into 4 harsh alpha bands, or moving a button under a backdrop-blurred header leaves ghost trails because blur halo damage was omitted.
- **Acceptance Criterion**: Incremental dirty-tile CPU rendering matches a full-frame CPU reference render **bit-for-bit (`0` pixel diff)** across node moves, deletions, group opacity, and backdrop blurs; translucent root surfaces negotiate `>= 8-bit` alpha formats automatically.
