package org.glavo.oruto.core.font;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Reads fontconfig alias preferences without evaluating includes, entities or match rules.
@SuppressWarnings("exports")
@NotNullByDefault
public final class FontconfigParser {
    /// No instances.
    private FontconfigParser() {}

    /// Parses one XML fragment containing alias, family and prefer elements.
    public static @Unmodifiable Map<String, @Unmodifiable List<String>> parse(String xml) {
        var chains = new LinkedHashMap<String, LinkedHashSet<String>>();
        collect(xml, chains);
        return freeze(chains);
    }

    /// Reads optional files and directories in order. Directory entries are sorted by file name.
    public static @Unmodifiable Map<String, @Unmodifiable List<String>> parse(Path... paths) {
        var chains = new LinkedHashMap<String, LinkedHashSet<String>>();
        for (var path : paths) {
            if (!Files.isDirectory(path)) {
                read(path, chains);
                continue;
            }
            try (var files = Files.list(path)) {
                files.filter(p -> p.getFileName().toString().endsWith(".conf")).sorted()
                        .forEach(file -> read(file, chains));
            } catch (IOException | UncheckedIOException ignored) {
                // A missing or unreadable installation fragment is optional.
            }
        }
        return freeze(chains);
    }

    /// Copies both the index and its ordered values.
    private static @Unmodifiable Map<String, @Unmodifiable List<String>> freeze(
            Map<String, LinkedHashSet<String>> chains) {
        var result = new LinkedHashMap<String, List<String>>();
        chains.forEach((k, v) -> result.put(k, List.copyOf(v)));
        return Collections.unmodifiableMap(result);
    }

    /// Skips unavailable and malformed UTF-8 fragments.
    private static void read(Path path, Map<String, LinkedHashSet<String>> chains) {
        try {
            if (Files.isRegularFile(path)) collect(Files.readString(path), chains);
        } catch (IOException ignored) {
            // Keep the successfully parsed fragments.
        }
    }

    /// Only direct alias children name the source, and only prefer children name destinations.
    private static void collect(String xml, Map<String, LinkedHashSet<String>> chains) {
        int depth = 0, alias = -1, prefer = -1, start = -1;
        @Nullable String source = null;
        var names = new LinkedHashSet<String>();
        for (int at = 0; at < xml.length();) {
            int open = xml.indexOf('<', at);
            if (open < 0) break;
            if (xml.startsWith("<!--", open)) {
                int end = xml.indexOf("-->", open + 4);
                if (end < 0) break;
                at = end + 3;
                continue;
            }
            int close = xml.indexOf('>', open + 1);
            if (close < 0) break;
            at = close + 1;
            String tag = xml.substring(open + 1, close).strip();
            if (tag.isEmpty() || tag.startsWith("!") || tag.startsWith("?") || tag.endsWith("/")) continue;
            if (!tag.startsWith("/")) {
                int end = 0;
                while (end < tag.length() && !Character.isWhitespace(tag.charAt(end))) end++;
                String name = tag.substring(0, end);
                depth++;
                if (name.equals("alias")) {
                    alias = depth;
                    source = null;
                    names.clear();
                    prefer = -1;
                } else if (alias > 0 && name.equals("prefer") && depth == alias + 1) {
                    prefer = depth;
                } else if (alias > 0 && name.equals("family")) start = at;
                continue;
            }
            if (tag.equals("/family") && start >= 0) {
                var family = xml.substring(start, open).strip().replace("&quot;", "\"")
                        .replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
                if (!family.isEmpty()) {
                    if (depth == alias + 1) source = family;
                    else if (prefer > 0 && depth == prefer + 1) names.add(family);
                }
                start = -1;
            } else if (tag.equals("/prefer")) prefer = -1;
            else if (tag.equals("/alias") && depth == alias) {
                if (source != null && !names.isEmpty()) {
                    chains.computeIfAbsent(source, ignored -> new LinkedHashSet<>()).addAll(names);
                }
                alias = -1;
            }
            depth = Math.max(0, depth - 1);
        }
    }
}
