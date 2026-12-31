package org.glavo.oruto.core.control;

import org.glavo.oruto.core.animation.TransactionPolicy;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.undo.UndoCommand;
import org.glavo.oruto.core.undo.UndoGroup;
import org.glavo.oruto.core.undo.UndoStack;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.glavo.oruto.spi.ime.IMEInputOptions;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.ClickSequenceTracker;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyPattern;
import org.glavo.oruto.core.input.ModifierMatch;
import org.glavo.oruto.core.input.ModifierSpec;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.RedactionReason;
import org.glavo.oruto.core.environment.RedactionReasons;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.ime.IMEAnchor;
import org.glavo.oruto.spi.ime.IMEEvent;
import org.glavo.oruto.spi.ime.IMEEventKind;
import org.glavo.oruto.spi.ime.IMETextOrientation;
import org.glavo.oruto.text.CaretAffinity;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextPosition;
import org.glavo.oruto.text.unicode.GraphemeBreaker;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-line editor with a committed UTF-16 selection and a separate preedit overlay.
@NotNullByDefault
public final class TextInput extends Control<TextInput, ControlBehavior<TextInput>> implements TextInputClient {
    /// Shared immutable standard CUA keybinding table for {@link TextInput}.
    public static final InputMap<TextInput> DEFAULT_INPUT_MAP = TextInputKeymaps.buildDefault();
    /// Shared immutable macOS keybinding preset for {@link TextInput}.
    public static final InputMap<TextInput> MACOS_INPUT_MAP = TextInputKeymaps.buildMacOS();
    /// Shared immutable Emacs-style keybinding preset for {@link TextInput}.
    public static final InputMap<TextInput> EMACS_INPUT_MAP = TextInputKeymaps.buildEmacs();

    void runSubmit() {
        submit.run();
    }

    int documentLength() {
        return document.length();
    }

    int selectionAnchor() {
        return selectionAnchor;
    }

    float inlineScroll() {
        return inlineScroll;
    }

    int dragPointer() {
        return dragPointer;
    }

    void setDragPointer(int pointerId) {
        dragPointer = pointerId;
    }

    int clickCount() {
        return clickCount;
    }

    int recordClick(PointerEvent event) {
        clickCount = (clicks.record(mountId(), event) - 1) % 3 + 1;
        return clickCount;
    }

    void setLayout(@Nullable TextLayoutResult result) {
        layout = result;
    }

    void setHint(@Nullable TextLayoutResult result) {
        hint = result;
    }

    void cancelPreedit() {
        commit(document, start, end, anchor, "");
    }

    void commitPreedit() {
        replace(anchor, overlayEnd, preedit);
    }

    void moveCharLeft() {
        int p = start < end ? start : GraphemeBreaker.previousBoundary(document, start);
        select(p, p);
    }

    void selectCharLeft() {
        int focus = selectionAnchor == start ? end : start;
        selectDirectional(selectionAnchor, GraphemeBreaker.previousBoundary(document, focus));
    }

    void moveCharRight() {
        int p = start < end ? end : GraphemeBreaker.nextBoundary(document, end);
        select(p, p);
    }

    void selectCharRight() {
        int focus = selectionAnchor == start ? end : start;
        selectDirectional(selectionAnchor, GraphemeBreaker.nextBoundary(document, focus));
    }

    void moveWordLeft() {
        int focus = selectionAnchor == start ? end : start;
        int next = wordLeft(focus);
        select(next, next);
    }

    void selectWordLeft() {
        int focus = selectionAnchor == start ? end : start;
        selectDirectional(selectionAnchor, wordLeft(focus));
    }

    void moveWordRight() {
        int focus = selectionAnchor == start ? end : start;
        int next = wordRight(focus);
        select(next, next);
    }

    void selectWordRight() {
        int focus = selectionAnchor == start ? end : start;
        selectDirectional(selectionAnchor, wordRight(focus));
    }

    void deleteCharLeft() {
        if (start < end || start > 0) replace(start < end ? start : GraphemeBreaker.previousBoundary(document, start), end, "");
    }

    void deleteCharRight() {
        if (start < end || end < document.length()) replace(start, start < end ? end : GraphemeBreaker.nextBoundary(document, end), "");
    }

    void deleteWordLeft() {
        if (start < end) replace(start, end, "");
        else if (start > 0) replace(wordLeft(start), start, "");
    }

    void deleteWordRight() {
        if (start < end) replace(start, end, "");
        else if (end < document.length()) replace(end, wordRight(end), "");
    }

    void killToEnd() {
        if (start < document.length()) replace(start, document.length(), "");
    }

    /// Bypasses layered input-map dispatch during active IME preedit or vertical writing mode.
    @Override
    protected boolean shouldConsultInputMap(KeyEvent event) {
        return !hasPreedit() && !environment().get(Environment.WRITING_MODE).isVertical();
    }

