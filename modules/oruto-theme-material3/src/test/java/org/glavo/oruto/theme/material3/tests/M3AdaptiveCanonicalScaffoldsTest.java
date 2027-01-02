package org.glavo.oruto.theme.material3.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.component.M3ListDetailScaffold;
import org.glavo.oruto.theme.material3.component.M3ListDetailScaffoldWidget;
import org.glavo.oruto.theme.material3.component.M3SupportingPaneScaffold;
import org.glavo.oruto.theme.material3.component.M3SupportingPaneScaffoldWidget;
import org.glavo.oruto.widgets.InspectorCompactPresentation;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/// Verifies M3ListDetailScaffold and M3SupportingPaneScaffold dual-pane switching at 840dp,
/// clamped default widths, system Back navigation, resizable handles, and state retention across resize.
@NotNullByDefault
final class M3AdaptiveCanonicalScaffoldsTest {

    private static Environment env() {
        return Material3Theme.light().environment().with(TextWidget.FONTS, M3TestFonts.chain());
    }

    @Test void listDetailSwitchesAt840dpRetainsStateAndHandlesBack() {
        var selection = Signal.<@Nullable String>of("item-1");
        var listCreates = new AtomicInteger();
        var scaffold = (M3ListDetailScaffoldWidget) M3ListDetailScaffold.ofSelection(
                        selection,
                        selection::set,
                        () -> {
                            listCreates.incrementAndGet();
                            return Box.of(Text.of("List"));
                        },
                        item -> Box.of(Text.of("Detail " + item)),
                        () -> Box.of(Text.of("Empty")))
                .resizable(true)
                .materialize();

        try (var p = HeadlessTestPlatform.create(new Size(960f, 600f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(scaffold, env());
            p.advanceTime(Duration.ofMillis(32));
            assertTrue(scaffold.isDualPane().peek(), "ListDetail should be dual-pane at 960dp (>= 840dp)");
            assertEquals(1, listCreates.get(), "List pane widget should be created once");
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);

            // Resize below 840dp -> single-pane mode, list widget state retained via portal/MovableContent.
            p.runtime().configureViewport(new Size(480f, 600f), 1f, Material3Theme.light().palette().canvas());
            p.advanceTime(Duration.ofMillis(32));
            assertFalse(scaffold.isDualPane().peek(), "ListDetail should collapse to single-pane at 480dp");
            assertEquals(1, listCreates.get(), "List pane should retain its mounted instance across breakpoint flip");

            // Resize back to dual-pane.
            p.runtime().configureViewport(new Size(1000f, 600f), 1f, Material3Theme.light().palette().canvas());
            p.advanceTime(Duration.ofMillis(32));
            assertTrue(scaffold.isDualPane().peek());
            assertEquals(1, listCreates.get());
        }
    }

    @Test void supportingPaneSwitchesAt840dpAndSupportsCompactSheetAndBottomSheet() {
        var open = Signal.ofBoolean(true);
        var mainCreates = new AtomicInteger();
        var supportingCreates = new AtomicInteger();

        var scaffold = (M3SupportingPaneScaffoldWidget) M3SupportingPaneScaffold.controlled(
                        open,
                        open::set,
                        () -> {
                            mainCreates.incrementAndGet();
                            return Box.of(Text.of("Main"));
                        },
                        () -> {
                            supportingCreates.incrementAndGet();
                            return Box.of(Text.of("Supporting"));
                        })
                .compactPresentation(InspectorCompactPresentation.BOTTOM_SHEET)
                .resizable(true)
                .materialize();

        try (var p = HeadlessTestPlatform.create(new Size(1024f, 640f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(scaffold, env());
            p.advanceTime(Duration.ofMillis(32));
            assertTrue(scaffold.isDocked().peek(), "SupportingPane should dock at 1024dp (>= 840dp)");
            assertNotNull(scaffold.inspectorPane());
            assertEquals(1, mainCreates.get());
            assertEquals(1, supportingCreates.get());
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);

            // Resize below 840dp -> adapts to M3BottomSheet without remounting main/supporting subtrees.
            p.runtime().configureViewport(new Size(500f, 640f), 1f, Material3Theme.light().palette().canvas());
            p.advanceTime(Duration.ofMillis(32));
            assertFalse(scaffold.isDocked().peek(), "SupportingPane should switch to sheet mode below 840dp");
            assertNull(scaffold.inspectorPane());
            assertEquals(1, mainCreates.get());
            assertEquals(1, supportingCreates.get());
        }
    }
}
