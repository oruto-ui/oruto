package cloud.oruto.spi.tests;

import static org.junit.jupiter.api.Assertions.*;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.spi.a11y.*;
import cloud.oruto.spi.ime.*;
import cloud.oruto.spi.dialog.*;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Checks platform snapshots without requiring a window system.
@NotNullByDefault
final class DesktopContractsTest {
    /// Native and browser filters share normalized, immutable suffix lists.
    @Test
    void pickerOptions() {
        var suffixes = new ArrayList<>(List.of("TXT", "txt", "md"));
        var filter = new FileFilter("Text", suffixes);
        suffixes.clear();
        var request = FileDialogRequest.save("Save", "notes.txt", filter);
        assertEquals(List.of("txt", "md"), request.filters().getFirst().extensions());
        assertEquals(FileDialogMode.SAVE_FILE, request.mode());
        assertThrows(UnsupportedOperationException.class, () -> request.filters().clear());
        assertThrows(IllegalArgumentException.class, () -> new FileFilter(" ", List.of("txt")));
        for (var invalid : List.of(".txt", "a;*", "../file", "")) {
            assertThrows(IllegalArgumentException.class, () -> new FileFilter("Text", List.of(invalid)));
        }
    }

    /// Composition ranges and selections are measured in UTF-16 units.
    @Test
    void composition() {
        var caret = new Rect(2, 3, 1, 14);
        var anchor = new ImeAnchor(caret, caret, ImeTextOrientation.VERTICAL_LR);
        assertEquals(caret, anchor.caretLogical());
        assertEquals(ImeTextOrientation.VERTICAL_LR, anchor.orientation());
        var clauses = new ArrayList<ImeCompositionClause>();
        clauses.add(new ImeCompositionClause(0, 2, true));
        var event = new ImeEvent(ImeEventKind.UPDATE_PREEDIT, "\uD83D\uDE00", -1, -1, clauses, 2, 2);
        clauses.clear();
        assertTrue(event.clauses().getFirst().targetClause());
        assertThrows(IllegalArgumentException.class, () -> new ImeCompositionClause(2, 1, true));
        assertThrows(IllegalArgumentException.class, () ->
                new ImeEvent(ImeEventKind.UPDATE_PREEDIT, "a", -1, -1, event.clauses(), 0, 0));
    }

    /// Native adapters cannot see a protected text value.
    @Test
    void redaction() {
        for (var flag : List.of(A11yFlag.PASSWORD, A11yFlag.SENSITIVE)) {
            var children = new ArrayList<>(List.of(2L));
            var node = new A11yNodeSnapshot(1, A11yRole.TEXT_FIELD, "Login", "secret", Rect.EMPTY,
                    flag.mask(), children, null, null, null);
            children.clear();
            assertEquals(List.of(2L), node.childIds());
            assertNull(node.value());
        }
    }
}
