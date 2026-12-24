package cloud.oruto.demo;

import cloud.oruto.base.geometry.CornerRadii;
import cloud.oruto.base.reactive.FloatSignal;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.animation.Easing;
import cloud.oruto.core.animation.SpringSpec;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.style.SpringTransition;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.style.TweenTransition;
import cloud.oruto.core.widgets.Alignment;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.core.widgets.Stack;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.i18n.LocaleFormatter;
import cloud.oruto.scene.Brush;
import cloud.oruto.widgets.ActionButton;
import cloud.oruto.widgets.CheckState;
import cloud.oruto.widgets.Checkbox;
import cloud.oruto.widgets.ComboBox;
import cloud.oruto.widgets.ContextMenu;
import cloud.oruto.widgets.Menu;
import cloud.oruto.widgets.MenuItem;
import cloud.oruto.widgets.ProgressBar;
import cloud.oruto.widgets.RadioGroup;
import cloud.oruto.widgets.RadioOption;
import cloud.oruto.widgets.Spinner;
import cloud.oruto.widgets.ToggleSwitch;
import cloud.oruto.widgets.icon.IconWidget;
import cloud.oruto.widgets.icon.StandardIcon;
import cloud.oruto.widgets.theme.ControlSize;
import cloud.oruto.widgets.theme.ControlStyle;
import cloud.oruto.widgets.theme.ControlVariant;
import cloud.oruto.widgets.theme.Theme;
import java.util.List;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;

/// Interactive gallery of Oruto control variants, menus, indicators, icons, and spring motion.
@NotNullByDefault
final class ControlsGalleryPage {
    /// Utility container only.
    private ControlsGalleryPage() {}

