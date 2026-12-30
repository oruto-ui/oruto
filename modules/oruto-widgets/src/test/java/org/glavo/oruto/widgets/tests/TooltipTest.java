package org.glavo.oruto.widgets.tests;

import org.jetbrains.annotations.*;
import static org.glavo.oruto.core.input.PhysicalKey.*;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.*;
import org.glavo.oruto.theme.Theme;
import java.lang.foreign.ValueLayout;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;


/// Deterministic desktop interactions and overlay layering regressions.
@NotNullByDefault
final class TooltipTest {
    /// Creates a fixed logical viewport.
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(420, 320), 1, Color.WHITE);
    }

    /// Reads packed RGB (`0xRRGGBB`) from a rendered RGBA8 buffer.
    private static int rgb(HeadlessTestPlatform app, int x, int y) {
        try (var pixels = app.renderPixels(SceneRenderResources.EMPTY)) {
            long off = pixels.rowOffset(y) + x * 4L;
            var seg = pixels.segment();
            return (Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, off)) << 16)
                    | (Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, off + 1)) << 8)
                    | Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, off + 2));
        }
    }

    /// Checks warm transfer, dismissal and keyboard activation.
    @Test void hoverAndFocus() {
        try (var app = host()) {
            var a = TooltipWidget.of(Button.of("One"), "First");
            var b = TooltipWidget.of(Button.of("Two"), "Second");
            app.mount(ColumnWidget.create().children(a, b), Environment.empty().with(TextWidget.FONTS, TestFonts.chain()));
            var one = requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "One")).bounds();
            var two = requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Two")).bounds();
            app.movePointer(one.centerX(), one.centerY(), PointerKind.MOUSE);
            assertEquals(0, app.runtime().activeTickers());
            long version = app.runtime().commitVersion();
            app.advanceTime(Duration.ofMillis(449));
            assertEquals(0, app.runtime().activeTickers());
            assertEquals(version, app.runtime().commitVersion());
            assertFalse(a.isOpen());
            app.advanceTime(Duration.ofMillis(1));
            assertTrue(a.isOpen());
            assertNull(app.runtime().focusManager().currentFocus());
            assertEquals(0, app.runtime().activeTickers());
            app.movePointer(two.centerX(), two.centerY(), PointerKind.MOUSE);
            assertTrue(b.isOpen());
            assertFalse(a.isOpen());
            app.movePointer(one.centerX(), one.centerY(), PointerKind.MOUSE);
            assertTrue(a.isOpen());
            app.pressKey(ESCAPE, 0, null);
            assertFalse(a.isOpen());
            app.movePointer(two.centerX(), two.centerY(), PointerKind.MOUSE);
            assertTrue(b.isOpen());
            app.click(two.centerX(), two.centerY());
            assertFalse(b.isOpen());
            app.pressKey(TAB, 0, null);
            assertTrue(a.isOpen());
            assertEquals(0, app.runtime().activeTickers());
        }
    }

    /// Header tooltip elevates above an opaque banner immediately below it and registers in overlays().
    @Test void headerTooltipPaintsAboveOpaqueSiblingBanner() {
        try (var app = host()) {
            var tip = TooltipWidget.of(Button.of("Theme"), "Appearance").placement(TooltipPlacement.BOTTOM).openDelayMillis(0);
            var header = BoxWidget.create().size(420, 40).child(tip);
            var banner = BoxWidget.create().size(420, 120).style(s -> s.bg(Color.srgb(0.3f, 0.3f, 0.8f)));
            app.mount(ColumnWidget.create().children(header, banner),
                    Environment.empty().with(TextWidget.FONTS, TestFonts.chain()));
            var btn = requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Theme")).bounds();
            app.movePointer(btn.centerX(), btn.centerY(), PointerKind.MOUSE);
            assertTrue(tip.isOpen());
            assertTrue(requireNonNull(app.runtime().lastHitTestSnapshot()).overlays().contains(tip));

            var expected = Theme.from(tip.environment()).palette().textPrimary().toSRGB();
            int expectedRgb = (Math.round(expected.c0() * 255f) << 16)
                    | (Math.round(expected.c1() * 255f) << 8)
                    | Math.round(expected.c2() * 255f);
            boolean sawTip = false;
            try (var pixels = app.renderPixels(SceneRenderResources.EMPTY)) {
                var seg = pixels.segment();
                for (int y = 44; y < 80 && !sawTip; y++) {
                    for (int x = 0; x < 420; x++) {
                        long off = pixels.rowOffset(y) + x * 4L;
                        int px = (Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, off)) << 16)
                                | (Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, off + 1)) << 8)
                                | Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, off + 2));
                        if (px == expectedRgb) {
                            sawTip = true;
                            break;
                        }
                    }
                }
            }
            assertTrue(sawTip, "Expected tooltip background pixels above banner");
        }
    }

    /// Expanded ComboBox inside a focus-bordered card paints its dropdown cleanly above the card border.
    @Test void comboDropdownPaintsAboveFocusBorderedCard() {
        try (var app = host()) {
            var combo = ComboBoxWidget.of(List.of("English", "Japanese", "Chinese"), "English");
            var card = BoxWidget.create().style(s -> s.bg(Color.WHITE).paddingInline(12).paddingBlock(8).borderWidth(2)
                    .bind(StyleKey.BORDER_COLOR, () -> Color.srgb(0, 0, 1))
                    .pseudo(PseudoState.FOCUS_WITHIN, f -> f.borderColor(Color.srgb(0, 0, 1))))
                    .child(combo);
            app.mount(ColumnWidget.create().children(card),
                    Environment.empty().with(TextWidget.FONTS, TestFonts.chain()));
            var cardBounds = requireNonNull(card.layoutGeometry()).snappedLogicalBounds();
            int borderY = Math.round(cardBounds.maxY()) - 1;
            var trigger = requireNonNull(app.findByRoleAndName(SemanticRole.COMBO_BOX, "Choices")).bounds();
            app.click(trigger.centerX(), trigger.centerY());
            assertTrue(combo.isExpanded());
            int sampled = rgb(app, Math.round(trigger.x() + 20), borderY);
            assertNotEquals(0x0000FF, sampled, "Card border must not slice across open ComboBox dropdown");
        }
    }

    /// Tooltip and Popover inside a ScrollView flip and clamp to the ScrollView clip bounds.
    @Test void tooltipAndPopoverClampToScrollViewClip() {
        try (var app = host()) {
            var tip = TooltipWidget.of(Button.of("Tip"), "Long hint").placement(TooltipPlacement.BOTTOM).openDelayMillis(0);
            var anchor = ActionButtonWidget.of("Pop");
            var pop = PopoverWidget.of(anchor, BoxWidget.create().size(120, 80)).placement(PopoverPlacement.BOTTOM_START);
            anchor.onClick(pop::toggle);
            var scroll = ScrollViewWidget.of(ColumnWidget.create().gap(40).children(
                    BoxWidget.create().height(40), tip, pop)).fitWidth(true);
            app.mount(BoxWidget.create().size(420, 160).child(scroll),
                    Environment.empty().with(TextWidget.FONTS, TestFonts.chain()));
            var scrollBounds = requireNonNull(scroll.layoutGeometry()).snappedLogicalBounds();

            var tipBtn = requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Tip")).bounds();
            app.movePointer(tipBtn.centerX(), tipBtn.centerY(), PointerKind.MOUSE);
            assertTrue(tip.isOpen());
            var tipOverlayBounds = requireNonNull(tip.children().getLast().layoutGeometry()).snappedLogicalBounds();
            var tipWorld = requireNonNull(requireNonNull(app.runtime().lastHitTestSnapshot())
                    .entry(tip.children().getLast(), null)).worldBounds();
            assertFalse(tipOverlayBounds.isEmpty());
            assertTrue(tipWorld.maxY() <= scrollBounds.maxY() + 0.5f,
                    "Tooltip should stay inside ScrollView clip: " + tipWorld + " vs " + scrollBounds);

            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Pop")));
            assertTrue(pop.isOpen());
            var popWorld = requireNonNull(requireNonNull(app.runtime().lastHitTestSnapshot())
                    .entry(pop.children().getLast(), null)).worldBounds();
            assertTrue(popWorld.maxY() <= scrollBounds.maxY() + 0.5f,
                    "Popover should stay inside ScrollView clip: " + popWorld + " vs " + scrollBounds);
        }
    }

    /// Non-blocking Drawer registers in overlays() and dismisses on outside press.
    @Test void nonBlockingDrawerDismissesOnOutsidePress() {
        try (var app = host()) {
            var outside = ActionButtonWidget.of("Outside");
            var drawer = DrawerWidget.of("Inspector", BoxWidget.create().size(120, 40)).modal(false).extent(140);
            app.mount(StackWidget.create().children(outside, drawer));
            app.runtime().runEventBatch(drawer::open);
            app.commit();
            assertTrue(drawer.isOpen());
            assertFalse(requireNonNull(app.runtime().lastHitTestSnapshot()).overlays().isEmpty());
            // DrawerSide.END docks at x=280..420; click on the outside button at x=50.
            app.click(50, 160);
            assertFalse(drawer.isOpen());
        }
    }
}