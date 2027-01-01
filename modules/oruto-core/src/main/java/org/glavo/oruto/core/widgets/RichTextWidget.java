package org.glavo.oruto.core.widgets;


import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.font.FontManager;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.*;
import java.util.*;
import java.util.function.Supplier;

/// A selectable styled paragraph with inline links and shared line metrics.
@NotNullByDefault
public final class RichTextWidget extends TextBlock {
    /// One inline background rectangle in local coordinates.
    @NotNullByDefault
    public record Highlight(Rect bounds, Color color) {}

    /// One decorated inline box fragment in local coordinates.
    @NotNullByDefault
    public record SpanBox(
            Rect bounds,
            @Nullable Brush background,
            @Nullable Color borderColor,
            float borderWidth,
            CornerRadii cornerRadii,
            boolean drawLeftBorder,
            boolean drawRightBorder
    ) {}

    /// Hit target tied to an exact visual fragment of a link.
    @NotNullByDefault
    private record Link(Rect bounds, int start, int end, Runnable action) {}

    /// Resolved style inputs shared by each leaf.
    @NotNullByDefault
    private record Key(float width, WritingMode mode, TextDirection direction, Locale locale,
                       @Nullable FontManager manager, long fontRevision, @Nullable FontFallbackChain fallback,
                       FontSynthesis synthesis, boolean optical, Hyphens hyphens, TextSpan root,
                       TextOrientation orientation, int digits, float textScale, float wordSpacing,
                       ParagraphFormat paragraphFormat) {}

    /// Cached immutable paragraph and its inline targets.
    @NotNullByDefault
    private record Layout(Key key, TextLayoutResult result, @Unmodifiable List<Highlight> highlights,
                          @Unmodifiable List<SpanBox> spanBoxes, @Unmodifiable List<Link> links) {}

    /// Optional clipboard replacement strings keyed by inline embed id.
    private @Nullable Map<Integer, String> embedCopyTexts;
    /// Ordered embed ids matching each {@code U+FFFC} occurrence in {@link #plain}.
    private int[] embedIds = new int[0];
    /// Optional reactive source.
    private final @Nullable Supplier<? extends List<TextSpan>> binding;
    /// Flattened source text.
    private String plain = "";
    /// Immutable source tree.
    private @Unmodifiable List<TextSpan> spans = List.of();
    /// Most recent final measurement.
    private @Nullable Layout layout;
    /// Logical alignment.
    private TextAlign align = TextAlign.START;
    /// Line height in ems.
    private float height = 1.2f;
    /// Visible line limit.
    private int limit = Integer.MAX_VALUE;
    /// Last line overflow behavior.
    private TextOverflow overflow = TextOverflow.CLIP;
    /// Participation in ancestor selections.
    private boolean selectable = true;
    /// Whether this paragraph scales font sizes by {@link Environment#TEXT_SCALE}.
    private boolean textScaleAware = true;
    /// Extra spacing added to ASCII space and NBSP clusters.
    private float wordSpacing;
    /// Advanced paragraph formatting and CJK micro-typography.
    private ParagraphFormat paragraphFormat = ParagraphFormat.DEFAULT;
    /// Last pressed link.
    private @Nullable Runnable pressed;
    /// Pointer that began the current press.
    private int pointer = -1;
    /// Whether the pointer currently covers a link.
    private boolean hovering;
    /// Content and layout revision.
    private long revision;

    /// Installs local link routing.
    private RichTextWidget(List<TextSpan> values, @Nullable Supplier<? extends List<TextSpan>> binding) {
        this.binding = binding;
        update(values);
        onPointer(EventPhase.AT_TARGET, this::pointer);
    }

    /// Creates a constant span tree.
    public static RichTextWidget of(List<TextSpan> spans) { return new RichTextWidget(spans, null); }

    /// Creates a constant span tree.
    public static RichTextWidget of(TextSpan... spans) { return of(List.of(spans)); }

    /// Observes span changes while mounted.
    public static RichTextWidget bind(Supplier<? extends @Unmodifiable List<TextSpan>> supplier) {
        return new RichTextWidget(List.of(), Objects.requireNonNull(supplier));
    }

