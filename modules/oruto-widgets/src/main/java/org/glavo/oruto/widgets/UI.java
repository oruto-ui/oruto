package org.glavo.oruto.widgets;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.View;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.core.environment.RedactionReasons;
import org.glavo.oruto.core.control.TextFormatter;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.spec.BoxSpec;
import org.glavo.oruto.core.spec.CoreUI;
import org.glavo.oruto.core.spec.EnvironmentSpec;
import org.glavo.oruto.core.spec.FlexItemSpec;
import org.glavo.oruto.core.spec.ExclusionFlowSpec;
import org.glavo.oruto.core.spec.FlexSpec;
import org.glavo.oruto.core.spec.FlowTableSpec;
import org.glavo.oruto.core.spec.GridPlacementSpec;
import org.glavo.oruto.core.spec.GridSpec;
import org.glavo.oruto.core.spec.ImageSpec;
import org.glavo.oruto.core.spec.MeshGradientSpec;
import org.glavo.oruto.core.spec.ReadableStageSpec;
import org.glavo.oruto.core.spec.RichTextSpec;
import org.glavo.oruto.core.spec.SafeAreaSpec;
import org.glavo.oruto.core.spec.ScrollViewSpec;
import org.glavo.oruto.core.spec.ShowSpec;
import org.glavo.oruto.core.spec.StackSpec;
import org.glavo.oruto.core.spec.SwitchSpec;
import org.glavo.oruto.core.spec.TextFlowSpec;
import org.glavo.oruto.core.spec.TextSpec;
import org.glavo.oruto.core.spec.ViewThatFitsSpec;
import org.glavo.oruto.core.spec.WrapSpec;
import org.glavo.oruto.core.widgets.FloatingItem;
import org.glavo.oruto.core.widgets.FlowTableRow;
import org.glavo.oruto.core.widgets.GridPlacement;
import org.glavo.oruto.core.widgets.GridTrack;
import org.glavo.oruto.core.widgets.InlineAlignment;
import org.glavo.oruto.core.widgets.InlineItem;
import org.glavo.oruto.core.widgets.TextSpan;
import org.glavo.oruto.scene.MeshGradient;
import org.glavo.oruto.scene.NinePatch;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.spec.ActionButtonSpec;
import org.glavo.oruto.widgets.spec.AvatarSpec;
import org.glavo.oruto.widgets.spec.BadgeSpec;
import org.glavo.oruto.widgets.spec.ButtonBarSpec;
import org.glavo.oruto.widgets.spec.CheckboxSpec;
import org.glavo.oruto.widgets.spec.ComboBoxSpec;
import org.glavo.oruto.widgets.spec.DialogSpec;
import org.glavo.oruto.widgets.spec.DisclosureSpec;
import org.glavo.oruto.widgets.spec.DividerSpec;
import org.glavo.oruto.widgets.spec.FormattedTextFieldSpec;
import org.glavo.oruto.widgets.spec.IconButtonSpec;
import org.glavo.oruto.widgets.spec.NumberFieldSpec;
import org.glavo.oruto.widgets.spec.NumericTextSpec;
import org.glavo.oruto.widgets.spec.PopoverSpec;
import org.glavo.oruto.widgets.spec.ProgressBarSpec;
import org.glavo.oruto.widgets.spec.RadioGroupSpec;
import org.glavo.oruto.widgets.spec.SheetSpec;
import org.glavo.oruto.widgets.spec.SliderSpec;
import org.glavo.oruto.widgets.spec.SpinnerSpec;
import org.glavo.oruto.widgets.spec.SplitPaneSpec;
import org.glavo.oruto.widgets.spec.TabsSpec;
import org.glavo.oruto.widgets.spec.TeachingTipSpec;
import org.glavo.oruto.widgets.spec.TextFieldSpec;
import org.glavo.oruto.widgets.spec.ToggleSwitchSpec;
import org.glavo.oruto.widgets.spec.TooltipSpec;
import org.glavo.oruto.widgets.spec.TypedDialogSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Unified declarative static entry point combining {@link CoreUI} and {@code oruto-widgets} specs.
///
/// Intended for {@code import static org.glavo.oruto.widgets.UI.*;} in desktop and application code.
/// Only references {@code oruto-core} and {@code oruto-widgets}; optional extension modules expose
/// their own isolated entry points ({@code CollectionUI}, {@code EditorUI}, {@code SVGUI},
/// {@code DockingUI}, {@code CanvasUI}).
@NotNullByDefault
public final class UI {
    /// Non-instantiable namespace.
    private UI() {}

