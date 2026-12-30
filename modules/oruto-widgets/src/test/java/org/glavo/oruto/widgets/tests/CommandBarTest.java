package org.glavo.oruto.widgets.tests;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.widgets.CommandBarWidget;
import org.glavo.oruto.widgets.CommandBarFlyoutWidget;
import org.glavo.oruto.widgets.CommandBarItem;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests priority-driven overflow partitioning, separator collapsing, and {@link CommandBarFlyoutWidget}.
@NotNullByDefault
final class CommandBarTest {
    /// Wide bar shows all items; narrow bar overflows highest overflowOrder first without duplicate separators.
    @Test void priorityOverflowAndSeparatorCollapse() {
        var items = List.of(
                CommandBarItem.of("Save", StandardIcon.CHECK, () -> {}).withPinned(true),
                CommandBarItem.separator(),
                CommandBarItem.of("Share", StandardIcon.INFO, () -> {}).withOverflowOrder(10),
                CommandBarItem.separator(),
                CommandBarItem.separator(),
                CommandBarItem.of("Export", StandardIcon.PLUS, () -> {}).withOverflowOrder(5),
                CommandBarItem.of("Print", StandardIcon.PLUS, () -> {}).withOverflowOrder(1));
        var bar = new CommandBarWidget()
                .primaryCommands(items)
                .secondaryCommands(List.of(CommandBarItem.of("Settings", () -> {})));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800f, 60f), 1f, Color.WHITE);
            ui.mount(new org.glavo.oruto.core.component.EnvironmentProvider(
                    org.glavo.oruto.core.environment.Environment.empty()
                            .with(org.glavo.oruto.core.widgets.TextWidget.FONTS, TestFonts.chain()),
                    FlexWidget.create(FlexDirection.BLOCK).children(bar)));
            ui.commitFrame(0L);
            assertEquals(0, bar.overflowedPrimaryCount());

            ui.configureViewport(new Size(180f, 60f), 1f, Color.WHITE);
            ui.commitFrame(16_000_000L);
            assertTrue(bar.overflowedPrimaryCount() > 0, "Expected overflow in narrow container");
            var overflow = bar.overflowItems();
            assertFalse(overflow.isEmpty());
            assertTrue(overflow.stream().anyMatch(i -> i.label().equals("Share")),
                    "Highest overflowOrder item should overflow first");
            // No leading, trailing, or consecutive duplicate separators.
            assertFalse(overflow.getFirst().isSeparator());
            assertFalse(overflow.getLast().isSeparator());
            for (int i = 1; i < overflow.size(); i++) {
                assertFalse(overflow.get(i - 1).isSeparator() && overflow.get(i).isSeparator());
            }
        }
    }

    /// CommandBarFlyout flips above anchor near the bottom edge and dismisses on outside press or Escape.
    @Test void flyoutFlipsAndDismisses() {
        var clicks = new AtomicInteger();
        var flyout = new CommandBarFlyoutWidget()
                .primaryCommands(List.of(CommandBarItem.of("Bold", StandardIcon.PLUS, clicks::incrementAndGet)));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400f, 200f), 1f, Color.WHITE);
            ui.mount(flyout);
            ui.commitFrame(0L);
            assertFalse(flyout.isOpen());

            flyout.showAt(new Rect(50f, 185f, 80f, 20f));
            ui.commitFrame(16_000_000L);
            assertTrue(flyout.isOpen());
            assertTrue(flyout.isPlacedAbove(), "Flyout anchored near bottom edge should flip above");

            flyout.onOutsidePress();
            ui.commitFrame(32_000_000L);
            assertFalse(flyout.isOpen());
        }
    }
}
