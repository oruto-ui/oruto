package org.glavo.oruto.widgets.tests;

import org.jetbrains.annotations.*;
import static org.glavo.oruto.core.input.PhysicalKey.*;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.*;
import java.util.List;
import org.junit.jupiter.api.Test;


/// Deterministic desktop interactions.
@NotNullByDefault
final class DisclosureTest {
    /// Creates a fixed logical viewport.
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(420, 320), 1, Color.WHITE);
    }

    /// Tests both lazy and retained content lifetimes.
    @Test void activation() {
        for (boolean keep : List.of(true, false)) try (var app = host()) {
            var body = BoxWidget.create().size(40, 20);
            var section = DisclosureWidget.of("Advanced", body).keepMounted(keep);
            app.mount(ColumnWidget.create().children(section));
            assertEquals(keep, body.isMounted());
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Advanced")));
            assertTrue(body.isMounted());
            assertTrue(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Advanced")).hasFlag(SemanticFlag.EXPANDED));
            app.pressKey(SPACE, 0, null);
            assertEquals(keep, body.isMounted());
            app.pressKey(ENTER, 0, null);
            assertTrue(section.isExpanded());
        }
    }
}
