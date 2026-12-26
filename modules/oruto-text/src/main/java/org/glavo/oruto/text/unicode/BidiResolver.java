package org.glavo.oruto.text.unicode;

import org.glavo.oruto.text.TextDirection;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.text.unicode.BidiClass.*;

/// Resolves UAX #9 paragraph levels without relying on platform text services.
@SuppressWarnings("exports")
@NotNullByDefault
public final class BidiResolver {
    /// Maximum explicit embedding level allowed by UAX #9.
    private static final int MAX_DEPTH = 125;
    /// Empty output storage for plain LTR text.
    private static final byte @Unmodifiable [] EMPTY = new byte[0];

    /// Original code units for the duration of resolution.
    private final CharSequence text;
    /// Output indexed by UTF-16 offset.
    private final byte[] levels;
    /// End-of-line reset metadata.
    private final byte[] reset;
    /// UTF-16 positions of the current paragraph after X9 exclusions.
    private final int[] offsets;
    /// Working bidi classes in X9 order.
    private final BidiClass[] types;
    /// Explicit levels before implicit adjustments.
    private final byte[] explicit;
    /// Matching isolate indices, reused for paired brackets.
    private final int[] matches;
    /// Logical indices of the current isolating run sequence.
    private final int[] sequence;
    /// Explicit embedding levels by stack depth.
    private final byte[] embeddings = new byte[MAX_DEPTH + 1];
    /// Overrides by stack depth, with ON denoting no override.
    private final BidiClass[] overrides = new BidiClass[MAX_DEPTH + 1];
    /// Isolate boundaries on the directional status stack.
    private final boolean[] isolates = new boolean[MAX_DEPTH + 1];
    /// Open brackets up to the BD16 limit.
    private final int[] brackets = new int[63];

    /// Allocates temporary arrays sized to the longest single paragraph.
    private BidiResolver(CharSequence text) {
        this.text = text;
        int length = text.length();
        levels = new byte[length];
        reset = new byte[length];
        int maxParagraph = 0, current = 0;
        for (int i = 0; i < length;) {
            int cp = Character.codePointAt(text, i);
            int step = Character.charCount(cp);
            i += step;
            current += step;
            if (UnicodeProperties.bidiClass(cp) == B) {
                if (current > maxParagraph) maxParagraph = current;
                current = 0;
            }
        }
        if (current > maxParagraph) maxParagraph = current;
        offsets = new int[maxParagraph];
        types = new BidiClass[maxParagraph];
        explicit = new byte[maxParagraph];
        matches = new int[maxParagraph];
        sequence = new int[maxParagraph];
    }

    /// Resolves each paragraph independently. AUTO skips isolates when looking for a strong type.
    public static BidiParagraph resolve(CharSequence text, TextDirection direction) {
        Objects.requireNonNull(direction);
        if (direction != TextDirection.RTL && plainLtr(text)) {
            return new BidiParagraph(TextDirection.LTR, text.length(), EMPTY, EMPTY);
        }
        return new BidiResolver(text).resolveParagraphs(direction);
    }

    /// True when no character can trigger a nonzero level with an LTR base.
    private static boolean plainLtr(CharSequence text) {
        for (int i = 0; i < text.length();) {
            int cp = Character.codePointAt(text, i);
            if (cp >= 128) {
                switch (UnicodeProperties.bidiClass(cp)) {
                    case R, AL, AN, LRE, RLE, LRO, RLO, LRI, RLI, FSI -> { return false; }
                    default -> { }
                }
            }
            i += Character.charCount(cp);
        }
        return true;
    }

