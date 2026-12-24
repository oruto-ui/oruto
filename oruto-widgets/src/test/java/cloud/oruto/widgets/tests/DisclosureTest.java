package cloud.oruto.widgets.tests;

import org.jetbrains.annotations.*;
import static cloud.oruto.core.input.PhysicalKey.*;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;
import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.core.semantics.SemanticFlag;
import cloud.oruto.core.semantics.SemanticRole;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.test.HeadlessTestPlatform;
import cloud.oruto.widgets.*;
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
            var body = Box.create().size(40, 20);
            var section = Disclosure.of("Advanced", body).keepMounted(keep);
            app.mount(Column.create().children(section));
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
