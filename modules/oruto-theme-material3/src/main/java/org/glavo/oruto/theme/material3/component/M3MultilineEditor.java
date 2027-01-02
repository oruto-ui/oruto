package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scroll.AxisScrollPosition;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.scroll.ScrollPosition;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.SkinDrawing;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Lightweight chromeless multiline text editor backing {@link M3TextFieldWidget} multiline mode
/// without pulling an extra dependency on {@code oruto-widgets-editor}.
@NotNullByDefault
final class M3MultilineEditor extends Widget implements OverlayPainter, ScrollableViewport {
    /// Editable text signal.
    private final Signal<String> textSignal;
    /// Logical line break positions as `[start, end)` UTF-16 ranges.
    private final List<int[]> lineRanges = new ArrayList<>();
    /// Cached shaped layout per logical line when fonts are available.
    private final List<@Nullable TextLayoutResult> lineLayouts = new ArrayList<>();
    /// Caret offset in UTF-16 code units.
    private int caret;
    /// Selection anchor offset in UTF-16 code units.
    private int anchor;
    /// Whether edits are blocked while keeping focus and selection.
    private boolean readOnly;
    /// Current vertical scroll offset in logical dp.
    private double scrollY;
    /// Maximum vertical scroll offset in logical dp.
    private float maxScrollY;
    /// Last laid-out viewport height in logical dp.
    private float viewportHeight;
    /// Last laid-out viewport width in logical dp.
    private float viewportWidth = 240f;
    /// Current line height in logical dp.
    private float lineHeight = 24f;
    /// Optional validation error signal used to tint the caret.
    private ReadableSignal<@Nullable String> error = Signal.of(null);
    /// Cache key fields for invalidating line shaping.
    private @Nullable String cachedText;
    private float cachedFontSize = Float.NaN;
    private float cachedWidth = Float.NaN;
    private @Nullable FontFallbackChain cachedFonts;
    private long cachedFontRevision = -1L;
    private @Nullable Locale cachedLocale;
    private @Nullable TextDirection cachedDirection;
    /// Scroll position adapter exposing vertical scrolling to host controllers.
    private final AxisScrollPosition verticalScroll = new AxisScrollPosition(
            ScrollAxis.VERTICAL, () -> scrollY, () -> 0d, () -> maxScrollY,
            () -> viewportHeight, () -> viewportHeight + maxScrollY,
            this::scrollTo).bindOwner(this);

    /// Creates an empty chromeless multiline editor.
    M3MultilineEditor(String initial) {
        this.textSignal = Signal.of(Objects.requireNonNull(initial, "initial"));
        this.caret = initial.length();
        this.anchor = initial.length();
        recomputeLineRanges(initial);
        focusable(true);
        onPointer(EventPhase.AT_TARGET, cx -> {
            if (SkinDrawing.isEffectivelyDisabled(this)) return;
            var event = cx.event();
            if (event.action() == PointerAction.SCROLL) {
                handleScroll(cx);
                return;
            }
            if (event.action() != PointerAction.DOWN || event.button() > 1) {
                return;
            }
            focusManager().requestFocus(new FocusTarget(this, null), FocusOrigin.POINTER, false);
            int next = hitTestCaret(cx.localX(), cx.localY() + (float) scrollY);
            caret = next;
            anchor = next;
            markDirty(DirtyDomain.PAINT);
            cx.preventDefault();
        });
        onKey(EventPhase.AT_TARGET, this::handleKey);
    }

    /// Binds the parent field's validation error signal so the caret mirrors error state.
    void errorSignal(ReadableSignal<@Nullable String> signal) {
        error = Objects.requireNonNull(signal, "signal");
    }

    /// Returns the committed text value.
    String text() {
        return textSignal.peek();
    }

    /// Returns the reactive text signal.
    ReadableSignal<String> textSignal() {
        return textSignal;
    }

    /// Replaces the committed text, resetting caret/selection bounds safely.
    void requestText(String next) {
        Objects.requireNonNull(next, "next");
        if (next.equals(textSignal.peek())) return;
        textSignal.set(next);
        caret = Math.min(caret, next.length());
        anchor = Math.min(anchor, next.length());
        recomputeLineRanges(next);
        cachedText = null;
        ensureCaretVisible();
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
    }