    @Override protected void onMount() {
    super.onMount();
        if (binding != null) watchLayoutChange(() -> update(binding.get()));
    }

    @Override protected void onUnmount() {
        layout = null;
        pressed = null;
        hovering = false;
        pointer = -1;
    }

    /// Rebuilds accessible content only on a distinct source change.
    private boolean update(List<TextSpan> values) {
        if (spans.equals(values)) return false;
        pressed = null;
        hovering = false;
        spans = List.copyOf(values);
        var text = new StringBuilder();
        var ids = new ArrayList<Integer>();
        for (var span : spans) appendText(text, span, ids);
        plain = text.toString();
        embedIds = ids.stream().mapToInt(Integer::intValue).toArray();
        layout = null;
        revision++;
        return true;
    }

    /// Updates spans and embed copy texts during a parent {@link TextFlowWidget} layout pass without dirtying.
    void setMeasureSpans(List<TextSpan> values, @Nullable Map<Integer, String> copyTexts) {
        embedCopyTexts = copyTexts;
        spans = List.copyOf(values);
        var text = new StringBuilder();
        var ids = new ArrayList<Integer>();
        for (var span : spans) appendText(text, span, ids);
        plain = text.toString();
        embedIds = ids.stream().mapToInt(Integer::intValue).toArray();
        layout = null;
        revision++;
    }

    /// Mirrors paragraph builder offsets exactly.
    private static void appendText(StringBuilder text, TextSpan span, List<Integer> ids) {
        text.append(span.text());
        if (span.embed() != null) {
            text.append('\uFFFC');
            ids.add(span.embed().id());
        }
        for (var child : span.children()) appendText(text, child, ids);
    }

    @Override public String copyText(int start, int end) {
        int safeStart = Math.clamp(start, 0, plain.length());
        int safeEnd = Math.clamp(end, safeStart, plain.length());
        if (embedCopyTexts == null || embedCopyTexts.isEmpty() || embedIds.length == 0) {
            return plain.substring(safeStart, safeEnd);
        }
        var out = new StringBuilder(safeEnd - safeStart);
        int embedOrdinal = 0;
        for (int i = 0; i < safeEnd; i++) {
            char ch = plain.charAt(i);
            if (ch == '\uFFFC') {
                int id = embedOrdinal < embedIds.length ? embedIds[embedOrdinal] : -1;
                embedOrdinal++;
                if (i >= safeStart) {
                    out.append(embedCopyTexts.getOrDefault(id, ""));
                }
            } else if (i >= safeStart) {
                out.append(ch);
            }
        }
        return out.toString();
    }

    @Override public String text() { return plain; }
    @Override public String semanticName() { return Objects.requireNonNullElse(super.semanticName(), plain); }
    @Override public boolean isSelectable() { return selectable; }
    @Override public @Nullable TextLayoutResult lastLayoutResult() { return layout == null ? null : layout.result; }
    @Override public boolean exportsDynamicBaseline() { return true; }

    /// Returns the measured local highlight fragments.
    public @Unmodifiable List<Highlight> highlights() { return layout == null ? List.of() : layout.highlights; }

    /// Returns the measured local decorated inline box fragments.
    public @Unmodifiable List<SpanBox> spanBoxes() { return layout == null ? List.of() : layout.spanBoxes; }

    /// Changes the alignment of all lines.
    public RichTextWidget textAlign(TextAlign value) { checkMutation(); align = Objects.requireNonNull(value); return dirty(); }

    /// Controls spacing around the shared baseline.
    public RichTextWidget lineHeightMultiplier(float value) {
        checkMutation();
        if (!(value > 0 && Float.isFinite(value))) throw new IllegalArgumentException("Invalid line height");
        height = value;
        return dirty();
    }

    /// Limits the number of visible lines.
    public RichTextWidget maxLines(int value) {
        checkMutation();
        if (value < 1) throw new IllegalArgumentException("Invalid line count");
        limit = value;
        return dirty();
    }

    /// Sets last-line truncation behavior.
    public RichTextWidget overflow(TextOverflow value) { checkMutation(); overflow = Objects.requireNonNull(value); return dirty(); }

