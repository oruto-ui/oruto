package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntPredicate;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.EditApplyResult;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.control.TextEditTransaction;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.ime.IMEAnchor;
import org.glavo.oruto.spi.ime.IMEEvent;
import org.glavo.oruto.spi.ime.IMEEventKind;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.glavo.oruto.spi.ime.IMEInputOptions;
import org.glavo.oruto.spi.ime.IMETextOrientation;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Single-focusable N-cell OTP/PIN verification-code input implementing {@link TextInputClient}
/// with per-cell {@link SubPart} geometry, atomic clipboard paste distribution, auto-advance,
/// Backspace clear/retreat, masking ({@link SemanticFlag#PASSWORD}), and themeable skins.
@NotNullByDefault
public final class PinInputWidget extends ThemedControl<PinInputWidget> implements TextInputClient {
    /// Minimum supported cell count.
    public static final int MIN_LENGTH = 2;
    /// Maximum supported cell count.
    public static final int MAX_LENGTH = 12;
    /// Extra visual gap added for a group hyphen separator.
    private static final float GROUP_SEPARATOR_WIDTH = 18f;
    /// Monotonic session identity generator for native IME connections.
    private static long nextSessionId = 1L;

    /// Cell count (`2..12`).
    private final int length;
    /// Stable per-cell part identifiers.
    private final PartId @Unmodifiable [] cellParts;
    /// Owned signal when uncontrolled.
    private final @Nullable Signal<String> localValue;
    /// Authoritative value signal (local or external).
    private final ReadableSignal<String> valueSignal;
    /// Change callback fired on edits.
    private @Nullable Consumer<String> onChange;
    /// Completion callback fired once whenever all cells become populated.
    private @Nullable Consumer<String> onComplete;
    /// Whether characters render as bullet masks.
    private boolean masked;
    /// Whether ASCII letters are allowed alongside digits.
    private boolean alphanumeric;
    /// Optional custom code-point acceptance filter.
    private @Nullable IntPredicate charFilter;
    /// Optional reactive validation error signal.
    private @Nullable ReadableBooleanSignal errorSignal;
    /// Static validation error flag when no signal is attached.
    private boolean staticError;
    /// Optional empty-cell placeholder character (`'\0'` for none).
    private char placeholder;
    /// Logical width of one cell.
    private float cellWidth = 40f;
    /// Logical height of one cell.
    private float cellHeight = 48f;
    /// Gap between adjacent cells.
    private float gap = 8f;
    /// Optional visual group stride (`<= 0` disables grouping).
    private int groupSize;
    /// Whether edits are blocked while cells remain visible.
    private boolean readOnly;
    /// Active zero-based cell index for keyboard input and focus highlight.
    private int activeCell;
    /// Active IME session identity.
    private final long sessionId = nextSessionId++;
    /// Monotonic committed edit revision counter.
    private long editRevision;
    /// Tracks whether {@link #onComplete} has already fired for the current full value.
    private String lastCompletedValue = "";
    /// Last displayed value cached for completion edge detection.
    private String cachedValue;

    /// Constructs a PIN input widget.
    private PinInputWidget(int length, @Nullable Signal<String> localValue,
                           ReadableSignal<String> valueSignal, @Nullable Consumer<String> onChange) {
        super(new Behavior(), new DefaultSkin());
        this.length = validateLength(length);
        this.cellParts = new PartId[this.length];
        for (int i = 0; i < this.length; i++) cellParts[i] = PartId.of("cell-" + i);
        this.localValue = localValue;
        this.valueSignal = Objects.requireNonNull(valueSignal, "valueSignal");
        this.onChange = onChange;
        this.cachedValue = clampValue(valueSignal.peek());
        this.activeCell = Math.min(cachedValue.length(), this.length - 1);
        focusable(true);
        style(s -> s.cursor(CursorShape.TEXT));
    }

    /// Validates that {@code length} falls within {@code [2, 12]}.
    public static int validateLength(int length) {
        if (length < MIN_LENGTH || length > MAX_LENGTH) {
            throw new IllegalArgumentException("PinInput length must be in [" + MIN_LENGTH + ", " + MAX_LENGTH + "]: " + length);
        }
        return length;
    }

