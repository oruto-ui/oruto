package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.dnd.DragDataKey;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.AdaptiveDestination;
import org.glavo.oruto.widgets.AdaptiveScaffold;
import org.glavo.oruto.widgets.AdaptiveScaffoldWidget;
import org.glavo.oruto.widgets.Autocomplete;
import org.glavo.oruto.widgets.AutocompleteOption;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.Calendar;
import org.glavo.oruto.widgets.ColorPicker;
import org.glavo.oruto.widgets.CommandBar;
import org.glavo.oruto.widgets.CommandBarFlyout;
import org.glavo.oruto.widgets.CommandBarItem;
import org.glavo.oruto.widgets.CommandBarLabelPosition;
import org.glavo.oruto.widgets.DatePicker;
import org.glavo.oruto.widgets.Disclosure;
import org.glavo.oruto.widgets.Drawer;
import org.glavo.oruto.widgets.DrawerSide;
import org.glavo.oruto.widgets.DropIndicator;
import org.glavo.oruto.widgets.DropZone;
import org.glavo.oruto.widgets.InspectorPane;
import org.glavo.oruto.widgets.ListDetailPane;
import org.glavo.oruto.widgets.NumberField;
import org.glavo.oruto.widgets.NumericRollDirection;
import org.glavo.oruto.widgets.NumericText;
import org.glavo.oruto.widgets.PasswordField;
import org.glavo.oruto.widgets.ProgressBar;
import org.glavo.oruto.widgets.ScrollBar;
import org.glavo.oruto.widgets.SearchField;
import org.glavo.oruto.widgets.Slider;
import org.glavo.oruto.widgets.TextField;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 121A declarative parity, state-first controlled signatures, primitive signals,
/// and retained-widget pre-mount guards.
@NotNullByDefault
final class DeclarativeParityTest {
    private static final DragDataKey<String> TEXT_KEY = DragDataKey.of("text/plain");

    private static Environment testEnv() {
        return Environment.empty()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Theme.KEY, Themes.light());
    }

    @Test
    void materializesFullParityControlsAndPrimitiveSignals() {
        var expanded = Signal.ofBoolean(true);
        var drawerOpen = Signal.ofBoolean(false);
        var sliderValue = Signal.ofDouble(40.0);
        var count = Signal.ofInt(12);
        var progress = Signal.ofDouble(0.75);
        var weight = Signal.ofFloat(600f);
        var selectedDate = Signal.<LocalDate>of(LocalDate.of(2026, 6, 15));
        var selectedColor = Signal.of(Color.srgb(0.2f, 0.5f, 0.8f));
        var selectedOption = Signal.<String>of("alpha");
        var selectedNav = Signal.of("home");
        var dropObserved = new AtomicReference<String>();
        var actionFired = new AtomicBoolean();

        var root = Flex.column(
                Text.of("Weighted").fontWeight(weight).testTag("weighted-text"),
                ScrollView.vertical(Text.of("Scrollable")).scrollChaining(false),
                DropZone.of(Text.of("Drop here"), TEXT_KEY)
                        .indicator(DropIndicator.INSIDE)
                        .cornerRadius(6f)
                        .onDrop(dropObserved::set),
                CommandBar.of(CommandBarItem.of("Run", () -> actionFired.set(true)))
                        .secondaryCommands(CommandBarItem.of("More", () -> {}))
                        .labelPosition(CommandBarLabelPosition.COLLAPSED)
                        .overflowButtonVisible(true),
                CommandBarFlyout.of(CommandBarItem.of("Cut", () -> {}))
                        .secondaryCommands(CommandBarItem.of("Copy", () -> {})),
                Disclosure.controlled(expanded, expanded::set, "Details", () -> Text.of("Body"))
                        .keepMounted(true),
                Drawer.controlled(drawerOpen, drawerOpen::set, "Menu", () -> Text.of("Nav"))
                        .side(DrawerSide.START)
                        .extent(280f)
                        .showHeader(true),
                Slider.controlled(0, 100, 5, sliderValue, sliderValue::set)
                        .showTicks(true)
                        .showValueBubble(true)
                        .wheelEnabled(false),
                NumberField.controlled(sliderValue, sliderValue::set)
                        .range(0, 100)
                        .invalid(false),
                ScrollBar.vertical(Signal.ofDouble(1000), Signal.ofDouble(200), sliderValue, sliderValue::set),
                Badge.count(count),
                ProgressBar.of(progress),
                NumericText.of(count).rollDirection(NumericRollDirection.UP).tabularFigures(true),
                NumericText.of(sliderValue, v -> String.format("%.1f", v)),
                DatePicker.controlled(selectedDate, selectedDate::set).clearable(true),
                Calendar.controlled(selectedDate, selectedDate::set).showTodayButton(true),
                Autocomplete.controlled(List.of(AutocompleteOption.of("alpha", "Alpha")),
                        selectedOption, selectedOption::set).clearable(true).placeholder("Filter"),
                ColorPicker.panel(selectedColor.peek()).showAlpha(true).onChange(selectedColor::set),
                TextField.of("hello").invalid(false),
                SearchField.create().placeholder("Search").invalid(false),
                PasswordField.create().placeholder("Secret").invalid(false),
                AdaptiveScaffold.controlled(
                        List.of(AdaptiveDestination.of("home", "Home", StandardIcon.INFO)),
                        selectedNav, selectedNav::set, () -> Text.of("Main"))
                        .title("App")
                        .compactBreakpoint(640f)
                        .expandedBreakpoint(960f),
                InspectorPane.of(() -> Text.of("Primary"), () -> Text.of("Inspector"))
                        .title("Details")
                        .resizable(true),
                ListDetailPane.controlled(expanded, () -> expanded.set(false),
                        () -> Text.of("List"), () -> Text.of("Detail"))
                        .breakpoint(720f)
        ).gap(4f).materialize();

        try (var runtime = new UIRuntime()) {
            runtime.configureViewport(new Size(1024, 768), 1f, Color.WHITE);
            runtime.mount(root, testEnv());
            runtime.commitFrame(0);
            assertEquals(24, root.children().size());
        }
    }

    @Test
    void mountedRetainedWidgetsRejectPreMountOnlySetters() {
        var field = TextFieldWidget.of("hello");
        var scaffold = AdaptiveScaffoldWidget.controlled(
                List.of(AdaptiveDestination.of("home", "Home", StandardIcon.INFO)),
                Signal.of("home"), ignored -> {}, () -> TextWidget.of("Body"));
        var root = Flex.column().materialize();
        try (var runtime = new UIRuntime()) {
            runtime.configureViewport(new Size(800, 600), 1f, Color.WHITE);
            runtime.mount(field, testEnv());
            runtime.commitFrame(0);
            assertThrows(IllegalStateException.class, () -> field.leadingIcon(StandardIcon.SEARCH));
            assertThrows(IllegalStateException.class, () -> field.trailingIcon(StandardIcon.CLOSE));
        }
        try (var runtime = new UIRuntime()) {
            runtime.configureViewport(new Size(800, 600), 1f, Color.WHITE);
            runtime.mount(scaffold, testEnv());
            runtime.commitFrame(0);
            assertThrows(IllegalStateException.class, () -> scaffold.title("Later"));
        }
        assertNotNull(root);
    }
}