    /// Splits at B separators and returns the first paragraph's base direction.
    private BidiParagraph resolveParagraphs(TextDirection direction) {
        TextDirection first = direction == TextDirection.RTL ? TextDirection.RTL : TextDirection.LTR;
        for (int start = 0; start < text.length();) {
            int end = start;
            int size = 0;
            while (end < text.length()) {
                int cp = Character.codePointAt(text, end);
                BidiClass type = UnicodeProperties.bidiClass(cp);
                if (!removed(type)) {
                    offsets[size] = end;
                    types[size++] = type;
                }
                end += Character.charCount(cp);
                if (type == B) break;
            }
            matchIsolates(size);
            byte base = switch (direction) {
                case LTR -> 0;
                case RTL -> 1;
                case AUTO -> firstStrong(0, size);
            };
            if (start == 0) first = base == 0 ? TextDirection.LTR : TextDirection.RTL;
            explicitLevels(start, end, size, base);
            resolveSequences(size, base);
            finishParagraph(start, end, size, base);
            start = end;
        }
        if (first == TextDirection.LTR) {
            boolean pure = true;
            for (byte level : levels) {
                if (level != 0) {
                    pure = false;
                    break;
                }
            }
            if (pure) return new BidiParagraph(first, text.length(), EMPTY, EMPTY);
        }
        return new BidiParagraph(first, text.length(), levels, reset);
    }

    /// Characters excluded from the isolating run sequences by X9.
    private static boolean removed(BidiClass type) {
        return type == RLE || type == LRE || type == RLO || type == LRO || type == PDF || type == BN;
    }

    /// Whether a character introduces a directional isolate.
    private static boolean initiator(BidiClass type) {
        return type == LRI || type == RLI || type == FSI;
    }

    /// Pairs isolate initiators with PDI before applying the explicit depth limit.
    private void matchIsolates(int size) {
        int depth = 0;
        Arrays.fill(matches, 0, size, -1);
        for (int i = 0; i < size; i++) {
            if (initiator(types[i])) sequence[depth++] = i;
            if (types[i] == PDI && depth > 0) {
                int open = sequence[--depth];
                matches[open] = i;
                matches[i] = open;
            }
        }
    }

    /// P2/P3 base selection within a paragraph or FSI.
    private byte firstStrong(int start, int end) {
        for (int i = start; i < end; i++) {
            BidiClass type = types[i];
            if (type == L) return 0;
            if (type == R || type == AL) return 1;
            if (initiator(type)) {
                if (matches[i] < 0) break;
                i = matches[i];
            }
        }
        return 0;
    }

    /// Applies X1 through X8 with separate overflow counters for embeddings and isolates.
    private void explicitLevels(int start, int end, int size, byte base) {
        int depth = 0;
        int overflowIsolates = 0;
        int overflowEmbeddings = 0;
        int validIsolates = 0;
        embeddings[0] = base;
        overrides[0] = ON;
        int i = 0;
        for (int p = start; p < end;) {
            int cp = Character.codePointAt(text, p);
            p += Character.charCount(cp);
            BidiClass type = UnicodeProperties.bidiClass(cp);
            switch (type) {
                case RLE, LRE, RLO, LRO, LRI, RLI, FSI -> {
                    boolean isolate = initiator(type);
                    boolean odd = type == RLE || type == RLO || type == RLI
                            || type == FSI && firstStrong(i + 1, matches[i] < 0 ? size : matches[i]) == 1;
                    int next = odd ? (embeddings[depth] + 1) | 1 : (embeddings[depth] + 2) & ~1;
                    if (isolate) assign(i++, depth);
                    if (next <= MAX_DEPTH && overflowIsolates == 0 && overflowEmbeddings == 0) {
                        embeddings[++depth] = (byte) next;
                        overrides[depth] = type == RLO ? R : type == LRO ? L : ON;
                        isolates[depth] = isolate;
                        if (isolate) validIsolates++;
                    } else if (isolate) {
                        overflowIsolates++;
                    } else if (overflowIsolates == 0) {
                        overflowEmbeddings++;
                    }
                }
                case PDI -> {
                    if (overflowIsolates > 0) {
                        overflowIsolates--;
                    } else if (validIsolates > 0) {
                        overflowEmbeddings = 0;
                        while (!isolates[depth]) depth--;
                        depth--;
                        validIsolates--;
                    }
                    assign(i++, depth);
                }
                case PDF -> {
                    if (overflowIsolates == 0) {
                        if (overflowEmbeddings > 0) overflowEmbeddings--;
                        else if (depth > 0 && !isolates[depth]) depth--;
                    }
                }
                case BN -> { }
                case B -> explicit[i++] = base;
                default -> assign(i++, depth);
            }
        }
    }

