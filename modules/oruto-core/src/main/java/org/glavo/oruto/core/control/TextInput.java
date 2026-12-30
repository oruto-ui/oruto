package org.glavo.oruto.core.control;

import org.glavo.oruto.core.animation.TransactionPolicy;
import org.glavo.oruto.core.focus.FocusOrigin;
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
    public static final InputMap<TextInput> DEFAULT_INPUT_MAP = buildDefaultInputMap();
    /// Shared immutable macOS keybinding preset for {@link TextInput}.
    public static final InputMap<TextInput> MACOS_INPUT_MAP = buildMacOSInputMap();
    /// Shared immutable Emacs-style keybinding preset for {@link TextInput}.
    public static final InputMap<TextInput> EMACS_INPUT_MAP = buildEmacsInputMap();

    /// Helper binding both {@link KeyAction#DOWN} and {@link KeyAction#REPEAT}.
    private static void bindPressOrRepeat(InputMap.Builder<TextInput> b, PhysicalKey key, ModifierSpec mods,
                                          Consumer<TextInput> action) {
        b.bind(new KeyPattern(key, KeyAction.DOWN, mods), action);
        b.bind(new KeyPattern(key, KeyAction.REPEAT, mods), action);
    }

    private static InputMap<TextInput> buildDefaultInputMap() {
        var b = InputMap.<TextInput>builder();
        var none = ModifierSpec.NONE;
        var shift = ModifierSpec.exact(KeyEvent.SHIFT, false);
        var primary = ModifierSpec.PRIMARY;
        var primaryShift = ModifierSpec.PRIMARY_SHIFT;

        b.bind(KeyPattern.down(PhysicalKey.ENTER, none.withShift(ModifierMatch.ANY)), c -> {
            c.applyValidatorFixup();
            c.submit.run();
        });
        b.bind(KeyPattern.primary(PhysicalKey.A), c -> c.select(0, c.document.length()));
        bindPressOrRepeat(b, PhysicalKey.HOME, primary, c -> c.selectDirectional(0, 0));
        bindPressOrRepeat(b, PhysicalKey.HOME, primaryShift, c -> c.selectDirectional(c.selectionAnchor, 0));
        bindPressOrRepeat(b, PhysicalKey.END, primary, c -> c.selectDirectional(c.document.length(), c.document.length()));
        bindPressOrRepeat(b, PhysicalKey.END, primaryShift, c -> c.selectDirectional(c.selectionAnchor, c.document.length()));
        bindPressOrRepeat(b, PhysicalKey.LEFT, primary, TextInput::moveWordLeft);
        bindPressOrRepeat(b, PhysicalKey.LEFT, primaryShift, TextInput::selectWordLeft);
        bindPressOrRepeat(b, PhysicalKey.RIGHT, primary, TextInput::moveWordRight);
        bindPressOrRepeat(b, PhysicalKey.RIGHT, primaryShift, TextInput::selectWordRight);
        bindPressOrRepeat(b, PhysicalKey.BACKSPACE, primary, TextInput::deleteWordLeft);
        bindPressOrRepeat(b, PhysicalKey.DELETE, primary, TextInput::deleteWordRight);

        bindPressOrRepeat(b, PhysicalKey.HOME, none, c -> c.select(0, 0));
        bindPressOrRepeat(b, PhysicalKey.HOME, shift, c -> c.selectDirectional(c.selectionAnchor, 0));
        bindPressOrRepeat(b, PhysicalKey.END, none, c -> c.select(c.document.length(), c.document.length()));
        bindPressOrRepeat(b, PhysicalKey.END, shift, c -> c.selectDirectional(c.selectionAnchor, c.document.length()));
        bindPressOrRepeat(b, PhysicalKey.LEFT, none, TextInput::moveCharLeft);
        bindPressOrRepeat(b, PhysicalKey.LEFT, shift, TextInput::selectCharLeft);
        bindPressOrRepeat(b, PhysicalKey.RIGHT, none, TextInput::moveCharRight);
        bindPressOrRepeat(b, PhysicalKey.RIGHT, shift, TextInput::selectCharRight);
        bindPressOrRepeat(b, PhysicalKey.BACKSPACE, none, TextInput::deleteCharLeft);
        bindPressOrRepeat(b, PhysicalKey.DELETE, none, TextInput::deleteCharRight);
        return b.build();
    }

    private static InputMap<TextInput> buildMacOSInputMap() {
        var b = InputMap.<TextInput>builder();
        var alt = ModifierSpec.exact(KeyEvent.ALT, false);
        var altShift = ModifierSpec.exact(KeyEvent.ALT | KeyEvent.SHIFT, false);
        var meta = ModifierSpec.exact(KeyEvent.META, false);
        var metaShift = ModifierSpec.exact(KeyEvent.META | KeyEvent.SHIFT, false);
        var ctrl = ModifierSpec.exact(KeyEvent.CTRL, false);

        bindPressOrRepeat(b, PhysicalKey.LEFT, alt, TextInput::moveWordLeft);
        bindPressOrRepeat(b, PhysicalKey.LEFT, altShift, TextInput::selectWordLeft);
        bindPressOrRepeat(b, PhysicalKey.RIGHT, alt, TextInput::moveWordRight);
        bindPressOrRepeat(b, PhysicalKey.RIGHT, altShift, TextInput::selectWordRight);
        bindPressOrRepeat(b, PhysicalKey.BACKSPACE, alt, TextInput::deleteWordLeft);
        bindPressOrRepeat(b, PhysicalKey.DELETE, alt, TextInput::deleteWordRight);
        bindPressOrRepeat(b, PhysicalKey.LEFT, meta, c -> c.select(0, 0));
        bindPressOrRepeat(b, PhysicalKey.LEFT, metaShift, c -> c.selectDirectional(c.selectionAnchor, 0));
        bindPressOrRepeat(b, PhysicalKey.RIGHT, meta, c -> c.select(c.document.length(), c.document.length()));
        bindPressOrRepeat(b, PhysicalKey.RIGHT, metaShift, c -> c.selectDirectional(c.selectionAnchor, c.document.length()));
        b.bind(KeyPattern.down(PhysicalKey.A, meta), c -> c.select(0, c.document.length()));
        bindPressOrRepeat(b, PhysicalKey.A, ctrl, c -> c.select(0, 0));
        bindPressOrRepeat(b, PhysicalKey.E, ctrl, c -> c.select(c.document.length(), c.document.length()));
        bindPressOrRepeat(b, PhysicalKey.B, ctrl, TextInput::moveCharLeft);
        bindPressOrRepeat(b, PhysicalKey.F, ctrl, TextInput::moveCharRight);
        bindPressOrRepeat(b, PhysicalKey.K, ctrl, TextInput::killToEnd);
        return b.build();
    }

    private static InputMap<TextInput> buildEmacsInputMap() {
        var b = InputMap.<TextInput>builder();
        var ctrl = ModifierSpec.exact(KeyEvent.CTRL, false);
        bindPressOrRepeat(b, PhysicalKey.A, ctrl, c -> c.select(0, 0));
        bindPressOrRepeat(b, PhysicalKey.E, ctrl, c -> c.select(c.document.length(), c.document.length()));
        bindPressOrRepeat(b, PhysicalKey.B, ctrl, TextInput::moveCharLeft);
        bindPressOrRepeat(b, PhysicalKey.F, ctrl, TextInput::moveCharRight);
        bindPressOrRepeat(b, PhysicalKey.K, ctrl, TextInput::killToEnd);
        bindPressOrRepeat(b, PhysicalKey.D, ctrl, TextInput::deleteCharRight);
        bindPressOrRepeat(b, PhysicalKey.H, ctrl, TextInput::deleteCharLeft);
        bindPressOrRepeat(b, PhysicalKey.P, ctrl, c -> {});
        bindPressOrRepeat(b, PhysicalKey.N, ctrl, c -> {});
        return b.build();
    }

    private void moveCharLeft() {
        int p = start < end ? start : GraphemeBreaker.previousBoundary(document, start);
        select(p, p);
    }

    private void selectCharLeft() {
        int focus = selectionAnchor == start ? end : start;
        selectDirectional(selectionAnchor, GraphemeBreaker.previousBoundary(document, focus));
    }

    private void moveCharRight() {
        int p = start < end ? end : GraphemeBreaker.nextBoundary(document, end);
        select(p, p);
    }

    private void selectCharRight() {
        int focus = selectionAnchor == start ? end : start;
        selectDirectional(selectionAnchor, GraphemeBreaker.nextBoundary(document, focus));
    }

    private void moveWordLeft() {
        int focus = selectionAnchor == start ? end : start;
        int next = wordLeft(focus);
        select(next, next);
    }

    private void selectWordLeft() {
        int focus = selectionAnchor == start ? end : start;
        selectDirectional(selectionAnchor, wordLeft(focus));
    }

    private void moveWordRight() {
        int focus = selectionAnchor == start ? end : start;
        int next = wordRight(focus);
        select(next, next);
    }

    private void selectWordRight() {
        int focus = selectionAnchor == start ? end : start;
        selectDirectional(selectionAnchor, wordRight(focus));
    }

    private void deleteCharLeft() {
        if (start < end || start > 0) replace(start < end ? start : GraphemeBreaker.previousBoundary(document, start), end, "");
    }

    private void deleteCharRight() {
        if (start < end || end < document.length()) replace(start, start < end ? end : GraphemeBreaker.nextBoundary(document, end), "");
    }

    private void deleteWordLeft() {
        if (start < end) replace(start, end, "");
        else if (start > 0) replace(wordLeft(start), start, "");
    }

    private void deleteWordRight() {
        if (start < end) replace(start, end, "");
        else if (end < document.length()) replace(end, wordRight(end), "");
    }

    private void killToEnd() {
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

    private boolean editable() {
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
    private static final ControlBehavior<TextInput> BEHAVIOR = new Behavior();
    /// Shared stateless default skin.
    private static final ControlSkin<TextInput> SKIN = new Skin();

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
                    : new Rect(box.x() + Skin.INSET, box.y(), 1, box.height());
            return new IMEAnchor(caret, caret, orientation);
        }
        float x = mode.isVertical() ? box.centerX() - layout.extent().width() / 2 : box.x() + Skin.INSET - inlineScroll;
        float y = mode.isVertical() ? box.y() + Skin.INSET - inlineScroll : box.centerY() - layout.extent().height() / 2;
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
    private void selectDirectional(int anchorOffset, int focusOffset) {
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
    private static String stripControls(String value) {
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
    private void selectWordAt(int caret) {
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
    private void ensureCaretVisible(float boxExtent) {
        @Nullable TextLayoutResult current = layout;
        if (current == null || boxExtent <= 2 * Skin.INSET) {
            inlineScroll = 0;
            return;
        }
        float visible = boxExtent - 2 * Skin.INSET;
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

    /// Publishes one coherent value, committed selection and preedit.
    private void commit(String requested, int first, int last, int insertion, String overlay) {
        boolean changed = !document.equals(requested);
        String nextText = requested;
        int nextFirst = first;
        int nextLast = last;
        int nextInsertion = insertion;
        if (validator != null && changed && overlay.isEmpty()) {
            if (validator instanceof InputMask mask && nextText.length() > document.length()) {
                String formatted = mask.format(nextText);
                int delta = formatted.length() - nextText.length();
                nextText = formatted;
                nextFirst = Math.min(nextText.length(), Math.max(0, nextFirst + delta));
                nextLast = Math.min(nextText.length(), Math.max(nextFirst, nextLast + delta));
                nextInsertion = Math.min(nextText.length(), Math.max(0, nextInsertion + delta));
            }
            var state = validator.validate(nextText);
            if (state == ValidationState.INVALID) {
                // Reject invalid committed edit while preserving prior text and caret.
                return;
            }
            validationState.set(state);
        }
        String previous = document;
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
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.SEMANTICS);
        if (changed && local != null) {
            local.set(document);
            change.accept(document);
        }
    }

    /// Replaces a logical selection with committed text and collapses the caret.
    private void replace(int first, int last, String value) {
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

    /// Single-line text inputs expose no moving hit-test subparts.
    @Override
    public boolean hasDynamicHitGeometry() {
        return false;
    }

    /// Keyboard, pointer and accessibility operations.
    @NotNullByDefault
    private static final class Behavior implements ControlBehavior<TextInput> {
        /// Projects a window pointer sample onto a committed grapheme offset.
        private static int hitOffset(TextInput c, RoutedEventContext<PointerEvent> cx) {
            var box = c.hitEntry().worldBounds();
            var layout = Objects.requireNonNull(c.layout);
            boolean vertical = layout.writingMode().isVertical();
            float x = cx.logicalX(), y = cx.logicalY();
            int hit = layout.hitTest(vertical ? x - box.centerX() + layout.extent().width() / 2
                            : x - box.x() - Skin.INSET + c.inlineScroll,
                    vertical ? y - box.y() - Skin.INSET + c.inlineScroll
                            : y - box.centerY() + layout.extent().height() / 2).utf16Offset();
            return c.unmask(hit);
        }

        /// Maps local hit coordinates through the exact painted paragraph with drag and multi-click selection.
        @Override
        public void pointer(TextInput c, RoutedEventContext<PointerEvent> cx) {
            var event = cx.event();
            var action = event.action();
            if (event.button() == 2 && action == PointerAction.DOWN) {
                if (!c.editable()) return;
                @Nullable var primary = c.environment().get(Environment.PRIMARY_SELECTION);
                if (primary == null) return;
                c.runtime().focusManager().requestFocus(new FocusTarget(c, null), false);
                int caret = c.layout == null || c.hasPreedit() ? c.start : hitOffset(c, cx);
                c.select(caret, caret);
                var guard = c.mountGuard();
                var executor = c.environment().get(Environment.UI_EXECUTOR);
                primary.readPrimaryAsync().thenAccept(text -> {
                    if (text == null || text.isEmpty()) return;
                    executor.execute(() -> {
                        if (!guard.isAlive() || !c.editable()) return;
                        c.replace(c.start, c.end, text);
                    });
                });
                cx.preventDefault();
                return;
            }
            if (event.button() > 1 && (action == PointerAction.DOWN || action == PointerAction.UP)) return;
            var dispatcher = c.runtime().inputDispatcher();
            if (action == PointerAction.DOWN) {
                c.runtime().focusManager().requestFocus(new FocusTarget(c, null), false);
                if (c.layout == null || c.hasPreedit()) return;
                int caret = hitOffset(c, cx);
                c.clickCount = (c.clicks.record(c.mountId(), event) - 1) % 3 + 1;
                if (c.clickCount == 3) {
                    c.select(0, c.document.length());
                } else if (c.clickCount == 2 && !c.password) {
                    c.selectWordAt(caret);
                } else if ((event.modifiersMask() & KeyEvent.SHIFT) != 0) {
                    c.selectDirectional(c.selectionAnchor, caret);
                } else {
                    c.select(caret, caret);
                }
                c.dragPointer = event.pointerId();
                dispatcher.setPointerCapture(c.dragPointer, c, null);
                c.ensureCaretVisible(c.inlineExtent(c.hitEntry().worldBounds()));
            } else if (c.dragPointer == event.pointerId()) {
                if (action == PointerAction.MOVE || action == PointerAction.UP) {
                    if (c.layout != null && !c.hasPreedit() && c.clickCount == 1) {
                        c.selectDirectional(c.selectionAnchor, hitOffset(c, cx));
                        c.ensureCaretVisible(c.inlineExtent(c.hitEntry().worldBounds()));
                    }
                }
                if (action == PointerAction.UP || action == PointerAction.CANCEL) {
                    dispatcher.releasePointerCapture(c.dragPointer);
                    c.dragPointer = -1;
                }
            }
        }

        /// Exposes the shared immutable standard CUA bindings for {@link TextInput}.
        @Override
        public InputMap<TextInput> defaultInputMap() {
            return DEFAULT_INPUT_MAP;
        }

        /// Exposes platform or editor presets for {@link TextInput}.
        @Override
        public @Nullable InputMap<TextInput> presetInputMap(KeymapPreset preset) {
            return switch (preset) {
                case STANDARD -> null;
                case MACOS -> MACOS_INPUT_MAP;
                case EMACS_TEXT -> EMACS_INPUT_MAP;
            };
        }

        /// Handles composition keys before the enclosing submit command.
        @Override
        public void key(TextInput c, RoutedEventContext<KeyEvent> cx) {
            var event = cx.event();
            if (event.action() == KeyAction.UP) return;
            var key = event.physicalKey();
            if (c.environment().get(Environment.WRITING_MODE).isVertical()) {
                key = switch (key) {
                    case DOWN -> PhysicalKey.RIGHT;
                    case UP -> PhysicalKey.LEFT;
                    case LEFT, RIGHT -> PhysicalKey.UP;
                    default -> key;
                };
            }
            if (c.hasPreedit()) {
                if (key == PhysicalKey.SPACE || key == PhysicalKey.ENTER || key == PhysicalKey.ESCAPE) {
                    cx.preventDefault();
                    cx.stopPropagation();
                    if (key == PhysicalKey.ESCAPE) c.commit(c.document, c.start, c.end, c.anchor, "");
                    else c.replace(c.anchor, c.overlayEnd, c.preedit);
                }
                return;
            }
            int mods = event.modifiersMask();
            boolean shift = (mods & KeyEvent.SHIFT) != 0;
            boolean alt = (mods & KeyEvent.ALT) != 0;
            boolean primary = (mods & (KeyEvent.CTRL | KeyEvent.META)) != 0;
            if (alt && !primary) return;
            if (primary && !alt) {
                int a = c.start, b = c.end;
                switch (key) {
                    case A -> c.select(0, c.document.length());
                    case HOME, END -> {
                        int target = key == PhysicalKey.HOME ? 0 : c.document.length();
                        c.selectDirectional(shift ? c.selectionAnchor : target, target);
                    }
                    case LEFT -> {
                        int focus = c.selectionAnchor == a ? b : a;
                        int next = c.wordLeft(focus);
                        if (shift) c.selectDirectional(c.selectionAnchor, next);
                        else c.select(next, next);
                    }
                    case RIGHT -> {
                        int focus = c.selectionAnchor == a ? b : a;
                        int next = c.wordRight(focus);
                        if (shift) c.selectDirectional(c.selectionAnchor, next);
                        else c.select(next, next);
                    }
                    case BACKSPACE -> {
                        if (a < b) c.replace(a, b, "");
                        else if (a > 0) c.replace(c.wordLeft(a), a, "");
                    }
                    case DELETE -> {
                        if (a < b) c.replace(a, b, "");
                        else if (b < c.document.length()) c.replace(b, c.wordRight(b), "");
                    }
                    default -> { return; }
                }
                cx.preventDefault();
                return;
            }
            if (primary && alt) return;
            int a = c.start, b = c.end;
            int focus = c.selectionAnchor == a ? b : a;
            switch (key) {
                case ENTER -> {
                    if (event.action() == KeyAction.DOWN) {
                        c.applyValidatorFixup();
                        c.submit.run();
                    }
                }
                case HOME -> {
                    if (shift) c.selectDirectional(c.selectionAnchor, 0);
                    else c.select(0, 0);
                }
                case END -> {
                    if (shift) c.selectDirectional(c.selectionAnchor, c.document.length());
                    else c.select(c.document.length(), c.document.length());
                }
                case LEFT -> {
                    if (shift) c.selectDirectional(c.selectionAnchor, GraphemeBreaker.previousBoundary(c.document, focus));
                    else {
                        int p = a < b ? a : GraphemeBreaker.previousBoundary(c.document, a);
                        c.select(p, p);
                    }
                }
                case RIGHT -> {
                    if (shift) c.selectDirectional(c.selectionAnchor, GraphemeBreaker.nextBoundary(c.document, focus));
                    else {
                        int p = a < b ? b : GraphemeBreaker.nextBoundary(c.document, b);
                        c.select(p, p);
                    }
                }
                case BACKSPACE -> {
                    if (a < b || a > 0) c.replace(a < b ? a : GraphemeBreaker.previousBoundary(c.document, a), b, "");
                }
                case DELETE -> {
                    if (a < b || b < c.document.length()) {
                        c.replace(a, a < b ? b : GraphemeBreaker.nextBoundary(c.document, b), "");
                    }
                }
                case TAB, ESCAPE -> { return; }
                default -> {
                    @Nullable String text = event.text();
                    if (text == null && key == PhysicalKey.SPACE) text = " ";
                    if (text == null || text.isEmpty()) return;
                    text = stripControls(text);
                    if (text.isEmpty()) return;
                    c.replace(a, b, text);
                }
            }
            cx.preventDefault();
        }

        /// Replaces the entire committed document via the ordinary validation path.
        @Override
        public boolean perform(TextInput c, @Nullable PartId part, SemanticAction action, @Nullable Object arg) {
            if (!c.editable() || action != SemanticAction.SET_TEXT || !(arg instanceof String value) || part != null) return false;
            c.replace(0, c.document.length(), value);
            return true;
        }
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
        float top = vertical ? Skin.INSET - inlineScroll : (box.height() - current.extent().height()) / 2;
        float textX = vertical ? (box.width() - current.extent().width()) / 2 : Skin.INSET - inlineScroll;
        var ink = Brush.solid(textColor);
        var inner = vertical ? new Rect(box.x() + 2, box.y() + Skin.INSET,
                Math.max(0, box.width() - 4), Math.max(0, box.height() - 2 * Skin.INSET))
                : new Rect(box.x() + Skin.INSET, box.y() + 2,
                Math.max(0, box.width() - 2 * Skin.INSET), Math.max(0, box.height() - 4));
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
                clip.drawGlyphRuns(hint.glyphRuns(), vertical ? (box.width() - extent.width()) / 2 : Skin.INSET,
                        vertical ? Skin.INSET : (box.height() - extent.height()) / 2,
                        Brush.solid(placeholderColor));
            } else {
                clip.drawGlyphRuns(current.glyphRuns(), textX, top, ink);
            }
            if (hasPreedit() && !password) {
                var preBrush = Brush.solid(Color.of(textColor.space(), textColor.c0(), textColor.c1(),
                        textColor.c2(), textColor.alpha() * 0.7f));
                for (var r : clampedSelectionRects(current, anchor, anchor + preedit.length())) {
                    clip.fillRect(underline(current, r, textX, top, 1), preBrush);
                }
                if (clauseStart < clauseEnd) {
                    var clauseBrush = Brush.solid(preeditAccent);
                    for (var r : clampedSelectionRects(current, anchor + clauseStart, anchor + clauseEnd)) {
                        clip.fillRect(underline(current, r, textX, top, 2), clauseBrush);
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

    /// Minimal field with clipped text, inline scroll, selection highlight, IME styling and focus border.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<TextInput> {
        /// Horizontal padding shared by hit testing and drawing.
        private static final float INSET = 8;

        /// Natural dimensions so shrinkable flex layouts preserve the text field.
        @Override
        public float intrinsic(TextInput c, IntrinsicKind kind, float crossExtent) {
            boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
            return inline != c.environment().get(Environment.WRITING_MODE).isVertical() ? (c.chromeless ? 48 : 180) : (c.chromeless ? 20 : 32);
        }

        /// Shapes only display text, never raw password content.
        @Override
        public LayoutMetrics measure(TextInput c, LayoutContext cx, BoxConstraints limits) {
            var mode = c.environment().get(Environment.WRITING_MODE);
            float effectiveSize = c.presented(StyleKey.FONT_SIZE) * c.environment().get(Environment.TEXT_SCALE);
            c.layout = c.shape(c.displayText(), c.revision, mode, effectiveSize);
            c.hint = c.document.isEmpty() && !c.hasPreedit() && !c.placeholder.isEmpty()
                    ? c.shape(c.placeholder, 0, mode, effectiveSize) : null;
            if (c.environment().get(Environment.WRITING_MODE).isVertical()) {
                float line = c.layout == null ? effectiveSize : c.layout.extent().width();
                var size = limits.constrain(new Size(c.chromeless ? line + 4 : Math.max(32, line + 12), 180));
                c.ensureCaretVisible(size.height());
                return LayoutMetrics.of(size.width(), size.height());
            }
            float line = c.layout == null ? effectiveSize : c.layout.extent().height();
            var size = limits.constrain(new Size(180, c.chromeless ? line + 4 : Math.max(32, line + 12)));
            c.ensureCaretVisible(size.width());
            float base = c.layout == null ? Float.NaN : c.layout.firstBaseline() + (size.height() - line) / 2;
            return new LayoutMetrics(size.width(), size.height(), base, Float.NaN);
        }

        /// Draws the same projection used for caret placement.
        @Override
        public void paint(TextInput c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var radii = c.presented(StyleKey.CORNER_RADII);
            float radius = radii.isZero() ? 5f : radii.topLeft();
            var shape = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), radius);
            int mask = c.pseudoStateMask();
            boolean disabled = (mask & PseudoState.DISABLED.mask()) != 0;
            boolean focus = (mask & PseudoState.FOCUSED.mask()) != 0;
            boolean hovered = (mask & PseudoState.HOVERED.mask()) != 0;
            boolean hc = c.environment().get(Environment.HIGH_CONTRAST);
            boolean dark = c.environment().get(Environment.SYSTEM_APPEARANCE).colorScheme() == ColorScheme.DARK;
            var background = c.presented(StyleKey.BACKGROUND);
            var defaultBg = hc ? Color.BLACK : dark ? Color.srgb(0.14f, 0.15f, 0.18f) : Color.WHITE;
            if (!c.chromeless) canvas.fillRoundedRect(shape, background.equals(StyleKey.BACKGROUND.defaultValue())
                    ? Brush.solid(defaultBg) : background);
            var configuredBorder = c.presented(StyleKey.BORDER_COLOR);
            var fg = c.presented(StyleKey.FOREGROUND);
            var accent = hc ? (configuredBorder.alpha() > 0f ? configuredBorder : fg)
                    : Color.srgb(0.14f, 0.44f, 0.90f);
            var textColor = disabled ? Color.of(fg.space(), fg.c0(), fg.c1(), fg.c2(), fg.alpha() * 0.45f) : fg;
            var placeholderColor = Color.of(fg.space(), fg.c0(), fg.c1(), fg.c2(), fg.alpha() * 0.45f);
            var selColor = hc ? Color.of(accent.space(), accent.c0(), accent.c1(), accent.c2(), 0.35f)
                    : Color.srgb(0.18f, 0.45f, 0.92f, 0.28f);
            c.paintTextContent(canvas, box, scale, textColor, placeholderColor, selColor, textColor, accent);
            if (c.chromeless) return;
            float strokeWidth = focus && !disabled ? 2f : 1f;
            Color borderColor = focus && !disabled ? accent
                    : disabled ? Color.srgb(0.55f, 0.55f, 0.55f, 0.45f)
                    : configuredBorder.alpha() > 0 ? configuredBorder
                    : hovered ? Color.srgb(0.32f, 0.36f, 0.44f) : Color.srgb(0.5f, 0.5f, 0.5f);
            var inset = box.inset(strokeWidth / 2, strokeWidth / 2);
            var borderShape = RoundedRect.of(inset, org.glavo.oruto.base.geometry.CornerRadii.all(
                    Math.max(0f, radius - strokeWidth / 2)));
            canvas.strokeRoundedRect(borderShape, strokeWidth, Brush.solid(borderColor));
        }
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
    private float inlineExtent(Rect box) {
        return environment().get(Environment.WRITING_MODE).isVertical() ? box.height() : box.width();
    }

    /// Places composition feedback on the line-under edge.
    private static Rect underline(TextLayoutResult layout, Rect r, float x, float y, float thickness) {
        return switch (layout.writingMode()) {
            case VERTICAL_LR -> new Rect(x + r.maxX() - thickness, y + r.y(), thickness, r.height());
            case VERTICAL_RL -> new Rect(x + r.x(), y + r.y(), thickness, r.height());
            case HORIZONTAL_TB -> new Rect(x + r.x(), y + r.maxY() - thickness, r.width(), thickness);
        };
    }

}
