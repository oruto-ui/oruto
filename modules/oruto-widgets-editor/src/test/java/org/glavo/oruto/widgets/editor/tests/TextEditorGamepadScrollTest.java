package org.glavo.oruto.widgets.editor.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualControllerCapability;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.GamepadAxis;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.widgets.editor.PieceTableDocument;
import org.glavo.oruto.widgets.editor.TextEditorWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 126B right-stick scrolling on {@link TextEditorWidget}.
@NotNullByDefault
final class TextEditorGamepadScrollTest {
    @Test
    void rightStickScrollsLongTextEditor() {
        long[] time = {1_000_000L};
        var sb = new StringBuilder();
        for (int i = 0; i < 80; i++) sb.append("Line ").append(i).append('\n');
        var editor = new TextEditorWidget(new PieceTableDocument(sb.toString()));
        try (var host = new VirtualOutputHost(() -> time[0], 1);
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("Editor", new Size(320, 160), false, false)),
                     new UIRuntime(), new CPUSurfacePresenter()::present,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var pads = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            session.mount(editor);
            session.commit();
            session.runtime().focusManager().requestFocus(new FocusTarget(editor), FocusOrigin.GAMEPAD);
            pads.connect(new ControllerInfo(1L, "Xbox", 0x045e, 0x028e, "xbox",
                    ControllerKind.GAMEPAD, ControllerGlyphStyle.XBOX, false, false, false, -1, false, "test"));

            pads.setAxis(1L, GamepadAxis.RIGHT_Y, 1.0f);
            for (int i = 0; i < 5; i++) {
                time[0] += 30_000_000L;
                session.commit();
                host.drainPending();
            }
            pads.setAxis(1L, GamepadAxis.RIGHT_Y, 0.0f);
            assertTrue(editor.scrollY() > 0.5, "Right stick must scroll TextEditorWidget");
        }
    }
}
