package org.glavo.oruto.core.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.FocusedValueKey;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.base.reactive.Signal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies identity-keyed focus-chain contextual routing via {@link FocusedValueKey}.
@NotNullByDefault
final class FocusedValuesTest {
    /// Simple focusable leaf pane for routing assertions.
    @NotNullByDefault
    private static final class FocusablePane extends ContainerWidget {
        /// Creates a focusable container.
        FocusablePane() {
            focusable(true);
            fixedSize(80, 40);
        }
    }

    /// Moving focus between panes switches resolved focused values and clearing resets to null.
    @Test void siblingSwitchNearestWinsAndClear() {
        var docKey = FocusedValueKey.<String>of("document");
        var modeKey = FocusedValueKey.<String>of("mode");
        var unrelatedKey = FocusedValueKey.<Integer>of("unrelated");

        var ui = new UIRuntime();
        ui.configureViewport(new Size(320, 200), 1f, Color.WHITE);

        var childA = new FocusablePane();
        var paneA = ColumnWidget.create().children(childA)
                .focusedValue(docKey, "A.java")
                .focusedValue(modeKey, "edit");
        var childB = new FocusablePane().focusedValue(modeKey, "preview");
        var paneB = ColumnWidget.create().children(childB)
                .focusedValue(docKey, "B.md")
                .focusedValue(modeKey, "read");
        var root = ColumnWidget.create().children(paneA, paneB)
                .focusedValue(docKey, "root");

        ui.mount(root);
        ui.commitFrame(1L);

        var docs = new ArrayList<@Nullable String>();
        var unrelatedHits = new AtomicInteger();
        var scope = root.mountScope();
        var docSig = ui.focusManager().focusedValueSignal(docKey);
        var unrelatedSig = ui.focusManager().focusedValueSignal(unrelatedKey);
        scope.effect(() -> docs.add(docSig.get()));
        scope.effect(() -> {
            unrelatedSig.get();
            unrelatedHits.incrementAndGet();
        });

        assertEquals(java.util.Collections.singletonList((String) null), docs);
        assertEquals(1, unrelatedHits.get());

        assertTrue(ui.focusManager().requestFocus(new FocusTarget(childA), FocusOrigin.PROGRAMMATIC));
        assertEquals("A.java", ui.focusManager().focusedValues().get(docKey));
        assertEquals("edit", ui.focusManager().focusedValues().get(modeKey));

        // Mutating an ancestor of current focus updates immediately without moving focus.
        paneA.focusedValue(docKey, "A-renamed.java");
        assertEquals("A-renamed.java", ui.focusManager().focusedValues().get(docKey));

        // Mutating an unrelated sibling never changes focused values.
        int beforeUnrelated = docs.size();
        paneB.focusedValue(docKey, "B-renamed.md");
        assertEquals(beforeUnrelated, docs.size());

        // Switching to pane B resolves nearest-ancestor-wins precedence (childB overrides paneB modeKey).
        assertTrue(ui.focusManager().requestFocus(new FocusTarget(childB), FocusOrigin.PROGRAMMATIC));
        assertEquals("B-renamed.md", ui.focusManager().focusedValues().get(docKey));
        assertEquals("preview", ui.focusManager().focusedValues().get(modeKey));

        // Clearing focus resets snapshot to EMPTY.
        ui.focusManager().clearFocus();
        assertTrue(ui.focusManager().focusedValues().isEmpty());
        assertNull(ui.focusManager().focusedValues().get(docKey));
        assertEquals(1, unrelatedHits.get());
    }

    /// Unmounting the focused subtree clears its focused values cleanly.
    @Test void unmountClearsFocusedValues() {
        var docKey = FocusedValueKey.<String>of("doc");
        var visible = Signal.ofBoolean(true);
        var leaf = new FocusablePane().focusedValue(docKey, "secret.txt");
        var ui = new UIRuntime();
        ui.configureViewport(new Size(200, 120), 1f, Color.WHITE);
        ui.mount(org.glavo.oruto.core.component.ShowWidget.when(visible, () -> leaf));
        ui.commitFrame(1L);

        assertTrue(ui.focusManager().requestFocus(new FocusTarget(leaf), FocusOrigin.PROGRAMMATIC));
        assertEquals("secret.txt", ui.focusManager().focusedValues().get(docKey));

        visible.set(false);
        ui.commitFrame(2L);
        assertNull(ui.focusManager().currentFocus());
        assertTrue(ui.focusManager().focusedValues().isEmpty());
    }
}
