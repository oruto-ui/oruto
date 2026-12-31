package org.glavo.oruto.text;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.text.unicode.UnicodeProperties;
import org.jetbrains.annotations.NotNullByDefault;

/// Performs BiDi/script/vertical run itemization, neutral bridging, shaping, and CJK spacing trim.
@NotNullByDefault
final class ParagraphItemizer {
    /// Bounds per-shape scratch even for unwrapped source code.
    static final int CHUNK = 4096;
    /// Unresolved script for common characters.
    static final TableTag DEFAULT_SCRIPT = TableTag.of("DFLT");
    /// Extra inline gap flag placed around sideways Latin spans inside vertical CJK runs.
    static final byte LATIN_GAP = (byte) 128;

    /// Utility class only.
    private ParagraphItemizer() {}

    /// Preserves grapheme boundaries across style changes, inline embeds, ruby groups, and vertical runs.
    static void itemize(ParagraphLayout layout, TextParagraph source) {
        int p = 0;
        var text = layout.text;
        var flags = layout.flags;
        for (var span : source.spans) {
            if (p >= span.end()) continue;
            if (span.embed() != null) {
                layout.items.add(new ParagraphLayout.Item(p, span.end(), null, null, DEFAULT_SCRIPT, span.embed()));
                p = span.end();
                continue;
            }
            var style = Objects.requireNonNull(span.style());
            if (span.ruby() != null || style.combineUpright() && layout.constraints.writingMode().isVertical()) {
                var group = ParagraphInlinePlacer.group(layout, text.substring(p, span.end()), style, span.ruby());
                layout.items.add(new ParagraphLayout.Item(p, span.end(), style, null, DEFAULT_SCRIPT, null, group));
                for (int q = layout.next(p); q < span.end(); q = layout.next(q)) flags[q] |= ParagraphLayout.JOIN;
                p = span.end();
                continue;
            }
            int end = (flags[span.end()] & ParagraphLayout.STOP) != 0 ? span.end() : layout.next(span.end());
            if (layout.constraints.writingMode().isVertical()
                    && (style.textOrientation() == TextOrientation.CJK_SMART || style.combineDigits() > 0)) {
                verticalItems(layout, p, end, style);
            } else {
                itemizeRange(layout, p, end, style);
            }
            p = end;
        }
    }

    /// Resolves leading Common characters from the first specific script in {@code [p, end)}.
    private static TableTag initialScript(ParagraphLayout layout, int p, int end) {
        for (; p < end && (layout.flags[p] & ParagraphLayout.HARD) == 0; p = layout.next(p)) {
            var script = UnicodeProperties.openTypeScriptTag(layout.text.codePointAt(p));
            if (!script.equals(DEFAULT_SCRIPT)) return script;
        }
        return DEFAULT_SCRIPT;
    }

    private static boolean digit(int cp) { return cp >= '0' && cp <= '9'; }

    private static boolean latin(int cp) {
        return digit(cp) || cp >= 'A' && cp <= 'Z' || cp >= 'a' && cp <= 'z'
                || cp >= 0xc0 && cp <= 0x24f && Character.isLetter(cp);
    }

    private static boolean bridge(int cp) {
        return cp < 128 && " .,:;!?-_/+#@&'\"()%$".indexOf(cp) >= 0;
    }

    private static boolean boundary(int cp) {
        return !latin(cp) && ".-+/_$%'".indexOf(cp) < 0;
    }

    private static boolean cjk(int cp) {
        return Character.isIdeographic(cp) || cp >= 0x3040 && cp <= 0x30ff || cp >= 0xac00 && cp <= 0xd7a3;
    }

    /// Partitions vertical CJK runs at grapheme stops for upright ASCII, sideways words, and tate-chu-yoko digits.
    private static void verticalItems(ParagraphLayout layout, int start, int end, TextStyle style) {
        var text = layout.text;
        var flags = layout.flags;
        boolean smart = style.textOrientation() == TextOrientation.CJK_SMART;
        var sideways = smart ? style.resized(style.fontSize()).textOrientation(TextOrientation.SIDEWAYS).build() : style;
        var upright = smart ? style.resized(style.fontSize()).textOrientation(TextOrientation.UPRIGHT).build() : style;
        int plain = start;
        for (int p = start; p < end;) {
            if (!latin(text.codePointAt(p))) {
                p = layout.next(p);
                continue;
            }
            int a = p;
            boolean numeric = true;
            while (p < end && latin(text.codePointAt(p))) {
                int q = layout.next(p);
                numeric &= digit(text.charAt(p)) && q == p + 1;
                p = q;
            }
            boolean isolated = (a == start || boundary(text.codePointBefore(a)))
                    && (p == end || boundary(text.codePointAt(p)));
            boolean combine = numeric && isolated && p - a >= 2 && p - a <= style.combineDigits();
            if (!smart && !combine) continue;
            if (plain < a) itemizeRange(layout, plain, a, style);
            if (combine) {
                var combined = style.resized(style.fontSize()).combineUpright(true).build();
                layout.items.add(new ParagraphLayout.Item(a, p, combined, null, DEFAULT_SCRIPT, null,
                        ParagraphInlinePlacer.group(layout, text.substring(a, p), combined, null)));
            } else if (isolated && p == a + 1 && text.charAt(a) < 128) {
                itemizeRange(layout, a, p, upright);
            } else {
                int last = p;
                while (p < end && (latin(text.codePointAt(p)) || bridge(text.codePointAt(p)))) {
                    if (text.charAt(p) != ' ') last = layout.next(p);
                    p = layout.next(p);
                }
                p = last;
                if (a > 0 && cjk(text.codePointBefore(a))) flags[a] |= LATIN_GAP;
                if (p < text.length() && cjk(text.codePointAt(p))) flags[p] |= LATIN_GAP;
                itemizeRange(layout, a, p, sideways);
            }
            if (combine || smart) {
                for (int q = layout.next(a); q < p; q = layout.next(q)) flags[q] |= ParagraphLayout.JOIN;
            }
            plain = p;
        }
        if (plain < end) itemizeRange(layout, plain, end, style);
    }

