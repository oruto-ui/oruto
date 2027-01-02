package org.glavo.oruto.spi.host;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Application-level activation, lifecycle, deep-link, file-association, and relaunch event.
@NotNullByDefault
public sealed interface AppActivationEvent
        permits AppActivationEvent.Foreground, AppActivationEvent.Background,
                AppActivationEvent.OpenURI, AppActivationEvent.OpenFiles,
                AppActivationEvent.Relaunch {

    /// Emitted when the operating system or host brings the application into the foreground.
    @NotNullByDefault
    record Foreground() implements AppActivationEvent {}

    /// Emitted when the operating system or host moves the application to the background.
    @NotNullByDefault
    record Background() implements AppActivationEvent {}

    /// Emitted when the application is activated with a custom URI scheme, deep link, or universal link.
    @NotNullByDefault
    record OpenURI(URI uri) implements AppActivationEvent {
        /// Rejects a {@code null} URI.
        public OpenURI {
            Objects.requireNonNull(uri, "uri");
        }
    }

    /// Emitted when the operating system asks the application to open one or more file URIs.
    @NotNullByDefault
    record OpenFiles(@Unmodifiable List<URI> uris) implements AppActivationEvent {
        /// Copies {@code uris} into an immutable list and rejects {@code null} entries.
        public OpenFiles {
            uris = List.copyOf(Objects.requireNonNull(uris, "uris"));
        }
    }

    /// Emitted when a secondary single-instance launch hands off command-line arguments and working directory.
    @NotNullByDefault
    record Relaunch(@Unmodifiable List<String> args, @Nullable Path workingDirectory) implements AppActivationEvent {
        /// Copies {@code args} into an immutable list and rejects {@code null} entries.
        public Relaunch {
            args = List.copyOf(Objects.requireNonNull(args, "args"));
        }
    }
}
