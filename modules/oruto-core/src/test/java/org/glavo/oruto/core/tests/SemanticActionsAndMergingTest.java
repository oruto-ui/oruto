package org.glavo.oruto.core.tests;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.semantics.ActionDispatchStatus;
import org.glavo.oruto.core.semantics.CallerRole;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticCustomAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticNode;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies universal widget-level semantic actions, custom actions, merging, clearing, and privacy stripping.
@NotNullByDefault
final class SemanticActionsAndMergingTest {
    /// Non-Control component exposing a widget-level CLICK action and custom action.
    @NotNullByDefault
    private static final class CustomTile extends Component {
        final AtomicInteger clicks = new AtomicInteger();
        final AtomicInteger archives = new AtomicInteger();

        CustomTile() {
            semanticName("Custom Tile");
            semanticRole(SemanticRole.LIST_ITEM);
            onSemanticAction(SemanticAction.CLICK, clicks::incrementAndGet);
            customSemanticAction("archive", "Archive item", archives::incrementAndGet);
        }

        @Override
        protected Widget build(BuildContext cx) {
            return BoxWidget.create().size(120, 40);
        }
    }

    /// Creates a baseline test environment with in-memory fonts.
    private static Environment env() {
        return Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
    }

    /// Non-Control widgets dispatch standard and custom semantic actions with full permission, modal, and staleness checks.
    @Test
    void widgetLevelAndCustomSemanticActions() {
        var tile = new CustomTile();
        tile.testTag("tile");
        var barrier = BoxWidget.create().size(200, 120);
        barrier.hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
        try (var h = HeadlessTestPlatform.create(new Size(200, 120), 1f, Color.WHITE)) {
            h.mount(tile, env());
            SemanticNode node = h.requireByTestTag("tile");
            assertTrue(node.actions().contains(SemanticAction.CLICK));
            assertTrue(node.actions().contains(SemanticAction.CUSTOM));
            assertEquals(List.of(new SemanticCustomAction("archive", "Archive item")), node.customActions());

            assertEquals(ActionDispatchStatus.DENIED_PERMISSION,
                    h.performAction(node, SemanticAction.CLICK, null, CallerRole.READ_ONLY_VIEWER));
            assertEquals(0, tile.clicks.get());

            assertEquals(ActionDispatchStatus.EXECUTED, h.performAction(node, SemanticAction.CLICK));
            assertEquals(1, tile.clicks.get());

            assertEquals(ActionDispatchStatus.EXECUTED, h.performCustomAction(node, "archive"));
            assertEquals(1, tile.archives.get());

            tile.disabled(true);
            h.commit();
            assertEquals(ActionDispatchStatus.REJECTED_BLOCKED_OR_DISABLED,
                    h.performAction(node, SemanticAction.CLICK));
            assertEquals(1, tile.clicks.get());

            tile.disabled(false);
            h.commit();
            h.runtime().unmount();
            h.commit();
            h.mount(StackWidget.create().children(tile, barrier), env());
            SemanticNode remounted = h.requireByTestTag("tile");
            assertEquals(ActionDispatchStatus.REJECTED_STALE_TARGET,
                    h.performAction(node, SemanticAction.CLICK));
            assertEquals(ActionDispatchStatus.REJECTED_BLOCKED_OR_DISABLED,
                    h.performAction(remounted, SemanticAction.CLICK));
        }
    }

    /// MERGE_DESCENDANTS collapses decorative descendants, preserves interactive children, and blocks sensitive text.
    @Test
    void mergeDescendantsAndPrivacyGuardrails() {
        var row = RowWidget.create().children(
                ColumnWidget.create().children(
                        TextWidget.of("Alice"),
                        TextWidget.of("Hello!"),
                        BoxWidget.create().child(TextWidget.of("TOP-SECRET")).sensitive(true)),
                Button.of("Reply", () -> {}));
        row.testTag("row").semanticRole(SemanticRole.LIST_ITEM).mergeSemantics();

        try (var h = HeadlessTestPlatform.create(new Size(320, 80), 1f, Color.WHITE)) {
            h.mount(row, env());
            SemanticNode merged = h.requireByTestTag("row");
            assertEquals("Alice, Hello!", merged.name());
            assertFalse(merged.name().contains("TOP-SECRET"), "Sensitive descendant text must not leak into merged label");
            assertEquals(1, merged.childIds().size(), "Only interactive Button should remain a child");
            SemanticNode child = h.runtime().semanticsBus().node(merged.childIds().getFirst());
            assertNotNull(child);
            assertEquals(SemanticRole.BUTTON, child.role());
            assertEquals("Reply", child.name());

            // Unmerged view retains raw descendant text nodes.
            var unmergedTexts = h.findAllUnmerged(n -> n.role() == SemanticRole.TEXT);
            assertTrue(unmergedTexts.size() >= 3);
            assertNotNull(h.findUnmergedByTestTag("row"));
        }
    }

    /// CLEAR_AND_SET suppresses all descendant semantic nodes and labels completely.
    @Test
    void clearAndSetSemanticsStripsDescendants() {
        var card = ColumnWidget.create().children(
                TextWidget.of("Internal A"),
                Button.of("Hidden Btn", () -> {}));
        card.testTag("card").clearAndSetSemantics("Summary Card");
        card.semanticDescription("Two items");

        try (var h = HeadlessTestPlatform.create(new Size(200, 100), 1f, Color.WHITE)) {
            h.mount(card, env());
            SemanticNode merged = h.requireByTestTag("card");
            assertEquals("Summary Card", merged.name());
            assertEquals("Two items", merged.description());
            assertTrue(merged.childIds().isEmpty());
            assertNull(h.findByRoleAndName(SemanticRole.BUTTON, "Hidden Btn"));
            assertTrue(h.findAllUnmerged(n -> n.role() == SemanticRole.BUTTON).size() == 1);
            assertEquals(SemanticFlag.ENABLED.mask(), merged.flags() & SemanticFlag.ENABLED.mask());
        }
    }
}
