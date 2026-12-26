package org.glavo.oruto.text.unicode;

import org.jetbrains.annotations.*;

/// Frequent words and syllable boundaries for scripts without space-delimited words.
@SuppressWarnings("exports")
@NotNullByDefault
public enum BuiltInComplexLineBreakProvider implements ComplexLineBreakProvider {
    INSTANCE;

    /// The longest matching prefix wins, independently of dictionary order.
    private static final String @Unmodifiable [] WORDS = (
            "ภาษา ไทย ประเทศไทย สวัสดี โลก ยินดี ต้อนรับ ขอบคุณ ครับ ค่ะ การ ทดสอบ ข้อความ "
            + "ตัด คำ ไม่มี ช่องว่าง เป็น และ ของ ใน เรา ฉัน คุณ รัก คน สวยงาม ดี มาก เรียน หนังสือ "
            + "ພາສາ ລາວ ສະບາຍດີ ໂລກ ຂອບໃຈ ຂໍ້ຄວາມ ທົດສອບ ປະເທດ ແລະ "
            + "ភាសា ខ្មែរ សួស្តី ពិភពលោក កម្ពុជា ប្រទេស អរគុណ សាកល្បង អត្ថបទ និង ខ្ញុំ "
            + "မြန်မာ ဘာသာ စကား မင်္ဂလာပါ ကမ္ဘာ ကျေးဇူးတင်ပါတယ် စမ်းသပ် စာသား နိုင်ငံ နှင့်").split(" ");

    private static boolean prefix(CharSequence text, int p, String word) {
        if (word.length() > text.length() - p) return false;
        for (int i = 0; i < word.length(); i++) if (text.charAt(p + i) != word.charAt(i)) return false;
        return true;
    }

    /// Vetoes even emergency breaks inside stacks, preposed vowels or dependent marks.
    public static boolean syllableBoundary(CharSequence text, int p) {
        if (p <= 0 || p >= text.length()) return true;
        int a = text.charAt(p - 1), b = text.charAt(p);
        if (a == 0x17d2 || a == 0x1039 || a == 0x200d || a >= 0xe40 && a <= 0xe44
                || a >= 0xec0 && a <= 0xec4) return false;
        if (b == 0xe30 || b == 0xe32 || b == 0xe33 || b == 0xeb0 || b == 0xeb2 || b == 0xeb3
                || b == 0xe46 || b == 0xec6 || b == 0x200d) return false;
        if (p + 1 < text.length() && (text.charAt(p + 1) == 0x103a || text.charAt(p + 1) == 0x1039)) return false;
        return Character.getType(b) != Character.NON_SPACING_MARK && Character.getType(b) != Character.COMBINING_SPACING_MARK;
    }

    @Override public boolean canBreak(CharSequence text, int p) {
        if (!syllableBoundary(text, p)) return false;
        int start = Math.max(0, p - 32);
        while (start < p) {
            int length = 1;
            for (String word : WORDS) if (word.length() > length && prefix(text, start, word)) length = word.length();
            start += length;
        }
        return start == p;
    }
}