    /// Enables cross-paragraph selection.
    public RichTextWidget selectable(boolean value) { checkMutation(); selectable = value; return this; }

    /// Reports whether this paragraph respects {@link Environment#TEXT_SCALE}.
    public boolean isTextScaleAware() { return textScaleAware; }

    /// Controls whether this paragraph scales font sizes with {@link Environment#TEXT_SCALE}.
    public RichTextWidget textScaleAware(boolean enabled) {
        checkMutation();
        if (textScaleAware != enabled) {
            textScaleAware = enabled;
            dirty();
        }
        return this;
    }

    /// Sets extra spacing added to ASCII spaces and non-breaking spaces in logical units.
    public RichTextWidget wordSpacing(float value) {
        checkMutation();
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Invalid word spacing");
        wordSpacing = value;
        return dirty();
    }

    /// Selects the soft line-wrapping mode.
    public RichTextWidget wrapMode(TextWrapMode mode) {
        checkMutation();
        paragraphFormat = paragraphFormat.withWrapMode(Objects.requireNonNull(mode));
        return dirty();
    }

    /// Controls automatic optical spacing between CJK ideographs and Latin/numeric runs.
    public RichTextWidget autospace(TextAutospace mode) {
        checkMutation();
        paragraphFormat = paragraphFormat.withAutospace(Objects.requireNonNull(mode));
        return dirty();
    }

    /// Controls full-width CJK punctuation compression.
    public RichTextWidget spacingTrim(TextSpacingTrim mode) {
        checkMutation();
        paragraphFormat = paragraphFormat.withSpacingTrim(Objects.requireNonNull(mode));
        return dirty();
    }

    /// Sets positive first-line indent or negative hanging indent in logical units.
    public RichTextWidget firstLineIndent(float value) {
        checkMutation();
        paragraphFormat = paragraphFormat.withFirstLineIndent(value);
        return dirty();
    }

    /// Controls whether trailing punctuation may hang past the line end without forcing a wrap.
    public RichTextWidget hangingPunctuation(boolean enabled) {
        checkMutation();
        paragraphFormat = paragraphFormat.withHangingPunctuation(enabled);
        return dirty();
    }

    /// Configures custom tab stops, or {@code null} for legacy behavior.
    public RichTextWidget tabStops(@Nullable TabStops stops) {
        checkMutation();
        paragraphFormat = paragraphFormat.withTabStops(stops);
        return dirty();
    }

    /// Configures per-line exclusion obstacles in paragraph-local coordinates.
    public RichTextWidget exclusions(List<LineExclusion> exclusions) {
        checkMutation();
        paragraphFormat = paragraphFormat.withExclusions(exclusions);
        return dirty();
    }

    /// Updates per-line exclusions during a parent layout pass without mutating dirty state.
    void setMeasureExclusions(List<LineExclusion> exclusions) {
        paragraphFormat = paragraphFormat.withExclusions(exclusions);
    }

