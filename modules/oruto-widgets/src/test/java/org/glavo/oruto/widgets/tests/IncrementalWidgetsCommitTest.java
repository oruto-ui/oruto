package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.theme.Theme;
import org.glavo.oruto.widgets.theme.Themes;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies real themed controls retain their siblings' paint and geometry.
@NotNullByDefault
final class IncrementalWidgetsCommitTest {
    /// A local brush change leaves all other controls intact.
    @Test
    void themedButtonPaint() {
        try (var ui = new UiRuntime()) {
            var rows = new Widget[32];
            for (int i = 0; i < rows.length; i++) {
                var row = new Widget[32];
                for (int j = 0; j < row.length; j++) row[j] = ActionButton.of("Save");
                rows[i] = Stack.create().children(row);
            }
            ui.configureViewport(new Size(1280, 720), 1, Color.WHITE);
            ui.mount(Stack.create().children(rows), Environment.empty().with(Theme.KEY, Themes.light()));
            ui.commitFrame(1);
            rows[0].children().getFirst().style(s -> s.background(Color.BLACK));
            ui.commitFrame(2);
            var work = ui.lastCommitMetrics();
            assertEquals(0, work.layoutVisitedNodes());
            assertTrue(work.styleResolvedNodes() <= 4);
            assertTrue(work.recordedDisplayLists() <= 2);
            assertFalse(work.hitTestRebuilt());
        }
    }
}