    // --- Core layout & primitives (delegating to CoreUI) ---

    /// Creates an empty {@link BoxSpec}.
    public static BoxSpec box() { return CoreUI.box(); }

    /// Creates a {@link BoxSpec} wrapping {@code child}.
    public static BoxSpec box(WidgetSpec child) { return CoreUI.box(child); }

    /// Creates an empty column {@link FlexSpec}.
    public static FlexSpec column() { return CoreUI.column(); }

    /// Creates a column {@link FlexSpec} containing {@code children}.
    public static FlexSpec column(WidgetSpec... children) { return CoreUI.column(children); }

    /// Creates an empty row {@link FlexSpec}.
    public static FlexSpec row() { return CoreUI.row(); }

    /// Creates a row {@link FlexSpec} containing {@code children}.
    public static FlexSpec row(WidgetSpec... children) { return CoreUI.row(children); }

    /// Creates an empty {@link StackSpec}.
    public static StackSpec stack() { return CoreUI.stack(); }

    /// Creates a {@link StackSpec} containing {@code children}.
    public static StackSpec stack(WidgetSpec... children) { return CoreUI.stack(children); }

    /// Creates a {@link WrapSpec} containing {@code children}.
    public static WrapSpec wrap(WidgetSpec... children) { return CoreUI.wrap(children); }

    /// Creates a {@link SafeAreaSpec} protecting {@code child}.
    public static SafeAreaSpec safeArea(WidgetSpec child) { return CoreUI.safeArea(child); }

    /// Creates a {@link ReadableStageSpec} centering {@code child}.
    public static ReadableStageSpec readableStage(WidgetSpec child) { return CoreUI.readableStage(child); }

    /// Creates a {@link ViewThatFitsSpec} across {@code candidates}.
    public static ViewThatFitsSpec viewThatFits(WidgetSpec... candidates) { return CoreUI.viewThatFits(candidates); }

    /// Creates an empty {@link GridSpec}.
    public static GridSpec grid() { return CoreUI.grid(); }

    /// Creates a {@link GridSpec} configured with explicit column tracks.
    public static GridSpec grid(GridTrack... columns) { return CoreUI.grid(columns); }

    /// Wraps {@code child} with {@code placement} metadata for a {@link GridSpec}.
    public static GridPlacementSpec cell(WidgetSpec child, GridPlacement placement) {
        return CoreUI.cell(child, placement);
    }

    /// Creates an empty {@link FlowTableSpec}.
    public static FlowTableSpec flowTable() { return CoreUI.flowTable(); }

    /// Creates a {@link FlowTableSpec} populated with {@code rows}.
    public static FlowTableSpec flowTable(FlowTableRow... rows) { return CoreUI.flowTable(rows); }

    /// Creates a {@link FlowTableSpec} populated with {@code rows}.
    public static FlowTableSpec flowTable(List<FlowTableRow> rows) { return CoreUI.flowTable(rows); }

    /// Creates an {@link ExclusionFlowSpec} wrapping {@code body} around {@code floats}.
    public static ExclusionFlowSpec exclusionFlow(WidgetSpec body, FloatingItem... floats) {
        return CoreUI.exclusionFlow(body, floats);
    }

    /// Creates an {@link ExclusionFlowSpec} wrapping {@code body} around {@code floats}.
    public static ExclusionFlowSpec exclusionFlow(WidgetSpec body, List<FloatingItem> floats) {
        return CoreUI.exclusionFlow(body, floats);
    }

    /// Creates a static {@link TextSpec}.
    public static TextSpec text(String value) { return CoreUI.text(value); }

    /// Creates a static {@link TextFlowSpec}.
    public static TextFlowSpec textFlow(InlineItem... items) { return CoreUI.textFlow(items); }

