package cloud.oruto.demo;
import cloud.oruto.core.font.WebFontFaceSource;
import cloud.oruto.font.FontStyle;
import cloud.oruto.font.UnicodeRangeSet;
import java.io.IOException;
import java.io.UncheckedIOException;

import cloud.oruto.core.font.FontManager;
import cloud.oruto.core.host.DirectorySystemFontProvider;
import cloud.oruto.font.FontFace;
import cloud.oruto.font.TableTag;
import cloud.oruto.render.cpu.ImageResourceResolver;
import cloud.oruto.render.cpu.RenderResources;
import cloud.oruto.spi.font.SystemFontProvider;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import cloud.oruto.text.FontFallbackChain;
import cloud.oruto.text.FontSlant;
import cloud.oruto.text.FontSynthesis;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Window-local typography shared with popup and mirror presenters.
@NotNullByDefault
@SuppressWarnings("exports")
public final class DemoFonts implements AutoCloseable {
    /// Lifetime of the window's mapped fonts and bitmap strikes.
    private final FontManager manager;
    /// Default chain for controls that shape text directly.
    private final FontFallbackChain chain;

    /// Uses the standard directory catalog.
    public DemoFonts(ResourceLifecycleTracker tracker) { this(tracker, null); }

    /// Prefers the host's native family links when available.
    DemoFonts(ResourceLifecycleTracker tracker, @Nullable SystemFontProvider provider) {
        manager = new FontManager(provider == null ? DirectorySystemFontProvider.systemDefault() : provider, tracker);
        try {
            ensurePrimaryFace();
            manager.registerWebFont(new WebFontFaceSource("Noto Sans Mongolian",
                    new FontStyle(400, 5, false, false, false), UnicodeRangeSet.of(0x1800, 0x18af), 0,
                    DemoFonts::mongolianFont));
            chain = manager.resolveChain(List.of("system-ui"), 400, FontSlant.NORMAL, FontSynthesis.ALL, Locale.getDefault());
        } catch (RuntimeException | Error failure) {
            manager.close();
            throw failure;
        }
    }

    /// Loads the OFL fallback only on a matching character missing from earlier families.
    private static MemorySegment mongolianFont() {
        try (var stream = DemoFonts.class.getResourceAsStream("fonts/NotoSansMongolian-Regular.ttf")) {
            if (stream == null) throw new IllegalStateException("Missing Mongolian font resource");
            return MemorySegment.ofArray(stream.readAllBytes()).asReadOnly();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /// Keeps the demo usable on systems without any readable fonts.
    private void ensurePrimaryFace() {
        try {
            manager.resolveChain(List.of("system-ui"), 400, FontSlant.NORMAL, FontSynthesis.ALL, Locale.getDefault());
        } catch (IllegalStateException unavailable) {
            manager.registerFace("Oruto Placeholder", fallback());
        }
    }

    /// Reuses the emergency face on machines without an installed system font.
    FontFallbackChain chain(Locale locale) {
        try {
            return manager.resolveChain(List.of("system-ui"), 400, FontSlant.NORMAL, FontSynthesis.ALL, locale);
        } catch (IllegalStateException unavailable) {
            return chain;
        }
    }

    /// Style-aware family and glyph resolver.
    public FontManager manager() { return manager; }

    /// Font stack for legacy controls.
    public FontFallbackChain chain() { return chain; }

    /// Composes ordinary application images with color emoji.
    public RenderResources resources(ImageResourceResolver images) {
        return new RenderResources(manager.composeImageResolver(images), manager.outlineResolver(), manager.colorResolver());
    }

    /// Called after the last presenter stops.
    @Override public void close() { manager.close(); }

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
