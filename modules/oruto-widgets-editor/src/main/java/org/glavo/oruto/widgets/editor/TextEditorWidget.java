package org.glavo.oruto.widgets.editor;
import org.glavo.oruto.core.animation.TransactionPolicy;
import org.glavo.oruto.text.WritingMode;

import org.glavo.oruto.spi.ime.IMEInputMode;
import org.glavo.oruto.spi.ime.IMEInputOptions;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.ControlSkinProvider;
import org.glavo.oruto.core.control.EditApplyResult;
import org.glavo.oruto.core.control.InputMap;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.TextEditTransaction;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.control.TextInputSession;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.scroll.AxisScrollPosition;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.scroll.ScrollPosition;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.undo.UndoCommand;
import org.glavo.oruto.core.undo.UndoGroup;
import org.glavo.oruto.core.undo.UndoStack;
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
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.ime.IMEAnchor;
import org.glavo.oruto.spi.ime.IMEEvent;
import org.glavo.oruto.spi.ime.IMEEventKind;
import org.glavo.oruto.spi.ime.IMETextOrientation;
import org.glavo.oruto.text.CaretAffinity;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextPosition;
import org.glavo.oruto.text.unicode.GraphemeBreaker;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.MultilineEditorControl;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Single-caret editor with virtualized horizontal lines or wrapped vertical columns.
@NotNullByDefault
public final class TextEditorWidget extends Control<TextEditorWidget, ControlBehavior<TextEditorWidget>>
        implements TextInputClient, MultilineEditorControl, ScrollableViewport {
    /// Shares design-system skins registered against {@link MultilineEditorControl}.
    @Override public Class<?> skinRegistrationType() { return MultilineEditorControl.class; }
    /// Shared immutable standard CUA keybinding table for {@link TextEditorWidget}.
    public static final InputMap<TextEditorWidget> DEFAULT_INPUT_MAP = TextEditorKeymaps.buildDefault();
    /// Shared immutable macOS keybinding preset for {@link TextEditorWidget}.
    public static final InputMap<TextEditorWidget> MACOS_INPUT_MAP = TextEditorKeymaps.buildMacOS();
    /// Shared immutable Emacs-style keybinding preset for {@link TextEditorWidget}.
    public static final InputMap<TextEditorWidget> EMACS_INPUT_MAP = TextEditorKeymaps.buildEmacs();
    /// Default bounded history size matching {@link PieceTableDocument}.
    private static final int DEFAULT_UNDO_LIMIT = 1024;
    /// Active undo stack published on {@link UndoGroup#FOCUSED_STACK}.
    private UndoStack undoStack;
    /// Multiline keyboard configuration.
    private static final IMEInputOptions OPTIONS = IMEInputOptions.of(IMEInputMode.TEXT).withMultiline(true);

    /// Requests composition across lines.
    @Override public IMEInputOptions imeInputOptions() { return OPTIONS; }

    /// Default pointer feedback for this control.
    private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.TEXT).build();

    /// Preserves cursor feedback when the application customizes other properties.
    @Override protected StyleSheet defaultStyle() { return DEFAULT_STYLE; }

    /// Editable source shared with external tools.
    private final PieceTableDocument document;
    /// Current connection and retry window.
    private final TextInputSession session = new TextInputSession(this, this::apply);
    /// Selection in committed UTF-16 offsets, preserving the moving end.
    private int anchor, caret;
    /// Preferred inline coordinate when moving between lines or columns.
    private float preferredInline = Float.NaN;
    /// Native composition cursor and active clause.
    private int cursor, clauseStart, clauseEnd;
    /// Active selection pointer.
    private int drag = -1;
    /// Left margin between gutter divider and text body.
    static final float TEXT_INSET = 8;
    /// Visible geometry in logical units.
    private float lineHeight = 20, gutter = 6, height, width;
    /// Unsnapped content origin.
    private double scrollY;
    /// Horizontal offset for long lines or overflowing columns.
    private float scrollX;
    /// Maximum horizontal scroll offset computed from laid-out visible lines.
    private float maxScrollX;
    /// Scroll position adapter for horizontal right-stick and controller scrolling.
    private final AxisScrollPosition horizontalScroll = new AxisScrollPosition(
            ScrollAxis.HORIZONTAL, () -> this.scrollX, () -> 0d, () -> this.maxScrollX,
            () -> Math.max(0f, width - gutter - TEXT_INSET * 2f),
            () -> Math.max(0f, width - gutter - TEXT_INSET * 2f) + maxScrollX,
            v -> {
                scrollX = (float) Math.clamp(v, 0d, maxScrollX);
                reveal = false;
                markDirty(DirtyDomain.LAYOUT);
            }).bindOwner(this);
    /// Scroll position adapter for vertical right-stick and controller scrolling.
    private final AxisScrollPosition verticalScroll = new AxisScrollPosition(
            ScrollAxis.VERTICAL, () -> this.scrollY, () -> 0d, this::maxScrollY,
            () -> Math.max(0f, height),
            this::verticalContentExtent,
            this::scrollTo).bindOwner(this);

    /// Total document height in logical pixels for scroll position reporting.
    private double verticalContentExtent() {
        return document.snapshot().lineCount() * (double) lineHeight;
    }
    /// Wrapped visual columns, shared by hit testing, editing and painting.
    private @Nullable TextLayoutResult columns;
    /// Visual side of a soft wrap at the insertion offset.
    private CaretAffinity affinity = CaretAffinity.DOWNSTREAM;
    /// Enables line numbers.
    private boolean numbers;
    /// Omits the built-in rounded background and focus border for seamless embedded composers.
    private boolean chromeless;
    /// Suppresses changes without disabling selection.
    private boolean readOnly;
    /// Scroll to the current insertion point on the next measure.
    private boolean reveal;
    /// Current viewport rows.
    private final Map<Integer, Row> rows = new HashMap<>();
    /// Synchronous or asynchronous decoration source.
    private @Nullable LineHighlighter highlighter;
    /// Optional worker for highlighter calls.
    private @Nullable Executor worker;
    /// Invalidates outstanding background work.
    private long generation;
    /// Completed decorations for the current viewport.
    private final Map<Integer, @Unmodifiable List<HighlightSpan>> colors = new HashMap<>();
    /// One pending worker per visible line.
    private final Map<Integer, Object> pending = new HashMap<>();
    /// Last theme observed by the layout effect.
    private @Nullable Theme lastTheme;
    /// Whether the active document preedit originated from this editor.
    private boolean ownsPreedit;
    /// Document revision represented by {@link #rows}.
    private long rowsRevision = -1;
    /// Line-number visibility represented by {@link #rows}.
    private boolean rowsNumbers;
    /// Font size represented by {@link #rows}.
    private float rowsFontSize = Float.NaN;
    /// Environment snapshot represented by {@link #rows}.
    private @Nullable Environment rowsEnv;

    /// Empty-state prompt excluded from editing and accessibility values.
    private String placeholder = "";
    /// Shaped only during empty layout.
    private @Nullable TextLayoutResult prompt;
    /// UTF-16 insertion limit, or zero for unrestricted editing.
    private int maxLength;
    /// Whether plain Enter submits the document.
    private boolean submitOnEnter;
    /// Submission callback.
    private Runnable submit = () -> {};

    /// Sets the empty-state prompt.
    public TextEditorWidget placeholder(String text) {
        checkMutation();
        placeholder = java.util.Objects.requireNonNull(text);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }
    /// Empty-state prompt.
    public String placeholder() { return placeholder; }
    /// Rejects user insertions exceeding the given UTF-16 length. Zero removes the limit.
    public TextEditorWidget maxLength(int limit) {
        checkMutation();
        if (limit < 0) throw new IllegalArgumentException("Negative text limit");
        maxLength = limit;
        return this;
    }
    /// Current insertion limit.
    public int maxLength() { return maxLength; }
    /// Reserves unmodified Enter for submission.
    public TextEditorWidget submitOnEnter(boolean enabled) { checkMutation(); submitOnEnter = enabled; return this; }
    /// Sets the submission callback.
    public TextEditorWidget onSubmit(Runnable action) { checkMutation(); submit = action; return this; }

    /// Allows deletion even if an external replacement exceeded the limit.
    private boolean exceedsLimit(int first, int last, String text) {
        return maxLength > 0 && !text.isEmpty()
                && document.snapshot().length() - (last - first) + (long) text.length() > maxLength;
    }

    /// Binds an editable document. The initial insertion point is at the start.
    public TextEditorWidget(PieceTableDocument document) {
        super(new TextEditorBehavior(), new TextEditorSkin());
        transactionPolicy(TransactionPolicy.IGNORE_IMPLICIT);
        this.document = Objects.requireNonNull(document);
        this.undoStack = new UndoStack();
        this.undoStack.setUndoLimit(DEFAULT_UNDO_LIMIT);
        focusedValue(UndoGroup.FOCUSED_STACK, this.undoStack);
        focusedValue(org.glavo.oruto.core.focus.FocusedValues.GAMEPAD_HINTS, List.of(
                org.glavo.oruto.core.focus.GamepadHint.of(
                        org.glavo.oruto.spi.controller.UINavigationAction.CONFIRM, "Type")));
    }

    /// Returns the active {@link UndoStack} published on {@link UndoGroup#FOCUSED_STACK}.
    public UndoStack undoStack() {
        return undoStack;
    }

    /// Replaces the {@link UndoStack} published on {@link UndoGroup#FOCUSED_STACK}.
    public TextEditorWidget undoStack(UndoStack stack) {
        checkMutation();
        this.undoStack = Objects.requireNonNull(stack, "stack");
        focusedValue(UndoGroup.FOCUSED_STACK, this.undoStack);
        return this;
    }

    /// Bypasses layered input-map dispatch during active IME preedit or vertical writing mode.
    @Override
    protected boolean shouldConsultInputMap(KeyEvent event) {
        return !hasPreedit() && !environment().get(Environment.WRITING_MODE).isVertical();
    }

    /// Creates an editor over initial text.
    public static TextEditorWidget of(String text) { return new TextEditorWidget(new PieceTableDocument(text)); }

    /// Current committed source.
    public PieceTableDocument document() { return document; }

    /// Number of rows retained by the built-in skin.
    public int laidOutLineCount() { return rows.size(); }

    /// Allows a dedicated monospace font chain for code.
    public TextEditorWidget monospace(FontFallbackChain chain) { return fonts(chain); }

    /// Shows a fixed-width line-number column.
    public TextEditorWidget showLineNumbers(boolean enabled) {
        checkMutation();
        numbers = enabled;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Omits the built-in background fill and border when embedded inside another container surface.
    public TextEditorWidget chromeless(boolean enabled) {
        checkMutation();
        if (chromeless != enabled) {
            chromeless = enabled;
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Whether built-in background fill and border chrome are omitted.
    @Override public boolean isChromeless() { return chromeless; }

    /// Prevents user edits and drops pending composition when enabled.
    public TextEditorWidget readOnly(boolean enabled) {
        checkMutation();
        if (readOnly != enabled) {
            readOnly = enabled;
            if (enabled) focusLost();
            markDirty(DirtyDomain.SEMANTICS);
        }
        return this;
    }

    /// Sets a synchronous line decorator.
    public TextEditorWidget highlighter(@Nullable LineHighlighter value) { return highlighter(value, null); }

    /// Dispatches background results through Environment.UI_EXECUTOR, which must queue onto the UI thread.
    public TextEditorWidget highlighter(@Nullable LineHighlighter value, @Nullable Executor executor) {
        checkMutation();
        highlighter = value;
        worker = executor;
        invalidateColors();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Invalidates the previous generation independently of document identity.
    private void invalidateColors() {
        generation++;
        pending.clear();
        colors.clear();
    }

    /// Visible line decorations. Empty while pending or offscreen.
    public @Unmodifiable List<HighlightSpan> highlights(int line) {
        return colors.getOrDefault(line, List.of());
    }

    /// Filters invalid spans and sorts valid spans by starting offset once before painting.
    private static @Unmodifiable List<HighlightSpan> normalizeSpans(List<HighlightSpan> raw) {
        if (raw.isEmpty()) return List.of();
        var filtered = new ArrayList<HighlightSpan>(raw.size());
        for (var span : raw) {
            if (span.startUTF16InLine() < span.endUTF16InLine()) filtered.add(span);
        }
        if (filtered.isEmpty()) return List.of();
        if (filtered.size() > 1) filtered.sort(Comparator.comparingInt(HighlightSpan::startUTF16InLine));
        return List.copyOf(filtered);
    }

    /// Requests a decoration at most once per visible row and generation.
    private void highlight(DocumentSnapshot snapshot, int line) {
        @Nullable var fn = highlighter;
        if (fn == null || pending.containsKey(line) || colors.containsKey(line)) return;
        if (worker == null) {
            colors.put(line, normalizeSpans(fn.highlight(snapshot, line)));
            return;
        }
        var ui = environment().get(Environment.UI_EXECUTOR);
        long ticket = generation;
        Object request = new Object();
        pending.put(line, request);
        worker.execute(() -> {
            @Nullable List<HighlightSpan> spans = null;
            try {
                spans = normalizeSpans(fn.highlight(snapshot, line));
            } finally {
                @Nullable var result = spans;
                ui.execute(() -> {
                    if (ticket != generation || snapshot.editRevision() != editRevision()
                            || !pending.remove(line, request)) return;
                    if (result != null) {
                        colors.put(line, result);
                        markDirty(DirtyDomain.PAINT);
                    }
                });
            }
        });
    }

    /// Observes document and theme changes only while mounted.
    @Override
    protected void onMount() {
        super.onMount();
        horizontalScroll.mount(runtime(), v -> scrollX = (float) Math.clamp(v, 0d, maxScrollX));
        verticalScroll.mount(runtime(), v -> scrollY = Math.clamp(v, 0d, maxScrollY()));
        lastTheme = null;
        watchLayout(() -> {
            var current = Theme.from(environment());
            if (lastTheme != null && lastTheme != current) {
                invalidateColors();
                rows.clear();
            }
            lastTheme = current;
        });
        mountScope().onDispose(document.onReset(() -> undoStack.clear()));
        mountScope().onDispose(document.onChange(() -> {
            if (!document.hasPreedit()) ownsPreedit = false;
            invalidateColors();
            rows.clear();
            cursor = clauseEnd = document.preeditText().length();
            clauseStart = 0;
            anchor = boundary(anchor);
            caret = boundary(caret);
            markDirty(DirtyDomain.LAYOUT);
        }));
        anchor = boundary(anchor);
        caret = boundary(caret);
    }

    /// Retires the editing connection and cached viewport.
    @Override
    protected void onUnmount() {
        horizontalScroll.unmount();
        verticalScroll.unmount();
        super.onUnmount();
        session.restart();
        columns = null;
        invalidateColors();
        rows.clear();
        drag = -1;
        if (ownsPreedit) {
            ownsPreedit = false;
            document.clearPreedit();
        }
    }

    /// Also accepts environments that bind only the widget theme key.
    @Override
    protected ControlSkinProvider skinProvider() {
        var provider = super.skinProvider();
        return provider == ControlSkinProvider.EMPTY && environment().containsLocal(Theme.KEY)
                ? Theme.from(environment()).skins() : provider;
    }

    /// Exposes a text field without flattening the entire document on each semantic projection.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.TEXT_FIELD; }

    /// Announces edit restrictions.
    @Override
    public int semanticFlags(@Nullable PartId part) { return readOnly ? SemanticFlag.READ_ONLY.mask() : 0; }

    /// Maximum vertical travel in logical pixels.
    private double maxScrollY() {
        return columns != null ? 0d : Math.max(0d, document.snapshot().lineCount() * (double) lineHeight - height);
    }

    @Override public ScrollPosition horizontalScrollPosition() { return horizontalScroll; }
    @Override public ScrollPosition verticalScrollPosition() { return verticalScroll; }
    @Override public double scrollTranslationX() { return scrollX; }
    @Override public double scrollTranslationY() { return scrollY; }
    @Override public boolean scrollByClamped(double dx, double dy) {
        if (!Double.isFinite(dx) || !Double.isFinite(dy)) throw new IllegalArgumentException("Nonfinite scroll");
        double nextX = dx == 0d ? scrollX : Math.clamp(scrollX + dx, 0d, maxScrollX);
        double nextY = dy == 0d ? scrollY : Math.clamp(scrollY + dy, 0d, maxScrollY());
        if (nextX == scrollX && nextY == scrollY) return false;
        scrollX = (float) nextX;
        scrollY = nextY;
        reveal = false;
        horizontalScroll.notifyMetricsChanged();
        verticalScroll.notifyMetricsChanged();
        markDirty(DirtyDomain.LAYOUT);
        return true;
    }

    /// Scroll position in logical units.
    public double scrollY() { return scrollY; }

    /// Clamps to the document extent at the current line height.
    public void scrollTo(double y) {
        checkMutation();
        if (!Double.isFinite(y)) throw new IllegalArgumentException("Non-finite offset");
        scrollY = Math.max(0, y);
        reveal = false;
        verticalScroll.notifyMetricsChanged();
        markDirty(DirtyDomain.LAYOUT);
    }

    /// Scrolls to a zero-based line.
    public void scrollToLine(int line) {
        Objects.checkIndex(line, document.snapshot().lineCount());
        scrollTo((double) line * lineHeight);
    }

    /// Editing session for platform and headless input.
    public TextInputSession session() { return session; }

    /// Current connection identity.
    @Override
    public long sessionId() { return session.sessionId(); }

    /// Latest committed revision.
    @Override
    public long editRevision() { return document.snapshot().editRevision(); }

    /// Package-private accessors used by {@link TextEditorBehavior}, {@link TextEditorSkin}, and {@link TextEditorVerticalLayout}.
    int anchorOffset() { return anchor; }
    int caretOffset() { return caret; }
    float preferredInline() { return preferredInline; }
    void setPreferredInline(float value) { preferredInline = value; }
    int preeditCursor() { return cursor; }
    CaretAffinity caretAffinity() { return affinity; }
    void setCaretAffinity(CaretAffinity value) { affinity = value; }
    int dragPointer() { return drag; }
    void setDragPointer(int pointerId) { drag = pointerId; }
    float lineHeight() { return lineHeight; }
    float gutter() { return gutter; }
    float viewportHeight() { return height; }
    float viewportWidth() { return width; }
    float maxScrollX() { return maxScrollX; }
    void setScrollX(float value) { scrollX = value; }
    void clearReveal() { reveal = false; }
    boolean showLineNumbers() { return numbers; }
    boolean isReadOnly() { return readOnly; }
    boolean submitOnEnter() { return submitOnEnter; }
    void runSubmit() { submit.run(); }
    @Nullable TextLayoutResult columns() { return columns; }
    @Nullable TextLayoutResult promptLayout() { return prompt; }
    void markEditorDirty(DirtyDomain domain) { markDirty(domain); }
    void forEachRow(java.util.function.BiConsumer<Integer, Row> consumer) { rows.forEach(consumer); }
    void moveVertical(int delta, boolean extend) { vertical(delta, extend); }
    void replaceRange(int start, int end, String value) { replace(start, end, value); }

    /// Returns true when this editor or any enclosing ancestor is disabled.
    boolean effectivelyDisabled() {
        for (@Nullable org.glavo.oruto.core.component.Widget w = this; w != null; w = w.parent()) {
            if (w.isDisabled()) return true;
        }
        return false;
    }

    /// Whether native edits are accepted.
    @Override
    public boolean acceptsEdits() { return isMounted() && !effectivelyDisabled() && !readOnly; }

    /// Whether there is an uncommitted candidate.
    @Override
    public boolean hasPreedit() { return document.hasPreedit(); }

    /// First selected UTF-16 offset.
    public int selectionStartUTF16() { return Math.min(anchor, caret); }

    /// Exclusive selected UTF-16 offset.
    public int selectionEndUTF16() { return Math.max(anchor, caret); }

    /// Snaps an offset forward to the nearest complete grapheme.
    int boundary(int offset) {
        var snapshot = document.snapshot();
        int p = Math.min(offset, snapshot.length());
        return GraphemeBreaker.isBoundary(snapshot, p) ? p : snapshot.nextGraphemeOffset(p);
    }

    /// Sets a directional selection at grapheme boundaries.
    public void select(int start, int end) {
        checkMutation();
        if (start < 0 || end < 0 || start != boundary(start) || end != boundary(end)) {
            throw new IllegalArgumentException("Invalid selection");
        }
        anchor = start;
        caret = end;
        preferredInline = Float.NaN;
        affinity = CaretAffinity.DOWNSTREAM;
        reveal = true;
        if (columns != null && columns.revision() == editRevision() && !hasPreedit()) {
            TextEditorVerticalLayout.revealColumn(this, columns);
            markDirty(DirtyDomain.PAINT);
        } else if (columns == null && !hasPreedit() && height > 0 && width > 0 && !rows.isEmpty()) {
            var p = position();
            double top = p.line() * (double) lineHeight;
            float viewW = Math.max(0f, width - gutter - TEXT_INSET * 2);
            float cx = caretX(p);
            boolean vVisible = top >= scrollY && top + lineHeight <= scrollY + height;
            boolean hVisible = cx >= scrollX && cx <= scrollX + Math.max(0f, viewW - 4f);
            if (vVisible && hVisible) {
                reveal = false;
                markDirty(DirtyDomain.PAINT);
            } else {
                markDirty(DirtyDomain.LAYOUT);
            }
        } else markDirty(DirtyDomain.LAYOUT);
    }

    /// Cancels pending native edits on loss of focus.
    @Override
    public void focusLost() {
        session.restart();
        document.clearPreedit();
    }

    /// Applies one retry-safe native edit.
    @Override
    public EditApplyResult applyTextEdit(TextEditTransaction tx) { return session.apply(tx); }

    /// Limits IME context extraction independently of document length.
    @Override public void supplySurroundingText(org.glavo.oruto.spi.ime.IMEInputCapability ime) {
        int first = selectionStartUTF16(), last = selectionEndUTF16();
        if (last - first > 4000) {
            ime.updateSurroundingText("", first, 0, 0);
            return;
        }
        var snapshot = document.snapshot();
        int base = Math.max(0, first - 4001);
        int limit = last + Math.min(4001, snapshot.length() - last);
        ime.updateSurroundingText(snapshot.substring(base, limit), base, first - base, last - base);
    }

    /// Routes native composition without adding provisional text to the history.
    @Override
    public void applyIMEEvent(IMEEvent event) {
        if (!acceptsEdits() || event.kind() == IMEEventKind.START_COMPOSITION) return;
        boolean commit = event.kind() == IMEEventKind.COMMIT;
        boolean cancel = event.kind() == IMEEventKind.CANCEL;
        int first = event.replaceStartUTF16() < 0
                ? (hasPreedit() ? document.preeditStart() : selectionStartUTF16()) : event.replaceStartUTF16();
        int last = event.replaceEndUTF16() < 0
                ? (hasPreedit() ? document.preeditEnd() : selectionEndUTF16()) : event.replaceEndUTF16();
        if (first != boundary(first) || last != boundary(last)) return;
        if (cancel || (!commit && event.text().isEmpty())) {
            document.clearPreedit();
            return;
        }
        if (applyTextEdit(new TextEditTransaction(sessionId(), editRevision(), session.nextSequence(), first,
                last, commit ? event.text() : "", commit ? "" : event.text(),
                first + event.selectionStartUTF16(), first + event.selectionEndUTF16())) == EditApplyResult.APPLIED
                && hasPreedit()) {
            int preeditLen = document.preeditText().length();
            cursor = Math.clamp(event.selectionEndUTF16(), 0, preeditLen);
            for (var clause : event.clauses()) {
                if (clause.targetClause()) {
                    clauseStart = Math.clamp(clause.startUTF16(), 0, preeditLen);
                    clauseEnd = Math.clamp(clause.endUTF16(), clauseStart, preeditLen);
                    break;
                }
            }
        }
    }

    /// Publishes one committed change, optionally followed by a new preedit.
    private void apply(TextEditTransaction tx) {
        checkMutation();
        int first = tx.replaceStartUTF16(), last = tx.replaceEndUTF16();
        boolean overlay = !tx.preeditText().isEmpty();
        int docLen = document.snapshot().length();
        long maxLen = (long) docLen - (last - first) + tx.commitText().length() + tx.preeditText().length();
        if (first < 0 || last < first || last > docLen
                || first != boundary(first) || last != boundary(last)
                || tx.newSelectionStart() < 0 || tx.newSelectionEnd() < 0
                || tx.newSelectionStart() > maxLen || tx.newSelectionEnd() > maxLen) {
            throw new IllegalArgumentException("Invalid replacement");
        }
        if (exceedsLimit(first, last, tx.commitText())) {
            document.clearPreedit();
            ownsPreedit = false;
            return;
        }
        if (!tx.commitText().isEmpty() || (!overlay && first != last)) {
            int next = first + tx.commitText().length();
            replace(first, last, tx.commitText(), overlay ? next : tx.newSelectionStart(),
                    overlay ? next : tx.newSelectionEnd());
            first = last = next;
        } else if (!overlay) {
            document.clearPreedit();
            ownsPreedit = false;
            select(boundary(tx.newSelectionStart()), boundary(tx.newSelectionEnd()));
        }
        if (overlay) {
            ownsPreedit = true;
            document.updatePreedit(first, last, tx.preeditText());
            clauseStart = 0;
            clauseEnd = tx.preeditText().length();
            cursor = Math.clamp(tx.newSelectionEnd() - first, 0, tx.preeditText().length());
            reveal = true;
        }
    }

    /// Coalescing undo command backed by persistent {@link Piece} snapshots.
    @NotNullByDefault
    private final class EditorEditCommand implements UndoCommand {
        /// Merge category (`1` = typing, `2` = backspace, `-1` = atomic).
        private final int mergeId;
        /// Snapshot prior to the edit.
        private final Piece before;
        /// Snapshot after the edit (updated on coalesce).
        private Piece after;
        /// Selection prior to the edit.
        private final int prevAnchor, prevCaret;
        /// Selection after the edit (updated on coalesce).
        private int nextAnchor, nextCaret;
        /// Replacement range bounds used to test adjacency when coalescing.
        private int first, endAfter;

        EditorEditCommand(int mergeId, PieceTableDocument.Edit edit, int first, int endAfter) {
            this.mergeId = mergeId;
            this.before = edit.before();
            this.after = edit.after();
            this.prevAnchor = edit.anchor();
            this.prevCaret = edit.caret();
            this.nextAnchor = edit.nextAnchor();
            this.nextCaret = edit.nextCaret();
            this.first = first;
            this.endAfter = endAfter;
        }

        @Override public String label() { return mergeId == 2 ? "Delete" : "Typing"; }
        @Override public int mergeId() { return mergeId; }

        @Override public void undo() {
            document.restoreSnapshot(before);
            select(boundary(prevAnchor), boundary(prevCaret));
        }

        @Override public void redo() {
            document.restoreSnapshot(after);
            select(boundary(nextAnchor), boundary(nextCaret));
        }

        @Override public boolean mergeWith(UndoCommand next) {
            if (!(next instanceof EditorEditCommand other) || mergeId < 0 || mergeId != other.mergeId) {
                return false;
            }
            if (mergeId == 1 && other.first == endAfter) {
                after = other.after;
                endAfter = other.endAfter;
                nextAnchor = other.nextAnchor;
                nextCaret = other.nextCaret;
                return true;
            }
            if (mergeId == 2 && other.endAfter == first) {
                after = other.after;
                first = other.first;
                nextAnchor = other.nextAnchor;
                nextCaret = other.nextCaret;
                return true;
            }
            return false;
        }
    }

    /// Records one replacement and both selections, pushing a coalescable command onto {@link #undoStack}.
    private void replace(int start, int end, String value, int nextStart, int nextEnd) {
        if (readOnly || exceedsLimit(start, end, value)) return;
        var edit = document.applyCommittedEditRecorded(start, end, value, anchor, caret, nextStart, nextEnd);
        int mergeId = -1;
        if (start == end && value.length() == 1 && value.charAt(0) != '\n' && !Character.isISOControl(value.charAt(0))) {
            mergeId = 1;
        } else if (value.isEmpty() && end > start && end - start <= 2 && nextStart == start && nextEnd == start) {
            mergeId = 2;
        }
        undoStack.pushApplied(new EditorEditCommand(mergeId, edit, start, start + value.length()));
        select(boundary(nextStart), boundary(nextEnd));
    }

    /// Inserts at the selection and collapses it.
    private void replace(int start, int end, String value) {
        int next = start + value.length();
        replace(start, end, value, next, next);
    }

    /// Replays history via {@link #undoStack} while respecting read-only state.
    private void history(boolean redo) {
        if (readOnly || effectivelyDisabled()) return;
        if (redo) undoStack.redo();
        else undoStack.undo();
    }

    /// Moves or extends by one grapheme cluster.
    void moveChar(boolean right, boolean extend) {
        var s = document.snapshot();
        int a = selectionStartUTF16(), b = selectionEndUTF16();
        int target = right ? (!extend && a != b ? b : s.nextGraphemeOffset(caret))
                : (!extend && a != b ? a : s.previousGraphemeOffset(caret));
        select(extend ? anchor : target, target);
    }

    /// Moves or extends by one word boundary using {@link Environment#PLATFORM_BEHAVIOR}.
    void moveWord(boolean right, boolean extend) {
        var s = document.snapshot();
        var style = environment().get(Environment.PLATFORM_BEHAVIOR).wordBoundaryStyle();
        int target = right ? TextEditorBehavior.wordRight(s, caret, style) : TextEditorBehavior.wordLeft(s, caret);
        select(extend ? anchor : target, target);
    }

    /// Moves or extends to the current line edge.
    void moveLineEdge(boolean end, boolean extend) {
        var s = document.snapshot();
        int line = position().line();
        int target = end ? s.lineEndOffset(line) : s.lineStartOffset(line);
        select(extend ? anchor : target, target);
    }

    /// Moves or extends to the start or end of the document.
    void moveDocumentEdge(boolean end, boolean extend) {
        int target = end ? document.snapshot().length() : 0;
        select(extend ? anchor : target, target);
    }

    /// Moves or extends vertically by one viewport page.
    void movePage(int direction, boolean extend) {
        int page = Math.max(1, (int) (viewportHeight() / lineHeight()));
        moveVertical(direction * page, extend);
    }

    /// Deletes the selection or one adjacent grapheme cluster.
    void deleteChar(boolean right) {
        var s = document.snapshot();
        int a = selectionStartUTF16(), b = selectionEndUTF16();
        if (a == b) {
            if (right) b = s.nextGraphemeOffset(b);
            else a = s.previousGraphemeOffset(a);
        }
        if (a != b) replaceRange(a, b, "");
    }

    /// Deletes the selection or one adjacent word.
    void deleteWord(boolean right) {
        var s = document.snapshot();
        int a = selectionStartUTF16(), b = selectionEndUTF16();
        if (a == b) {
            var style = environment().get(Environment.PLATFORM_BEHAVIOR).wordBoundaryStyle();
            if (right) b = TextEditorBehavior.wordRight(s, b, style);
            else a = TextEditorBehavior.wordLeft(s, a);
        }
        if (a != b) replaceRange(a, b, "");
    }

    /// Deletes the selection or from the caret to the current line edge.
    void killToLineEdge(boolean toEnd) {
        var s = document.snapshot();
        int a = selectionStartUTF16(), b = selectionEndUTF16();
        if (toEnd) {
            int end = a == b ? s.lineEndOffset(position().line()) : b;
            if (a != end) replaceRange(a, end, "");
        } else {
            int start = a == b ? s.lineStartOffset(position().line()) : a;
            if (start != b) replaceRange(start, b, "");
        }
    }

    /// Undoes the most recent committed edit if history is available and editable.
    public void undo() {
        checkMutation();
        history(false);
    }

    /// Redoes the most recently undone edit if history is available and editable.
    public void redo() {
        checkMutation();
        history(true);
    }

    /// Handles platform editing shortcuts. Delayed paste cannot cross a changed selection or session.
    boolean shortcut(PhysicalKey key, boolean shift) {
        int a = selectionStartUTF16(), b = selectionEndUTF16();
        switch (key) {
            case A -> select(0, document.snapshot().length());
            case Z -> history(shift);
            case Y -> history(true);
            case C, X, V -> {
                if (!environment().containsLocal(Environment.CLIPBOARD)) return false;
                var clipboard = environment().get(Environment.CLIPBOARD);
                long connection = sessionId(), revision = editRevision();
                if (key == PhysicalKey.V && !readOnly) {
                    var ui = environment().get(Environment.UI_EXECUTOR);
                    clipboard.readAsync().thenAcceptAsync(data -> {
                        @Nullable String text = data.getText();
                        if (text != null && acceptsEdits() && !hasPreedit() && sessionId() == connection
                                && editRevision() == revision && a == selectionStartUTF16() && b == selectionEndUTF16()) {
                            replace(a, b, text.replace("\r\n", "\n").replace('\r', '\n'));
                        }
                    }, ui);
                } else if (key != PhysicalKey.V && a != b) {
                    clipboard.write(DataTransfer.ofText(document.snapshot().substring(a, b)));
                    if (key == PhysicalKey.X && connection == sessionId() && revision == editRevision()) replace(a, b, "");
                }
            }
            default -> { return false; }
        }
        return true;
    }

    /// Line containing the insertion point, or start of the pending replacement.
    LineColumn position() {
        return document.snapshot().offsetToLineColumn(hasPreedit() ? document.preeditStart() : caret);
    }

    /// Only the candidate's first row carries its provisional text.
    private String display(int line) {
        var s = document.snapshot();
        String text = s.lineText(line);
        if (!hasPreedit()) return text;
        var start = position();
        var end = s.offsetToLineColumn(document.preeditEnd());
        if (line < start.line() || line > end.line()) return text;
        if (line != start.line()) return "";
        return text.substring(0, start.columnUTF16()) + document.preeditText()
                + s.lineText(end.line()).substring(end.columnUTF16());
    }

    /// Resolves a row for a navigation request even when just outside the viewport.
    private @Nullable TextLayoutResult layout(int line) {
        @Nullable Row row = rows.get(line);
        return row == null ? shape(display(line), editRevision()) : row.text();
    }

    /// Fallback character spacing in environments without fonts.
    private float advance() { return presented(StyleKey.FONT_SIZE) * 0.6f; }

    /// Insertion position within an unwrapped row.
    float xAt(int line, int column) {
        @Nullable var layout = layout(line);
        if (layout == null) return column * advance();
        return layout.caretFor(new TextPosition(column, CaretAffinity.DOWNSTREAM)).start().x();
    }

    /// Resolves an insertion point in document coordinates.
    int hit(int line, float x) {
        var s = document.snapshot();
        @Nullable var layout = layout(line);
        int column = layout == null ? Math.max(0, Math.round(x / advance())) : layout.hitTest(x, 0).utf16Offset();
        return boundary(s.lineStartOffset(line) + Math.min(column, s.lineEndOffset(line) - s.lineStartOffset(line)));
    }

    /// Converts only the viewport-relative offset to float.
    float yAt(int line) { return (float) (line * (double) lineHeight - scrollY); }

    /// Local X of the composition cursor or caret.
    float caretX(LineColumn pos) {
        return xAt(pos.line(), pos.columnUTF16() + (hasPreedit() ? cursor : 0));
    }

    /// Window-relative geometry of the active candidate and caret.
    @Override
    public IMEAnchor imeAnchor() {
        var bounds = hitEntry().worldBounds();
        if (columns != null) {
            var insertion = TextEditorVerticalLayout.insertion(this, columns, bounds.x(), bounds.y(), width);
            Rect target = Rect.EMPTY;
            if (hasPreedit() && clauseEnd > clauseStart) {
                int start = document.preeditStart();
                for (var r : columns.selectionRects(start + clauseStart, start + clauseEnd)) {
                    target = target.union(new Rect(bounds.x() + TextEditorVerticalLayout.columnOrigin(this, columns, width) + r.x(),
                            bounds.y() + TEXT_INSET + r.y(), r.width(), r.height()));
                }
            }
            return new IMEAnchor(target.isEmpty() ? insertion : target, insertion,
                    IMETextOrientation.valueOf(columns.writingMode().name()));
        }
        var pos = position();
        float x = bounds.x() + gutter + TEXT_INSET - scrollX, y = bounds.y() + yAt(pos.line());
        var insertion = new Rect(x + caretX(pos), y, 1, lineHeight);
        Rect target = insertion;
        if (hasPreedit() && clauseEnd > clauseStart) {
            float a = xAt(pos.line(), pos.columnUTF16() + clauseStart);
            float b = xAt(pos.line(), pos.columnUTF16() + clauseEnd);
            target = new Rect(x + Math.min(a, b), y, Math.abs(b - a), lineHeight);
        }
        return new IMEAnchor(target, insertion, IMETextOrientation.HORIZONTAL);
    }

    /// Preserves the desired advance across short rows.
    private void vertical(int delta, boolean extend) {
        var p = position();
        float target = Float.isNaN(preferredInline) ? caretX(p) : preferredInline;
        int line = Math.clamp(p.line() + delta, 0, document.snapshot().lineCount() - 1);
        int offset = hit(line, target);
        select(extend ? anchor : offset, offset);
        preferredInline = target;
    }

    /// Shapes the visible rows with one extra line above and below.
    private void measureRows(Size size) {
        var s = document.snapshot();
        height = size.height();
        width = size.width();
        lineHeight = presented(StyleKey.FONT_SIZE) * 1.5f;
        var mode = environment().get(Environment.WRITING_MODE);
        prompt = s.length() == 0 && !hasPreedit() && !placeholder.isEmpty()
                ? shape(placeholder, 0, mode, presented(StyleKey.FONT_SIZE), Float.POSITIVE_INFINITY) : null;
        if (mode.isVertical()) {
            rows.clear();
            gutter = 0;
            scrollY = 0;
            String value = hasPreedit() ? s.substring(0, document.preeditStart()) + document.preeditText()
                    + s.substring(document.preeditEnd(), s.length()) : s.fullText();
            boolean first = columns == null || columns.writingMode() != mode;
            columns = shape(value, editRevision(), mode, presented(StyleKey.FONT_SIZE), Math.max(1, height - 2 * TEXT_INSET));
            if (columns != null) {
                maxScrollX = Math.max(0, columns.extent().width() + 2 * TEXT_INSET - width);
                if (first) scrollX = mode == WritingMode.VERTICAL_RL ? maxScrollX : 0;
                if (reveal) TextEditorVerticalLayout.revealColumn(this, columns);
                scrollX = Math.clamp(scrollX, 0, maxScrollX);
                return;
            }
        }
        columns = null;
        gutter = numbers ? 12 + Integer.toString(s.lineCount()).length() * advance() : (chromeless ? 0 : 6);
        var p = position();
        if (reveal) {
            double top = p.line() * (double) lineHeight;
            scrollY = Math.min(top, Math.max(scrollY, top + lineHeight - height));
        }
        scrollY = Math.clamp(scrollY, 0, Math.max(0, s.lineCount() * (double) lineHeight - height));
        int first = Math.max(0, (int) (scrollY / lineHeight) - 1);
        int end = Math.min(s.lineCount(), (int) Math.ceil((scrollY + height) / lineHeight) + 1);
        float fontSize = presented(StyleKey.FONT_SIZE);
        var env = environment();
        if (rowsRevision != s.editRevision() || rowsNumbers != numbers
                || Float.compare(rowsFontSize, fontSize) != 0 || rowsEnv != env || hasPreedit()) {
            rows.clear();
            rowsRevision = s.editRevision();
            rowsNumbers = numbers;
            rowsFontSize = fontSize;
            rowsEnv = env;
        } else {
            rows.keySet().removeIf(i -> i < first || i >= end);
        }
        colors.keySet().removeIf(i -> i < first || i >= end);
        pending.keySet().removeIf(i -> i < first || i >= end);
        float maxLineW = 0f;
        for (int i = first; i < end; i++) {
            @Nullable Row row = rows.get(i);
            if (row == null) {
                @Nullable var shaped = shape(display(i), s.editRevision());
                row = new Row(shaped, numbers ? shape(Integer.toString(i + 1), s.editRevision()) : null);
                rows.put(i, row);
            }
            if (row.text() != null) maxLineW = Math.max(maxLineW, row.text().extent().width());
            highlight(s, i);
        }
        float viewW = Math.max(0f, width - gutter - TEXT_INSET * 2);
        maxScrollX = Math.max(0f, maxLineW - viewW);
        if (reveal) {
            float x = caretX(p);
            scrollX = Math.max(0, Math.min(x, Math.max(scrollX, x - viewW + 4)));
            reveal = false;
        }
        scrollX = Math.clamp(scrollX, 0f, maxScrollX);
    }

    /// Measures editor lines or columns matching the built-in skin layout and IME anchors.
    @Override public LayoutMetrics measureEditorContent(LayoutContext cx, BoxConstraints limits) {
        var size = limits.constrain(new Size(440, 240));
        measureRows(size);
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Paints editor lines or columns, gutter, selection, preedit, caret, and scrollbar inside `box`.
    public void paintEditorContent(Canvas canvas, Rect box, float scale) {
        paintEditorContent(canvas, box, scale, null, null);
    }

    /// Paints editor content with optional theme overrides for the live caret and placeholder text.
    @Override public void paintEditorContent(Canvas canvas, Rect box, float scale,
                                   @Nullable org.glavo.oruto.base.color.Color caretColor,
                                   @Nullable org.glavo.oruto.base.color.Color placeholderColor) {
        if (box.isEmpty()) return;
        var palette = Theme.from(environment()).palette();
        boolean focused = (pseudoStateMask() & PseudoState.FOCUSED.mask()) != 0;
        canvas.withClip(box, clip -> TextEditorSkin.paintBody(this, clip, box, scale, palette, focused,
                caretColor, placeholderColor));
    }

    /// Physical horizontal offset from the left edge of the document.
    public float scrollX() { return scrollX; }

    /// Glyphs for a single virtual row.
    @NotNullByDefault
    record Row(@Nullable TextLayoutResult text, @Nullable TextLayoutResult number) {}
}
