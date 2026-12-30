package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.*;
import org.glavo.oruto.widgets.icon.Icon;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 112D repeat materialization across remaining declarative widgets and
/// transactional controller handoff for {@link DrawerController}, {@link ModalController},
/// and {@link CommandPaletteController}.
@NotNullByDefault
final class RemainingWidgetsDeclarativeParityTest {
    private static Environment env() {
        return Environment.empty()
                .with(Theme.KEY, Themes.light())
                .with(TextWidget.FONTS, TestFonts.chain());
    }

    @Test
    void remainingDeclarativeWidgetsMaterializeIndependentlyTwice() {
        var navPath = NavigationPath.<String>empty();
        var selectedDest = Signal.of("home");
        var showingDetail = Signal.ofBoolean(false);
        var searchQuery = Signal.of("");
        var password = Signal.of("");
        var picked = Signal.of(LocalDate.of(2026, 12, 30));
        var color = Signal.of(Color.srgb(0.2f, 0.5f, 0.9f));
        var seg = Signal.of("a");
        var ac = Signal.<String>of(null);

        var bundle = Flex.column(
                AdaptiveScaffold.controlled(
                        List.of(AdaptiveDestination.of("home", "Home", StandardIcon.INFO)),
                        selectedDest, selectedDest::set, () -> Text.of("Body")),
                ListDetailPane.controlled(showingDetail, () -> showingDetail.set(false),
                        () -> Text.of("List"), () -> Text.of("Detail")),
                InspectorPane.of(() -> Text.of("Primary"), () -> Text.of("Inspector")),
                NavigationStack.of(navPath, () -> Text.of("Root")),
                Titlebar.of("App"),
                Breadcrumb.of(BreadcrumbItem.of("Root", () -> {})),
                Accordion.of(List.of()),
                MenuBar.of(List.of()),
                Menu.of("File", List.of()),
                ContextMenu.of(Text.of("Target"), List.of()),
                CommandBar.create(),
                CommandBarFlyout.create(),
                FormField.of("Search", SearchField.controlled(searchQuery, searchQuery::set)),
                FormField.of("Password", PasswordField.controlled(password, password::set)),
                Autocomplete.controlled(List.of(AutocompleteOption.of("One", "one")), ac, ac::set),
                Calendar.of(LocalDate.of(2026, 1, 1)),
                DatePicker.controlled(picked, picked::set),
                ColorPicker.controlled(color, color::set),
                SegmentedControl.controlled(List.of(SegmentOption.of("a", "A")), seg, seg::set),
                EmptyState.of("Nothing here", "Create an item to start."),
                InlineAlert.of(Tone.INFORMATIVE, "Heads up", "All systems nominal."),
                Skeleton.rounded(120f, 20f, 6f).animated(false),
                TagGroup.of(Tag.of("Alpha"), Tag.of("Beta", Tone.POSITIVE)),
                AvatarGroup.of(Avatar.of("A"), Avatar.of("B")).maxVisible(2),
                Icon.of(StandardIcon.SEARCH).size(16f)
        );

        var root = Flex.column(bundle, bundle).materialize();
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800f, 1200f), 1f, Color.WHITE);
            ui.mount(root, env());
            assertDoesNotThrow(() -> ui.commitFrame(0));
            assertEquals(2, root.children().size());
            assertNotSame(root.children().get(0), root.children().get(1));
        }
    }

    @Test
    void drawerModalAndCommandPaletteControllersHandOffAcrossSwitch() {
        var drawerCtrl = new DrawerController();
        var modalCtrl = new ModalController();
        var paletteCtrl = new CommandPaletteController();
        var allowDrawerClose = new AtomicBoolean(false);
        var allowModalClose = new AtomicBoolean(false);
        var branch = Signal.of("en");
        var items = Signal.of(List.<CommandItem>of());

        drawerCtrl.open();
        modalCtrl.open();
        paletteCtrl.open();

        var tree = Switch.of(branch, lang -> Stack.of(
                Drawer.of(drawerCtrl, "Nav " + lang, () -> Text.of("Links"))
                        .onCloseRequest(allowDrawerClose::get),
                Modal.of(modalCtrl, () -> Text.of("Modal " + lang))
                        .onCloseRequest(allowModalClose::get),
                CommandPalette.of(paletteCtrl, items)
        ));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800f, 600f), 1f, Color.WHITE);
            ui.mount(tree, env());
            ui.commitFrame(0);

            assertTrue(drawerCtrl.isAttached());
            assertTrue(modalCtrl.isAttached());
            assertTrue(paletteCtrl.isAttached());
            assertFalse(drawerCtrl.close());
            assertFalse(modalCtrl.close());

            branch.set("zh");
            assertDoesNotThrow(() -> ui.commitFrame(16_000_000L));
            assertTrue(drawerCtrl.isAttached());
            assertTrue(modalCtrl.isAttached());
            assertTrue(paletteCtrl.isAttached());
            assertTrue(drawerCtrl.isOpen());
            assertTrue(modalCtrl.isOpen());
            assertTrue(paletteCtrl.isOpen());

            allowDrawerClose.set(true);
            allowModalClose.set(true);
            assertTrue(drawerCtrl.close());
            assertTrue(modalCtrl.close());
            paletteCtrl.close();
            ui.commitFrame(32_000_000L);
            assertFalse(drawerCtrl.isOpen());
            assertFalse(modalCtrl.isOpen());
            assertFalse(paletteCtrl.isOpen());
        }
    }
}