    /// Creates a static {@link TextFlowSpec} from a list of items.
    public static TextFlowSpec textFlow(List<InlineItem> items) { return CoreUI.textFlow(items); }

    /// Creates a reactive {@link TextFlowSpec}.
    public static TextFlowSpec textFlow(ReadableSignal<@Unmodifiable List<InlineItem>> signal) {
        return CoreUI.textFlow(signal);
    }

    /// Creates a plain text {@link InlineItem}.
    public static InlineItem.Text inlineText(String text) { return CoreUI.inlineText(text); }

    /// Creates a styled span {@link InlineItem}.
    public static InlineItem.Text inlineText(TextSpan span) { return CoreUI.inlineText(span); }

    /// Creates a baseline-aligned inline widget {@link InlineItem}.
    public static InlineItem.Embed inlineEmbed(WidgetSpec widget) { return CoreUI.inlineEmbed(widget); }

    /// Creates an aligned inline widget {@link InlineItem} with explicit clipboard copy text.
    public static InlineItem.Embed inlineEmbed(WidgetSpec widget, InlineAlignment alignment, String copyText) {
        return CoreUI.inlineEmbed(widget, alignment, copyText);
    }

    /// Creates a reactive {@link TextSpec} bound directly to {@code signal}.
    public static TextSpec text(ReadableSignal<String> signal) { return CoreUI.text(signal); }

    /// Creates a static {@link RichTextSpec}.
    public static RichTextSpec richText(TextSpan... spans) { return CoreUI.richText(spans); }

    /// Creates a static {@link RichTextSpec} from a span list.
    public static RichTextSpec richText(List<TextSpan> spans) { return CoreUI.richText(spans); }

    /// Creates a reactive {@link RichTextSpec}.
    public static RichTextSpec richText(ReadableSignal<@Unmodifiable List<TextSpan>> signal) {
        return CoreUI.richText(signal);
    }

    /// Creates an {@link ImageSpec}.
    public static ImageSpec image(ImageResourceId id, Size intrinsicSize) { return CoreUI.image(id, intrinsicSize); }

    /// Creates a 9-patch {@link ImageSpec}.
    public static ImageSpec ninePatch(NinePatch patch) { return CoreUI.ninePatch(patch); }

    /// Creates a {@link MeshGradientSpec}.
    public static MeshGradientSpec meshGradient(MeshGradient gradient) { return CoreUI.meshGradient(gradient); }

    /// Creates a vertical {@link ScrollViewSpec}.
    public static ScrollViewSpec scrollView(WidgetSpec child) { return CoreUI.scrollView(child); }

    /// Creates a vertical {@link ScrollViewSpec} bound to {@code controller}.
    public static ScrollViewSpec scrollView(ScrollController controller, WidgetSpec child) {
        return CoreUI.scrollView(controller, child);
    }

    /// Creates a {@link ShowSpec} driven by a primitive boolean signal.
    public static ShowSpec show(ReadableBooleanSignal condition, Supplier<? extends WidgetSpec> builder) {
        return CoreUI.show(condition, builder);
    }

    /// Creates a {@link ShowSpec} driven by a boolean supplier.
    public static ShowSpec show(BooleanSupplier condition, Supplier<? extends WidgetSpec> builder) {
        return CoreUI.show(condition, builder);
    }

    /// Creates a keyed {@link SwitchSpec} branching on {@code selector}.
    public static <K> SwitchSpec<K> branch(ReadableSignal<K> selector, Function<? super K, ? extends WidgetSpec> builder) {
        return CoreUI.branch(selector, builder);
    }

    /// Adapts a fresh-instance widget factory into a reusable {@link WidgetSpec}.
    public static WidgetSpec component(Supplier<? extends WidgetSource> factory) {
        return CoreUI.component(factory);
    }

    /// Adapts a {@link BuildContext} builder lambda into a reusable {@link View}.
    public static View scoped(Function<BuildContext, ? extends WidgetSource> builder) {
        return CoreUI.scoped(builder);
    }

    /// Overrides a single environment key for {@code child}.
    public static <T> EnvironmentSpec withEnvironment(EnvironmentKey<T> key, T value, WidgetSpec child) {
        return CoreUI.withEnvironment(key, value, child);
    }