    /// Applies the current stack entry to a retained character.
    private void assign(int index, int depth) {
        explicit[index] = embeddings[depth];
        if (overrides[depth] != ON) types[index] = overrides[depth];
    }

    /// Returns the pre-override type for an X9 index.
    private BidiClass original(int i) {
        return UnicodeProperties.bidiClass(Character.codePointAt(text, offsets[i]));
    }

    /// Maps an embedding level to its directional type.
    private static BidiClass parity(int level) {
        return (level & 1) == 0 ? L : R;
    }

    /// Traverses X10 sequences, linking runs across matched isolates.
    private void resolveSequences(int size, byte base) {
        for (int start = 0; start < size; start++) {
            byte level = explicit[start];
            if (start > 0 && explicit[start - 1] == level) continue;
            if (original(start) == PDI && matches[start] >= 0) continue;
            int count = 0;
            int last = start;
            while (true) {
                sequence[count++] = last;
                if (last + 1 < size && explicit[last + 1] == level) {
                    last++;
                } else if (initiator(original(last)) && matches[last] >= 0) {
                    last = matches[last];
                } else {
                    break;
                }
            }
            int before = start == 0 ? base : explicit[start - 1];
            int after = last + 1 == size || initiator(original(last)) ? base : explicit[last + 1];
            BidiClass sos = parity(Math.max(level, before));
            BidiClass eos = parity(Math.max(level, after));
            weak(count, sos);
            resolveBrackets(count, sos, parity(level));
            neutrals(count, sos, eos, parity(level));
            for (int k = 0; k < count; k++) {
                int i = sequence[k];
                BidiClass type = types[i];
                int increment = (level & 1) == 0 ? (type == L ? 0 : type == R ? 1 : 2) : (type == R ? 0 : 1);
                levels[offsets[i]] = (byte) (level + increment);
            }
        }
    }

    /// Applies W1–W7 in isolating sequence order.
    private void weak(int count, BidiClass sos) {
        BidiClass previous = sos;
        BidiClass strong = sos;
        for (int k = 0; k < count; k++) {
            int i = sequence[k];
            BidiClass type = types[i];
            if (type == NSM) type = initiator(previous) || previous == PDI ? ON : previous;
            previous = type;
            if (type == AL || type == L || type == R) strong = type;
            if (type == EN && strong == AL) type = AN;
            types[i] = type == AL ? R : type;
        }
        for (int k = 1; k + 1 < count; k++) {
            int i = sequence[k];
            BidiClass left = types[sequence[k - 1]];
            if (left != types[sequence[k + 1]]) continue;
            if (types[i] == ES && left == EN || types[i] == CS && (left == EN || left == AN)) {
                types[i] = left;
            }
        }
        for (int k = 0; k < count;) {
            if (types[sequence[k]] != ET) {
                k++;
                continue;
            }
            int start = k++;
            while (k < count && types[sequence[k]] == ET) k++;
            if (start > 0 && types[sequence[start - 1]] == EN || k < count && types[sequence[k]] == EN) {
                for (int j = start; j < k; j++) types[sequence[j]] = EN;
            }
        }
        strong = sos;
        for (int k = 0; k < count; k++) {
            int i = sequence[k];
            switch (types[i]) {
                case ES, ET, CS -> types[i] = ON;
                case L, R -> strong = types[i];
                case EN -> {
                    if (strong == L) types[i] = L;
                }
                default -> { }
            }
        }
    }

    /// Treats both number classes as R during neutral resolution.
    private static BidiClass context(BidiClass type) {
        return type == L ? L : type == R || type == AN || type == EN ? R : ON;
    }

