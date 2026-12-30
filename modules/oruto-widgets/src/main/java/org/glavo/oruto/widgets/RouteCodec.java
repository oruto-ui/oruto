package org.glavo.oruto.widgets;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Encodes and decodes {@link NavigationPath} entries into same-origin relative URL locations.
@NotNullByDefault
public interface RouteCodec<R> {
    /// Encodes the ordered route entries (bottom to top) as a relative path starting with {@code "/"}.
    String encode(@Unmodifiable List<R> entries);

    /// Decodes a relative URL location back into ordered route entries (bottom to top).
    @Unmodifiable List<R> decode(String location);

    /// Builds a codec joining URL-encoded route segments with {@code "/"}.
    /// Unknown segments returning {@code null} from {@code segmentDecoder} are skipped cleanly.
    static <R> RouteCodec<R> pathSegments(Function<R, String> segmentEncoder,
                                          Function<String, @Nullable R> segmentDecoder) {
        Objects.requireNonNull(segmentEncoder, "segmentEncoder");
        Objects.requireNonNull(segmentDecoder, "segmentDecoder");
        return new RouteCodec<>() {
            @Override
            public String encode(@Unmodifiable List<R> entries) {
                if (entries.isEmpty()) return "/";
                var sb = new StringBuilder();
                for (var entry : entries) {
                    String seg = Objects.requireNonNull(segmentEncoder.apply(entry), "segment");
                    sb.append('/').append(URLEncoder.encode(seg, StandardCharsets.UTF_8).replace("+", "%20"));
                }
                return sb.toString();
            }

            @Override
            public @Unmodifiable List<R> decode(String location) {
                String path = location;
                int q = path.indexOf('?');
                if (q >= 0) path = path.substring(0, q);
                int h = path.indexOf('#');
                if (h >= 0) path = path.substring(0, h);
                if (path.isEmpty() || path.equals("/")) return List.of();
                var result = new ArrayList<R>();
                for (String raw : path.split("/")) {
                    if (raw.isEmpty()) continue;
                    String decoded = URLDecoder.decode(raw, StandardCharsets.UTF_8);
                    @Nullable R route = segmentDecoder.apply(decoded);
                    if (route != null) result.add(route);
                }
                return List.copyOf(result);
            }
        };
    }
}