    /// Applies redaction reasons to {@code child}.
    public static EnvironmentSpec redacted(RedactionReasons reasons, WidgetSpec child) {
        return CoreUI.redacted(reasons, child);
    }

    /// Wraps {@code child} with a flex-grow factor.
    public static FlexItemSpec grow(float factor, WidgetSpec child) {
        return CoreUI.grow(factor, child);
    }

    // --- Pilot core controls ---

    /// Creates an {@link ActionButtonSpec} with a static label.
    public static ActionButtonSpec button(String label, Runnable onClick) {
        return ActionButtonSpec.of(label, onClick);
    }

    /// Creates an {@link ActionButtonSpec} with a reactive label signal.
    public static ActionButtonSpec button(ReadableSignal<String> label, Runnable onClick) {
        return ActionButtonSpec.of(label, onClick);
    }

    /// Creates an {@link ActionButtonSpec} backed by a {@link UIAction}.
    public static ActionButtonSpec button(UIAction action) {
        return ActionButtonSpec.of(action);
    }

    /// Creates an {@link IconButtonSpec}.
    public static IconButtonSpec iconButton(StandardIcon icon, String accessibleName, Runnable onClick) {
        return IconButtonSpec.of(icon, accessibleName, onClick);
    }

    /// Creates a {@link DialogSpec} bound to {@code controller}.
    public static DialogSpec dialog(DialogController controller, String title, WidgetSpec body) {
        return DialogSpec.of(controller, title, body);
    }

    /// Creates a controlled {@link DialogSpec}.
    public static DialogSpec dialog(ReadableBooleanSignal visible, Consumer<Boolean> onVisibleChange,
                                    String title, WidgetSpec body) {
        return DialogSpec.controlled(visible, onVisibleChange, title, body);
    }

    /// Creates an asynchronous typed multi-role {@link TypedDialogSpec}.
    public static <R extends @Nullable Object> TypedDialogSpec<R> dialog(
            TypedDialogController<R> controller,
            String title,
            WidgetSpec body,
            List<DialogAction<R>> actions
    ) {
        return TypedDialogSpec.of(controller, title, body, actions);
    }

    /// Creates an asynchronous typed multi-role {@link TypedDialogSpec}.
    @SafeVarargs
    public static <R extends @Nullable Object> TypedDialogSpec<R> dialog(
            TypedDialogController<R> controller,
            String title,
            WidgetSpec body,
            DialogAction<R>... actions
    ) {
        return TypedDialogSpec.of(controller, title, body, List.of(actions));
    }

    /// Creates a platform-aware multi-role {@link ButtonBarSpec}.
    public static ButtonBarSpec buttonBar(List<ButtonBarItem> items) {
        return ButtonBarSpec.of(items);
    }

    /// Creates a platform-aware multi-role {@link ButtonBarSpec}.
    public static ButtonBarSpec buttonBar(ButtonBarItem... items) {
        return ButtonBarSpec.of(items);
    }

    /// Creates a {@link PopoverSpec} bound to {@code controller}.
    public static PopoverSpec popover(PopoverController controller, WidgetSpec anchor,
                                      Supplier<? extends WidgetSpec> content) {
        return PopoverSpec.of(controller, anchor, content);
    }

    /// Creates a controlled {@link PopoverSpec}.
    public static PopoverSpec popover(ReadableBooleanSignal open, Consumer<Boolean> onOpenChange,
                                      WidgetSpec anchor, Supplier<? extends WidgetSpec> content) {
        return PopoverSpec.controlled(open, onOpenChange, anchor, content);
    }

    /// Creates a {@link SheetSpec} bound to {@code controller}.
    public static SheetSpec sheet(SheetController controller, WidgetSpec content) {
        return SheetSpec.of(controller, content);
    }

    /// Creates a controlled {@link SheetSpec}.
    public static SheetSpec sheet(ReadableSignal<@Nullable PresentationDetent> activeDetent,
                                  Consumer<@Nullable PresentationDetent> onDetentChange,
                                  WidgetSpec content) {
        return SheetSpec.controlled(activeDetent, onDetentChange, content);
    }

