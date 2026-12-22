# Layout, Geometry, and Multi-Part Control Contract

This specification defines the layout measurement protocol, orthogonal writing-mode boundaries, budgeted virtualization with 64-bit scroll anchors, shared-edge pixel snapping, coordinate transformations, and lookless multi-part control extensibility.

---

## 1. Fast-Path Single-Pass Layout with Bounded Queries

### 1.1 Measurement Protocol and Bounded Multi-Pass Subsets
1. **Default Single-Pass Fast Path**: Standard containers pass `BoxConstraints(minInline, maxInline, minBlock, maxBlock)` downward once and commit child placement once per layout revision.
2. **Permitted Bounded Queries**: Automatic grid tracks (modeled on bounded CSS Grid track sizing), line-wrapping aspect-ratio items, baseline-aligned cross-axes, and orthogonal writing-mode children may invoke **side-effect-free `IntrinsicQuery(MIN_INLINE | MAX_INLINE | BLOCK_FOR_INLINE)`** or at most a bounded two-pass speculative measurement.
   - **Cache Key Invariant**: Per-revision measurement caches key on `(queryKind, constraints, contentRevision, fontRevision, environmentVersion)` so stale intrinsic results never leak across font, locale, or data mutations.
   - **Unbounded & Cycle Guards**: Infinite constraints (`maxInline == +∞`) paired with `fill`/`stretch` children resolve to intrinsic content size with a dev-mode diagnostic; cyclic size dependencies terminate deterministically in a single fallback pass.
   - **Single Published Result**: Regardless of internal bounded queries, a layout pass publishes **at most one final immutable geometry snapshot** to hit-testing, scene encoding, and semantics.

### 1.2 Decoupled Locale, Text Direction, and Widget Layout Flow
Language, inline text direction, and widget container flow are three independent properties:
- A traditional Mongolian (`VERTICAL_LR`) or vertical CJK (`VERTICAL_RL`) document editor **does not force** its surrounding application toolbar, video timeline, or numeric chart axes to rotate vertically unless those containers opt into vertical `WritingMode`.
- **Orthogonal Boundary Transposition**: Whenever a child's `WritingMode` is orthogonal to its parent's (e.g., a horizontal parent offering `300 × 80 dp` physical space to a `VERTICAL_LR` child), the boundary adapter **transposes constraints before measuring the child** (`maxInline = 80 dp`, `maxBlock = 300 dp`), transposes the returned logical size back, and defines explicit fallback alignment when baselines are orthogonal or absent.

### 1.3 Budgeted In-Layout Mounting and 64-Bit Virtualized Scrolling
Variable-extent virtualized containers (`VirtualList`, `VirtualTree`, `VirtualTable` with 2D row/column virtualization) discover whether row `i + 1` fits in the viewport only after measuring row `i`:
1. **Restricted In-Layout Subtree Realization**: Virtualized containers enter a restricted layout hook permitted to instantiate/rebind pooled item subtrees, resolve their local styles, and measure them within the active layout pass while **deferring external `afterCommit` side effects**.
2. **Per-Commit Work Budget**: Each commit bounds newly realized item count and time budget, guarding against zero-extent infinite loops (`minItemExtent > 0` or explicit cap), rendering non-interactive skeleton placeholders if budget expires, and scheduling continuation commits for remaining prefetch margins.
3. **Anchor-Relative 64-Bit Scroll Coordinates**:
   - At `20,000,000 dp` (e.g., `200,000` rows × `100 dp`), IEEE 754 `float32` has `Math.ulp(20_000_000f) == 2.0f`, destroying 1px smooth scrolling.
   - Virtualized viewports represent scroll position primarily as **`ScrollAnchor(businessKey, double intraItemOffsetDp)`** backed by `double` (or 64-bit fixed-point) cumulative estimates, converting only viewport-relative deltas into local `float` scene coordinates.
   - Explicitly defines reconciliation when the anchored item is deleted, when async content resize shifts estimated heights above the viewport (preserving visual reading anchor without scrollbar jumps), and when the user drags the scrollbar thumb directly.

### Failure Counterexample & Acceptance Criterion
- **Failure Counterexample**: Scrolling to row `180,000` in a `VirtualList` stored in a `float32` scroll offset causes `1 dp` trackpad drags to quantize into `2 dp` jumps, or inserting `0 dp`-height rows hangs layout in an infinite realization loop.
- **Acceptance Criterion**: `1 px` pan increments at row `200,000` move visible rows smoothly by `1 px`; zero-height rows hit a deterministic visible-count cap; horizontal toolbars remain horizontal above a `VERTICAL_LR` Mongolian editor pane receiving transposed `(inline, block)` constraints.

---

## 2. Coordinate Spaces and Shared-Edge Pixel Snapping

### 2.1 Shared-Edge Snapping vs. Independent Width Rounding
Rounding child widths independently produces 1px seams or overlaps under fractional DPI scaling: at `125%` scale (`renderScale = 1.25`), `2 * Math.round(10f * 1.25f) == 26 px`, whereas the `20 dp` parent rounds to `Math.round(20f * 1.25f) == 25 px`.
- **Normative Shared-Edge Rule**: Layout retains full logical precision (`float`/`double`), then snaps **shared edges in a common ancestor/surface coordinate frame**:
  `leftPx = round(x0 * scale)`, `rightPx = round(x1 * scale)`, `widthPx = rightPx - leftPx` (yielding `[0, 13]` and `[13, 25]`—widths `13 px` and `12 px`, summing cleanly to `25 px` with zero seam).
