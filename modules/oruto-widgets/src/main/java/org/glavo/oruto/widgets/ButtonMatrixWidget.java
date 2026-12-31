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
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.InputMap;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyPattern;
import org.glavo.oruto.core.input.ModifierSpec;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.ControlSize;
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
    final @Unmodifiable List<Entry> entries;
    /// Lookup from {@link PartId} to non-hidden entry.
    final Map<PartId, Entry> byPart = new HashMap<>();
    /// Lookup from cell ID to non-hidden entry.
    private final Map<String, Entry> byId = new HashMap<>();
    /// Cached weighted geometry and spatial navigation helper.
    final ButtonMatrixLayout layout = new ButtonMatrixLayout();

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
    @Nullable String lastFocusedId;
    /// Currently pressed cell entry (for highlight, repeat, and popover preview).
    @Nullable Entry activePressed;
    /// Captured pointer ID while a press is active.
    int capturedPointer;
    /// Whether a pointer press is currently active.
    boolean pointerDown;
    /// One-shot hold-to-repeat deadline handle, non-null only while a repeatable cell is held.
    private @Nullable DeadlineHandle repeatTimer;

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
            b.bind(KeyPattern.of(key, KeyAction.REPEAT, ModifierSpec.NONE), (c, cx) -> cx.preventDefault());
        }
        for (var key : new PhysicalKey[]{PhysicalKey.LEFT, PhysicalKey.RIGHT, PhysicalKey.UP, PhysicalKey.DOWN,
                PhysicalKey.HOME, PhysicalKey.END}) {
            for (var action : new KeyAction[]{KeyAction.DOWN, KeyAction.REPEAT}) {
                b.bind(KeyPattern.of(key, action, ModifierSpec.NONE), (c, cx) -> {
                    if (c.navigate(key, cx.targetPartId())) cx.preventDefault();
                });
            }
        }
        return b.build();
    }

    /// Creates a button matrix validating globally unique cell IDs across all rows.
    public ButtonMatrixWidget(List<ButtonMatrixRow> rows) {
        super(new ButtonMatrixBehavior(), new ButtonMatrixSkin());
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
        focusedValue(org.glavo.oruto.core.focus.FocusedValues.GAMEPAD_HINTS, List.of(
                org.glavo.oruto.core.focus.GamepadHint.of(
                        org.glavo.oruto.spi.controller.UINavigationAction.CONFIRM, "Activate")));
        onNavigation(org.glavo.oruto.core.input.EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() != org.glavo.oruto.spi.controller.UINavigationAction.CONFIRM || isDisabled()) return;
            @Nullable PartId part = cx.targetPartId();
            if (part == null) return;
            boolean down = cx.event().isPressedOrRepeat();
            setPartPseudoState(part, PseudoState.PRESSED, down);
        });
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

    /// Enables rotary edit mode whenever at least one enabled visible cell exists.
    @Override
    public boolean supportsEditMode(@Nullable PartId part) {
        if (isDisabled()) return false;
        for (var entry : entries) {
            if (!entry.cell().disabled()) return true;
        }
        return false;
    }

    @Override
    public EditModeTrigger editModeTrigger(@Nullable PartId part) {
        return EditModeTrigger.ROTARY_ONLY;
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
        return skin() instanceof ButtonMatrixSkin s ? s.partCache.recordCount() : 0;
    }

    /// Resets the diagnostic cell recording counter on the active skin cache.
    public void resetPartRecordCount() {
        if (skin() instanceof ButtonMatrixSkin s) s.partCache.resetRecordCount();
    }

    /// Exposes the owning UI runtime to package-private collaborators.
    UIRuntime ownerRuntime() {
        return runtime();
    }

    /// Package-private bridge to {@link #shapeText(String, int, WritingMode, float)}.
    @Nullable TextLayoutResult shapeMatrixText(String text, int weight, WritingMode mode, float fontSize) {
        return shapeText(text, weight, mode, fontSize);
    }

    /// Package-private bridge to {@link #paintFocusRing(Canvas, Rect, float, PartId)}.
    void paintMatrixFocusRing(Canvas target, Rect rect, float radius, PartId part) {
        paintFocusRing(target, rect, radius, part);
    }

    /// Returns visible enabled entries in reading order.
    private List<Entry> enabledEntries() {
        var list = new ArrayList<Entry>(entries.size());
        for (var entry : entries) {
            if (!entry.cell().disabled()) list.add(entry);
        }
        return list;
    }

    /// Effective horizontal gap respecting {@link #style}.
    float effColGap() {
        return style == ButtonMatrixStyle.CONNECTED ? 0f : columnGap;
    }

    /// Effective vertical gap respecting {@link #style}.
    float effRowGap() {
        return style == ButtonMatrixStyle.CONNECTED ? 0f : rowGap;
    }

    /// Activates one cell: updates checked state per selection mode and emits callbacks.
    void activateEntry(Entry entry) {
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
    void cancelPressAndRepeat() {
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
    void setActivePressed(@Nullable Entry next, boolean fireImmediateRepeat) {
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
    boolean navigate(PhysicalKey key, @Nullable PartId part) {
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
            case LEFT -> ButtonMatrixLayout.moveHorizontal(entries, current, rtl ? 1 : -1);
            case RIGHT -> ButtonMatrixLayout.moveHorizontal(entries, current, rtl ? -1 : 1);
            case UP -> layout.moveVertical(this, current, -1);
            case DOWN -> layout.moveVertical(this, current, 1);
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

    /// Paints an elevated rounded key-preview bubble above the actively pressed cell.
    @Override
    public void paintOverlay(Canvas canvas, Rect localBounds) {
        ButtonMatrixSkin.paintPreviewOverlay(this, canvas, localBounds);
    }
}
