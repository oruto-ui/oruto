package cloud.oruto.core.tests;

import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.control.Button;
import cloud.oruto.core.host.RenderThreadingMode;
import cloud.oruto.core.host.WindowHostSession;
import cloud.oruto.core.input.PhysicalKey;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import cloud.oruto.spi.surface.HostKeyAction;
import cloud.oruto.spi.surface.HostKeyEvent;
import java.util.ArrayList;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

/// Routes physical function keys through the host before any widget takes focus.
@NotNullByDefault
final class PhysicalKeyFunctionKeysTest {
    /// All twelve positions reach the shortcut filter without printable text.
    @Test void functionRow() {
        var host = new WindowHostSessionTest.Host();
        var runtime = new UiRuntime();
        var keys = new ArrayList<PhysicalKey>();
        try (var session = new WindowHostSession(host, host, runtime, (surface, scene, damage) -> true,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(Button.of("Root"));
            runtime.inputDispatcher().setKeyFilter(key -> keys.add(key.physicalKey()));
            for (int i = 1; i <= 12; i++) {
                session.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 111 + i, 0, null, 0, i));
                assertEquals(PhysicalKey.valueOf("F" + i), keys.get(i - 1));
            }
        }
    }
}
