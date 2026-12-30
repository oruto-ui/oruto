package org.glavo.oruto.media.mpv.internal;

import org.glavo.oruto.media.mpv.MPVProbeResult;
import org.glavo.oruto.media.mpv.MPVProbeStatus;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.*;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

import static org.glavo.oruto.media.mpv.MPVProbeStatus.*;

/// Validated client bindings. Successful entries retain their library for the lifetime of the process.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class MPVLibrary {
    /// Only successful probes are memoized.
    private static final ConcurrentHashMap<Path, MPVLibrary> CACHE = new ConcurrentHashMap<>();
    /// Resolved ABI.
    final MPVBindings api;
    /// Settings diagnostics.
    private final MPVProbeResult result;

    /// A failed load with an actionable category.
    @NotNullByDefault
    static final class Failure extends IllegalStateException {
        /// Stable serialization identifier.
        private static final long serialVersionUID = 1L;
        /// Public diagnostic category.
        final MPVProbeStatus status;

        /// Describes a failed probe.
        Failure(MPVProbeStatus status, @Nullable String message) {
            super(message);
            this.status = status;
        }
    }

    /// Binds a concrete file or a system loader name and verifies an isolated temporary client.
    private MPVLibrary(Path path) {
        var lifetime = Arena.ofShared();
        try {
            var lookup = !path.isAbsolute() ? SymbolLookup.libraryLookup(path.toString(), lifetime)
                    : System.getProperty("os.name").startsWith("Windows") ? WindowsLibrary.load(path, lifetime)
                    : SymbolLookup.libraryLookup(path, lifetime);
            api = new MPVBindings(lookup);
            long version = api.version();
            if (version < 0x10064L || version >>> 16 > 2) {
                throw new Failure(INCOMPATIBLE_ABI, "Unsupported libmpv client API " + (version >>> 16)
                        + "." + (version & 0xffff));
            }
            var client = new MPVClient(api);
            try {
                client.option("config", "no");
                client.option("terminal", "no");
                client.option("load-scripts", "no");
                client.initialize();
                result = new MPVProbeResult(OK, path, version, client.string("mpv-version"),
                        client.string("ffmpeg-version"), null);
            } finally {
                client.close();
            }
        } catch (RuntimeException | Error failure) {
            lifetime.close();
            throw failure;
        }
    }

    /// Loads the selected path without caching any failed attempt.
    public static MPVProbeResult probe(@Nullable Path explicit, @Nullable Path configured) {
        var resolution = MPVLibraryResolver.resolveCandidates(explicit, configured, System.getProperty("oruto.mpv.path"),
                System.getenv("ORUTO_MPV_PATH"), System.getProperty("os.name"));
        @Nullable MPVProbeResult failure = null;
        for (var path : resolution.candidates()) {
            try {
                return CACHE.computeIfAbsent(path, MPVLibrary::new).result;
            } catch (RuntimeException | LinkageError error) {
                var status = classify(path, error);
                if (failure == null || failure.status() == NOT_FOUND && status != NOT_FOUND) {
                    failure = new MPVProbeResult(status, path, 0, null, null, error.getMessage());
                }
            }
        }
        return failure != null ? failure : new MPVProbeResult(resolution.status(), null, 0, null, null, resolution.message());
    }

    /// Resolves a previously validated client for a new engine.
    public static MPVLibrary require(@Nullable Path explicit, @Nullable Path configured) {
        var probe = probe(explicit, configured);
        if (!probe.isOk()) throw new Failure(probe.status(), probe.message());
        return CACHE.get(probe.resolvedPath());
    }

    /// Distinguishes incompatible binaries from unresolved dependent libraries.
    private static MPVProbeStatus classify(Path path, Throwable error) {
        if (error instanceof Failure failure) return failure.status;
        if (error instanceof UnsupportedOperationException) return INCOMPATIBLE_ABI;
        var message = error.toString().toLowerCase(Locale.ROOT);
        if (message.contains("architecture") || message.contains("mach-o") || message.contains("elfclass")) {
            return WRONG_ARCHITECTURE;
        }
        if (!path.isAbsolute() && error instanceof IllegalArgumentException) return NOT_FOUND;
        if (message.contains("cannot open shared object") || message.contains("library not loaded")) {
            return MISSING_DEPENDENCIES;
        }
        return LOAD_FAILED;
    }
}
