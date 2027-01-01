package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.StandardShortcut;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.style.StyleSheet;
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
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/// Tests Slice 106B core declarative widget specs and short-name factories.
@NotNullByDefault
final class CoreSpecsTest {
    /// Opacity leaves local declarations and reusable sheet rules intact across signal changes.
    @Test
    void opacityComposesWithLocalAndSharedStyles() {
        var opacity = Signal.ofFloat(0.75f);
        var radii = CornerRadii.all(6);
        var sheet = StyleSheet.of(b -> b.bg(Color.BLACK).set(StyleKey.CORNER_RADII, radii).opacity(0.9f));
        var base = Box.empty().padding(4).style(sheet);
        var root = Flex.row(base.opacity(0.5f), base.opacity(opacity), base,
                Box.empty().background(Color.WHITE).opacity(opacity)).materialize();

        try (var runtime = new UIRuntime()) {
            runtime.mount(root, Environment.empty());
            runtime.commitFrame(0);
            var children = root.children();
            assertEquals(0.5f, children.get(0).presented(StyleKey.OPACITY));
            assertEquals(0.75f, children.get(1).presented(StyleKey.OPACITY));
            assertEquals(0.9f, children.get(2).presented(StyleKey.OPACITY));

            opacity.set(0.25f);
            runtime.commitFrame(1);
            assertEquals(0.25f, children.get(1).presented(StyleKey.OPACITY));
            assertEquals(0.5f, children.get(0).presented(StyleKey.OPACITY));
            for (int i = 0; i < 3; i++) {
                assertEquals(Brush.solid(Color.BLACK), children.get(i).presented(StyleKey.BACKGROUND));
                assertEquals(radii, children.get(i).presented(StyleKey.CORNER_RADII));
                assertEquals(4f, children.get(i).presented(StyleKey.PADDING_INLINE));
            }
            assertEquals(Brush.solid(Color.WHITE), children.get(3).presented(StyleKey.BACKGROUND));
            assertEquals(0.25f, children.get(3).presented(StyleKey.OPACITY));
        }
    }

    /// A null signal value clears the explicit accessible name.
    @Test
    void reactiveSemanticNameCanBeCleared() {
        Signal<@Nullable String> name = Signal.of("Before");
        var widget = Box.empty().semanticName(name).materialize();
        try (var runtime = new UIRuntime()) {
            runtime.mount(widget, Environment.empty());
            runtime.commitFrame(0);
            assertEquals("Before", widget.semanticName());
            name.set(null);
            runtime.commitFrame(1);
            assertNull(widget.semanticName());
            name.set("After");
            runtime.commitFrame(2);
            assertEquals("After", widget.semanticName());
        }
    }

    /// A standard shortcut's description survives platform resolution.
    @Test
    void standardShortcutPreservesDescription() {
        var widget = Box.empty().standardShortcut(StandardShortcut.COPY, () -> true, () -> {}, "Copy text")
                .materialize();
        try (var runtime = new UIRuntime()) {
            runtime.mount(widget, Environment.empty());
            var bindings = widget.acceleratorBindings();
            assertFalse(bindings.isEmpty());
            for (var binding : bindings) assertEquals("Copy text", binding.description());
        }
    }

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