    /// Canonicalizes the equivalent closing angle brackets for BD16.
    private static int canonical(int cp) {
        return cp == 0x232A ? 0x3009 : cp;
    }

    /// Pairs brackets in the current sequence and resolves them in opening order under N0.
    private void resolveBrackets(int count, BidiClass sos, BidiClass embedding) {
        int depth = 0;
        boolean paired = false;
        for (int k = 0; k < count; k++) {
            int i = sequence[k];
            if (types[i] != ON) continue;
            int cp = Character.codePointAt(text, offsets[i]);
            if (UnicodeProperties.bidiPairedBracket(cp) == 0) continue;
            if (UnicodeProperties.isOpeningBracket(cp)) {
                if (depth == brackets.length) return;
                brackets[depth++] = k;
            } else {
                for (int j = depth - 1; j >= 0; j--) {
                    int opening = sequence[brackets[j]];
                    int open = Character.codePointAt(text, offsets[opening]);
                    if (canonical(UnicodeProperties.bidiPairedBracket(open)) == canonical(cp)) {
                        matches[opening] = k;
                        paired = true;
                        depth = j;
                        break;
                    }
                }
            }
        }
        if (!paired) return;
        BidiClass previous = sos;
        for (int k = 0; k < count; k++) {
            int i = sequence[k];
            BidiClass strong = context(types[i]);
            if (strong != ON) {
                previous = strong;
            } else if (types[i] == ON && matches[i] >= 0) {
                int close = matches[i];
                BidiClass direction = ON;
                for (int j = k + 1; j < close; j++) {
                    BidiClass inner = context(types[sequence[j]]);
                    if (inner == embedding) {
                        direction = embedding;
                        break;
                    }
                    if (inner != ON) direction = previous;
                }
                if (direction != ON) {
                    setBracket(k, count, direction);
                    setBracket(close, count, direction);
                    previous = direction;
                }
            }
        }
    }

    /// Extends a resolved bracket direction across its following nonspacing marks.
    private void setBracket(int k, int count, BidiClass direction) {
        do {
            types[sequence[k++]] = direction;
        } while (k < count && original(sequence[k]) == NSM);
    }

    /// Applies N1–N2 to each contiguous neutral span.
    private void neutrals(int count, BidiClass sos, BidiClass eos, BidiClass embedding) {
        BidiClass previous = sos;
        for (int k = 0; k < count;) {
            BidiClass strong = context(types[sequence[k]]);
            if (strong != ON) {
                previous = strong;
                k++;
                continue;
            }
            int start = k++;
            while (k < count && context(types[sequence[k]]) == ON) k++;
            BidiClass next = k < count ? context(types[sequence[k]]) : eos;
            BidiClass direction = next == previous ? previous : embedding;
            for (int j = start; j < k; j++) types[sequence[j]] = direction;
        }
    }

    /// Applies L1 and fills surrogate continuations and X9 gaps from their logical predecessor.
    private void finishParagraph(int start, int end, int size, byte base) {
        boolean trailing = true;
        for (int i = size - 1; i >= 0; i--) {
            int p = offsets[i];
            reset[p] = (byte) (base << 1);
            BidiClass type = original(i);
            if (type == B || type == S) {
                trailing = true;
                levels[p] = base;
            } else if (type == WS || initiator(type) || type == PDI) {
                if (trailing) levels[p] = base;
                reset[p] |= 1;
            } else {
                trailing = false;
            }
        }
        int first = size == 0 ? end : offsets[0];
        Arrays.fill(levels, start, first, base);
        Arrays.fill(reset, start, first, (byte) (base << 1));
        for (int i = 0; i < size; i++) {
            int p = offsets[i];
            int next = i + 1 == size ? end : offsets[i + 1];
            if (p + 1 < next) {
                Arrays.fill(levels, p + 1, next, levels[p]);
                Arrays.fill(reset, p + 1, next, reset[p]);
            }
        }
    }
}