    /// Builds a 2x2 responsive gallery showcasing every built-in control family and transition primitive.
    static Widget build(StudioState state) {
        var m = state.messages();
        var lastAction = Signal.of(m.pgEmptyAction());
        FloatSignal progress = Signal.ofFloat(0.62f);
        var motionPreset = Signal.of(0);

        var row1 = Row.create().gap(16).crossAxisAlignment(CrossAxisAlignment.START)
                .children(FlexItem.grow(1).applyTo(buttonsCard(m, lastAction)),
                        FlexItem.grow(1).applyTo(selectionCard(m, lastAction)));
        var row2 = Row.create().gap(16).crossAxisAlignment(CrossAxisAlignment.START)
                .children(FlexItem.grow(1).applyTo(indicatorsCard(m, progress)),
                        FlexItem.grow(1).applyTo(motionCard(motionPreset, state)));

        return Column.create().gap(16).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(
                        StudioComponents.card(Row.create().gap(12).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                FlexItem.grow(1).applyTo(StudioComponents.sectionHeader(
                                        m.pgGallery(),
                                        m.pgGalleryDetail(),
                                        null)),
                                StudioComponents.badge(lastAction::get, StudioComponents.BadgeTone.INFORMATIVE))),
                        row1, row2);
    }

    /// Shows the activated button in the live action badge.
    private static ActionButton exampleButton(StudioMessages m, String label, Signal<String> lastAction) {
        return ActionButton.of(label, () -> lastAction.set(m.pgPressed(label)));
    }

    /// Card showcasing button variants, styles, sizes, icons, and disabled state.
    private static Widget buttonsCard(StudioMessages m, Signal<String> lastAction) {
        var fills = Row.create().gap(8).children(
                exampleButton(m, m.pgAccent(), lastAction)
                        .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL),
                exampleButton(m, m.pgPrimary(), lastAction)
                        .variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.FILL),
                exampleButton(m, m.pgDanger(), lastAction)
                        .variant(ControlVariant.NEGATIVE).controlStyle(ControlStyle.FILL),
                ActionButton.of(m.pgDisabled(), () -> {}).disabled(true));

        var outlines = Row.create().gap(8).children(
                exampleButton(m, m.pgOutline(), lastAction)
                        .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.OUTLINE),
                exampleButton(m, m.pgSecondary(), lastAction)
                        .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                exampleButton(m, m.pgQuiet(), lastAction)
                        .variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.QUIET));

        var sizes = Row.create().gap(8).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                exampleButton(m, m.pgSmall(), lastAction).size(ControlSize.S),
                exampleButton(m, m.pgMedium(), lastAction).size(ControlSize.M)
                        .leadingIcon(StandardIcon.SEARCH),
                exampleButton(m, m.pgLarge(), lastAction).size(ControlSize.L)
                        .trailingIcon(StandardIcon.CHEVRON_RIGHT));

        return StudioComponents.card(Column.create().gap(12).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.sectionHeader(m.pgButtons(), m.pgButtonsDetail(), null),
                fills, outlines, sizes));
    }

    /// Card showcasing checkboxes, toggles, radio groups, combo boxes, menus, and context menus.
    private static Widget selectionCard(StudioMessages m, Signal<String> lastAction) {
        Consumer<CheckState> updateCheck = v -> lastAction.set(switch (v) {
            case CHECKED -> m.pgChecked();
            case UNCHECKED -> m.pgUnchecked();
            case INDETERMINATE -> m.pgMixed();
        });
        var checks = Row.create().gap(14).children(
                Checkbox.of(m.pgChecked(), CheckState.CHECKED).onChange(updateCheck),
                Checkbox.of(m.pgMixed(), CheckState.INDETERMINATE).onChange(updateCheck),
                Checkbox.of(m.pgUnchecked(), CheckState.UNCHECKED).disabled(true));

        var toggles = Row.create().gap(16).children(
                ToggleSwitch.of(m.pgLiveSync(), true).onChange(v -> lastAction.set(v ? m.pgSyncOn() : m.pgSyncOff())),
                ToggleSwitch.of(m.pgLocked(), false).disabled(true));

        var radios = RadioGroup.of(List.of(
                new RadioOption<>("a", m.pgAuto(), false),
                new RadioOption<>("m", m.pgManual(), false),
                new RadioOption<>("x", m.pgLegacy(), true)), "a")
                .onChange(v -> lastAction.set(v.equals("a") ? m.pgAuto() : m.pgManual()));

        var menu = Menu.of(m.pgMenu(), List.of(
                new MenuItem(m.pgNewSession(), "Ctrl+N", false, () -> lastAction.set(m.pgNewSession())),
                new MenuItem(m.pgDuplicate(), "Ctrl+D", false, () -> lastAction.set(m.pgDuplicate())),
                MenuItem.separator(),
                new MenuItem(m.pgArchive(), "", true, () -> {}),
                new MenuItem(m.pgExportJson(), "Ctrl+E", false, () -> lastAction.set(m.pgExportJson()))));

        var choice = ComboBox.of(List.of(m.pgBalanced(), m.pgLowLatency(), m.pgHighQuality()), m.pgBalanced())
                .onChange(lastAction::set);

        var target = StudioComponents.subtleCard(TextWidget.of(m.pgContext()).maxLines(1));
        var menuBox = new ContextMenu(target, List.of(
                new MenuItem(m.pgInspect(), "", false, () -> lastAction.set(m.pgInspect())),
                new MenuItem(m.pgCopyLabel(), "Ctrl+C", false, () -> lastAction.set(m.pgCopyLabel())),
                MenuItem.separator(),
                new MenuItem(m.pgResetState(), "", false, () -> lastAction.set(m.pgResetState()))));

        return StudioComponents.card(Column.create().gap(11).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.sectionHeader(m.pgSelection(), m.pgSelectionDetail(), null),
                checks, toggles, radios,
                Row.create().gap(10).children(choice, menu),
                menuBox));
    }

    /// Card showcasing determinate progress, spinners, semantic badges, and vector icons.
    private static Widget indicatorsCard(StudioMessages m, FloatSignal progress) {
        var bar = ProgressBar.controlled(progress);
        var controls = Row.create().gap(8).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ActionButton.of(LocaleFormatter.formatPercent(m.locale(), -0.15, 0),
                        () -> progress.set(Math.max(0f, progress.peek() - 0.15f)))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of("+" + LocaleFormatter.formatPercent(m.locale(), 0.15, 0),
                        () -> progress.set(Math.min(1f, progress.peek() + 0.15f)))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of(m.reset(), () -> progress.set(0.62f))
                        .size(ControlSize.S).controlStyle(ControlStyle.QUIET),
                FlexItem.grow(1).applyTo(TextWidget.bind(() -> LocaleFormatter.formatPercent(m.locale(), progress.get(), 0))
                        .style(s -> s.fontSize(12.5f).fontWeight(600))));

        var spinners = Row.create().gap(14).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                Spinner.create().fixedSize(18, 18),
                Spinner.create().fixedSize(24, 24),
                Spinner.create().fixedSize(30, 30),
                StudioComponents.staticBadge(m.pgInfo(), StudioComponents.BadgeTone.INFORMATIVE),
                StudioComponents.staticBadge(m.pgOk(), StudioComponents.BadgeTone.POSITIVE),
                StudioComponents.staticBadge(m.pgWarn(), StudioComponents.BadgeTone.NOTICE),
                StudioComponents.staticBadge(m.pgError(), StudioComponents.BadgeTone.NEGATIVE));

        var icons = Row.create().gap(14).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                IconWidget.of(StandardIcon.CHECK).size(18),
                IconWidget.of(StandardIcon.SEARCH).size(18),
                IconWidget.of(StandardIcon.INFO).size(18),
                IconWidget.of(StandardIcon.WARNING).size(18),
                IconWidget.of(StandardIcon.ERROR).size(18),
                IconWidget.of(StandardIcon.SUCCESS).size(18),
                IconWidget.of(StandardIcon.CHEVRON_LEFT).size(18),
                IconWidget.of(StandardIcon.CHEVRON_RIGHT).size(18));

        return StudioComponents.card(Column.create().gap(13).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.sectionHeader(m.pgIndicators(), m.pgIndicatorsDetail(), null),
                bar, controls, StudioComponents.divider(false), spinners, icons));
    }

    /// Card demonstrating interruptible spring and tween style transitions.
    private static Widget motionCard(Signal<Integer> preset, StudioState state) {
        var m = state.messages();
        var previewText = TextWidget.bind(() -> switch (preset.get()) {
            case 1 -> m.pgSharpSpring();
            case 2 -> m.pgSoftOpacity();
            case 3 -> m.pgHeavyWeight();
            default -> m.pgPillSpring();
        }).maxLines(1);

        var stage = Box.create().height(state.vertical() ? 316 : 72).child(
                Stack.create().alignment(Alignment.CENTER).children(previewText));
        stage.style(s -> s
                .transition(StyleKey.BACKGROUND, new SpringTransition(SpringSpec.BOUNCY))
                .transition(StyleKey.CORNER_RADII, new SpringTransition(SpringSpec.BOUNCY))
                .transition(StyleKey.OPACITY, new TweenTransition(220_000_000L, Easing.LINEAR))
                .bind(StyleKey.BACKGROUND, () -> {
                    var p = Theme.from(stage.environment()).palette();
                    return Brush.solid(switch (preset.get()) {
                        case 1 -> p.positive();
                        case 2 -> p.surfaceSubtle();
                        case 3 -> p.informative();
                        default -> p.accent();
                    });
                })
                .bind(StyleKey.CORNER_RADII, () -> switch (preset.get()) {
                    case 1 -> CornerRadii.all(6f);
                    case 2 -> CornerRadii.all(16f);
                    case 3 -> CornerRadii.all(20f);
                    default -> CornerRadii.all(36f);
                })
                .bind(StyleKey.OPACITY, () -> preset.get() == 2 ? 0.72f : 1f));

        previewText.style(s -> s.fontSize(14f)
                .transition(StyleKey.FONT_WEIGHT, new TweenTransition(200_000_000L, Easing.LINEAR))
                .bind(StyleKey.FONT_WEIGHT, () -> preset.get() == 3 ? 750f : 500f)
                .bind(StyleKey.FOREGROUND, () -> {
                    var p = Theme.from(previewText.environment()).palette();
                    return switch (preset.get()) {
                        case 2 -> p.textPrimary();
                        default -> p.onAccent();
                    };
                }));

        var buttons = Row.create().gap(8).children(
                ActionButton.of(m.pgPill(), () -> {
                    preset.set(0);
                    state.statusMessage.set(m.pgPillSpring());
                }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of(m.pgSharp(), () -> {
                    preset.set(1);
                    state.statusMessage.set(m.pgSharpSpring());
                }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of(m.pgSoft(), () -> {
                    preset.set(2);
                    state.statusMessage.set(m.pgSoftOpacity());
                }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of(m.pgHeavy(), () -> {
                    preset.set(3);
                    state.statusMessage.set(m.pgHeavyWeight());
                }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY));

        return StudioComponents.card(Column.create().gap(14).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.sectionHeader(m.pgMotion(), m.pgMotionDetail(), null),
                stage, buttons));
    }
}
