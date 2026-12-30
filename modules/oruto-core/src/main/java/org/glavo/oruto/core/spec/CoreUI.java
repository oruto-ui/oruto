package org.glavo.oruto.core.spec;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.ComponentSpec;
import org.glavo.oruto.core.component.View;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.data.ListDeltaSource;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.core.environment.RedactionReasons;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.widgets.FloatingItem;
import org.glavo.oruto.core.widgets.FlowTableRow;
import org.glavo.oruto.core.widgets.GridPlacement;
import org.glavo.oruto.core.widgets.GridTrack;
import org.glavo.oruto.core.widgets.InlineAlignment;
import org.glavo.oruto.core.widgets.InlineItem;
import org.glavo.oruto.core.widgets.TextSpan;
import org.glavo.oruto.scene.MeshGradient;
import org.glavo.oruto.scene.NinePatch;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Concise static factory entry point for {@code oruto-core} declarative specs.
///
/// Designed for {@code import static org.glavo.oruto.core.spec.CoreUI.*;} in minimal core-only apps.
@NotNullByDefault
public final class CoreUI {
    /// Non-instantiable namespace.
    private CoreUI() {}

    /// Creates an empty {@link BoxSpec}.
    public static BoxSpec box() { return BoxSpec.create(); }

    /// Creates a {@link BoxSpec} wrapping {@code child}.
    public static BoxSpec box(WidgetSpec child) { return BoxSpec.of(child); }

    /// Creates an empty column {@link FlexSpec}.
    public static FlexSpec column() { return FlexSpec.column(); }

    /// Creates a column {@link FlexSpec} containing {@code children}.
    public static FlexSpec column(WidgetSpec... children) { return FlexSpec.column().children(children); }

    /// Creates an empty row {@link FlexSpec}.
    public static FlexSpec row() { return FlexSpec.row(); }

    /// Creates a row {@link FlexSpec} containing {@code children}.
    public static FlexSpec row(WidgetSpec... children) { return FlexSpec.row().children(children); }

    /// Creates an empty {@link StackSpec}.
    public static StackSpec stack() { return StackSpec.create(); }

    /// Creates a {@link StackSpec} containing {@code children}.
    public static StackSpec stack(WidgetSpec... children) { return StackSpec.of(children); }

    /// Creates a {@link WrapSpec} containing {@code children}.
    public static WrapSpec wrap(WidgetSpec... children) { return WrapSpec.of(children); }

    /// Creates a {@link SafeAreaSpec} protecting {@code child}.
    public static SafeAreaSpec safeArea(WidgetSpec child) { return SafeAreaSpec.of(child); }

    /// Creates a {@link ReadableStageSpec} centering {@code child}.
    public static ReadableStageSpec readableStage(WidgetSpec child) { return ReadableStageSpec.of(child); }

    /// Creates a {@link ViewThatFitsSpec} across {@code candidates}.
    public static ViewThatFitsSpec viewThatFits(WidgetSpec... candidates) { return ViewThatFitsSpec.of(candidates); }

    /// Creates an empty {@link GridSpec}.
    public static GridSpec grid() { return GridSpec.create(); }

    /// Creates a {@link GridSpec} configured with explicit column tracks.
    public static GridSpec grid(GridTrack... columns) { return GridSpec.of(columns); }

    /// Wraps {@code child} with {@code placement} metadata for a {@link GridSpec}.
    public static GridPlacementSpec cell(WidgetSpec child, GridPlacement placement) {
        return GridPlacementSpec.of(child, placement);
    }

    /// Creates an empty {@link FlowTableSpec}.
    public static FlowTableSpec flowTable() { return FlowTableSpec.create(); }

    /// Creates a {@link FlowTableSpec} populated with {@code rows}.
    public static FlowTableSpec flowTable(FlowTableRow... rows) { return FlowTableSpec.of(rows); }

    /// Creates a {@link FlowTableSpec} populated with {@code rows}.
    public static FlowTableSpec flowTable(List<FlowTableRow> rows) { return FlowTableSpec.of(rows); }

    /// Creates an {@link ExclusionFlowSpec} wrapping {@code body} around {@code floats}.
    public static ExclusionFlowSpec exclusionFlow(WidgetSpec body, FloatingItem... floats) {
        return ExclusionFlowSpec.of(body, floats);
    }

    /// Creates an {@link ExclusionFlowSpec} wrapping {@code body} around {@code floats}.
    public static ExclusionFlowSpec exclusionFlow(WidgetSpec body, List<FloatingItem> floats) {
        return ExclusionFlowSpec.of(body, floats);
    }

    /// Creates a static {@link TextSpec}.
    public static TextSpec text(String value) { return TextSpec.of(value); }

    /// Creates a reactive {@link TextSpec} bound directly to {@code signal}.
    public static TextSpec text(ReadableSignal<String> signal) { return TextSpec.of(signal); }

    /// Creates a static {@link RichTextSpec}.
    public static RichTextSpec richText(TextSpan... spans) { return RichTextSpec.of(spans); }

