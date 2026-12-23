package cloud.oruto.platform.linux.internal;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Local file paths carried by text/uri-list offers.
@NotNullByDefault
public final class LinuxUriList {
    /// Static conversions only.
    private LinuxUriList() {}

    /// Emits ASCII URIs separated by CRLF.
    public static String format(List<Path> files) {
        var result = new StringBuilder();
        for (var path : files) result.append(path.toUri().toASCIIString()).append("\r\n");
        return result.toString();
    }

    /// Ignores comments, nonlocal URIs and malformed entries independently.
    public static @Unmodifiable List<Path> parse(String text) {
        var result = new ArrayList<Path>();
        text.lines().map(String::strip).forEach(line -> {
            if (line.isEmpty() || line.startsWith("#")) return;
            try {
                var uri = URI.create(line);
                if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getAuthority() == null) {
                    result.add(Path.of(uri));
                }
            } catch (IllegalArgumentException ignored) {
                // Continue with the next offered file.
            }
        });
        return List.copyOf(result);
    }
}