    /// Invalidates cached shaping after a local configuration change.
    private RichTextWidget dirty() {
        layout = null;
        revision++;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Resolves nested overrides once per leaf.
    private void append(TextParagraph.Builder out, TextSpan span, TextSpan parent, Key key, List<TextSpan> leaves) {
        var s = span.inherit(parent);
        if (!s.text().isEmpty() || s.embed() != null) {
            int tag = leaves.size();
            leaves.add(s);
            if (!s.text().isEmpty()) {
                float scaledSize = s.fontSize() * key.textScale;
                var chain = key.manager == null ? Objects.requireNonNull(key.fallback)
                        : key.manager.resolveChain(s.fontFamily(), s.fontWeight(), s.fontSlant(), key.synthesis,
                                key.locale, s.fontStretch(), scaledSize, key.optical);
                var mark = Objects.requireNonNull(s.decoration());
                if (mark.color() == null) mark = mark.withColor(s.foreground());
                @Nullable var box = s.boxStyle();
                var styleBuilder = TextStyle.builder(chain, scaledSize).language(TextWidget.language(key.locale))
                        .textOrientation(key.orientation).combineDigits(key.digits)
                        .color(s.foreground()).decoration(mark).features(s.fontFeatures()).styleTag(tag).combineUpright(s.combineUpright())
                        .letterSpacing(s.letterSpacing()).wordSpacing(key.wordSpacing).lineHeightMultiplier(height);
                if (box != null && box.paddingInline() > 0f) {
                    styleBuilder.inlinePadding(box.paddingInline())
                            .inlinePaddingClone(box.decorationBreak() == BoxDecorationBreak.CLONE);
                }
                var style = styleBuilder.build();
                var resolved = key.manager == null ? style.withWeight(s.fontWeight()) : style;
                if (s.ruby() == null) out.append(s.text(), resolved);
                else out.appendRuby(s.text(), resolved, s.ruby());
            }
            if (s.embed() != null) out.appendEmbed(s.embed());
        }
        for (var child : s.children()) append(out, child, s, key, leaves);
    }

    /// Resolves all leaves into a single bidi and wrapping context.
    private Layout shape(float width) {
        var env = environment();
        var root = TextSpan.builder().fontFamily(presented(StyleKey.FONT_FAMILY)).fontSize(presented(StyleKey.FONT_SIZE))
                .fontWeight(presented(StyleKey.FONT_WEIGHT)).fontSlant(presented(StyleKey.FONT_SLANT))
                .fontStretch(presented(StyleKey.FONT_STRETCH)).fontFeatures(presented(StyleKey.FONT_FEATURES))
                .foreground(presented(StyleKey.FOREGROUND)).decoration(presented(StyleKey.TEXT_DECORATION))
                .letterSpacing(0).build();
        @Nullable var manager = env.get(Environment.FONT_MANAGER);
        float textScale = textScaleAware ? env.get(Environment.TEXT_SCALE) : 1.0f;
        var key = new Key(width, env.get(Environment.WRITING_MODE), env.get(Environment.TEXT_DIRECTION),
                env.get(Environment.LOCALE), manager, manager == null ? 0 : manager.revision(),
                manager == null ? env.get(Environment.FONTS) : null,
                presented(StyleKey.FONT_SYNTHESIS), presented(StyleKey.FONT_OPTICAL_SIZING), hyphens == null ? presented(StyleKey.HYPHENS) : hyphens, root,
                presented(StyleKey.TEXT_ORIENTATION), presented(StyleKey.COMBINE_DIGITS), textScale,
                wordSpacing, paragraphFormat);
        if (layout != null && layout.key.equals(key)) return layout;
        var out = TextParagraph.builder();
        var leaves = new ArrayList<TextSpan>();
        for (var span : spans) append(out, span, root, key, leaves);
        var result = runtime().textLayoutEngine().layout(out.build(), new TextLayoutConstraints(width, key.mode, key.direction, align,
                revision, 64, limit, overflow, key.hyphens, null, key.locale, TextBaseline.AUTO, key.paragraphFormat));
        var highlights = new ArrayList<Highlight>();
        var spanBoxes = new ArrayList<SpanBox>();
        var links = new ArrayList<Link>();
        int start = 0;
        int end = result.lines().isEmpty() ? 0 : result.lines().getLast().endUTF16();
        boolean rtl = result.resolvedBaseDirection() == TextDirection.RTL;
        for (var leaf : leaves) {
            int next = start + leaf.text().length() + (leaf.embed() == null ? 0 : 1);
            @Nullable var box = leaf.boxStyle();
            if (start < end && (leaf.background() != null || box != null || leaf.onClick() != null)) {
                var rects = result.selectionRects(start, Math.min(end, next));
                int count = rects.size();
                for (int i = 0; i < count; i++) {
                    var rect = rects.get(i);
                    if (leaf.background() != null) highlights.add(new Highlight(rect, leaf.background()));
                    if (box != null) {
                        boolean isFirst = i == 0;
                        boolean isLast = i == count - 1;
                        boolean leftEdge = rtl ? isLast : isFirst;
                        boolean rightEdge = rtl ? isFirst : isLast;
                        boolean clone = box.decorationBreak() == BoxDecorationBreak.CLONE;
                        var r = box.cornerRadii();
                        CornerRadii radii = clone ? r : new CornerRadii(
                                leftEdge ? r.topLeft() : 0f,
                                rightEdge ? r.topRight() : 0f,
                                rightEdge ? r.bottomRight() : 0f,
                                leftEdge ? r.bottomLeft() : 0f
                        );
                        boolean drawLeft = clone || leftEdge;
                        boolean drawRight = clone || rightEdge;
                        float pi = box.paddingInline();
                        float pb = box.paddingBlock();
                        Rect padded = new Rect(rect.x() - pi, rect.y() - pb,
                                rect.width() + 2f * pi, rect.height() + 2f * pb);
                        spanBoxes.add(new SpanBox(padded, box.background(), box.borderColor(),
                                box.borderWidth(), radii, drawLeft, drawRight));
                    }
                    if (leaf.onClick() != null) links.add(new Link(rect, start, next, leaf.onClick()));
                }
            }
            start = next;
        }
        return new Layout(key, result, List.copyOf(highlights), List.copyOf(spanBoxes), List.copyOf(links));
    }

    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        layout = shape(constraints.maxInline(cx.writingMode()));
        var size = constraints.constrain(layout.result.extent());
        float baseline = layout.result.firstBaseline();
        boolean vertical = cx.writingMode().isVertical();
        return new LayoutMetrics(size.width(), size.height(), vertical ? Float.NaN : baseline, vertical ? baseline : Float.NaN);
    }

