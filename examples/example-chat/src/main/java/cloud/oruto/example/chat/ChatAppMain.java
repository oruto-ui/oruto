package cloud.oruto.example.chat;

import cloud.oruto.base.geometry.Size;
import cloud.oruto.example.common.ExampleAppHost;
import cloud.oruto.example.common.ExampleLaunchOptions;
import cloud.oruto.spi.host.WindowDescriptor;
import java.io.IOException;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Entry point for the standalone Oruto Chat desktop messenger example.
@NotNullByDefault
@SuppressWarnings("exports")
public final class ChatAppMain {
    /// Entry point only.
    private ChatAppMain() {}

    /// Launches Oruto Chat with standard `--platform`, `--backend`, `--theme`, `--preview`, and `--smoke` flags.
    public static void main(String @Unmodifiable [] args) throws IOException {
        var options = ExampleLaunchOptions.parse(args);
        ExampleAppHost.run(options,
                new WindowDescriptor("Oruto Chat", new Size(1260, 800), true, true),
                ctx -> {
                    var assets = ChatAssets.create(ctx.images());
                    var store = new ChatStore(assets);
                    var shell = new ChatShell(ctx, store, assets);
                    return new ExampleAppHost.MountedApp(shell.buildRoot(), shell::close, shell::runSmokeChecks);
                });
        if (options.smoke()) System.out.println("Oruto Chat smoke OK");
    }
}