    /// Creates a static {@link TooltipSpec}.
    public static TooltipSpec tooltip(WidgetSpec target, String text) {
        return TooltipSpec.of(target, text);
    }

    /// Creates a reactive {@link TooltipSpec}.
    public static TooltipSpec tooltip(WidgetSpec target, ReadableSignal<String> text) {
        return TooltipSpec.of(target, text);
    }

    /// Returns an orientation-adaptive {@link DividerSpec}.
    public static DividerSpec divider() { return DividerSpec.auto(); }

    /// Creates a neutral text {@link BadgeSpec}.
    public static BadgeSpec badge(String text) { return BadgeSpec.of(text); }

    /// Creates a toned text {@link BadgeSpec}.
    public static BadgeSpec badge(String text, Tone tone) { return BadgeSpec.of(text, tone); }

    /// Creates a reactive text {@link BadgeSpec}.
    public static BadgeSpec badge(ReadableSignal<String> text) { return BadgeSpec.of(text); }

    /// Creates a reactive count {@link BadgeSpec}.
    public static BadgeSpec badgeCount(ReadableIntSignal count, int max) { return BadgeSpec.count(count, max); }

    /// Creates an {@link AvatarSpec} derived from {@code name}.
    public static AvatarSpec avatar(String name) { return AvatarSpec.of(name); }

    /// Returns a {@link SpinnerSpec}.
    public static SpinnerSpec spinner() { return SpinnerSpec.create(); }

    /// Creates a determinate {@link ProgressBarSpec}.
    public static ProgressBarSpec progressBar(float value) { return ProgressBarSpec.of(value); }

    /// Creates a reactive determinate {@link ProgressBarSpec}.
    public static ProgressBarSpec progressBar(ReadableFloatSignal signal) { return ProgressBarSpec.of(signal); }

    /// Returns an indeterminate {@link ProgressBarSpec}.
    public static ProgressBarSpec indeterminateProgress() { return ProgressBarSpec.indeterminate(); }

    // --- Form, input, navigation & layout controls ---

    /// Creates a {@link TextFieldSpec} bound to {@code controller}.
    public static TextFieldSpec textField(TextInputController controller) {
        return TextFieldSpec.of(controller);
    }

    /// Creates a controlled {@link TextFieldSpec}.
    public static TextFieldSpec textField(ReadableSignal<String> source, Consumer<String> onChange) {
        return TextFieldSpec.controlled(source, onChange);
    }

    /// Creates an uncontrolled {@link NumberFieldSpec}.
    public static NumberFieldSpec numberField(double initial) {
        return NumberFieldSpec.of(initial);
    }

    /// Creates a controlled {@link NumberFieldSpec}.
    public static NumberFieldSpec numberField(ReadableSignal<Double> source, Consumer<Double> onChange) {
        return NumberFieldSpec.controlled(source, onChange);
    }

    /// Creates an uncontrolled {@link CheckboxSpec}.
    public static CheckboxSpec checkbox(String label, CheckState initial) {
        return CheckboxSpec.of(label, initial);
    }

    /// Creates a controlled {@link CheckboxSpec}.
    public static CheckboxSpec checkbox(String label, ReadableSignal<CheckState> source,
                                        Consumer<CheckState> onChange) {
        return CheckboxSpec.controlled(label, source, onChange);
    }

    /// Creates an uncontrolled {@link ToggleSwitchSpec}.
    public static ToggleSwitchSpec toggleSwitch(String label, boolean initial) {
        return ToggleSwitchSpec.of(label, initial);
    }

    /// Creates a controlled {@link ToggleSwitchSpec}.
    public static ToggleSwitchSpec toggleSwitch(String label, ReadableBooleanSignal source,
                                                Consumer<Boolean> onChange) {
        return ToggleSwitchSpec.controlled(label, source, onChange);
    }

    /// Creates an uncontrolled {@link SliderSpec}.
    public static SliderSpec slider(double min, double max, double step, double initial) {
        return SliderSpec.of(min, max, step, initial);
    }

    /// Creates a controlled {@link SliderSpec}.
    public static SliderSpec slider(double min, double max, double step,
                                    ReadableSignal<Double> source, Consumer<Double> onChange) {
        return SliderSpec.controlled(min, max, step, source, onChange);
    }

