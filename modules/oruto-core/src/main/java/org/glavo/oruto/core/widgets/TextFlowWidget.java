package org.glavo.oruto.core.widgets;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.text.Hyphens;
import org.glavo.oruto.text.InlineEmbed;
import org.glavo.oruto.text.ParagraphFormat;
import org.glavo.oruto.text.PlacedInlineEmbed;
import org.glavo.oruto.text.TabStops;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextAutospace;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextOverflow;
import org.glavo.oruto.text.TextSpacingTrim;
import org.glavo.oruto.text.TextWrapMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Interactive document flow mixing styled {@link TextSpan} prose with live child {@link Widget}s.
///
/// Embedded child widgets participate directly in line breaking, baseline alignment, hit testing,
/// focus traversal, and line-truncation hiding while obeying Oruto's single-measure invariant.
@NotNullByDefault
public final class TextFlowWidget extends ContainerWidget {
    /// Internal paragraph widget rendering prose, decorations, links, highlights, and selection.
    private final RichTextWidget paragraph = RichTextWidget.of();
    /// Optional reactive source of inline items.
    private final @Nullable ReadableSignal<@Unmodifiable List<InlineItem>> itemsSignal;
    /// Current immutable inline items.
    private @Unmodifiable List<InlineItem> items = List.of();
    /// Materialized embedded widgets parallel to {@link #embedEntries}.
    private final List<EmbedSlot> embedSlots = new ArrayList<>();
    /// Last placed visible children (paragraph followed by non-truncated inline widgets).
    private @Unmodifiable List<Widget> activeChildren = List.of(paragraph);
    /// Cached copy-text mapping by embed id.
    private @Unmodifiable Map<Integer, String> copyTexts = Map.of();

    /// Internal mapping between an embed item, its generated id, and its materialized widget.
    @NotNullByDefault
    private record EmbedSlot(int id, Widget widget, InlineAlignment alignment, String copyText) {}

    /// Creates a flow with optional reactive item source.
    private TextFlowWidget(List<InlineItem> initial, @Nullable ReadableSignal<@Unmodifiable List<InlineItem>> signal) {
        this.itemsSignal = signal;
        applyItems(initial);
    }

    /// Creates a static flow from a list of inline items.
    public static TextFlowWidget of(List<InlineItem> items) {
        return new TextFlowWidget(Objects.requireNonNull(items, "items"), null);
    }

    /// Creates a static flow from varargs inline items.
    public static TextFlowWidget of(InlineItem... items) {
        return of(List.of(Objects.requireNonNull(items, "items")));
    }

    /// Creates a reactive flow bound to {@code signal}.
    public static TextFlowWidget bind(ReadableSignal<@Unmodifiable List<InlineItem>> signal) {
        Objects.requireNonNull(signal, "signal");
        return new TextFlowWidget(signal.peek(), signal);
    }

    /// Returns the underlying paragraph widget holding the latest {@link TextLayoutResult}.
    public RichTextWidget paragraph() {
        return paragraph;
    }

    /// Returns the latest paragraph layout result, or {@code null} before first measurement.
    public @Nullable TextLayoutResult lastLayoutResult() {
        return paragraph.lastLayoutResult();
    }

    /// Extracts clipboard copy text for UTF-16 range {@code [start, end)} without leaking {@code U+FFFC}.
    public String copyText(int start, int end) {
        return paragraph.copyText(start, end);
    }

    /// Extracts clipboard copy text for the entire flow without leaking {@code U+FFFC}.
    public String copyText() {
        return paragraph.copyText(0, paragraph.text().length());
    }

    /// Returns only the paragraph and non-truncated embedded widgets from the latest layout pass.
    @Override
    public @Unmodifiable List<Widget> activeChildren() {
        return activeChildren;
    }