    /// Splits a span by BiDi level, script, font fallback, and chunk size.
    private static void itemizeRange(ParagraphLayout layout, int p, int end, TextStyle style) {
        var text = layout.text;
        var flags = layout.flags;
        var script = initialScript(layout, p, end);
        while (p < end) {
            int start = p;
            int level = layout.bidi.levelAt(start);
            boolean rtl = (level & 1) != 0;
            var font = (flags[start] & ParagraphLayout.HARD) != 0 ? style.fonts().entries().getFirst()
                    : style.fonts().cluster(text, p, layout.next(p), rtl);
            var current = UnicodeProperties.openTypeScriptTag(text.codePointAt(p));
            if (!current.equals(DEFAULT_SCRIPT)) script = current;
            p = layout.next(p);
            if ((flags[start] & ParagraphLayout.HARD) != 0) {
                script = initialScript(layout, p, end);
            } else {
                int safe = start;
                while (p < end && (flags[p] & ParagraphLayout.HARD) == 0
                        && layout.bidi.levelAt(p) == level) {
                    if ((flags[p] & ParagraphLayout.SOFT) != 0) safe = p;
                    if (p - start >= CHUNK) {
                        if (safe - start >= CHUNK / 2) p = safe;
                        break;
                    }
                    var tag = UnicodeProperties.openTypeScriptTag(text.codePointAt(p));
                    if (!tag.equals(DEFAULT_SCRIPT) && !tag.equals(script)) break;
                    int q = layout.next(p);
                    if (!UnicodeProperties.isDefaultIgnorable(text.codePointAt(p))
                            && style.fonts().cluster(text, p, q, rtl) != font) {
                        q = bridgeNeutrals(layout, p, end, level, font, style.fonts());
                        if (q == p) break;
                    }
                    p = q;
                }
            }
            layout.items.add(new ParagraphLayout.Item(start, p, style, style.resolve(font), script, null));
        }
    }

    /// Keeps neutral punctuation attached to a fallback font when the following cluster reuses it.
    private static int bridgeNeutrals(ParagraphLayout layout, int start, int end, int level,
                                      FontEntry font, FontFallbackChain fonts) {
        if (font == fonts.entries().getFirst()) return start;
        var text = layout.text;
        var flags = layout.flags;
        if (text.charAt(start) == ' ') {
            int preceding = text.codePointAt(layout.previous(start));
            if (UnicodeProperties.isEmojiPresentation(preceding)
                    || UnicodeProperties.isExtendedPictographic(preceding)
                    || text.charAt(start - 1) == 0x20e3) return start;
        }
        boolean rtl = (level & 1) != 0;
        int p = start;
        while (p < end && (flags[p] & ParagraphLayout.HARD) == 0 && layout.bidi.levelAt(p) == level) {
            int cp = text.codePointAt(p);
            boolean neutral = switch (Character.getType(cp)) {
                case Character.SPACE_SEPARATOR, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
                     Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION,
                     Character.FINAL_QUOTE_PUNCTUATION, Character.OTHER_PUNCTUATION -> true;
                default -> false;
            };
            int q = layout.next(p);
            if (!neutral || q != p + Character.charCount(cp)) {
                return p > start && fonts.cluster(text, p, q, rtl) == font ? p : start;
            }
            if (font.face().glyphId(rtl ? UnicodeProperties.bidiMirror(cp) : cp) == 0 || q - start >= CHUNK) {
                return start;
            }
            p = q;
        }
        return start;
    }

