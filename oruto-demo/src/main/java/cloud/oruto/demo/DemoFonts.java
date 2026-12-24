package cloud.oruto.demo;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.resource.FontResourceId;
import cloud.oruto.base.resource.VariationCoordinates;
import cloud.oruto.render.cpu.GlyphOutlineResolver;
import cloud.oruto.render.gpu.GpuGlyphOutlineResolver;
import cloud.oruto.scene.PathSink;
import cloud.oruto.core.host.DirectorySystemFontProvider;
import cloud.oruto.core.scene.ColorGlyphArtwork;
import cloud.oruto.core.scene.OutlineAdapter;
import cloud.oruto.font.*;
import cloud.oruto.render.cpu.ImageResourceResolver;
import cloud.oruto.render.cpu.RenderResources;
import cloud.oruto.scene.DisplayList;
import cloud.oruto.spi.resource.*;
import cloud.oruto.text.FontEntry;
import cloud.oruto.text.FontFallbackChain;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Window-local text resources backed by installed fonts or a tiny placeholder face.
@NotNullByDefault
@SuppressWarnings("exports")
public final class DemoFonts {
    /// Selected UI, CJK and emoji faces.
    private final FontFallbackChain chain;

    /// Ordered faces for the root environment.
    public FontFallbackChain chain() { return chain; }

    /// Reused vector emoji fragments.
    private final Map<Key, DisplayList> cache = new LinkedHashMap<>();

    /// Identifies a colored instance.
    @NotNullByDefault
    private record Key(FontResourceId id, int glyph, float size, Color color) { }

    /// Selects only a few faces after the short-lived directory scan.
    public DemoFonts(ResourceLifecycleTracker tracker) {
        var paths = new ArrayList<Path>();
        @Nullable String root = System.getenv("SystemRoot"), local = System.getenv("LOCALAPPDATA");
        if (root != null) paths.add(Path.of(root, "Fonts"));
        if (local != null) paths.add(Path.of(local, "Microsoft", "Windows", "Fonts"));
        if (System.getProperty("os.name").startsWith("Mac")) {
            paths.add(Path.of("/System/Library/Fonts"));
            paths.add(Path.of("/Library/Fonts"));
        } else if (!System.getProperty("os.name").startsWith("Windows")) {
            paths.add(Path.of("/usr/share/fonts"));
            paths.add(Path.of("/usr/local/share/fonts"));
        }
        // FontDirectoryScanner examines one directory at a time. Unix installations
        // often nest families by format and vendor (e.g. truetype/dejavu).
        if (!System.getProperty("os.name").startsWith("Windows")) {
            for (var path : List.copyOf(paths)) {
                try (var entries = Files.walk(path, 6)) {
                    entries.skip(1).filter(Files::isDirectory).forEach(paths::add);
                } catch (IOException | UncheckedIOException ignored) {
                    // Missing and restricted font directories are optional.
                }
            }
        }
        var provider = new DirectorySystemFontProvider(paths.toArray(Path[]::new));
        var entries = new ArrayList<FontEntry>();
        for (var group : List.of(
                List.of("Segoe UI Variable", "Segoe UI Variable Text", "Bahnschrift", "SF Pro", "Inter Variable",
                        "Noto Sans Variable", "Cantarell", "Inter", "Segoe UI", "Arial", "Helvetica", "Noto Sans", "DejaVu Sans", "Liberation Sans"),
                List.of("Segoe UI Emoji", "Noto Emoji", "Apple Symbols"),
                List.of("Microsoft YaHei", "SimSun", "Microsoft JhengHei", "PingFang SC", "Noto Sans CJK SC",
                        "WenQuanYi Zen Hei"))) {
            for (String family : group) {
                @Nullable var descriptor = provider.match(family, 400, false);
                if (descriptor == null) continue;
                try {
                    var face = FontFace.parse(MemorySegment.ofArray(Files.readAllBytes(descriptor.filePath())),
                            descriptor.faceIndex());
                    entries.add(new FontEntry(new FontResourceId(entries.size()+1), face));
                    break;
                } catch (IOException | FontException ignored) {
                    // The file may have changed since discovery.
                }
            }
        }
        if (entries.isEmpty()) entries.add(new FontEntry(new FontResourceId(1), fallback()));
        chain = new FontFallbackChain(entries);
        for (var entry : entries) tracker.registerBorrowed(ResourceKey.of(entry.id()), () -> {});
    }

    /// Configures both the software and GPU font paths.
    public RenderResources resources(ImageResourceResolver images) {
        return new RenderResources(images, new Outlines(), this::color);
    }

    /// Shares the most recent instance per rendering thread without retaining past animation frames.
    @NotNullByDefault
    private final class Outlines implements GlyphOutlineResolver, GpuGlyphOutlineResolver {
        /// Thread-confined outline extraction cache.
        @NotNullByDefault
        private static final class State {
            /// Private workspace for this rendering thread.
            final GlyphOutlineScratch scratch = new GlyphOutlineScratch();
            /// Last resolved resource and coordinate tuple.
            @Nullable FontFace source, instance;
        }

