package org.glavo.oruto.widgets.tests;

import org.jetbrains.annotations.*;
import static org.glavo.oruto.core.input.PhysicalKey.*;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.Column;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.*;
import java.time.Duration;
import org.junit.jupiter.api.Test;


/// Deterministic desktop interactions.
@NotNullByDefault
final class TooltipTest {
    /// Creates a fixed logical viewport.
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(420, 320), 1, Color.WHITE);
    }

    /// Checks warm transfer, dismissal and keyboard activation.
    @Test void hoverAndFocus() {
        try (var app = host()) {
            var a = Tooltip.of(Button.of("One"), "First");
            var b = Tooltip.of(Button.of("Two"), "Second");
            app.mount(Column.create().children(a, b), Environment.empty().with(org.glavo.oruto.core.widgets.TextWidget.FONTS, TestFonts.chain()));
            var one = requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "One")).bounds();
            var two = requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Two")).bounds();
            app.movePointer(one.centerX(), one.centerY(), PointerKind.MOUSE);
            assertEquals(0, app.runtime().activeTickers());
            long version = app.runtime().commitVersion();
            app.advanceTime(Duration.ofMillis(449));
            assertEquals(0, app.runtime().activeTickers());
            assertEquals(version, app.runtime().commitVersion());
            assertFalse(a.isOpen());
            app.advanceTime(Duration.ofMillis(1));
            assertTrue(a.isOpen());
            assertNull(app.runtime().focusManager().currentFocus());
            assertEquals(0, app.runtime().activeTickers());
            app.movePointer(two.centerX(), two.centerY(), PointerKind.MOUSE);
            assertTrue(b.isOpen());
            assertFalse(a.isOpen());
            app.movePointer(one.centerX(), one.centerY(), PointerKind.MOUSE);
            assertTrue(a.isOpen());
            app.pressKey(ESCAPE, 0, null);
            assertFalse(a.isOpen());
            app.movePointer(two.centerX(), two.centerY(), PointerKind.MOUSE);
            assertTrue(b.isOpen());
            app.click(two.centerX(), two.centerY());
            assertFalse(b.isOpen());
            app.pressKey(TAB, 0, null);
            assertTrue(a.isOpen());
            assertEquals(0, app.runtime().activeTickers());
        }
    }
}
