# Identity, State, and Reactivity Contract

This specification defines the public programming model, the five orthogonal identities, `EffectScope` lifecycle rules, verifiable `Signal` and `Environment` semantics, and two-phase style resolution for `kala-ui`.

---

## 1. Five Orthogonal Identities

To survive virtualized cell recycling, dynamic list reordering, tab tear-off across windows, JBR DCEVM hot reload, and asynchronous callbacks without cross-talk, `kala-ui` separates identity into five distinct concepts:

| Identity Concept | Stability Scope | Normative Lifecycle Rule |
| :--- | :--- | :--- |
| **1. Business Key** | Sibling collection or explicit domain owner | Follows domain data across sorting and filtering. Duplicate keys within one keyed scope raise a deterministic diagnostic; removing and later re-inserting a key starts a fresh mount unless backed by an explicit state store. |
| **2. Persistent State Owner** | Declared `Component`, document store, or route scope | Defines explicitly which states survive view unmount, virtual-row eviction, cross-window tab migration, DCEVM hot reload, or process serialization. |
| **3. Mount Identity & Generation** | Single active binding of a widget node in the UI tree | Increments monotonically whenever a pooled/recycled widget rebinds to a new Business Key or remounts. Every async callback, timer, IME session, and pointer capture checks `(mountId, mountGeneration)` before applying mutations. |
| **4. Document & Edit Revision** | Editable text buffer / `TextInputSession` | Versions text content, selection range, and composition state atomically (see [`text-and-editing.md`](./text-and-editing.md)). |
| **5. View Commit Version & Surface Generation** | Per-window logical scene & physical swapchain | Logical commits increment `commitVersion` (`1, 2, 3...`) across a `viewGeneration`; swapchain or GPU device recreation increments `surfaceGeneration` independently. |

