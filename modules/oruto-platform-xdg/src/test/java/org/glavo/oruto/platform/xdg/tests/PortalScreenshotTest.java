package org.glavo.oruto.platform.xdg.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.xdg.internal.XDGDisplays;
import org.glavo.oruto.platform.xdg.internal.portal.PortalScreenshot;
import org.glavo.oruto.spi.host.DisplayInfo;
import java.lang.foreign.ValueLayout;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.glavo.oruto.platform.xdg.internal.dbus.DBusValue.*;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises a real Unix socket without accessing the host desktop.
@NotNullByDefault
class PortalScreenshotTest {
    /// 16x16 PNG with the column and row in its red and green channels.
    private static final String PNG = "iVBORw0KGgoAAAANSUhEUgAAABAAAAAQCAYAAAAf8/9hAAAB5ElEQVR4nBXMhxEDIQDAsKd3GNjDOxcNoO/7MHwYP0wf5g/Lh/XD9mH/cHw4P1wf7g/Ph/fD9+H3BQwBY8AUMAcsAWvAFrAHHAFnwBVwBzwBb8AX/kHEEDFGTBFzxBKxRmwRe8QRcUZcEXfEE/FGfPEfJAwJY8KUMCcsCWvClrAnHAlnwpVwJzwJb8KX/kHGkDFmTBlzxpKxZmwZe8aRcWZcGXfGk/FmfPkfFAwFY8FUMBcsBWvBVrAXHAVnwVVwFzwFb8FX/kHFUDFWTBVzxVKxVmwVe8VRcVZcFXfFU/FWfPUfNAwNY8PUMDcsDWvD1rA3HA1nw9VwNzwNb8PX/kHH0DF2TB1zx9Kxdmwde8fRcXZcHXfH0/F2fP0fDAwD48A0MA8sA+vANrAPHAPnwDVwDzwD78A3/sHEMDFOTBPzxDKxTmwT+8QxcU5cE/fEM/FOfPMfLAwL48K0MC8sC+vCtrAvHAvnwrVwLzwL78K3/sHGsDFuTBvzxrKxbmwb+8axcW5cG/fGs/FufPsfHAwH48F0MB8sB+vBdrAfHAfnwXVwHzwH78F3/sHFcDFeTBfzxXKxXmwX+8VxcV5cF/fFc/FefPcfPAwP48P0MD8sD+vD9rA/HA/nw/VwPzwP78P38AcTKYkQFU/0NQAAAABJRU5ErkJggg==";

    /// The signal can precede the method return.
    @Test void cropAndCancel(@TempDir Path directory) throws Exception {
        var path = Files.write(directory.resolve("capture image.png"),Base64.getDecoder().decode(PNG));
        var topology = new XDGDisplays();
        var left = new Rect(-8,0,8,16);
        var right = new Rect(0,0,8,16);
        topology.update(List.of(
                new DisplayInfo(1, "Left", false, left, left, new IntRect(-8, 0, 8, 16), 1,
                        org.glavo.oruto.spi.host.DisplayCapabilities.DEFAULT),
                new DisplayInfo(2, "Right", true, right, right, new IntRect(0, 0, 8, 16), 1,
                        org.glavo.oruto.spi.host.DisplayCapabilities.DEFAULT)));
        assertEquals(new Rect(-8,0,16,16),topology.virtualDesktopLogicalBounds());
        assertTrue(topology.displays().getLast().primary());
        try (var bus = new MockBus(); var connection = bus.connect()) {
            var screenshot = new PortalScreenshot(connection,topology);
            for (int i=0; i<3; i++) {
                var request = i == 0 ? screenshot.captureDisplay(2) : screenshot.captureRegion(new Rect(-5,4,5,6));
                var call = bus.take();
                assertEquals("org.freedesktop.portal.Screenshot",call.iface());
                assertEquals("Screenshot",call.member());
                var token = call.body().getLast().items().getFirst().items().getLast().unwrap().text();
                var handle = "/org/freedesktop/portal/desktop/request/1_42/"+token;
                bus.signal(handle,"org.freedesktop.portal.Request","Response",u(i==2 ? 1 : 0),
                        array("{sv}",List.of(entry(s("uri"),v(s(path.toUri().toString()))))));
                bus.reply(call,o(handle));
                try (@Nullable var frame = request.get(5,TimeUnit.SECONDS)) {
                    if (i==2) { assertNull(frame); continue; }
                    assertNotNull(frame);
                    assertEquals(i==0 ? 8 : 5,frame.width());
                    assertEquals(i==0 ? 16 : 6,frame.height());
                    assertEquals(i==0 ? 8 : 3,frame.pixels().get(ValueLayout.JAVA_BYTE,0));
                    assertEquals(i==0 ? 0 : 4,frame.pixels().get(ValueLayout.JAVA_BYTE,1));
                    assertEquals(123,frame.pixels().get(ValueLayout.JAVA_BYTE,2));
                }
            }
        }
    }
}
