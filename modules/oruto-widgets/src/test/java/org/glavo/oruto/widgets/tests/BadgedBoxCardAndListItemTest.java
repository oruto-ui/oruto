package org.glavo.oruto.widgets.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Insets;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.interaction.Interaction;
import org.glavo.oruto.core.interaction.PressInteraction;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.Alignment;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.BadgedBox;
import org.glavo.oruto.widgets.BadgedBoxWidget;
import org.glavo.oruto.widgets.Card;
import org.glavo.oruto.widgets.CardVariant;
import org.glavo.oruto.widgets.CardWidget;
import org.glavo.oruto.widgets.DefaultWidgetSkins;
import org.glavo.oruto.widgets.ListItem;
import org.glavo.oruto.widgets.ListItemWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link BadgedBox}, {@link Card}, and {@link ListItem} layout, RTL mirroring,
/// interaction sources, and merged single-focus-stop semantics.
@NotNullByDefault
final class BadgedBoxCardAndListItemTest {
    private static Environment testEnv() {
        return DefaultWidgetSkins.apply(Theme.from(Environment.empty())).environment()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.LOCALE, Locale.ENGLISH)
                .with(Environment.REDUCED_MOTION, true);
    }

    @Test
    void badgedBoxPreservesContentFootprintMirrorsRtlAndTogglesVisibility() {
        var visible = Signal.ofBoolean(true);
        var badged = (BadgedBoxWidget) BadgedBox.of(
                        Box.create().size(40f, 40f),
                        Badge.count(5))
                .alignment(Alignment.TOP_RIGHT)
                .badgeVisible(visible)
                .materialize();
        var root = org.glavo.oruto.core.widgets.FlexWidget.create(org.glavo.oruto.core.widgets.FlexDirection.ROW)
                .children(badged);

        try (var h = HeadlessTestPlatform.create(new Size(200f, 100f), 1f, Color.WHITE)) {
            h.mount(root, testEnv());
            Rect bb = Objects.requireNonNull(badged.layoutGeometry()).logicalBounds();
            assertEquals(40f, bb.width(), 0.01f);
            assertEquals(40f, bb.height(), 0.01f);
            Rect badgeLtr = Objects.requireNonNull(badged.badge().layoutGeometry()).logicalBounds();
            assertTrue(badgeLtr.centerX() > 30f, "Badge should anchor near right edge in LTR: " + badgeLtr);
            assertTrue(badged.isBadgeVisible());

            h.runtime().updateEnvironment(testEnv().with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            h.commit();
            Rect badgeRtl = Objects.requireNonNull(badged.badge().layoutGeometry()).logicalBounds();
            assertTrue(badgeRtl.centerX() < badgeLtr.centerX(), "Badge should mirror to left edge in RTL");

            visible.set(false);
            h.commit();
            assertFalse(badged.isBadgeVisible());
            assertEquals(1, badged.activeChildren().size());
        }
    }

    @Test
    void cardSupportsVariantsClickInteractionsAndNonInteractiveSemantics() {
        var clicks = new AtomicInteger();
        var selected = Signal.ofBoolean(false);
        var interactive = (CardWidget) Card.elevated(Text.of("Clickable"))
                .padding(Insets.all(12f))
                .onClick(clicks::incrementAndGet)
                .selected(selected)
                .testTag("card")
                .materialize();
        var staticCard = (CardWidget) Card.outlined(Text.of("Static")).materialize();
        var filledCard = Card.filled(Text.of("Filled")).materialize();

        var events = new ArrayList<Interaction>();
        Objects.requireNonNull(interactive.interactionSource()).subscribe(events::add);

        try (var h = HeadlessTestPlatform.create(new Size(320f, 240f), 1f, Color.WHITE)) {
            h.mount(org.glavo.oruto.core.widgets.FlexWidget.create(org.glavo.oruto.core.widgets.FlexDirection.COLUMN)
                    .gap(8f).children(interactive, staticCard, filledCard), testEnv());
            assertFalse(staticCard.isFocusable());
            assertEquals(SemanticRole.GROUP, staticCard.semanticProperties().role());
            assertTrue(interactive.isFocusable());
            assertEquals(CardVariant.ELEVATED, interactive.variant());

            var node = h.requireByTestTag("card");
            assertEquals(SemanticRole.BUTTON, node.role());
            h.click(node);
            assertEquals(1, clicks.get());
            assertTrue(events.stream().anyMatch(e -> e instanceof PressInteraction.Press));
            assertTrue(events.stream().anyMatch(e -> e instanceof PressInteraction.Release));

            h.runtime().focusManager().requestFocus(new FocusTarget(interactive), FocusOrigin.KEYBOARD);
            h.pressKey(PhysicalKey.ENTER, 0, null);
            assertEquals(2, clicks.get());

            selected.set(true);
            h.commit();
            assertTrue(h.requireByTestTag("card").hasFlag(SemanticFlag.SELECTED));
        }
    }

    @Test
    void listItemRowsProvideSlotsAndSingleFocusStopToggleSemantics() {
        var checked = Signal.ofBoolean(false);
        var switched = Signal.ofBoolean(false);
        var selected = Signal.ofBoolean(false);

        var passive = ListItem.of("Profile")
                .overline("ACCOUNT")
                .supportingText("Manage preferences")
                .leadingIcon(StandardIcon.SETTINGS)
                .trailingText("Edit")
                .showDivider(true)
                .materialize();
        var checkRow = (ListItemWidget) ListItem.checkable("Notifications", checked, checked::set)
                .testTag("check-row")
                .materialize();
        var switchRow = (ListItemWidget) ListItem.switchable("Dark mode", switched, switched::set)
                .testTag("switch-row")
                .materialize();
        var selectRow = (ListItemWidget) ListItem.selectable("Standard plan", selected, () -> selected.set(true))
                .testTag("select-row")
                .materialize();

        try (var h = HeadlessTestPlatform.create(new Size(360f, 360f), 1f, Color.WHITE)) {
            h.mount(org.glavo.oruto.core.widgets.FlexWidget.create(org.glavo.oruto.core.widgets.FlexDirection.COLUMN)
                    .children(passive, checkRow, switchRow, selectRow), testEnv());
            assertTrue(Objects.requireNonNull(passive.layoutGeometry()).logicalBounds().height() >= 88f);
            assertFalse(Objects.requireNonNull(checkRow.trailing()).isFocusable());
            assertFalse(Objects.requireNonNull(switchRow.trailing()).isFocusable());

            h.click(h.requireByTestTag("check-row"));
            h.commit();
            assertTrue(checked.peek());
            assertEquals(SemanticRole.CHECKBOX, h.requireByTestTag("check-row").role());

            h.performAction(h.requireByTestTag("switch-row"), SemanticAction.CLICK);
            h.commit();
            assertTrue(switched.peek());
            assertEquals(SemanticRole.SWITCH, h.requireByTestTag("switch-row").role());

            h.runtime().focusManager().requestFocus(new FocusTarget(selectRow), FocusOrigin.KEYBOARD);
            h.pressKey(PhysicalKey.SPACE, 0, " ");
            h.commit();
            assertTrue(selected.peek());
            assertTrue(h.requireByTestTag("select-row").hasFlag(SemanticFlag.SELECTED));
        }
    }

    @Test
    void cardEnabledAndSelectedSettersAfterConstructionTakeEffect() {
        var clicks = new java.util.concurrent.atomic.AtomicInteger();
        var card = org.glavo.oruto.widgets.CardWidget.of(
                org.glavo.oruto.core.widgets.BoxWidget.create().size(120, 60),
                org.glavo.oruto.widgets.CardVariant.OUTLINED,
                clicks::incrementAndGet);
        card.testTag("card");
        card.enabled(false);
        card.selected(true);
        try (var h = HeadlessTestPlatform.create(new Size(200, 120), 1f, Color.WHITE)) {
            h.mount(card, testEnv());
            var node = h.requireByTestTag("card");
            assertTrue(node.hasFlag(SemanticFlag.SELECTED));
            h.click(node.bounds().centerX(), node.bounds().centerY());
            h.commit();
            assertEquals(0, clicks.get(), "Card.enabled(false) after construction must block clicks");
            assertEquals(org.glavo.oruto.core.semantics.ActionDispatchStatus.REJECTED_BLOCKED_OR_DISABLED,
                    h.performAction(node, SemanticAction.CLICK));

            card.enabled(true);
            h.commit();
            h.click(h.requireByTestTag("card"));
            h.commit();
            assertEquals(1, clicks.get(), "Card.enabled(true) must re-enable clicks");

            var selectedSignal = org.glavo.oruto.base.reactive.Signal.ofBoolean(false);
            var enabledSignal = org.glavo.oruto.base.reactive.Signal.ofBoolean(true);
            card.selected(selectedSignal);
            card.enabled(enabledSignal);
            h.commit();
            assertFalse(h.requireByTestTag("card").hasFlag(SemanticFlag.SELECTED));

            selectedSignal.set(true);
            h.commit();
            assertTrue(h.requireByTestTag("card").hasFlag(SemanticFlag.SELECTED));

            enabledSignal.set(false);
            // First commit runs the reactive effect that schedules disabled(true) post-commit; second republishes hit testing.
            h.commit();
            h.commit();
            var disabledNode = h.requireByTestTag("card");
            h.click(disabledNode.bounds().centerX(), disabledNode.bounds().centerY());
            h.commit();
            assertEquals(1, clicks.get(), "Rebound enabled signal must block clicks when false");
            assertEquals(org.glavo.oruto.core.semantics.ActionDispatchStatus.REJECTED_BLOCKED_OR_DISABLED,
                    h.performAction(disabledNode, SemanticAction.CLICK));

            enabledSignal.set(true);
            h.commit();
            h.commit();
            h.click(h.requireByTestTag("card"));
            h.commit();
            assertEquals(2, clicks.get(), "Rebound enabled signal must re-enable clicks when true");
        }
    }
}