    /// Updates read-only state.
    void readOnly(boolean value) {
        if (readOnly != value) {
            readOnly = value;
            markDirty(DirtyDomain.SEMANTICS);
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Reports whether editing is disabled.
    boolean isReadOnly() {
        return readOnly;
    }

    /// Returns the current number of logical lines (always at least `1`).
    int lineCount() {
        return Math.max(1, lineRanges.size());
    }

    /// Returns the active line height in logical dp.
    float lineHeight() {
        return lineHeight;
    }

    /// Returns the current vertical scroll offset in logical dp.
    double scrollY() {
        return scrollY;
    }

    /// Returns the maximum vertical scroll offset in logical dp.
    float maxScrollY() {
        return maxScrollY;
    }

    /// Clamps and updates the vertical scroll offset.
    void scrollTo(double next) {
        double clamped = Math.clamp(next, 0d, Math.max(0d, maxScrollY));
        if (Double.compare(scrollY, clamped) != 0) {
            scrollY = clamped;
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Reports whether the caret differs from the selection anchor.
    boolean hasSelection() {
        return caret != anchor;
    }

    /// Returns the current caret offset in UTF-16 code units.
    int caretOffset() {
        return caret;
    }

    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.TEXT_FIELD;
    }

    @Override
    public int semanticFlags(@Nullable PartId part) {
        return readOnly ? SemanticFlag.READ_ONLY.mask() : 0;
    }

    @Override
    public double scrollTranslationX() {
        return 0d;
    }

    @Override
    public double scrollTranslationY() {
        return scrollY;
    }

    @Override
    public @Nullable ScrollPosition horizontalScrollPosition() {
        return null;
    }

    @Override
    public @Nullable ScrollPosition verticalScrollPosition() {
        return verticalScroll;
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var tokens = Material3Tokens.from(environment());
        lineHeight = Math.max(20f, tokens.typography().bodyLarge().lineHeight());
        float width = Float.isFinite(limits.maxWidth()) ? Math.max(0f, limits.maxWidth()) : 240f;
        float height = Float.isFinite(limits.maxHeight()) ? Math.max(lineHeight, limits.maxHeight())
                : lineCount() * lineHeight;
        var size = limits.constrain(new Size(width, height));
        viewportWidth = size.width();
        viewportHeight = size.height();
        float contentHeight = lineCount() * lineHeight;
        maxScrollY = Math.max(0f, contentHeight - viewportHeight);
        if (scrollY > maxScrollY) scrollY = maxScrollY;
        return LayoutMetrics.of(size.width(), size.height());
    }

    @Override
    public void paintOverlay(Canvas canvas, Rect box) {
        if (box.isEmpty()) return;
        var tokens = Material3Tokens.from(environment());
        var colors = tokens.colors();
        boolean disabled = SkinDrawing.isEffectivelyDisabled(this);
        boolean focused = !disabled && (pseudoStateMask() & PseudoState.FOCUSED.mask()) != 0;
        float fontSize = tokens.typography().bodyLarge().fontSize();
        ensureLineLayouts(fontSize, box.width());

        Color textColor = disabled
                ? M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : colors.onSurface();
        Color caretColor = error.peek() != null ? colors.error() : colors.primary();
        Color selFill = colors.primaryContainer();
        String value = textSignal.peek();
        int selStart = Math.min(anchor, caret);
        int selEnd = Math.max(anchor, caret);

        canvas.withClip(box, clip -> {
            float baseY = box.y() - (float) scrollY;
            for (int i = 0; i < lineRanges.size(); i++) {
                int[] range = lineRanges.get(i);
                float rowY = baseY + i * lineHeight;
                if (rowY + lineHeight < box.y() || rowY > box.maxY()) continue;

                @Nullable var layout = i < lineLayouts.size() ? lineLayouts.get(i) : null;
                if (focused && selStart < selEnd && selEnd > range[0] && selStart < range[1]) {
                    int ls = Math.max(selStart, range[0]) - range[0];
                    int le = Math.min(selEnd, range[1]) - range[0];
                    float x0 = box.x() + offsetToX(value.substring(range[0], range[1]), layout, ls, fontSize);
                    float x1 = box.x() + offsetToX(value.substring(range[0], range[1]), layout, le, fontSize);
                    if (x1 > x0) {
                        clip.fillRect(new Rect(x0, rowY + 2f, x1 - x0, lineHeight - 4f), Brush.solid(selFill));
                    }
                }
                if (layout != null) {
                    float drawY = rowY + (lineHeight - layout.extent().height()) * 0.5f;
                    clip.drawGlyphRuns(layout.glyphRuns(), box.x(), drawY, Brush.solid(textColor));
                }
                if (focused && !disabled && caret >= range[0] && caret <= range[1]) {
                    float cx = box.x() + offsetToX(value.substring(range[0], range[1]), layout,
                            caret - range[0], fontSize);
                    clip.fillRect(new Rect(cx, rowY + 2f, 2f, Math.max(4f, lineHeight - 4f)), Brush.solid(caretColor));
                }
            }
        });
    }

    /// Rebuilds explicit newline ranges from {@code value}.
    private void recomputeLineRanges(String value) {
        lineRanges.clear();
        int start = 0;
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) == '\n') {
                lineRanges.add(new int[]{start, i});
                start = i + 1;
            }
        }
        lineRanges.add(new int[]{start, value.length()});
    }

