package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Tooltip;
import org.glavo.oruto.widgets.TooltipAction;
import org.glavo.oruto.widgets.TooltipWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies lifted rich tooltip subhead, interactive actions, hover bridge, persistent mode, and Escape dismissal.
@NotNullByDefault
final class RichTooltipTest {
    @Test
    void richTooltipHoverBridgeActionClickAndEscape() {
        var clicks = new AtomicInteger();
        var env = Themes.light().environment().with(TextWidget.FONTS, TestFonts.chain());
        try (var p = HeadlessTestPlatform.create(new Size(640f, 320f), 1f, Color.WHITE)) {
            var tip = (TooltipWidget) Tooltip.rich(ActionButton.of("Info", () -> {}), "More context")
                    .subhead("Details")
                    .actions(List.of(TooltipAction.of("Open docs", clicks::incrementAndGet)))
                    .openDelayMillis(100)
                    .closeDelayMillis(80)
                    .materialize();
            p.mount(BoxWidget.create().child(tip).style(s -> s.paddingInline(40f).paddingBlock(80f)), env);
            assertFalse(tip.isOpen());

            var anchor = Objects.requireNonNull(p.findByRoleAndName(SemanticRole.BUTTON, "Info"));
            p.movePointer(anchor.bounds().centerX(), anchor.bounds().centerY(), PointerKind.MOUSE);
            p.advanceTime(Duration.ofMillis(120));
            assertTrue(tip.isOpen());

            // Moving onto the action button keeps the tooltip open (hover bridge) and clicks execute.
            var action = Objects.requireNonNull(p.findByRoleAndName(SemanticRole.BUTTON, "Open docs"));
            p.movePointer(action.bounds().centerX(), action.bounds().centerY(), PointerKind.MOUSE);
            p.advanceTime(Duration.ofMillis(250));
            assertTrue(tip.isOpen());
            p.click(action);
            p.commit();
            assertEquals(1, clicks.get());
            assertFalse(tip.isOpen());

            // Escape closes a focused persistent rich tooltip.
            tip.persistent(true);
            tip.show();
            p.commit();
            assertTrue(tip.isOpen());
            var btn = Objects.requireNonNull(p.findByRoleAndName(SemanticRole.BUTTON, "Open docs"));
            var hit = Objects.requireNonNull(p.runtime().lastHitTestSnapshot()
                    .hitTest(btn.bounds().centerX(), btn.bounds().centerY(), PointerKind.MOUSE));
            assertTrue(p.runtime().focusManager().requestFocus(new FocusTarget(hit.widget()), FocusOrigin.KEYBOARD));
            p.commit();
            p.pressKey(PhysicalKey.ESCAPE, 0, null);
            assertFalse(tip.isOpen());
        }
    }
}
