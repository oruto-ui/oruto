package cloud.oruto.demo;

import cloud.oruto.base.color.Color;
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
import org.jetbrains.annotations.NotNullByDefault;

/// Interactive gallery of Oruto control variants, menus, indicators, icons, and spring motion.
@NotNullByDefault
final class ControlsGalleryPage {
    /// Utility container only.
    private ControlsGalleryPage() {}

    /// Builds a 2x2 responsive gallery showcasing every built-in control family and transition primitive.
    static Widget build(StudioState state) {
        var lastAction = Signal.of("No action triggered yet");
        FloatSignal progress = Signal.ofFloat(0.62f);
        var motionPreset = Signal.of(0);

        var row1 = Row.create().gap(16).crossAxisAlignment(CrossAxisAlignment.START)
                .children(FlexItem.grow(1).applyTo(buttonsCard(lastAction)),
                        FlexItem.grow(1).applyTo(selectionCard(lastAction)));
        var row2 = Row.create().gap(16).crossAxisAlignment(CrossAxisAlignment.START)
                .children(FlexItem.grow(1).applyTo(indicatorsCard(progress)),
                        FlexItem.grow(1).applyTo(motionCard(motionPreset, state)));

        return Column.create().gap(16).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(
                        StudioComponents.card(Row.create().gap(12).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                FlexItem.grow(1).applyTo(StudioComponents.sectionHeader(
                                        "Controls & Motion Gallery",
                                        "Semantic variants, density scaling, menus, vector icons, and interruptible springs",
                                        null)),
                                StudioComponents.badge(lastAction::get, StudioComponents.BadgeTone.INFORMATIVE))),
                        row1, row2);
    }

    /// Card showcasing button variants, styles, sizes, icons, and disabled state.
    private static Widget buttonsCard(Signal<String> lastAction) {
        var fills = Row.create().gap(8).children(
                ActionButton.of("Accent", () -> lastAction.set("Accent fill"))
                        .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL),
                ActionButton.of("Primary", () -> lastAction.set("Primary fill"))
                        .variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.FILL),
                ActionButton.of("Danger", () -> lastAction.set("Negative fill"))
                        .variant(ControlVariant.NEGATIVE).controlStyle(ControlStyle.FILL),
                ActionButton.of("Disabled", () -> {}).disabled(true));

        var outlines = Row.create().gap(8).children(
                ActionButton.of("Outline", () -> lastAction.set("Accent outline"))
                        .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of("Secondary", () -> lastAction.set("Secondary outline"))
                        .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of("Quiet", () -> lastAction.set("Quiet command"))
                        .variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.QUIET));

        var sizes = Row.create().gap(8).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ActionButton.of("Small", () -> lastAction.set("Size S")).size(ControlSize.S),
                ActionButton.of("Medium", () -> lastAction.set("Size M")).size(ControlSize.M)
                        .leadingIcon(StandardIcon.SEARCH),
                ActionButton.of("Large", () -> lastAction.set("Size L")).size(ControlSize.L)
                        .trailingIcon(StandardIcon.CHEVRON_RIGHT));

        return StudioComponents.card(Column.create().gap(12).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.sectionHeader("Buttons & Variants", "FILL, OUTLINE, QUIET across S / M / L", null),
                fills, outlines, sizes));
    }

    /// Card showcasing checkboxes, toggles, radio groups, combo boxes, menus, and context menus.
    private static Widget selectionCard(Signal<String> lastAction) {
        var checks = Row.create().gap(14).children(
                Checkbox.of("Checked", CheckState.CHECKED).onChange(v -> lastAction.set("Checkbox: " + v)),
                Checkbox.of("Mixed", CheckState.INDETERMINATE).onChange(v -> lastAction.set("Checkbox: " + v)),
                Checkbox.of("Off", CheckState.UNCHECKED).disabled(true));

        var toggles = Row.create().gap(16).children(
                ToggleSwitch.of("Live sync", true).onChange(v -> lastAction.set("Sync: " + v)),
                ToggleSwitch.of("Locked", false).disabled(true));

        var radios = RadioGroup.of(List.of(
                new RadioOption<>("a", "Auto", false),
                new RadioOption<>("m", "Manual", false),
                new RadioOption<>("x", "Legacy", true)), "a")
                .onChange(v -> lastAction.set("Mode: " + v));

        var menu = Menu.of("Quick Menu", List.of(
                new MenuItem("New session", "Ctrl+N", false, () -> lastAction.set("Menu: New session")),
                new MenuItem("Duplicate", "Ctrl+D", false, () -> lastAction.set("Menu: Duplicate")),
                MenuItem.separator(),
                new MenuItem("Archive (locked)", "", true, () -> {}),
                new MenuItem("Export JSON", "Ctrl+E", false, () -> lastAction.set("Menu: Export JSON"))));

        var choice = ComboBox.of(List.of("Balanced", "Low latency", "High quality"), "Balanced")
                .onChange(v -> lastAction.set("Profile: " + v));

        var target = StudioComponents.subtleCard(TextWidget.of("Right-click here for a context menu").maxLines(1));
        var menuBox = new ContextMenu(target, List.of(
                new MenuItem("Inspect token", "", false, () -> lastAction.set("Context: Inspect")),
                new MenuItem("Copy label", "Ctrl+C", false, () -> lastAction.set("Context: Copy")),
                MenuItem.separator(),
                new MenuItem("Reset state", "", false, () -> lastAction.set("Context: Reset"))));

        return StudioComponents.card(Column.create().gap(11).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.sectionHeader("Selection & Menus", "Checkboxes, toggles, radios, and anchored popups", null),
                checks, toggles, radios,
                Row.create().gap(10).children(choice, menu),
                menuBox));
    }

    /// Card showcasing determinate progress, spinners, semantic badges, and vector icons.
    private static Widget indicatorsCard(FloatSignal progress) {
        var bar = ProgressBar.controlled(progress);
        var controls = Row.create().gap(8).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ActionButton.of("-15%", () -> progress.set(Math.max(0f, progress.peek() - 0.15f)))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of("+15%", () -> progress.set(Math.min(1f, progress.peek() + 0.15f)))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of("Reset", () -> progress.set(0.62f))
                        .size(ControlSize.S).controlStyle(ControlStyle.QUIET),
                FlexItem.grow(1).applyTo(TextWidget.bind(() -> Math.round(progress.get() * 100f) + "%")
                        .style(s -> s.fontSize(12.5f).fontWeight(600))));

        var spinners = Row.create().gap(14).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                Spinner.create().fixedSize(18, 18),
                Spinner.create().fixedSize(24, 24),
                Spinner.create().fixedSize(30, 30),
                StudioComponents.staticBadge("Info", StudioComponents.BadgeTone.INFORMATIVE),
                StudioComponents.staticBadge("OK", StudioComponents.BadgeTone.POSITIVE),
                StudioComponents.staticBadge("Warn", StudioComponents.BadgeTone.NOTICE),
                StudioComponents.staticBadge("Error", StudioComponents.BadgeTone.NEGATIVE));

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
                StudioComponents.sectionHeader("Indicators & Vector Icons", "Progress tracks, spinners, semantic tones, and SVG-like strokes", null),
                bar, controls, StudioComponents.divider(false), spinners, icons));
    }

    /// Card demonstrating interruptible spring and tween style transitions.
    private static Widget motionCard(Signal<Integer> preset, StudioState state) {
        var previewText = TextWidget.bind(() -> switch (preset.get()) {
            case 1 -> "Positive Sharp  ·  SpringSpec.BOUNCY";
            case 2 -> "Subtle Soft  ·  Opacity Tween";
            case 3 -> "Heavy Accent  ·  Variable Weight";
            default -> "Accent Pill  ·  Interruptible Spring";
        }).maxLines(1);

        var stage = Box.create().height(72).child(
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
                        case 1, 3 -> Color.argb8(0xff08131d);
                        case 2 -> p.textPrimary();
                        default -> p.onAccent();
                    };
                }));

        var buttons = Row.create().gap(8).children(
                ActionButton.of("Pill", () -> {
                    preset.set(0);
                    state.statusMessage.set("Triggered bouncy pill spring");
                }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of("Sharp", () -> {
                    preset.set(1);
                    state.statusMessage.set("Triggered positive sharp spring");
                }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of("Soft", () -> {
                    preset.set(2);
                    state.statusMessage.set("Triggered opacity tween");
                }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY),
                ActionButton.of("Heavy", () -> {
                    preset.set(3);
                    state.statusMessage.set("Triggered variable-weight tween");
                }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY));

        return StudioComponents.card(Column.create().gap(14).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.sectionHeader("Spring & Tween Motion", "Click rapidly to interrupt mid-flight transitions", null),
                stage, buttons));
    }
}
