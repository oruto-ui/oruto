package org.glavo.oruto.platform.xdg.tests;

import org.glavo.oruto.platform.xdg.internal.wayland.WaylandTextInputState;
import org.glavo.oruto.platform.xdg.internal.wayland.WaylandTextInputState.Context;
import org.glavo.oruto.spi.ime.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Native-free text-input-v3 transactions and Unicode boundaries.
@NotNullByDefault
final class WaylandTextInputStateTest {
    /// Two three-byte scalars and a supplementary scalar.
    private static final String SAMPLE = "\u4f60\u597d\ud83d\ude00";

    /// The compositor publishes selection offsets in bytes.
    @Test void provisionalSelection() {
        var events = new ArrayList<ImeEvent>();
        var state = new WaylandTextInputState(events::add);
        state.preeditString("old", 0, 3);
        state.preeditString(SAMPLE, 3, 10);
        assertTrue(events.isEmpty());
        state.done(1);
        assertEquals(ImeEventKind.START_COMPOSITION, events.getFirst().kind());
        var edit = events.getLast();
        assertEquals(ImeEventKind.UPDATE_PREEDIT, edit.kind());
        assertEquals(SAMPLE, edit.text());
        assertEquals(1, edit.selectionStartUtf16());
        assertEquals(4, edit.selectionEndUtf16());
        state.commitString(SAMPLE);
        assertEquals(2, events.size());
        state.done(2);
        assertEquals(ImeEventKind.COMMIT, events.getLast().kind());
        state.leave();
        assertEquals(3, events.size());
    }

    /// A replacement spanning the cursor is applied once in absolute document coordinates.
    @Test void replacement() {
        var events = new ArrayList<ImeEvent>();
        var state = new WaylandTextInputState(events::add);
        var context = Context.slice(SAMPLE, 100, 2, 2);
        assertEquals(6, context.cursorBytes());
        state.context(context);
        state.deleteSurroundingText(3, 4);
        state.commitString("new");
        state.done(4);
        assertEquals(List.of(new ImeEvent(ImeEventKind.COMMIT, "new", 101, 104, List.of(), 3, 3)), events);
        var large = Context.slice(SAMPLE.repeat(5000), 0, 5000, 5004);
        assertTrue(large.text().getBytes(StandardCharsets.UTF_8).length <= 4000);
        assertEquals(5000, large.start() + large.base());
        assertEquals(10, large.cursorBytes() - large.anchorBytes());
    }

    /// No pending edits leak to a new focus owner.
    @Test void resetAndPassword() {
        var events = new ArrayList<ImeEvent>();
        var state = new WaylandTextInputState(events::add);
        state.preeditString("x", -1, -1);
        state.done(1);
        state.commitString("stale");
        state.cancelComposition();
        state.leave();
        state.done(2);
        assertEquals(3, events.size());
        assertEquals(ImeEventKind.CANCEL, events.getLast().kind());
        assertEquals(0xc0, WaylandTextInputState.hints(ImeInputMode.PASSWORD));
        assertEquals(8, WaylandTextInputState.purpose(ImeInputMode.PASSWORD));
        assertEquals(0, WaylandTextInputState.hints(ImeInputMode.TEXT));
        var text = org.glavo.oruto.spi.ime.ImeInputOptions.of(ImeInputMode.TEXT);
        assertEquals(0x206, WaylandTextInputState.hints(text.withMultiline(true)));
        assertEquals(2, WaylandTextInputState.hints(text.withAutocapitalize(false)));
        assertEquals(4, WaylandTextInputState.hints(text.withAutocorrect(false)));
        for (var mode : java.util.List.of(ImeInputMode.URL, ImeInputMode.EMAIL))
            assertEquals(0x100, WaylandTextInputState.hints(org.glavo.oruto.spi.ime.ImeInputOptions.of(mode)));
        assertEquals(0xc0, WaylandTextInputState.hints(org.glavo.oruto.spi.ime.ImeInputOptions.of(ImeInputMode.PASSWORD).withMultiline(true)));
    }
}