    /// Sets paragraph text alignment.
    public TextFlowWidget textAlign(TextAlign value) {
        checkMutation();
        paragraph.textAlign(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets line-height multiplier.
    public TextFlowWidget lineHeightMultiplier(float value) {
        checkMutation();
        paragraph.lineHeightMultiplier(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Limits visible lines; embedded widgets on truncated lines are hidden from hit/focus/paint.
    public TextFlowWidget maxLines(int value) {
        checkMutation();
        paragraph.maxLines(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets last-line overflow behavior.
    public TextFlowWidget overflow(TextOverflow value) {
        checkMutation();
        paragraph.overflow(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Enables or disables selection participation.
    public TextFlowWidget selectable(boolean value) {
        checkMutation();
        paragraph.selectable(value);
        return this;
    }

    /// Controls whether prose scales with {@link Environment#TEXT_SCALE}.
    public TextFlowWidget textScaleAware(boolean enabled) {
        checkMutation();
        paragraph.textScaleAware(enabled);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets extra spacing added to ASCII spaces and NBSP clusters.
    public TextFlowWidget wordSpacing(float value) {
        checkMutation();
        paragraph.wordSpacing(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Applies a full {@link ParagraphFormat} configuration.
    public TextFlowWidget paragraphFormat(ParagraphFormat format) {
        checkMutation();
        Objects.requireNonNull(format, "format");
        paragraph.wrapMode(format.wrapMode());
        paragraph.autospace(format.autospace());
        paragraph.spacingTrim(format.spacingTrim());
        paragraph.firstLineIndent(format.firstLineIndent());
        paragraph.hangingPunctuation(format.hangingPunctuation());
        paragraph.tabStops(format.tabStops());
        paragraph.exclusions(format.exclusions());
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Selects the soft line-wrapping mode.
    public TextFlowWidget wrapMode(TextWrapMode mode) {
        checkMutation();
        paragraph.wrapMode(mode);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Controls CJK/Latin automatic spacing.
    public TextFlowWidget autospace(TextAutospace mode) {
        checkMutation();
        paragraph.autospace(mode);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Controls full-width CJK punctuation compression.
    public TextFlowWidget spacingTrim(TextSpacingTrim mode) {
        checkMutation();
        paragraph.spacingTrim(mode);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Configures custom tab stops.
    public TextFlowWidget tabStops(@Nullable TabStops stops) {
        checkMutation();
        paragraph.tabStops(stops);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Overrides inherited hyphenation mode.
    public TextFlowWidget hyphens(Hyphens value) {
        checkMutation();
        paragraph.hyphens(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Replaces inline items and reconciles embedded child widgets.
    public TextFlowWidget items(List<InlineItem> nextItems) {
        checkMutation();
        applyItems(Objects.requireNonNull(nextItems, "nextItems"));
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Materializes embeds from {@code nextItems} and updates the child list.
    private void applyItems(List<InlineItem> nextItems) {
        if (items.equals(nextItems) && !embedSlots.isEmpty()) return;
        items = List.copyOf(nextItems);
        embedSlots.clear();
        var map = new HashMap<Integer, String>();
        var children = new ArrayList<Widget>(items.size() + 1);
        children.add(paragraph);
        int nextId = 1;
        for (var item : items) {
            if (item instanceof InlineItem.Embed embed) {
                Widget materialized = embed.widget().materialize();
                int id = nextId++;
                embedSlots.add(new EmbedSlot(id, materialized, embed.alignment(), embed.copyText()));
                map.put(id, embed.copyText());
                children.add(materialized);
            }
        }
        copyTexts = Map.copyOf(map);
        super.children(children.toArray(Widget[]::new));
        activeChildren = List.copyOf(children);
    }

    @Override
    protected void onMount() {
    super.onMount();
        if (itemsSignal != null) {
            watchLayoutChange(() -> {
                var next = itemsSignal.get();
                if (items.equals(next)) return false;
                if (runtime().currentPhase() != CommitPhase.IDLE) {
                    runtime().scheduleAfterCommit(() -> {
                        if (isMounted() && !items.equals(next)) {
                            applyItems(next);
                            markDirty(DirtyDomain.LAYOUT);
                        }
                    });
                    return false;
                }
                applyItems(next);
                return true;
            });
        }
    }

    /// Computes {@link InlineEmbed#baselineOffset()} according to {@link InlineAlignment}.
    private static float computeBaselineOffset(InlineAlignment alignment,
                                               float blockSize,
                                               float widgetBaseline,
                                               float scaledFontSize) {
        float raw = switch (alignment) {
            case BASELINE -> Float.isFinite(widgetBaseline) ? widgetBaseline : blockSize;
            case CENTER -> blockSize * 0.5f + scaledFontSize * 0.28f;
            case TOP -> scaledFontSize * 0.8f;
            case BOTTOM -> blockSize - scaledFontSize * 0.2f;
        };
        return Math.clamp(raw, 0f, blockSize);
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        boolean vertical = cx.writingMode().isVertical();
        float maxInline = vertical ? constraints.maxHeight() : constraints.maxWidth();
        BoxConstraints childLimits = vertical
                ? new BoxConstraints(0f, Float.POSITIVE_INFINITY, 0f, maxInline)
                : new BoxConstraints(0f, maxInline, 0f, Float.POSITIVE_INFINITY);

        var env = environment();
        float textScale = paragraph.isTextScaleAware() ? env.get(Environment.TEXT_SCALE) : 1.0f;
        float scaledFontSize = presented(StyleKey.FONT_SIZE) * textScale;

        // 1. Measure every embedded child widget strictly ONCE and build InlineEmbed placeholders.
        var measuredEmbeds = new HashMap<Integer, InlineEmbed>(embedSlots.size());
        var widgetById = new HashMap<Integer, Widget>(embedSlots.size());
        for (var slot : embedSlots) {
            LayoutMetrics m = cx.layout(slot.widget(), childLimits);
            float inlineSize = vertical ? m.height() : m.width();
            float blockSize = vertical ? m.width() : m.height();
            float rawBaseline = vertical ? m.centralBaseline() : m.alphabeticBaseline();
            float baselineOffset = computeBaselineOffset(slot.alignment(), blockSize, rawBaseline, scaledFontSize);
            measuredEmbeds.put(slot.id(), new InlineEmbed(slot.id(), inlineSize, blockSize, baselineOffset));
            widgetById.put(slot.id(), slot.widget());
        }

        // 2. Assemble unified span list combining prose spans and measured InlineEmbed slots.
        var spans = new ArrayList<TextSpan>(items.size());
        int embedIndex = 0;
        for (var item : items) {
            switch (item) {
                case InlineItem.Text t -> spans.add(t.span());
                case InlineItem.Embed _ -> {
                    int id = embedSlots.get(embedIndex++).id();
                    spans.add(TextSpan.of(Objects.requireNonNull(measuredEmbeds.get(id))));
                }
            }
        }

        // 3. Shape and lay out the paragraph once with the exact measured inline objects.
        paragraph.setMeasureSpans(spans, copyTexts);
        LayoutMetrics paragraphMetrics = cx.layout(paragraph, constraints, cx.parentUsesBaseline());
        cx.place(paragraph, 0f, 0f);

        // 4. Place visible (non-truncated) embeds at their layout coordinates and exclude truncated widgets.
        @Nullable TextLayoutResult result = paragraph.lastLayoutResult();
        int visibleLines = result == null ? 0 : result.lines().size();
        var nextActive = new ArrayList<Widget>(embedSlots.size() + 1);
        nextActive.add(paragraph);
        if (result != null) {
            for (PlacedInlineEmbed placed : result.inlineEmbeds()) {
                if (placed.lineIndex() >= visibleLines) continue;
                @Nullable Widget child = widgetById.get(placed.embed().id());
                if (child == null) continue;
                cx.place(child, placed.bounds().x(), placed.bounds().y());
                nextActive.add(child);
            }
        }
        activeChildren = List.copyOf(nextActive);
        return paragraphMetrics;
    }

    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        if (!inline) {
            return cx.intrinsic(paragraph);
        }
        float embedSum = 0f;
        float embedMax = 0f;
        for (var slot : embedSlots) {
            float e = cx.intrinsic(slot.widget());
            embedSum += e;
            embedMax = Math.max(embedMax, e);
        }
        float prose = cx.intrinsic(paragraph);
        return kind == IntrinsicKind.MIN_INLINE ? Math.max(prose, embedMax) : prose + embedSum;
    }
}
