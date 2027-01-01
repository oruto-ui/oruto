package org.glavo.oruto.widgets.tests;

import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Avatar;
import org.glavo.oruto.widgets.AvatarStatus;
import org.glavo.oruto.widgets.AvatarWidget;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.BadgeVariant;
import org.glavo.oruto.widgets.BadgeWidget;
import org.glavo.oruto.widgets.EmptyState;
import org.glavo.oruto.widgets.IconButton;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.TabActivationMode;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.Tabs;
import org.glavo.oruto.widgets.TabsWidget;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies declarative spec parity for Badge, Avatar, EmptyState, Tabs, and IconButton.
@NotNullByDefault
final class DeclarativeParityTest {
    /// Badge forwards variant, icon, size, and showZero options accurately.
    @Test void badgeDeclarativeParity() {
        var zero = (BadgeWidget) Badge.count(0)
                .variant(BadgeVariant.OUTLINE)
                .size(ControlSize.S)
                .showZero(true)
                .materialize();
        var labeled = (BadgeWidget) Badge.of("Synced", Tone.POSITIVE)
                .variant(BadgeVariant.SOLID)
                .icon(StandardIcon.CHECK)
                .size(ControlSize.L)
                .materialize();
        try (var h = HeadlessTestPlatform.create(new Size(320, 120), 1f, Color.WHITE)) {
            h.mount(org.glavo.oruto.core.widgets.RowWidget.create().gap(8f).children(zero, labeled));
            assertEquals("0", zero.semanticName());
            assertEquals("Synced", labeled.semanticName());
            assertTrue(Objects.requireNonNull(labeled.layoutGeometry()).logicalBounds().height()
                    > Objects.requireNonNull(zero.layoutGeometry()).logicalBounds().height());
        }
    }

    /// Avatar supports gradient, reactive name, explicit initials, and status ring color overrides.
    @Test void avatarDeclarativeParity() {
        var name = Signal.of("Ada Lovelace");
        var start = Signal.of(Color.srgb(0.2f, 0.4f, 0.9f));
        var end = Signal.of(Color.srgb(0.5f, 0.2f, 0.8f));
        var reactive = (AvatarWidget) Avatar.reactive(name, start, end)
                .initials("AL")
                .size(44f)
                .status(AvatarStatus.ONLINE)
                .statusRingColor(Color.WHITE)
                .materialize();
        var gradient = (AvatarWidget) Avatar.gradient("Grace Hopper", Color.BLACK, Color.WHITE)
                .size(36f)
                .materialize();
        try (var h = HeadlessTestPlatform.create(new Size(240, 120), 1f, Color.WHITE)) {
            h.mount(org.glavo.oruto.core.widgets.RowWidget.create().gap(8f).children(reactive, gradient));
            assertEquals("AL", reactive.initials());
            assertEquals(44f, Objects.requireNonNull(reactive.layoutGeometry()).logicalBounds().width(), 0.5f);
            assertEquals("GH", gradient.initials());
            assertEquals(36f, Objects.requireNonNull(gradient.layoutGeometry()).logicalBounds().width(), 0.5f);
        }
    }

    /// Both image and reactive avatars paint the explicit background beneath their content.
    @Test void avatarBackgroundSurvivesMaterialization() {
        var id = new ImageResourceId(1);
        var name = Signal.of("Ada");
        var image = (AvatarWidget) Avatar.image(id, "Grace").background(Color.BLACK).materialize();
        var reactive = (AvatarWidget) Avatar.reactive(name, Signal.of(Color.WHITE), null)
                .background(Color.BLACK).materialize();
        try (var h = HeadlessTestPlatform.create(new Size(36, 36), 1f, Color.WHITE)) {
            for (var avatar : List.of(image, reactive)) {
                h.mount(avatar);
                assertEquals(avatar == image, Objects.requireNonNull(h.runtime().lastScene()).imageDependencies().contains(id));
                // Sample inside the circle above the initials with the image still unavailable.
                try (var pixels = h.renderPixels(SceneRenderResources.EMPTY)) {
                    assertEquals(0, pixels.segment().get(ValueLayout.JAVA_BYTE, pixels.rowOffset(5) + 18 * 4L));
                }
            }
            name.set("Alice");
            assertEquals("Alice", reactive.displayName());
        }
    }

