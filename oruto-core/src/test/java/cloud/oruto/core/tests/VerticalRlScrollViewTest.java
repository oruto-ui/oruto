package cloud.oruto.core.tests;

import org.jetbrains.annotations.*;
import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.input.*;
import cloud.oruto.core.widgets.*;
import cloud.oruto.text.WritingMode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Checks horizontal scrolling from the first right-hand column.
@NotNullByDefault
final class VerticalRlScrollViewTest {
    @Test void preservesReadingPosition() {
        try (var ui = new UiRuntime()) {
            var child = Box.create().size(300, 80);
            var scroll = ScrollView.of(child).fitHeight(true);
            ui.configureViewport(new Size(100, 80), 1, Color.TRANSPARENT);
            ui.mount(scroll, Environment.empty().with(Environment.WRITING_MODE, WritingMode.VERTICAL_RL));
            ui.commitFrame(0);
            assertEquals(200, scroll.scrollX());
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE,
                    PointerAction.SCROLL, 20, 20, 0, 0, 30, false, 0, 0, 0, 1,
                    ui.surfaceGeneration(), ui.commitVersion()));
            ui.commitFrame(1);
            assertEquals(170, scroll.scrollX());
            child.size(400, 80);
            ui.commitFrame(2);
            assertEquals(270, scroll.scrollX());
            scroll.scrollToStart();
            assertEquals(300, scroll.scrollX());
        }
    }
}
