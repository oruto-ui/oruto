package cloud.oruto.core.control;

import cloud.oruto.spi.ime.ImeInputMode;
import cloud.oruto.spi.ime.ImeInputOptions;
import cloud.oruto.core.style.StyleSheet;
import cloud.oruto.core.style.StyleBuilder;
import cloud.oruto.spi.surface.CursorShape;
import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.RoundedRect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.ReadableSignal;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.focus.FocusTarget;
import cloud.oruto.core.input.KeyAction;
import cloud.oruto.core.input.KeyEvent;
import cloud.oruto.core.input.PhysicalKey;
import cloud.oruto.core.input.PointerAction;
import cloud.oruto.core.input.PointerEvent;
import cloud.oruto.core.input.RoutedEventContext;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutMetrics;
import cloud.oruto.core.semantics.SemanticAction;
import cloud.oruto.core.style.PseudoState;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.spi.ime.ImeAnchor;
import cloud.oruto.spi.ime.ImeEvent;
import cloud.oruto.spi.ime.ImeEventKind;
import cloud.oruto.spi.ime.ImeTextOrientation;
import cloud.oruto.text.CaretAffinity;
import cloud.oruto.text.TextLayoutResult;
import cloud.oruto.text.TextPosition;
import cloud.oruto.text.unicode.GraphemeBreaker;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-line editor with a committed UTF-16 selection and a separate preedit overlay.
@SuppressWarnings("exports")
@NotNullByDefault
public final class TextInput extends Control<TextInput, ControlBehavior<TextInput>> implements TextInputClient {
    /// Default pointer feedback for this control.
    private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.TEXT).build();

    /// Preserves cursor feedback when the application customizes other properties.
    @Override protected StyleSheet defaultStyle() { return DEFAULT_STYLE; }

    /// Authoritative text supplied by a host or a local signal.
    private final ReadableSignal<String> source;
    /// Owned source in uncontrolled mode.
    private final @Nullable Signal<String> local;
    /// Latest committed text, never including transient composition.
    private String document;
    /// User change request. Synchronizing an external value never calls this listener.
    private Consumer<String> change;
    /// Enter action outside composition.
    private Runnable submit = () -> {};
    /// Session token and sequence window.
    private final TextInputSession session = new TextInputSession(this, this::apply);
    /// Monotonically increasing edit identity.
    private long revision;
    /// Selection in committed text.
    private int start, end;
    /// Insertion offset of transient composition.
    private int anchor;
    /// Uncommitted text provided by the IME.
    private String preedit = "";
    /// Local composition cursor and selected clause, in UTF-16 units.
    private int cursor, clauseStart, clauseEnd;
    /// Last committed offset hidden by the candidate.
    private int overlayEnd;
    /// Whether rendering and semantic projection suppress the original text.
    private boolean password;
    /// Layout of visible text only.
    private @Nullable TextLayoutResult layout;

    /// Creates a local editor with the caret at the end.
    public TextInput(String initial) {
        this(initial, null, value -> {});
    }

    /// Initializes one editing model.
    private TextInput(String initial, @Nullable ReadableSignal<String> external, Consumer<String> listener) {
        super(new Behavior(), new Skin());
        document = Objects.requireNonNull(initial);
        start = end = initial.length();
        local = external == null ? Signal.of(initial) : null;
        source = external == null ? Objects.requireNonNull(local) : external;
        change = Objects.requireNonNull(listener);
    }

    /// Creates an uncontrolled editor.
    public static TextInput of(String initial) {
        return new TextInput(initial);
    }

    /// Creates an empty editor.
    public static TextInput create() {
        return of("");
    }

    /// Only the supplied source decides whether to accept or normalize each requested edit.
    public static TextInput controlled(ReadableSignal<String> source, Consumer<String> listener) {
        return new TextInput(source.peek(), source, listener);
    }

    /// Installs a listener for user and semantic edits.
    public TextInput onChange(Consumer<String> listener) {
        checkMutation();
        change = Objects.requireNonNull(listener);
        return this;
    }

    /// Installs the action for Enter outside composition.
    public TextInput onSubmit(Runnable action) {
        checkMutation();
        submit = Objects.requireNonNull(action);
        return this;
    }

    /// Suppresses disclosure through glyphs and accessible values.
    public TextInput passwordMode(boolean enabled) {
        return inputMode(enabled ? ImeInputMode.PASSWORD : ImeInputMode.TEXT);
    }

    /// Current keyboard configuration.
    private ImeInputOptions options = ImeInputOptions.of(ImeInputMode.TEXT);

    /// Changes input purpose and resets editing hints to that purpose's defaults.
    public TextInput inputMode(ImeInputMode mode) {
        setOptions(ImeInputOptions.of(mode));
        boolean enabled = mode == ImeInputMode.PASSWORD;
        if (password != enabled) {
            password = enabled;
            if (enabled && hasPreedit()) {
                preedit = "";
                revision++;
            }
            layout = null;
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.SEMANTICS);
        }
        return this;
    }

    /// Whether this editor contains a password.
    public boolean passwordMode() {
        return password;
    }

    /// Whether platform learning and copying must be disabled.
    public boolean isPassword() {
        return password;
    }

    /// Applies a platform event without committing a provisional selection replacement.
    public void applyImeEvent(ImeEvent event) {
        if (password || event.kind() == ImeEventKind.START_COMPOSITION) return;
        boolean cancel = event.kind() == ImeEventKind.CANCEL;
        if (cancel && !hasPreedit()) return;
        boolean commit = event.kind() == ImeEventKind.COMMIT;
        int first = event.replaceStartUtf16() < 0 ? start : event.replaceStartUtf16();
        int last = event.replaceEndUtf16() < 0 ? end : event.replaceEndUtf16();
        if (cancel) {
            first = start;
            last = end;
        }
        if (last > document.length() || !GraphemeBreaker.isBoundary(document, first)
                || !GraphemeBreaker.isBoundary(document, last)) return;
        var tx = new TextEditTransaction(sessionId(), revision, session.nextSequence(), first,
                commit ? last : first, commit ? event.text() : "", commit || cancel ? "" : event.text(),
                commit ? first + event.selectionStartUtf16() : first,
                commit ? first + event.selectionEndUtf16() : last);
        if (applyTextEdit(tx) == EditApplyResult.APPLIED && hasPreedit()) {
            overlayEnd = last;
            cursor = event.selectionEndUtf16();
            clauseStart = clauseEnd = cursor;
            for (var clause : event.clauses()) {
                if (clause.targetClause()) {
                    clauseStart = clause.startUtf16();
                    clauseEnd = clause.endUtf16();
                    break;
                }
            }
        }
    }

    /// Window coordinates of the visible insertion point and active conversion clause.
    public ImeAnchor imeAnchor() {
        var box = hitEntry().worldBounds();
        var mode = environment().get(Environment.WRITING_MODE);
        var orientation = mode.isVertical() ? ImeTextOrientation.valueOf(mode.name()) : ImeTextOrientation.HORIZONTAL;
        if (layout == null) {
            var caret = mode.isVertical() ? new Rect(box.x(), box.y(), box.width(), 1)
                    : new Rect(box.x() + Skin.INSET, box.y(), 1, box.height());
            return new ImeAnchor(caret, caret, orientation);
        }
        float x = box.x() + Skin.INSET;
        float y = box.centerY() - layout.extent().height() / 2;
        var caret = caretRect(layout, x, y, 1 / environment().get(Environment.RENDER_SCALE));
        Rect target = Rect.EMPTY;
        if (hasPreedit() && !password && clauseStart < clauseEnd) {
            for (var rect : layout.selectionRects(anchor + clauseStart, anchor + clauseEnd)) {
                target = target.union(new Rect(x + rect.x(), y + rect.y(), rect.width(), rect.height()));
            }
        }
        return new ImeAnchor(target.isEmpty() ? caret : target, caret, orientation);
    }

    /// Shared projection for native candidate placement and local drawing.
    private Rect caretRect(TextLayoutResult result, float x, float y, float thickness) {
        int caret = hasPreedit() ? anchor + cursor : end;
        if (password) caret = clusters(composedText(), caret);
        var metrics = result.caretFor(new TextPosition(caret, CaretAffinity.DOWNSTREAM));
        return new Rect(x + metrics.start().x(), y + metrics.start().y(),
                Math.max(thickness, metrics.end().x() - metrics.start().x()),
                Math.max(thickness, metrics.end().y() - metrics.start().y()));
    }

    /// Supplies the committed selection only for ordinary text.
    @Override public void supplySurroundingText(cloud.oruto.spi.ime.ImeInputCapability ime) {
        if (!password) ime.updateSurroundingText(document, 0, start, end);
    }

    /// Committed value, without preedit.
    public String text() {
        return document;
    }

    /// Current document revision.
    public long editRevision() {
        return revision;
    }

    /// Current input connection.
    public TextInputSession session() {
        return session;
    }

    /// Current input connection identity.
    public long sessionId() {
        return session.sessionId();
    }

    /// Inclusive selection start.
    public int selectionStartUtf16() {
        return start;
    }

    /// Exclusive selection end.
    public int selectionEndUtf16() {
        return end;
    }

    /// Whether candidate selection currently owns Enter, Space and Escape.
    public boolean hasPreedit() {
        return !preedit.isEmpty();
    }

    /// Layout used for drawing and pointer hit testing.
    public @Nullable TextLayoutResult lastLayoutResult() {
        return layout;
    }

    /// Assigns a selection only at complete grapheme boundaries.
    public void select(int first, int last) {
        checkMutation();
        if (first < 0 || first > last || last > document.length()
                || !GraphemeBreaker.isBoundary(document, first) || !GraphemeBreaker.isBoundary(document, last)) {
            throw new IllegalArgumentException("Invalid grapheme range");
        }
        start = first;
        end = last;
        markDirty(DirtyDomain.PAINT);
    }

    /// Snaps a projected selection to a complete cluster after normalization or replacement.
    private int boundary(int offset) {
        int p = Math.min(offset, document.length());
        return GraphemeBreaker.isBoundary(document, p) ? p : GraphemeBreaker.nextBoundary(document, p);
    }

    /// Keeps controlled values synchronized without a validation feedback loop.
    @Override
    protected void onMount() {
        watchLayoutChange(() -> {
            String value = source.get();
            if (value.equals(document)) return false;
            document = value;
            start = boundary(start);
            end = boundary(end);
            preedit = "";
            revision++;
            return true;
        });
    }

    /// Invalidates a captured IME session upon detachment.
    @Override
    protected void onUnmount() {
        super.onUnmount();
        session.restart();
        preedit = "";
        layout = null;
    }

    /// Retires the current connection and cancels any unconfirmed composition.
    public void focusLost() {
        checkMutation();
        session.restart();
        if (hasPreedit()) {
            preedit = "";
            revision++;
            markDirty(DirtyDomain.LAYOUT);
        }
    }

    /// Sends a complete replacement and composition transaction to the session.
    public EditApplyResult applyTextEdit(TextEditTransaction tx) {
        return session.apply(tx);
    }

    /// Requires a live, enabled field.
    @Override
    public boolean acceptsEdits() { return isMounted() && !isDisabled(); }

    /// Checks that an external validation result has not superseded the displayed revision.
    @Override
    public boolean isSynchronized() {
        return document.equals(source.peek());
    }

    /// Applies offsets in the committed document. An IME caret inside preedit maps to its anchor.
    void apply(TextEditTransaction tx) {
        checkMutation();
        int first = tx.replaceStartUtf16(), last = tx.replaceEndUtf16();
        if (last > document.length() || !GraphemeBreaker.isBoundary(document, first)
                || !GraphemeBreaker.isBoundary(document, last)) {
            throw new IllegalArgumentException("Invalid grapheme replacement");
        }
        var value = document.substring(0, first) + tx.commitText() + document.substring(last);
        if ((long) tx.newSelectionEnd() > (long) value.length() + tx.preeditText().length()) {
            throw new IllegalArgumentException("Invalid post-edit selection");
        }
        commit(value, tx.newSelectionStart(), tx.newSelectionEnd(), first + tx.commitText().length(), tx.preeditText());
    }

    /// Publishes one coherent value, committed selection and preedit.
    private void commit(String requested, int first, int last, int insertion, String overlay) {
        boolean changed = !document.equals(requested);
        if (changed && local == null) change.accept(requested);
        document = local == null ? source.peek() : requested;
        anchor = boundary(insertion);
        preedit = overlay;
        overlayEnd = anchor;
        cursor = clauseEnd = overlay.length();
        clauseStart = 0;
        start = boundary(first);
        end = boundary(last);
        revision++;
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.SEMANTICS);
        if (changed && local != null) {
            local.set(document);
            change.accept(document);
        }
    }

    /// Replaces a logical selection with committed text and collapses the caret.
    private void replace(int first, int last, String value) {
        int next = first + value.length();
        commit(document.substring(0, first) + value + document.substring(last), next, next, next, "");
    }

    /// Applies the overlay before grapheme segmentation so combining candidates share their base.
    private String composedText() {
        return hasPreedit() ? document.substring(0, anchor) + preedit + document.substring(overlayEnd) : document;
    }

    /// Projection of the transient text or its password mask.
    public String displayText() {
        String value = composedText();
        return password ? "\u2022".repeat(clusters(value, value.length())) : value;
    }

    /// Counts whole graphemes in the given prefix.
    private static int clusters(String value, int limit) {
        int count = 0;
        for (int i = 0; i < limit; i = GraphemeBreaker.nextBoundary(value, i)) count++;
        return count;
    }

    /// Maps an offset in the displayed mask to its source.
    private int unmask(int offset) {
        if (!password) return boundary(offset);
        int p = 0;
        for (int i = 0; i < offset && p < document.length(); i++) p = GraphemeBreaker.nextBoundary(document, p);
        return p;
    }

    /// The input exports its changing text baseline.
    @Override
    public boolean exportsDynamicBaseline() {
        return true;
    }

    /// Keyboard, pointer and accessibility operations.
    @NotNullByDefault
    private static final class Behavior implements ControlBehavior<TextInput> {
        /// Maps local hit coordinates through the exact painted paragraph.
        @Override
        public void pointer(TextInput c, RoutedEventContext<PointerEvent> cx) {
            var event = cx.event();
            if (event.action() != PointerAction.DOWN) return;
            c.runtime().focusManager().requestFocus(new FocusTarget(c, null), false);
            if (c.layout == null || c.hasPreedit()) return;
            var box = c.hitEntry().worldBounds();
            int hit = c.layout.hitTest(event.x() - box.x() - Skin.INSET,
                    event.y() - box.centerY() + c.layout.extent().height() / 2).utf16Offset();
            int caret = c.unmask(hit);
            c.select(caret, caret);
        }

        /// Handles composition keys before the enclosing submit command.
        @Override
        public void key(TextInput c, RoutedEventContext<KeyEvent> cx) {
            var event = cx.event();
            if (event.action() == KeyAction.UP) return;
            var key = event.physicalKey();
            if (c.hasPreedit()) {
                if (key == PhysicalKey.SPACE || key == PhysicalKey.ENTER || key == PhysicalKey.ESCAPE) {
                    cx.preventDefault();
                    cx.stopPropagation();
                    if (key == PhysicalKey.ESCAPE) c.commit(c.document, c.start, c.end, c.anchor, "");
                    else c.replace(c.anchor, c.overlayEnd, c.preedit);
                }
                return;
            }
            int a = c.start, b = c.end;
            switch (key) {
                case ENTER -> {
                    if (event.action() == KeyAction.DOWN) c.submit.run();
                }
                case HOME -> c.select(0, 0);
                case END -> c.select(c.document.length(), c.document.length());
                case LEFT -> {
                    int p = a < b ? a : GraphemeBreaker.previousBoundary(c.document, a);
                    c.select(p, p);
                }
                case RIGHT -> {
                    int p = a < b ? b : GraphemeBreaker.nextBoundary(c.document, b);
                    c.select(p, p);
                }
                case BACKSPACE -> {
                    if (a < b || a > 0) c.replace(a < b ? a : GraphemeBreaker.previousBoundary(c.document, a), b, "");
                }
                case DELETE -> {
                    if (a < b || b < c.document.length()) {
                        c.replace(a, a < b ? b : GraphemeBreaker.nextBoundary(c.document, b), "");
                    }
                }
                default -> {
                    if ((event.modifiersMask() & (KeyEvent.CTRL | KeyEvent.ALT | KeyEvent.META)) != 0) return;
                    @Nullable String text = event.text();
                    if (text == null && key == PhysicalKey.SPACE) text = " ";
                    if (text == null || text.isEmpty()) return;
                    c.replace(a, b, text);
                }
            }
            cx.preventDefault();
        }

        /// Replaces the entire committed document via the ordinary validation path.
        @Override
        public boolean perform(TextInput c, @Nullable PartId part, SemanticAction action, @Nullable Object arg) {
            if (action != SemanticAction.SET_TEXT || !(arg instanceof String value) || part != null) return false;
            c.replace(0, c.document.length(), value);
            return true;
        }
    }

    /// Minimal field with clipped text, focus indication and a caret.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<TextInput> {
        /// Left padding shared by hit testing and drawing.
        private static final float INSET = 8;

        /// Shapes only display text, never raw password content.
        @Override
        public LayoutMetrics measure(TextInput c, LayoutContext cx, BoxConstraints limits) {
            c.layout = c.shape(c.displayText(), c.revision, c.environment().get(Environment.WRITING_MODE));
            float line = c.layout == null ? c.presented(StyleKey.FONT_SIZE) : c.layout.extent().height();
            var size = limits.constrain(new Size(180, Math.max(32, line + 12)));
            float base = c.layout == null ? Float.NaN : c.layout.firstBaseline() + (size.height() - line) / 2;
            return new LayoutMetrics(size.width(), size.height(), base, Float.NaN);
        }

        /// Draws the same projection used for caret placement.
        @Override
        public void paint(TextInput c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var shape = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 5);
            boolean focus = (c.pseudoStateMask() & PseudoState.FOCUSED.mask()) != 0;
            var background = c.presented(StyleKey.BACKGROUND);
            canvas.fillRoundedRect(shape, background == StyleKey.BACKGROUND.defaultValue()
                    ? Brush.solid(Color.WHITE) : background);
            canvas.strokeRoundedRect(shape, focus ? 2 : 1, Brush.solid(focus ? Color.srgb(0.1f, 0.4f, 0.9f)
                    : Color.srgb(0.5f, 0.5f, 0.5f)));
            @Nullable TextLayoutResult layout = c.layout;
            if (layout == null) return;
            float top = (box.height() - layout.extent().height()) / 2;
            var ink = Brush.solid(c.presented(StyleKey.FOREGROUND));
            canvas.withClip(shape, clip -> {
                clip.drawGlyphRuns(layout.glyphRuns(), INSET, top, ink);
                if (!focus) return;
                clip.fillRect(c.caretRect(layout, INSET, top, 1 / scale), ink);
            });
        }
    }

    /// Updates the active platform connection on the next commit.
    private TextInput setOptions(ImeInputOptions next) {
        checkMutation();
        if (!options.equals(next)) {
            options = next;
            markDirty(DirtyDomain.SEMANTICS);
        }
        return this;
    }

    /// Requests spelling correction for ordinary input.
    public TextInput autocorrect(boolean enabled) { return setOptions(options.withAutocorrect(enabled)); }

    /// Requests automatic capitalization for ordinary input.
    public TextInput autocapitalize(boolean enabled) { return setOptions(options.withAutocapitalize(enabled)); }

    /// Current editing hints.
    @Override public ImeInputOptions imeInputOptions() { return options; }
}
