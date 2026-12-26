package org.glavo.oruto.example.chat.tests;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.example.chat.ChatAppMain;
import org.glavo.oruto.example.common.ExampleAppHost;
import org.glavo.oruto.example.common.ExampleLaunchOptions;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.test.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/// Drives the mounted messenger with its real store, editor and image registry.
@NotNullByDefault
final class ChatMonkeyTest {
    /// Disables asynchronous simulated replies through the headless smoke launch mode.
    @Test void chat() throws IOException {
        var options = ExampleLaunchOptions.parse(new String[]{"--platform=headless", "--backend=cpu", "--locale=en", "--smoke"});
        var descriptor = new WindowDescriptor("Chat", new Size(1260, 800), true, true);
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            ExampleAppHost.runWithHost(host, options, descriptor, ctx -> {
                var app = ChatAppMain.create(ctx);
                return new ExampleAppHost.MountedApp(app.root(), app.onClose(), () -> {
                    var runtime = ctx.session().runtime();
                    try (var platform = HeadlessTestPlatform.attach(runtime, ctx.fonts().resources(ctx.images()))) {
                        var config = MonkeyConfig.of(4650, 200).withInvariant(p -> {
                            clock.set(p.nowNanos());
                            host.drainPending();
                            assertNull(runtime.lastFailure());
                        });
                        var report = UiMonkey.run(platform, config);
                        assertEquals(8, report.framesRendered());
                        assertTrue(report.clicks() > 0 && report.drags() > 0);
                    }
                });
            });
        }
    }
}
