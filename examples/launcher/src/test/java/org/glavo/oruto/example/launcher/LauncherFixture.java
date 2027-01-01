package org.glavo.oruto.example.launcher;

import java.io.IOException;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.example.common.ExampleAppHost;
import org.glavo.oruto.example.common.ExampleLaunchOptions;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.jetbrains.annotations.NotNullByDefault;

/// Runs assertions inside a real headless example host.
@NotNullByDefault
final class LauncherFixture {
    /// Test utility only.
    private LauncherFixture() {}

    /// Mounts before the scenario and closes all resources after the final commit.
    static void run(Consumer<LauncherShell> scenario) throws IOException {
        var options = ExampleLaunchOptions.parse(new String[]{"--platform=headless", "--backend=cpu", "--smoke", "--locale=en"});
        ExampleAppHost.run(options, new WindowDescriptor("Launcher", new Size(1280, 800), true, true), context -> {
            var shell = new LauncherShell(new LauncherStore(context));
            return new ExampleAppHost.MountedApp(shell.buildRoot(), shell.ui.store.log::close, () -> scenario.accept(shell));
        });
    }
}