    /// Shapes {@code [start, end)} and applies word spacing and autospace adjustments up to {@code rowEnd}.
    static ShapingBuffer shape(ParagraphLayout layout, ParagraphLayout.Item item,
                               int start, int end, boolean rtl, int rowEnd) {
        var text = layout.text;
        var flags = layout.flags;
        var style = Objects.requireNonNull(item.style());
        var buffer = layout.shaper().shape(text, start, end, style,
                Objects.requireNonNull(item.font()), item.script(), rtl, layout.constraints.writingMode());
        for (int i = 0; i < buffer.size; i++) {
            int p = buffer.clusters[i];
            if ((flags[p] & ParagraphLayout.STOP) == 0) buffer.clusters[i] = i == 0 ? start : buffer.clusters[i - 1];
            int limit = buffer.clusterEnds[i];
            if ((flags[limit] & ParagraphLayout.STOP) == 0) buffer.clusterEnds[i] = layout.next(limit);
        }
        if (buffer.size > 0 && (flags[end] & LATIN_GAP) != 0) {
            buffer.advances[buffer.size - 1] += style.fontSize() * 0.15f;
        }
        float wordSpacing = style.wordSpacing();
        boolean autospace = layout.constraints.paragraphFormat().autospace() == TextAutospace.IDEOGRAPH_ALPHA_NUMERIC;
        if (buffer.size > 0 && (wordSpacing != 0f || autospace)) {
            float autoGap = 0.125f * style.fontSize();
            for (int i = 0; i < buffer.size; ) {
                int c = buffer.clusters[i];
                int clusterEnd = i + 1;
                while (clusterEnd < buffer.size && buffer.clusters[clusterEnd] == c) clusterEnd++;
                int target = clusterEnd - 1;
                if (rtl) {
                    target = i;
                    for (int k = i; k < clusterEnd; k++) {
                        if (buffer.advances[k] > 0) {
                            target = k;
                            break;
                        }
                    }
                }
                int cp = text.codePointAt(c);
                if (wordSpacing != 0f && CjkTypography.isWordSpace(cp)) {
                    buffer.advances[target] += wordSpacing;
                }
                if (autospace) {
                    int nextStart = clusterEnd < buffer.size ? buffer.clusters[clusterEnd] : end;
                    if (nextStart < rowEnd && (flags[nextStart] & ParagraphLayout.HARD) == 0
                            && CjkTypography.needsAutospace(cp, text.codePointAt(nextStart))) {
                        buffer.advances[target] += autoGap;
                    }
                }
                i = clusterEnd;
            }
        }
        return buffer;
    }

    /// Computes leading and trailing trim adjustments for full-width punctuation inside {@code [rowStart, rowEnd)}.
    static void applySpacingTrim(ParagraphLayout layout, ShapingBuffer buffer, int rowStart, int rowEnd, boolean rtl) {
        var mode = layout.constraints.paragraphFormat().spacingTrim();
        if (mode == TextSpacingTrim.NONE || buffer.size == 0) return;
        var text = layout.text;
        var flags = layout.flags;
        boolean trimStart = mode == TextSpacingTrim.TRIM_START;
        boolean vertical = layout.constraints.writingMode().isVertical();
        for (int i = 0; i < buffer.size; ) {
            int c = buffer.clusters[i];
            int clusterEnd = i + 1;
            while (clusterEnd < buffer.size && buffer.clusters[clusterEnd] == c) clusterEnd++;
            float adv = 0f;
            for (int k = i; k < clusterEnd; k++) adv += buffer.advances[k];
            if (adv > 0f && c >= rowStart && c < rowEnd) {
                int cp = text.codePointAt(c);
                float leadTrim = 0f;
                float trailTrim = 0f;
                if (trimStart && c == rowStart && CjkTypography.isFullwidthOpen(cp)) {
                    leadTrim = 0.5f * adv;
                } else if (c > rowStart) {
                    int prev = layout.previous(c);
                    if (prev >= rowStart && CjkTypography.shouldTrimLeadingAfter(text.codePointAt(prev), cp)) {
                        leadTrim = 0.5f * adv;
                    }
                }
                int nextPos = layout.next(c);
                if (nextPos < rowEnd && (flags[nextPos] & ParagraphLayout.HARD) == 0
                        && CjkTypography.shouldTrimTrailing(cp, text.codePointAt(nextPos))) {
                    trailTrim = 0.5f * adv;
                }
                if (leadTrim != 0f || trailTrim != 0f) {
                    float totalTrim = Math.min(adv, leadTrim + trailTrim);
                    int target = clusterEnd - 1;
                    if (rtl) {
                        target = i;
                        for (int k = i; k < clusterEnd; k++) {
                            if (buffer.advances[k] > 0) {
                                target = k;
                                break;
                            }
                        }
                    }
                    buffer.advances[target] = Math.max(0f, buffer.advances[target] - totalTrim);
                    if (leadTrim != 0f) {
                        for (int k = i; k < clusterEnd; k++) {
                            if (vertical) buffer.yOffset[k] -= leadTrim;
                            else buffer.xOffset[k] -= leadTrim;
                        }
                    }
                }
            }
            i = clusterEnd;
        }
    }
}
