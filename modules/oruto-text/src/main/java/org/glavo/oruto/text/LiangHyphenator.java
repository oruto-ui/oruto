package org.glavo.oruto.text;

import org.jetbrains.annotations.*;
import java.util.*;

/// Liang pattern trie. Odd winning scores permit breaks, even scores suppress them.
@SuppressWarnings("exports")
@NotNullByDefault
public final class LiangHyphenator implements HyphenationProvider {
    /// A compact English starter vocabulary, replaceable by an application dictionary.
    public static final LiangHyphenator ENGLISH = new LiangHyphenator(
            ".hy1phen1ation. .ty1pog1ra1phy. .in1ter1na1tion1al1iza1tion. .rep1re1sen1ta1tion. "
            + ".com1put1er. .dem1on1stra1tion. .ex1traor1di1nary. .au1to1mat1ic. .dic1tion1ary. "
            + ".char1ac1ter1is1tic. .beau1ti1ful. .ren1der1ing. .par1a1graph. .lan1guage. .op1por1tu1ni1ty. "
            + ".com1plex. .con1 .dis1 .inter1 .trans1 .pre1 .over1 .under1 1ment. 1ness. 1ful. 1less. "
            + "1tion. 1sion. 1able. 1ible. 1ing. 1ical. 1ity. 1iza1tion. 1ously. 1graph 1com1put 1ware.");

    @NotNullByDefault
    private static final class Node {
        final Map<Character, Node> next = new HashMap<>();
        byte[] values = new byte[0];
    }

    private final Node root = new Node();
    private final int left, right;

    /// Compiles space-separated TeX patterns with two and three protected letters.
    public LiangHyphenator(String patterns) { this(patterns, 2, 3); }

    /// Compiles patterns once for concurrent lookups.
    public LiangHyphenator(String patterns, int leftMin, int rightMin) {
        if (leftMin < 0 || rightMin < 0) throw new IllegalArgumentException("Negative minimum");
        left = leftMin;
        right = rightMin;
        for (String pattern : patterns.toLowerCase(Locale.ROOT).split("\\s+")) {
            Node node = root;
            int pos = 0;
            byte[] scores = new byte[pattern.length() + 1];
            for (int i = 0; i < pattern.length(); i++) {
                char c = pattern.charAt(i);
                if (c >= '0' && c <= '9') scores[pos] = (byte)(c - '0');
                else {
                    node = node.next.computeIfAbsent(c, ignored -> new Node());
                    pos++;
                }
            }
            int len = pos + 1;
            if (node.values.length < len) node.values = Arrays.copyOf(node.values, len);
            for (int i = 0; i < len; i++) {
                node.values[i] = (byte) Math.max(node.values[i], scores[i]);
            }
        }
    }

    @Override public int @Unmodifiable [] hyphenationPoints(CharSequence word, Locale locale) {
        String text = "." + word + ".";
        byte[] scores = new byte[text.length() + 1];
        for (int i = 0; i < text.length(); i++) {
            Node node = root;
            for (int j = i; j < text.length(); j++) {
                var child = node.next.get(Character.toLowerCase(text.charAt(j)));
                if (child == null) break;
                node = child;
                for (int k = 0; k < node.values.length; k++)
                    scores[i + k] = (byte)Math.max(scores[i + k], node.values[k]);
            }
        }
        int[] breaks = new int[word.length()];
        int n = 0;
        for (int p = Math.max(left, 1); p <= word.length() - Math.max(right, 1); p++)
            if ((scores[p + 1] & 1) != 0 && !Character.isLowSurrogate(word.charAt(p))) breaks[n++] = p;
        return Arrays.copyOf(breaks, n);
    }
}
