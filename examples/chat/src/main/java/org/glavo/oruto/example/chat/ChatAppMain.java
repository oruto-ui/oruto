package org.glavo.oruto.example.chat;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.example.common.ExampleAppContext;
import org.glavo.oruto.example.common.ExampleAppHost;
import org.glavo.oruto.example.common.ExampleLaunchOptions;
import org.glavo.oruto.example.common.ExampleLocales;
import org.glavo.oruto.spi.host.WindowDescriptor;
import java.io.IOException;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Entry point for the standalone Oruto Chat desktop messenger example.
@NotNullByDefault
@SuppressWarnings("exports")
public final class ChatAppMain {
    /// Entry point only.
    private ChatAppMain() {}

    /// Builds the chat window with the supplied host services and lifetime.
    public static ExampleAppHost.MountedApp create(ExampleAppContext ctx) {
        var assets = ChatAssets.create(ctx.images());
        var store = new ChatStore(assets, ChatMessages.forLocale(ctx.locale().peek()));
        var shell = new ChatShell(ctx, store, assets);
        return new ExampleAppHost.MountedApp(shell.buildRoot(), shell::close, shell::runSmokeChecks);
    }

    /// Launches Oruto Chat with `--platform`, `--backend`, `--theme`, `--locale`, `--preview`, and `--smoke` flags.
    public static void main(String @Unmodifiable [] args) throws IOException {
        var options = ExampleLaunchOptions.parse(args);
        var initialMessages = ChatMessages.forLocale(ExampleLocales.resolveTag(options.locale()));
        ExampleAppHost.run(options,
                new WindowDescriptor(initialMessages.appTitle(), new Size(1260, 800), true, true),
                ChatAppMain::create);
        if (options.smoke()) System.out.println("Oruto Chat smoke OK");
    }
}
