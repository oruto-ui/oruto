package org.glavo.oruto.theme.material3.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.List;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.material3.M3MenuStyle;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.component.M3ExposedDropdownMenu;
import org.glavo.oruto.theme.material3.component.M3ExposedDropdownMenuWidget;
import org.glavo.oruto.theme.material3.component.M3TextFieldVariant;
import org.glavo.oruto.widgets.Autocomplete;
import org.glavo.oruto.widgets.AutocompleteOption;
import org.glavo.oruto.widgets.AutocompleteWidget;
import org.glavo.oruto.widgets.PickerPopupSkin;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/// Tests {@link M3ExposedDropdownMenu} read-only and editable modes, keyboard navigation,
/// outside-click dismissal, disabled guard, and neutral {@code Autocomplete} M3 popup skinning.
@NotNullByDefault
final class M3ExposedDropdownMenuTest {

    private static KeyEvent key(HeadlessTestPlatform p, PhysicalKey pk, @Nullable String text) {
        return new KeyEvent(KeyAction.DOWN, pk, null, null, false, text, 0, 16_000_000L);
    }

    @Test @SuppressWarnings("unchecked")
    void readOnlyMenuSelectsNavigatesDismissesAndRespectsDisabled() {
        var items = List.of("Alpha", "Beta", "Gamma");
        var selected = Signal.<@Nullable String>of("Alpha");
        var menu = (M3ExposedDropdownMenuWidget<String>) M3ExposedDropdownMenu.of(
                        M3TextFieldVariant.OUTLINED, "Choice", items, s -> s, selected, selected::set)
                .materialize();
        var env = Material3Theme.light().environment().with(TextWidget.FONTS, M3TestFonts.chain());
        try (var p = HeadlessTestPlatform.create(new Size(360f, 360f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(menu, env);
            p.advanceTime(Duration.ofMillis(16));
            assertEquals("Alpha", menu.field().input().text());
            assertFalse(menu.isOpen());

            menu.openMenu();
            p.advanceTime(Duration.ofMillis(300));
            assertTrue(menu.isOpen());
            assertEquals(0, menu.highlightedIndex());
            assertTrue(menu.popupBounds().width() > 0f);

            // Down moves highlight to Beta, Enter commits and closes with focus restored.
            p.runtime().focusManager().requestFocus(new org.glavo.oruto.core.focus.FocusTarget(menu.field().input(), null), false);
            p.runtime().inputDispatcher().dispatch(key(p, PhysicalKey.DOWN, null));
            p.commit();
            assertEquals(1, menu.highlightedIndex());
            p.runtime().inputDispatcher().dispatch(key(p, PhysicalKey.ENTER, null));
            p.commit();
            assertFalse(menu.isOpen());
            assertEquals("Beta", selected.peek());
            assertEquals("Beta", menu.field().input().text());

            // Outside press closes open menu cleanly.
            menu.openMenu();
            p.commit();
            assertTrue(menu.isOpen());
            menu.onOutsidePress();
            p.commit();
            assertFalse(menu.isOpen());

            // Disabled prevents opening.
            menu.disabled(true);
            menu.openMenu();
            p.commit();
            assertFalse(menu.isOpen());
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }
    }

    @Test @SuppressWarnings("unchecked")
    void editableMenuFiltersLiveAndSupportsVibrantGroupedPopup() {
        record City(String name, String region) {}
        var cities = List.of(
                new City("Tokyo", "Asia"),
                new City("Osaka", "Asia"),
                new City("Berlin", "Europe"));
        var selected = Signal.<@Nullable City>of(null);
        var menu = (M3ExposedDropdownMenuWidget<City>) M3ExposedDropdownMenu.editable(
                        M3TextFieldVariant.FILLED, "City", cities, City::name, selected, selected::set)
                .groupKey(City::region)
                .menuGrouped(true)
                .menuStyle(M3MenuStyle.VIBRANT)
                .emptyText("Nothing found")
                .materialize();
        assertTrue(menu.isEditable());
        assertEquals(M3MenuStyle.VIBRANT, menu.effectiveMenuStyle());
        assertTrue(menu.effectiveMenuGrouped());

        var env = Material3Theme.light().environment().with(TextWidget.FONTS, M3TestFonts.chain());
        try (var p = HeadlessTestPlatform.create(new Size(360f, 360f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(menu, env);
            menu.openMenu();
            p.commit();
            assertEquals(3, menu.filteredItems().size());

            // Typing filters live via case-insensitive substring matching.
            menu.field().input().requestText("tok");
            p.commit();
            assertEquals(1, menu.filteredItems().size());
            assertEquals("Tokyo", menu.filteredItems().getFirst().name());

            // Escape closes menu without changing committed selection.
            p.runtime().focusManager().requestFocus(new org.glavo.oruto.core.focus.FocusTarget(menu.field().input(), null), false);
            p.runtime().inputDispatcher().dispatch(key(p, PhysicalKey.ESCAPE, null));
            p.commit();
            assertFalse(menu.isOpen());
            assertNull(selected.peek());
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }
    }

    @Test @SuppressWarnings("unchecked")
    void material3RegistersPickerPopupSkinUsedByAutocomplete() {
        var theme = Material3Theme.light();
        var tokens = theme.extension(Material3Tokens.class);
        assertNotNull(tokens);
        var skin = PickerPopupSkin.resolve(theme);
        assertNotSame(PickerPopupSkin.DEFAULT, skin);
        assertEquals(tokens.colors().surfaceContainer(), skin.containerBackground(theme));
        assertEquals(48f, skin.rowHeight(theme), 0.01f);
        assertEquals(tokens.colors().secondaryContainer(), skin.selectedRowBackground(theme));

        var expressive = Material3Theme.builder()
                .motion(org.glavo.oruto.theme.material3.Material3MotionScheme.EXPRESSIVE)
                .build();
        assertEquals(44f, PickerPopupSkin.resolve(expressive).rowHeight(expressive), 0.01f);
        assertEquals(16f, PickerPopupSkin.resolve(expressive).cornerRadii(expressive).topLeft(), 0.01f);

        var options = List.of(
                AutocompleteOption.of("a", "Apple"),
                AutocompleteOption.of("b", "Banana"));
        var widget = (AutocompleteWidget<String>) Autocomplete.of(options, "a").materialize();
        var env = theme.environment().with(TextWidget.FONTS, M3TestFonts.chain());
        try (var p = HeadlessTestPlatform.create(new Size(320f, 240f), 1f, theme.palette().canvas())) {
            p.mount(widget, env);
            p.advanceTime(Duration.ofMillis(16));
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }
    }
}
