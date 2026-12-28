package org.glavo.oruto.text;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.font.FontFace;
import static org.glavo.oruto.text.ShapingPlan.*;

/// Syllable-local feature masks. Reordering retains a single source interval per syllable.
@NotNullByDefault
final class IndicShaper {
    static final int HALF = 4096, REPH = 8192, PREF = 16384, BELOW = 32768, POST = 65536;
    private static final int LEFT = 131072, RA = 262144, ABOVE = 524288, BASE = 1048576;
    /// Unicode 17 IndicSyllabicCategory and IndicPositionalCategory, packed as first/last/class.
    private static final long @Unmodifiable [] CATEGORIES = {
            0x0900090305L, 0x0904093901L, 0x093a093a06L, 0x093b093b08L, 0x093c093c04L,
            0x093e093e08L, 0x093f093f03L, 0x0940094008L, 0x0941094407L, 0x0945094806L,
            0x0949094c08L, 0x094d094d02L, 0x094e094e03L, 0x094f094f08L, 0x0951095106L,
            0x0952095207L, 0x0953095408L, 0x0955095506L, 0x0956095707L, 0x0958096101L,
            0x0962096307L, 0x0972098001L, 0x0981098305L, 0x0985098c01L, 0x098f099001L,
            0x099309a801L, 0x09aa09b001L, 0x09b209b201L, 0x09b609b901L, 0x09bc09bc04L,
            0x09be09be08L, 0x09bf09bf03L, 0x09c009c008L, 0x09c109c407L, 0x09c709c803L,
            0x09cb09cc08L, 0x09cd09cd02L, 0x09ce09ce01L, 0x09d709d708L, 0x09dc09dd01L,
            0x09df09e101L, 0x09e209e307L, 0x09f009f101L, 0x09fc09fc05L, 0x09fe09fe06L,
            0x0a010a0305L, 0x0a050a0a01L, 0x0a0f0a1001L, 0x0a130a2801L, 0x0a2a0a3001L,
            0x0a320a3301L, 0x0a350a3601L, 0x0a380a3901L, 0x0a3c0a3c04L, 0x0a3e0a3e08L,
            0x0a3f0a3f03L, 0x0a400a4008L, 0x0a410a4207L, 0x0a470a4806L, 0x0a4b0a4c06L,
            0x0a4d0a4d02L, 0x0a510a5107L, 0x0a590a5c01L, 0x0a5e0a5e01L, 0x0a700a7005L,
            0x0a710a7106L, 0x0a720a7301L, 0x0a750a7507L, 0x0a810a8305L, 0x0a850a8d01L,
            0x0a8f0a9101L, 0x0a930aa801L, 0x0aaa0ab001L, 0x0ab20ab301L, 0x0ab50ab901L,
            0x0abc0abc04L, 0x0abe0abe08L, 0x0abf0abf03L, 0x0ac00ac008L, 0x0ac10ac407L,
            0x0ac50ac506L, 0x0ac70ac806L, 0x0ac90ac908L, 0x0acb0acc08L, 0x0acd0acd02L,
            0x0ae00ae101L, 0x0ae20ae307L, 0x0af90af901L, 0x0afa0afc06L, 0x0afd0aff04L,
            0x0b010b0305L, 0x0b050b0c01L, 0x0b0f0b1001L, 0x0b130b2801L, 0x0b2a0b3001L,
            0x0b320b3301L, 0x0b350b3901L, 0x0b3c0b3c04L, 0x0b3e0b3e08L, 0x0b3f0b3f06L,
            0x0b400b4008L, 0x0b410b4407L, 0x0b470b4703L, 0x0b480b4808L, 0x0b4b0b4c08L,
            0x0b4d0b4d02L, 0x0b550b5606L, 0x0b570b5708L, 0x0b5c0b5d01L, 0x0b5f0b6101L,
            0x0b620b6307L, 0x0b710b7101L, 0x0b820b8205L, 0x0b850b8a01L, 0x0b8e0b9001L,
            0x0b920b9501L, 0x0b990b9a01L, 0x0b9c0b9c01L, 0x0b9e0b9f01L, 0x0ba30ba401L,
            0x0ba80baa01L, 0x0bae0bb901L, 0x0bbe0bbf08L, 0x0bc00bc006L, 0x0bc10bc208L,
            0x0bc60bc803L, 0x0bca0bcc08L, 0x0bcd0bcd02L, 0x0bd70bd708L, 0x0c000c0405L,
            0x0c050c0c01L, 0x0c0e0c1001L, 0x0c120c2801L, 0x0c2a0c3901L, 0x0c3c0c3c04L,
            0x0c3e0c4006L, 0x0c410c4408L, 0x0c460c4706L, 0x0c480c4808L, 0x0c4a0c4c06L,
            0x0c4d0c4d02L, 0x0c550c5506L, 0x0c560c5607L, 0x0c580c5a01L, 0x0c5d0c5d01L,
            0x0c600c6101L, 0x0c620c6307L, 0x0c800c8305L, 0x0c850c8c01L, 0x0c8e0c9001L,
            0x0c920ca801L, 0x0caa0cb301L, 0x0cb50cb901L, 0x0cbc0cbc04L, 0x0cbe0cbe08L,
            0x0cbf0cbf06L, 0x0cc00cc408L, 0x0cc60cc606L, 0x0cc70cc808L, 0x0cca0ccb08L,
            0x0ccc0ccc06L, 0x0ccd0ccd02L, 0x0cd50cd608L, 0x0cdd0cde01L, 0x0ce00ce101L,
            0x0ce20ce307L, 0x0cf30cf305L, 0x0d000d0405L, 0x0d050d0c01L, 0x0d0e0d1001L,
            0x0d120d3a01L, 0x0d3b0d3c02L, 0x0d3e0d4008L, 0x0d410d4407L, 0x0d460d4803L,
            0x0d4a0d4c08L, 0x0d4d0d4d02L, 0x0d4e0d4e06L, 0x0d540d5601L, 0x0d570d5708L,
            0x0d5f0d6101L, 0x0d620d6307L, 0x0d7a0d7f01L, 0x0d810d8305L, 0x0d850d9601L,
            0x0d9a0db101L, 0x0db30dbb01L, 0x0dbd0dbd01L, 0x0dc00dc601L, 0x0dca0dca02L,
            0x0dcf0dd108L, 0x0dd20dd306L, 0x0dd40dd407L, 0x0dd60dd607L, 0x0dd80dd808L,
            0x0dd90dd903L, 0x0dda0dda08L, 0x0ddb0ddb03L, 0x0ddc0ddf08L, 0x0df20df308L,
            0x0e010e2e01L, 0x0e300e3008L, 0x0e310e3106L, 0x0e320e3308L, 0x0e340e3706L,
            0x0e380e3907L, 0x0e3a0e3a02L, 0x0e400e4508L, 0x0e470e4c06L, 0x0e4d0e4d05L,
            0x0e4e0e4e02L, 0x0e810e8201L, 0x0e840e8401L, 0x0e860e8a01L, 0x0e8c0ea301L,
            0x0ea50ea501L, 0x0ea70eae01L, 0x0eb00eb008L, 0x0eb10eb106L, 0x0eb20eb308L,
            0x0eb40eb706L, 0x0eb80eb907L, 0x0eba0eba02L, 0x0ebb0ebb06L, 0x0ebc0ebc07L,
            0x0ebd0ebd08L, 0x0ec00ec408L, 0x0ec80ecc06L, 0x0ecd0ecd05L, 0x0ece0ece06L,
            0x0edc0edf01L, 0x0f180f1907L, 0x0f350f3507L, 0x0f370f3707L, 0x0f390f3904L,
            0x0f3e0f3e08L, 0x0f3f0f3f03L, 0x0f400f4701L, 0x0f490f6c01L, 0x0f710f7107L,
            0x0f720f7206L, 0x0f730f7308L, 0x0f740f7507L, 0x0f760f7908L, 0x0f7a0f7d06L,
            0x0f7e0f7f05L, 0x0f800f8006L, 0x0f810f8108L, 0x0f820f8305L, 0x0f840f8402L,
            0x0f860f8706L, 0x0f880f8c01L, 0x0f8d0f9707L, 0x0f990fbc07L, 0x0fc60fc607L,
            0x1000102a01L, 0x102b102c08L, 0x102d102e06L, 0x102f103007L, 0x1031103103L,
            0x1032103506L, 0x1036103605L, 0x1037103707L, 0x1038103805L, 0x1039103a02L,
            0x103b103b08L, 0x103c103c03L, 0x103d103e07L, 0x103f103f01L, 0x104b104b01L,
            0x104e104e01L, 0x1050105501L, 0x1056105708L, 0x1058105907L, 0x105a105d01L,
            0x105e106007L, 0x1061106101L, 0x1062106408L, 0x1065106601L, 0x1067106d08L,
            0x106e107001L, 0x1071107406L, 0x1075108101L, 0x1082108207L, 0x1083108308L,
            0x1084108403L, 0x1085108606L, 0x1087108c08L, 0x108d108d07L, 0x108e108e01L,
            0x108f108f08L, 0x109a109c08L, 0x109d109d06L, 0x178017b301L, 0x17b417b608L,
            0x17b717ba06L, 0x17bb17bd07L, 0x17be17c008L, 0x17c117c303L, 0x17c417c508L,
            0x17c617c705L, 0x17c817c808L, 0x17c917d006L, 0x17d117d202L, 0x17d317d306L,
            0x17dd17dd06L, 0xa9e0a9e401L, 0xa9e5a9e506L, 0xa9e7a9ef01L, 0xa9faa9fe01L,
            0xaa60aa6f01L, 0xaa71aa7601L, 0xaa7aaa7a01L, 0xaa7baa7b08L, 0xaa7caa7c06L,
            0xaa7daa7d08L, 0xaa7eaa7f01L,
    };

