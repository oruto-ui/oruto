package cloud.oruto.webview.system.internal;

import org.jetbrains.annotations.*;
import java.lang.foreign.*;
import java.nio.file.*;
import java.util.List;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static cloud.oruto.webview.system.internal.WebViewSystemMetadata.*;

/// Resolves installed Evergreen binaries without modifying the DLL search path.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class WebView2Locator {
    /// Edge Update registration for the shared browser runtime.
    private static final String KEY = "Microsoft\\EdgeUpdate\\Clients\\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}";
    /// No instances.
    private WebView2Locator() {}

    /// Supports both versioned and direct application roots.
    public static @Nullable Path resolve(Path root, String version, String arch) {
        if (!List.of("x64", "arm64").contains(arch) || !version.matches("[0-9]+(\\.[0-9]+)*")) return null;
        for (var dir : List.of(root.resolve(version), root)) {
            var dll = dir.resolve("EBWebView").resolve(arch).resolve("EmbeddedBrowserWebView.dll");
            if (Files.isRegularFile(dll)) return dll.toAbsolutePath();
        }
        return null;
    }

    /// Reads one REG_SZ value from the installed runtime registration.
    private static String read(MemorySegment fn, long hive, String key, String name) {
        try (var arena = Arena.ofConfined()) {
            var out = arena.allocate(65536, 2);
            int result = (int) call("ipppippp", fn, MemorySegment.ofAddress(hive),
                    arena.allocateFrom(key, UTF_16LE), arena.allocateFrom(name, UTF_16LE), 2, NULL,
                    out, arena.allocateFrom(JAVA_INT, 65536));
            return result == 0 ? out.getString(0, UTF_16LE) : "";
        }
    }

    /// Only probes local files and the system registry.
    public static @Nullable Path locateRuntime() {
        if (!System.getProperty("os.name").startsWith("Windows") || ADDRESS.byteSize() != 8) return null;
        String arch = System.getProperty("os.arch").equals("aarch64") ? "arm64" : "x64";
        try (var a = Arena.ofConfined()) {
            String systemRoot = System.getenv("SystemRoot");
            if (systemRoot == null || systemRoot.isBlank()) systemRoot = "C:\\Windows";
            var fn = symbol(SymbolLookup.libraryLookup(Path.of(systemRoot, "System32", "advapi32.dll"), a),
                    "RegGetValueW");
            for (int hive : new int[]{0x80000002, 0x80000001}) {
                String key = (hive == 0x80000002 ? "SOFTWARE\\WOW6432Node\\" : "Software\\") + KEY;
                String location = read(fn, hive, key, "location");
                if (!location.isBlank()) {
                    @Nullable var dll = resolve(Path.of(location), read(fn, hive, key, "pv"), arch);
                    if (dll != null) return dll;
                }
            }
        } catch (IllegalArgumentException | UnsatisfiedLinkError ignored) { }
        for (var dir : System.getProperty("java.library.path", "").split(";")) {
            if (dir.isBlank()) continue;
            var loader = Path.of(dir, "WebView2Loader.dll");
            if (loader.isAbsolute() && Files.isRegularFile(loader)) return loader;
        }
        return ProcessHandle.current().info().command().map(Path::of)
                .map(path -> path.resolveSibling("WebView2Loader.dll"))
                .filter(Files::isRegularFile).orElse(null);
    }
}