    @Override public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        var size = shape(inline ? kind == IntrinsicKind.MIN_INLINE ? 0 : Float.POSITIVE_INFINITY : crossExtent).result.extent();
        return inline != cx.writingMode().isVertical() ? size.width() : size.height();
    }

    @Override protected CursorShape pointerCursor(CursorShape fallback) {
        return hovering ? CursorShape.POINTER : fallback;
    }

    /// Uses exact visual fragments so blank space after a line cannot activate its last link.
    private void pointer(RoutedEventContext<PointerEvent> cx) {
        var e = cx.event();
        @Nullable Runnable hit = null;
        if (layout != null && !layout.links.isEmpty() && e.action() != PointerAction.LEAVE && e.action() != PointerAction.CANCEL) {
            @Nullable var snapshot = runtime().lastHitTestSnapshot();
            @Nullable var entry = snapshot == null ? null : snapshot.entry(this, null);
            if (entry == null) return;
            float x = cx.localX(), y = cx.localY();
            for (var link : layout.links) {
                if (!link.bounds.contains(x, y)) continue;
                int caret = layout.result.hitTest(x, y).utf16Offset();
                if (caret >= link.start && caret <= link.end) hit = link.action;
                break;
            }
        }
        hovering = hit != null;
        if (e.action() == PointerAction.DOWN && e.button() <= 1) {
            pointer = e.pointerId();
            pressed = hit;
            if (hit != null) cx.preventDefault();
        } else if (e.action() == PointerAction.UP && pointer == e.pointerId()) {
            @Nullable Runnable previous = pressed;
            pressed = null;
            if (hit != null && previous == hit && e.button() <= 1) {
                cx.preventDefault();
                hit.run();
            }
        } else if (!hovering) pressed = null;
    }
    /// Overrides inherited hyphenation.
    public RichTextWidget hyphens(Hyphens value) {
        checkMutation();
        hyphens = Objects.requireNonNull(value);
        return dirty();
    }

    private @Nullable Hyphens hyphens;

    /// Records the styled paragraph, inline boxes, and highlights directly into this widget's base display list.
    @Override
    public java.util.function.Consumer<org.glavo.oruto.scene.Canvas> recordPrimaryPaint(
            Rect localArea, float scale, boolean ePaper) {
        return org.glavo.oruto.core.internal.PrimaryPainters.text(
                Objects.requireNonNull(lastLayoutResult()),
                presented(StyleKey.FOREGROUND), highlights(), spanBoxes(),
                org.glavo.oruto.core.internal.PrimaryPainters.effectiveRedaction(this));
    }
}
