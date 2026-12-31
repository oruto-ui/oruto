package org.glavo.oruto.widgets;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.InputMap;
import org.glavo.oruto.core.control.PartDisplayListCache;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyPattern;
import org.glavo.oruto.core.input.ModifierSpec;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerCaptureMode;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// High-density lookless 2D button matrix rendered as a single {@link ThemedControl} with per-row
/// weighted layout, invisible spacers, {@code SEPARATED}/{@code CONNECTED} styling, single Tab-stop
/// roving 2D focus, touch slide-across, hold-to-repeat, {@link FocusEditable} rotary stepping, and
/// optional {@link OverlayPainter} key-preview popovers.
@NotNullByDefault
public final class ButtonMatrixWidget extends ThemedControl<ButtonMatrixWidget>
        implements FocusEditable, OverlayPainter {
    /// Initial delay before repeating a held {@code repeatable} cell.
    public static final Duration REPEAT_INITIAL_DELAY = Duration.ofMillis(420);
    /// Interval between subsequent repeats while a {@code repeatable} cell remains held.
    public static final Duration REPEAT_INTERVAL = Duration.ofMillis(65);
    /// Default gap between tiles in {@link ButtonMatrixStyle#SEPARATED} mode.
    public static final float DEFAULT_GAP = 6f;

    /// Metadata for one non-hidden cell indexed by stable reading order and {@link PartId}.
    @NotNullByDefault
    record Entry(int flatIndex, int row, int col, ButtonMatrixCell cell, PartId partId) {}

    /// Immutable row definitions.
    private final @Unmodifiable List<ButtonMatrixRow> rows;
    /// Non-hidden cells in row-major reading order.
    private final @Unmodifiable List<Entry> entries;
    /// Lookup from {@link PartId} to non-hidden entry.
    private final Map<PartId, Entry> byPart = new HashMap<>();
    /// Lookup from cell ID to non-hidden entry.
    private final Map<String, Entry> byId = new HashMap<>();

    /// Visual style mode.
    private ButtonMatrixStyle style = ButtonMatrixStyle.SEPARATED;
    /// Selection mode.
    private ButtonMatrixSelectionMode selectionMode = ButtonMatrixSelectionMode.NONE;
    /// Control sizing preset.
    private ControlSize size = ControlSize.M;
    /// Horizontal gap between adjacent cells in {@link ButtonMatrixStyle#SEPARATED} mode.
    private float columnGap = DEFAULT_GAP;
    /// Vertical gap between adjacent rows in {@link ButtonMatrixStyle#SEPARATED} mode.
    private float rowGap = DEFAULT_GAP;
    /// Whether pressing a cell paints an elevated key-preview bubble above it.
    private boolean popoverPreview;
    /// Whether dragging across cells while pressed transfers active selection and repeat state.
    private boolean slideSelection = true;
    /// Whether pointer presses request real UI focus on the pressed cell.
    private boolean focusOnPress = true;
    /// Optional external highlight cell ID (used by virtual cursors when focus remains elsewhere).
    private @Nullable String highlightedId;

    /// Local checked set when uncontrolled.
    private final Signal<@Unmodifiable Set<String>> localChecked = Signal.of(Set.of());
    /// Authoritative checked set (local or external controlled signal).
    private ReadableSignal<@Unmodifiable Set<String>> checkedSource = localChecked;
    /// Callback invoked on cell activation.
    private Consumer<String> onActivate = ignored -> {};
    /// Callback invoked when the checked set changes.
    private Consumer<@Unmodifiable Set<String>> onCheckedChange = ignored -> {};
    /// Callback invoked in {@link ButtonMatrixSelectionMode#SINGLE} when selection changes.
    private Consumer<@Nullable String> onSelect = ignored -> {};

    /// Last focused cell ID used to retain a single roving Tab stop.
    private @Nullable String lastFocusedId;
    /// Currently pressed cell entry (for highlight, repeat, and popover preview).
    private @Nullable Entry activePressed;
    /// Captured pointer ID while a press is active.
    private int capturedPointer;
    /// Whether a pointer press is currently active.
    private boolean pointerDown;
    /// One-shot hold-to-repeat deadline handle, non-null only while a repeatable cell is held.
    private @Nullable DeadlineHandle repeatTimer;
    /// Cached cell rectangles computed for the most recent bounds.
    private Rect @Unmodifiable [] cachedRects = new Rect[0];
    /// Bounds matching {@link #cachedRects}.
    private Rect cachedBounds = Rect.EMPTY;
    /// RTL flag matching {@link #cachedRects}.
    private boolean cachedRtl;
    /// Most recent laid-out widget size captured during skin sub-part projection or painting.
    private Size lastLayoutSize = Size.ZERO;

    /// Shared immutable default keybinding table for {@link ButtonMatrixWidget}.
    public static final InputMap<ButtonMatrixWidget> DEFAULT_INPUT_MAP = buildDefaultInputMap();

    /// Builds default cell activation and roving 2D navigation bindings.
    private static InputMap<ButtonMatrixWidget> buildDefaultInputMap() {
        var b = InputMap.<ButtonMatrixWidget>builder();
        for (var key : new PhysicalKey[]{PhysicalKey.SPACE, PhysicalKey.ENTER}) {
            b.bind(KeyPattern.down(key, ModifierSpec.NONE), (c, cx) -> {
                if (cx.targetPartId() != null) {
                    @Nullable var entry = c.byPart.get(cx.targetPartId());
                    if (entry != null) {
                        c.lastFocusedId = entry.cell().id();
                        c.activateEntry(entry);
                    }
                }
                cx.preventDefault();
            });
            b.bind(new KeyPattern(key, KeyAction.REPEAT, ModifierSpec.NONE), (c, cx) -> cx.preventDefault());
        }
        for (var key : new PhysicalKey[]{PhysicalKey.LEFT, PhysicalKey.RIGHT, PhysicalKey.UP, PhysicalKey.DOWN,
                PhysicalKey.HOME, PhysicalKey.END}) {
            for (var action : new KeyAction[]{KeyAction.DOWN, KeyAction.REPEAT}) {
                b.bind(new KeyPattern(key, action, ModifierSpec.NONE), (c, cx) -> {
                    if (c.navigate(key, cx.targetPartId())) cx.preventDefault();
                });
            }
        }
        return b.build();
    }

    /// Creates a button matrix validating globally unique cell IDs across all rows.
    public ButtonMatrixWidget(List<ButtonMatrixRow> rows) {
        super(new Behavior(), new Skin());
        this.rows = List.copyOf(Objects.requireNonNull(rows, "rows"));
        if (this.rows.isEmpty()) {
            throw new IllegalArgumentException("ButtonMatrixWidget requires at least one row");
        }
        var seenIds = new HashSet<String>();
        var list = new ArrayList<Entry>();
        for (int r = 0; r < this.rows.size(); r++) {
            var cells = this.rows.get(r).cells();
            for (int c = 0; c < cells.size(); c++) {
                var cell = cells.get(c);
                if (!seenIds.add(cell.id())) {
                    throw new IllegalArgumentException("Duplicate ButtonMatrixCell id: " + cell.id());
                }
                if (!cell.hidden()) {
                    var partId = PartId.of(cell.id());
                    var entry = new Entry(list.size(), r, c, cell, partId);
                    list.add(entry);
                    byPart.put(partId, entry);
                    byId.put(cell.id(), entry);
                }
            }
        }
        this.entries = List.copyOf(list);
        focusable(false);
        touchSlopEnabled(false);
    }

    /// Creates a button matrix from varargs rows.
    public static ButtonMatrixWidget of(ButtonMatrixRow... rows) {
        return new ButtonMatrixWidget(List.of(rows));
    }

    /// Creates a button matrix from a list of rows.
    public static ButtonMatrixWidget of(List<ButtonMatrixRow> rows) {
        return new ButtonMatrixWidget(rows);
    }

    /// Returns the immutable row definitions.
    public @Unmodifiable List<ButtonMatrixRow> rows() {
        return rows;
    }

    /// Returns the current visual style.
    public ButtonMatrixStyle style() {
        return style;
    }

    /// Sets the visual style ({@link ButtonMatrixStyle#SEPARATED} or {@link ButtonMatrixStyle#CONNECTED}).
    public ButtonMatrixWidget style(ButtonMatrixStyle value) {
        checkMutation();
        style = Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Returns the current selection mode.
    public ButtonMatrixSelectionMode selectionMode() {
        return selectionMode;
    }

    /// Sets the selection mode.
    public ButtonMatrixWidget selectionMode(ButtonMatrixSelectionMode value) {
        checkMutation();
        selectionMode = Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.SEMANTICS);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the control size preset.
    public ControlSize size() {
        return size;
    }

    /// Sets the control size preset.
    public ButtonMatrixWidget size(ControlSize value) {
        checkMutation();
        size = Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets both horizontal and vertical gaps in {@link ButtonMatrixStyle#SEPARATED} mode.
    public ButtonMatrixWidget gaps(float columnGap, float rowGap) {
        checkMutation();
        if (!Float.isFinite(columnGap) || columnGap < 0f || !Float.isFinite(rowGap) || rowGap < 0f) {
            throw new IllegalArgumentException("ButtonMatrix gaps must be finite and >= 0");
        }
        this.columnGap = columnGap;
        this.rowGap = rowGap;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets whether an elevated preview bubble is drawn above the actively pressed cell.
    public ButtonMatrixWidget popoverPreview(boolean enabled) {
        checkMutation();
        popoverPreview = enabled;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Reports whether touch key-preview popovers are enabled.
    public boolean popoverPreview() {
        return popoverPreview;
    }

    /// Sets whether dragging across cells while pressed transfers the active highlight and repeat timer.
    public ButtonMatrixWidget slideSelection(boolean enabled) {
        checkMutation();
        slideSelection = enabled;
        return this;
    }

    /// Reports whether slide-across selection is enabled.
    public boolean slideSelection() {
        return slideSelection;
    }

    /// Sets whether pointer presses move real UI focus onto the pressed cell.
    public ButtonMatrixWidget focusOnPress(boolean enabled) {
        checkMutation();
        focusOnPress = enabled;
        return this;
    }

    /// Reports whether pointer presses request UI focus on the pressed cell.
    public boolean focusOnPress() {
        return focusOnPress;
    }

    /// Highlights one cell with an accent outline without changing real UI focus.
    public ButtonMatrixWidget highlightedId(@Nullable String cellId) {
        checkMutation();
        if (Objects.equals(highlightedId, cellId)) return this;
        @Nullable var prev = highlightedId;
        highlightedId = cellId;
        if (prev != null) {
            @Nullable var prevEntry = byId.get(prev);
            if (prevEntry != null) invalidatePaint(prevEntry.partId());
        }
        if (cellId != null) {
            @Nullable var nextEntry = byId.get(cellId);
            if (nextEntry != null) invalidatePaint(nextEntry.partId());
        }
        return this;
    }

    /// Returns the externally highlighted cell ID, or {@code null} when none is highlighted.
    public @Nullable String highlightedId() {
        return highlightedId;
    }

    /// Installs the activation callback receiving the activated cell's stable ID.
    public ButtonMatrixWidget onActivate(Consumer<String> listener) {
        checkMutation();
        onActivate = Objects.requireNonNull(listener, "listener");
        return this;
    }

    /// Sets the initial checked cell IDs in uncontrolled mode.
    public ButtonMatrixWidget checkedIds(Set<String> ids) {
        checkMutation();
        var copy = Set.copyOf(Objects.requireNonNull(ids, "ids"));
        localChecked.set(copy);
        checkedSource = localChecked;
        markDirty(DirtyDomain.SEMANTICS);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Binds a controlled checked-ID set signal and change listener.
    public ButtonMatrixWidget checkedIds(ReadableSignal<@Unmodifiable Set<String>> source,
                                         Consumer<@Unmodifiable Set<String>> listener) {
        checkMutation();
        checkedSource = Objects.requireNonNull(source, "source");
        onCheckedChange = Objects.requireNonNull(listener, "listener");
        markDirty(DirtyDomain.SEMANTICS);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Installs the change callback for checked ID updates.
    public ButtonMatrixWidget onCheckedChange(Consumer<@Unmodifiable Set<String>> listener) {
        checkMutation();
        onCheckedChange = Objects.requireNonNull(listener, "listener");
        return this;
    }

    /// Installs the single-selection convenience callback.
    public ButtonMatrixWidget onSelect(Consumer<@Nullable String> listener) {
        checkMutation();
        onSelect = Objects.requireNonNull(listener, "listener");
        return this;
    }

    /// Returns the currently checked cell IDs.
    public @Unmodifiable Set<String> checkedIds() {
        return checkedSource.peek();
    }

    /// Returns the reactive signal of checked cell IDs.
    public ReadableSignal<@Unmodifiable Set<String>> checkedIdsSignal() {
        return checkedSource;
    }

    /// Returns the single selected cell ID, or null if none is selected.
    public @Nullable String selectedId() {
        var ids = checkedSource.peek();
        return ids.isEmpty() ? null : ids.iterator().next();
    }

    /// Returns the resolved {@link PartId} for a non-hidden cell ID, or null if absent/hidden.
    public @Nullable PartId partIdOf(String cellId) {
        @Nullable var entry = byId.get(cellId);
        return entry == null ? null : entry.partId();
    }

    /// Tracks checked state reactively only while mounted.
    @Override
    protected void onMount() {
        super.onMount();
        watchPaint(() -> checkedSource.get());
    }

    /// Cancels any active repeat timer and clears transient press/popover state on unmount.
    @Override
    protected void onUnmount() {
        cancelPressAndRepeat();
        super.onUnmount();
    }

    /// Publishes this control as a group container matching its selection mode.
    @Override
    public SemanticRole semanticRole() {
        return switch (selectionMode) {
            case SINGLE -> SemanticRole.RADIO_GROUP;
            case NONE, MULTIPLE -> SemanticRole.GROUP;
        };
    }

    /// Publishes checked state flags for checked cells.
    @Override
    public int semanticFlags(@Nullable PartId part) {
        if (part == null) return 0;
        @Nullable var entry = byPart.get(part);
        if (entry == null) return 0;
        return checkedSource.peek().contains(entry.cell().id()) ? SemanticFlag.CHECKED.mask() : 0;
    }

    /// Disabled cells cannot be pressed or focused.
    @Override
    public boolean isPartDisabled(PartId part) {
        @Nullable var entry = byPart.get(part);
        return entry == null || entry.cell().disabled();
    }

    /// Maintains a single roving Tab stop across the entire matrix.
    @Override
    public boolean isTabStop(@Nullable PartId part) {
        if (part == null || isPartDisabled(part)) return false;
        if (lastFocusedId != null) {
            @Nullable var last = byId.get(lastFocusedId);
            if (last != null && !last.cell().disabled()) {
                return last.partId().equals(part);
            }
        }
        var checked = checkedSource.peek();
        if (!checked.isEmpty()) {
            for (var entry : entries) {
                if (!entry.cell().disabled() && checked.contains(entry.cell().id())) {
                    return entry.partId().equals(part);
                }
            }
        }
        for (var entry : entries) {
            if (!entry.cell().disabled()) {
                return entry.partId().equals(part);
            }
        }
        return false;
    }

    /// Enables rotary/gamepad edit mode whenever at least one enabled visible cell exists.
    @Override
    public boolean supportsEditMode(@Nullable PartId part) {
        if (isDisabled()) return false;
        for (var entry : entries) {
            if (!entry.cell().disabled()) return true;
        }
        return false;
    }

    /// Steps the focused/active cell sequentially across visible enabled cells in reading order.
    @Override
    public boolean handleEditStep(@Nullable PartId part, int delta) {
        if (!supportsEditMode(part)) return false;
        if (delta == 0) return true;
        var enabled = enabledEntries();
        if (enabled.isEmpty()) return false;
        int current = 0;
        @Nullable var refId = part != null ? part : (lastFocusedId == null ? null : partIdOf(lastFocusedId));
        if (refId != null) {
            for (int i = 0; i < enabled.size(); i++) {
                if (enabled.get(i).partId().equals(refId)) {
                    current = i;
                    break;
                }
            }
        }
        int target = Math.clamp(current + delta, 0, enabled.size() - 1);
        var next = enabled.get(target);
        lastFocusedId = next.cell().id();
        runtime().focusManager().requestFocus(new FocusTarget(this, next.partId()), true);
        return true;
    }

    /// Returns the cumulative number of cell recordings performed by the active skin cache.
    public int partRecordCount() {
        return skin() instanceof Skin s ? s.partCache.recordCount() : 0;
    }

    /// Resets the diagnostic cell recording counter on the active skin cache.
    public void resetPartRecordCount() {
        if (skin() instanceof Skin s) s.partCache.resetRecordCount();
    }

    /// Returns visible enabled entries in reading order.
    private List<Entry> enabledEntries() {
        var list = new ArrayList<Entry>(entries.size());
        for (var entry : entries) {
            if (!entry.cell().disabled()) list.add(entry);
        }
        return list;
    }

    /// Effective horizontal/vertical gaps respecting {@link #style}.
    private float effColGap() {
        return style == ButtonMatrixStyle.CONNECTED ? 0f : columnGap;
    }

    private float effRowGap() {
        return style == ButtonMatrixStyle.CONNECTED ? 0f : rowGap;
    }

    /// Computes exact pixel-aligned cell rectangles for all non-hidden entries.
    Rect[] computeCellRects(Rect bounds) {
        boolean rtl = isRtlHorizontal();
        if (bounds.equals(cachedBounds) && rtl == cachedRtl && cachedRects.length == entries.size()) {
            return cachedRects;
        }
        Rect[] rects = new Rect[entries.size()];
        int rowCount = rows.size();
        float rGap = effRowGap();
        float cGap = effColGap();
        float totalRowGap = Math.max(0, rowCount - 1) * rGap;
        float availH = Math.max(0f, bounds.height() - totalRowGap);
        float rowWeightSum = 0f;
        for (var row : rows) rowWeightSum += row.heightWeight();

        int entryIdx = 0;
        float accRowWeight = 0f;
        float prevY = bounds.y();
        for (int r = 0; r < rowCount; r++) {
            var row = rows.get(r);
            accRowWeight += row.heightWeight();
            float nextY = r == rowCount - 1
                    ? bounds.maxY()
                    : bounds.y() + Math.round(availH * (accRowWeight / rowWeightSum)) + r * rGap;
            float rowY = r == 0 ? bounds.y() : prevY + rGap;
            float rowH = Math.max(0f, nextY - rowY);
            prevY = nextY;

            var cells = row.cells();
            int cellCount = cells.size();
            float totalColGap = Math.max(0, cellCount - 1) * cGap;
            float availW = Math.max(0f, bounds.width() - totalColGap);
            float colWeightSum = 0f;
            for (var cell : cells) colWeightSum += cell.widthWeight();

            float accW = 0f;
            float prevEdge = 0f;
            for (int c = 0; c < cellCount; c++) {
                var cell = cells.get(c);
                accW += cell.widthWeight();
                float start = c == 0 ? 0f : prevEdge + cGap;
                float end = c == cellCount - 1
                        ? bounds.width()
                        : Math.round(availW * (accW / colWeightSum)) + c * cGap;
                float w = Math.max(0f, end - start);
                prevEdge = end;
                if (!cell.hidden()) {
                    float x = rtl ? bounds.maxX() - start - w : bounds.x() + start;
                    rects[entryIdx++] = new Rect(x, rowY, w, rowH);
                }
            }
        }
        cachedBounds = bounds;
        cachedRtl = rtl;
        cachedRects = rects;
        return rects;
    }

    /// Returns the enabled non-hidden entry containing widget-local point {@code (lx, ly)}, or null.
    private @Nullable Entry hitEntryLocal(float lx, float ly) {
        var bounds = new Rect(0, 0, lastLayoutSize.width(), lastLayoutSize.height());
        var rects = computeCellRects(bounds);
        for (int i = 0; i < rects.length; i++) {
            var r = rects[i];
            if (lx >= r.x() && lx <= r.maxX() && ly >= r.y() && ly <= r.maxY()) {
                var entry = entries.get(i);
                return entry.cell().disabled() ? null : entry;
            }
        }
        return null;
    }

    /// Maps a viewport pointer position into widget-local space via the published hit-test snapshot.
    private @Nullable Entry hitEntryWorld(float wx, float wy) {
        @Nullable var hits = runtime().lastHitTestSnapshot();
        if (hits == null) return null;
        @Nullable var local = hits.visualLocalPoint(this, null, wx, wy, runtime().visualPose());
        return local == null ? null : hitEntryLocal(local.x(), local.y());
    }

    /// Activates one cell: updates checked state per selection mode and emits callbacks.
    private void activateEntry(Entry entry) {
        var cell = entry.cell();
        if (cell.disabled() || isEffectivelyDisabled()) return;
        String id = cell.id();
        if (selectionMode == ButtonMatrixSelectionMode.SINGLE) {
            var current = checkedSource.peek();
            if (!current.equals(Set.of(id))) {
                var next = Set.of(id);
                if (checkedSource == localChecked) localChecked.set(next);
                onCheckedChange.accept(next);
                onSelect.accept(id);
                markDirty(DirtyDomain.SEMANTICS);
                markDirty(DirtyDomain.PAINT);
            }
        } else if (selectionMode == ButtonMatrixSelectionMode.MULTIPLE || cell.checkable()) {
            var next = new LinkedHashSet<>(checkedSource.peek());
            if (!next.remove(id)) next.add(id);
            var immutable = Set.copyOf(next);
            if (checkedSource == localChecked) localChecked.set(immutable);
            onCheckedChange.accept(immutable);
            markDirty(DirtyDomain.SEMANTICS);
            markDirty(DirtyDomain.PAINT);
        }
        onActivate.accept(id);
    }

    /// Cancels any active hold-to-repeat deadline without firing.
    private void cancelRepeat() {
        if (repeatTimer != null) {
            repeatTimer.cancel();
            repeatTimer = null;
        }
    }

    /// Clears transient press highlight, popover preview, pointer capture flag, and repeat timer.
    private void cancelPressAndRepeat() {
        cancelRepeat();
        if (activePressed != null) {
            setPartPseudoState(activePressed.partId(), PseudoState.PRESSED, false);
            activePressed = null;
            if (popoverPreview) markDirty(DirtyDomain.PAINT);
        }
        pointerDown = false;
    }

    /// Arms the next one-shot hold-to-repeat deadline for {@code entry}.
    private void scheduleRepeat(Entry entry, Duration delay) {
        cancelRepeat();
        if (!isMounted() || activePressed != entry || entry.cell().disabled()) return;
        repeatTimer = runtime().deadlines().scheduleAfter(delay, () -> {
            if (!isMounted() || activePressed != entry || !pointerDown || entry.cell().disabled()) {
                cancelRepeat();
                return;
            }
            activateEntry(entry);
            scheduleRepeat(entry, REPEAT_INTERVAL);
        });
    }

    /// Transitions the active pressed cell (used on initial press and touch slide-across).
    private void setActivePressed(@Nullable Entry next, boolean fireImmediateRepeat) {
        if (activePressed == next) return;
        cancelRepeat();
        if (activePressed != null) {
            setPartPseudoState(activePressed.partId(), PseudoState.PRESSED, false);
        }
        activePressed = next;
        if (next != null) {
            setPartPseudoState(next.partId(), PseudoState.PRESSED, true);
            lastFocusedId = next.cell().id();
            if (fireImmediateRepeat && next.cell().repeatable()) {
                activateEntry(next);
                scheduleRepeat(next, REPEAT_INITIAL_DELAY);
            }
        }
        if (popoverPreview) markDirty(DirtyDomain.PAINT);
    }

    /// Moves focus using RTL-aware horizontal stepping and center-X projection for vertical moves.
    private boolean navigate(PhysicalKey key, @Nullable PartId part) {
        if (entries.isEmpty()) return false;
        @Nullable Entry current = part == null ? null : byPart.get(part);
        if (current == null && lastFocusedId != null) current = byId.get(lastFocusedId);
        if (current == null) {
            var enabled = enabledEntries();
            if (enabled.isEmpty()) return false;
            current = enabled.getFirst();
        }
        boolean handled = true;
        boolean rtl = isRtlHorizontal();
        @Nullable Entry target = switch (key) {
            case HOME -> {
                var enabled = enabledEntries();
                yield enabled.isEmpty() ? null : enabled.getFirst();
            }
            case END -> {
                var enabled = enabledEntries();
                yield enabled.isEmpty() ? null : enabled.getLast();
            }
            case LEFT -> moveHorizontal(current, rtl ? 1 : -1);
            case RIGHT -> moveHorizontal(current, rtl ? -1 : 1);
            case UP -> moveVertical(current, -1);
            case DOWN -> moveVertical(current, 1);
            default -> {
                handled = false;
                yield null;
            }
        };
        if (!handled) return false;
        if (target != null) {
            lastFocusedId = target.cell().id();
            runtime().focusManager().requestFocus(new FocusTarget(this, target.partId()), true);
        }
        return true;
    }

    /// Steps left/right within the same row, skipping hidden and disabled cells.
    private @Nullable Entry moveHorizontal(Entry current, int step) {
        var row = current.row();
        @Nullable Entry candidate = null;
        int bestColDist = Integer.MAX_VALUE;
        for (var entry : entries) {
            if (entry.row() != row || entry.cell().disabled()) continue;
            int delta = entry.col() - current.col();
            if (step > 0 && delta > 0 && delta < bestColDist) {
                bestColDist = delta;
                candidate = entry;
            } else if (step < 0 && delta < 0 && -delta < bestColDist) {
                bestColDist = -delta;
                candidate = entry;
            }
        }
        return candidate;
    }

    /// Moves up/down to the nearest enabled cell in an adjacent row using center-X projection.
    private @Nullable Entry moveVertical(Entry current, int rowStep) {
        var rects = computeCellRects(new Rect(0, 0, lastLayoutSize.width(), lastLayoutSize.height()));
        float targetCenterX = rects[current.flatIndex()].centerX();
        for (int r = current.row() + rowStep; r >= 0 && r < rows.size(); r += rowStep) {
            @Nullable Entry best = null;
            float bestDist = Float.POSITIVE_INFINITY;
            for (var entry : entries) {
                if (entry.row() != r || entry.cell().disabled()) continue;
                var rect = rects[entry.flatIndex()];
                float dist = (targetCenterX >= rect.x() && targetCenterX <= rect.maxX())
                        ? 0f
                        : Math.abs(rect.centerX() - targetCenterX);
                if (dist < bestDist) {
                    bestDist = dist;
                    best = entry;
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    /// Paints an elevated rounded key-preview bubble above the actively pressed cell.
    @Override
    public void paintOverlay(Canvas canvas, Rect localBounds) {
        if (!popoverPreview || activePressed == null || activePressed.cell().disabled()) return;
        var rects = computeCellRects(localBounds);
        var cellRect = rects[activePressed.flatIndex()];
        var cell = activePressed.cell();
        float popW = Math.max(cellRect.width() + 10f, 44f);
        float popH = Math.max(cellRect.height() + 8f, 40f);
        float popX = Math.clamp(cellRect.centerX() - popW / 2f, localBounds.x(),
                Math.max(localBounds.x(), localBounds.maxX() - popW));
        float popY = Math.max(localBounds.y() - popH - 6f, localBounds.y());
        if (cellRect.y() - popH - 6f >= localBounds.y()) {
            popY = cellRect.y() - popH - 6f;
        }
        var bubble = RoundedRect.of(popX, popY, popW, popH, 8f);
        var p = theme().palette();
        canvas.drawShadow(bubble, theme().metrics().elevationMd());
        canvas.fillRoundedRect(bubble, Brush.solid(p.surfaceElevated()));
        canvas.strokeRoundedRect(bubble, 1f, Brush.solid(p.border()));
        var label = shapeText(cell.label(), 600, environment().get(Environment.WRITING_MODE),
                theme().fontSize(size) * 1.25f);
        if (label != null) {
            var ext = label.extent();
            canvas.drawGlyphRuns(label.glyphRuns(),
                    bubble.bounds().centerX() - ext.width() / 2f,
                    bubble.bounds().centerY() - ext.height() / 2f,
                    Brush.solid(p.textPrimary()));
        } else if (cell.icon() != null) {
            float iconSz = Math.min(20f, Math.min(popW, popH) - 12f);
            VectorIcons.paint(canvas, cell.icon(),
                    new Rect(bubble.bounds().centerX() - iconSz / 2f, bubble.bounds().centerY() - iconSz / 2f,
                            iconSz, iconSz), p.textPrimary(), 1.6f);
        }
    }

    /// Interaction handler managing capture, slide-across, hold-to-repeat, keyboard, and A11y actions.
    @NotNullByDefault
    private static final class Behavior implements ControlBehavior<ButtonMatrixWidget> {
        /// Initial cell captured on pointer-down when {@code slideSelection == false}.
        private @Nullable Entry initialPress;

        @Override
        public void pointer(ButtonMatrixWidget c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (e.button() > 1 && (e.action() == PointerAction.DOWN || e.action() == PointerAction.UP)) {
                return;
            }
            if (e.action() == PointerAction.DOWN && !c.pointerDown) {
                @Nullable var hit = c.hitEntryWorld(e.x(), e.y());
                if (hit == null && cx.targetPartId() != null) {
                    @Nullable var byPart = c.byPart.get(cx.targetPartId());
                    if (byPart != null && !byPart.cell().disabled()) hit = byPart;
                }
                if (hit == null) return;
                c.lastFocusedId = hit.cell().id();
                if (c.focusOnPress) {
                    c.runtime().focusManager().requestFocus(new FocusTarget(c, hit.partId()), false);
                }
                c.capturedPointer = e.pointerId();
                c.pointerDown = true;
                initialPress = hit;
                c.runtime().inputDispatcher().setPointerCapture(
                        c.capturedPointer, c, hit.partId(), PointerCaptureMode.INTERRUPTIBLE);
                c.setActivePressed(hit, true);
            } else if (c.pointerDown && e.pointerId() == c.capturedPointer && e.action() == PointerAction.MOVE) {
                @Nullable var over = c.hitEntryWorld(e.x(), e.y());
                if (c.slideSelection) {
                    c.setActivePressed(over, true);
                } else {
                    c.setActivePressed(over == initialPress ? initialPress : null, false);
                }
            } else if (c.pointerDown && e.pointerId() == c.capturedPointer
                    && (e.action() == PointerAction.UP || e.action() == PointerAction.CANCEL)) {
                @Nullable var releaseTarget = e.action() == PointerAction.UP
                        ? (c.slideSelection ? c.hitEntryWorld(e.x(), e.y())
                                : (c.hitEntryWorld(e.x(), e.y()) == initialPress ? initialPress : null))
                        : null;
                boolean alreadyFiredOnPress = releaseTarget != null && releaseTarget.cell().repeatable();
                c.runtime().inputDispatcher().releasePointerCapture(c.capturedPointer);
                initialPress = null;
                c.cancelPressAndRepeat();
                if (releaseTarget != null && !alreadyFiredOnPress) {
                    c.activateEntry(releaseTarget);
                }
            }
        }

        @Override
        public InputMap<ButtonMatrixWidget> defaultInputMap() {
            return DEFAULT_INPUT_MAP;
        }

        @Override
        public void key(ButtonMatrixWidget c, RoutedEventContext<KeyEvent> cx) {
            var event = cx.event();
            if (event.action() == KeyAction.UP) return;
            var key = event.physicalKey();
            if (key == PhysicalKey.SPACE || key == PhysicalKey.ENTER) {
                if ((event.modifiersMask() & (KeyEvent.CTRL | KeyEvent.ALT | KeyEvent.META | KeyEvent.SHIFT)) != 0) {
                    return;
                }
                if (event.action() == KeyAction.DOWN && cx.targetPartId() != null) {
                    @Nullable var entry = c.byPart.get(cx.targetPartId());
                    if (entry != null) {
                        c.lastFocusedId = entry.cell().id();
                        c.activateEntry(entry);
                    }
                }
            } else if (!c.navigate(key, cx.targetPartId())) {
                return;
            }
            cx.preventDefault();
        }

        @Override
        public boolean perform(ButtonMatrixWidget c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || part == null) return false;
            @Nullable var entry = c.byPart.get(part);
            if (entry == null || entry.cell().disabled()) return false;
            c.lastFocusedId = entry.cell().id();
            c.activateEntry(entry);
            return true;
        }
    }

    /// Default lookless theme-driven skin rendering both {@code SEPARATED} and {@code CONNECTED} styles.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<ButtonMatrixWidget> {
        /// Cached shaped labels indexed by flat non-hidden entry index.
        private final List<@Nullable TextLayoutResult> labels = new ArrayList<>();
        /// Per-cell immutable DisplayList cache enabling O(1) reuse across unchanged cells.
        private final PartDisplayListCache partCache = new PartDisplayListCache();

        @Override
        public void uninstall(ButtonMatrixWidget c) {
            partCache.clear();
        }

        @Override
        public LayoutMetrics measure(ButtonMatrixWidget c, LayoutContext cx, BoxConstraints limits) {
            labels.clear();
            var mode = c.environment().get(Environment.WRITING_MODE);
            float fontSize = c.theme().fontSize(c.size);
            float minUnitW = 36f;
            for (var entry : c.entries) {
                var cell = entry.cell();
                @Nullable var shaped = cell.label().isEmpty() ? null : c.shapeText(cell.label(), 500, mode, fontSize);
                labels.add(shaped);
                float textW = shaped == null ? 0f : shaped.extent().width();
                float iconW = cell.icon() == null ? 0f : (cell.label().isEmpty() ? 16f : 20f);
                float needed = (textW + iconW + 18f) / Math.max(0.25f, cell.widthWeight());
                minUnitW = Math.max(minUnitW, needed);
            }
            float naturalW = 0f;
            float cGap = c.effColGap();
            for (var row : c.rows) {
                float wSum = 0f;
                for (var cell : row.cells()) wSum += cell.widthWeight();
                naturalW = Math.max(naturalW, wSum * minUnitW + Math.max(0, row.cells().size() - 1) * cGap);
            }
            float rowH = c.theme().height(c.size);
            float weightSum = 0f;
            for (var row : c.rows) weightSum += row.heightWeight();
            float naturalH = weightSum * rowH + Math.max(0, c.rows.size() - 1) * c.effRowGap();
            var constrained = limits.constrain(new Size(naturalW, naturalH));
            return LayoutMetrics.of(constrained.width(), constrained.height());
        }

        @Override
        public @Unmodifiable List<SubPart> subParts(ButtonMatrixWidget c, Rect bounds) {
            c.lastLayoutSize = new Size(bounds.width(), bounds.height());
            var rects = c.computeCellRects(bounds);
            var role = switch (c.selectionMode) {
                case SINGLE -> SemanticRole.RADIO;
                case MULTIPLE, NONE -> SemanticRole.BUTTON;
            };
            var list = new ArrayList<SubPart>(c.entries.size());
            for (int i = 0; i < c.entries.size(); i++) {
                var entry = c.entries.get(i);
                var cell = entry.cell();
                list.add(new SubPart(entry.partId(), rects[i], !cell.disabled(), true,
                        role, cell.resolvedAccessibleName(), null, null, null));
            }
            return List.copyOf(list);
        }

        @Override
        public void paint(ButtonMatrixWidget c, Canvas canvas, Rect box, float scale) {
            c.lastLayoutSize = new Size(box.width(), box.height());
            partCache.prepare(c, box, scale);
            var p = c.theme().palette();
            boolean contrast = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST;
            float radius = c.theme().metrics().radiusMd();
            var rects = c.computeCellRects(box);
            var checked = c.checkedSource.peek();
            boolean separated = c.style == ButtonMatrixStyle.SEPARATED;

            if (!separated) {
                var outer = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), radius);
                canvas.fillRoundedRect(outer, Brush.solid(p.surfaceSubtle()));
                canvas.withClip(outer, clip -> paintCells(c, clip, box, rects, checked, p, contrast, 0f, false, scale));
                canvas.strokeRoundedRect(outer, 1f, Brush.solid(contrast ? p.border() : p.borderSubtle()));
            } else {
                paintCells(c, canvas, box, rects, checked, p, contrast, radius, true, scale);
            }
        }

        private void paintCells(ButtonMatrixWidget c, Canvas canvas, Rect box, Rect[] rects, Set<String> checked,
                                org.glavo.oruto.theme.ThemePalette p, boolean contrast, float radius,
                                boolean separated, float scale) {
            var borderColor = contrast ? p.border() : p.borderSubtle();
            for (int i = 0; i < c.entries.size(); i++) {
                var entry = c.entries.get(i);
                var cell = entry.cell();
                var r = rects[i];
                var part = entry.partId();
                @Nullable var shaped = i < labels.size() ? labels.get(i) : null;
                var cellList = partCache.getOrRecord(c, part, r, scale, target -> {
                    boolean disabled = c.isEffectivelyDisabled() || cell.disabled();
                    boolean isChecked = checked.contains(cell.id());
                    boolean pressed = !disabled && c.hasPartPseudoState(part, PseudoState.PRESSED);
                    boolean hovered = !disabled && c.hasPartPseudoState(part, PseudoState.HOVERED);
                    @Nullable var variant = cell.variant();

                    Color fill;
                    Color ink;
                    if (disabled) {
                        fill = p.surfaceSubtle();
                        ink = p.textDisabled();
                    } else if (variant == ControlVariant.ACCENT || variant == ControlVariant.PRIMARY) {
                        fill = pressed ? p.accentActive() : hovered ? p.accentHover() : p.accent();
                        ink = p.onAccent();
                    } else if (variant == ControlVariant.NEGATIVE) {
                        var neg = p.negative();
                        fill = pressed ? Color.of(neg.space(), neg.c0(), neg.c1(), neg.c2(), 0.85f)
                                : hovered ? Color.of(neg.space(), neg.c0(), neg.c1(), neg.c2(), 0.92f) : neg;
                        ink = p.onNegative();
                    } else if (isChecked) {
                        fill = pressed ? p.accentActive() : p.accent();
                        ink = p.onAccent();
                    } else if (pressed) {
                        fill = p.surfaceActive();
                        ink = p.textPrimary();
                    } else if (hovered) {
                        fill = p.surfaceHover();
                        ink = p.textPrimary();
                    } else {
                        fill = separated ? p.surfaceElevated() : p.surfaceSubtle();
                        ink = p.textPrimary();
                    }

                    if (separated) {
                        var tile = RoundedRect.of(r.x(), r.y(), r.width(), r.height(), radius);
                        target.fillRoundedRect(tile, Brush.solid(fill));
                        boolean isHighlighted = cell.id().equals(c.highlightedId);
                        target.strokeRoundedRect(tile, isHighlighted ? 2f : 1f,
                                Brush.solid(isHighlighted ? p.accent() : borderColor));
                    } else {
                        target.fillRect(r, Brush.solid(fill));
                        if (r.x() > box.x() + 0.5f) {
                            target.fillRect(new Rect(r.x(), r.y(), 1f, r.height()), Brush.solid(borderColor));
                        }
                        if (r.y() > box.y() + 0.5f) {
                            target.fillRect(new Rect(r.x(), r.y(), r.width(), 1f), Brush.solid(borderColor));
                        }
                        if (cell.id().equals(c.highlightedId)) {
                            target.strokeRoundedRect(RoundedRect.of(r.inset(1f, 1f), CornerRadii.all(2f)), 2f, Brush.solid(p.accent()));
                        }
                    }

                    float textW = shaped == null ? 0f : shaped.extent().width();
                    float iconSize = 15f;
                    float iconGap = (cell.icon() != null && shaped != null) ? 5f : 0f;
                    float iconTotal = cell.icon() == null ? 0f : iconSize + iconGap;
                    float contentW = iconTotal + textW;
                    float startX = r.centerX() - contentW / 2f;

                    target.withClip(r, clip -> {
                        if (cell.icon() != null) {
                            VectorIcons.paint(clip, cell.icon(),
                                    new Rect(startX, r.centerY() - iconSize / 2f, iconSize, iconSize), ink, 1.5f);
                        }
                        if (shaped != null) {
                            clip.drawGlyphRuns(shaped.glyphRuns(), startX + iconTotal,
                                    r.centerY() - shaped.extent().height() / 2f, Brush.solid(ink));
                        }
                    });
                    c.paintFocusRing(target, r, separated ? radius : 2f, part);
                });
                canvas.drawDisplayList(cellList);
            }
        }
    }
}