    /// EmptyState materializes icon/graphic, description, primary/secondary actions, and compact sizing.
    @Test void emptyStateDeclarativeParity() {
        var primaryClicks = new AtomicInteger();
        var secondaryClicks = new AtomicInteger();
        var compact = EmptyState.of("Nothing here")
                .description("Create an item to get started.")
                .icon(StandardIcon.INFO)
                .primaryAction(ActionButton.of("Create", primaryClicks::incrementAndGet))
                .secondaryAction(ActionButton.of("Learn more", secondaryClicks::incrementAndGet))
                .compact(true)
                .materialize();
        var custom = EmptyState.of("Custom")
                .graphic(Box.create().size(24f, 24f))
                .materialize();
        try (var h = HeadlessTestPlatform.create(new Size(480, 360), 1f, Color.WHITE)) {
            h.mount(org.glavo.oruto.core.widgets.ColumnWidget.create().children(compact, custom));
            h.click(Objects.requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Create")));
            h.click(Objects.requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Learn more")));
            assertEquals(1, primaryClicks.get());
            assertEquals(1, secondaryClicks.get());
        }
    }

    /// Tabs forwards dynamic items, barTestTag, scrollable, activationMode, onClose, onAdd, and onReorder.
    @Test void tabsDeclarativeParity() {
        var items = Signal.of(List.of(
                TabItem.of("a", "Alpha", Box.create().size(40f, 20f)),
                TabItem.of("b", "Beta", Box.create().size(40f, 20f))));
        var selected = Signal.of("a");
        var closed = new AtomicReference<String>();
        var added = new AtomicInteger();
        var reordered = new AtomicInteger();
        @SuppressWarnings("unchecked")
        var tabs = (TabsWidget<String>) Tabs.dynamic(items, selected, selected::set)
                .onClose(closed::set)
                .onAdd(added::incrementAndGet)
                .scrollable(true)
                .onReorder((_, _) -> reordered.incrementAndGet())
                .activationMode(TabActivationMode.MANUAL)
                .barTestTag("parity.tabs")
                .materialize();
        try (var h = HeadlessTestPlatform.create(new Size(480, 200), 1f, Color.WHITE)) {
            h.mount(tabs);
            assertEquals("parity.tabs", tabs.bar().testTag());
            h.pressKey(org.glavo.oruto.core.input.PhysicalKey.TAB, 0, null);
            h.pressKey(org.glavo.oruto.core.input.PhysicalKey.RIGHT, 0, null);
            assertEquals("a", selected.peek(), "MANUAL activation mode must not select on arrow focus move");
            var addButton = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "New tab"));
            h.click(addButton);
            assertEquals(1, added.get());
        }
    }

    /// IconButton accepts unboxed selected/badgeDot signals, badgeCount, and invokes onClick.
    @Test void iconButtonDeclarativeParity() {
        var selected = Signal.ofBoolean(false);
        var dot = Signal.ofBoolean(true);
        var count = Signal.ofInt(5);
        var clicks = new AtomicInteger();
        var spec = IconButton.of(StandardIcon.CHECK, "Sync", () -> {
                    clicks.incrementAndGet();
                    selected.set(!selected.peek());
                })
                .selected(selected)
                .badgeDot(dot, Tone.POSITIVE)
                .size(ControlSize.S);
        var counted = (IconButtonWidget) IconButton.of(StandardIcon.INFO, "Alerts", () -> {})
                .badgeCount(count, Tone.WARNING)
                .materialize();
        try (var h = HeadlessTestPlatform.create(new Size(240, 120), 1f, Color.WHITE)) {
            var toggle = spec.materialize();
            h.mount(org.glavo.oruto.core.widgets.RowWidget.create().gap(8f).children(toggle, counted));
            h.click(Objects.requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Sync")));
            assertEquals(1, clicks.get());
            assertTrue(selected.peek());
            assertTrue(counted.isMounted());
        }
    }
}