### Failure Counterexample & Acceptance Criterion
- **Failure Counterexample**: Row A's pooled cell widget starts an async avatar decode and an IME session, then scrolls out and is recycled for Row B under the same object reference or slot index; the completing decode paints Row A's avatar onto Row B.
- **Acceptance Criterion**: Recycling increments `mountGeneration` (and closes Row A's `EffectScope`) *before* binding Row B; late completions carrying Row A's generation are deterministically discarded or routed to Row A's persistent model store.

---

## 2. State Retention, Keyed Collections, and `EffectScope`

### 2.1 Ephemeral Local State vs. Recoverable Component State
Method-local variables inside a factory function are recreated if that factory re-executes, whereas `Component` fields or keyed `StateSlot`s persist across subtree rebuilds and compatible hot reloads:

```java
// 1. Ephemeral factory helper: local signal lives only for this single mount
public static Widget ephemeralToggle() {
    BooleanSignal expanded = Signal.ofBoolean(false);
    return Button.bind(() -> expanded.get() ? "Hide" : "More")
        .onClick(e -> expanded.toggle());
}

// 2. Stateful Component boundary: state survives DCEVM build() remounts & tab migration
public final class CounterCard extends Component {
    private final IntSignal count = state("count", () -> Signal.ofInt(0));

    @Override
    protected Widget build(BuildContext cx) {
        return Column.create()
            .style(s -> s.paddingInline(16).paddingBlock(12).gap(8))
            .children(
                Text.bind(() -> "Count: " + count.get()),
                Button.of("Increment").onClick(e -> count.inc())
            );
    }
}
```

### 2.2 Dynamic Structural Primitives
Beyond `Show.when(...)`, `Switch.of(...)`, and `VirtualList`, core provides:
- **`KeyedEach.of(listSignal, keyExtractor, itemBuilder)`**: Reconciles non-virtualized dynamic forms and lists by Business Key, preserving child mount instances, focus, and in-progress edits across reordering.
- **`Slot.of(widgetSignal)` & `MovableContent`**: Allows reparenting a live mounted subtree (e.g., tearing a tab out into a new window or docking pane) while preserving its `Persistent State Owner`, detaching its old window surface/IME handles cleanly, and rebinding it to the target window's `Environment`.

### 2.3 Complete `EffectScope` Lifecycle
Every `Component` mount and keyed item owns an `EffectScope` that governs **not only `Signal` bindings created during `build()`, but also timers, animations, pointer captures, and tracked async tasks spawned inside event handlers** via `cx.scope()`:
1. **Construction Rollback**: If `build()` throws an exception, all subscriptions and resources partially registered in the fledgling `EffectScope` are disposed immediately before propagating the error.
2. **Deactivation & Pooling**: Before a virtualized cell enters the recycle pool, active edits resolve per control policy (`COMMIT`, `DISCARD`, or `PIN_ACTIVE_CELL` keeping the focused IME row mounted off-screen until composition ends), pointer captures cancel, focus transfers cleanly, semantic handles retire, and `EffectScope.reset()` detaches all listeners.
3. **Hot-Reload Recovery Boundary**: JBR DCEVM remounting preserves compatible `Component` state slots on a best-effort basis; if a state slot's type or key signature changes incompatibly, only that affected slot/subtree resets cleanly with a diagnostic log.

---

## 3. Verifiable `Signal` and `Environment` Semantics

### 3.1 Dynamic Dependency Tracking and Glitch-Free Batching
1. **Dynamic Branch Replacement**: Evaluating `() -> flag.get() ? a.get() : b.get()` records dependencies dynamically on each run. When `flag` flips from `true` to `false`, re-evaluation subscribes to `b` and immediately unsubscribes from `a`.
2. **Equality & Cycle Diagnostics**: Signals suppress downstream invalidation when the new value equals the old value under the signal's configured equivalence predicate (`==` / bit-exact or `Objects.equals`). Synchronous evaluation cycles (`A -> B -> A`) throw a deterministic `SignalCycleException` naming the dependency chain.
3. **Batch Visibility & Glitch-Free Diamond Pull**:
   - Within a transaction/event batch on the UI writer, **reads observe prior writes immediately** (`s.set(2); assert s.get() == 2`).
   - Mutations push lightweight dirty marks downstream without eager recomputation; derived `Computed` signals pull lazily in topological order so diamond graphs (`A -> B, A -> C, (B, C) -> D`) **evaluate `D` at most once per commit with zero mixed old/new intermediate states**.
   - **Purity during commit phases**: Computed evaluators, style resolvers, layout measurement, and scene encoding are read-only with respect to signals; post-commit effects (`afterCommit`) schedule work into the next batch, with runaway cascade loops bounded by a configurable max-iteration diagnostic.
4. **Granular Invalidation Domains**: Subscriptions classify targets into separate dirty domains—**`STRUCTURE`**, **`MEASURE`**, **`PLACE`**, **`PAINT`**, **`HIT_TEST`**, and **`SEMANTICS`**—so mutating a fill color marks only `PAINT`, mutating an `accessibleName` marks only `SEMANTICS`, and mutating font size or family crosses relayout boundaries deterministically.

### 3.2 Explicit `Environment` Snapshots vs. Synchronous `ScopedValue`
In Java 25, `ScopedValue` bindings exit as soon as `ScopedValue.where(...).call(...)` returns; a deferred supplier evaluated on a later commit would observe `unbound` if relying solely on `ScopedValue`.
- **Node-Retained Environment**: Every mounted node retains an immutable reference (and version stamp) to its inherited `Environment` (`Theme`, `Locale`, `WritingMode`, `A11yPreferences`). Deferred signal pulls re-enter that node's captured `Environment` deterministically.
- **Logical vs. Surface Environment Split**: An anchored popup menu inherits logical `Environment` keys (`Theme`, `Locale`, `TextDirection`) from its logical owner widget while reading surface-specific parameters (`renderScale`, `hdrHeadroom`, `DisplayMedium`) from its host `Surface`.
- **Role of `ScopedValue`**: Used strictly for synchronous call-stack state during an active evaluation frame (such as the currently tracking dependency collector or active `EffectScope`).

### 3.3 Threading and Async Completion Delivery
- `Signal` reads and writes are confined to the owning UI runtime's serial writer (unless explicitly using a thread-safe channel/mailbox bridge).
- Because standard `CompletableFuture.thenAccept(...)` may execute on the background completion thread, all framework async APIs (dialogs, clipboard reads, portals, asset loads, `cx.scheduleAsync(...)`) **explicitly marshal continuations, cancellations, and failures onto the UI runtime executor** and verify `(mountId, mountGeneration)` before invoking widget callbacks.

### Failure Counterexample & Acceptance Criterion
- **Failure Counterexample**: A `Text.bind(() -> Theme.current().primaryColor().toString())` closure relies on `ScopedValue` bound only during `mount()`; when an unrelated signal triggers re-evaluation 5 seconds later, `Theme.current()` throws `NoSuchElementException`.
- **Acceptance Criterion**: Re-evaluating any bound closure restores its owning node's `Environment` snapshot; diamond dependency tests (`A -> B, C -> D`) verify `D` runs exactly once per batch with consistent `(B, C)` values.

---

## 4. Two-Phase Style Resolution and Extension Properties

### 4.1 Separating Target Value from Presented Value
Animations must never be shadowed by the inline binding or pseudo-state change that triggered them:
1. **Phase 1 — Target Value Precedence**: For each styled property on a dirty node, resolve the **Target Value** across active sources in deterministic order:
   `Inherited / Theme Default < Style Variant < Combined Pseudo-States < Inline Binding / Explicit Override < Forced-Colors Policy (when active)`
2. **Phase 2 — Transition / Presentation**: Compare the newly resolved **Target Value** against the property's current **Presented Value**:
   - If a transition spec applies (and neither `prefersReducedMotion` nor `DisplayMedium.E_PAPER` suppresses it), launch or retarget an `AnimationController` (inheriting current velocity on reversal/interruption) driving the **Presented Value** toward the new **Target Value**.
   - Layout-affecting properties (`inlineSize`, `padding`, `fontSize`) schedule `MEASURE` when animated; pure visual properties (`transform`, `opacity`, `backgroundColor`) promote to compositor interpolation when eligible.

### 4.2 Pseudo-State Combination, Logical vs. Physical Edges, and Null Semantics
- **Combinable Pseudo-States**: Pseudo-states form a bitset (`DISABLED`, `PRESSED`, `HOVERED`, `FOCUSED`, `FOCUS_VISIBLE`, `SELECTED`, `READ_ONLY`, `INVALID`). Compound rules (e.g., `FOCUSED | HOVERED` retaining the `:focus-visible` keyboard ring while tinting the hover fill, with `DISABLED` short-circuiting interactive press/hover fills) resolve deterministically in declaration or specificity order.
- **Logical vs. Physical Edge Precedence**: Explicit physical overrides (`paddingLeft`) override flow-relative logical edges (`paddingInlineStart`) on the resolved physical axis when both are set on the same layer, with explicit `.clearPaddingLeft()` vs. `null`/inherit tokens distinguished cleanly.
- **Third-Party Typed Style & Attached Properties**: Custom controls define typed `StyleKey<T>(name, defaultValue, inherited, equality, invalidationDomain)` descriptors without exposing internal bitmasks or sparse-array layout in public APIs.

### Failure Counterexample & Acceptance Criterion
- **Failure Counterexample**: `box.style(s -> s.bg(activeSignal.map(a -> a ? BLUE : GRAY)).transition(Duration.ofMillis(200)))` snaps instantaneously to `BLUE` because `Inline Binding` sits above `Active Animation` in a single-pass stack.
- **Acceptance Criterion**: Mutating `activeSignal` updates Target Value from `GRAY` to `BLUE`, smoothly interpolating Presented Value over `200 ms`; flipping `activeSignal` back at `100 ms` reverses smoothly from the `50%` midpoint without discontinuous jumps.