        /// Per-thread scratch to keep concurrent popup and window render workers isolated.
        private final ThreadLocal<State> states = ThreadLocal.withInitial(State::new);

        /// Default design.
        @Override public boolean emitOutline(FontResourceId id, int gid, float size, PathSink sink) {
            return emitOutline(id, gid, size, VariationCoordinates.DEFAULT, sink);
        }

        /// Shaped design, shared by the CPU and GPU paths.
        @Override public boolean emitOutline(FontResourceId id, int gid, float size,
                                             VariationCoordinates coords, PathSink sink) {
            var state = states.get();
            var base = face(id);
            if (state.source != base || state.instance == null || !state.instance.variations().equals(coords)) {
                state.source = base;
                state.instance = base.withVariations(coords);
            }
            return state.instance.emitOutline(gid, size, true, new OutlineAdapter(sink), state.scratch);
        }
    }

    /// Maps a local resource identity back to its face.
    private FontFace face(FontResourceId id) { return chain.entries().get((int) id.value()-1).face(); }

    /// Resolves COLR only for fonts declaring color outlines.
    private synchronized @Nullable DisplayList color(FontResourceId id, int gid, float size, Color foreground) {
        var face = face(id);
        if (!face.hasColorOutlines() || !face.hasColorGlyph(gid)) return null;
        if (cache.size() >= 256) cache.clear();
        return cache.computeIfAbsent(new Key(id, gid, size, foreground),
                key -> ColorGlyphArtwork.vector(face, gid, size, 0, foreground));
    }

    /// Small built-in block alphabet for systems with no accessible UI font.
    public static FontFace fallback() {
        String alphabet = "? ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789:-./";
        String[] rows = {
                "72102", "00000", "25755", "65656", "34443", "65556", "74647", "74644",
                "34553", "55755", "72227", "11152", "55655", "44447", "57755", "57775",
                "25552", "65644", "25573", "65655", "34216", "72222", "55557", "55552",
                "55775", "55255", "55222", "71247", "75557", "26227", "71247", "71217",
                "55711", "74617", "24757", "71122", "75757", "75712", "02020", "00700",
                "00002", "11244"
        };
        int n = rows.length;
        var cmap = ByteBuffer.allocate(274).putInt(1).putInt(0x10000).putInt(12).putInt(262);
        var cff = ByteBuffer.allocate(8192);
        cff.put(new byte[] {1,0,4,1,0,1,1,1,2,65,0,1,1,1,3,(byte)160,17,0,0,0,0});
        cff.putShort((short)n).put((byte)2);
        int offsets = cff.position(), start = offsets+2*(n+1);
        cff.position(start);
        for (int i = 0; i < n; i++) {
            char ch = alphabet.charAt(i);
            cmap.put(18+ch,(byte)i).put(18+Character.toLowerCase(ch),(byte)i);
            cff.putShort(offsets+2*i,(short)(cff.position()-start+1));
            int x = 0, y = 0;
            for (int row = 0; row < 5; row++) for (int col = 0; col < 3; col++) {
                if (((rows[i].charAt(row)-'0') & (4 >> col)) == 0) continue;
                int left = 50+col*150, bottom = (4-row)*150;
                cff.put((byte)28).putShort((short)(left-x)).put((byte)28).putShort((short)(bottom-y)).put((byte)21);
                cff.put(new byte[] {(byte)247,42,(byte)247,42,(byte)251,42,6});
                x = left;
                y = bottom+150;
            }
            cff.put((byte)14);
        }
        cff.putShort(offsets+2*n,(short)(cff.position()-start+1));
        var tables = new TreeMap<String,byte[]>();
        tables.put("CFF ", Arrays.copyOf(cff.array(),cff.position()));
        tables.put("cmap", cmap.array());
        tables.put("head", ByteBuffer.allocate(54).putShort(18,(short)1000).putInt(40,500<<16|750).array());
        tables.put("hhea", ByteBuffer.allocate(36).putInt(4,800<<16|0xff38).putShort(34,(short)1).array());
        tables.put("hmtx", ByteBuffer.allocate(2*n+2).putInt(600<<16).array());
        tables.put("maxp", ByteBuffer.allocate(6).putInt(0x5000).putShort((short)n).array());
        var b = ByteBuffer.allocate(10000).putInt(0x4f54544f).putShort((short)6).position(12);
        int offset = 108;
        for (var entry : tables.entrySet()) {
            b.putInt(TableTag.of(entry.getKey()).value()).putInt(0).putInt(offset).putInt(entry.getValue().length);
            b.put(offset,entry.getValue());
            offset += (entry.getValue().length+3)&~3;
        }
        return FontFace.parse(MemorySegment.ofArray(b.array()));
    }
}
