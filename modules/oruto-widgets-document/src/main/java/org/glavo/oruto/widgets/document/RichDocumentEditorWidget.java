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
import org.glavo.oruto.core.input.PointerAction;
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
import org.glavo.oruto.spi.ime.IMEEventKind;
import org.glavo.oruto.spi.ime.IMEInputCapability;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.glavo.oruto.spi.ime.IMEInputOptions;
import org.glavo.oruto.spi.ime.IMETextOrientation;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.CaretAffinity;
import org.glavo.oruto.text.TextPosition;
import org.glavo.oruto.text.unicode.GraphemeBreaker;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.document.codec.DocumentHTMLCodec;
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
            if (action == SemanticAction.SET_TEXT && argument instanceof String s && !control.isReadOnly()) {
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
    /// Half-width around table interior vertical gridlines for resize hit testing.
    private static final float RESIZE_HIT_RADIUS = 5f;
    /// Scroll step used by PageUp/PageDown fallback.
    private static final float DEFAULT_PAGE_STEP = 420f;

    /// Bound controller owning document session and search state.
    private final RichDocumentEditorController controller;
    /// Incremental per-block layout cache + Fenwick tree.
    private final DocumentLayoutCache layoutCache = new DocumentLayoutCache();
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
    /// Preserved horizontal X coordinate across consecutive Up/Down navigation steps.
    private float preferredInlineX = Float.NaN;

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
    private static final float PAGE_GAP = 24f;
    /// Paper drop shadow painted behind visible sheets in paginated mode.
    private static final Shadow PAPER_SHADOW = Shadow.outer(0f, 3f, 10f, Color.srgb(0f, 0f, 0f, 0.16f));

    /// Hit result locating a table cell under a pointer.
    private record TableCellHit(int[] tablePath, int row, int col) {}

    /// Active column divider resize session state.
    private static final class ColumnResizeState {
        /// Owning table path.
        final int[] tablePath;
        /// Column index left of the dragged border.
        final int leftCol;
        /// Pointer X where the drag began.
        final float startX;
        /// Total table width in logical px.
        final float tableWidth;
        /// Column weights captured before dragging started.
        final List<Float> initialWeights;
        /// Latest live column weights.
        List<Float> liveWeights;

        /// Starts a resize session.
        ColumnResizeState(int[] tablePath, int leftCol, float startX, float tableWidth, List<Float> initialWeights) {
            this.tablePath = tablePath;
            this.leftCol = leftCol;
            this.startX = startX;
            this.tableWidth = tableWidth;
            this.initialWeights = List.copyOf(initialWeights);
            this.liveWeights = List.copyOf(initialWeights);
        }
    }

    /// Creates a retained editor widget bound to {@code controller}.
    public RichDocumentEditorWidget(RichDocumentEditorController controller) {
        super(BEHAVIOR, SKIN);
        this.controller = Objects.requireNonNull(controller, "controller");
        this.inputSession = new TextInputSession(this, this::applyEditTransaction);
        focusedValue(UndoGroup.FOCUSED_STACK, controller.undoStack());
    }

    /// Returns the bound editor controller.
    public RichDocumentEditorController controller() {
        return controller;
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
        return isMounted() && !isReadOnly() && !isDisabled();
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
            if (ev.text() != null && !ev.text().isEmpty() && !isReadOnly()) {
                char ch = ev.text().charAt(0);
                if (ch >= 0x20 && ch != 0x7F) {
                    preferredInlineX = Float.NaN;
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
            this.paginatedDoc = DocumentPaginator.paginate(doc, setup, theme, environment(), activePreedit);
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
    private Rect computeCaretLocalRect() {
        var doc = controller.document().peek();
        var sel = controller.selection().peek().clampTo(doc);
        var caretPos = sel.focus();
        int offset = caretPos.inlineOffset();
        if (activePreedit != null && Arrays.equals(activePreedit.blockPath(), caretPos.blockPath())) {
            offset = activePreedit.endOffset();
        }
        if (controller.viewMode().peek() == RichDocumentViewMode.PAGINATED && paginatedDoc != null) {
            return computePaginatedCaretRect(caretPos.blockPath(), offset, paginatedDoc);
        }
        @Nullable var located = layoutCache.locate(caretPos.blockPath());
        if (located == null) return Rect.EMPTY;
        double scrollY = verticalScroll.offset();
        if (located.block() instanceof LaidOutBlock.LaidOutText text) {
            int max = text.layout().lines().getLast().endUTF16();
            var metrics = text.layout().caretFor(new TextPosition(Math.clamp(offset, 0, max), CaretAffinity.DOWNSTREAM));
            float x = columnOriginX + located.originX() + text.contentX() + metrics.start().x();
            float y = (float) (paddingBlock + located.originY() + text.contentY() + metrics.start().y() - scrollY);
            float h = Math.max(12f, metrics.end().y() - metrics.start().y());
            return new Rect(x, y, 1.8f, h);
        }
        if (located.block() instanceof LaidOutBlock.LaidOutCode code) {
            int max = code.layout().lines().getLast().endUTF16();
            var metrics = code.layout().caretFor(new TextPosition(Math.clamp(offset, 0, max), CaretAffinity.DOWNSTREAM));
            float x = columnOriginX + located.originX() + code.contentX() + metrics.start().x();
            float y = (float) (paddingBlock + located.originY() + code.contentY() + metrics.start().y() - scrollY);
            float h = Math.max(12f, metrics.end().y() - metrics.start().y());
            return new Rect(x, y, 1.8f, h);
        }
        return Rect.EMPTY;
    }

    /// Handles pointer press, double/triple-click, drag selection, task checkboxes, links, and table column resizing.
    private void onEditorPointer(RoutedEventContext<PointerEvent> cx) {
        var ev = cx.event();
        float lx = ev.x();
        float ly = ev.y();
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
                @Nullable var divider = hitTestTableDivider(lx, ly);
                hoverCursor = divider != null ? CursorShape.RESIZE_EW : CursorShape.TEXT;
            }
            case DOWN -> {
                requestFocus();
                resetCaretBlink();
                @Nullable var divider = hitTestTableDivider(lx, ly);
                if (divider != null && !isReadOnly()) {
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
                var pos = hitTestDocument(lx, ly);
                if (pos != null) {
                    preferredInlineX = Float.NaN;
                    if (clickCount == 2) {
                        selectWordAt(pos);
                    } else if (clickCount >= 3) {
                        selectBlockAt(pos.blockPath());
                    } else {
                        boolean extend = (ev.modifiersMask() & KeyEvent.SHIFT) != 0;
                        if (extend) {
                            var anchor = controller.selection().peek().anchor();
                            controller.session().setSelection(DocumentSelection.range(anchor, pos));
                        } else {
                            controller.session().setSelection(DocumentSelection.collapsed(pos));
                        }
                        draggingSelection = true;
                        dragStartTableCell = findTableCellHit(lx, ly);
                    }
                }
                cx.preventDefault();
            }
            case UP -> {
                if (activeColumnResize != null) {
                    var resize = activeColumnResize;
                    activeColumnResize = null;
                    if (!isReadOnly() && !resize.liveWeights.equals(resize.initialWeights)) {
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
        @Nullable var currentCell = findTableCellHit(lx, ly);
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
        var hit = hitTestDocument(lx, ly);
        if (hit != null) {
            var anchor = controller.selection().peek().anchor();
            controller.session().setSelection(DocumentSelection.range(anchor, hit));
        }
    }

    /// Live-adjusts adjacent column weights while dragging an interior vertical table divider.
    private void updateColumnResize(float lx) {
        var r = activeColumnResize;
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

    /// Maps editor-local pointer coordinates to the closest {@link DocumentPosition}.
    private @Nullable DocumentPosition hitTestDocument(float lx, float ly) {
        if (controller.viewMode().peek() == RichDocumentViewMode.PAGINATED && paginatedDoc != null) {
            return hitTestPaginated(lx, ly, paginatedDoc);
        }
        var rootBlocks = layoutCache.rootBlocks();
        if (rootBlocks.isEmpty()) return null;
        double docY = Math.max(0d, ly - paddingBlock + verticalScroll.offset());
        int rootIdx = Math.clamp(layoutCache.extentIndex().indexAt(docY), 0, rootBlocks.size() - 1);
        float blockTopY = (float) layoutCache.extentIndex().top(rootIdx);
        return hitTestBlock(rootBlocks.get(rootIdx), lx - columnOriginX, (float) docY - blockTopY);
    }

    /// Computes the viewport-local caret rectangle across fragmented paginated sheets.
    private Rect computePaginatedCaretRect(int[] path, int offset, PaginatedDocument paged) {
        var setup = paged.setup();
        float zoom = controller.zoom().peek();
        float gap = PAGE_GAP * zoom;
        float pageW = setup.pageWidthPx() * zoom;
        float pageH = setup.pageHeightPx() * zoom;
        float stride = pageH + gap;
        float pageX = Math.max(gap, (viewportSize.width() - pageW) * 0.5f);
        double scrollY = verticalScroll.offset();

        for (int p = 0; p < paged.pageCount(); p++) {
            float pageY = (float) (gap + p * stride - scrollY);
            for (var frag : paged.pages().get(p).bodyFragments()) {
                @Nullable var local = caretInFragment(frag, path, offset);
                if (local != null) {
                    return new Rect(
                            pageX + local.x() * zoom,
                            pageY + local.y() * zoom,
                            Math.max(1.5f, local.width() * zoom),
                            Math.max(10f, local.height() * zoom));
                }
            }
        }
        return Rect.EMPTY;
    }

    /// Finds a caret rect in page-local coordinates inside {@code frag} when it owns {@code path}/{@code offset}.
    private static @Nullable Rect caretInFragment(PageFragment frag, int[] path, int offset) {
        var r = frag.bounds();
        return switch (frag) {
            case PageFragment.TextFragment tf when Arrays.equals(tf.source().blockPath(), path) -> {
                var layout = tf.source().layout();
                var lines = layout.lines();
                int startChar = lines.get(tf.firstLine()).startUTF16();
                int endChar = lines.get(tf.endLine() - 1).endUTF16();
                boolean lastFrag = tf.endLine() == lines.size();
                if (offset >= startChar && (offset < endChar || (lastFrag && offset <= endChar))) {
                    int clamped = Math.clamp(offset, startChar, endChar);
                    var m = layout.caretFor(new TextPosition(clamped, CaretAffinity.DOWNSTREAM));
                    float shiftY = tf.firstLine() == 0 ? 0f : -lines.get(tf.firstLine()).bounds().y();
                    float x = r.x() + tf.source().contentX() + m.start().x();
                    float y = r.y() + tf.source().contentY() + shiftY + m.start().y();
                    yield new Rect(x, y, 1.8f, Math.max(12f, m.end().y() - m.start().y()));
                }
                yield null;
            }
            case PageFragment.CodeFragment cf when Arrays.equals(cf.source().blockPath(), path) -> {
                var layout = cf.source().layout();
                var lines = layout.lines();
                int startChar = lines.get(cf.firstLine()).startUTF16();
                int endChar = lines.get(cf.endLine() - 1).endUTF16();
                boolean lastFrag = cf.endLine() == lines.size();
                if (offset >= startChar && (offset < endChar || (lastFrag && offset <= endChar))) {
                    var m = layout.caretFor(new TextPosition(Math.clamp(offset, startChar, endChar), CaretAffinity.DOWNSTREAM));
                    float topY = lines.get(cf.firstLine()).bounds().y();
                    yield new Rect(r.x() + cf.source().contentX() + m.start().x(),
                            r.y() + cf.source().contentY() - topY + m.start().y(),
                            1.8f, Math.max(12f, m.end().y() - m.start().y()));
                }
                yield null;
            }
            case PageFragment.TableFragment tb -> {
                var table = tb.source();
                float cursorY = r.y();
                if (tb.repeatHeaderRow() && tb.firstRow() > 0 && table.rowH().length > 0) cursorY += table.rowH()[0];
                float bodyShift = tb.firstRow() < table.rowY().length ? -table.rowY()[tb.firstRow()] : 0f;
                for (var cell : table.cells()) {
                    if (cell.row() < tb.firstRow() || cell.row() >= tb.endRow()) continue;
                    for (int bi = 0; bi < cell.blocks().size(); bi++) {
                        var child = cell.blocks().get(bi);
                        if (Arrays.equals(child.blockPath(), path) && child instanceof LaidOutBlock.LaidOutText ct) {
                            int max = ct.layout().lines().getLast().endUTF16();
                            var m = ct.layout().caretFor(new TextPosition(Math.clamp(offset, 0, max), CaretAffinity.DOWNSTREAM));
                            yield new Rect(
                                    r.x() + cell.rect().x() + DocumentBlockLayouter.CELL_PAD_X + ct.contentX() + m.start().x(),
                                    cursorY + bodyShift + cell.rect().y() + cell.blockY()[bi] + ct.contentY() + m.start().y(),
                                    1.8f, Math.max(12f, m.end().y() - m.start().y()));
                        }
                    }
                }
                yield null;
            }
            case PageFragment.BlockquoteFragment qf -> {
                for (var child : qf.children()) {
                    var hit = caretInFragment(child, path, offset);
                    if (hit != null) yield hit;
                }
                yield null;
            }
            default -> null;
        };
    }

    /// Maps editor-local pointer coordinates onto the closest {@link DocumentPosition} across paginated sheets.
    private @Nullable DocumentPosition hitTestPaginated(float lx, float ly, PaginatedDocument paged) {
        var setup = paged.setup();
        float zoom = controller.zoom().peek();
        float gap = PAGE_GAP * zoom;
        float pageW = setup.pageWidthPx() * zoom;
        float pageH = setup.pageHeightPx() * zoom;
        float stride = pageH + gap;
        float pageX = Math.max(gap, (viewportSize.width() - pageW) * 0.5f);
        double docY = Math.max(0d, ly + verticalScroll.offset() - gap);
        int pageIdx = Math.clamp((int) Math.floor(docY / stride), 0, paged.pageCount() - 1);
        float px = (lx - pageX) / zoom;
        float py = (float) ((docY - pageIdx * stride) / zoom);

        var body = paged.pages().get(pageIdx).bodyFragments();
        @Nullable PageFragment best = null;
        float bestDist = Float.POSITIVE_INFINITY;
        for (var frag : body) {
            if (frag instanceof PageFragment.ImageFragment || frag instanceof PageFragment.RuleFragment) continue;
            var r = frag.bounds();
            float dist = py < r.y() ? r.y() - py : py > r.maxY() ? py - r.maxY() : 0f;
            if (dist < bestDist) {
                bestDist = dist;
                best = frag;
            }
        }
        return best == null ? null : hitTestFragment(best, px, py);
    }

    /// Hit-tests one {@link PageFragment} using page-local coordinates.
    private static @Nullable DocumentPosition hitTestFragment(PageFragment frag, float px, float py) {
        var r = frag.bounds();
        return switch (frag) {
            case PageFragment.TextFragment tf -> {
                var layout = tf.source().layout();
                float shiftY = tf.firstLine() == 0 ? 0f : -layout.lines().get(tf.firstLine()).bounds().y();
                float relY = py - (r.y() + tf.source().contentY() + shiftY);
                float minY = layout.lines().get(tf.firstLine()).bounds().y();
                float maxY = layout.lines().get(tf.endLine() - 1).bounds().maxY() - 0.5f;
                var hit = layout.hitTest(px - (r.x() + tf.source().contentX()), Math.clamp(relY, minY, maxY));
                yield new DocumentPosition(tf.source().blockPath(), hit.utf16Offset());
            }
            case PageFragment.CodeFragment cf -> {
                var layout = cf.source().layout();
                float topY = layout.lines().get(cf.firstLine()).bounds().y();
                float relY = py - (r.y() + cf.source().contentY() - topY);
                var hit = layout.hitTest(px - (r.x() + cf.source().contentX()), relY);
                yield new DocumentPosition(cf.source().blockPath(), hit.utf16Offset());
            }
            case PageFragment.TableFragment tb -> {
                var table = tb.source();
                float cursorY = r.y();
                if (tb.repeatHeaderRow() && tb.firstRow() > 0 && table.rowH().length > 0) cursorY += table.rowH()[0];
                float bodyShift = tb.firstRow() < table.rowY().length ? -table.rowY()[tb.firstRow()] : 0f;
                for (var cell : table.cells()) {
                    if (cell.row() < tb.firstRow() || cell.row() >= tb.endRow()) continue;
                    var rect = DocumentBlockPainter.shift(cell.rect(), r.x(), cursorY + bodyShift);
                    if (rect.contains(px, py) && !cell.blocks().isEmpty()) {
                        yield hitTestBlock(cell.blocks().getFirst(),
                                px - rect.x() - DocumentBlockLayouter.CELL_PAD_X,
                                py - rect.y() - cell.blockY()[0]);
                    }
                }
                yield null;
            }
            case PageFragment.BlockquoteFragment qf -> {
                for (var child : qf.children()) {
                    var hit = hitTestFragment(child, px, py);
                    if (hit != null) yield hit;
                }
                yield null;
            }
            default -> null;
        };
    }

    /// Recursively hit-tests a laid-out block tree.
    private static @Nullable DocumentPosition hitTestBlock(LaidOutBlock block, float bx, float by) {
        return switch (block) {
            case LaidOutBlock.LaidOutText text -> {
                var pos = text.layout().hitTest(bx - text.contentX(), by - text.contentY());
                yield new DocumentPosition(text.blockPath(), pos.utf16Offset());
            }
            case LaidOutBlock.LaidOutCode code -> {
                var pos = code.layout().hitTest(bx - code.contentX(), by - code.contentY());
                yield new DocumentPosition(code.blockPath(), pos.utf16Offset());
            }
            case LaidOutBlock.LaidOutBlockquote quote -> {
                int best = 0;
                for (int i = 0; i < quote.children().size(); i++) {
                    if (by >= quote.childY()[i]) best = i;
                }
                yield hitTestBlock(quote.children().get(best), bx - quote.indentX(), by - quote.childY()[best]);
            }
            case LaidOutBlock.LaidOutTable table -> {
                for (var cell : table.cells()) {
                    if (cell.rect().contains(bx, by)) {
                        int best = 0;
                        float localY = by - cell.rect().y();
                        for (int bi = 0; bi < cell.blocks().size(); bi++) {
                            if (localY >= cell.blockY()[bi]) best = bi;
                        }
                        yield hitTestBlock(cell.blocks().get(best),
                                bx - cell.rect().x() - DocumentBlockLayouter.CELL_PAD_X,
                                localY - cell.blockY()[best]);
                    }
                }
                yield null;
            }
            default -> null;
        };
    }

    /// Checks whether {@code (lx, ly)} falls on a table interior column divider line.
    private @Nullable ColumnResizeState hitTestTableDivider(float lx, float ly) {
        var rootBlocks = layoutCache.rootBlocks();
        if (rootBlocks.isEmpty()) return null;
        double docY = ly - paddingBlock + verticalScroll.offset();
        int idx = Math.clamp(layoutCache.extentIndex().indexAt(Math.max(0d, docY)), 0, rootBlocks.size() - 1);
        var root = rootBlocks.get(idx);
        if (root instanceof LaidOutBlock.LaidOutTable table) {
            float top = (float) layoutCache.extentIndex().top(idx);
            if (docY >= top && docY <= top + table.height()) {
                float relX = lx - columnOriginX;
                for (int c = 0; c < table.colX().length - 1; c++) {
                    float edge = table.colX()[c] + table.colW()[c];
                    if (Math.abs(relX - edge) <= RESIZE_HIT_RADIUS) {
                        return new ColumnResizeState(table.blockPath(), c, lx, table.width(), table.block().columnWeights());
                    }
                }
            }
        }
        return null;
    }

    /// Finds the table cell enclosing editor-local {@code (lx, ly)}, if any.
    private @Nullable TableCellHit findTableCellHit(float lx, float ly) {
        var rootBlocks = layoutCache.rootBlocks();
        if (rootBlocks.isEmpty()) return null;
        double docY = ly - paddingBlock + verticalScroll.offset();
        int idx = Math.clamp(layoutCache.extentIndex().indexAt(Math.max(0d, docY)), 0, rootBlocks.size() - 1);
        var root = rootBlocks.get(idx);
        if (root instanceof LaidOutBlock.LaidOutTable table) {
            float relX = lx - columnOriginX;
            float relY = (float) docY - (float) layoutCache.extentIndex().top(idx);
            for (var cell : table.cells()) {
                if (cell.rect().contains(relX, relY)) {
                    return new TableCellHit(table.blockPath(), cell.row(), cell.col());
                }
            }
        }
        return null;
    }

    /// Toggles a task list item's checkbox when clicked directly on its marker box.
    private boolean tryToggleTaskCheckbox(float lx, float ly) {
        if (isReadOnly()) return false;
        var rootBlocks = layoutCache.rootBlocks();
        if (rootBlocks.isEmpty()) return false;
        double docY = ly - paddingBlock + verticalScroll.offset();
        int idx = Math.clamp(layoutCache.extentIndex().indexAt(Math.max(0d, docY)), 0, rootBlocks.size() - 1);
        if (rootBlocks.get(idx) instanceof LaidOutBlock.LaidOutText text
                && text.marker() != null && text.marker().kind() == DocumentBlock.ListKind.TASK) {
            float bx = lx - columnOriginX;
            float by = (float) docY - (float) layoutCache.extentIndex().top(idx);
            if (text.marker().checkboxRect().outset(3f, 3f).contains(bx, by)) {
                controller.session().apply(tx -> tx.toggleTaskChecked(text.blockPath()));
                return true;
            }
        }
        return false;
    }

    /// Invokes {@link #onLinkClick} when Ctrl/Cmd-clicking inside a hyperlink span.
    private boolean tryInvokeLink(float lx, float ly) {
        if (onLinkClick == null) return false;
        var hit = hitTestDocument(lx, ly);
        if (hit == null) return false;
        @Nullable var located = layoutCache.locate(hit.blockPath());
        if (located != null && located.block() instanceof LaidOutBlock.LaidOutText text) {
            for (var link : text.links()) {
                if (hit.inlineOffset() >= link.startUTF16() && hit.inlineOffset() <= link.endUTF16()) {
                    onLinkClick.accept(link.href());
                    return true;
                }
            }
        }
        return false;
    }

    /// Selects the word surrounding {@code pos}.
    private void selectWordAt(DocumentPosition pos) {
        var doc = controller.document().peek();
        String text = RichDocument.blockPlainText(doc.blockAt(pos.blockPath()));
        int start = DocumentTransaction.previousWordBoundary(text, pos.inlineOffset());
        int end = DocumentTransaction.nextWordBoundary(text, pos.inlineOffset());
        controller.session().setSelection(DocumentSelection.range(
                new DocumentPosition(pos.blockPath(), start),
                new DocumentPosition(pos.blockPath(), end)));
    }

    /// Selects the entire leaf block addressed by {@code path}.
    private void selectBlockAt(int[] path) {
        int len = controller.document().peek().blockInlineLength(path);
        controller.session().setSelection(DocumentSelection.range(
                new DocumentPosition(path, 0),
                new DocumentPosition(path, len)));
    }

    /// Dispatches formatting, clipboard, find, and undo/redo shortcuts.
    boolean handleShortcut(PhysicalKey key, boolean shift) {
        var session = controller.session();
        return switch (key) {
            case B -> !isReadOnly() && applyAndReturn(() -> session.toggleBold());
            case I -> !isReadOnly() && applyAndReturn(() -> session.toggleItalic());
            case U -> !isReadOnly() && applyAndReturn(() -> session.toggleUnderline());
            case E -> !isReadOnly() && applyAndReturn(() -> session.toggleCode());
            case BACKSLASH -> !isReadOnly() && applyAndReturn(() -> session.apply(DocumentTransaction::clearMarks));
            case X -> {
                if (isReadOnly()) yield false;
                if (shift) yield applyAndReturn(() -> session.toggleStrikethrough());
                yield cutToClipboard();
            }
            case Z -> !isReadOnly() && (shift ? session.undoStack().redo() : session.undoStack().undo());
            case Y -> !isReadOnly() && session.undoStack().redo();
            case A -> {
                session.selectAll();
                yield true;
            }
            case C -> copyToClipboard();
            case V -> !isReadOnly() && pasteFromClipboard(shift);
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

    /// Moves caret horizontally by grapheme or word, crossing block boundaries naturally.
    void moveHorizontal(boolean forward, boolean word, boolean extend) {
        preferredInlineX = Float.NaN;
        var session = controller.session();
        var doc = session.document().peek();
        var sel = session.selection().peek().clampTo(doc);
        var focus = sel.focus();
        int[] path = focus.blockPath();
        String text = RichDocument.blockPlainText(doc.blockAt(path));
        int nextOffset;
        if (forward) {
            if (focus.inlineOffset() < text.length()) {
                nextOffset = word ? DocumentTransaction.nextWordBoundary(text, focus.inlineOffset())
                        : GraphemeBreaker.nextBoundary(text, focus.inlineOffset());
                setCaret(new DocumentPosition(path, nextOffset), extend);
            } else {
                var paths = doc.linearEditablePaths();
                int idx = doc.editablePathIndex(path);
                if (idx >= 0 && idx + 1 < paths.size()) {
                    setCaret(new DocumentPosition(paths.get(idx + 1), 0), extend);
                }
            }
        } else {
            if (focus.inlineOffset() > 0) {
                nextOffset = word ? DocumentTransaction.previousWordBoundary(text, focus.inlineOffset())
                        : GraphemeBreaker.previousBoundary(text, focus.inlineOffset());
                setCaret(new DocumentPosition(path, nextOffset), extend);
            } else {
                var paths = doc.linearEditablePaths();
                int idx = doc.editablePathIndex(path);
                if (idx > 0) {
                    int[] prevPath = paths.get(idx - 1);
                    setCaret(new DocumentPosition(prevPath, doc.blockInlineLength(prevPath)), extend);
                }
            }
        }
        scrollToSelection();
    }

    /// Finds the previous or next editable line/position across page fragments preserving {@code targetX}.
    private @Nullable DocumentPosition findAdjacentPaginatedPosition(
            DocumentPosition current, boolean down, float targetX, PaginatedDocument paged
    ) {
        var setup = paged.setup();
        float zoom = controller.zoom().peek();
        float gap = PAGE_GAP * zoom;
        float pageW = setup.pageWidthPx() * zoom;
        float pageX = Math.max(gap, (viewportSize.width() - pageW) * 0.5f);
        float px = (targetX - pageX) / zoom;

        var doc = controller.document().peek();
        var paths = doc.linearEditablePaths();
        int idx = doc.editablePathIndex(current.blockPath());
        int targetIdx = down ? idx + 1 : idx - 1;
        if (targetIdx < 0 || targetIdx >= paths.size()) return null;
        int[] targetPath = paths.get(targetIdx);
        for (int p = 0; p < paged.pageCount(); p++) {
            var frags = paged.pages().get(p).bodyFragments();
            int start = down ? 0 : frags.size() - 1;
            int step = down ? 1 : -1;
            for (int i = start; i >= 0 && i < frags.size(); i += step) {
                var frag = frags.get(i);
                if (frag instanceof PageFragment.TextFragment tf
                        && Arrays.equals(tf.source().blockPath(), targetPath)) {
                    var layout = tf.source().layout();
                    var line = down ? layout.lines().get(tf.firstLine()) : layout.lines().get(tf.endLine() - 1);
                    float localX = px - (frag.bounds().x() + tf.source().contentX());
                    var hit = layout.hitTest(localX, line.bounds().centerY());
                    return new DocumentPosition(targetPath, hit.utf16Offset());
                }
            }
        }
        return new DocumentPosition(targetPath, down ? 0 : doc.blockInlineLength(targetPath));
    }

    /// Moves caret vertically across lines, blocks, and page boundaries preserving {@link #preferredInlineX}.
    void moveVertical(boolean down, boolean extend) {
        var doc = controller.document().peek();
        var sel = controller.selection().peek().clampTo(doc);
        var focus = sel.focus();
        var caretLocal = computeCaretLocalRect();
        float targetX = Float.isNaN(preferredInlineX) ? caretLocal.x() : preferredInlineX;
        preferredInlineX = targetX;

        if (controller.viewMode().peek() == RichDocumentViewMode.PAGINATED && paginatedDoc != null) {
            float probeY = down ? caretLocal.maxY() + 6f : caretLocal.y() - 6f;
            var hit = hitTestPaginated(targetX, probeY, paginatedDoc);
            if (hit != null && !hit.equals(focus)) {
                setCaret(hit, extend);
                scrollToSelection();
                return;
            }
            // Cross page boundaries cleanly even across large blank margins or sparse pages.
            var adjacent = findAdjacentPaginatedPosition(focus, down, targetX, paginatedDoc);
            if (adjacent != null) {
                setCaret(adjacent, extend);
                scrollToSelection();
            }
            return;
        }

        @Nullable var located = layoutCache.locate(focus.blockPath());
        if (located == null) return;

        if (located.block() instanceof LaidOutBlock.LaidOutText text) {
            var layout = text.layout();
            var lines = layout.lines();
            int curLine = layout.caretFor(new TextPosition(Math.clamp(focus.inlineOffset(), 0,
                    lines.getLast().endUTF16()), CaretAffinity.DOWNSTREAM)).lineIndex();
            int nextLine = down ? curLine + 1 : curLine - 1;
            if (nextLine >= 0 && nextLine < lines.size()) {
                float localX = targetX - columnOriginX - located.originX() - text.contentX();
                var hit = layout.hitTest(localX, lines.get(nextLine).bounds().centerY());
                setCaret(new DocumentPosition(focus.blockPath(), hit.utf16Offset()), extend);
                scrollToSelection();
                return;
            }
        }
        // Step across block boundary preserving preferredInlineX.
        var paths = doc.linearEditablePaths();
        int idx = doc.editablePathIndex(focus.blockPath());
        int targetIdx = down ? idx + 1 : idx - 1;
        if (targetIdx >= 0 && targetIdx < paths.size()) {
            int[] nextPath = paths.get(targetIdx);
            @Nullable var nextLoc = layoutCache.locate(nextPath);
            if (nextLoc != null && nextLoc.block() instanceof LaidOutBlock.LaidOutText nt) {
                var line = down ? nt.layout().lines().getFirst() : nt.layout().lines().getLast();
                float localX = targetX - columnOriginX - nextLoc.originX() - nt.contentX();
                var hit = nt.layout().hitTest(localX, line.bounds().centerY());
                setCaret(new DocumentPosition(nextPath, hit.utf16Offset()), extend);
            } else {
                setCaret(new DocumentPosition(nextPath, down ? 0 : doc.blockInlineLength(nextPath)), extend);
            }
        }
        scrollToSelection();
    }

    /// Moves caret to start or end of the owning block.
    void moveBlockEdge(boolean end, boolean extend) {
        preferredInlineX = Float.NaN;
        var doc = controller.document().peek();
        var path = controller.selection().peek().focus().blockPath();
        setCaret(new DocumentPosition(path, end ? doc.blockInlineLength(path) : 0), extend);
        scrollToSelection();
    }

    /// Moves caret to document start or end.
    void moveDocumentEdge(boolean end, boolean extend) {
        preferredInlineX = Float.NaN;
        var doc = controller.document().peek();
        var paths = doc.linearEditablePaths();
        if (paths.isEmpty()) return;
        int[] target = end ? paths.getLast() : paths.getFirst();
        setCaret(new DocumentPosition(target, end ? doc.blockInlineLength(target) : 0), extend);
        scrollToSelection();
    }

    /// Moves caret by one approximate viewport height.
    void movePage(boolean down, boolean extend) {
        float step = Math.max(120f, viewportSize.height() > 0f ? viewportSize.height() - 48f : DEFAULT_PAGE_STEP);
        var caret = computeCaretLocalRect();
        float x = Float.isNaN(preferredInlineX) ? caret.x() : preferredInlineX;
        float targetY = caret.centerY() + (down ? step : -step);
        verticalScroll.scrollBy(down ? step : -step);
        var hit = hitTestDocument(x, targetY);
        if (hit != null) setCaret(hit, extend);
    }

    /// Updates caret or selection range cleanly.
    private void setCaret(DocumentPosition next, boolean extend) {
        var session = controller.session();
        if (extend) {
            var anchor = session.selection().peek().anchor();
            session.setSelection(DocumentSelection.range(anchor, next));
        } else {
            session.setSelection(DocumentSelection.collapsed(next));
        }
    }

    /// Handles Enter / Shift+Enter.
    void handleEnter(boolean softBreak) {
        if (isReadOnly()) return;
        preferredInlineX = Float.NaN;
        if (softBreak) controller.session().insertSoftBreak();
        else controller.session().splitBlock();
        scrollToSelection();
    }

    /// Handles Tab / Shift+Tab for table cell stepping (auto-appending row at table end), list indentation, or literal tab.
    void handleTab(boolean shift) {
        if (isReadOnly()) return;
        var session = controller.session();
        var doc = session.document().peek();
        var path = session.selection().peek().focus().blockPath();
        // Table cell navigation.
        if (path.length >= 4) {
            int[] tablePath = Arrays.copyOf(path, path.length - 3);
            if (isTableAt(doc, tablePath)) {
                var table = (DocumentBlock.TableBlock) doc.blockAt(tablePath);
                int r = path[tablePath.length];
                int c = path[tablePath.length + 1];
                if (!shift) {
                    if (c + 1 < table.rows().get(r).cells().size()) {
                        session.setSelection(DocumentSelection.collapsed(
                                new DocumentPosition(RichDocument.append(tablePath, r, c + 1, 0), 0)));
                    } else if (r + 1 < table.rows().size()) {
                        session.setSelection(DocumentSelection.collapsed(
                                new DocumentPosition(RichDocument.append(tablePath, r + 1, 0, 0), 0)));
                    } else {
                        // Append a new row when tabbing past the final table cell.
                        session.apply(tx -> tx.insertRow(false));
                    }
                } else {
                    if (c > 0) {
                        session.setSelection(DocumentSelection.collapsed(
                                new DocumentPosition(RichDocument.append(tablePath, r, c - 1, 0), 0)));
                    } else if (r > 0) {
                        int prevCols = table.rows().get(r - 1).cells().size();
                        session.setSelection(DocumentSelection.collapsed(
                                new DocumentPosition(RichDocument.append(tablePath, r - 1, prevCols - 1, 0), 0)));
                    }
                }
                scrollToSelection();
                return;
            }
        }
        // List indentation.
        if (doc.blockAt(path) instanceof DocumentBlock.ListItemBlock) {
            session.apply(shift ? DocumentTransaction::outdentList : DocumentTransaction::indentList);
            return;
        }
        if (!shift) {
            session.insertText("\t");
        }
    }

    /// Checks whether {@code path} addresses a {@link DocumentBlock.TableBlock}.
    private static boolean isTableAt(RichDocument doc, int[] path) {
        if (path.length == 0) return false;
        try {
            return doc.blockAt(path) instanceof DocumentBlock.TableBlock;
        } catch (IndexOutOfBoundsException | IllegalArgumentException _) {
            return false;
        }
    }

    /// Handles Backspace/Delete with requested granularity.
    void handleDelete(boolean forward, EditGranularity granularity) {
        if (isReadOnly()) return;
        preferredInlineX = Float.NaN;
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
        if (isReadOnly()) return false;
        boolean copied = copyToClipboard();
        if (copied) {
            controller.session().deleteSelection();
        }
        return copied;
    }

    /// Pastes rich HTML, optional PNG image, or plain text from the host clipboard.
    boolean pasteFromClipboard(boolean plainTextOnly) {
        if (isReadOnly() || !environment().containsLocal(Environment.CLIPBOARD)) return false;
        var future = environment().get(Environment.CLIPBOARD).readAsync();
        if (future.isDone()) {
            return applyClipboardData(future.getNow(DataTransfer.empty()), plainTextOnly);
        }
        var guard = mountGuard();
        future.thenAcceptAsync(data -> {
            if (guard.isAlive() && !isReadOnly()) {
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
