package org.glavo.oruto.theme.fluent2.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.fluent2.Fluent2Theme;
import org.glavo.oruto.theme.fluent2.component.Fluent2Card;
import org.glavo.oruto.theme.fluent2.component.Fluent2Expander;
import org.glavo.oruto.theme.fluent2.component.Fluent2InfoBar;
import org.glavo.oruto.theme.fluent2.component.Fluent2ListItemWidget;
import org.glavo.oruto.theme.fluent2.component.Fluent2NavItem;
import org.glavo.oruto.widgets.tests.Fluent2TestFonts;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Regression tests for Fluent 2 press-capture clicks, semantics reactivity, InfoBar roles, and Expander row toggle.
@NotNullByDefault
final class Fluent2A11yAndInteractionTest {
    @Test
    void dragInReleaseDoesNotFireClickAndSemanticClickAndSelectedWork() {
        var cardClicks = new AtomicInteger();
        var navClicks = new AtomicInteger();
        var listClicks = new AtomicInteger();
        var navSelected = Signal.ofBoolean(false);
        var listSelected = Signal.ofBoolean(false);
        var env = Fluent2Theme.light().environment().with(TextWidget.FONTS, Fluent2TestFonts.chain());

        try (var h = HeadlessTestPlatform.create(new Size(480, 320), 1f, Color.WHITE)) {
            var card = Fluent2Card.of(Text.of("Card")).interactive(cardClicks::incrementAndGet).materialize();
            var nav = Fluent2NavItem.of("NavItem").selected(navSelected).onClick(navClicks::incrementAndGet).materialize();
            var list = Fluent2ListItemWidget.of("ListItem").selected(listSelected).onClick(listClicks::incrementAndGet);
            var root = ColumnWidget.create().gap(8f).children(card, nav, list);
            h.mount(root, env);
            h.commit();

            var cardNode = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Card"));
            var navNode = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.TAB, "NavItem"));
            var listNode = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.LIST_ITEM, "ListItem"));

            // Dragging from outside each target and releasing inside must not activate onClick.
            h.drag(450f, 300f, cardNode.bounds().centerX(), cardNode.bounds().centerY(), 4, PointerKind.MOUSE);
            h.drag(450f, 300f, navNode.bounds().centerX(), navNode.bounds().centerY(), 4, PointerKind.MOUSE);
            h.drag(450f, 300f, listNode.bounds().centerX(), listNode.bounds().centerY(), 4, PointerKind.MOUSE);
            assertEquals(0, cardClicks.get());
            assertEquals(0, navClicks.get());
            assertEquals(0, listClicks.get());

            // Semantic CLICK activates all three.
            h.performAction(cardNode, SemanticAction.CLICK);
            h.performAction(navNode, SemanticAction.CLICK);
            h.performAction(listNode, SemanticAction.CLICK);
            assertEquals(1, cardClicks.get());
            assertEquals(1, navClicks.get());
            assertEquals(1, listClicks.get());

            // Toggling reactive selected signals updates semantic SELECTED flags immediately on next commit.
            assertEquals(0, navNode.flags() & SemanticFlag.SELECTED.mask());
            assertEquals(0, listNode.flags() & SemanticFlag.SELECTED.mask());
            navSelected.set(true);
            listSelected.set(true);
            h.commit();
            navNode = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.TAB, "NavItem"));
            listNode = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.LIST_ITEM, "ListItem"));
            assertNotEquals(0, navNode.flags() & SemanticFlag.SELECTED.mask());
            assertNotEquals(0, listNode.flags() & SemanticFlag.SELECTED.mask());
        }
    }

    @Test
    void infoBarExposesAlertAndStatusRoles() {
        var env = Fluent2Theme.light().environment().with(TextWidget.FONTS, Fluent2TestFonts.chain());
        try (var h = HeadlessTestPlatform.create(new Size(640, 320), 1f, Color.WHITE)) {
            var root = ColumnWidget.create().gap(8f).children(
                    Fluent2InfoBar.of(Fluent2InfoBar.Severity.INFORMATIONAL, "Info", "Saved").materialize(),
                    Fluent2InfoBar.of(Fluent2InfoBar.Severity.SUCCESS, "Done", "Synced").materialize(),
                    Fluent2InfoBar.of(Fluent2InfoBar.Severity.WARNING, "Warn", "Low disk").materialize(),
                    Fluent2InfoBar.of(Fluent2InfoBar.Severity.ERROR, "Err", "Failed").materialize()
            );
            h.mount(root, env);
            h.commit();

            assertNotNull(h.findByRoleAndName(SemanticRole.STATUS, "Info: Saved"));
            assertNotNull(h.findByRoleAndName(SemanticRole.STATUS, "Done: Synced"));
            assertNotNull(h.findByRoleAndName(SemanticRole.ALERT, "Warn: Low disk"));
            assertNotNull(h.findByRoleAndName(SemanticRole.ALERT, "Err: Failed"));
        }
    }

    @Test
    void expanderHeaderTogglesAcrossFullRowAndExposesExpandedFlag() {
        var expanded = Signal.ofBoolean(false);
        var env = Fluent2Theme.light().environment().with(TextWidget.FONTS, Fluent2TestFonts.chain());
        try (var h = HeadlessTestPlatform.create(new Size(480, 240), 1f, Color.WHITE)) {
            var expander = Fluent2Expander.of("Advanced", Text.of("Body"))
                    .description("Extra settings")
                    .expanded(expanded, expanded::set)
                    .materialize();
            h.mount(expander, env);
            h.commit();

            var header = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Advanced"));
            assertEquals(0, header.flags() & SemanticFlag.EXPANDED.mask());

            // Clicking the leading area of the header (away from the trailing chevron button) toggles expansion.
            h.click(header.bounds().x() + 24f, header.bounds().centerY());
            h.commit();
            assertTrue(expanded.get());
            header = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Advanced"));
            assertNotEquals(0, header.flags() & SemanticFlag.EXPANDED.mask());

            h.click(header.bounds().x() + 24f, header.bounds().centerY());
            h.commit();
            assertFalse(expanded.get());
            header = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Advanced"));
            assertEquals(0, header.flags() & SemanticFlag.EXPANDED.mask());
        }
    }
}
