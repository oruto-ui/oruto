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
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.EnvironmentScope;
import org.glavo.oruto.core.widgets.FlexItem;
import org.glavo.oruto.core.widgets.ExclusionFlow;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.FlowTable;
import org.glavo.oruto.core.widgets.GridCell;
import org.glavo.oruto.core.widgets.Grid;
import org.glavo.oruto.core.widgets.Image;
import org.glavo.oruto.core.widgets.MeshGradientView;
import org.glavo.oruto.core.widgets.ReadableStage;
import org.glavo.oruto.core.widgets.RichText;
import org.glavo.oruto.core.widgets.SafeArea;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Show;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.TextFlow;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.ViewThatFits;
import org.glavo.oruto.core.widgets.Wrap;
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

/// Unified declarative static entry point combining {@code oruto-core} and {@code oruto-widgets} declarative classes.
///
/// Intended for {@code import static org.glavo.oruto.widgets.UI.*;} in desktop and application code.
/// Only references {@code oruto-core} and {@code oruto-widgets}; optional extension modules expose
/// their own isolated entry points ({@code CollectionUI}, {@code EditorUI}, {@code SVGUI},
/// {@code DockingUI}, {@code CanvasUI}).
@NotNullByDefault
public final class UI {
    /// Non-instantiable namespace.
    private UI() {}

    // --- Core layout & primitives ---

    /// Creates an empty {@link Box}.
    public static Box box() { return Box.create(); }

    /// Creates a {@link Box} wrapping {@code child}.
    public static Box box(WidgetSpec child) { return Box.of(child); }

    /// Creates an empty column {@link Flex}.
    public static Flex column() { return Flex.column(); }

    /// Creates a column {@link Flex} containing {@code children}.
    public static Flex column(WidgetSpec... children) { return Flex.column(children); }

    /// Creates an empty row {@link Flex}.
    public static Flex row() { return Flex.row(); }

    /// Creates a row {@link Flex} containing {@code children}.
    public static Flex row(WidgetSpec... children) { return Flex.row(children); }

    /// Creates an empty {@link Stack}.
    public static Stack stack() { return Stack.create(); }

    /// Creates a {@link Stack} containing {@code children}.
    public static Stack stack(WidgetSpec... children) { return Stack.of(children); }

    /// Creates a {@link Wrap} containing {@code children}.
    public static Wrap wrap(WidgetSpec... children) { return Wrap.of(children); }

    /// Creates a {@link SafeArea} protecting {@code child}.
    public static SafeArea safeArea(WidgetSpec child) { return SafeArea.of(child); }

    /// Creates a {@link ReadableStage} centering {@code child}.
    public static ReadableStage readableStage(WidgetSpec child) { return ReadableStage.of(child); }

    /// Creates a {@link ViewThatFits} across {@code candidates}.
    public static ViewThatFits viewThatFits(WidgetSpec... candidates) { return ViewThatFits.of(candidates); }

    /// Creates an empty {@link Grid}.
    public static Grid grid() { return Grid.create(); }

    /// Creates a {@link Grid} configured with explicit column tracks.
    public static Grid grid(GridTrack... columns) { return Grid.of(columns); }

    /// Wraps {@code child} with {@code placement} metadata for a {@link Grid}.
    public static GridCell cell(WidgetSpec child, GridPlacement placement) {
        return Grid.cell(child, placement);
    }

    /// Creates an empty {@link FlowTable}.
    public static FlowTable flowTable() { return FlowTable.create(); }

    /// Creates a {@link FlowTable} populated with {@code rows}.
    public static FlowTable flowTable(FlowTableRow... rows) { return FlowTable.of(rows); }

    /// Creates a {@link FlowTable} populated with {@code rows}.
    public static FlowTable flowTable(List<FlowTableRow> rows) { return FlowTable.of(rows); }

    /// Creates an {@link ExclusionFlow} wrapping {@code body} around {@code floats}.
    public static ExclusionFlow exclusionFlow(WidgetSpec body, FloatingItem... floats) {
        return ExclusionFlow.of(body, floats);
    }

    /// Creates an {@link ExclusionFlow} wrapping {@code body} around {@code floats}.
    public static ExclusionFlow exclusionFlow(WidgetSpec body, List<FloatingItem> floats) {
        return ExclusionFlow.of(body, floats);
    }

    /// Creates a static {@link Text}.
    public static Text text(String value) { return Text.of(value); }

