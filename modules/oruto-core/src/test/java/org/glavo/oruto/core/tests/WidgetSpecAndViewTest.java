package org.glavo.oruto.core.tests;

import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.ComponentSpec;
import org.glavo.oruto.core.component.View;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Tests WidgetSource, WidgetSpec, View records, ComponentSpec, and Widget.checkBeforeMount.
@NotNullByDefault
final class WidgetSpecAndViewTest {
    /// Sample immutable record View component.
    @NotNullByDefault
    private record GreetingView(String name, AtomicInteger builds) implements View {
        @Override
        public WidgetSource build(BuildContext cx) {
            builds.incrementAndGet();
            return TextWidget.of("Hello, " + name);
        }
    }

    /// Minimal widget exposing checkBeforeMount() for verification.
    @NotNullByDefault
    private static final class GuardedWidget extends Widget {
        void configurePreMount() {
            checkBeforeMount();
        }
    }

    @Test
    void recordViewCanMountInMultiplePlacesAndBuildsOncePerMount() {
        var builds = new AtomicInteger();
        var view = new GreetingView("Oruto", builds);
        assertInstanceOf(WidgetSpec.class, view);
        assertInstanceOf(WidgetSource.class, view);

        var runtime = new UIRuntime();
        var root = ColumnWidget.create().children(view, view);
        assertEquals(0, builds.get(), "View builds lazily on mount");

        runtime.mount(root);
        runtime.commitFrame(0);
        assertEquals(2, root.children().size());
        assertNotSame(root.children().get(0), root.children().get(1));
        assertEquals(2, builds.get(), "View builds once per mount, never again on commit");

        runtime.commitFrame(16_000_000L);
        assertEquals(2, builds.get());
        runtime.close();
    }

    @Test
    void componentSpecMaterializesFreshSubtreePerMount() {
        var builds = new AtomicInteger();
        var spec = ComponentSpec.build(cx -> {
            builds.incrementAndGet();
            return BoxWidget.create().child(TextWidget.of("Spec"));
        });

        var runtime = new UIRuntime();
        var root = ColumnWidget.create().children(spec, spec);
        runtime.mount(root);
        runtime.commitFrame(0);
        assertEquals(2, builds.get());
        assertNotSame(root.children().get(0), root.children().get(1));
        runtime.close();
    }

    @Test
    void checkBeforeMountAllowsPreMountAndRejectsPostMount() {
        var w = new GuardedWidget();
        assertDoesNotThrow(w::configurePreMount);

        var runtime = new UIRuntime();
        runtime.mount(w);
        runtime.commitFrame(0);
        assertThrows(IllegalStateException.class, w::configurePreMount);
        runtime.close();
    }
}