    private IndicShaper() {}

    static boolean supported(int cp) {
        return cp >= 0x900 && (cp < 0xd80 || UseShaper.supported(cp));
    }

    private static int category(int cp) {
        int lo = 0, hi = CATEGORIES.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            long r = CATEGORIES[mid];
            if (cp < r >>> 24) hi = mid;
            else if (cp > ((r >>> 8) & 65535)) lo = mid + 1;
            else return (int)r & 255;
        }
        return 0;
    }

    /// Extends the grapheme for stackers where Unicode grapheme boundaries are shorter.
    static int end(String text, int start, int limit) {
        int p = start + 1;
        boolean linked = false;
        while (p < limit) {
            int cp = text.charAt(p);
            if (cp == 0x200c) return p + 1;
            if (cp == 0x200d) { p++; continue; }
            int kind = category(cp);
            if (kind == 0 || kind == 1 && !linked || UseShaper.leadingVowel(cp)) break;
            if (kind == 2) linked = cp < 0xd80 || UseShaper.stacker(cp);
            else if (kind != 4) linked = false;
            p++;
        }
        return p;
    }

    private static int split(int cp) {
        return switch (cp) {
            case 0x09cb -> 0x09C709BE;
            case 0x09cc -> 0x09C709D7;
            case 0x0b48 -> 0x0B470B56;
            case 0x0b4b -> 0x0B470B3E;
            case 0x0b4c -> 0x0B470B57;
            case 0x0bca -> 0x0BC60BBE;
            case 0x0bcb -> 0x0BC70BBE;
            case 0x0bcc -> 0x0BC60BD7;
            case 0x0c48 -> 0x0C460C56;
            case 0x0cc0 -> 0x0CBF0CD5;
            case 0x0cc7 -> 0x0CC60CD5;
            case 0x0cc8 -> 0x0CC60CD6;
            case 0x0cca -> 0x0CC60CC2;
            case 0x0ccb -> 0x0CCA0CD5;
            case 0x0d4a -> 0x0D460D3E;
            case 0x0d4b -> 0x0D470D3E;
            case 0x0d4c -> 0x0D460D57;
            case 0x0dda -> 0x0DD90DCA;
            case 0x0ddc -> 0x0DD90DCF;
            case 0x0ddd -> 0x0DDC0DCA;
            case 0x0dde -> 0x0DD90DDF;
            case 0x0f73 -> 0x0F710F72;
            case 0x0f75 -> 0x0F710F74;
            case 0x0f76 -> 0x0FB20F80;
            case 0x0f78 -> 0x0FB30F80;
            case 0x0f81 -> 0x0F710F80;
            case 0x17be, 0x17bf, 0x17c0, 0x17c4, 0x17c5 -> 0x17c10000 | cp;
            default -> UseShaper.split(cp);
        };
    }

    private static boolean ra(int cp) {
        return switch (cp) {
            case 0x930,0x9b0,0xa30,0xab0,0xb30,0xbb0,0xc30,0xcb0,0xd30,0xdbb,0x179a,0x101b -> true;
            default -> false;
        };
    }

    static void map(ShapingBuffer b, FontFace face, String text, int start, int end, int mask, GlyphOrientation o) {
        int first = b.size, base = start;
        boolean use = UseShaper.supported(text.charAt(start));
        for (int i = start + 1; i < end; i++) {
            if (category(text.charAt(i)) == 1 && (!use || text.charAt(i - 1) == 0x200d)) base = i;
        }
        boolean reph = start + 2 < end && ra(text.charAt(start)) && category(text.charAt(start + 1)) == 2
                && text.charAt(start + 2) != 0x200c && text.charAt(start + 2) != 0x200d;
        boolean kinzi = start + 3 < end && text.charAt(start) == 0x1004
                && text.charAt(start + 1) == 0x103a && text.charAt(start + 2) == 0x1039;
        if (kinzi) base = start + 3;
        int barrier = mask & BARRIER;
        for (int p = start; p < end; p++) {
            int cp = text.charAt(p);
            if (cp == 0x200c) { barrier = BARRIER; continue; }
            if (cp == 0x200d) continue;
            int bits = (mask & ~BARRIER) | barrier;
            barrier = 0;
            if (p == base) bits |= BASE;
            if (p < base || p + 1 < end && text.charAt(p + 1) == 0x200d
                    || p + 2 < end && category(text.charAt(p + 1)) == 2 && text.charAt(p + 2) == 0x200d)
                bits |= HALF;
            if (p > base || p + 1 == base) bits |= BELOW | POST;
            if (reph && p < start + 2 || kinzi && p < start + 3) bits |= REPH;
            if (ra(cp) && p != start || p + 1 < end && ra(text.charAt(p + 1))) bits |= PREF;
            if (cp == 0x103c || cp == 0x179a && p > start && text.charAt(p - 1) == 0x17d2
                    || cp == 0x17d2 && p + 1 < end && text.charAt(p + 1) == 0x179a) bits |= RA | PREF;
            if (!emitSplit(b, face, cp, start, end, first, bits, o)) {
                add(b, face, cp, start, end, bits, o);
            }
        }
        for (int i = first; i < b.size; i++) {
            if ((b.featureMasks[i] & (BELOW | POST)) != 0 && i > first && (b.featureMasks[i - 1] & BASE) == 0)
                b.featureMasks[i - 1] |= BELOW | POST;
        }
    }

    /// A Khmer split ends in the original vowel, which must have its own glyph.
    private static boolean canEmit(FontFace face, int cp) {
        if (face.glyphId(cp) != 0) return true;
        int pair = split(cp);
        return pair != 0 && (pair & 65535) != cp && canEmit(face, pair >>> 16) && canEmit(face, pair & 65535);
    }

    /// Recursively decomposes multi-stage Indic split vowels (such as U+0CCB and U+0DDD).
    private static boolean emitSplit(ShapingBuffer b, FontFace face, int cp, int start, int end,
                                     int first, int bits, GlyphOrientation o) {
        int pair = split(cp);
        if (pair == 0) return false;
        int left = pair >>> 16, right = pair & 65535;
        if (!canEmit(face, left) || !canEmit(face, right)) return false;
        int leftPair = split(left);
        if (leftPair != 0 && canEmit(face, leftPair >>> 16) && canEmit(face, leftPair & 65535)) {
            emitSplit(b, face, left, start, end, first, bits, o);
        } else if (face.glyphId(left) != 0) {
            add(b, face, left, start, end, bits, o);
        } else {
            return false;
        }
        if (cp == 0xe33 || cp == 0xeb3) {
            int at = b.size - 1;
            while (at > first && (b.featureMasks[at - 1] & ABOVE) != 0) at--;
            move(b, b.size - 1, at);
        }
        if (right == cp || !emitSplit(b, face, right, start, end, first, bits, o)) {
            add(b, face, right, start, end, bits, o);
        }
        return true;
    }

    private static void add(ShapingBuffer b, FontFace face, int cp, int start, int end, int mask, GlyphOrientation o) {
        int kind = category(cp);
        if (kind == 3 && !(cp >= 0xe00 && cp < 0xf00)) mask |= LEFT;
        if (kind == 6) mask |= ABOVE;
        if (Character.getType(cp) == Character.NON_SPACING_MARK) mask |= MARK;
        b.add(face.glyphId(cp), start, end, 1, mask, o);
    }

    /// Applies positional changes only after the basic substitutions had access to logical order.
    static void finish(ShapingBuffer b, String text) {
        for (int first = 0, end; first < b.size; first = end) {
            end = first + 1;
            while (end < b.size && b.clusters[end] == b.clusters[first]) end++;
            int cp = text.codePointAt(b.clusters[first]);
            if (!supported(cp)) continue;
            if ((b.featureMasks[first] & REPH) != 0 && b.ligatureComponentCount[first] > 1) {
                int target = end - 1;
                if (cp < 0x980 || cp == 0x101b || cp == 0x1004) {
                    target = first;
                    while (target + 1 < end && (b.featureMasks[target + 1] & (ABOVE | MARK)) == 0) target++;
                }
                move(b, first, target);
            }
            int before = first;
            boolean initial = b.clusters[first] == 0 || !Character.isLetterOrDigit(text.codePointBefore(b.clusters[first]));
            for (int i = first; i < end; i++) {
                int mask = b.featureMasks[i];
                if (initial && (mask & LEFT) != 0) b.featureMasks[i] |= INIT;
                if ((mask & (LEFT | RA)) != 0 || (mask & PREF) != 0 && b.ligatureComponentCount[i] > 1)
                    move(b, i, before++);
            }
        }
    }

    /// A surviving base after a half form starts a new shaping cluster unless reordering crossed it.
    static void splitHalfForms(ShapingBuffer b, String text) {
        for (int first = 0, end; first < b.size; first = end) {
            end = first + 1;
            while (end < b.size && b.clusters[end] == b.clusters[first]) end++;
            if ((b.featureMasks[first] & (HALF | REPH | LEFT)) != HALF) continue;
            int base = first + 1;
            while (base < end && (b.featureMasks[base] & BASE) == 0) base++;
            if (base == end) continue;
            int start = b.clusters[first], p = b.clusterEnds[first] - 1;
            while (p > start && category(text.charAt(p)) != 1) p--;
            if (p <= start || category(text.charAt(p - 1)) != 2) continue;
            for (int i = first; i < base; i++) b.clusterEnds[i] = p;
            for (int i = base; i < end; i++) b.clusters[i] = p;
        }
    }

    /// At this phase positions have not been computed and all moved glyphs share cluster bounds.
    private static void move(ShapingBuffer b, int from, int to) {
        if (from == to) return;
        rotate(b.glyphIds, from, to);
        rotate(b.featureMasks, from, to);
        rotate(b.component, from, to);
        rotate(b.ligatureComponentCount, from, to);
    }

    private static void rotate(int[] a, int from, int to) {
        int saved = a[from];
        int lo = Math.min(from, to);
        System.arraycopy(a, lo + (from < to ? 1 : 0), a, lo + (from > to ? 1 : 0), Math.abs(from - to));
        a[to] = saved;
    }
}