    /// Creates an uncontrolled numeric PIN input with {@code length} cells.
    public static PinInputWidget of(int length) {
        var local = Signal.of("");
        return new PinInputWidget(length, local, local, null);
    }

    /// Creates a controlled PIN input bound to {@code value} and {@code onChange}.
    public static PinInputWidget controlled(int length, ReadableSignal<String> value, Consumer<String> onChange) {
        return new PinInputWidget(length, null, value, Objects.requireNonNull(onChange, "onChange"));
    }

    /// Returns the number of cells.
    public int length() { return length; }

    /// Returns the current filtered value (at most {@link #length()} characters).
    public String value() { return clampValue(valueSignal.peek()); }

    /// Returns the active zero-based input cell index.
    public int activeCell() { return activeCell; }

    /// Returns whether entered characters are masked.
    public boolean isMasked() { return masked; }

    /// Returns whether ASCII alphanumeric entry is permitted.
    public boolean isAlphanumeric() { return alphanumeric; }

    /// Returns whether validation error styling is currently active.
    public boolean isError() {
        return errorSignal != null ? errorSignal.peek() : staticError;
    }

    /// Returns the empty-cell placeholder character ({@code '\0'} if none).
    public char placeholder() { return placeholder; }

    /// Returns cell width in logical pixels.
    public float cellWidth() { return cellWidth; }

    /// Returns cell height in logical pixels.
    public float cellHeight() { return cellHeight; }

    /// Returns gap between cells in logical pixels.
    public float gap() { return gap; }

    /// Returns optional visual grouping stride (`<= 0` for ungrouped).
    public int groupSize() { return groupSize; }

    /// Returns whether the input is read-only.
    public boolean isReadOnly() { return readOnly; }

    /// Enables or disables bullet masking and {@link SemanticFlag#PASSWORD}.
    public PinInputWidget masked(boolean value) {
        checkMutation();
        if (masked != value) {
            masked = value;
            invalidateVisuals();
        }
        return this;
    }

    /// Enables or disables ASCII alphanumeric characters alongside digits.
    public PinInputWidget alphanumeric(boolean value) {
        checkMutation();
        alphanumeric = value;
        return this;
    }

    /// Installs or clears a custom character acceptance filter.
    public PinInputWidget charFilter(@Nullable IntPredicate filter) {
        checkMutation();
        charFilter = filter;
        return this;
    }

    /// Replaces the change listener.
    public PinInputWidget onChange(@Nullable Consumer<String> listener) {
        checkMutation();
        onChange = listener;
        return this;
    }

    /// Replaces the completion callback fired when all cells are populated.
    public PinInputWidget onComplete(@Nullable Consumer<String> listener) {
        checkMutation();
        onComplete = listener;
        return this;
    }

    /// Sets static validation error highlight state.
    public PinInputWidget error(boolean value) {
        checkMutation();
        errorSignal = null;
        staticError = value;
        invalidateVisuals();
        return this;
    }

    /// Binds a reactive validation error highlight signal.
    public PinInputWidget error(ReadableBooleanSignal signal) {
        checkMutation();
        errorSignal = Objects.requireNonNull(signal, "signal");
        staticError = false;
        invalidateVisuals();
        return this;
    }