    /// Creates a static {@link RichTextSpec} from a list of spans.
    public static RichTextSpec richText(List<TextSpan> spans) { return RichTextSpec.of(spans); }

    /// Creates a reactive {@link RichTextSpec}.
    public static RichTextSpec richText(ReadableSignal<@Unmodifiable List<TextSpan>> signal) {
        return RichTextSpec.of(signal);
    }

    /// Creates a static {@link TextFlowSpec}.
    public static TextFlowSpec textFlow(InlineItem... items) {
        return TextFlowSpec.of(items);
    }

    /// Creates a static {@link TextFlowSpec} from a list of items.
    public static TextFlowSpec textFlow(List<InlineItem> items) {
        return TextFlowSpec.of(items);
    }

    /// Creates a reactive {@link TextFlowSpec}.
    public static TextFlowSpec textFlow(ReadableSignal<@Unmodifiable List<InlineItem>> signal) {
        return TextFlowSpec.of(signal);
    }

    /// Creates a plain text {@link InlineItem}.
    public static InlineItem.Text inlineText(String text) {
        return InlineItem.text(text);
    }

    /// Creates a styled span {@link InlineItem}.
    public static InlineItem.Text inlineText(TextSpan span) {
        return InlineItem.text(span);
    }

    /// Creates a baseline-aligned inline widget {@link InlineItem}.
    public static InlineItem.Embed inlineEmbed(WidgetSpec widget) {
        return InlineItem.embed(widget);
    }

    /// Creates an aligned inline widget {@link InlineItem} with explicit clipboard copy text.
    public static InlineItem.Embed inlineEmbed(WidgetSpec widget, InlineAlignment alignment, String copyText) {
        return InlineItem.embed(widget, alignment, copyText);
    }

    /// Creates an {@link ImageSpec}.
    public static ImageSpec image(ImageResourceId id, Size intrinsicSize) {
        return ImageSpec.of(id, intrinsicSize);
    }

    /// Creates a 9-patch {@link ImageSpec}.
    public static ImageSpec ninePatch(NinePatch patch) { return ImageSpec.ninePatch(patch); }

    /// Creates a static {@link MeshGradientSpec}.
    public static MeshGradientSpec meshGradient(MeshGradient gradient) { return MeshGradientSpec.of(gradient); }

    /// Creates a vertical {@link ScrollViewSpec}.
    public static ScrollViewSpec scrollView(WidgetSpec child) { return ScrollViewSpec.vertical(child); }

    /// Creates a vertical {@link ScrollViewSpec} bound to {@code controller}.
    public static ScrollViewSpec scrollView(ScrollController controller, WidgetSpec child) {
        return ScrollViewSpec.vertical(controller, child);
    }

    /// Creates a {@link VirtualListSpec} backed by a {@link ListDeltaSource}.
    public static <T> VirtualListSpec<T> virtualList(
            ListDeltaSource<T> source,
            Function<? super T, ?> keyOf,
            java.util.function.BiFunction<ReadableSignal<T>, org.glavo.oruto.base.reactive.ReadableIntSignal, ? extends WidgetSpec> itemBuilder
    ) {
        return VirtualListSpec.of(source, keyOf, itemBuilder);
    }

    /// Creates a {@link ShowSpec} driven by a primitive boolean signal.
    public static ShowSpec show(ReadableBooleanSignal condition, Supplier<? extends WidgetSpec> builder) {
        return ShowSpec.when(condition, builder);
    }

    /// Creates a {@link ShowSpec} driven by a boolean supplier.
    public static ShowSpec show(BooleanSupplier condition, Supplier<? extends WidgetSpec> builder) {
        return ShowSpec.when(condition, builder);
    }

    /// Creates a keyed {@link SwitchSpec} branching on {@code selector}.
    public static <K> SwitchSpec<K> branch(ReadableSignal<K> selector, Function<? super K, ? extends WidgetSpec> builder) {
        return SwitchSpec.of(selector, builder);
    }

    /// Adapts a fresh-instance widget factory into a reusable {@link WidgetSpec}.
    public static WidgetSpec component(Supplier<? extends WidgetSource> factory) {
        return ComponentSpec.of(factory);
    }

    /// Adapts a {@link BuildContext} builder lambda into a reusable {@link View}.
    public static View scoped(Function<BuildContext, ? extends WidgetSource> builder) {
        return ComponentSpec.build(builder);
    }

    /// Overrides a single environment key for {@code child}.
    public static <T> EnvironmentSpec withEnvironment(EnvironmentKey<T> key, T value, WidgetSpec child) {
        return EnvironmentSpec.with(key, value, child);
    }

    /// Applies redaction reasons to {@code child}.
    public static EnvironmentSpec redacted(RedactionReasons reasons, WidgetSpec child) {
        return EnvironmentSpec.redact(reasons, child);
    }

    /// Wraps {@code child} with a flex-grow factor.
    public static FlexItemSpec grow(float factor, WidgetSpec child) {
        return FlexItemSpec.grow(factor, child);
    }
}
