package org.glavo.oruto.widgets.docking.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.widgets.docking.DockController;
import org.glavo.oruto.widgets.docking.DockLayout;
import org.glavo.oruto.widgets.docking.DockNode;
import org.glavo.oruto.widgets.docking.DockPanel;
import org.glavo.oruto.widgets.docking.DockWorkspaceWidget;
import org.glavo.oruto.widgets.docking.DockZone;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link DockWorkspaceWidget} stateful panel preservation, directional drop zone mapping, and docking transitions.
@NotNullByDefault
final class DockWorkspaceInteractionTest {
    /// Verifies zone hit mapping across CENTER, LEFT, RIGHT, TOP, and BOTTOM edges.
    @Test void zoneHitMappingAndPreview() {
        var r = new Rect(0f, 0f, 200f, 100f);
        assertEquals(DockZone.CENTER, DockWorkspaceWidget.zoneAt(r, 100f, 50f));
        assertEquals(DockZone.LEFT, DockWorkspaceWidget.zoneAt(r, 10f, 50f));
        assertEquals(DockZone.RIGHT, DockWorkspaceWidget.zoneAt(r, 190f, 50f));
        assertEquals(DockZone.TOP, DockWorkspaceWidget.zoneAt(r, 100f, 5f));
        assertEquals(DockZone.BOTTOM, DockWorkspaceWidget.zoneAt(r, 100f, 95f));
        assertEquals(100f, DockWorkspaceWidget.previewRectFor(r, DockZone.LEFT).width());
    }

    /// Moving panels across splits and tabs preserves the exact live MovableContent widget slot.
    @Test void preservesLiveWidgetStateAcrossDocking() {
        var widgetA = BoxWidget.create();
        var widgetB = BoxWidget.create();
        var widgetC = BoxWidget.create();
        var controller = new DockController(DockLayout.EMPTY
                .dockPanel("a", "g1", DockZone.CENTER)
                .dockPanel("b", "g1", DockZone.CENTER)
                .dockPanel("c", "g2", DockZone.RIGHT))
                .registerPanel(DockPanel.of("a", "Panel A", () -> widgetA))
                .registerPanel(DockPanel.of("b", "Panel B", () -> widgetB))
                .registerPanel(DockPanel.of("c", "Panel C", () -> widgetC));

        var workspace = new DockWorkspaceWidget(controller);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800f, 600f), 1f, Color.WHITE);
            ui.mount(workspace);
            ui.commitFrame(0L);

            var slotB = controller.movableSlot("b");
            assertNotNull(slotB);
            assertSame(widgetB, slotB.children().getFirst());

            controller.dock("b", "g2", DockZone.RIGHT);
            ui.commitFrame(16_000_000L);
            assertSame(slotB, controller.movableSlot("b"));

            controller.dock("c", "g1", DockZone.CENTER);
            ui.commitFrame(32_000_000L);
            assertInstanceOf(DockNode.DockSplitNode.class, controller.layout().root());
        }
    }
}
