package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.focus.FocusBoundaryPolicy;
import org.glavo.oruto.core.focus.FocusDirection;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 126B WRAP side-distance scoring stays in the same column across grid rows.
@NotNullByDefault
final class FocusWrapAlignmentTest {
    @Test
    void wrapDownStaysInSameColumn() {
        try (var host = new VirtualOutputHost();
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("Wrap", new Size(320, 200), false, false)),
                     new UIRuntime(), new CPUSurfacePresenter()::present,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var r0c0 = Button.of("0,0");
            var r0c1 = Button.of("0,1");
            var r1c0 = Button.of("1,0");
            var r1c1 = Button.of("1,1");
            var r2c0 = Button.of("2,0");
            var r2c1 = Button.of("2,1");
            var grid = FlexWidget.create(FlexDirection.BLOCK).gap(8).children(
                    FlexWidget.create(FlexDirection.INLINE).gap(8).children(r0c0, r0c1),
                    FlexWidget.create(FlexDirection.INLINE).gap(8).children(r1c0, r1c1),
                    FlexWidget.create(FlexDirection.INLINE).gap(8).children(r2c0, r2c1)
            ).focusScope(FocusScopeConfig.DEFAULT.withBoundaryPolicy(FocusBoundaryPolicy.WRAP));
            session.mount(grid);
            session.commit();

            var fm = session.runtime().focusManager();
            assertTrue(fm.requestFocus(new FocusTarget(r2c1), FocusOrigin.GAMEPAD));
            assertTrue(fm.moveFocusDirection(FocusDirection.DOWN, FocusOrigin.GAMEPAD));
            assertSame(r0c1, fm.currentFocus().widget(), "Wrapping down from (2,1) must land in (0,1)");
        }
    }
}