- ** Hairlines vs. Logical Units**: `BorderWidth.HAIRLINE` (`1 physical px`) is modeled distinctly from `1 dp`.
- **Opt-Out Contexts**: Continuous pan/zoom animations, rotated subtrees, and HiDPI `1/4`-pixel subpixel glyph positioning bypass grid snapping to prevent jitter.

### 2.2 Explicit Coordinate Frames and Transform Baseline
Every geometric API documents its coordinate space and unit:
1. **`Local (dp)`** — Relative to a widget or part's own origin.
2. **`Viewport (dp)`** — Relative to the enclosing scroll container's visible aperture.
3. **`Surface (dp / px)`** — Relative to a native window or popup sub-surface root.
4. **`Native OS Coordinates`** — Platform-specific units and origins (e.g., Win32 physical screen px top-left, macOS Cocoa logical points bottom-left, Wayland surface-local logical coordinates).
- **2D Affine Baseline**: **2D affine transforms (`2×3` matrix)** are the frozen cross-platform baseline across CPU, GPU, and Remote backends. Non-invertible/singular matrices (`det ≈ 0`) short-circuit hit-testing cleanly without `NaN` propagation. Optional 2.5D perspective effects must define explicit projection, hit-ray intersection, and 2D fallback rules before promotion to core.

### Failure Counterexample & Acceptance Criterion
- **Failure Counterexample**: Two adjacent `10 dp` cells inside a `20 dp` row at `125%` DPI bleed a `1 px` background gap or overflow the row border by `1 px`.
- **Acceptance Criterion**: For any partition `x_0 < x_1 < ... < x_n` at any `renderScale`, snapped cell pixel widths sum identically to `round(x_n * scale) - round(x_0 * scale)` with zero gaps or overlaps.

---

## 3. Lookless Controls, Sub-Part Identity, and Value Protocols

### 3.1 First-Class Sub-Part Identity (`PartId`)
Lightweight `Skin`s that emit `kala-ui-scene` primitives directly avoid wrapper-widget bloat, **but interactive sub-elements still require stable identity**. Consider a **Multi-Thumb Range Slider** (two values, two independently focusable thumbs, overlapping `44×44 dp` touch slop zones, and two distinct WAI-ARIA slider semantic nodes):
- **`Behavior` Owns State & `PartId`s**: The headless `Behavior` declares typed interactive parts (e.g., `TRACK`, `LOWER_THUMB`, `UPPER_THUMB`), their state machines, keyboard/gamepad bindings, focus order, and semantic roles/values.
- **`Skin` Publishes Part Geometry & Visuals**: During layout/paint, `Skin` reports each `PartId`'s visual bounds, hit-test shape/slop, focus-ring contour, and baseline alongside emitted `Scene` primitives—**or mounts real child `Widget`s** into named content slots for composite skins.
- Hit-testing, `:hover`/`:pressed`/`:focus-visible` pseudo-states, pointer capture, and semantic nodes all address `(widgetMountId, partId)`, keeping focus and accessibility stable even when thumbs cross over or skins hot-swap.

### 3.2 Logical Hierarchy vs. Detached Popup / Overlay Topology
Dropdowns, tooltips, and context menus visually escape ancestor `ClipNode`s—either into a window-root overlay layer or a native anchor-relative OS popup sub-surface—while remaining logically owned by their trigger control:
- **Unified Overlay Mapping**: Logical parent-child links govern `Environment` theme/locale inheritance, `Escape`/outside-click dismissal, `FocusScope` return-focus on close, and semantic `aria-controls` / `aria-expanded` relationships, while visual placement and hit-testing follow the overlay or sub-surface root.

### 3.3 Controlled vs. Uncontrolled Values and Loop-Free Validation
Every stateful control (`TextInput`, `Slider`, `CheckBox`, `Select`) supports both **uncontrolled** (internal `Signal` owned by `Behavior`) and **controlled** (external `Signal` + `onChangeRequest` callback) modes:
1. User interaction emits a **change intent**; if a controlled owner rejects or clamps the change on the same commit, the visual/IME state reconciles back to the authoritative signal value.
2. Programmatic `signal.set(...)` updates presentation **without** firing synthetic user-input `onUserAction` callbacks, preventing feedback writeback loops during asynchronous form validation.
3. Public `BoxConstraints` and `Color` APIs remain strongly typed value abstractions; internal bit-packing or side-table representations are never leaked as raw `long` parameters in public extension hooks.

### Failure Counterexample & Acceptance Criterion
- **Failure Counterexample**: Implementing a two-thumb `RangeSlider` via a primitive-only `Skin` forces both thumbs to share one focus stop and one semantic slider value, or swaps keyboard focus unpredictably when `lowerThumb` drags past `upperThumb`.
- **Acceptance Criterion**: Using only public `Control`, `Behavior`, `Skin`, and `PartId` contracts, a third-party two-thumb `RangeSlider` exposes two independently tabbable/arrow-adjustable semantic slider nodes, disambiguates overlapping touch targets by nearest thumb center, and survives runtime skin replacement without losing active thumb focus.
