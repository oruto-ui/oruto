package org.glavo.oruto.terminal;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.ShortcutOverrideEvent;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.scroll.*;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.ime.IMEAnchor;
import org.glavo.oruto.spi.ime.IMEEvent;
import org.glavo.oruto.spi.ime.IMEEventKind;
import org.glavo.oruto.spi.ime.IMETextOrientation;
import org.glavo.oruto.text.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/// A focusable terminal surface with independent scrollback, selection and an IME connection.
/// A session may have one attached view at a time.
@NotNullByDefault
public final class TerminalWidget extends Control<TerminalWidget, TerminalViewBehavior>
        implements TextInputClient, ScrollableViewport {
    /// Interactive grid containing the current viewport.
    public static final PartId CANVAS = PartId.of("canvas");
    /// Scrollback thumb track.
    public static final PartId SCROLLBAR = PartId.of("scrollbar");

    /// Shared background parser and transport.
    private final TerminalSession session;
    /// Whether this mount owns the session's lifetime.
    private boolean owned;
    /// Explicit scheme, or the current environment preference.
    private @Nullable TerminalColorScheme scheme;
    /// Requested terminal family.
    private String family = "monospace";
    /// Em size in logical units.
    private float fontSize = 13;
    /// Caller-approved handler. The control never opens an untrusted URI automatically.
    private @Nullable Consumer<String> link;
    /// Duration of a cursor half-cycle.
    private long blinkNanos = 500_000_000L;
    /// Stable cursor channel across ordinary repaints.
    final long cursorSlot = CompositionSlot.allocate().id();
    /// Shaped grid pitch in logical units.
    private float cellWidth = 8, cellHeight = 16;
    /// Normal and bold glyph runs for the active font and density.
    private final HashMap<String, TextLayoutResult> plain = new HashMap<>(), heavy = new HashMap<>();
    /// Most recently presented viewport.
    private TerminalSnapshot snapshot;
    /// Scroll offset measured from the oldest retained row.
    private double offset;
    /// Current scrollback travel.
    private double maximum;
    /// Whether new output should pull this viewport to the bottom.
    private boolean follow = true;
    /// Live scroll metrics for viewport navigation.
    private final AxisScrollPosition vertical;
    /// Centralized wheel, touch and kinetic motion.
    private final ScrollDriver driver;
    /// Selection endpoints use inclusive absolute row numbers.
    private long startRow, endRow;
    /// Selection endpoints use inclusive cell columns.
    private int startCol, endCol;
    /// Whether the selection spans text, possibly just one cell.
    private boolean selected;
    /// Whether selection boundaries apply independently to every row.
    private boolean rectangular;
    /// Scoped connection for asynchronous host composition events.
    private final TextInputSession input = new TextInputSession(this, this::apply);
    /// Current text transaction version.
    private long revision;
    /// Local input method overlay. Only confirmed text is sent to the transport.
    private String preedit = "";

    /// Binds a session without assuming ownership.
    @SuppressWarnings("this-escape")
    private TerminalWidget(TerminalSession session) {
        super(new TerminalViewBehavior(), new TerminalViewSkin());
        this.session = Objects.requireNonNull(session);
        snapshot = session.snapshot();
        vertical = new AxisScrollPosition(ScrollAxis.VERTICAL, () -> offset, () -> 0, () -> maximum,
                () -> snapshot.rows() * cellHeight, () -> maximum + snapshot.rows() * cellHeight, this::seek);
        onPointer(EventPhase.AT_TARGET, cx -> behavior().wheel(this, cx));
        driver = new ScrollDriver(this, DirtyDomain.PAINT, () -> 0, id -> behavior().captured(id),
                () -> ScrollSnapPolicy.NONE, () -> ScrollSnapPolicy.NONE, () -> false, (x, y) -> scroll(y));
        vertical.bindDriver(driver::overscrollY, (target, time) -> driver.animateTo(ScrollAxis.VERTICAL, target, time));
        onFocus(event -> session.sendFocus(true));
        onBlur(event -> session.sendFocus(false));
        onShortcutOverride(this::handleShortcutOverride);
    }

    /// Preempts window-scoped shortcuts for terminal control chords when this terminal is focused.
    private void handleShortcutOverride(ShortcutOverrideEvent override) {
        if (!session.running().peek()) return;
        KeyEvent event = override.keyEvent();
        if (event.action() != KeyAction.DOWN) return;
        int mods = event.modifiersMask();
        boolean ctrlOnly = (mods & KeyEvent.CTRL) != 0 && (mods & (KeyEvent.ALT | KeyEvent.META)) == 0;
        PhysicalKey key = event.physicalKey();
        if (ctrlOnly) {
            boolean shift = (mods & KeyEvent.SHIFT) != 0;
            if (key == PhysicalKey.C && !shift && !selected) {
                override.acceptOverride();
                return;
            }
            if (key == PhysicalKey.D || key == PhysicalKey.Z || key == PhysicalKey.L || key == PhysicalKey.R) {
                override.acceptOverride();
                return;
            }
        }
        if (key == PhysicalKey.ESCAPE && (mods & (KeyEvent.ALT | KeyEvent.META)) == 0) {
            override.acceptOverride();
        }
    }

    /// Creates a borrowed view. Call [#owned(boolean)] to close the terminal when this view leaves the tree.
    public static TerminalWidget of(TerminalSession session) { return new TerminalWidget(session); }

    /// Active guest connection.
    public TerminalSession session() { return session; }

    /// Changes whether detachment closes the terminal.
    public TerminalWidget owned(boolean value) {
        checkMutation();
        owned = value;
        return this;
    }

    /// Selects the palette and reports scheme changes to subscribed applications.
    public TerminalWidget colorScheme(TerminalColorScheme value) {
        checkMutation();
        scheme = Objects.requireNonNull(value);
        if (isMounted()) session.colorScheme(value);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Resolves the explicit palette or the environment's appearance.
    public TerminalColorScheme colorScheme() {
        if (scheme != null) return scheme;
        if (environment().get(Environment.HIGH_CONTRAST)) return TerminalColorScheme.HIGH_CONTRAST;
        return environment().get(Environment.SYSTEM_APPEARANCE).colorScheme() == ColorScheme.LIGHT
                ? TerminalColorScheme.LIGHT : TerminalColorScheme.DARK;
    }

    /// Requests a family from the mounted font collection.
    public TerminalWidget fontFamily(String value) {
        checkMutation();
        if (value.isBlank()) throw new IllegalArgumentException("Empty font family");
        family = value;
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Requested font family.
    public String fontFamily() { return family; }

    /// Sets a finite, positive terminal em size.
    public TerminalWidget fontSize(float size) {
        checkMutation();
        if (!(size > 0 && Float.isFinite(size))) throw new IllegalArgumentException("Invalid terminal font size");
        fontSize = size;
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Terminal em size in logical units.
    public float fontSize() { return fontSize; }

    /// Restricts guest OSC 52 access independently of local copy and paste.
    public TerminalWidget clipboardPolicy(TerminalClipboardPolicy policy) {
        checkMutation();
        session.clipboardPolicy(policy);
        return this;
    }

    /// Installs an explicit Control- or Command-click handler for OSC 8 links.
    public TerminalWidget onLinkClick(Consumer<String> listener) {
        checkMutation();
        link = Objects.requireNonNull(listener);
        return this;
    }

    /// Configures the period for each visible and hidden cursor phase.
    public TerminalWidget cursorBlinkInterval(Duration interval) {
        checkMutation();
        if (interval.isNegative() || interval.isZero()) throw new IllegalArgumentException("Nonpositive blink interval");
        blinkNanos = interval.toNanos();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Nanoseconds spent in each cursor phase.
    long blinkNanos() { return blinkNanos; }

    /// Current cell advance.
    public float cellWidth() { return cellWidth; }

    /// Current row pitch.
    public float cellHeight() { return cellHeight; }

    /// Last projected terminal viewport.
    public TerminalSnapshot snapshot() { return snapshot; }

    /// Requests keyboard and text input focus on the complete control.
    public void requestFocus() { focusManager().requestFocus(new FocusTarget(this, null), false); }

    /// The focused canvas accepts text input.
    @Override public SemanticRole semanticRole() { return SemanticRole.TEXT_FIELD; }

    /// Exposes the guest title when the caller supplies no accessible name.
    @Override public String semanticName() {
        @Nullable var name = super.semanticName();
        if (name != null) return name;
        String title = session.title().peek();
        return title.isEmpty() ? "Terminal" : title;
    }

    /// Treats the terminal as a vertical-only scrollback viewport.
    @Override public @Nullable ScrollPosition horizontalScrollPosition() { return null; }

    /// Includes the retained history above the active screen.
    @Override public ScrollPosition verticalScrollPosition() { return vertical; }

    /// Starts UI delivery and scopes clipboard access to this mount.
    @Override protected void onMount() {
        super.onMount();
        vertical.mount(runtime(), this::scroll);
        session.colorScheme(colorScheme());
        session.clipboardAsync(this::writeClipboard, this::readClipboard);
        session.attach(runtime(), environment().get(Environment.UI_EXECUTOR), this::refresh);
    }

    /// Disconnects callbacks even when the underlying shell belongs to the caller.
    @Override protected void onUnmount() {
        super.onUnmount();
        driver.onUnmount();
        vertical.unmount();
        if (owned) session.close();
        else session.detach();
        session.clipboardAsync(ignored -> {}, () -> CompletableFuture.completedFuture(""));
        behavior().reset();
        input.restart();
        preedit = "";
        selected = false;
        plain.clear();
        heavy.clear();
        regularStyle = boldStyle = null;
    }

    /// Marks one frame ready. Snapshot acquisition releases the reader's pending notification.
    private void refresh() {
        if (!isMounted()) return;
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
    }

    /// Stores the driver's clamped logical seek and whether output should remain anchored.
    private void scroll(double y) {
        offset = Math.clamp(y, 0, maximum);
        follow = offset >= maximum;
    }

    /// A programmatic seek or thumb drag supersedes momentum.
    private void seek(double y) {
        if (!Double.isFinite(y)) throw new IllegalArgumentException("Invalid scroll offset");
        driver.cancelMotion();
        scroll(y);
        vertical.notifyMetricsChanged();
        markDirty(DirtyDomain.PAINT);
    }

    /// Samples one screenful, retaining the same absolute top row during scrollback eviction.
    TerminalSnapshot drain() {
        text = null;
        var previous = snapshot;
        long row = previous.originRow() + (long) (offset / cellHeight);
        var next = follow ? session.snapshot() : session.snapshot(row);
        // Hover and focus can trigger an unrelated paint inside a synchronized output burst.
        if (next.synchronizedOutput()) return previous;
        snapshot = next;
        maximum = (double) snapshot.scrollbackSize() * cellHeight;
        if (previous.alternate() != snapshot.alternate()) {
            selected = false;
            follow = true;
        }
        if (follow) offset = maximum;
        else scroll(offset - (snapshot.originRow() - previous.originRow()) * (double) cellHeight);
        if (selected && Math.max(startRow, endRow) < snapshot.originRow()) selected = false;
        vertical.notifyMetricsChanged();
        return snapshot;
    }

    /// The guest shell receives confirmed clipboard text in its own paste mode.
    public void pasteText(String text) {
        checkMutation();
        session.pasteText(text);
    }

    /// Writes selected text to the host clipboard and returns the copied text.
    public String copySelection() {
        checkMutation();
        String value = selectedText();
        if (!value.isEmpty()) writeClipboard(value);
        return value;
    }

    /// The selected text, joined across soft wraps for stream selections.
    public String selectedText() {
        return selected ? session.selectedText(startRow, startCol, endRow, endCol, rectangular) : "";
    }

    /// Sends an asynchronous paste only to the connection that requested it.
    void pasteClipboard() {
        long id = sessionId();
        var executor = environment().get(Environment.UI_EXECUTOR);
        readClipboard().thenAcceptAsync(text -> {
            if (id == sessionId() && acceptsEdits() && !text.isEmpty()) pasteText(text);
        }, executor);
    }

    /// Transfers UTF-8 through the host's typed clipboard service.
    private void writeClipboard(String text) {
        if (environment().containsLocal(Environment.CLIPBOARD)) {
            environment().get(Environment.CLIPBOARD).write(DataTransfer.ofText(text));
        }
    }

    /// Missing or non-text clipboard data yields an empty reply.
    private CompletableFuture<String> readClipboard() {
        if (!environment().containsLocal(Environment.CLIPBOARD)) return CompletableFuture.completedFuture("");
        return environment().get(Environment.CLIPBOARD).readAsync()
                .thenApply(value -> Objects.requireNonNullElse(value.getText(), ""));
    }

    /// Tests selection coverage without converting text to per-cell objects.
    boolean selected(int col, int row) {
        if (!selected) return false;
        long absolute = snapshot.firstRow() + row;
        if (absolute < Math.min(startRow, endRow) || absolute > Math.max(startRow, endRow)) return false;
        if (rectangular || startRow == endRow) {
            return col >= Math.min(startCol, endCol) && col <= Math.max(startCol, endCol);
        }
        return (absolute != startRow || (startRow < endRow ? col >= startCol : col <= startCol))
                && (absolute != endRow || (startRow < endRow ? col <= endCol : col >= endCol));
    }

    /// Activates a link only through an explicitly installed callback.
    boolean openLink(int col, int row) {
        @Nullable var target = snapshot.hyperlink(col, row);
        if (target == null || link == null) return false;
        link.accept(target.uri());
        return true;
    }

    /// Classifies a cluster by its base character for word selection.
    private int category(int col, int row) {
        int code = snapshot.codepoint(col, row);
        if (code == -1 && col > 0) return category(col - 1, row);
        if (code < 0) code = snapshot.grapheme(col, row).codePointAt(0);
        if (code == 0 || Character.isWhitespace(code)) return 0;
        return Character.isLetterOrDigit(code) || code == '_' ? 1 : 2;
    }

    /// Starts a free drag, selects a word or selects the complete soft-wrapped logical line.
    void startSelection(int col, int row, int clicks, boolean block) {
        if (col > 0 && snapshot.codepoint(col, row) == -1) col--;
        startRow = endRow = snapshot.firstRow() + row;
        startCol = endCol = col;
        rectangular = block;
        selected = clicks > 1;
        if (clicks == 2) {
            int group = category(col, row);
            while (startCol > 0 && category(startCol - 1, row) == group) startCol--;
            while (endCol + 1 < snapshot.columns() && category(endCol + 1, row) == group) endCol++;
        } else if (clicks == 3) {
            startRow = session.logicalStart(startRow);
            endRow = session.logicalEnd(endRow);
            startCol = 0;
            endCol = snapshot.columns() - 1;
            rectangular = false;
        }
        markDirty(DirtyDomain.PAINT);
    }

    /// Updates the moving endpoint without selecting an isolated wide-character continuation.
    void extendSelection(int col, int row) {
        if (col > 0 && snapshot.codepoint(col, row) == -1) col--;
        endCol = col;
        endRow = snapshot.firstRow() + row;
        selected = startCol != endCol || startRow != endRow;
        markDirty(DirtyDomain.PAINT);
    }

    /// Accepts composition only while the terminal and all ancestors are enabled.
    @Override public boolean acceptsEdits() { return isMounted() && !disabledForParts(); }

    /// Whether the terminal displays local candidate text.
    @Override public boolean hasPreedit() { return !preedit.isEmpty(); }

    /// Uncommitted input method overlay.
    public String preedit() { return preedit; }

    /// Rejects delayed commits after focus loss.
    @Override public void focusLost() {
        input.restart();
        preedit = "";
    }

    /// Current IME connection generation.
    @Override public long sessionId() { return input.sessionId(); }

    /// Monotonic version of locally applied text edits.
    @Override public long editRevision() { return revision; }

    /// Keeps unconfirmed text out of the guest stream.
    @Override public void applyIMEEvent(IMEEvent event) {
        if (event.kind() == IMEEventKind.START_COMPOSITION) return;
        boolean commit = event.kind() == IMEEventKind.COMMIT;
        applyTextEdit(new TextEditTransaction(sessionId(), revision, input.nextSequence(), 0, 0,
                commit ? event.text() : "", commit || event.kind() == IMEEventKind.CANCEL ? "" : event.text(), 0, 0));
    }

    /// Rejects duplicate, stale or retired host edits.
    @Override public EditApplyResult applyTextEdit(TextEditTransaction tx) { return input.apply(tx); }

    /// A remote document can only be edited by sending bytes to the guest.
    private void apply(TextEditTransaction tx) {
        if (!tx.commitText().isEmpty()) session.sendInput(tx.commitText());
        preedit = tx.preeditText();
        revision++;
        markDirty(DirtyDomain.PAINT);
    }

    /// Current insertion cell in terminal-local coordinates.
    Rect caret() {
        return new Rect(snapshot.cursorCol() * cellWidth, Math.max(snapshot.cursorRow(), 0) * cellHeight,
                cellWidth, cellHeight);
    }

    /// Positions the candidate window at the terminal cursor in window coordinates.
    @Override public IMEAnchor imeAnchor() {
        var box = hitEntry().worldBounds();
        var local = caret();
        var cell = new Rect(box.x() + local.x(), box.y() + local.y(), cellWidth, cellHeight);
        return new IMEAnchor(cell, cell, IMETextOrientation.HORIZONTAL);
    }

    /// Local scrollbar extent supplied by the most recent measurement.
    private Size extent = new Size(0, 0);
    /// Managed type styles, absent on hosts using a fixed font chain.
    private @Nullable TextStyle regularStyle, boldStyle;
    /// Accessible output is derived lazily once per viewport publication.
    private @Nullable String text;

    /// Shapes the preferred family through the active font manager, including fallback fonts.
    private @Nullable TextStyle styleFor(float weight) {
        var env = environment();
        @Nullable var manager = env.get(Environment.FONT_MANAGER);
        if (manager == null) return null;
        var fonts = manager.resolveChain(List.of(family), weight, presented(StyleKey.FONT_SLANT),
                presented(StyleKey.FONT_SYNTHESIS), env.get(Environment.LOCALE), presented(StyleKey.FONT_STRETCH),
                fontSize, presented(StyleKey.FONT_OPTICAL_SIZING));
        return TextStyle.builder(fonts, fontSize).features(presented(StyleKey.FONT_FEATURES)).build();
    }

    /// Measures a real monospace advance and line box when the host supplies fonts.
    Size measureGrid(BoxConstraints limits) {
        plain.clear();
        heavy.clear();
        regularStyle = styleFor(400);
        boldStyle = styleFor(700);
        @Nullable var sample = glyph("M", false);
        if (sample == null || sample.extent().width() == 0) sample = glyph("0", false);
        cellWidth = Math.max(1, sample == null ? fontSize * .6f : sample.extent().width());
        cellHeight = Math.max(1, sample == null ? fontSize * 1.25f : sample.extent().height());
        extent = limits.constrain(new Size(cellWidth * 80, cellHeight * 24));
        int cols = Math.max(2, (int) (extent.width() / cellWidth));
        int rows = Math.max(1, (int) (extent.height() / cellHeight));
        if (cols != snapshot.columns() || rows != snapshot.rows()) {
            session.resize(cols, rows);
            selected = false;
        }
        return extent;
    }

    /// Caches at most a fixed vocabulary per weight, never retaining unbounded scrollback.
    @Nullable TextLayoutResult glyph(String value, boolean bold) {
        var cache = bold ? heavy : plain;
        @Nullable var result = cache.get(value);
        if (result == null) {
            @Nullable var style = bold ? boldStyle : regularStyle;
            if (style == null) {
                result = shape(value, 0, WritingMode.HORIZONTAL_TB, fontSize, Float.POSITIVE_INFINITY, bold ? 700 : 400);
            } else {
                var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                        TextDirection.LTR, TextAlign.START, 0, 64);
                result = runtime().textLayoutEngine().layout(TextParagraph.of(value, style), limits);
            }
            if (result != null) {
                if (cache.size() >= 512) cache.clear();
                cache.put(value, result);
            }
        }
        return result;
    }

    /// Visible text exposed by the live region.
    String visibleText() {
        if (text == null) text = snapshot.text();
        return text;
    }

    /// Current logical height of the scrollbar track.
    float trackHeight() { return extent.height(); }

    /// Overlay thumb at the trailing edge of the terminal.
    Rect thumb() {
        float width = Math.min(6, extent.width()), h = trackHeight();
        float length = Math.min(h, Math.max(16, (float) (h * vertical.viewportExtent() / vertical.contentExtent())));
        float y = maximum == 0 ? 0 : (float) ((h - length) * offset / maximum);
        return new Rect(extent.width() - width, y, width, length);
    }

    /// Escape dismisses an unconfirmed composition without sending bytes.
    void cancelPreedit() {
        preedit = "";
        revision++;
        markDirty(DirtyDomain.PAINT);
    }
}