    /// Creates an uncontrolled {@link ComboBoxSpec}.
    public static <T> ComboBoxSpec<T> comboBox(List<T> items, Function<T, String> label, T initial) {
        return ComboBoxSpec.of(items, label, initial);
    }

    /// Creates a controlled {@link ComboBoxSpec}.
    public static <T> ComboBoxSpec<T> comboBox(List<T> items, Function<T, String> label,
                                               ReadableSignal<T> source, Consumer<T> onChange) {
        return ComboBoxSpec.controlled(items, label, source, onChange);
    }

    /// Creates an uncontrolled {@link RadioGroupSpec}.
    public static <T> RadioGroupSpec<T> radioGroup(List<RadioOption<T>> options, @Nullable T initial) {
        return RadioGroupSpec.of(options, initial);
    }

    /// Creates a controlled {@link RadioGroupSpec}.
    public static <T> RadioGroupSpec<T> radioGroup(List<RadioOption<T>> options,
                                                   ReadableSignal<@Nullable T> source,
                                                   Consumer<T> onChange) {
        return RadioGroupSpec.controlled(options, source, onChange);
    }

    /// Creates an uncontrolled {@link TabsSpec}.
    public static <K> TabsSpec<K> tabs(List<TabItem<K>> items, K initial) {
        return TabsSpec.of(items, initial);
    }

    /// Creates a controlled {@link TabsSpec}.
    public static <K> TabsSpec<K> tabs(List<TabItem<K>> items, ReadableSignal<K> selected, Consumer<K> onChange) {
        return TabsSpec.controlled(items, selected, onChange);
    }

    /// Creates a {@link DisclosureSpec} bound to {@code controller}.
    public static DisclosureSpec disclosure(DisclosureController controller, String title,
                                            Supplier<? extends WidgetSpec> content) {
        return DisclosureSpec.of(controller, title, content);
    }

    /// Creates a controlled {@link DisclosureSpec}.
    public static DisclosureSpec disclosure(String title, ReadableSignal<Boolean> expanded,
                                            Consumer<Boolean> onToggle,
                                            Supplier<? extends WidgetSpec> content) {
        return DisclosureSpec.controlled(title, expanded, onToggle, content);
    }

    /// Creates a {@link TeachingTipSpec} bound to {@code controller}.
    public static TeachingTipSpec teachingTip(TeachingTipController controller, String title, String subtitle) {
        return TeachingTipSpec.of(controller, title, subtitle);
    }

    /// Creates a horizontal {@link SplitPaneSpec}.
    public static SplitPaneSpec splitHorizontal(WidgetSpec first, WidgetSpec second) {
        return SplitPaneSpec.horizontal(first, second);
    }

    /// Creates a vertical {@link SplitPaneSpec}.
    public static SplitPaneSpec splitVertical(WidgetSpec first, WidgetSpec second) {
        return SplitPaneSpec.vertical(first, second);
    }

    /// Creates a static {@link NumericTextSpec}.
    public static NumericTextSpec numericText(String text) {
        return NumericTextSpec.of(text);
    }

    /// Creates a typed {@link FormattedTextFieldSpec} bound to {@code controller} and {@code formatter}.
    public static <T extends @Nullable Object> FormattedTextFieldSpec<T> formattedTextField(
            FormattedTextController<T> controller,
            TextFormatter<T> formatter
    ) {
        return FormattedTextFieldSpec.of(controller, formatter);
    }

    /// Creates a controlled typed {@link FormattedTextFieldSpec} bound to {@code value}.
    public static <T extends @Nullable Object> FormattedTextFieldSpec<T> formattedTextField(
            TextFormatter<T> formatter,
            ReadableSignal<@Nullable T> value,
            Consumer<@Nullable T> onValueChange
    ) {
        return FormattedTextFieldSpec.controlled(formatter, value, onValueChange);
    }

    /// Creates a reactive {@link NumericTextSpec}.
    public static NumericTextSpec numericText(ReadableSignal<String> signal) {
        return NumericTextSpec.of(signal);
    }
}
