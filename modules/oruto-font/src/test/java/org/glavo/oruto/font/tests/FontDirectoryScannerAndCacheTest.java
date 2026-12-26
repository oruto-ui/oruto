package org.glavo.oruto.font.tests;

import static org.glavo.oruto.font.TableTag.*;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.font.*;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// Synthetic fonts cover directory metadata, release of file mappings and cache invalidation.
@NotNullByDefault
class FontDirectoryScannerAndCacheTest {
    /// High bits of unsigned big-endian fields must survive packing into Java longs.
    private static TestFontBuilder classified() {
        var font = new TestFontBuilder();
        ByteBuffer.wrap(font.table(OS2)).putInt(42, 0x80000001).putInt(46, 2)
                .putInt(50, 3).putInt(54, 0x80000004).putInt(78, 5).putInt(82, 6);
        return font;
    }

    /// Typographic family and subfamily are preferred while legacy names remain searchable.
    @Test void metadata() {
        var font = classified();
        var face = FontFace.parse(font.build());
        assertEquals(0x280000001L, face.unicodeRangeLo());
        assertEquals(0x8000000400000003L, face.unicodeRangeHi());
        assertEquals(0x600000005L, face.codePageRange());
        assertEquals("Family", face.familyName());
        assertEquals("Book", face.subfamilyName());
        assertEquals(List.of("Unicode", "Other", "Family", "Legacy"), face.localizedFamilies());
        assertEquals(-80, face.metrics().underlinePosition());
        assertEquals(50, face.metrics().underlineThickness());
        assertEquals(300, face.metrics().strikeoutPosition());
        assertEquals(40, face.metrics().strikeoutThickness());
        ByteBuffer.wrap(font.table(OS2)).putShort(0, (short) 0);
        assertEquals(0, FontFace.parse(font.build()).codePageRange());
        font.tables.remove(OS2.toAscii());
        font.tables.remove(POST.toAscii());
        var missing = FontFace.parse(font.build());
        assertEquals(0, missing.unicodeRangeLo());
        assertEquals(0, missing.unicodeRangeHi());
        assertTrue(missing.metrics().strikeoutThickness() > 0);
        assertTrue(missing.metrics().underlineThickness() > 0);
        assertTrue(missing.metrics().underlinePosition() < 0);
        assertTrue(missing.metrics().strikeoutPosition() > 0);
    }

    /// Directory entries alone suffice for flags, even with unusable outline and variation data.
    @Test void recursive(@TempDir Path root) throws IOException {
        var child = Files.createDirectories(root.resolve("a/b"));
        var font = classified().put(FVAR, new byte[1]).put(COLR, new byte[1]).put(CPAL, new byte[1])
                .put(SBIX, new byte[1]).put(CMAP, new byte[1]);
        var color = classified().put(CBDT, new byte[1]).put(CBLC, new byte[1]);
        var collection = TestFontBuilder.collection(false, font, color).toArray(JAVA_BYTE);
        Files.write(root.resolve("regular.tTF"), classified().build().toArray(JAVA_BYTE));
        Files.write(child.resolve("family.OTc"), collection);
        Files.write(child.resolve("other.TTC"), collection);
        Files.write(child.resolve("single.otF"), font.build().toArray(JAVA_BYTE));
        Files.write(child.resolve("ignored.txt"), collection);
        var deep = Files.createDirectories(root.resolve("1/2/3/4/5/6"));
        Files.write(deep.resolve("deep.ttf"), collection);
        assertEquals(1, FontDirectoryScanner.scan(1, root).size());
        assertEquals(6, FontDirectoryScanner.scan(root, child).size());
        assertEquals(8, FontDirectoryScanner.scan(7, root).size());
        var entries = FontDirectoryScanner.scan(child);
        var first = entries.getFirst();
        assertTrue(first.variable());
        assertTrue(first.colorOutlines());
        assertTrue(first.colorBitmaps());
        assertTrue(entries.get(1).colorBitmaps());
        assertFalse(entries.get(1).variable());
        assertEquals(1, entries.get(1).faceIndex());
        assertEquals(0x280000001L, first.unicodeRangeLo());
        assertEquals(0x8000000400000003L, first.unicodeRangeHi());
        assertEquals(0x600000005L, first.codePageRange());
        assertTrue(first.localizedFamilies().contains("Legacy"));
        var cache = new FontIndexCache(root.resolve("cache/index"));
        assertEquals(entries, cache.scan(child));
        assertEquals(entries, cache.scan(child));
        assertEquals(entries, new FontIndexCache(null).scan(child));
    }

    /// Preserving the source stamp tests a true cache hit. Either size or mtime invalidates it.
    @Test void incremental(@TempDir Path root) throws IOException {
        var path = root.resolve("font.ttf");
        var index = root.resolve("index");
        var cache = new FontIndexCache(index);
        var source = classified();
        Files.write(path, source.build().toArray(JAVA_BYTE));
        var modified = Files.getLastModifiedTime(path);
        var cold = cache.scan(root);
        assertEquals(1, cold.size());
        Files.setLastModifiedTime(index, FileTime.fromMillis(10000));
        var stamp = Files.getLastModifiedTime(index);
        ByteBuffer.wrap(source.table(OS2)).putShort(4, (short) 700);
        Files.write(path, source.build().toArray(JAVA_BYTE));
        Files.setLastModifiedTime(path, modified);
        assertEquals(cold, new FontIndexCache(index).scan(root));
        assertEquals(stamp, Files.getLastModifiedTime(index));
        Files.setLastModifiedTime(path, FileTime.fromMillis(modified.toMillis() + 10000));
        assertEquals(700, cache.scan(root).getFirst().style().weightClass());
        var secondStamp = Files.getLastModifiedTime(path);
        Files.write(path, new byte[1]);
        Files.setLastModifiedTime(path, secondStamp);
        assertTrue(cache.scan(root).isEmpty());
        Files.delete(path);
        var other = root.resolve("other.otf");
        Files.write(other, source.build().toArray(JAVA_BYTE));
        assertEquals(1, cache.scan(root).size());
        Files.delete(other);
        assertTrue(cache.scan(root).isEmpty());
        assertEquals(0, ByteBuffer.wrap(Files.readAllBytes(index)).getInt(8));
    }

    /// Truncation, unknown versions and corrupted entries all lead to a fresh, valid index.
    @Test void recovery(@TempDir Path root) throws IOException {
        Files.write(root.resolve("a.ttf"), classified().build().toArray(JAVA_BYTE));
        var file = root.resolve("index");
        var cache = new FontIndexCache(file);
        var expected = cache.scan(root);
        var good = Files.readAllBytes(file);
        for (int offset : new int[]{0, 7, good.length - 6}) {
            var damaged = good.clone();
            damaged[offset] ^= 1;
            Files.write(file, damaged);
            assertEquals(expected, cache.scan(root));
            assertArrayEquals(good, Files.readAllBytes(file));
        }
        Files.write(file, new byte[1]);
        assertEquals(expected, cache.scan(root));
        assertArrayEquals(good, Files.readAllBytes(file));
    }
}
