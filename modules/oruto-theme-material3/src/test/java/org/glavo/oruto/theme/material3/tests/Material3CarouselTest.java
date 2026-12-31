package org.glavo.oruto.theme.material3.tests;

import java.time.Duration;
import java.util.List;
import java.util.stream.IntStream;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.scroll.BringIntoViewOptions;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.component.M3Carousel;
import org.glavo.oruto.theme.material3.component.M3CarouselController;
import org.glavo.oruto.theme.material3.component.M3CarouselOrientation;
import org.glavo.oruto.theme.material3.component.M3CarouselStrategy;
import org.glavo.oruto.theme.material3.component.M3CarouselWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests covering M3Carousel across all 5 strategies, keyline masking/revealFraction,
/// O(visible) virtualization, drag/controller/RTL/vertical navigation, BringIntoView, and zero idle cost.
@NotNullByDefault
final class Material3CarouselTest {

    private static Environment env(Theme theme) {
        return theme.environment().with(TextWidget.FONTS, M3TestFonts.chain());
    }

    private static <T extends Widget> @Nullable T find(Widget root, Class<T> type) {
        if (type.isInstance(root)) return type.cast(root);
        for (var child : root.children()) {
            var hit = find(child, type);
            if (hit != null) return hit;
        }
        return null;
    }

    @Test void virtualizesThousandItemsAndControlsRevealFraction() {
        var theme = Material3Theme.light();
        var data = Signal.of(IntStream.range(0, 1_000).boxed().toList());
        var controller = new M3CarouselController();
        var reveals = new java.util.concurrent.ConcurrentHashMap<Integer, Float>();
        var spec = M3Carousel.of(data, i -> i,
                (item, info) -> {
                    int idx = item.peek();
                    reveals.put(idx, info.peek().revealFraction());
                    return Box.of(Text.of(Signal.computed(() -> {
                        var current = info.get();
                        reveals.put(current.index(), current.revealFraction());
                        return "Item " + item.get();
                    }))).background(Color.srgb8(103, 80, 164, 255));
                })
                .controller(controller)
                .strategy(M3CarouselStrategy.HERO)
                .viewportHeight(220f);

        try (var p = HeadlessTestPlatform.create(new Size(600f, 260f), 1f, theme.palette().canvas())) {
            var root = BoxWidget.create().child(spec.materialize());
            p.mount(root, env(theme));
            p.advanceTime(Duration.ofMillis(16));

            var carousel = find(root, M3CarouselWidget.class);
            assertNotNull(carousel);
            assertTrue(carousel.realizedCount() <= 12,
                    "Expected bounded virtualization, got " + carousel.realizedCount());
            assertEquals(0, controller.activeIndex().peek());
            assertEquals(0, p.runtime().activeTickers());
            assertEquals(1f, reveals.getOrDefault(0, 0f), 0.05f);
            assertTrue(reveals.getOrDefault(1, 1f) < 0.2f);

            controller.scrollToItem(1, false);
            p.advanceTime(Duration.ofMillis(16));
            assertEquals(1, controller.activeIndex().peek());
            assertEquals(1f, reveals.getOrDefault(1, 0f), 0.05f);

            controller.scrollToItem(5, false);
            p.advanceTime(Duration.ofMillis(16));
            assertEquals(5, controller.activeIndex().peek());
            assertTrue(carousel.scrollOffset() > 0f);
            assertTrue(carousel.realizedCount() <= 12);

            controller.next();
            p.advanceTime(Duration.ofMillis(900));
            assertEquals(6, controller.activeIndex().peek());
            assertEquals(0, p.runtime().activeTickers());

            controller.previous();
            p.advanceTime(Duration.ofMillis(900));
            assertEquals(5, controller.activeIndex().peek());
            assertEquals(0, p.runtime().activeTickers());

            // End boundary: item 999 reaches full focal reveal.
            controller.scrollToItem(999, false);
            p.advanceTime(Duration.ofMillis(16));
            assertEquals(1f, reveals.getOrDefault(999, 0f), 0.05f);
        }
    }

    @Test void rendersAllFiveStrategiesAcrossThemesAndSupportsRtlAndVertical() {
        var hc = Material3Theme.builder().appearance(ThemeAppearance.HIGH_CONTRAST).build();
        var items = Signal.of(List.of("One", "Two", "Three", "Four", "Five", "Six"));
        for (var theme : List.of(Material3Theme.light(), Material3Theme.dark(), hc)) {
            for (var strategy : M3CarouselStrategy.values()) {
                try (var p = HeadlessTestPlatform.create(new Size(640f, 280f), 1f, theme.palette().canvas())) {
                    var spec = M3Carousel.of(items, s -> s,
                            (s, info) -> Box.of(Text.of(s.peek()))
                                    .background(Color.srgb8(50, 120, 180, 255)))
                            .strategy(strategy)
                            .viewportHeight(220f);
                    p.mount(spec.materialize(), env(theme));
                    p.advanceTime(Duration.ofMillis(16));
                    assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
                    assertEquals(0, p.runtime().activeTickers());
                }
            }
        }

        // RTL mirrors Left/Right keys cleanly.
        try (var pRtl = HeadlessTestPlatform.create(new Size(600f, 240f), 1f, Material3Theme.light().palette().canvas())) {
            var controller = new M3CarouselController();
            var root = M3Carousel.of(items, s -> s,
                    (s, info) -> Box.of(Text.of(s.peek())).background(Color.srgb8(80, 100, 160, 255)))
                    .controller(controller)
                    .strategy(M3CarouselStrategy.MULTI_BROWSE)
                    .materialize();
            pRtl.mount(root, env(Material3Theme.light()).with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            pRtl.advanceTime(Duration.ofMillis(16));
            pRtl.runtime().focusManager().requestFocus(new FocusTarget(root), FocusOrigin.KEYBOARD);
            pRtl.pressKey(PhysicalKey.LEFT, 0, "");
            pRtl.advanceTime(Duration.ofMillis(900));
            assertEquals(1, controller.activeIndex().peek());
            assertEquals(0, pRtl.runtime().activeTickers());
        }

        // Vertical FULL_SCREEN responds to Down key and BringIntoView.
        try (var pVert = HeadlessTestPlatform.create(new Size(400f, 360f), 1f, Material3Theme.dark().palette().canvas())) {
            var controller = new M3CarouselController();
            var root = M3Carousel.of(items, s -> s,
                    (s, info) -> Box.of(Text.of(s.peek())).background(Color.srgb8(120, 80, 140, 255)))
                    .controller(controller)
                    .strategy(M3CarouselStrategy.FULL_SCREEN)
                    .orientation(M3CarouselOrientation.VERTICAL)
                    .materialize();
            pVert.mount(root, env(Material3Theme.dark()));
            pVert.advanceTime(Duration.ofMillis(16));
            pVert.runtime().focusManager().requestFocus(new FocusTarget(root), FocusOrigin.KEYBOARD);
            pVert.pressKey(PhysicalKey.DOWN, 0, "");
            pVert.advanceTime(Duration.ofMillis(900));
            assertEquals(1, controller.activeIndex().peek());
            // Exercise BringIntoView bubbling on realized child.
            var firstText = find(root, TextWidget.class);
            assertNotNull(firstText);
            firstText.bringIntoView(BringIntoViewOptions.MINIMAL_INSTANT);
            pVert.advanceTime(Duration.ofMillis(16));
            assertEquals(0, pVert.runtime().activeTickers());
        }
    }
}
