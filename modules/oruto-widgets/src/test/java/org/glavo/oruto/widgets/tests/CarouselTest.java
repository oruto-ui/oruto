package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.stream.IntStream;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.Carousel;
import org.glavo.oruto.widgets.CarouselController;
import org.glavo.oruto.widgets.CarouselStrategy;
import org.glavo.oruto.widgets.CarouselWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies generalized theme-neutral {@link Carousel} and {@link CarouselWidget}.
@NotNullByDefault
final class CarouselTest {
    @Test
    void neutralCarouselVirtualizesAndScrollsViaController() {
        var items = Signal.of(IntStream.range(0, 100).boxed().toList());
        var controller = new CarouselController();
        var env = Themes.light().environment().with(TextWidget.FONTS, TestFonts.chain());

        try (var p = HeadlessTestPlatform.create(new Size(640f, 260f), 1f, Color.WHITE)) {
            var carousel = (CarouselWidget<?>) Carousel.of(items, i -> i,
                            (item, _) -> Box.of(Text.of(item.map(String::valueOf))))
                    .controller(controller)
                    .strategy(CarouselStrategy.MULTI_BROWSE)
                    .preferredItemExtent(200f)
                    .itemSpacing(8f)
                    .materialize();
            p.mount(carousel, env);
            p.commit();
            assertEquals(100, carousel.itemCount());
            assertTrue(carousel.activeChildren().size() < 20);
            assertTrue(controller.isAttached());

            controller.scrollToItem(10, false);
            p.commit();
            assertTrue(controller.activeIndex().get() >= 9);
            assertEquals(0, p.runtime().activeTickers());
        }
    }
}
