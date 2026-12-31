package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Show;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Tests Slice 106B core declarative widget specs and short-name factories.
@NotNullByDefault
final class CoreSpecsTest {
    @Test
    void specImmutabilityAndPrefixSharing() {
        var red = Color.srgb(1f, 0f, 0f);
        var blue = Color.srgb(0f, 0f, 1f);
        Box cardBase = Box.empty().padding(16).cornerRadii(CornerRadii.all(12));
        Box redCard = cardBase.background(red).child(Text.of("Red"));
        Box blueCard = cardBase.background(blue).child(Text.of("Blue"));

        try (var runtime = new UIRuntime()) {
            var env = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
            runtime.configureViewport(new Size(600, 200), 1f, Color.WHITE);
            var root = Flex.row(cardBase, redCard, blueCard).materialize();
            runtime.mount(root, env);
            runtime.commitFrame(0);

            var baseWidget = (BoxWidget) root.children().get(0);
            var redWidget = (BoxWidget) root.children().get(1);
            var blueWidget = (BoxWidget) root.children().get(2);

            assertEquals(Brush.solid(Color.TRANSPARENT), baseWidget.presented(StyleKey.BACKGROUND));
            assertTrue(baseWidget.children().isEmpty());
            assertEquals(Brush.solid(red), redWidget.presented(StyleKey.BACKGROUND));
            assertEquals(16f, redWidget.presented(StyleKey.PADDING_INLINE));
            assertEquals(Brush.solid(blue), blueWidget.presented(StyleKey.BACKGROUND));
            assertEquals(16f, blueWidget.presented(StyleKey.PADDING_INLINE));
            assertEquals(1, redWidget.children().size());
            assertEquals(1, blueWidget.children().size());
        }
    }

    @Test
    void repeatedMaterializationProducesIndependentNodes() {
        var badge = Box.empty().padding(4).child(Text.of("NEW"));
        var layout = Flex.row(badge, badge);

        try (var runtime = new UIRuntime()) {
            var env = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
            runtime.configureViewport(new Size(400, 200), 1f, Color.WHITE);
            var root = layout.materialize();
            runtime.mount(root, env);
            assertDoesNotThrow(() -> runtime.commitFrame(0));
            assertEquals(2, root.children().size());
            assertNotSame(root.children().get(0), root.children().get(1));
            assertNotEquals(root.children().get(0).nodeId(), root.children().get(1).nodeId());
        }
    }

    @Test
    void reactiveTextBoxAndShowUpdateWithoutParentRebuild() {
        var title = Signal.of("First");
        Signal<Brush> accent = Signal.of(Brush.solid(Color.srgb(1f, 0f, 0f)));
        var visible = Signal.ofBoolean(false);

        var tree = Flex.column(
                Text.of(title),
                Box.empty().background(accent).size(100, 40),
                Show.when(visible, () -> Text.of("Shown"))
        );

        try (var runtime = new UIRuntime()) {
            var env = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
            runtime.configureViewport(new Size(400, 300), 1f, Color.WHITE);
            var root = tree.materialize();
            runtime.mount(root, env);
            runtime.commitFrame(0);

            var label = (TextWidget) root.children().get(0);
            var showNode = root.children().get(2);
            assertEquals("First", label.text());
            assertTrue(showNode.children().isEmpty());

            title.set("Second");
            accent.set(Brush.solid(Color.srgb(0f, 1f, 0f)));
            visible.set(true);
            runtime.commitFrame(16_000_000L);

            assertEquals("Second", label.text());
            assertEquals(Brush.solid(Color.srgb(0f, 1f, 0f)),
                    root.children().get(1).presented(StyleKey.BACKGROUND));
            assertEquals(1, showNode.children().size());
        }
    }

    @Test
    void scrollViewSpecHandsOffControllerAcrossSwitchBranches() {
        var key = Signal.of("a");
        var controller = new ScrollController();
        var spec = Switch.of(key, k -> ScrollView.vertical(controller, Box.empty().size(200, k.equals("a") ? 1000 : 1200)));

        try (var runtime = new UIRuntime()) {
            runtime.configureViewport(new Size(300, 200), 1f, Color.WHITE);
            runtime.mount(spec);
            runtime.commitFrame(0);
            assertTrue(controller.isAttached());
            controller.jumpTo(80);
            assertEquals(80, controller.offset(), 0.01);

            key.set("b");
            assertDoesNotThrow(() -> runtime.commitFrame(16_000_000L));
            assertTrue(controller.isAttached());
            controller.jumpTo(150);
            assertEquals(150, controller.offset(), 0.01);
        }
    }
}
