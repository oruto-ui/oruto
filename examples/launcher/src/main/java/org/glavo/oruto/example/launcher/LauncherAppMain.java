package org.glavo.oruto.example.launcher;

import java.io.IOException;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.example.common.ExampleAppContext;
import org.glavo.oruto.example.common.ExampleAppHost;
import org.glavo.oruto.example.common.ExampleLaunchOptions;
import org.glavo.oruto.example.common.ExampleLocales;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Entry point for the portable launcher showcase.
@NotNullByDefault
public final class LauncherAppMain {
    /// Entry point only.
    private LauncherAppMain() {}

    /// Creates a fresh in-memory library for this window.
    public static ExampleAppHost.MountedApp create(ExampleAppContext context) {
        var shell = new LauncherShell(new LauncherStore(context));
        return new ExampleAppHost.MountedApp(shell.buildRoot(), shell.ui.store.log::close, shell::runSmokeChecks);
    }

    /// Supports the standard example platform, renderer, appearance, language and smoke flags.
    public static void main(String @Unmodifiable [] args) throws IOException {
        var options = ExampleLaunchOptions.parse(args);
        var m = LauncherMessages.forLocale(ExampleLocales.resolveTag(options.locale()));
        ExampleAppHost.run(options, new WindowDescriptor(m.appTitle(), new Size(1280, 800), true, true),
                LauncherAppMain::create);
        if (options.smoke()) System.out.println("Oruto Launcher smoke OK");
    }
}
