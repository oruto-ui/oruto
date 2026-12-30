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
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.TextEditTransaction;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.control.TextInputSession;
import org.glavo.oruto.core.environment.Environment;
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
public final class TextEditorWidget extends Control<TextEditorWidget, ControlBehavior<TextEditorWidget>> implements TextInputClient, MultilineEditorControl {
    /// Shares design-system skins registered against {@link MultilineEditorControl}.
    @Override public Class<?> skinRegistrationType() { return MultilineEditorControl.class; }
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
    private static final float TEXT_INSET = 8;
    /// Visible geometry in logical units.
    private float lineHeight = 20, gutter = 6, height, width;
    /// Unsnapped content origin.
    private double scrollY;
    /// Horizontal offset for long lines or overflowing columns.
    private float scrollX;
    /// Wrapped visual columns, shared by hit testing, editing and painting.
    private @Nullable TextLayoutResult columns;
    /// Visual side of a soft wrap at the insertion offset.
    private CaretAffinity affinity = CaretAffinity.DOWNSTREAM;
    /// Maximum horizontal scroll offset computed from laid-out visible lines.
    private float maxScrollX;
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

    /// Glyphs for a single virtual row.
    @NotNullByDefault
    private record Row(@Nullable TextLayoutResult text, @Nullable TextLayoutResult number) {}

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
    public TextEditorWidget submitOnEnter(boolean enabled) { submitOnEnter = enabled; return this; }
    /// Sets the submission callback.
    public TextEditorWidget onSubmit(Runnable action) { submit = action; return this; }

    /// Allows deletion even if an external replacement exceeded the limit.
    private boolean exceedsLimit(int first, int last, String text) {
        return maxLength > 0 && !text.isEmpty()
                && document.snapshot().length() - (last - first) + (long) text.length() > maxLength;
    }