    /// Opt-in selection on sequential or directional entry.
    private boolean selectOnEntry;
    private String placeholder = "";
    private boolean readOnly;
    private boolean chromeless;
    private @Nullable TextLayoutResult hint;
    /// Optional three-state validator guarding committed edits and blur-time fixup.
    private @Nullable TextValidator validator;
    /// Optional edit filter accepting, rejecting, or atomically rewriting committed edits (bypassed during IME preedit).
    private @Nullable TextEditFilter editFilter;
    /// Optional listener invoked when focus leaves this editor.
    private @Nullable Runnable onBlurListener;
    /// Observable validation state for the committed document.
    private final Signal<ValidationState> validationState = Signal.of(ValidationState.ACCEPTABLE);

    /// Installs or clears a three-state {@link TextValidator} for committed edits (IME preedit passes uninterrupted).
    public TextInput validator(@Nullable TextValidator validator) {
        checkMutation();
        this.validator = validator;
        validationState.set(validator == null ? ValidationState.ACCEPTABLE : validator.validate(document));
        return this;
    }

    /// Returns the installed {@link TextValidator}, if any.
    public @Nullable TextValidator validator() { return validator; }

    /// Installs or clears a {@link TextEditFilter} applied strictly to committed edits (never IME preedit).
    public TextInput editFilter(@Nullable TextEditFilter filter) {
        checkMutation();
        this.editFilter = filter;
        return this;
    }

    /// Returns the installed {@link TextEditFilter}, if any.
    public @Nullable TextEditFilter editFilter() { return editFilter; }

    /// Registers an optional focus-loss callback.
    public TextInput onBlur(@Nullable Runnable listener) {
        checkMutation();
        this.onBlurListener = listener;
        return this;
    }

    /// Convenience helper installing an {@link InputMask} as this input's validator.
    public TextInput inputMask(@Nullable InputMask mask) {
        return validator(mask);
    }

    /// Observable three-state validation outcome for the committed document.
    public ReadableSignal<ValidationState> validationStateSignal() { return validationState; }

    /// Applies {@link TextValidator#fixup(String)} when the committed document is in {@link ValidationState#INTERMEDIATE}.
    public void applyValidatorFixup() {
        if (validator == null || !editable()) return;
        var currentState = validator.validate(document);
        if (currentState != ValidationState.INTERMEDIATE) {
            validationState.set(currentState);
            return;
        }
        String fixed = validator.fixup(document);
        if (!fixed.equals(document)) {
            var nextState = validator.validate(fixed);
            if (nextState != ValidationState.INVALID) {
                commit(fixed, fixed.length(), fixed.length(), fixed.length(), "");
                validationState.set(nextState);
            }
        }
    }

    /// Toggles caret visibility for blinking without invalidating text layout or full field chrome.
    public void setCaretVisible(boolean visible) {
        checkMutation();
        if (caretVisible == visible) return;
        caretVisible = visible;
        if (!lastCaretRect.isEmpty()) {
            invalidatePaint(lastCaretRect.outset(1f, 1f));
        } else {
            schedulePartialPaint();
        }
    }

    /// Reports whether the caret is currently visible.
    public boolean isCaretVisible() {
        return caretVisible;
    }