    /// Creates a static {@link TextFlow}.
    public static TextFlow textFlow(InlineItem... items) { return TextFlow.of(items); }

    /// Creates a static {@link TextFlow} from a list of items.
    public static TextFlow textFlow(List<InlineItem> items) { return TextFlow.of(items); }

    /// Creates a reactive {@link TextFlow}.
    public static TextFlow textFlow(ReadableSignal<@Unmodifiable List<InlineItem>> signal) {
        return TextFlow.of(signal);
    }

    /// Creates a plain text {@link InlineItem}.
    public static InlineItem.Text inlineText(String text) { return TextFlow.inlineText(text); }

    /// Creates a styled span {@link InlineItem}.
    public static InlineItem.Text inlineText(TextSpan span) { return TextFlow.inlineText(span); }

    /// Creates a baseline-aligned inline widget {@link InlineItem}.
    public static InlineItem.Embed inlineEmbed(WidgetSpec widget) { return TextFlow.inlineEmbed(widget); }

    /// Creates an aligned inline widget {@link InlineItem} with explicit clipboard copy text.
    public static InlineItem.Embed inlineEmbed(WidgetSpec widget, InlineAlignment alignment, String copyText) {
        return TextFlow.inlineEmbed(widget, alignment, copyText);
    }

    /// Creates a reactive {@link Text} bound directly to {@code signal}.
    public static Text text(ReadableSignal<String> signal) { return Text.of(signal); }

    /// Creates a static {@link RichText}.
    public static RichText richText(TextSpan... spans) { return RichText.of(spans); }

    /// Creates a static {@link RichText} from a span list.
    public static RichText richText(List<TextSpan> spans) { return RichText.of(spans); }

    /// Creates a reactive {@link RichText}.
    public static RichText richText(ReadableSignal<@Unmodifiable List<TextSpan>> signal) {
        return RichText.of(signal);
    }

    /// Creates an {@link Image}.
    public static Image image(ImageResourceId id, Size intrinsicSize) { return Image.of(id, intrinsicSize); }

    /// Creates a 9-patch {@link Image}.
    public static Image ninePatch(NinePatch patch) { return Image.ninePatch(patch); }

    /// Creates a {@link MeshGradientView}.
    public static MeshGradientView meshGradient(MeshGradient gradient) { return MeshGradientView.of(gradient); }

    /// Creates a vertical {@link ScrollView}.
    public static ScrollView scrollView(WidgetSpec child) { return ScrollView.vertical(child); }

    /// Creates a vertical {@link ScrollView} bound to {@code controller}.
    public static ScrollView scrollView(ScrollController controller, WidgetSpec child) {
        return ScrollView.vertical(controller, child);
    }

    /// Creates a {@link Show} driven by a primitive boolean signal.
    public static Show show(ReadableBooleanSignal condition, Supplier<? extends WidgetSpec> builder) {
        return Show.when(condition, builder);
    }

    /// Creates a {@link Show} driven by a boolean supplier.
    public static Show show(BooleanSupplier condition, Supplier<? extends WidgetSpec> builder) {
        return Show.when(condition, builder);
    }

    /// Creates a keyed {@link Switch} branching on {@code selector}.
    public static <K> Switch<K> branch(ReadableSignal<K> selector, Function<? super K, ? extends WidgetSpec> builder) {
        return Switch.of(selector, builder);
    }

    /// Adapts a fresh-instance widget factory into a reusable {@link WidgetSpec}.
    public static WidgetSpec component(Supplier<? extends WidgetSource> factory) {
        return WidgetSpec.fromFactory(factory);
    }

    /// Adapts a {@link BuildContext} builder lambda into a reusable {@link View}.
    public static View scoped(Function<BuildContext, ? extends WidgetSource> builder) {
        return View.of(builder);
    }

    /// Overrides a single environment key for {@code child}.
    public static <T> EnvironmentScope withEnvironment(EnvironmentKey<T> key, T value, WidgetSpec child) {
        return EnvironmentScope.with(key, value, child);
    }

    /// Applies redaction reasons to {@code child}.
    public static EnvironmentScope redacted(RedactionReasons reasons, WidgetSpec child) {
        return EnvironmentScope.redact(reasons, child);
    }

    /// Wraps {@code child} with a flex-grow factor.
    public static FlexItem grow(float factor, WidgetSpec child) {
        return FlexItem.grow(factor, child);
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
