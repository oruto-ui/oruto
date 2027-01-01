package org.glavo.oruto.widgets.document;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.EditApplyResult;
import org.glavo.oruto.core.control.InputMap;
import org.glavo.oruto.core.control.KeymapPreset;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.TextEditTransaction;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.control.TextInputSession;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scroll.AxisScrollPosition;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.scroll.ScrollPosition;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.undo.UndoGroup;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.ime.IMEAnchor;
import org.glavo.oruto.spi.ime.IMEEvent;
import org.glavo.oruto.spi.ime.IMEInputCapability;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.glavo.oruto.spi.ime.IMEInputOptions;
import org.glavo.oruto.spi.ime.IMETextOrientation;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.document.codec.DocumentHTMLCodec;
import org.glavo.oruto.widgets.document.DocumentHitTester.ColumnResizeState;
import org.glavo.oruto.widgets.document.DocumentHitTester.TableCellHit;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Retained interactive rich-text document editor control supporting incremental per-block shaping,
/// Fenwick virtualization, native IME composition, table authoring, and lazy HTML/plain clipboard I/O.
@NotNullByDefault
public final class RichDocumentEditorWidget
        extends Control<RichDocumentEditorWidget, ControlBehavior<RichDocumentEditorWidget>>
        implements TextInputClient, ScrollableViewport {
    /// Shared immutable default keybinding table.
    public static final InputMap<RichDocumentEditorWidget> DEFAULT_INPUT_MAP =
            RichDocumentEditorKeymaps.buildDefault();

    /// Shared stateless interaction behavior dispatching input maps and semantic actions.
    private static final ControlBehavior<RichDocumentEditorWidget> BEHAVIOR = new ControlBehavior<>() {
        @Override public void pointer(RichDocumentEditorWidget control, RoutedEventContext<PointerEvent> cx) {
            control.onEditorPointer(cx);
        }

        @Override public void key(RichDocumentEditorWidget control, RoutedEventContext<KeyEvent> cx) {
            control.onEditorKey(cx);
        }

        @Override public boolean perform(RichDocumentEditorWidget control, @Nullable PartId part,
                                         SemanticAction action, @Nullable Object argument) {
            if (action == SemanticAction.FOCUS) {
                control.requestFocus();
                return true;
            }
            if (action == SemanticAction.SET_TEXT && argument instanceof String s
                    && !control.isReadOnly()
                    && !org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(control)) {
                control.controller.session().replaceDocument(RichDocument.ofPlainText(s));
                return true;
            }
            return false;
        }

        @Override public InputMap<RichDocumentEditorWidget> defaultInputMap() {
            return DEFAULT_INPUT_MAP;
        }

        @Override public @Nullable InputMap<RichDocumentEditorWidget> presetInputMap(KeymapPreset preset) {
            return DEFAULT_INPUT_MAP;
        }
    };

    /// Shared stateless skin delegating measurement and rendering directly to the editor widget.
    private static final ControlSkin<RichDocumentEditorWidget> SKIN = new ControlSkin<>() {
        @Override public LayoutMetrics measure(RichDocumentEditorWidget control, LayoutContext cx, BoxConstraints limits) {
            return control.measureSelf(limits);
        }

        @Override public void paint(RichDocumentEditorWidget control, Canvas canvas, Rect bounds, float scale) {
            control.paintSelf(canvas, bounds);
        }
    };

    /// Drag threshold before starting a selection drag.
    private static final float AUTO_SCROLL_MARGIN = 24f;

    /// Bound controller owning document session and search state.
    private final RichDocumentEditorController controller;
    /// Incremental per-block layout cache + Fenwick tree.
    private final DocumentLayoutCache layoutCache = new DocumentLayoutCache();
    /// Pointer hit testing and caret geometry shared with navigation.
    private final DocumentHitTester hits = new DocumentHitTester(this, layoutCache);
    /// Selection navigation used by the editor keymap.
    final DocumentEditorNavigator navigator;
    /// Native IME session guard.
    private final TextInputSession inputSession;
    /// Last measured viewport size.
    private Size viewportSize = new Size(800f, 600f);
    /// Cached horizontal origin of the centered document column inside the viewport.
    private float columnOriginX;
    /// Cached logical measure width used during layout.
    private float columnWidth = 736f;
    /// Vertical scroll offset in logical px.
    private double scrollOffsetY;
    /// Cached total scrollable document height in logical px.
    private double contentHeightPx;
    /// Vertical scroll position synchronized with viewport height and document extent.
    private final AxisScrollPosition verticalScroll = new AxisScrollPosition(
            ScrollAxis.VERTICAL,
            () -> scrollOffsetY,
            () -> 0d,
            () -> Math.max(0d, contentHeightPx - viewportSize.height()),
            () -> viewportSize.height(),
            () -> contentHeightPx,
            this::setScrollOffsetY);

    /// Updates clamped vertical scroll offset, updates pagination telemetry, and requests repaint.
    private void setScrollOffsetY(double next) {
        double max = Math.max(0d, contentHeightPx - viewportSize.height());
        double clamped = Math.clamp(next, 0d, max);
        if (clamped == scrollOffsetY) return;
        scrollOffsetY = clamped;
        updateCurrentPageTelemetry();
        schedulePartialPaint();
    }

    /// Whether a post-commit pagination telemetry sync is already queued.
    private boolean telemetryFlushScheduled;
    /// Latest computed zero-based page index awaiting post-commit signal publication.
    private int pendingPageIndex;
    /// Latest computed total page count awaiting post-commit signal publication.
    private int pendingPageCount = 1;

    /// Computes pagination telemetry and publishes it safely outside the layout/commit phase.
    private void updateCurrentPageTelemetry() {
        var paged = paginatedDoc;
        if (paged == null || controller.viewMode().peek() != RichDocumentViewMode.PAGINATED) return;
        float zoom = controller.zoom().peek();
        float stride = (paged.setup().pageHeightPx() + PAGE_GAP) * zoom;
        int idx = stride > 0f ? Math.clamp((int) Math.floor((scrollOffsetY + PAGE_GAP * zoom * 0.5f) / stride),
                0, Math.max(0, paged.pageCount() - 1)) : 0;
        pendingPageIndex = idx;
        pendingPageCount = Math.max(1, paged.pageCount());
        if (!isMounted()) return;
        if (!telemetryFlushScheduled) {
            telemetryFlushScheduled = true;
            var guard = mountGuard();
            runtime().scheduleAfterCommit(() -> {
                telemetryFlushScheduled = false;
                if (guard.isAlive()) {
                    controller.setPaginationStats(pendingPageIndex, pendingPageCount);
                }
            });
        }
    }

    /// Scrolls vertically to zero-based {@code pageIndex} in paginated mode.
    public void scrollToPage(int pageIndex) {
        var paged = paginatedDoc;
        if (paged == null || paged.pageCount() == 0) return;
        int clamped = Math.clamp(pageIndex, 0, paged.pageCount() - 1);
        float zoom = controller.zoom().peek();
        float gap = PAGE_GAP * zoom;
        float targetY = clamped * (paged.setup().pageHeightPx() * zoom + gap);
        setScrollOffsetY(targetY);
    }

    /// Read-only flag source.
    private @Nullable ReadableBooleanSignal readOnlySignal;
    /// Static read-only flag when no signal is bound.
    private boolean readOnly;
    /// Placeholder text rendered when the document has a single empty paragraph.
    private String placeholder = "";
    /// Maximum readable content measure in logical px.
    private float contentMaxWidth = 816f;
    /// Inline (horizontal) outer padding inside the editor viewport.
    private float paddingInline = 32f;
    /// Block (vertical) outer padding inside the editor viewport.
    private float paddingBlock = 24f;
    /// Optional PNG image paste handler converting raw bytes into an {@link ImageResourceId}.
    private @Nullable Function<byte[], @Nullable ImageResourceId> imagePasteHandler;
    /// Optional hyperlink activation callback triggered on Ctrl/Cmd+Click.
    private @Nullable Consumer<String> onLinkClick;
    /// Optional spellcheck/diagnostic underline provider hook.
    private @Nullable Function<DocumentBlock, List<DiagnosticUnderline>> spellCheckProvider;

    /// Whether caret is currently drawn visible during blink cycling.
    private boolean caretVisible = true;
    /// Active one-shot blink scheduler handle (null when idle, unfocused, or reduced-motion).
    private @Nullable DeadlineHandle blinkHandle;
    /// Last painted local caret rectangle for strictly localized blink damage.
    private Rect lastCaretRect = Rect.EMPTY;

    /// Transient inline IME composition overlay (never mutates {@link RichDocument}).
    private @Nullable DocumentBlockLayouter.ActivePreedit activePreedit;

    /// Last click timestamp for double/triple-click detection.
    private long lastClickNanos;
    /// Last click coordinates in editor-local space.
    private @Nullable Point lastClickPoint;
    /// Consecutive click count (`1`, `2`, or `3`).
    private int clickCount;
    /// Whether pointer is currently dragging a text or table-cell selection.
    private boolean draggingSelection;
    /// Initial table cell location captured on pointer down for multi-cell drag detection.
    private @Nullable TableCellHit dragStartTableCell;
    /// Active table column resize drag state.
    private @Nullable ColumnResizeState activeColumnResize;

    /// Monotonic local edit revision paired with {@link TextInputSession}.
    private long editRevision;
    /// Cached count of blocks painted during the most recent frame (exposed for performance tests).
    private int lastPaintedRootBlockCount;
    /// Cached paginated snapshot when {@link RichDocumentViewMode#PAGINATED} is active.
    private @Nullable PaginatedDocument paginatedDoc;
    /// Logical desk gap separating consecutive sheets in paginated mode at 100% zoom.
    static final float PAGE_GAP = 24f;
    /// Paper drop shadow painted behind visible sheets in paginated mode.
    private static final Shadow PAPER_SHADOW = Shadow.outer(0f, 3f, 10f, Color.srgb(0f, 0f, 0f, 0.16f));

    /// Creates a retained editor widget bound to {@code controller}.
    public RichDocumentEditorWidget(RichDocumentEditorController controller) {
        super(BEHAVIOR, SKIN);
        this.controller = Objects.requireNonNull(controller, "controller");
        navigator = new DocumentEditorNavigator(this, layoutCache, hits, verticalScroll);
        this.inputSession = new TextInputSession(this, this::applyEditTransaction);
        focusedValue(UndoGroup.FOCUSED_STACK, controller.undoStack());
    }

    /// Returns the bound editor controller.
    public RichDocumentEditorController controller() {
        return controller;
    }

    /// Current measured viewport shared by hit testing and keyboard navigation.
    Size viewportSize() { return viewportSize; }

    /// Horizontal origin of the continuous document column.
    float columnOriginX() { return columnOriginX; }

    /// Vertical inset of the continuous document column.
    float paddingBlock() { return paddingBlock; }

    /// Returns the paginated snapshot only while that view is active.
    @Nullable PaginatedDocument paginatedLayout() {
        return controller.viewMode().peek() == RichDocumentViewMode.PAGINATED ? paginatedDoc : null;
    }

    /// Configures static read-only state.
    public RichDocumentEditorWidget readOnly(boolean value) {
        checkMutation();
        this.readOnly = value;
        this.readOnlySignal = null;
        if (value) stopCaretBlink(false);
        markDirty(DirtyDomain.SEMANTICS);
        schedulePartialPaint();
        return this;
    }

    /// Binds reactive read-only state.
    public RichDocumentEditorWidget readOnly(ReadableBooleanSignal signal) {
        checkMutation();
        this.readOnlySignal = Objects.requireNonNull(signal, "signal");
        return this;
    }

    /// Reports whether the editor currently rejects mutations.
    public boolean isReadOnly() {
        return readOnlySignal != null ? readOnlySignal.peek() : readOnly;
    }

    /// Sets placeholder text displayed when the document is empty.
    public RichDocumentEditorWidget placeholder(String text) {
        checkMutation();
        this.placeholder = Objects.requireNonNull(text, "text");
        schedulePartialPaint();
        return this;
    }

    /// Sets maximum readable column measure in logical px ({@code Float.POSITIVE_INFINITY} for full-bleed).
    public RichDocumentEditorWidget contentMaxWidth(float width) {
        checkMutation();
        if (!(width > 0f)) throw new IllegalArgumentException("contentMaxWidth must be positive: " + width);
        this.contentMaxWidth = width;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets outer inline and block viewport padding.
    public RichDocumentEditorWidget contentPadding(float inline, float block) {
        checkMutation();
        this.paddingInline = Math.max(0f, inline);
        this.paddingBlock = Math.max(0f, block);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Installs an optional converter for pasting PNG bytes as {@link DocumentBlock.ImageBlock}s.
    public RichDocumentEditorWidget imagePasteHandler(
            @Nullable Function<byte[], @Nullable ImageResourceId> handler) {
        checkMutation();
        this.imagePasteHandler = handler;
        return this;
    }

    /// Installs an optional callback invoked on Ctrl/Cmd+Click over links.
    public RichDocumentEditorWidget onLinkClick(@Nullable Consumer<String> listener) {
        checkMutation();
        this.onLinkClick = listener;
        return this;
    }

    /// Installs an optional spellcheck/diagnostic underline provider.
    public RichDocumentEditorWidget spellCheckOverlay(
            @Nullable Function<DocumentBlock, List<DiagnosticUnderline>> provider) {
        checkMutation();
        this.spellCheckProvider = provider;
        schedulePartialPaint();
        return this;
    }

    /// Returns layout cache hit count from the most recent shaping pass.
    public int lastLayoutCacheHits() {
        return layoutCache.lastPassCacheHits();
    }

    /// Returns count of blocks freshly shaped during the most recent layout pass.
    public int lastLayoutShapedCount() {
        return layoutCache.lastPassShapedCount();
    }

    /// Returns count of root blocks painted during the most recent frame.
    public int lastPaintedRootBlockCount() {
        return lastPaintedRootBlockCount;
    }

    /// Returns whether the caret is currently drawn visible.
    public boolean isCaretVisible() {
        return caretVisible;
    }

    /// Cached hover cursor shape (`TEXT` normally, `RESIZE_EW` over interior table dividers).
    private CursorShape hoverCursor = CursorShape.TEXT;

    /// Requests keyboard focus on this editor via the host focus manager.
    public void requestFocus() {
        if (isMounted()) {
            runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.PROGRAMMATIC);
            if (hasEditorFocus()) {
                resetCaretBlink();
            }
        }
    }

    /// Returns whether this editor currently owns keyboard focus.
    private boolean hasEditorFocus() {
        if (!isMounted()) return false;
        @Nullable var target = runtime().focusManager().currentFocus();
        return target != null && target.widget() == this;
    }

    @Override protected CursorShape pointerCursor(CursorShape fallback) {
        return hoverCursor;
    }

    /// Attaches controller, reactive observers, and dirty listener on mount.
    @Override protected void onMount() {
        super.onMount();
        controller.attachment().attach(this, this);
        controller.session().setDirtyListener(ids -> {
            editRevision++;
            layoutCache.invalidate(ids);
            markDirty(DirtyDomain.LAYOUT);
            schedulePartialPaint();
            resetCaretBlink();
        });
        watchLayoutChange(() -> {
            var doc = controller.document().get();
            controller.searchMatches().get();
            controller.viewMode().get();
            controller.pageSetup().get();
            controller.zoom().get();
            if (readOnlySignal != null) readOnlySignal.get();
            return doc.revision() >= 0L;
        });
        if (readOnlySignal != null) {
            watchSemantics(mountScope(), readOnlySignal::get);
        }
        watchPaintChange(() -> {
            controller.selection().get();
            controller.activeSearchMatchIndex().get();
            return true;
        });
        if (hasEditorFocus()) {
            resetCaretBlink();
        }
    }

    /// Cancels blink timers and detaches controller on unmount.
    @Override protected void onUnmount() {
        stopCaretBlink(false);
        controller.session().setDirtyListener(null);
        controller.attachment().detach(this, mountId());
        super.onUnmount();
    }

    @Override public SemanticRole semanticRole() {
        return SemanticRole.TEXT_FIELD;
    }

    @Override public int semanticFlags(@Nullable PartId part) {
        return isReadOnly() ? SemanticFlag.READ_ONLY.mask() : 0;
    }

    @Override public @Nullable ScrollPosition horizontalScrollPosition() {
        return null;
    }

    @Override public @Nullable ScrollPosition verticalScrollPosition() {
        return verticalScroll;
    }

    @Override public double scrollTranslationY() {
        return verticalScroll.offset();
    }

    @Override public boolean acceptsEdits() {
        return isMounted() && !isReadOnly() && !org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this);
    }

    @Override public boolean hasPreedit() {
        return activePreedit != null && !activePreedit.text().isEmpty();
    }

    @Override public long sessionId() {
        return inputSession.sessionId();
    }

    @Override public long editRevision() {
        return editRevision;
    }

    @Override public IMEInputOptions imeInputOptions() {
        return IMEInputOptions.of(IMEInputMode.TEXT);
    }

    @Override public void focusLost() {
        activePreedit = null;
        stopCaretBlink(false);
        inputSession.restart();
        markDirty(DirtyDomain.LAYOUT);
        schedulePartialPaint();
    }

    @Override public void applyIMEEvent(IMEEvent event) {
        if (!acceptsEdits()) return;
        var session = controller.session();
        var sel = session.selection().peek().clampTo(session.document().peek());
        switch (event.kind()) {
            case START_COMPOSITION -> {
                if (!sel.isCollapsed()) session.deleteSelection();
                var caret = session.selection().peek().focus();
                activePreedit = new DocumentBlockLayouter.ActivePreedit(
                        caret.blockPath(), caret.inlineOffset(), caret.inlineOffset(),
                        event.text(), event.clauses());
                layoutCache.invalidate(Set.of(session.document().peek().blockAt(caret.blockPath()).id()));
                markDirty(DirtyDomain.LAYOUT);
                schedulePartialPaint();
            }
            case UPDATE_PREEDIT -> {
                var base = activePreedit != null ? activePreedit.blockPath() : sel.focus().blockPath();
                int start = activePreedit != null ? activePreedit.startOffset() : sel.focus().inlineOffset();
                if (event.text().isEmpty()) {
                    activePreedit = null;
                } else {
                    activePreedit = new DocumentBlockLayouter.ActivePreedit(
                            base, start, start + event.text().length(), event.text(), event.clauses());
                }
                layoutCache.invalidate(Set.of(session.document().peek().blockAt(base).id()));
                markDirty(DirtyDomain.LAYOUT);
                schedulePartialPaint();
            }
            case COMMIT -> {
                var pre = activePreedit;
                activePreedit = null;
                if (pre != null) {
                    layoutCache.invalidate(Set.of(session.document().peek().blockAt(pre.blockPath()).id()));
                }
                if (!event.text().isEmpty()) {
                    session.insertText(event.text());
                }
                markDirty(DirtyDomain.LAYOUT);
                schedulePartialPaint();
            }
            case CANCEL -> {
                var pre = activePreedit;
                activePreedit = null;
                if (pre != null) {
                    layoutCache.invalidate(Set.of(session.document().peek().blockAt(pre.blockPath()).id()));
                }
                markDirty(DirtyDomain.LAYOUT);
                schedulePartialPaint();
            }
        }
    }

    @Override public EditApplyResult applyTextEdit(TextEditTransaction transaction) {
        return inputSession.apply(transaction);
    }

    /// Commits a validated host {@link TextEditTransaction} into the active leaf block.
    private void applyEditTransaction(TextEditTransaction tx) {
        var session = controller.session();
        var doc = session.document().peek();
        var caret = doc.clampPosition(session.selection().peek().focus());
        var path = caret.blockPath();
        session.apply(builder -> {
            if (tx.replaceStartUTF16() >= 0 && tx.replaceEndUTF16() >= tx.replaceStartUTF16()) {
                builder.setSelection(DocumentSelection.range(
                        new DocumentPosition(path, tx.replaceStartUTF16()),
                        new DocumentPosition(path, tx.replaceEndUTF16())));
            }
            builder.deleteSelection();
            if (!tx.commitText().isEmpty()) builder.insertText(tx.commitText());
            return builder.label("IME Edit").mergeId(-1);
        });
    }

    @Override public void supplySurroundingText(IMEInputCapability ime) {
        // Surrounding-text snapshots are scoped strictly to the active leaf block.
    }

    @Override public IMEAnchor imeAnchor() {
        var local = computeCaretLocalRect();
        if (local.isEmpty()) {
            local = new Rect(columnOriginX, paddingBlock, 2f, 20f);
        }
        var geo = layoutGeometry();
        float tx = geo != null ? geo.logicalBounds().x() : 0f;
        float ty = geo != null ? geo.logicalBounds().y() : 0f;
        var winRect = DocumentBlockPainter.shift(local, tx, ty);
        var orientation = switch (environment().get(Environment.WRITING_MODE)) {
            case VERTICAL_LR -> IMETextOrientation.VERTICAL_LR;
            case VERTICAL_RL -> IMETextOrientation.VERTICAL_RL;
            case HORIZONTAL_TB -> IMETextOrientation.HORIZONTAL;
        };
        return new IMEAnchor(winRect, winRect, orientation);
    }

    @Override protected boolean shouldConsultInputMap(KeyEvent event) {
        return !hasPreedit();
    }

    /// Handles text typing and IME-bypassed navigation keys.
    void onEditorKey(RoutedEventContext<KeyEvent> cx) {
        var ev = cx.event();
        if (ev.action() != KeyAction.DOWN && ev.action() != KeyAction.REPEAT) return;
        if (hasPreedit()) return;
        if (hasEditorFocus()) resetCaretBlink();
        if (ev.modifiersMask() == 0 || (ev.modifiersMask() & ~KeyEvent.SHIFT) == 0) {
            if (ev.text() != null && !ev.text().isEmpty() && !isEditingBlocked()) {
                char ch = ev.text().charAt(0);
                if (ch >= 0x20 && ch != 0x7F) {
                    navigator.resetPreferredInline();
                    controller.session().insertText(ev.text());
                    scrollToSelection();
                    cx.preventDefault();
                }
            }
        }
    }

    /// Measures and lays out root blocks (pageless) or discrete pages (paginated).
    private LayoutMetrics measureSelf(BoxConstraints limits) {
        float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 800f;
        float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 600f;
        var resolved = limits.constrain(new Size(w, h));
        this.viewportSize = resolved;

        var theme = Theme.from(environment());
        var doc = controller.document().peek();
        if (controller.viewMode().peek() == RichDocumentViewMode.PAGINATED) {
            var setup = controller.pageSetup().peek();
            float zoom = controller.zoom().peek();
            this.paginatedDoc = DocumentPaginator.paginate(doc, setup, theme, environment(), activePreedit,
                    runtime().textLayoutEngine());
            float gap = PAGE_GAP * zoom;
            int count = Math.max(1, paginatedDoc.pageCount());
            this.contentHeightPx = count * (setup.pageHeightPx() * zoom + gap) + gap;
            double maxScroll = Math.max(0d, contentHeightPx - resolved.height());
            if (scrollOffsetY > maxScroll) scrollOffsetY = maxScroll;
            this.columnWidth = setup.contentRectPx().width();
            this.columnOriginX = Math.max(0f, (resolved.width() - setup.pageWidthPx() * zoom) * 0.5f)
                    + setup.marginLeftPx() * zoom;
            updateCurrentPageTelemetry();
            return LayoutMetrics.of(resolved.width(), resolved.height());
        }

        this.paginatedDoc = null;
        float innerAvailable = Math.max(24f, resolved.width() - paddingInline * 2f);
        this.columnWidth = Math.min(innerAvailable, contentMaxWidth);
        this.columnOriginX = paddingInline + Math.max(0f, (innerAvailable - columnWidth) * 0.5f);

        layoutCache.useEngine(runtime().textLayoutEngine());
        layoutCache.layoutRootBlocks(doc, columnWidth, theme, environment(), FieldResolver.PAGELESS, activePreedit);

        this.contentHeightPx = layoutCache.totalHeight() + paddingBlock * 2f;
        double maxScroll = Math.max(0d, contentHeightPx - resolved.height());
        if (scrollOffsetY > maxScroll) scrollOffsetY = maxScroll;
        return LayoutMetrics.of(resolved.width(), resolved.height());
    }

    /// Paints only visible blocks (pageless) or visible sheets (paginated) plus overlays and blinking caret.
    private void paintSelf(Canvas canvas, Rect bounds) {
        var theme = Theme.from(environment());
        double scrollY = verticalScroll.offset();
        var doc = controller.document().peek();
        var sel = controller.selection().peek().clampTo(doc);
        var options = new DocumentBlockPainter.PaintOptions(
                doc, sel, controller.searchMatches().peek(), controller.activeSearchMatchIndex().peek(),
                sel.cellRange(), caretVisible && hasEditorFocus() && !isReadOnly(), hasEditorFocus(), spellCheckProvider);

        if (controller.viewMode().peek() == RichDocumentViewMode.PAGINATED && paginatedDoc != null) {
            paintPaginated(canvas, bounds, theme, scrollY, options, paginatedDoc);
        } else {
            canvas.fillRect(bounds, Brush.solid(theme.palette().canvas()));
            var rootBlocks = layoutCache.rootBlocks();
            var extents = layoutCache.extentIndex();
            int painted = 0;
            if (!rootBlocks.isEmpty()) {
                int first = Math.max(0, extents.indexAt(Math.max(0d, scrollY - paddingBlock)));
                double maxDocY = scrollY + bounds.height() - paddingBlock;
                int last = Math.min(rootBlocks.size() - 1, extents.indexAt(Math.max(0d, maxDocY)) + 1);
                for (int i = first; i <= last; i++) {
                    var block = rootBlocks.get(i);
                    float docY = (float) extents.top(i);
                    float screenY = (float) (bounds.y() + paddingBlock + docY - scrollY);
                    DocumentBlockPainter.paintBlock(block, canvas, bounds.x() + columnOriginX, screenY, theme, options);
                    painted++;
                }
            }
            this.lastPaintedRootBlockCount = painted;
        }

        // Draw placeholder text when the document is empty (pageless or paginated).
        if (!placeholder.isEmpty() && isDocumentEffectivelyEmpty(doc)) {
            drawPlaceholder(canvas, bounds, theme, scrollY);
        }

        // Blinking caret drawn strictly inside the active viewport clip.
        if (hasEditorFocus() && !isReadOnly()) {
            var caretRect = computeCaretLocalRect();
            this.lastCaretRect = caretRect;
            if (caretVisible && !caretRect.isEmpty()) {
                canvas.fillRect(DocumentBlockPainter.shift(caretRect, bounds.x(), bounds.y()),
                        Brush.solid(theme.palette().textPrimary()));
            }
        } else {
            this.lastCaretRect = Rect.EMPTY;
        }
    }

    /// Cached placeholder text layout so empty-editor repaints never reshape unnecessarily.
    private @Nullable String cachedPlaceholderText;
    private @Nullable org.glavo.oruto.text.FontFallbackChain cachedPlaceholderFonts;
    private float cachedPlaceholderFontSize = Float.NaN;
    private @Nullable org.glavo.oruto.text.TextLayoutResult cachedPlaceholderLayout;

    /// Reports whether the document has no visible content (single empty paragraph or no blocks).
    private static boolean isDocumentEffectivelyEmpty(RichDocument doc) {
        var blocks = doc.blocks();
        if (blocks.isEmpty()) return true;
        return blocks.size() == 1
                && blocks.getFirst() instanceof DocumentBlock.ParagraphBlock p
                && p.inlines().isEmpty();
    }

    /// Paints the configured placeholder inside the first line of an empty document.
    private void drawPlaceholder(Canvas canvas, Rect bounds, Theme theme, double scrollY) {
        var env = environment();
        if (!env.containsLocal(Environment.FONTS)) return;
        var fonts = env.get(Environment.FONTS);
        float fontSize = theme.fontSize(org.glavo.oruto.theme.ControlSize.M);
        if (!placeholder.equals(cachedPlaceholderText)
                || fonts != cachedPlaceholderFonts
                || Float.compare(fontSize, cachedPlaceholderFontSize) != 0) {
            var style = org.glavo.oruto.text.TextStyle.builder(fonts, fontSize).build();
            var limits = new org.glavo.oruto.text.TextLayoutConstraints(
                    Math.max(24f, columnWidth),
                    env.get(Environment.WRITING_MODE),
                    env.get(Environment.TEXT_DIRECTION),
                    org.glavo.oruto.text.TextAlign.START,
                    0L, 1);
            cachedPlaceholderLayout = runtime().textLayoutEngine()
                    .layout(org.glavo.oruto.text.TextParagraph.of(placeholder, style), limits);
            cachedPlaceholderText = placeholder;
            cachedPlaceholderFonts = fonts;
            cachedPlaceholderFontSize = fontSize;
        }
        @Nullable var layout = cachedPlaceholderLayout;
        if (layout == null) return;
        float topY = controller.viewMode().peek() == RichDocumentViewMode.PAGINATED && paginatedDoc != null
                ? bounds.y() + PAGE_GAP * controller.zoom().peek()
                        + paginatedDoc.setup().marginTopPx() * controller.zoom().peek() - (float) scrollY
                : (float) (bounds.y() + paddingBlock - scrollY);
        canvas.drawGlyphRuns(layout.glyphRuns(), bounds.x() + columnOriginX, topY,
                Brush.solid(theme.palette().textSecondary()));
    }

    /// Renders only physical sheets intersecting the vertical viewport (+1 overscan).
    private void paintPaginated(
            Canvas canvas, Rect bounds, Theme theme, double scrollY,
            DocumentBlockPainter.PaintOptions options, PaginatedDocument paged
    ) {
        canvas.fillRect(bounds, Brush.solid(theme.palette().surfaceSubtle()));
        var setup = paged.setup();
        float zoom = controller.zoom().peek();
        float gap = PAGE_GAP * zoom;
        float pageW = setup.pageWidthPx() * zoom;
        float pageH = setup.pageHeightPx() * zoom;
        float stride = pageH + gap;
        float pageX = bounds.x() + Math.max(gap, (bounds.width() - pageW) * 0.5f);

        int first = Math.max(0, (int) Math.floor((scrollY - gap) / stride) - 1);
        int last = Math.min(paged.pageCount() - 1, (int) Math.floor((scrollY + bounds.height()) / stride) + 1);
        int painted = 0;
        for (int p = first; p <= last; p++) {
            var page = paged.pages().get(p);
            float pageY = (float) (bounds.y() + gap + p * stride - scrollY);
            var paperRect = RoundedRect.of(pageX, pageY, pageW, pageH, 2f);
            canvas.drawShadow(paperRect, PAPER_SHADOW);
            var transform = Affine.translate(pageX, pageY).multiply(Affine.scale(zoom, zoom));
            canvas.withTransform(transform, c -> DocumentPagePainter.paint(page, setup, c, theme, options));
            painted++;
        }
        this.lastPaintedRootBlockCount = painted;
    }

    /// Computes editor-local bounding rectangle of the active caret (or empty rect when hidden/detached).
    Rect computeCaretLocalRect() {
        var doc = controller.document().peek();
        var sel = controller.selection().peek().clampTo(doc);
        var caretPos = sel.focus();
        int offset = caretPos.inlineOffset();
        if (activePreedit != null && Arrays.equals(activePreedit.blockPath(), caretPos.blockPath())) {
            offset = activePreedit.endOffset();
        }
        return hits.caretRect(caretPos.blockPath(), offset);
    }

    /// Handles pointer press, double/triple-click, drag selection, task checkboxes, links, and table column resizing.
    private void onEditorPointer(RoutedEventContext<PointerEvent> cx) {
        var ev = cx.event();
        float lx = cx.localX();
        float ly = cx.localY();
        switch (ev.action()) {
            case MOVE -> {
                if (activeColumnResize != null) {
                    updateColumnResize(lx);
                    cx.preventDefault();
                    return;
                }
                if (draggingSelection) {
                    updateSelectionDrag(lx, ly);
                    cx.preventDefault();
                    return;
                }
                @Nullable var divider = hits.hitTestTableDivider(lx, ly);
                hoverCursor = divider != null ? CursorShape.RESIZE_EW : CursorShape.TEXT;
            }
            case DOWN -> {
                requestFocus();
                resetCaretBlink();
                @Nullable var divider = hits.hitTestTableDivider(lx, ly);
                if (divider != null && !isEditingBlocked()) {
                    activeColumnResize = divider;
                    cx.preventDefault();
                    return;
                }
                if (tryToggleTaskCheckbox(lx, ly)) {
                    cx.preventDefault();
                    return;
                }
                if ((ev.modifiersMask() & environment().get(Environment.PRIMARY_MODIFIER_MASK)) != 0
                        && tryInvokeLink(lx, ly)) {
                    cx.preventDefault();
                    return;
                }
                updateClickCount(lx, ly, ev.timestampNanos());
                @Nullable var pos = hits.hitTestDocument(lx, ly);
                if (pos != null) {
                    navigator.resetPreferredInline();
                    if (clickCount == 2) {
                        navigator.selectWordAt(pos);
                    } else if (clickCount >= 3) {
                        navigator.selectBlockAt(pos.blockPath());
                    } else {
                        boolean extend = (ev.modifiersMask() & KeyEvent.SHIFT) != 0;
                        if (extend) {
                            var anchor = controller.selection().peek().anchor();
                            controller.session().setSelection(DocumentSelection.range(anchor, pos));
                        } else {
                            controller.session().setSelection(DocumentSelection.collapsed(pos));
                        }
                        draggingSelection = true;
                        dragStartTableCell = hits.findTableCellHit(lx, ly);
                    }
                }
                cx.preventDefault();
            }
            case UP -> {
                if (activeColumnResize != null) {
                    var resize = activeColumnResize;
                    activeColumnResize = null;
                    if (!isEditingBlocked() && !resize.liveWeights.equals(resize.initialWeights)) {
                        controller.session().apply(tx -> tx.setColumnWeights(resize.tablePath, resize.liveWeights));
                    }
                    cx.preventDefault();
                }
                draggingSelection = false;
                dragStartTableCell = null;
            }
            case CANCEL -> {
                activeColumnResize = null;
                draggingSelection = false;
                dragStartTableCell = null;
            }
            default -> {}
        }
    }

    /// Updates click streak counter honoring platform double-click timing and distance hints.
    private void updateClickCount(float lx, float ly, long timestampNanos) {
        var hints = environment().get(Environment.INTERACTION_HINTS);
        long maxGap = hints.doubleClickInterval().toNanos();
        float maxDist = hints.mouseDoubleClickDistanceDp();
        if (lastClickPoint != null && timestampNanos - lastClickNanos <= maxGap) {
            float dx = lx - lastClickPoint.x();
            float dy = ly - lastClickPoint.y();
            if (dx * dx + dy * dy <= maxDist * maxDist) {
                clickCount = clickCount >= 3 ? 1 : clickCount + 1;
                lastClickNanos = timestampNanos;
                lastClickPoint = new Point(lx, ly);
                return;
            }
        }
        clickCount = 1;
        lastClickNanos = timestampNanos;
        lastClickPoint = new Point(lx, ly);
    }

    /// Extends text or multi-cell rectangular table selection during pointer drag with edge auto-scroll.
    private void updateSelectionDrag(float lx, float ly) {
        if (ly < AUTO_SCROLL_MARGIN) {
            verticalScroll.scrollBy(-18d);
        } else if (ly > viewportSize.height() - AUTO_SCROLL_MARGIN) {
            verticalScroll.scrollBy(18d);
        }
        @Nullable var currentCell = hits.findTableCellHit(lx, ly);
        if (dragStartTableCell != null && currentCell != null
                && Arrays.equals(dragStartTableCell.tablePath(), currentCell.tablePath())
                && (dragStartTableCell.row() != currentCell.row() || dragStartTableCell.col() != currentCell.col())) {
            var range = new TableCellRange(
                    dragStartTableCell.tablePath(),
                    dragStartTableCell.row(), dragStartTableCell.col(),
                    currentCell.row(), currentCell.col());
            controller.session().setSelection(DocumentSelection.cells(range));
            return;
        }
        @Nullable var hit = hits.hitTestDocument(lx, ly);
        if (hit != null) {
            var anchor = controller.selection().peek().anchor();
            controller.session().setSelection(DocumentSelection.range(anchor, hit));
        }
    }

    /// Live-adjusts adjacent column weights while dragging an interior vertical table divider.
    private void updateColumnResize(float lx) {
        @Nullable var r = activeColumnResize;
        if (r == null) return;
        float weightSum = 0f;
        for (float w : r.initialWeights) weightSum += w;
        float deltaWeight = ((lx - r.startX) / Math.max(1f, r.tableWidth)) * weightSum;
        float left = r.initialWeights.get(r.leftCol) + deltaWeight;
        float right = r.initialWeights.get(r.leftCol + 1) - deltaWeight;
        float minW = weightSum * 0.08f;
        if (left < minW) {
            float diff = minW - left;
            left = minW;
            right -= diff;
        } else if (right < minW) {
            float diff = minW - right;
            right = minW;
            left -= diff;
        }
        if (left < minW || right < minW) return;
        var next = new ArrayList<>(r.initialWeights);
        next.set(r.leftCol, left);
        next.set(r.leftCol + 1, right);
        r.liveWeights = List.copyOf(next);
        // Apply live preview directly on layout cache by invalidating the table block.
        var table = (DocumentBlock.TableBlock) controller.document().peek().blockAt(r.tablePath);
        layoutCache.invalidate(Set.of(table.id()));
        markDirty(DirtyDomain.LAYOUT);
        schedulePartialPaint();
    }

    /// Returns true when user mutations are blocked by read-only mode or a disabled state/ancestor.
    private boolean isEditingBlocked() {
        return isReadOnly() || org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this);
    }

    /// Toggles a task list item's checkbox when clicked directly on its marker box.
    private boolean tryToggleTaskCheckbox(float lx, float ly) {
        if (isEditingBlocked()) return false;
        @Nullable var task = hits.hitTaskCheckbox(lx, ly);
        if (task == null) return false;
        controller.session().apply(tx -> tx.toggleTaskChecked(task.blockPath()));
        return true;
    }

    /// Invokes {@link #onLinkClick} when Ctrl/Cmd-clicking inside a hyperlink span.
    private boolean tryInvokeLink(float lx, float ly) {
        if (onLinkClick == null) return false;
        @Nullable var href = hits.linkAt(lx, ly);
        if (href == null) return false;
        onLinkClick.accept(href);
        return true;
    }

    /// Dispatches formatting, clipboard, find, and undo/redo shortcuts.
    boolean handleShortcut(PhysicalKey key, boolean shift) {
        var session = controller.session();
        boolean blocked = isEditingBlocked();
        return switch (key) {
            case B -> !blocked && applyAndReturn(() -> session.toggleBold());
            case I -> !blocked && applyAndReturn(() -> session.toggleItalic());
            case U -> !blocked && applyAndReturn(() -> session.toggleUnderline());
            case E -> !blocked && applyAndReturn(() -> session.toggleCode());
            case BACKSLASH -> !blocked && applyAndReturn(() -> session.apply(DocumentTransaction::clearMarks));
            case X -> {
                if (blocked) yield false;
                if (shift) yield applyAndReturn(() -> session.toggleStrikethrough());
                yield cutToClipboard();
            }
            case Z -> !blocked && (shift ? session.undoStack().redo() : session.undoStack().undo());
            case Y -> !blocked && session.undoStack().redo();
            case A -> {
                session.selectAll();
                yield true;
            }
            case C -> copyToClipboard();
            case V -> !blocked && pasteFromClipboard(shift);
            case F -> {
                controller.openFind();
                yield true;
            }
            default -> false;
        };
    }

    /// Helper executing a mutation runnable and returning {@code true}.
    private static boolean applyAndReturn(Runnable action) {
        action.run();
        return true;
    }

    /// Handles Enter / Shift+Enter.
    void handleEnter(boolean softBreak) {
        if (isEditingBlocked()) return;
        navigator.resetPreferredInline();
        if (softBreak) controller.session().insertSoftBreak();
        else controller.session().splitBlock();
        scrollToSelection();
    }

    /// Handles Backspace/Delete with requested granularity.
    void handleDelete(boolean forward, EditGranularity granularity) {
        if (isEditingBlocked()) return;
        navigator.resetPreferredInline();
        if (forward) controller.session().deleteForward(granularity);
        else controller.session().deleteBackward(granularity);
        scrollToSelection();
    }

    /// Scrolls vertically so the active caret rectangle sits comfortably inside the viewport.
    public void scrollToSelection() {
        var caret = computeCaretLocalRect();
        if (caret.isEmpty()) return;
        float margin = 20f;
        if (caret.y() < margin) {
            verticalScroll.scrollBy(caret.y() - margin);
            schedulePartialPaint();
        } else if (caret.maxY() > viewportSize.height() - margin) {
            verticalScroll.scrollBy(caret.maxY() - (viewportSize.height() - margin));
            schedulePartialPaint();
        }
    }

    /// Copies the active selection to the host clipboard as lazy HTML and plain text.
    boolean copyToClipboard() {
        if (!environment().containsLocal(Environment.CLIPBOARD)) return false;
        var doc = controller.document().peek();
        var sel = controller.selection().peek().clampTo(doc);
        if (sel.isCollapsed()) return false;
        var transfer = DataTransfer.builder()
                .putLazy(DataTransfer.TEXT_HTML,
                        () -> DocumentHTMLCodec.encodeSelection(doc, sel).getBytes(StandardCharsets.UTF_8))
                .putLazy(DataTransfer.TEXT_PLAIN,
                        () -> doc.extractPlainText(sel).getBytes(StandardCharsets.UTF_8))
                .build();
        environment().get(Environment.CLIPBOARD).write(transfer);
        return true;
    }

    /// Cuts the active selection to the host clipboard and removes it from the document.
    boolean cutToClipboard() {
        if (isEditingBlocked()) return false;
        boolean copied = copyToClipboard();
        if (copied) {
            controller.session().deleteSelection();
        }
        return copied;
    }

    /// Pastes rich HTML, optional PNG image, or plain text from the host clipboard.
    boolean pasteFromClipboard(boolean plainTextOnly) {
        if (isEditingBlocked() || !environment().containsLocal(Environment.CLIPBOARD)) return false;
        var future = environment().get(Environment.CLIPBOARD).readAsync();
        if (future.isDone()) {
            return applyClipboardData(future.getNow(DataTransfer.empty()), plainTextOnly);
        }
        var guard = mountGuard();
        future.thenAcceptAsync(data -> {
            if (guard.isAlive() && !isEditingBlocked()) {
                applyClipboardData(data, plainTextOnly);
            }
        }, environment().get(Environment.UI_EXECUTOR));
        return true;
    }

    /// Applies decoded clipboard data to the active session.
    private boolean applyClipboardData(DataTransfer data, boolean plainTextOnly) {
        if (!plainTextOnly && imagePasteHandler != null && data.hasMime(DataTransfer.IMAGE_PNG)) {
            byte @Nullable [] png = data.getBytes(DataTransfer.IMAGE_PNG);
            if (png != null) {
                @Nullable var imageId = imagePasteHandler.apply(png);
                if (imageId != null) {
                    var block = new DocumentBlock.ImageBlock(DocumentNodeId.next(), imageId,
                            320f, 200f, null, DocumentBlock.ImageBlockAlign.INLINE_CENTER);
                    controller.session().apply(tx -> tx.insertImageBlock(block));
                    return true;
                }
            }
        }
        if (!plainTextOnly && data.hasMime(DataTransfer.TEXT_HTML)) {
            @Nullable String html = data.getHTML();
            if (html != null && !html.isBlank()) {
                var fragment = DocumentHTMLCodec.decodeFragment(html);
                controller.session().apply(tx -> tx.insertFragment(fragment));
                return true;
            }
        }
        @Nullable String text = data.getText();
        if (text != null && !text.isEmpty()) {
            if (plainTextOnly) {
                controller.session().apply(tx -> tx.deleteSelection()
                        .setSelection(controller.session().selection().peek()
                                .clampTo(controller.document().peek())
                                .withStoredMarks(TextMarkStyle.DEFAULT))
                        .insertText(text)
                        .label("Paste Plain Text")
                        .mergeId(-1));
            } else {
                controller.session().insertText(text);
            }
            return true;
        }
        return false;
    }

    /// Resets the caret to visible and schedules a one-shot {@code DeadlineScheduler} blink toggle.
    private void resetCaretBlink() {
        stopCaretBlink(true);
        if (!isMounted() || !hasEditorFocus() || isReadOnly()) return;
        var hints = environment().get(Environment.INTERACTION_HINTS);
        boolean reduced = environment().get(Environment.REDUCED_MOTION);
        var medium = environment().get(Environment.DISPLAY_MEDIUM);
        Duration period = hints.effectiveCaretBlinkInterval(reduced, medium);
        if (!period.isPositive()) {
            // Reduced motion or e-paper: keep solid caret with zero scheduled wakeups.
            return;
        }
        scheduleNextBlink(period);
    }

    /// Schedules the next caret blink toggle via {@code DeadlineScheduler}.
    private void scheduleNextBlink(Duration period) {
        blinkHandle = runtime().deadlines().scheduleAfter(mountScope(), period, () -> {
            blinkHandle = null;
            if (!isMounted() || !hasEditorFocus() || isReadOnly()) return;
            caretVisible = !caretVisible;
            if (!lastCaretRect.isEmpty()) {
                invalidatePaint(lastCaretRect.outset(2f, 2f));
            } else {
                schedulePartialPaint();
            }
            scheduleNextBlink(period);
        });
    }

    /// Cancels any active caret blink deadline and resets visibility state.
    private void stopCaretBlink(boolean visibleAfter) {
        if (blinkHandle != null) {
            blinkHandle.cancel();
            blinkHandle = null;
        }
        if (caretVisible != visibleAfter) {
            caretVisible = visibleAfter;
            if (!lastCaretRect.isEmpty() && isMounted()) {
                invalidatePaint(lastCaretRect.outset(2f, 2f));
            }
        }
    }
}
