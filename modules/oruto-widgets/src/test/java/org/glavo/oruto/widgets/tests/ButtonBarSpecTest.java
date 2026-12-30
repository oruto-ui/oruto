package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.ButtonBar;
import org.glavo.oruto.widgets.ButtonBarWidget;
import org.glavo.oruto.widgets.ButtonBarItem;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies {@link ButtonBarWidget} layout ordering, spacer separation, min width, and reactive disabled state.
@NotNullByDefault
final class ButtonBarSpecTest {
    private static Environment env(PlatformEtiquette etiquette) {
        return Environment.empty()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Theme.KEY, Themes.light())
                .with(PlatformEtiquette.KEY, etiquette);
    }

    @Test
    void ordersButtonsAndSeparatesLeadingGroupPerPlatform() {
        var saveDisabled = Signal.ofBoolean(true);
        var spec = ButtonBar.of(
                ButtonBarItem.help("Help", () -> {}),
                ButtonBarItem.secondary("Discard", () -> {}),
                ButtonBarItem.cancel("Cancel", () -> {}),
                ButtonBarItem.primary("OK", () -> {}).withDisabled(saveDisabled)
        ).minButtonWidth(80f).gap(8f);

        // Windows / Linux: [Help] <---spacer---> [OK, Discard, Cancel]
        var winUi = HeadlessTestPlatform.create(new Size(640, 80), 1f, Color.WHITE);
        var winBar = (ButtonBarWidget) spec.materialize();
        winUi.mount(winBar, env(PlatformEtiquette.WINDOWS_LINUX));

        var winButtons = winBar.orderedButtons();
        assertEquals(List.of("Help", "OK", "Discard", "Cancel"),
                winButtons.stream().map(ActionButtonWidget::label).toList());
        assertTrue(winButtons.get(1).isDisabled(), "Reactive disabled signal must disable OK initially");
        // Verify flexible spacer separates leading Help from trailing OK.
        var helpNode = winUi.findByRoleAndName(SemanticRole.BUTTON, "Help");
        var okNode = winUi.findByRoleAndName(SemanticRole.BUTTON, "OK");
        assertNotNull(helpNode);
        assertNotNull(okNode);
        assertTrue(okNode.bounds().x() - (helpNode.bounds().x() + helpNode.bounds().width()) > 40f,
                "Spacer should separate Help from trailing actions");
        for (var btn : winButtons) {
            var node = winUi.findByRoleAndName(SemanticRole.BUTTON, btn.label());
            assertNotNull(node);
            assertTrue(node.bounds().width() >= 79.9f, "Button width must respect minButtonWidth: " + btn.label());
        }

        // Toggle reactive disabled signal -> enabled.
        saveDisabled.set(false);
        winUi.runtime().commitFrame(2L);
        winUi.runtime().commitFrame(3L);
        assertFalse(winButtons.get(1).isDisabled());

        // macOS: [Help, Discard] <---spacer---> [Cancel, OK]
        var macUi = HeadlessTestPlatform.create(new Size(640, 80), 1f, Color.WHITE);
        var macBar = (ButtonBarWidget) spec.materialize();
        macUi.mount(macBar, env(PlatformEtiquette.MACOS));

        assertNotSame(winBar, macBar);
        var macButtons = macBar.orderedButtons();
        assertEquals(List.of("Help", "Discard", "Cancel", "OK"),
                macButtons.stream().map(ActionButtonWidget::label).toList());
        var discardNode = macUi.findByRoleAndName(SemanticRole.BUTTON, "Discard");
        var cancelNode = macUi.findByRoleAndName(SemanticRole.BUTTON, "Cancel");
        assertNotNull(discardNode);
        assertNotNull(cancelNode);
        assertTrue(cancelNode.bounds().x() - (discardNode.bounds().x() + discardNode.bounds().width()) > 40f,
                "macOS spacer should separate Discard from Cancel/OK");
    }
}