    /// Sets the empty-cell placeholder character ({@code '\0'} for none).
    public PinInputWidget placeholder(char value) {
        checkMutation();
        placeholder = value;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets logical cell dimensions.
    public PinInputWidget cellSize(float width, float height) {
        checkMutation();
        if (width <= 0f || height <= 0f) {
            throw new IllegalArgumentException("cellSize must be positive: " + width + "x" + height);
        }
        cellWidth = width;
        cellHeight = height;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets logical gap between adjacent cells.
    public PinInputWidget gap(float value) {
        checkMutation();
        if (!Float.isFinite(value) || value < 0f) {
            throw new IllegalArgumentException("gap must be finite and >= 0: " + value);
        }
        gap = value;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets optional grouping stride inserting visual hyphen separators (for example {@code 3} for {@code 123 - 456}).
    public PinInputWidget groupSize(int size) {
        checkMutation();
        groupSize = Math.max(0, size);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Marks the PIN input read-only.
    public PinInputWidget readOnly(boolean value) {
        checkMutation();
        readOnly = value;
        invalidateVisuals();
        return this;
    }

    /// Replaces the current value programmatically (filtering invalid characters).
    public void setValue(String raw) {
        checkMutation();
        String filtered = filterText(raw);
        String next = filtered.substring(0, Math.min(filtered.length(), length));
        commitValue(next, Math.min(next.length(), length - 1));
    }

    /// Invalidates paint and semantic state.
    private void invalidateVisuals() {
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
    }

    /// Clamps and filters a value to accepted characters within {@link #length}.
    private String clampValue(@Nullable String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String filtered = filterText(raw);
        return filtered.length() > length ? filtered.substring(0, length) : filtered;
    }

    /// Filters a string to characters accepted by the active filter/mode.
    private String filterText(String raw) {
        var sb = new StringBuilder(Math.min(raw.length(), length));
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (isAllowedChar(ch)) sb.append(ch);
        }
        return sb.toString();
    }

    /// Tests whether {@code codePoint} is accepted under the active filter configuration.
    private boolean isAllowedChar(int codePoint) {
        if (charFilter != null) return charFilter.test(codePoint);
        if (codePoint >= '0' && codePoint <= '9') return true;
        return alphanumeric && ((codePoint >= 'A' && codePoint <= 'Z') || (codePoint >= 'a' && codePoint <= 'z'));
    }

    /// Commits a new value, advances {@link #activeCell}, and triggers {@code onChange}/{@code onComplete}.
    private void commitValue(String next, int nextActiveCell) {
        String clamped = next.length() > length ? next.substring(0, length) : next;
        int clampedActive = Math.clamp(nextActiveCell, 0, length - 1);
        boolean changed = !clamped.equals(cachedValue);
        activeCell = clampedActive;
        if (changed) {
            cachedValue = clamped;
            editRevision++;
            if (localValue != null) localValue.set(clamped);
            if (onChange != null) onChange.accept(clamped);
            if (clamped.length() == length) {
                if (!clamped.equals(lastCompletedValue)) {
                    lastCompletedValue = clamped;
                    if (onComplete != null) onComplete.accept(clamped);
                }
            } else {
                lastCompletedValue = "";
            }
        }
        invalidateVisuals();
    }

    /// Inserts valid characters starting at {@link #activeCell} (or index 0 when pasting a full code).
    void insertText(String raw, boolean isPaste) {
        if (!acceptsEdits()) return;
        String valid = filterText(raw);
        if (valid.isEmpty()) return;
        String cur = value();
        int startIdx = isPaste && valid.length() >= length ? 0 : Math.min(activeCell, cur.length());
        var chars = new StringBuilder(cur);
        for (int i = 0; i < valid.length() && startIdx + i < length; i++) {
            int pos = startIdx + i;
            if (pos < chars.length()) {
                chars.setCharAt(pos, valid.charAt(i));
            } else {
                chars.append(valid.charAt(i));
            }
        }
        int nextCell = Math.min(startIdx + valid.length(), length - 1);
        commitValue(chars.toString(), nextCell);
    }

    /// Deletes the character at {@link #activeCell}, or retreats one cell and deletes it if empty.
    void deleteBackward() {
        if (!acceptsEdits()) return;
        String cur = value();
        if (cur.isEmpty()) {
            activeCell = 0;
            invalidateVisuals();
            return;
        }
        int target = activeCell < cur.length() ? activeCell : cur.length() - 1;
        if (activeCell < cur.length()) {
            var next = new StringBuilder(cur).deleteCharAt(target).toString();
            commitValue(next, target);
        } else {
            int prev = Math.max(0, activeCell - 1);
            if (prev < cur.length()) {
                var next = new StringBuilder(cur).deleteCharAt(prev).toString();
                commitValue(next, prev);
            }
        }
    }

    /// Computes physical cell rectangles in logical order (mirrored horizontally in RTL).
    public Rect cellRect(Rect box, int index) {
        boolean rtl = isRtlHorizontal();
        float totalW = totalPreferredWidth();
        float x = box.x() + Math.max(0f, (box.width() - totalW) * 0.5f);
        float y = box.y() + Math.max(0f, (box.height() - cellHeight) * 0.5f);
        int logical = Math.clamp(index, 0, length - 1);
        int stepCount = rtl ? (length - 1 - logical) : logical;
        float offset = 0f;
        for (int i = 0; i < stepCount; i++) {
            offset += cellWidth + gap;
            if (groupSize > 0 && (i + 1) % groupSize == 0 && i + 1 < length) {
                offset += GROUP_SEPARATOR_WIDTH;
            }
        }
        return new Rect(x + offset, y, cellWidth, cellHeight);
    }

    /// Computes total preferred width including gaps and optional group separators.
    float totalPreferredWidth() {
        int groups = groupSize > 0 ? Math.max(0, (length - 1) / groupSize) : 0;
        return length * cellWidth + Math.max(0, length - 1) * gap + groups * GROUP_SEPARATOR_WIDTH;
    }

    /// Shared cell painting helper usable by Default/Spectrum 2, Material 3, and Fluent 2 skins.
    public static void paintCells(PinInputWidget c, Canvas canvas, Rect box,
                                  Color fill, Color border, Color activeBorder, Color errorBorder,
                                  Color textColor, Color placeholderColor, float radius,
                                  boolean bottomAccentBar) {
        if (box.isEmpty()) return;
        String val = c.value();
        boolean disabled = c.isEffectivelyDisabled();
        boolean focused = !disabled && (c.hasPseudoState(PseudoState.FOCUSED) || c.hasPseudoState(PseudoState.FOCUS_VISIBLE));
        boolean err = c.isError();
        float totalW = c.totalPreferredWidth();
        float startX = box.x() + Math.max(0f, (box.width() - totalW) * 0.5f);
        float cy = box.centerY();

        for (int i = 0; i < c.length; i++) {
            Rect cell = c.cellRect(box, i);
            boolean active = focused && i == c.activeCell;
            var rr = RoundedRect.of(cell, CornerRadii.all(radius));
            canvas.fillRoundedRect(rr, Brush.solid(fill));
            Color edge = err ? errorBorder : (active ? activeBorder : border);
            float strokeW = (active || err) ? 2f : 1f;
            canvas.strokeRoundedRect(RoundedRect.of(cell.inset(strokeW * 0.5f, strokeW * 0.5f),
                    CornerRadii.all(Math.max(0f, radius - strokeW * 0.5f))), strokeW, Brush.solid(edge));
            if (bottomAccentBar && active && !err) {
                float barH = 2f;
                canvas.fillRect(new Rect(cell.x() + 4f, cell.maxY() - barH,
                        Math.max(0f, cell.width() - 8f), barH), Brush.solid(activeBorder));
            }
            if (i < val.length()) {
                String glyph = c.masked ? "•" : String.valueOf(val.charAt(i));
                var shaped = c.shapeText(glyph, 600, c.environment().get(Environment.WRITING_MODE), 18f);
                SkinDrawing.centered(canvas, cell, shaped, textColor);
            } else if (c.placeholder != '\0') {
                var shaped = c.shapeText(String.valueOf(c.placeholder), 400,
                        c.environment().get(Environment.WRITING_MODE), 16f);
                SkinDrawing.centered(canvas, cell, shaped, placeholderColor);
            }
            if (c.groupSize > 0 && (i + 1) % c.groupSize == 0 && i + 1 < c.length) {
                float sepX = c.isRtlHorizontal()
                        ? cell.x() - c.gap * 0.5f - GROUP_SEPARATOR_WIDTH * 0.5f
                        : cell.maxX() + c.gap * 0.5f + GROUP_SEPARATOR_WIDTH * 0.5f;
                canvas.fillRect(new Rect(sepX - 4f, cy - 1f, 8f, 2f), Brush.solid(border));
            }
        }
        // Keep unused variable warning away if callers only inspect startX via cellRect.
        if (startX < Float.NEGATIVE_INFINITY) throw new AssertionError();
    }

    @Override
    protected void onMount() {
        super.onMount();
        watchPaint(() -> {
            String next = clampValue(valueSignal.get());
            if (!next.equals(cachedValue)) {
                cachedValue = next;
                activeCell = Math.min(next.length(), length - 1);
            }
            if (errorSignal != null) errorSignal.get();
        });
    }

    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.TEXT_FIELD;
    }

    @Override
    public int semanticFlags(@Nullable PartId part) {
        int mask = super.semanticFlags(part);
        if (masked) mask |= SemanticFlag.PASSWORD.mask();
        if (readOnly) mask |= SemanticFlag.READ_ONLY.mask();
        return mask;
    }

    @Override
    public @Nullable String semanticName() {
        @Nullable String explicit = super.semanticName();
        return explicit != null ? explicit : "Verification code";
    }

    @Override
    public boolean hasDynamicHitGeometry() {
        return false;
    }

    // --- TextInputClient ---

    @Override
    public boolean acceptsEdits() {
        return !readOnly && !isEffectivelyDisabled();
    }

    @Override
    public boolean isPassword() {
        return masked;
    }

    @Override
    public boolean hasPreedit() {
        return false;
    }

    @Override
    public void focusLost() {
        markDirty(DirtyDomain.PAINT);
    }

    @Override
    public long sessionId() {
        return sessionId;
    }

    @Override
    public long editRevision() {
        return editRevision;
    }

    @Override
    public void applyIMEEvent(IMEEvent event) {
        if (event.kind() == IMEEventKind.COMMIT && event.text() != null) {
            insertText(event.text(), event.text().length() > 1);
        }
    }

    @Override
    public EditApplyResult applyTextEdit(TextEditTransaction transaction) {
        if (!acceptsEdits() || transaction.sessionId() != sessionId) {
            return EditApplyResult.REJECTED_INVALID_SESSION;
        }
        if (transaction.baseEditRevision() != editRevision) {
            return EditApplyResult.REJECTED_STALE;
        }
        String cur = value();
        int from = Math.clamp(transaction.replaceStartUTF16(), 0, cur.length());
        int to = Math.clamp(transaction.replaceEndUTF16(), from, cur.length());
        String inserted = filterText(transaction.commitText());
        String replaced = cur.substring(0, from) + inserted + cur.substring(to);
        commitValue(replaced, Math.min(from + inserted.length(), length - 1));
        return EditApplyResult.APPLIED;
    }

    @Override
    public IMEAnchor imeAnchor() {
        @Nullable var geom = layoutGeometry();
        if (geom == null) return new IMEAnchor(Rect.EMPTY, Rect.EMPTY, IMETextOrientation.HORIZONTAL);
        Rect cell = cellRect(geom.logicalBounds(), activeCell);
        return new IMEAnchor(cell, cell, IMETextOrientation.HORIZONTAL);
    }

    @Override
    public IMEInputOptions imeInputOptions() {
        if (masked) return IMEInputOptions.of(IMEInputMode.PASSWORD);
        return IMEInputOptions.of(alphanumeric || charFilter != null ? IMEInputMode.TEXT : IMEInputMode.NUMERIC);
    }

    /// Pointer, keyboard, clipboard paste, and semantic value behavior for {@link PinInputWidget}.
    @NotNullByDefault
    private static final class Behavior implements ControlBehavior<PinInputWidget> {
        @Override
        public void pointer(PinInputWidget c, RoutedEventContext<PointerEvent> cx) {
            if (c.isEffectivelyDisabled()) return;
            var e = cx.event();
            if (e.action() != PointerAction.DOWN || e.button() > 1) return;
            c.focusManager().requestFocus(new FocusTarget(c), FocusOrigin.POINTER);
            @Nullable var part = cx.targetPartId();
            if (part != null) {
                for (int i = 0; i < c.length; i++) {
                    if (c.cellParts[i].equals(part)) {
                        c.activeCell = Math.min(i, c.value().length());
                        c.markDirty(DirtyDomain.PAINT);
                        break;
                    }
                }
            }
            cx.preventDefault();
        }

        @Override
        public void key(PinInputWidget c, RoutedEventContext<KeyEvent> cx) {
            handleKey(c, cx);
        }

        static void handleKey(PinInputWidget c, RoutedEventContext<KeyEvent> cx) {
            var e = cx.event();
            if (e.action() != KeyAction.DOWN && e.action() != KeyAction.REPEAT) return;
            int mods = e.modifiersMask();
            boolean primary = (mods & (KeyEvent.CTRL | KeyEvent.META)) != 0;
            boolean rtl = c.isRtlHorizontal();
            PhysicalKey key = e.physicalKey();

            if (primary && key == PhysicalKey.V) {
                if (c.acceptsEdits()) {
                    try {
                        var clipboard = c.environment().get(Environment.CLIPBOARD);
                        if (clipboard.hasFormat(DataTransfer.TEXT_PLAIN)) {
                            var guard = c.mountGuard();
                            clipboard.readAsync().thenAccept(data -> {
                                @Nullable String text = data.getText();
                                if (text == null || text.isEmpty()) return;
                                c.runtime().scheduleAfterCommit(() -> {
                                    if (guard.isAlive()) c.insertText(text, true);
                                });
                            });
                        }
                    } catch (IllegalStateException ignored) {
                        // No host clipboard bound in this environment.
                    }
                }
                cx.preventDefault();
                return;
            }
            if (key == PhysicalKey.BACKSPACE) {
                c.deleteBackward();
                cx.preventDefault();
                return;
            }
            if (key == PhysicalKey.DELETE) {
                if (c.acceptsEdits()) {
                    String cur = c.value();
                    if (c.activeCell < cur.length()) {
                        c.commitValue(new StringBuilder(cur).deleteCharAt(c.activeCell).toString(), c.activeCell);
                    }
                }
                cx.preventDefault();
                return;
            }
            if (key == PhysicalKey.LEFT) {
                c.activeCell = Math.clamp(c.activeCell + (rtl ? 1 : -1), 0, c.length - 1);
                c.markDirty(DirtyDomain.PAINT);
                cx.preventDefault();
                return;
            }
            if (key == PhysicalKey.RIGHT) {
                c.activeCell = Math.clamp(c.activeCell + (rtl ? -1 : 1), 0, Math.min(c.value().length(), c.length - 1));
                c.markDirty(DirtyDomain.PAINT);
                cx.preventDefault();
                return;
            }
            if (key == PhysicalKey.HOME) {
                c.activeCell = 0;
                c.markDirty(DirtyDomain.PAINT);
                cx.preventDefault();
                return;
            }
            if (key == PhysicalKey.END) {
                c.activeCell = Math.min(c.value().length(), c.length - 1);
                c.markDirty(DirtyDomain.PAINT);
                cx.preventDefault();
                return;
            }
            if (!primary && (mods & KeyEvent.ALT) == 0 && e.text() != null && !e.text().isEmpty()) {
                c.insertText(e.text(), false);
                cx.preventDefault();
            }
        }

        @Override
        public boolean perform(PinInputWidget c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action == SemanticAction.SET_VALUE && value instanceof String s && c.acceptsEdits()) {
                c.setValue(s);
                return true;
            }
            return false;
        }
    }

    /// Default / Spectrum 2 rounded-box cell skin.
    @NotNullByDefault
    private static final class DefaultSkin implements ControlSkin<PinInputWidget> {
        @Override
        public LayoutMetrics measure(PinInputWidget c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(c.totalPreferredWidth(), c.cellHeight));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public @Unmodifiable List<SubPart> subParts(PinInputWidget c, Rect box) {
            var parts = new SubPart[c.length];
            for (int i = 0; i < c.length; i++) {
                parts[i] = new SubPart(c.cellParts[i], c.cellRect(box, i), false, false,
                        SemanticRole.TEXT_FIELD, "Digit " + (i + 1), null, null, null);
            }
            return List.of(parts);
        }

        @Override
        public void paint(PinInputWidget c, Canvas canvas, Rect box, float scale) {
            var theme = Theme.from(c.environment());
            var p = theme.palette();
            boolean disabled = c.isEffectivelyDisabled();
            paintCells(c, canvas, box,
                    disabled ? p.surfaceSubtle() : p.surface(),
                    disabled ? p.borderSubtle() : p.border(),
                    p.focusRing(),
                    p.negative(),
                    disabled ? p.textDisabled() : p.textPrimary(),
                    p.textDisabled(),
                    theme.metrics().radiusSm(),
                    false);
        }
    }
}