    /// Updates visual guidance for an empty, composition-free field.
    public TextInput placeholder(String text) {
        checkMutation();
        placeholder = Objects.requireNonNull(text);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    public String placeholder() { return placeholder; }

    /// Keeps selection and navigation available while blocking edits.
    public TextInput readOnly(boolean enabled) {
        checkMutation();
        if (enabled && !readOnly) focusLost();
        readOnly = enabled;
        markDirty(DirtyDomain.SEMANTICS);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    public boolean isReadOnly() { return readOnly; }

    /// Delegates the background and border to an enclosing field.
    public TextInput chromeless(boolean enabled) {
        checkMutation();
        chromeless = enabled;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    public boolean isChromeless() { return chromeless; }

    @Override public int semanticFlags(@Nullable PartId part) {
        return super.semanticFlags(part) | (readOnly ? SemanticFlag.READ_ONLY.mask() : 0);
    }

    /// Requests a committed replacement through the normal edit listener.
    public void requestText(String next) {
        checkMutation();
        if (editable()) replace(0, document.length(), next);
    }

    boolean editable() {
        if (readOnly) return false;
        for (@Nullable Widget node = this; node != null; node = node.parent()) {
            if (node.isDisabled()) return false;
        }
        return true;
    }


    /// Leaves pointer caret placement unaffected.
    public TextInput selectAllOnKeyboardFocus(boolean enabled) {
        checkMutation();
        selectOnEntry = enabled;
        return this;
    }

    /// Default pointer feedback for this control.
    private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.TEXT).build();
    /// Shared stateless interaction handler.
    private static final ControlBehavior<TextInput> BEHAVIOR = new TextInputBehavior();
    /// Shared stateless default skin.
    private static final ControlSkin<TextInput> SKIN = new TextInputSkin();

    /// Preserves cursor feedback when the application customizes other properties.
    @Override protected StyleSheet defaultStyle() { return DEFAULT_STYLE; }

    /// Default bounded undo history size for single-line fields.
    private static final int DEFAULT_UNDO_LIMIT = 256;
    /// Active undo stack published on {@link UndoGroup#FOCUSED_STACK} outside password mode.
    private UndoStack undoStack;
    /// Guards against pushing history entries while replaying undo or redo.
    private boolean replayingUndo;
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
    /// Selection in committed text (`start <= end`).
    private int start, end;
    /// Fixed endpoint while dragging or extending selection with Shift.
    private int selectionAnchor;
    /// Inline viewport scroll offset in logical units.
    private float inlineScroll;
    /// Active drag pointer ID, or -1 when idle.
    private int dragPointer = -1;
    /// Consecutive presses within a single mount.
    private final ClickSequenceTracker clicks = new ClickSequenceTracker(Duration.ofMillis(450), 6f, 16f);
    /// Selection granularity of the current press.
    private int clickCount;
    /// Insertion offset of transient composition.
    private int anchor;
    /// Whether the blinking caret is currently drawn (does not affect document or layout).
    private boolean caretVisible = true;
    /// Last caret rectangle painted in control-local coordinates for narrow partial invalidation.
    private Rect lastCaretRect = Rect.EMPTY;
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
        super(BEHAVIOR, SKIN);
        transactionPolicy(TransactionPolicy.IGNORE_IMPLICIT);
        document = Objects.requireNonNull(initial);
        start = end = selectionAnchor = initial.length();
        local = external == null ? Signal.of(initial) : null;
        source = external == null ? Objects.requireNonNull(local) : external;
        change = Objects.requireNonNull(listener);
        undoStack = new UndoStack();
        undoStack.setUndoLimit(DEFAULT_UNDO_LIMIT);
        focusedValue(UndoGroup.FOCUSED_STACK, undoStack);
        onFocus(event -> {
            if (selectOnEntry && (event.origin() == FocusOrigin.KEYBOARD || event.origin() == FocusOrigin.GAMEPAD))
                select(0, document.length());
        });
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

    /// Returns the active {@link UndoStack} published on {@link UndoGroup#FOCUSED_STACK} outside password mode.
    public UndoStack undoStack() {
        return undoStack;
    }

    /// Replaces the {@link UndoStack} used by this field and updates {@link UndoGroup#FOCUSED_STACK}.
    public TextInput undoStack(UndoStack stack) {
        checkMutation();
        undoStack = Objects.requireNonNull(stack, "stack");
        focusedValue(UndoGroup.FOCUSED_STACK, password ? null : undoStack);
        return this;
    }

    /// Undoes the most recent committed edit when editable and not in password mode.
    public boolean undo() {
        checkMutation();
        return editable() && !password && undoStack.undo();
    }

    /// Redoes the most recently undone edit when editable and not in password mode.
    public boolean redo() {
        checkMutation();
        return editable() && !password && undoStack.redo();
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
        return inputMode(enabled ? IMEInputMode.PASSWORD : IMEInputMode.TEXT);
    }

    /// Current keyboard configuration.
    private IMEInputOptions options = IMEInputOptions.of(IMEInputMode.TEXT);

    /// Changes input purpose and resets editing hints to that purpose's defaults.
    public TextInput inputMode(IMEInputMode mode) {
        setOptions(IMEInputOptions.of(mode));
        boolean enabled = mode == IMEInputMode.PASSWORD;
        if (password != enabled) {
            password = enabled;
            if (enabled) {
                if (hasPreedit()) {
                    preedit = "";
                    revision++;
                }
                undoStack.clear();
                focusedValue(UndoGroup.FOCUSED_STACK, null);
            } else {
                focusedValue(UndoGroup.FOCUSED_STACK, undoStack);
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
    public void applyIMEEvent(IMEEvent event) {
        if (!editable() || password || event.kind() == IMEEventKind.START_COMPOSITION) return;
        boolean cancel = event.kind() == IMEEventKind.CANCEL;
        if (cancel && !hasPreedit()) return;
        boolean commit = event.kind() == IMEEventKind.COMMIT;
        int first = event.replaceStartUTF16() < 0 ? start : event.replaceStartUTF16();
        int last = event.replaceEndUTF16() < 0 ? end : event.replaceEndUTF16();
        if (cancel) {
            first = start;
            last = end;
        }
        if (last > document.length() || !GraphemeBreaker.isBoundary(document, first)
                || !GraphemeBreaker.isBoundary(document, last)) return;
        String rawText = event.text();
        String cleanText = singleLine(rawText);
        int selStart = commit ? mapCollapsedOffset(rawText, event.selectionStartUTF16(), cleanText.length()) : 0;
        int selEnd = commit ? mapCollapsedOffset(rawText, event.selectionEndUTF16(), cleanText.length()) : 0;
        var tx = new TextEditTransaction(sessionId(), revision, session.nextSequence(), first,
                commit ? last : first, commit ? cleanText : "", commit || cancel ? "" : cleanText,
                commit ? first + selStart : first,
                commit ? first + selEnd : last);
        if (applyTextEdit(tx) == EditApplyResult.APPLIED && hasPreedit()) {
            overlayEnd = last;
            int maxPre = preedit.length();
            cursor = Math.clamp(mapCollapsedOffset(rawText, event.selectionEndUTF16(), maxPre), 0, maxPre);
            clauseStart = clauseEnd = cursor;
            for (var clause : event.clauses()) {
                if (clause.targetClause()) {
                    int cs = Math.clamp(mapCollapsedOffset(rawText, clause.startUTF16(), maxPre), 0, maxPre);
                    int ce = Math.clamp(mapCollapsedOffset(rawText, clause.endUTF16(), maxPre), cs, maxPre);
                    clauseStart = cs;
                    clauseEnd = ce;
                    break;
                }
            }
        }
    }

    /// Window coordinates of the visible insertion point and active conversion clause.
    public IMEAnchor imeAnchor() {
        var box = hitEntry().worldBounds();
        var mode = environment().get(Environment.WRITING_MODE);
        var orientation = mode.isVertical() ? IMETextOrientation.valueOf(mode.name()) : IMETextOrientation.HORIZONTAL;
        if (layout == null) {
            var caret = mode.isVertical() ? new Rect(box.x(), box.y(), box.width(), 1)
                    : new Rect(box.x() + TextInputSkin.INSET, box.y(), 1, box.height());
            return new IMEAnchor(caret, caret, orientation);
        }
        float x = mode.isVertical() ? box.centerX() - layout.extent().width() / 2 : box.x() + TextInputSkin.INSET - inlineScroll;
        float y = mode.isVertical() ? box.y() + TextInputSkin.INSET - inlineScroll : box.centerY() - layout.extent().height() / 2;
        var caret = caretRect(layout, x, y, Math.max(1f, 1 / environment().get(Environment.RENDER_SCALE)));
        Rect target = Rect.EMPTY;
        if (hasPreedit() && !password && clauseStart < clauseEnd) {
            for (var rect : clampedSelectionRects(layout, anchor + clauseStart, anchor + clauseEnd)) {
                target = target.union(new Rect(x + rect.x(), y + rect.y(), rect.width(), rect.height()));
            }
        }
        return new IMEAnchor(target.isEmpty() ? caret : target, caret, orientation);
    }

    /// Active caret endpoint in committed text (follows the moving edge during reversed selections).
    private int activeCaret() {
        return selectionAnchor == start ? end : start;
    }

    /// Shared projection for native candidate placement and local drawing.
    private Rect caretRect(TextLayoutResult result, float x, float y, float thickness) {
        int caret = hasPreedit() ? anchor + cursor : activeCaret();
        if (password) caret = clusters(composedText(), caret);
        int maxOffset = result.lines().isEmpty() ? 0 : result.lines().getLast().endUTF16();
        var metrics = result.caretFor(new TextPosition(Math.clamp(caret, 0, maxOffset), CaretAffinity.DOWNSTREAM));
        return new Rect(x + metrics.start().x(), y + metrics.start().y(),
                Math.max(thickness, metrics.end().x() - metrics.start().x()),
                Math.max(thickness, metrics.end().y() - metrics.start().y()));
    }

    /// Supplies the committed selection only for ordinary text.
    @Override public void supplySurroundingText(org.glavo.oruto.spi.ime.IMEInputCapability ime) {
        if (!password) ime.updateSurroundingText(document, 0, start, end);
    }

    /// Committed value, without preedit.
    public String text() {
        return document;
    }

    /// Reactive signal tracking committed text values in both uncontrolled and controlled modes.
    public ReadableSignal<String> textSignal() {
        return source;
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
    public int selectionStartUTF16() {
        return start;
    }

    /// Exclusive selection end.
    public int selectionEndUTF16() {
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
        selectionAnchor = first;
        publishPrimarySelection();
        markDirty(DirtyDomain.PAINT);
    }

    /// Assigns a directional selection from a fixed anchor to a moving focus offset.
    void selectDirectional(int anchorOffset, int focusOffset) {
        checkMutation();
        selectionAnchor = boundary(Math.max(0, anchorOffset));
        int next = boundary(Math.max(0, focusOffset));
        start = Math.min(selectionAnchor, next);
        end = Math.max(selectionAnchor, next);
        publishPrimarySelection();
        markDirty(DirtyDomain.PAINT);
    }

    /// Publishes non-empty non-password selections to the optional Linux primary selection.
    private void publishPrimarySelection() {
        if (password || start >= end || !isMounted()) return;
        @Nullable var primary = environment().get(Environment.PRIMARY_SELECTION);
        if (primary != null) {
            primary.writePrimary(document.substring(start, end));
        }
    }

    /// Collapses line breaks so single-line inputs never expand vertically on multi-line paste.
    private static String singleLine(String value) {
        if (value.indexOf('\n') < 0 && value.indexOf('\r') < 0) return value;
        return value.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ');
    }

    /// Maps a UTF-16 offset in raw text into the normalized single-line text after CRLF collapses.
    private static int mapCollapsedOffset(String raw, int offset, int maxLength) {
        int clamped = Math.clamp(offset, 0, raw.length());
        int mapped = clamped;
        for (int i = 0; i + 1 < clamped; i++) {
            if (raw.charAt(i) == '\r' && raw.charAt(i + 1) == '\n') {
                mapped--;
                i++;
            }
        }
        return Math.clamp(mapped, 0, maxLength);
    }

    /// Returns selection rectangles safely clamped to the active layout's UTF-16 span.
    private static List<Rect> clampedSelectionRects(TextLayoutResult layout, int lo, int hi) {
        int maxOffset = layout.lines().isEmpty() ? 0 : layout.lines().getLast().endUTF16();
        int a = Math.clamp(lo, 0, maxOffset);
        int b = Math.clamp(hi, 0, maxOffset);
        return a < b ? layout.selectionRects(a, b) : List.of();
    }

    /// Removes ISO control characters other than CR/LF line breaks normalized separately by singleLine.
    static String stripControls(String value) {
        boolean clean = true;
        for (int i = 0; i < value.length();) {
            int cp = value.codePointAt(i);
            if (cp != '\r' && cp != '\n' && Character.isISOControl(cp)) {
                clean = false;
                break;
            }
            i += Character.charCount(cp);
        }
        if (clean) return value;
        var out = new StringBuilder(value.length());
        for (int i = 0; i < value.length();) {
            int cp = value.codePointAt(i);
            if (cp == '\r' || cp == '\n' || !Character.isISOControl(cp)) out.appendCodePoint(cp);
            i += Character.charCount(cp);
        }
        return out.toString();
    }

    /// Classifies code points for contiguous double-click word selection.
    private static int wordClass(int cp) {
        if (Character.isWhitespace(cp)) return 0;
        if (Character.isLetterOrDigit(cp) || cp == '_') return 1;
        return 2;
    }

    /// Selects the contiguous same-class token at the caret without crossing whitespace boundaries.
    void selectWordAt(int caret) {
        int len = document.length();
        if (len == 0) {
            select(0, 0);
            return;
        }
        int probe = caret >= len ? GraphemeBreaker.previousBoundary(document, len) : caret;
        int cls = wordClass(document.codePointAt(probe));
        int a = probe;
        while (a > 0) {
            int prev = GraphemeBreaker.previousBoundary(document, a);
            if (wordClass(document.codePointAt(prev)) != cls) break;
            a = prev;
        }
        int b = GraphemeBreaker.nextBoundary(document, probe);
        while (b < len) {
            if (wordClass(document.codePointAt(b)) != cls) break;
            b = GraphemeBreaker.nextBoundary(document, b);
        }
        select(a, b);
    }

    /// Finds the preceding word boundary offset in committed text.
    private int wordLeft(int offset) {
        if (password) return 0;
        int p = offset;
        while (p > 0) {
            int prev = GraphemeBreaker.previousBoundary(document, p);
            if (!Character.isWhitespace(document.codePointAt(prev))) break;
            p = prev;
        }
        while (p > 0) {
            int prev = GraphemeBreaker.previousBoundary(document, p);
            int cp = document.codePointAt(prev);
            if (Character.isWhitespace(cp) || !Character.isLetterOrDigit(cp)) {
                if (p == offset) return prev;
                break;
            }
            p = prev;
        }
        return p;
    }

    /// Finds the following word boundary offset in committed text.
    private int wordRight(int offset) {
        if (password) return document.length();
        int p = offset, len = document.length();
        while (p < len) {
            int cp = document.codePointAt(p);
            if (Character.isWhitespace(cp) || !Character.isLetterOrDigit(cp)) {
                if (p == offset) p = GraphemeBreaker.nextBoundary(document, p);
                break;
            }
            p = GraphemeBreaker.nextBoundary(document, p);
        }
        while (p < len && Character.isWhitespace(document.codePointAt(p))) {
            p = GraphemeBreaker.nextBoundary(document, p);
        }
        return p;
    }

    /// Keeps the active caret within the visible inline viewport.
    void ensureCaretVisible(float boxExtent) {
        @Nullable TextLayoutResult current = layout;
        if (current == null || boxExtent <= 2 * TextInputSkin.INSET) {
            inlineScroll = 0;
            return;
        }
        float visible = boxExtent - 2 * TextInputSkin.INSET;
        boolean vertical = current.writingMode().isVertical();
        float textExtent = vertical ? current.extent().height() : current.extent().width();
        int caret = hasPreedit() ? anchor + cursor : activeCaret();
        if (password) caret = clusters(composedText(), caret);
        int maxOffset = current.lines().isEmpty() ? 0 : current.lines().getLast().endUTF16();
        var point = current.caretFor(new TextPosition(Math.clamp(caret, 0, maxOffset),
                CaretAffinity.DOWNSTREAM)).start();
        float caretInline = vertical ? point.y() : point.x();
        if (caretInline < inlineScroll) inlineScroll = caretInline;
        else if (caretInline > inlineScroll + visible - 2) inlineScroll = caretInline - visible + 2;
        inlineScroll = Math.clamp(inlineScroll, 0f, Math.max(0f, textExtent - visible + 2));
    }

    /// Snaps a projected selection to a complete cluster after normalization or replacement.
    private int boundary(int offset) {
        int p = Math.min(offset, document.length());
        return GraphemeBreaker.isBoundary(document, p) ? p : GraphemeBreaker.nextBoundary(document, p);
    }

    /// Keeps controlled values synchronized without a validation feedback loop.
    @Override
    protected void onMount() {
        super.onMount();
        watchLayoutChange(() -> {
            String value = source.get();
            if (value.equals(document)) return false;
            document = value;
            start = boundary(start);
            end = Math.max(start, boundary(end));
            selectionAnchor = boundary(selectionAnchor);
            preedit = "";
            revision++;
            return true;
        });
    }

    /// Invalidates a captured IME session upon detachment.
    @Override
    protected void onUnmount() {
        clicks.reset();
        super.onUnmount();
        session.restart();
        dragPointer = -1;
        preedit = "";
        layout = null;
        hint = null;
    }

    /// Retires the current connection and cancels any unconfirmed composition.
    public void focusLost() {
        session.restart();
        if (validator != null && validationState.peek() == ValidationState.INTERMEDIATE) {
            var phase = isMounted() ? runtime().currentPhase() : CommitPhase.IDLE;
            if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH
                    || phase == CommitPhase.POST_COMMIT_EFFECTS) {
                applyValidatorFixup();
            }
        }
        if (hasPreedit()) {
            preedit = "";
            revision++;
            if (isMounted()) {
                var phase = runtime().currentPhase();
                if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH
                        || phase == CommitPhase.POST_COMMIT_EFFECTS) {
                    markDirty(DirtyDomain.LAYOUT);
                }
            }
        }
        if (onBlurListener != null) {
            onBlurListener.run();
        }
    }

    /// Sends a complete replacement and composition transaction to the session.
    public EditApplyResult applyTextEdit(TextEditTransaction tx) {
        return session.apply(tx);
    }

    /// Requires a live, enabled field.
    @Override
    public boolean acceptsEdits() { return isMounted() && editable(); }

    /// Checks that an external validation result has not superseded the displayed revision.
    @Override
    public boolean isSynchronized() {
        return document.equals(source.peek());
    }

    /// Applies offsets in the committed document. An IME caret inside preedit maps to its anchor.
    void apply(TextEditTransaction tx) {
        checkMutation();
        int first = tx.replaceStartUTF16(), last = tx.replaceEndUTF16();
        if (last > document.length() || !GraphemeBreaker.isBoundary(document, first)
                || !GraphemeBreaker.isBoundary(document, last)) {
            throw new IllegalArgumentException("Invalid grapheme replacement");
        }
        String committed = singleLine(tx.commitText());
        String overlay = singleLine(tx.preeditText());
        int rawLen = first + committed.length() + (document.length() - last);
        if ((long) tx.newSelectionEnd() > (long) rawLen + overlay.length()) {
            throw new IllegalArgumentException("Invalid post-edit selection");
        }
        int selStart = Math.min(tx.newSelectionStart(), rawLen);
        int selEnd = Math.min(tx.newSelectionEnd(), rawLen);
        if (overlay.isEmpty() && editFilter != null) {
            var proposed = new TextEditChange(document, first, last, committed, selStart, selEnd);
            @Nullable var filtered = editFilter.filter(proposed);
            if (filtered == null) {
                return;
            }
            String nextText = singleLine(filtered.newText());
            int nStart = Math.clamp(filtered.newSelectionStart(), 0, nextText.length());
            int nEnd = Math.clamp(filtered.newSelectionEnd(), nStart, nextText.length());
            int ins = Math.clamp(filtered.replaceStartUTF16() + filtered.insertedText().length(), 0, nextText.length());
            commit(nextText, nStart, nEnd, ins, "");
            return;
        }
        var value = document.substring(0, first) + committed + document.substring(last);
        commit(value, selStart, selEnd, first + committed.length(), overlay);
    }

    /// Coalescing undo command capturing one minimal committed replacement and both selections.
    @NotNullByDefault
    private final class TextEditCommand implements UndoCommand {
        /// Merge category (`1` = contiguous typing, `2` = contiguous backspace, `-1` = atomic).
        private final int mergeId;
        /// UTF-16 offset where the replacement starts.
        private int offset;
        /// Text removed from the prior committed document.
        private String removed;
        /// Text inserted into the next committed document.
        private String inserted;
        /// Selection prior to the edit.
        private final int prevStart, prevEnd;
        /// Selection after the edit (updated on coalesce).
        private int nextStart, nextEnd;

        TextEditCommand(int mergeId, int offset, String removed, String inserted,
                        int prevStart, int prevEnd, int nextStart, int nextEnd) {
            this.mergeId = mergeId;
            this.offset = offset;
            this.removed = removed;
            this.inserted = inserted;
            this.prevStart = prevStart;
            this.prevEnd = prevEnd;
            this.nextStart = nextStart;
            this.nextEnd = nextEnd;
        }

        @Override public String label() { return mergeId == 2 ? "Delete" : "Typing"; }
        @Override public int mergeId() { return mergeId; }

        @Override public void undo() {
            if (password) return;
            if (offset < 0 || offset + inserted.length() > document.length()
                    || !document.startsWith(inserted, offset)) {
                return;
            }
            String target = document.substring(0, offset) + removed + document.substring(offset + inserted.length());
            applyUndoState(target, prevStart, prevEnd);
        }

        @Override public void redo() {
            if (password) return;
            if (offset < 0 || offset + removed.length() > document.length()
                    || !document.startsWith(removed, offset)) {
                return;
            }
            String target = document.substring(0, offset) + inserted + document.substring(offset + removed.length());
            applyUndoState(target, nextStart, nextEnd);
        }

        @Override public boolean mergeWith(UndoCommand next) {
            if (!(next instanceof TextEditCommand other) || mergeId < 0 || mergeId != other.mergeId) {
                return false;
            }
            if (mergeId == 1 && other.offset == offset + inserted.length()) {
                inserted += other.inserted;
                nextStart = other.nextStart;
                nextEnd = other.nextEnd;
                return true;
            }
            if (mergeId == 2 && other.offset + other.removed.length() == offset) {
                removed = other.removed + removed;
                offset = other.offset;
                nextStart = other.nextStart;
                nextEnd = other.nextEnd;
                return true;
            }
            return false;
        }
    }

    /// Applies an undo or redo target snapshot without recording a new history entry.
    private void applyUndoState(String target, int selStart, int selEnd) {
        replayingUndo = true;
        try {
            commit(target, selStart, selEnd, selEnd, "");
        } finally {
            replayingUndo = false;
        }
    }

    /// Publishes one coherent value, committed selection and preedit.
    private void commit(String requested, int first, int last, int insertion, String overlay) {
        boolean changed = !document.equals(requested);
        String nextText = requested;
        int nextFirst = first;
        int nextLast = last;
        int nextInsertion = insertion;
        if (validator != null && changed && overlay.isEmpty()) {
            if (!replayingUndo && validator instanceof InputMask mask && nextText.length() > document.length()) {
                String formatted = mask.format(nextText);
                int delta = formatted.length() - nextText.length();
                nextText = formatted;
                nextFirst = Math.min(nextText.length(), Math.max(0, nextFirst + delta));
                nextLast = Math.min(nextText.length(), Math.max(nextFirst, nextLast + delta));
                nextInsertion = Math.min(nextText.length(), Math.max(0, nextInsertion + delta));
            }
            var state = validator.validate(nextText);
            if (!replayingUndo && state == ValidationState.INVALID) {
                // Reject invalid committed edit while preserving prior text and caret.
                return;
            }
            validationState.set(state);
        }
        String previous = document;
        int prevStart = start, prevEnd = end;
        if (changed && local == null) change.accept(nextText);
        document = local == null ? source.peek() : nextText;
        boolean rejected = changed && local == null && document.equals(previous);
        anchor = boundary(rejected ? start : nextInsertion);
        preedit = overlay;
        overlayEnd = anchor;
        cursor = clauseEnd = overlay.length();
        clauseStart = 0;
        if (rejected) {
            start = boundary(start);
            end = Math.max(start, boundary(end));
        } else {
            start = boundary(nextFirst);
            end = Math.max(start, boundary(nextLast));
        }
        selectionAnchor = start;
        revision++;
        if (changed && !rejected && overlay.isEmpty() && !password && !replayingUndo) {
            int prefix = 0;
            int minLen = Math.min(previous.length(), document.length());
            while (prefix < minLen && previous.charAt(prefix) == document.charAt(prefix)) prefix++;
            int prevTail = previous.length(), nextTail = document.length();
            while (prevTail > prefix && nextTail > prefix
                    && previous.charAt(prevTail - 1) == document.charAt(nextTail - 1)) {
                prevTail--;
                nextTail--;
            }
            String removed = previous.substring(prefix, prevTail);
            String inserted = document.substring(prefix, nextTail);
            int mergeId = -1;
            if (removed.isEmpty() && inserted.length() == 1 && !Character.isISOControl(inserted.charAt(0))) {
                mergeId = 1;
            } else if (inserted.isEmpty() && !removed.isEmpty() && removed.length() <= 2
                    && start == prefix && end == prefix) {
                mergeId = 2;
            }
            undoStack.pushApplied(new TextEditCommand(mergeId, prefix, removed, inserted,
                    prevStart, prevEnd, start, end));
        }
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.SEMANTICS);
        if (changed && local != null) {
            local.set(document);
            change.accept(document);
        }
    }

    /// Replaces a logical selection with committed text and collapses the caret.
    void replace(int first, int last, String value) {
        if (readOnly) return;
        String clean = singleLine(value);
        int next = first + clean.length();
        if (editFilter != null) {
            var proposed = new TextEditChange(document, first, last, clean, next, next);
            @Nullable var filtered = editFilter.filter(proposed);
            if (filtered == null) {
                return;
            }
            String nextText = singleLine(filtered.newText());
            int nStart = Math.clamp(filtered.newSelectionStart(), 0, nextText.length());
            int nEnd = Math.clamp(filtered.newSelectionEnd(), nStart, nextText.length());
            int ins = Math.clamp(filtered.replaceStartUTF16() + filtered.insertedText().length(), 0, nextText.length());
            commit(nextText, nStart, nEnd, ins, "");
            return;
        }
        commit(document.substring(0, first) + clean + document.substring(last), next, next, next, "");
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
    int unmask(int offset) {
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

    /// Single-line text inputs expose no moving hit-test subparts.
    @Override
    public boolean hasDynamicHitGeometry() {
        return false;
    }

    /// Computes natural text-content extent matching the built-in skin.
    public float intrinsicTextContent(IntrinsicKind kind, float crossExtent) {
        return SKIN.intrinsic(this, kind, crossExtent);
    }

    /// Measures text layout, placeholder hint, and inline caret scroll matching the built-in skin.
    public LayoutMetrics measureTextContent(LayoutContext cx, BoxConstraints limits) {
        return SKIN.measure(this, cx, limits);
    }

    /// Paints clipped text, placeholder, selection, IME underlines, and caret using the supplied colors.
    public void paintTextContent(Canvas canvas, Rect box, float scale, Color textColor, Color placeholderColor,
                                 Color selectionColor, Color caretColor, Color preeditAccent) {
        if (box.isEmpty()) return;
        @Nullable TextLayoutResult current = layout;
        if (current == null) return;
        int mask = pseudoStateMask();
        boolean disabled = (mask & PseudoState.DISABLED.mask()) != 0;
        boolean focus = (mask & PseudoState.FOCUSED.mask()) != 0;
        boolean vertical = current.writingMode().isVertical();
        ensureCaretVisible(inlineExtent(box));
        float top = vertical ? TextInputSkin.INSET - inlineScroll : (box.height() - current.extent().height()) / 2;
        float textX = vertical ? (box.width() - current.extent().width()) / 2 : TextInputSkin.INSET - inlineScroll;
        var ink = Brush.solid(textColor);
        var inner = vertical ? new Rect(box.x() + 2, box.y() + TextInputSkin.INSET,
                Math.max(0, box.width() - 4), Math.max(0, box.height() - 2 * TextInputSkin.INSET))
                : new Rect(box.x() + TextInputSkin.INSET, box.y() + 2,
                Math.max(0, box.width() - 2 * TextInputSkin.INSET), Math.max(0, box.height() - 4));
        canvas.withClip(inner, clip -> {
            @Nullable RedactionReason redaction = null;
            if (!isUnredacted()) {
                RedactionReasons reasons = environment().get(Environment.REDACTION_REASONS);
                if (reasons.contains(RedactionReason.PRIVACY) && isSensitive()) {
                    redaction = RedactionReason.PRIVACY;
                } else if (reasons.contains(RedactionReason.PLACEHOLDER)) {
                    redaction = RedactionReason.PLACEHOLDER;
                }
            }
            if (redaction != null) {
                float alpha = redaction == RedactionReason.PRIVACY ? 0.38f : 0.22f;
                float barH = Math.max(4f, Math.min(inner.height() * 0.65f, current.extent().height() * 0.7f));
                float barW = Math.max(0f, inner.width() * 0.8f);
                var bar = vertical
                        ? new Rect(inner.centerX() - barH / 2, inner.y() + 2, barH, Math.max(0f, inner.height() * 0.8f))
                        : new Rect(inner.x(), inner.centerY() - barH / 2, barW, barH);
                float radius = Math.min(4f, Math.min(bar.width(), bar.height()) * 0.5f);
                var maskColor = Color.of(textColor.space(), textColor.c0(), textColor.c1(), textColor.c2(),
                        textColor.alpha() * alpha);
                if (!bar.isEmpty()) clip.fillRoundedRect(RoundedRect.of(bar,
                        org.glavo.oruto.base.geometry.CornerRadii.all(radius)), Brush.solid(maskColor));
                return;
            }
            if (!hasPreedit() && start < end) {
                int visA = password ? clusters(document, start) : start;
                int visB = password ? clusters(document, end) : end;
                var selBrush = Brush.solid(selectionColor);
                for (var r : clampedSelectionRects(current, visA, visB)) {
                    clip.fillRect(new Rect(textX + r.x(), top + r.y(), r.width(), r.height()), selBrush);
                }
            }
            if (hint != null) {
                var extent = hint.extent();
                clip.drawGlyphRuns(hint.glyphRuns(), vertical ? (box.width() - extent.width()) / 2 : TextInputSkin.INSET,
                        vertical ? TextInputSkin.INSET : (box.height() - extent.height()) / 2,
                        Brush.solid(placeholderColor));
            } else {
                clip.drawGlyphRuns(current.glyphRuns(), textX, top, ink);
            }
            if (hasPreedit() && !password) {
                var preBrush = Brush.solid(Color.of(textColor.space(), textColor.c0(), textColor.c1(),
                        textColor.c2(), textColor.alpha() * 0.7f));
                for (var r : clampedSelectionRects(current, anchor, anchor + preedit.length())) {
                    clip.fillRect(TextInputSkin.underline(current, r, textX, top, 1), preBrush);
                }
                if (clauseStart < clauseEnd) {
                    var clauseBrush = Brush.solid(preeditAccent);
                    for (var r : clampedSelectionRects(current, anchor + clauseStart, anchor + clauseEnd)) {
                        clip.fillRect(TextInputSkin.underline(current, r, textX, top, 2), clauseBrush);
                    }
                }
            }
            if (focus && !disabled) {
                var caret = caretRect(current, textX, top, Math.max(1.5f, 1 / scale));
                lastCaretRect = caret;
                // Always emit the same FILL_RECT opcode so diffDamage isolates only the caret rect.
                clip.fillRect(caret, Brush.solid(caretVisible ? caretColor : Color.TRANSPARENT));
            } else {
                lastCaretRect = Rect.EMPTY;
            }
        });
    }

    /// Updates the active platform connection on the next commit.
    private TextInput setOptions(IMEInputOptions next) {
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
    @Override public IMEInputOptions imeInputOptions() { return options; }

    /// Returns the visible length along the caret's movement axis.
    float inlineExtent(Rect box) {
        return environment().get(Environment.WRITING_MODE).isVertical() ? box.height() : box.width();
    }
}