    /// Binds an editable document. The initial insertion point is at the start.
    public TextEditorWidget(PieceTableDocument document) {
        super(new Behavior(), new Skin());
        transactionPolicy(TransactionPolicy.IGNORE_IMPLICIT);
        this.document = Objects.requireNonNull(document);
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
        lastTheme = null;
        watchLayout(() -> {
            var current = Theme.from(environment());
            if (lastTheme != null && lastTheme != current) {
                invalidateColors();
                rows.clear();
            }
            lastTheme = current;
        });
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

    /// Scroll position in logical units.
    public double scrollY() { return scrollY; }

    /// Clamps to the document extent at the current line height.
    public void scrollTo(double y) {
        checkMutation();
        if (!Double.isFinite(y)) throw new IllegalArgumentException("Non-finite offset");
        scrollY = Math.max(0, y);
        reveal = false;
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

    /// Returns true when this editor or any enclosing ancestor is disabled.
    private boolean effectivelyDisabled() {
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
    private int boundary(int offset) {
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
            revealColumn(columns);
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

    /// Records one replacement and both selections.
    private void replace(int start, int end, String value, int nextStart, int nextEnd) {
        if (readOnly || exceedsLimit(start, end, value)) return;
        document.applyCommittedEdit(start, end, value, anchor, caret, nextStart, nextEnd);
        select(boundary(nextStart), boundary(nextEnd));
    }

    /// Inserts at the selection and collapses it.
    private void replace(int start, int end, String value) {
        int next = start + value.length();
        replace(start, end, value, next, next);
    }

    /// Replays history while preserving the recorded selection.
    private void history(boolean redo) {
        if (readOnly || effectivelyDisabled()) return;
        @Nullable EditResult result = redo ? document.redo() : document.undo();
        if (result != null) select(boundary(result.selectionStartUTF16()), boundary(result.selectionEndUTF16()));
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
    private boolean shortcut(PhysicalKey key, boolean shift) {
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
    private LineColumn position() {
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
    private float xAt(int line, int column) {
        @Nullable var layout = layout(line);
        if (layout == null) return column * advance();
        return layout.caretFor(new TextPosition(column, CaretAffinity.DOWNSTREAM)).start().x();
    }

    /// Resolves an insertion point in document coordinates.
    private int hit(int line, float x) {
        var s = document.snapshot();
        @Nullable var layout = layout(line);
        int column = layout == null ? Math.max(0, Math.round(x / advance())) : layout.hitTest(x, 0).utf16Offset();
        return boundary(s.lineStartOffset(line) + Math.min(column, s.lineEndOffset(line) - s.lineStartOffset(line)));
    }

    /// Converts only the viewport-relative offset to float.
    private float yAt(int line) { return (float) (line * (double) lineHeight - scrollY); }

    /// Local X of the composition cursor or caret.
    private float caretX(LineColumn pos) {
        return xAt(pos.line(), pos.columnUTF16() + (hasPreedit() ? cursor : 0));
    }

    /// Window-relative geometry of the active candidate and caret.
    @Override
    public IMEAnchor imeAnchor() {
        var bounds = hitEntry().worldBounds();
        if (columns != null) {
            var insertion = insertion(columns, bounds.x(), bounds.y());
            Rect target = Rect.EMPTY;
            if (hasPreedit() && clauseEnd > clauseStart) {
                int start = document.preeditStart();
                for (var r : columns.selectionRects(start + clauseStart, start + clauseEnd)) {
                    target = target.union(new Rect(bounds.x() + columnOrigin() + r.x(),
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

    /// Finds the preceding word boundary offset in committed text.
    private static int wordLeft(DocumentSnapshot s, int offset) {
        int p = offset;
        while (p > 0) {
            int prev = s.previousGraphemeOffset(p);
            if (!Character.isWhitespace(Character.codePointAt(s, prev))) break;
            p = prev;
        }
        while (p > 0) {
            int prev = s.previousGraphemeOffset(p);
            int cp = Character.codePointAt(s, prev);
            if (Character.isWhitespace(cp) || !Character.isLetterOrDigit(cp)) {
                if (p == offset) return prev;
                break;
            }
            p = prev;
        }
        return p;
    }

    /// Finds the following word boundary offset in committed text.
    private static int wordRight(DocumentSnapshot s, int offset) {
        int p = offset, len = s.length();
        while (p < len) {
            int cp = Character.codePointAt(s, p);
            if (Character.isWhitespace(cp) || !Character.isLetterOrDigit(cp)) {
                if (p == offset) p = s.nextGraphemeOffset(p);
                break;
            }
            p = s.nextGraphemeOffset(p);
        }
        while (p < len && Character.isWhitespace(Character.codePointAt(s, p))) {
            p = s.nextGraphemeOffset(p);
        }
        return p;
    }

    /// Keyboard movement and text edits.
    private boolean key(KeyEvent event) {
        var key = event.physicalKey();
        boolean shift = (event.modifiersMask() & KeyEvent.SHIFT) != 0;
        if (hasPreedit()) {
            if (key == PhysicalKey.ESCAPE) document.clearPreedit();
            return true;
        }
        int mods = event.modifiersMask();
        int primary = environment().get(PlatformEtiquette.KEY).primaryModifierMask();
        boolean altGr = (mods & (KeyEvent.CTRL | KeyEvent.ALT)) == (KeyEvent.CTRL | KeyEvent.ALT);
        if (environment().get(Environment.WRITING_MODE).isVertical() && !altGr) {
            if (columns != null && columnKey(columns, key, shift, mods)) return true;
            key = switch (key) {
                case DOWN -> PhysicalKey.RIGHT;
                case UP -> PhysicalKey.LEFT;
                case LEFT -> PhysicalKey.UP;
                case RIGHT -> PhysicalKey.DOWN;
                default -> key;
            };
        }
        boolean mac = primary == KeyEvent.META;
        boolean wordMod = !altGr && ((mods & primary) != 0 && !mac
                || mac && (mods & KeyEvent.ALT) != 0 && (mods & primary) == 0);
        boolean lineMod = mac && !altGr && (mods & primary) != 0;
        var s = document.snapshot();
        int a = selectionStartUTF16(), b = selectionEndUTF16();
        if ((mods & primary) != 0 && !altGr) {
            if (shortcut(key, shift)) return true;
            if (lineMod) {
                switch (key) {
                    case LEFT -> {
                        int target = s.lineStartOffset(position().line());
                        select(shift ? anchor : target, target);
                        return true;
                    }
                    case RIGHT -> {
                        int target = s.lineEndOffset(position().line());
                        select(shift ? anchor : target, target);
                        return true;
                    }
                    case UP -> {
                        select(shift ? anchor : 0, 0);
                        return true;
                    }
                    case DOWN -> {
                        int target = s.length();
                        select(shift ? anchor : target, target);
                        return true;
                    }
                    case BACKSPACE -> {
                        int start = a == b ? s.lineStartOffset(position().line()) : a;
                        if (start != b) replace(start, b, "");
                        return true;
                    }
                    case DELETE -> {
                        int end = a == b ? s.lineEndOffset(position().line()) : b;
                        if (a != end) replace(a, end, "");
                        return true;
                    }
                    default -> {}
                }
            }
            if (!wordMod) {
                return switch (key) {
                    case LEFT, RIGHT, UP, DOWN, HOME, END -> true;
                    default -> false;
                };
            }
        }
        if (wordMod) {
            switch (key) {
                case LEFT -> {
                    int target = wordLeft(s, caret);
                    select(shift ? anchor : target, target);
                    return true;
                }
                case RIGHT -> {
                    int target = wordRight(s, caret);
                    select(shift ? anchor : target, target);
                    return true;
                }
                case HOME -> {
                    select(shift ? anchor : 0, 0);
                    return true;
                }
                case END -> {
                    int target = s.length();
                    select(shift ? anchor : target, target);
                    return true;
                }
                case BACKSPACE -> {
                    if (a == b) a = wordLeft(s, a);
                    if (a != b) replace(a, b, "");
                    return true;
                }
                case DELETE -> {
                    if (a == b) b = wordRight(s, b);
                    if (a != b) replace(a, b, "");
                    return true;
                }
                case UP, DOWN -> {
                    return true;
                }
                default -> {
                    return false;
                }
            }
        }
        if ((mods & (KeyEvent.CTRL | KeyEvent.META | KeyEvent.ALT)) != 0 && !altGr) return false;
        int target;
        switch (key) {
            case LEFT -> target = !shift && a != b ? a : s.previousGraphemeOffset(caret);
            case RIGHT -> target = !shift && a != b ? b : s.nextGraphemeOffset(caret);
            case HOME -> target = s.lineStartOffset(position().line());
            case END -> target = s.lineEndOffset(position().line());
            case UP, DOWN -> {
                vertical(key == PhysicalKey.UP ? -1 : 1, shift);
                return true;
            }
            case PAGE_UP, PAGE_DOWN -> {
                int page = Math.max(1, (int) (height / lineHeight));
                vertical(key == PhysicalKey.PAGE_UP ? -page : page, shift);
                return true;
            }
            default -> {
                @Nullable String value = event.text();
                switch (key) {
                    case BACKSPACE, DELETE -> {
                        if (a == b) {
                            if (key == PhysicalKey.BACKSPACE) a = s.previousGraphemeOffset(a);
                            else b = s.nextGraphemeOffset(b);
                        }
                        if (a != b) replace(a, b, "");
                        return true;
                    }
                    case ENTER -> {
                        if (submitOnEnter && (mods & (KeyEvent.CTRL | KeyEvent.ALT | KeyEvent.META | KeyEvent.SHIFT)) == 0) {
                            if (!readOnly && event.action() == KeyAction.DOWN) submit.run();
                            return true;
                        }
                        value = "\n";
                    }
                    case SPACE -> value = " ";
                    default -> {
                        if (value == null || value.isEmpty() || Character.isISOControl(value.charAt(0))) return false;
                    }
                }
                replace(a, b, value);
                return true;
            }
        }
        select(shift ? anchor : target, target);
        return true;
    }

    /// Default input and accessible editing behavior.
    @NotNullByDefault
    private static final class Behavior implements ControlBehavior<TextEditorWidget> {
        /// Consumes handled keys, including IME-owned transitions.
        @Override
        public void key(TextEditorWidget c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() == KeyAction.UP || c.effectivelyDisabled()) return;
            if (c.hasPreedit()) cx.stopPropagation();
            if (c.key(cx.event())) cx.preventDefault();
        }

        /// Extends the directional selection until release or cancellation.
        @Override
        public void pointer(TextEditorWidget c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (e.button() > 1 && (e.action() == PointerAction.DOWN || e.action() == PointerAction.UP)) return;
            var dispatcher = c.runtime().inputDispatcher();
            switch (e.action()) {
                case SCROLL -> {
                    if (c.columns != null) {
                        float delta = e.scrollDeltaX() != 0 ? e.scrollDeltaX() : e.scrollDeltaY();
                        if (c.columns.writingMode() == WritingMode.VERTICAL_RL && e.scrollDeltaX() == 0) delta = -delta;
                        float next = Math.clamp(c.scrollX + delta, 0, c.maxScrollX);
                        if (next == c.scrollX) return;
                        c.scrollX = next;
                        c.reveal = false;
                        c.markDirty(DirtyDomain.PAINT);
                        cx.preventDefault();
                        cx.stopPropagation();
                        return;
                    }
                    double maxY = Math.max(0d, c.document.snapshot().lineCount() * (double) c.lineHeight - c.height);
                    float nextX = Math.clamp(c.scrollX + e.scrollDeltaX(), 0f, c.maxScrollX);
                    double nextY = Math.clamp(c.scrollY + e.scrollDeltaY(), 0d, maxY);
                    if (nextX == c.scrollX && nextY == c.scrollY) return;
                    c.scrollX = nextX;
                    c.scrollTo(nextY);
                    cx.preventDefault();
                    cx.stopPropagation();
                    return;
                }
                case DOWN -> {
                    if (c.drag != -1 || c.hasPreedit() || cx.localX() < c.gutter) return;
                    c.runtime().focusManager().requestFocus(new FocusTarget(c, null), false);
                    c.drag = e.pointerId();
                    dispatcher.setPointerCapture(c.drag, c, null);
                }
                case MOVE, UP, CANCEL -> {
                    if (c.drag != e.pointerId()) return;
                    if (e.action() != PointerAction.MOVE) {
                        c.drag = -1;
                        dispatcher.releasePointerCapture(e.pointerId());
                    }
                    if (e.action() == PointerAction.CANCEL) return;
                }
                default -> { return; }
            }
            float x = cx.localX(), y = cx.localY();
            int line = Math.clamp((int) Math.floor((y + c.scrollY) / c.lineHeight),
                    0, c.document.snapshot().lineCount() - 1);
            int hit = c.columns != null
                    ? c.boundary(c.columns.hitTest(x - c.columnOrigin(), y - TEXT_INSET).utf16Offset())
                    : c.hit(line, x - c.gutter - TEXT_INSET + c.scrollX);
            boolean extend = e.action() != PointerAction.DOWN || (e.modifiersMask() & KeyEvent.SHIFT) != 0;
            c.select(extend ? c.anchor : hit, hit);
        }

        /// Replaces all text as a single undoable operation.
        @Override
        public boolean perform(TextEditorWidget c, @Nullable PartId part, SemanticAction action, @Nullable Object arg) {
            if (action != SemanticAction.SET_TEXT || !(arg instanceof String value) || c.readOnly) return false;
            c.replace(0, c.document.snapshot().length(), value);
            return true;
        }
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
                if (reveal) revealColumn(columns);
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
        canvas.withClip(box, clip -> Skin.paintBody(this, clip, box, scale, palette, focused,
                caretColor, placeholderColor));
    }

    /// Built-in viewport skin.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<TextEditorWidget> {
        /// Chooses a bounded default size in scrollable parents.
        @Override
        public LayoutMetrics measure(TextEditorWidget c, LayoutContext cx, BoxConstraints limits) {
            return c.measureEditorContent(cx, limits);
        }

        /// Keeps the line numbers fixed during horizontal scrolling.
        @Override
        public void paint(TextEditorWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var theme = Theme.from(c.environment());
            var palette = theme.palette();
            boolean focused = (c.pseudoStateMask() & PseudoState.FOCUSED.mask()) != 0;
            if (c.chromeless) {
                canvas.withClip(box, clip -> paintBody(c, clip, box, scale, palette, focused, null, null));
                return;
            }
            float radius = theme.metrics().fieldRadius();
            var outer = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), radius);
            canvas.fillRoundedRect(outer, Brush.solid(palette.surface()));
            canvas.withClip(outer, clip -> paintBody(c, clip, box, scale, palette, focused, null, null));
            boolean disabled = c.effectivelyDisabled();
            float stroke = focused && !disabled ? 2f : 1f;
            var border = focused && !disabled ? palette.accent() : palette.border();
            var inset = box.inset(stroke / 2, stroke / 2);
            canvas.strokeRoundedRect(RoundedRect.of(inset, CornerRadii.all(Math.max(0, radius - stroke / 2))),
                    stroke, Brush.solid(border));
        }

        /// Paints columns or horizontal lines, line-number gutter, and scrollbar thumb inside `clip`.
        private static void paintBody(TextEditorWidget c, Canvas clip, Rect box, float scale,
                                      org.glavo.oruto.theme.ThemePalette palette, boolean focused,
                                      @Nullable org.glavo.oruto.base.color.Color caretColor,
                                      @Nullable org.glavo.oruto.base.color.Color placeholderColor) {
            if (c.prompt != null) {
                var fg = palette.textPrimary();
                var ink = placeholderColor != null ? Brush.solid(placeholderColor)
                        : Brush.solid(org.glavo.oruto.base.color.Color.of(fg.space(), fg.c0(), fg.c1(), fg.c2(), fg.alpha() * .45f));
                float x = c.columns == null ? c.gutter + TEXT_INSET
                        : c.columns.writingMode() == WritingMode.VERTICAL_RL ? box.width() - TEXT_INSET - c.prompt.extent().width() : TEXT_INSET;
                float y = c.columns == null ? (c.lineHeight - c.prompt.extent().height()) / 2 : TEXT_INSET;
                clip.drawGlyphRuns(c.prompt.glyphRuns(), x, y, ink);
            }
            if (c.columns != null) {
                c.paintColumns(clip, c.columns, focused, caretColor);
                return;
            }
            if (c.numbers) {
                clip.fillRect(new Rect(0, 0, c.gutter, box.height()), Brush.solid(palette.surfaceSubtle()));
                clip.fillRect(new Rect(c.gutter - 1, 0, 1, box.height()), Brush.solid(palette.borderSubtle()));
                c.rows.forEach((line, row) -> {
                    @Nullable var num = row.number();
                    if (num != null) {
                        float nx = Math.max(2, c.gutter - 6 - num.extent().width());
                        float ny = c.yAt(line) + (c.lineHeight - num.extent().height()) / 2;
                        clip.drawGlyphRuns(num.glyphRuns(), nx, ny, Brush.solid(palette.textSecondary()));
                    }
                });
            }
            if (box.width() > c.gutter) {
                clip.withClip(new Rect(c.gutter, 0, box.width() - c.gutter, box.height()),
                        body -> c.rows.forEach((line, row) -> c.paintLine(body, line, row.text(), scale, caretColor)));
            }
            double contentH = c.document.snapshot().lineCount() * (double) c.lineHeight;
            if (contentH > box.height() && box.height() > 0 && box.width() > 6) {
                double maxOffset = contentH - box.height();
                float thumbH = Math.max(20f, (float) (box.height() * box.height() / contentH));
                float thumbY = (float) ((c.scrollY / maxOffset) * Math.max(0, box.height() - thumbH));
                clip.fillRoundedRect(RoundedRect.of(box.width() - 5, thumbY, 4, thumbH, 2),
                        Brush.solid(palette.borderStrong()));
            }
        }
    }

    /// Paints decorations in a single non-overlapping pass against the hit-test layout.
    private void paintLine(Canvas canvas, int line, @Nullable TextLayoutResult layout, float scale,
                           @Nullable org.glavo.oruto.base.color.Color caretColor) {
        var s = document.snapshot();
        var palette = Theme.from(environment()).palette();
        int start = s.lineStartOffset(line), end = s.lineEndOffset(line);
        int len = end - start;
        float x = gutter + TEXT_INSET - scrollX, y = yAt(line);
        float textY = layout == null ? y : y + (lineHeight - layout.extent().height()) / 2;
        var pos = position();
        if (!hasPreedit()) {
            int selA = selectionStartUTF16(), selB = selectionEndUTF16();
            if (len == 0 && selA <= start && selB > start) {
                canvas.fillRect(new Rect(x, y, 6, lineHeight), Brush.solid(palette.selectionFill()));
            } else if (layout != null) {
                int a = Math.max(selA, start), b = Math.min(selB, end);
                if (a < b) {
                    for (var rect : layout.selectionRects(a - start, b - start)) {
                        canvas.fillRect(new Rect(x + rect.x(), y + rect.y(), rect.width(), lineHeight),
                                Brush.solid(palette.selectionFill()));
                    }
                }
            }
        }
        if (layout != null) {
            boolean disabled = effectivelyDisabled();
            var baseInk = Brush.solid(disabled ? palette.textDisabled() : palette.textPrimary());
            var spans = !hasPreedit() && !disabled ? highlights(line) : List.<HighlightSpan>of();
            if (spans.isEmpty()) {
                canvas.drawGlyphRuns(layout.glyphRuns(), x, textY, baseInk);
            } else {
                int cursor = 0;
                for (var span : spans) {
                    if (span.endUTF16InLine() > len) continue;
                    int spanStart = Math.max(cursor, span.startUTF16InLine());
                    int spanEnd = span.endUTF16InLine();
                    if (spanStart >= spanEnd) continue;
                    if (spanStart > cursor) {
                        for (var rect : layout.selectionRects(cursor, spanStart)) {
                            canvas.withClip(new Rect(x + rect.x(), y, rect.width(), lineHeight),
                                    clip -> clip.drawGlyphRuns(layout.glyphRuns(), x, textY, baseInk));
                        }
                    }
                    var ink = Brush.solid(span.color());
                    float shear = span.italic() ? -0.16f : 0;
                    for (var rect : layout.selectionRects(spanStart, spanEnd)) {
                        canvas.withClip(new Rect(x + rect.x(), y, rect.width(), lineHeight), clip -> {
                            if (shear != 0) {
                                clip.withTransform(new Affine(1, shear, -shear * (textY + layout.firstBaseline()), 0, 1, 0),
                                        transformed -> {
                                            transformed.drawGlyphRuns(layout.glyphRuns(), x, textY, ink);
                                            if (span.bold()) transformed.drawGlyphRuns(layout.glyphRuns(), x + 0.55f, textY, ink);
                                        });
                            } else {
                                clip.drawGlyphRuns(layout.glyphRuns(), x, textY, ink);
                                if (span.bold()) clip.drawGlyphRuns(layout.glyphRuns(), x + 0.55f, textY, ink);
                            }
                        });
                    }
                    cursor = spanEnd;
                }
                if (cursor < len) {
                    for (var rect : layout.selectionRects(cursor, len)) {
                        canvas.withClip(new Rect(x + rect.x(), y, rect.width(), lineHeight),
                                clip -> clip.drawGlyphRuns(layout.glyphRuns(), x, textY, baseInk));
                    }
                }
            }
        }
        if (line != pos.line()) return;
        if (hasPreedit()) {
            float a = xAt(line, pos.columnUTF16()), b = xAt(line, pos.columnUTF16() + document.preeditText().length());
            canvas.fillRect(new Rect(x + Math.min(a, b), y + lineHeight - 2, Math.abs(a - b), 1.5f),
                    Brush.solid(palette.accent()));
        }
        if ((pseudoStateMask() & PseudoState.FOCUSED.mask()) != 0) {
            canvas.fillRect(new Rect(x + caretX(pos), y + 1, Math.max(1.5f, 1 / scale), Math.max(0, lineHeight - 2)),
                    Brush.solid(caretColor != null ? caretColor : palette.textPrimary()));
        }
    }

    /// Physical horizontal offset from the left edge of the document.
    public float scrollX() { return scrollX; }

    /// Keeps short right-to-left documents pinned to the right edge.
    private float columnOrigin() {
        float left = columns != null && columns.writingMode() == WritingMode.VERTICAL_RL
                ? Math.max(0, width - 2 * TEXT_INSET - columns.extent().width()) : 0;
        return TEXT_INSET + left - scrollX;
    }

    /// Uses the same composition cursor as the IME anchor.
    private Rect insertion(TextLayoutResult layout, float x, float y) {
        int offset = hasPreedit() ? document.preeditStart() + cursor : caret;
        var bar = layout.caretFor(new TextPosition(offset, affinity));
        return new Rect(x + columnOrigin() + bar.start().x(), y + TEXT_INSET + bar.start().y(),
                Math.max(1, bar.end().x() - bar.start().x()), 1);
    }

    /// Navigates visual columns, preserving the preferred inline position across short lines.
    private boolean columnKey(TextLayoutResult layout, PhysicalKey key, boolean shift, int mods) {
        if (layout.lines().isEmpty()) return false;
        boolean primary = (mods & (KeyEvent.CTRL | KeyEvent.META)) != 0;
        var bar = layout.caretFor(new TextPosition(caret, affinity));
        int index = bar.lineIndex();
        var line = layout.lines().get(index);
        int target;
        float goal = Float.NaN;
        switch (key) {
            case HOME -> target = primary ? 0 : line.startUTF16();
            case END -> target = primary ? document.snapshot().length() : line.endUTF16();
            case UP, DOWN -> {
                if (!primary) return false;
                target = key == PhysicalKey.UP ? wordLeft(document.snapshot(), caret) : wordRight(document.snapshot(), caret);
            }
            case LEFT, RIGHT, PAGE_UP, PAGE_DOWN -> {
                int page = Math.max(1, (int) (width / Math.max(1, line.bounds().width())));
                int step = key == PhysicalKey.PAGE_DOWN ? page : key == PhysicalKey.PAGE_UP ? -page
                        : (key == PhysicalKey.RIGHT) == (layout.writingMode() == WritingMode.VERTICAL_LR) ? 1 : -1;
                line = layout.lines().get(Math.clamp(index + step, 0, layout.lines().size() - 1));
                goal = Float.isNaN(preferredInline) ? bar.start().y() : preferredInline;
                target = layout.hitTest(line.bounds().centerX(), goal).utf16Offset();
            }
            default -> { return false; }
        }
        select(shift ? anchor : target, target);
        if (target == line.endUTF16() && target > line.startUTF16()) {
            affinity = CaretAffinity.UPSTREAM;
            revealColumn(layout);
        }
        preferredInline = goal;
        return true;
    }

    /// Projects selection, composition and caret using the layout's physical geometry.
    private void paintColumns(Canvas canvas, TextLayoutResult layout, boolean focused,
                              @Nullable org.glavo.oruto.base.color.Color caretColor) {
        var palette = Theme.from(environment()).palette();
        float x = columnOrigin();
        if (!hasPreedit() && anchor != caret) {
            for (var r : layout.selectionRects(selectionStartUTF16(), selectionEndUTF16())) {
                canvas.fillRect(new Rect(x + r.x(), TEXT_INSET + r.y(), r.width(), r.height()),
                        Brush.solid(palette.selectionFill()));
            }
        }
        var ink = Brush.solid(palette.textPrimary());
        canvas.drawGlyphRuns(layout.glyphRuns(), x, TEXT_INSET, ink);
        if (hasPreedit()) {
            int start = document.preeditStart();
            for (var r : layout.selectionRects(start, start + document.preeditText().length())) {
                float edge = layout.writingMode() == WritingMode.VERTICAL_LR ? r.maxX() - 1.5f : r.x();
                canvas.fillRect(new Rect(x + edge, TEXT_INSET + r.y(), 1.5f, r.height()), Brush.solid(palette.accent()));
            }
        }
        if (focused) canvas.fillRect(insertion(layout, 0, 0),
                caretColor != null ? Brush.solid(caretColor) : ink);
    }


    /// Keeps caret movement independent of document shaping.
    private void revealColumn(TextLayoutResult layout) {
        var bar = insertion(layout, 0, 0);
        float change = Math.min(bar.x() - TEXT_INSET, Math.max(0, bar.maxX() + TEXT_INSET - width));
        scrollX = Math.clamp(scrollX + change, 0, maxScrollX);
        reveal = false;
    }

}