    /// Lazily shapes every line when text, font, revision, locale, direction, or width changes.
    private void ensureLineLayouts(float fontSize, float width) {
        if (!environment().containsLocal(TextWidget.FONTS)) {
            lineLayouts.clear();
            return;
        }
        var env = environment();
        var fonts = env.get(TextWidget.FONTS);
        long rev = env.containsLocal(Environment.FONT_MANAGER) ? env.get(Environment.FONT_MANAGER).revision() : 0L;
        var loc = env.get(Environment.LOCALE);
        var dir = env.get(Environment.TEXT_DIRECTION);
        String text = textSignal.peek();
        if (Objects.equals(text, cachedText)
                && Float.compare(fontSize, cachedFontSize) == 0
                && Float.compare(width, cachedWidth) == 0
                && fonts == cachedFonts
                && rev == cachedFontRevision
                && Objects.equals(loc, cachedLocale)
                && dir == cachedDirection) {
            return;
        }
        cachedText = text;
        cachedFontSize = fontSize;
        cachedWidth = width;
        cachedFonts = fonts;
        cachedFontRevision = rev;
        cachedLocale = loc;
        cachedDirection = dir;
        lineLayouts.clear();
        var style = TextStyle.builder(fonts, fontSize).build();
        var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                TextDirection.AUTO, TextAlign.START, rev, 1);
        for (int[] range : lineRanges) {
            String slice = text.substring(range[0], range[1]);
            if (slice.isEmpty()) {
                lineLayouts.add(null);
            } else {
                lineLayouts.add(runtime().textLayoutEngine().layout(TextParagraph.of(slice, style), limits));
            }
        }
    }

    /// Returns the line index containing UTF-16 offset {@code pos}.
    private int lineIndexForOffset(int pos) {
        for (int i = 0; i < lineRanges.size(); i++) {
            int[] range = lineRanges.get(i);
            if (pos >= range[0] && pos <= range[1]) return i;
        }
        return Math.max(0, lineRanges.size() - 1);
    }

    /// Estimates horizontal X offset within a single line for caret and selection painting.
    private static float offsetToX(String line, @Nullable TextLayoutResult layout, int col, float fontSize) {
        int clamped = Math.clamp(col, 0, line.length());
        if (clamped == 0) return 0f;
        if (layout != null && line.length() > 0) {
            return layout.extent().width() * (clamped / (float) line.length());
        }
        return clamped * (fontSize * 0.55f);
    }

    /// Maps a local pointer coordinate into a UTF-16 caret offset.
    private int hitTestCaret(float localX, float contentY) {
        int row = Math.clamp((int) Math.floor(Math.max(0f, contentY) / Math.max(1f, lineHeight)),
                0, lineRanges.size() - 1);
        int[] range = lineRanges.get(row);
        int len = range[1] - range[0];
        if (len <= 0 || localX <= 0f) return range[0];
        @Nullable var layout = row < lineLayouts.size() ? lineLayouts.get(row) : null;
        float lineW = layout != null ? layout.extent().width() : len * 8.5f;
        int col = Math.clamp(Math.round((localX / Math.max(1f, lineW)) * len), 0, len);
        return range[0] + col;
    }

    /// Scrolls the viewport vertically just enough to keep the caret line visible.
    private void ensureCaretVisible() {
        int row = lineIndexForOffset(caret);
        float top = row * lineHeight;
        float bottom = top + lineHeight;
        float contentHeight = lineCount() * lineHeight;
        maxScrollY = Math.max(0f, contentHeight - viewportHeight);
        if (top < scrollY) {
            scrollY = top;
        } else if (bottom > scrollY + viewportHeight) {
            scrollY = Math.max(0d, bottom - viewportHeight);
        }
        scrollY = Math.clamp(scrollY, 0d, maxScrollY);
    }

    /// Handles vertical mouse-wheel scrolling when content exceeds {@code maxLines}.
    private void handleScroll(RoutedEventContext<PointerEvent> cx) {
        if (maxScrollY <= 0f) return;
        double delta = cx.event().scrollDeltaY();
        if (delta == 0d) return;
        double next = Math.clamp(scrollY + delta, 0d, maxScrollY);
        if (Double.compare(next, scrollY) != 0) {
            scrollY = next;
            markDirty(DirtyDomain.PAINT);
            cx.preventDefault();
            cx.stopPropagation();
        }
    }

    /// Handles basic multiline keyboard editing and navigation.
    private void handleKey(RoutedEventContext<KeyEvent> cx) {
        if (SkinDrawing.isEffectivelyDisabled(this)) return;
        var event = cx.event();
        if (event.action() == KeyAction.UP) return;
        int mods = event.modifiersMask();
        boolean shift = (mods & KeyEvent.SHIFT) != 0;
        boolean accel = (mods & (KeyEvent.CTRL | KeyEvent.META)) != 0;
        String text = textSignal.peek();
        PhysicalKey key = event.physicalKey();

        if (accel && key == PhysicalKey.A) {
            anchor = 0;
            caret = text.length();
            markDirty(DirtyDomain.PAINT);
            cx.preventDefault();
            cx.stopPropagation();
            return;
        }
        switch (key) {
            case ENTER -> {
                if (readOnly) return;
                replaceSelection("\n");
            }
            case BACKSPACE -> {
                if (readOnly) return;
                if (caret != anchor) {
                    replaceSelection("");
                } else if (caret > 0) {
                    int prev = Character.offsetByCodePoints(text, caret, -1);
                    anchor = prev;
                    replaceSelection("");
                }
            }
            case DELETE -> {
                if (readOnly) return;
                if (caret != anchor) {
                    replaceSelection("");
                } else if (caret < text.length()) {
                    int next = Character.offsetByCodePoints(text, caret, 1);
                    anchor = next;
                    replaceSelection("");
                }
            }
            case LEFT -> moveCaret(caret > 0 ? Character.offsetByCodePoints(text, caret, -1) : 0, shift);
            case RIGHT -> moveCaret(caret < text.length() ? Character.offsetByCodePoints(text, caret, 1) : text.length(), shift);
            case UP -> moveVertical(-1, shift);
            case DOWN -> moveVertical(1, shift);
            case HOME -> moveCaret(lineRanges.get(lineIndexForOffset(caret))[0], shift);
            case END -> moveCaret(lineRanges.get(lineIndexForOffset(caret))[1], shift);
            default -> {
                String typed = event.text();
                if (typed == null || typed.isEmpty() || accel || readOnly) return;
                if (typed.chars().allMatch(ch -> ch == '\n' || ch == '\t' || ch >= 0x20)) {
                    replaceSelection(typed);
                } else {
                    return;
                }
            }
        }
        cx.preventDefault();
        cx.stopPropagation();
    }

    /// Replaces the active selection range with {@code replacement}.
    private void replaceSelection(String replacement) {
        String text = textSignal.peek();
        int start = Math.min(anchor, caret);
        int end = Math.max(anchor, caret);
        String next = text.substring(0, start) + replacement + text.substring(end);
        caret = start + replacement.length();
        anchor = caret;
        textSignal.set(next);
        recomputeLineRanges(next);
        cachedText = null;
        ensureCaretVisible();
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
    }

    /// Moves the caret to {@code target}, optionally extending selection.
    private void moveCaret(int target, boolean extend) {
        caret = Math.clamp(target, 0, textSignal.peek().length());
        if (!extend) anchor = caret;
        ensureCaretVisible();
        markDirty(DirtyDomain.PAINT);
    }

    /// Moves the caret one logical line up or down while preserving column index.
    private void moveVertical(int delta, boolean extend) {
        int row = lineIndexForOffset(caret);
        int[] cur = lineRanges.get(row);
        int col = caret - cur[0];
        int targetRow = Math.clamp(row + delta, 0, lineRanges.size() - 1);
        int[] next = lineRanges.get(targetRow);
        moveCaret(Math.min(next[1], next[0] + col), extend);
    }
}
