package org.glavo.oruto.widgets.docking.tests;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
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

    /// Clicking a TextInput that stops propagation inside an inactive dock pane still activates that pane.
    @Test void clickInsideStoppedTextInputActivatesInactiveDockPane() {
        var inputA = TextInput.create();
        inputA.onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.DOWN) cx.stopPropagation();
        });
        var inputB = TextInput.create();
        var controller = new DockController(DockLayout.EMPTY
                .dockPanel("a", "g1", DockZone.CENTER)
                .dockPanel("b", "g2", DockZone.RIGHT))
                .registerPanel(DockPanel.of("a", "Panel A", () -> inputA))
                .registerPanel(DockPanel.of("b", "Panel B", () -> inputB));
        controller.activatePanel("b");

        var workspace = new DockWorkspaceWidget(controller);
        try (var host = HeadlessTestPlatform.create(new Size(800f, 600f), 1f, Color.WHITE)) {
            host.mount(workspace);
            var ui = host.runtime();
            assertEquals("b", controller.activePanelIdSignal().peek());

            var boundsA = Objects.requireNonNull(ui.lastHitTestSnapshot().entry(inputA, null)).worldBounds();
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    boundsA.centerX(), boundsA.centerY(), 1_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            host.commit();
            assertEquals("a", controller.activePanelIdSignal().peek());
        }
    }

    /// Closing a panel releases its retained MovableContent slot and switching tabs keeps the slot live.
    @Test void closePanelReleasesSlotAndTabSwitchKeepsMounted() {
        var controller = new DockController(DockLayout.EMPTY
                .dockPanel("a", "g1", DockZone.CENTER)
                .dockPanel("b", "g1", DockZone.CENTER))
                .registerPanel(DockPanel.of("a", "Panel A", BoxWidget::create))
                .registerPanel(DockPanel.of("b", "Panel B", BoxWidget::create));

        var workspace = new DockWorkspaceWidget(controller);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800f, 600f), 1f, Color.WHITE);
            ui.mount(workspace);
            ui.commitFrame(0L);

            var slotA = controller.movableSlot("a");
            var slotB = controller.movableSlot("b");
            assertNotNull(slotA);
            assertNotNull(slotB);

            controller.activatePanel("a");
            ui.commitFrame(16_000_000L);
            controller.activatePanel("b");
            ui.commitFrame(32_000_000L);
            assertSame(slotA, controller.movableSlot("a"));
            assertSame(slotB, controller.movableSlot("b"));

            controller.closePanel("a");
            ui.commitFrame(48_000_000L);
            // Closing removes the previous slot entry; querying again creates a fresh slot instead of leaking the old one.
            assertNotSame(slotA, controller.movableSlot("a"));
        }
    }
}
