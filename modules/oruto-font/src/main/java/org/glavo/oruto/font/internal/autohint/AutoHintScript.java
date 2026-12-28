package org.glavo.oruto.font.internal.autohint;

import org.glavo.oruto.font.FontFace;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// FreeType autofit coverage ranges and alignment samples for TrueType light fitting.
@NotNullByDefault
public enum AutoHintScript {
    /// Adlam alignment references.
    ADLAM("adlm", "\ud83a\udd0c\ud83a\udd2e", false,
            new int[]{0x1e900, 0x1e95f},
            new Sample("\ud83a\udd0c\ud83a\udd05\ud83a\udd08\ud83a\udd0f\ud83a\udd14\ud83a\udd1a", Boundary.TOP),
            new Sample("\ud83a\udd02\ud83a\udd16", Boundary.CAPITAL_BOTTOM),
            new Sample("\ud83a\udd2c\ud83a\udd2e\ud83a\udd3b\ud83a\udd3c\ud83a\udd3e", Boundary.X_HEIGHT),
            new Sample("\ud83a\udd24\ud83a\udd28\ud83a\udd29\ud83a\udd2d\ud83a\udd34\ud83a\udd38\ud83a\udd3a\ud83a\udd40", Boundary.SMALL_BOTTOM)),
    /// Arabic alignment references.
    ARABIC("arab", "\u0644\u062d\u0640", false,
            new int[]{0x600, 0x6ff, 0x750, 0x7ff, 0x870, 0x89f, 0x8a0, 0x8ff,
                    0xfb50, 0xfdff, 0xfe70, 0xfeff, 0x10ec0, 0x10eff, 0x1ee00, 0x1eeff},
            new Sample("\u0627\u0625\u0644\u0643\u0637\u0638", Boundary.TOP),
            new Sample("\u062a\u062b\u0637\u0638\u0643", Boundary.BOTTOM),
            new Sample("\u0640", Boundary.NEUTRAL)),
    /// Armenian alignment references.
    ARMENIAN("armn", "\u057d\u054d", false,
            new int[]{0x530, 0x58f, 0xfb13, 0xfb17},
            new Sample("\u0531\u0544\u0552\u054d\u0532\u0533\u0534\u0555", Boundary.TOP),
            new Sample("\u0552\u0548\u0534\u0543\u0547\u054d\u054f\u0555", Boundary.CAPITAL_BOTTOM),
            new Sample("\u0565\u0567\u056b\u0574\u057e\u0586\u0573", Boundary.TOP),
            new Sample("\u0561\u0575\u0582\u057d\u0563\u0577\u0580\u0585", Boundary.X_HEIGHT),
            new Sample("\u0570\u0578\u0573\u0561\u0565\u056e\u057d\u0585", Boundary.SMALL_BOTTOM),
            new Sample("\u0562\u0568\u056b\u056c\u0572\u057a\u0583\u0581", Boundary.BOTTOM)),
    /// Avestan alignment references.
    AVESTAN("avst", "\ud802\udf1a", false,
            new int[]{0x10b00, 0x10b3f},
            new Sample("\ud802\udf00\ud802\udf01\ud802\udf10\ud802\udf1b", Boundary.TOP),
            new Sample("\ud802\udf00\ud802\udf01", Boundary.BOTTOM)),
    /// Bamum alignment references.
    BAMUM("bamu", "\ua6c1\ua6ef", false,
            new int[]{0xa6a0, 0xa6ff, 0x16800, 0x16a3f},
            new Sample("\ua6a7\ua6a8\ua6db\ua6c9\ua6c1\ua6c8\ua6eb\ua6ef", Boundary.TOP),
            new Sample("\ua6ad\ua6b3\ua6b6\ua6ec\ua6a2\ua6bd\ua6ef\ua6f2", Boundary.BOTTOM)),
    /// Bengali alignment references.
    BENGALI("beng", "\u09e6\u09ea", true,
            new int[]{0x980, 0x9ff, 0x11df0, 0x11dff},
            new Sample("\u0987\u099f\u09a0\u09bf\u09c0\u09c8\u09d7", Boundary.TOP),
            new Sample("\u0993\u098f\u09a1\u09a4\u09a8\u09ac\u09b2\u0995", Boundary.TOP),
            new Sample("\u0985\u09a1\u09a4\u09a8\u09ac\u09ad\u09b2\u0995", Boundary.NEUTRAL_HEIGHT),
            new Sample("\u0985\u09a1\u09a4\u09a8\u09ac\u09ad\u09b2\u0995", Boundary.BOTTOM)),
    /// Buhid alignment references.
    BUHID("buhd", "\u174b\u174f", false,
            new int[]{0x1740, 0x175f},
            new Sample("\u1750\u1748", Boundary.TOP),
            new Sample("\u1745\u174a\u174e", Boundary.TOP),
            new Sample("\u1742\u1743\u1749\u174c", Boundary.X_HEIGHT),
            new Sample("\u1740\u1743\u1746\u1749\u174b\u174f\u1751", Boundary.BOTTOM)),
    /// Chakma alignment references.
    CHAKMA("cakm", "\ud804\udd24\ud804\udd09\ud804\udd1b", false,
            new int[]{0x11100, 0x1114f},
            new Sample("\ud804\udd03\ud804\udd05\ud804\udd09\ud804\udd19\ud804\udd17", Boundary.TOP),
            new Sample("\ud804\udd05\ud804\udd1b\ud804\udd1d\ud804\udd17\ud804\udd13", Boundary.BOTTOM),
            new Sample("\ud804\udd16\ud804\udd33\ud804\udd22 \ud804\udd18\ud804\udd33\ud804\udd22 \ud804\udd19\ud804\udd33\ud804\udd22 \ud804\udd24\ud804\udd33\ud804\udd22 \ud804\udd25\ud804\udd33\ud804\udd22", Boundary.BOTTOM)),
    /// Canadian alignment references.
    CANADIAN("cans", "\u144c\u14da", false,
            new int[]{0x1400, 0x167f, 0x18b0, 0x18ff, 0x11ab0, 0x11abf},
            new Sample("\u15dc\u15b4\u1401\u14a3\u146b\u144e\u1511\u15f0", Boundary.TOP),
            new Sample("\u15f6\u15b5\u14a7\u1403\u144c\u148d\u1511\u15e2", Boundary.BOTTOM),
            new Sample("\u14d3\u14d5\u14c0\u14c2\u14c4\u1544\u1546\u1623", Boundary.X_HEIGHT),
            new Sample("\u1543\u14c2\u14c0\u1542\u14d7\u14da\u1546\u1623", Boundary.SMALL_BOTTOM),
            new Sample("\u142a\u1646\u18d8\u1422\u14be\u18d7\u1506", Boundary.TOP),
            new Sample("\u1646\u15ee\u14bb\u141e\u1506\u14a1\u14a2\u14d1", Boundary.BOTTOM)),
    /// Carian alignment references.
    CARIAN("cari", "\ud800\udeab\ud800\udec9", false,
            new int[]{0x102a0, 0x102df},
            new Sample("\ud800\udea7\ud800\udeab\ud800\udeac\ud800\udead\ud800\udeb1\ud800\udeba\ud800\udebc\ud800\udebf", Boundary.TOP),
            new Sample("\ud800\udea3\ud800\udea7\ud800\udeb7\ud800\udec0\ud800\udeab\ud800\udeb8\ud800\udec9", Boundary.BOTTOM)),
    /// Cherokee alignment references.
    CHEROKEE("cher", "\u13a4\u13c5\uab95", false,
            new int[]{0x13a0, 0x13ff, 0xab70, 0xabbf},
            new Sample("\u13c6\u13bb\u13ac\u13c3\u13a4\u13e3\u13a6\u13d5", Boundary.TOP),
            new Sample("\u13c6\u13bb\u13ac\u13c3\u13a4\u13e3\u13a6\u13d5", Boundary.BOTTOM),
            new Sample("\uab92\uaba4\uabb6\uab74\uab7e\uab97\uab9d\uabbf", Boundary.TOP),
            new Sample("\uab96\uab7c\uab93\uaba0\uabb3\uab76\uaba5\uabbb", Boundary.X_HEIGHT),
            new Sample("\uab96\uab7c\uab93\uaba0\uabb3\uab76\uaba5\uabbb", Boundary.BOTTOM),
            new Sample("\u13f8\uab90\uab79\uab7b", Boundary.BOTTOM)),
    /// Coptic alignment references.
    COPTIC("copt", "\u2c9e\u2c9f", false,
            new int[]{0x2c80, 0x2cff},
            new Sample("\u2c8c\u2c8e\u2ca0\u2cde\u2c9e\u2c90\u2ca4\u2cca", Boundary.TOP),
            new Sample("\u2cd0\u2cd8\u2cde\u2c8e\u2c9e\u2c90\u2cdc\u2cb0", Boundary.CAPITAL_BOTTOM),
            new Sample("\u2c8d\u2c8f\u2ca1\u2cdf\u2c9f\u2c91\u2ca5\u2ccb", Boundary.X_HEIGHT),
            new Sample("\u2cd1\u2cd9\u2cdf\u2c8f\u2c9f\u2c91\u2cdd\u2cd2", Boundary.SMALL_BOTTOM)),
    /// Cypriot alignment references.
    CYPRIOT("cprt", "\ud802\udc05\ud802\udc23", false,
            new int[]{0x10800, 0x1083f},
            new Sample("\ud802\udc0d\ud802\udc19\ud802\udc33\ud802\udc31\ud802\udc05\ud802\udc13\ud802\udc23\ud802\udc26", Boundary.TOP),
            new Sample("\ud802\udc03\ud802\udc0a\ud802\udc1b\ud802\udc23\ud802\udc33\ud802\udc35\ud802\udc10", Boundary.BOTTOM),
            new Sample("\ud802\udc08\ud802\udc0f\ud802\udc16", Boundary.TOP),
            new Sample("\ud802\udc08\ud802\udc0f\ud802\udc16", Boundary.BOTTOM)),
    /// Cyrillic alignment references.
    CYRILLIC("cyrl", "\u043e\u041e", false,
            new int[]{0x400, 0x4ff, 0x500, 0x52f, 0x2de0, 0x2dff, 0xa640, 0xa69f,
                    0x1c80, 0x1c8f, 0x1e030, 0x1e08f},
            new Sample("\u0411\u0412\u0415\u041f\u0417\u041e\u0421\u042d", Boundary.TOP),
            new Sample("\u0411\u0412\u0415\u0428\u0417\u041e\u0421\u042d", Boundary.CAPITAL_BOTTOM),
            new Sample("\u0445\u043f\u043d\u0448\u0435\u0437\u043e\u0441", Boundary.X_HEIGHT),
            new Sample("\u0445\u043f\u043d\u0448\u0435\u0437\u043e\u0441", Boundary.BOTTOM),
            new Sample("\u0440\u0443\u0444", Boundary.BOTTOM)),
    /// Devanagari alignment references.
    DEVANAGARI("deva", "\u0920\u0935\u091f", true,
            new int[]{0x900, 0x93b, 0x93d, 0x950, 0x953, 0x963, 0x966, 0x97f,
                    0x20b9, 0x20b9, 0xa8e0, 0xa8ff, 0x11b00, 0x11b5f},
            new Sample("\u0908\u0910\u0913\u0914\u093f\u0940\u094b\u094c", Boundary.TOP),
            new Sample("\u0915\u092e\u0905\u0906\u0925\u0927\u092d\u0936", Boundary.TOP),
            new Sample("\u0915\u0928\u092e\u0909\u091b\u091f\u0920\u0921", Boundary.NEUTRAL_HEIGHT),
            new Sample("\u0915\u0928\u092e\u0909\u091b\u091f\u0920\u0921", Boundary.BOTTOM),
            new Sample("\u0941\u0943", Boundary.BOTTOM)),
    /// Deseret alignment references.
    DESERET("dsrt", "\ud801\udc04\ud801\udc2c", false,
            new int[]{0x10400, 0x1044f},
            new Sample("\ud801\udc02\ud801\udc04\ud801\udc0b\ud801\udc17\ud801\udc11", Boundary.TOP),
            new Sample("\ud801\udc00\ud801\udc02\ud801\udc04\ud801\udc17\ud801\udc1b", Boundary.CAPITAL_BOTTOM),
            new Sample("\ud801\udc2a\ud801\udc2c\ud801\udc33\ud801\udc3f\ud801\udc39", Boundary.X_HEIGHT),
            new Sample("\ud801\udc28\ud801\udc2a\ud801\udc2c\ud801\udc3f\ud801\udc43", Boundary.SMALL_BOTTOM)),
    /// Ethiopic alignment references.
    ETHIOPIC("ethi", "\u12d0", false,
            new int[]{0x1200, 0x137f, 0x1380, 0x139f, 0x2d80, 0x2ddf, 0xab00, 0xab2f,
                    0x1e7e0, 0x1e7ff},
            new Sample("\u1200\u1203\u12d8\u1350\u121b\u1260\u12cb\u12d0", Boundary.TOP),
            new Sample("\u1208\u1210\u1260\u12d8\u1200\u122a\u12d0\u1328", Boundary.BOTTOM)),
    /// Georgian alignment references.
    GEORGIAN("geor", "\u10d8\u10d4\u10d0\u1cbf", false,
            new int[]{0x10d0, 0x10ff, 0x1c90, 0x1cbf},
            new Sample("\u10d2\u10d3\u10d4\u10d5\u10d7\u10d8\u10dd\u10e6", Boundary.X_HEIGHT),
            new Sample("\u10d0\u10d6\u10db\u10e1\u10e8\u10eb\u10ee\u10de", Boundary.BOTTOM),
            new Sample("\u10e1\u10ee\u10e5\u10d6\u10db\u10e8\u10e9\u10ec", Boundary.TOP),
            new Sample("\u10d4\u10d5\u10df\u10e2\u10e3\u10e4\u10e5\u10e7", Boundary.BOTTOM),
            new Sample("\u1c9c\u1c9f\u1cb3\u1cb8\u1c92\u1c94\u1c9d\u1cb4", Boundary.TOP),
            new Sample("\u1c98\u1cb2\u1c9d\u1ca9\u1c9b\u1ca8\u1caf\u1cbd", Boundary.BOTTOM)),
    /// Khutsuri alignment references.
    KHUTSURI("geok", "\u10b6\u10b1\u2d19", false,
            new int[]{0x10a0, 0x10cd, 0x2d00, 0x2d2d},
            new Sample("\u10b1\u10a7\u10b9\u10bc\u10a4\u10a5\u10b3\u10ba", Boundary.TOP),
            new Sample("\u10a4\u10a5\u10a7\u10a8\u10a6\u10b1\u10aa\u10ab", Boundary.BOTTOM),
            new Sample("\u2d01\u2d17\u2d02\u2d04\u2d05\u2d07\u2d14\u2d16", Boundary.X_HEIGHT),
            new Sample("\u2d08\u2d0c\u2d16\u2d0e\u2d03\u2d06\u2d0b\u2d22", Boundary.BOTTOM),
            new Sample("\u2d10\u2d11\u2d13\u2d15\u2d19\u2d1b\u2d21\u2d23", Boundary.TOP),
            new Sample("\u2d04\u2d05\u2d14\u2d15\u2d01\u2d02\u2d18\u2d1d", Boundary.BOTTOM)),
    /// Glagolitic alignment references.
    GLAGOLITIC("glag", "\u2c15\u2c45", false,
            new int[]{0x2c00, 0x2c5f, 0x1e000, 0x1e02f},
            new Sample("\u2c05\u2c14\u2c2a\u2c04\u2c02\u2c0a\u2c2b\u2c0b", Boundary.TOP),
            new Sample("\u2c05\u2c04\u2c02\u2c2a\u2c1e\u2c21\u2c0a\u2c14", Boundary.CAPITAL_BOTTOM),
            new Sample("\u2c35\u2c44\u2c5a\u2c34\u2c32\u2c3a\u2c5b\u2c3b", Boundary.X_HEIGHT),
            new Sample("\u2c35\u2c34\u2c32\u2c5a\u2c4e\u2c51\u2c3a\u2c44", Boundary.SMALL_BOTTOM)),
    /// Gothic alignment references.
    GOTHIC("goth", "\ud800\udf34\ud800\udf3e\ud800\udf43", true,
            new int[]{0x10330, 0x1034f},
            new Sample("\ud800\udf32\ud800\udf36\ud800\udf40\ud800\udf44\ud800\udf34\ud800\udf43\ud800\udf48\ud800\udf3e", Boundary.TOP),
            new Sample("\ud800\udf36\ud800\udf34\ud800\udf43\ud800\udf48", Boundary.BOTTOM)),
    /// Greek alignment references.
    GREEK("grek", "\u03bf\u039f", false,
            new int[]{0x370, 0x3ff, 0x1f00, 0x1fff},
            new Sample("\u0393\u0392\u0395\u0396\u0398\u039f\u03a9", Boundary.TOP),
            new Sample("\u0392\u0394\u0396\u039e\u0398\u039f", Boundary.CAPITAL_BOTTOM),
            new Sample("\u03b2\u03b8\u03b4\u03b6\u03bb\u03be", Boundary.TOP),
            new Sample("\u03b1\u03b5\u03b9\u03bf\u03c0\u03c3\u03c4\u03c9", Boundary.X_HEIGHT),
            new Sample("\u03b1\u03b5\u03b9\u03bf\u03c0\u03c3\u03c4\u03c9", Boundary.BOTTOM),
            new Sample("\u03b2\u03b3\u03b7\u03bc\u03c1\u03c6\u03c7\u03c8", Boundary.BOTTOM)),
    /// Gujarati alignment references.
    GUJARATI("gujr", "\u0a9f\u0ae6", false,
            new int[]{0xa80, 0xaff},
            new Sample("\u0aa4\u0aa8\u0a8b\u0a8c\u0a9b\u0a9f\u0ab0\u0ae6", Boundary.X_HEIGHT),
            new Sample("\u0a96\u0a97\u0a98\u0a9e\u0a87\u0a88\u0aa0\u0a9c", Boundary.BOTTOM),
            new Sample("\u0a88 \u0a8a \u0abf \u0ac0 \u0ab2\u0ac0 \u0ab6\u0acd\u0a9a\u0abf \u0a9c\u0abf \u0ab8\u0ac0", Boundary.TOP),
            new Sample("\u0ac1 \u0ac3 \u0ac4 \u0a96\u0ac1 \u0a9b\u0ac3 \u0a9b\u0ac4", Boundary.BOTTOM),
            new Sample("\u0ae6\u0ae7\u0ae8\u0ae9\u0aed", Boundary.TOP)),
    /// Gurmukhi alignment references.
    GURMUKHI("guru", "\u0a20\u0a30\u0a66", true,
            new int[]{0xa00, 0xa7f},
            new Sample("\u0a07\u0a08\u0a09\u0a0f\u0a13\u0a73\u0a3f\u0a40", Boundary.TOP),
            new Sample("\u0a15\u0a17\u0a19\u0a1a\u0a1c\u0a24\u0a27\u0a38", Boundary.TOP),
            new Sample("\u0a15\u0a17\u0a19\u0a1a\u0a1c\u0a24\u0a27\u0a38", Boundary.NEUTRAL_HEIGHT),
            new Sample("\u0a05\u0a0f\u0a13\u0a17\u0a1c\u0a20\u0a30\u0a38", Boundary.BOTTOM),
            new Sample("\u0a66\u0a67\u0a68\u0a69\u0a6d", Boundary.TOP)),
    /// Hebrew alignment references.
    HEBREW("hebr", "\u05dd", false,
            new int[]{0x590, 0x5ff, 0xfb1d, 0xfb4f},
            new Sample("\u05d1\u05d3\u05d4\u05d7\u05da\u05db\u05dd\u05e1", Boundary.TOP),
            new Sample("\u05d1\u05d8\u05db\u05dd\u05e1\u05e6", Boundary.BOTTOM),
            new Sample("\u05e7\u05da\u05df\u05e3\u05e5", Boundary.BOTTOM)),
    /// Kayah li alignment references.
    KAYAH_LI("kali", "\ua90d\ua900", false,
            new int[]{0xa900, 0xa92f},
            new Sample("\ua905\ua90f\ua901\ua90b\ua900\ua90d", Boundary.X_HEIGHT),
            new Sample("\ua908\ua918\ua900\ua90d\ua922", Boundary.BOTTOM),
            new Sample("\ua916\ua921", Boundary.TOP),
            new Sample("\ua911\ua91c\ua91e", Boundary.BOTTOM),
            new Sample("\ua911\ua92c \ua91c\ua92d \ua914\ua92c", Boundary.BOTTOM)),
    /// Khmer alignment references.
    KHMER("khmr", "\u17e0", false,
            new int[]{0x1780, 0x17ff},
            new Sample("\u1781\u1791\u1793\u17a7\u17a9\u17b6", Boundary.X_HEIGHT),
            new Sample("\u1780\u17d2\u1780 \u1780\u17d2\u1781 \u1780\u17d2\u1782 \u1780\u17d2\u1790", Boundary.TOP),
            new Sample("\u1781\u1783\u1785\u178b\u1794\u1798\u1799\u17b2", Boundary.BOTTOM),
            new Sample("\u178f\u17d2\u179a \u179a\u17c0 \u17b2\u17d2\u1799 \u17a2\u17bf", Boundary.BOTTOM),
            new Sample("\u1793\u17d2\u178f\u17d2\u179a\u17c3 \u1784\u17d2\u1781\u17d2\u1799 \u1780\u17d2\u1794\u17c0 \u1785\u17d2\u179a\u17c0 \u1793\u17d2\u178f\u17bf \u179b\u17d2\u1794\u17bf", Boundary.BOTTOM)),
    /// Khmer symbols alignment references.
    KHMER_SYMBOLS("khms", "\u19e1\u19ea", false,
            new int[]{0x19e0, 0x19ff},
            new Sample("\u19e0\u19e1", Boundary.X_HEIGHT),
            new Sample("\u19f6\u19f9", Boundary.BOTTOM)),
    /// Kannada alignment references.
    KANNADA("knda", "\u0ce6\u0cac", false,
            new int[]{0xc80, 0xcff},
            new Sample("\u0c87 \u0c8a \u0c90 \u0ca3 \u0cb8\u0cbe \u0ca8\u0cbe \u0ca6\u0cbe \u0cb0\u0cbe", Boundary.TOP),
            new Sample("\u0c85\u0c89\u0c8e\u0cb2\u0ce6\u0ce8\u0cec\u0ced", Boundary.BOTTOM)),
    /// Lao alignment references.
    LAO("lao ", "\u0ed0", false,
            new int[]{0xe80, 0xeff},
            new Sample("\u0eb2\u0e94\u0ead\u0ea1\u0ea5\u0ea7\u0ea3\u0e87", Boundary.X_HEIGHT),
            new Sample("\u0eb2\u0ead\u0e9a\u0e8d\u0ea3\u0eae\u0ea7\u0ea2", Boundary.BOTTOM),
            new Sample("\u0e9b\u0ea2\u0e9f\u0e9d", Boundary.TOP),
            new Sample("\u0ec2\u0ec4\u0ec3", Boundary.TOP),
            new Sample("\u0e87\u0e8a\u0e96\u0ebd\u0ec6\u0eaf", Boundary.BOTTOM)),
    /// Latin alignment references.
    LATIN("latn", "oO0", false,
            new int[]{0x20, 0x7f, 0xa0, 0xa9, 0xab, 0xb1, 0xb4, 0xb8,
                    0xbb, 0xff, 0x100, 0x17f, 0x180, 0x24f, 0x250, 0x2af,
                    0x2b9, 0x2df, 0x2e5, 0x2ff, 0x300, 0x36f, 0x1ab0, 0x1abe,
                    0x1d00, 0x1d2b, 0x1d6b, 0x1d77, 0x1d79, 0x1d7f, 0x1d80, 0x1d9a,
                    0x1dc0, 0x1dff, 0x1e00, 0x1eff, 0x2000, 0x206f, 0x20a0, 0x20b8,
                    0x20ba, 0x20cf, 0x2150, 0x218f, 0x2c60, 0x2c7b, 0x2c7e, 0x2c7f,
                    0x2e00, 0x2e7f, 0xa720, 0xa76f, 0xa771, 0xa7f0, 0xa7f2, 0xa7f7,
                    0xa7fa, 0xa7ff, 0xab30, 0xab5b, 0xab60, 0xab68, 0xab6a, 0xab6f,
                    0xfb00, 0xfb06, 0x1d400, 0x1d7ff, 0x1df00, 0x1dfcc},
            new Sample("THEZOCQS", Boundary.TOP),
            new Sample("HEZLOCUS", Boundary.CAPITAL_BOTTOM),
            new Sample("fijkdbh", Boundary.TOP),
            new Sample("uvxzoesc", Boundary.X_HEIGHT),
            new Sample("nrxzoesc", Boundary.SMALL_BOTTOM),
            new Sample("pqgjy", Boundary.BOTTOM)),
    /// Subscript alignment references.
    SUBSCRIPT("latb", "\u2092\u2080", false,
            new int[]{0x1d62, 0x1d6a, 0x2080, 0x209c, 0x2c7c, 0x2c7c},
            new Sample("\u2080\u2083\u2085\u2087\u2088", Boundary.TOP),
            new Sample("\u2080\u2081\u2082\u2083\u2088", Boundary.CAPITAL_BOTTOM),
            new Sample("\u1d62\u2c7c\u2095\u2096\u2097", Boundary.TOP),
            new Sample("\u2090\u2091\u2092\u2093\u2099\u209b\u1d65\u1d64\u1d63", Boundary.X_HEIGHT),
            new Sample("\u2090\u2091\u2092\u2093\u2099\u209b\u1d65\u1d64\u1d63", Boundary.BOTTOM),
            new Sample("\u1d66\u1d67\u1d68\u1d69\u209a", Boundary.BOTTOM)),
    /// Superscript alignment references.
    SUPERSCRIPT("latp", "\u1d52\u1d3c\u2070", false,
            new int[]{0xaa, 0xaa, 0xb2, 0xb3, 0xb9, 0xba, 0x2b0, 0x2b8,
                    0x2e0, 0x2e4, 0x1d2c, 0x1d61, 0x1d78, 0x1d78, 0x1d9b, 0x1dbf,
                    0x2070, 0x207f, 0x2c7d, 0x2c7d, 0xa770, 0xa770, 0xa7f1, 0xa7f1,
                    0xa7f8, 0xa7f9, 0xab5c, 0xab5f, 0xab69, 0xab69, 0x10780, 0x107bf,
                    0x1dfcd, 0x1dfff},
            new Sample("\u2070\u00b3\u2075\u2077\u1d40\u1d34\u1d31\u1d3c", Boundary.TOP),
            new Sample("\u2070\u00b9\u00b2\u00b3\u1d31\u1d38\u1d3c\u1d41", Boundary.CAPITAL_BOTTOM),
            new Sample("\u1d47\u1d48\u1d4f\u02b0\u02b2\u1da0\u2071", Boundary.TOP),
            new Sample("\u1d49\u1d52\u02b3\u02e2\u02e3\u1d9c\u1dbb", Boundary.X_HEIGHT),
            new Sample("\u1d49\u1d52\u02b3\u02e2\u02e3\u1d9c\u1dbb", Boundary.BOTTOM),
            new Sample("\u1d56\u02b8\u1d4d", Boundary.BOTTOM)),
    /// Lisu alignment references.
    LISU("lisu", "\ua4f3", false,
            new int[]{0xa4d0, 0xa4ff, 0x11fb0, 0x11fbf},
            new Sample("\ua4e1\ua4e7\ua4f1\ua4f6\ua4e9\ua4da\ua4f5\ua4f3", Boundary.TOP),
            new Sample("\ua4d5\ua4dc\ua4de\ua4e1\ua4db\ua4e2\ua4f3\ua4f4", Boundary.BOTTOM)),
    /// Malayalam alignment references.
    MALAYALAM("mlym", "\u0d20\u0d31", false,
            new int[]{0xd00, 0xd7f},
            new Sample("\u0d12 \u0d1f \u0d20 \u0d31 \u0d1a \u0d2a \u0d1a\u0d4d\u0d1a \u0d2a\u0d4d\u0d2a", Boundary.TOP),
            new Sample("\u0d1f\u0d20\u0d27\u0d36\u0d18\u0d1a\u0d25\u0d32", Boundary.BOTTOM)),
    /// Medefaidrin alignment references.
    MEDEFAIDRIN("medf", "\ud81b\ude61\ud81b\ude5b\ud81b\ude6f", false,
            new int[]{0x16e40, 0x16e9f},
            new Sample("\ud81b\ude40\ud81b\ude41\ud81b\ude42\ud81b\ude43\ud81b\ude4f\ud81b\ude5a\ud81b\ude5f", Boundary.TOP),
            new Sample("\ud81b\ude40\ud81b\ude41\ud81b\ude42\ud81b\ude43\ud81b\ude4f\ud81b\ude5a\ud81b\ude52\ud81b\ude53", Boundary.CAPITAL_BOTTOM),
            new Sample("\ud81b\ude64\ud81b\ude6c\ud81b\ude67\ud81b\ude74\ud81b\ude76\ud81b\ude7e", Boundary.TOP),
            new Sample("\ud81b\ude60\ud81b\ude61\ud81b\ude62\ud81b\ude79\ud81b\ude73\ud81b\ude6e", Boundary.X_HEIGHT),
            new Sample("\ud81b\ude60\ud81b\ude61\ud81b\ude62\ud81b\ude73\ud81b\ude6d\ud81b\ude7d", Boundary.SMALL_BOTTOM),
            new Sample("\ud81b\ude65\ud81b\ude68\ud81b\ude69", Boundary.BOTTOM),
            new Sample("\ud81b\ude80\ud81b\ude85\ud81b\ude88\ud81b\ude84\ud81b\ude8d", Boundary.TOP)),
    /// Mongolian alignment references.
    MONGOLIAN("mong", "\u1842\u182a", true,
            new int[]{0x1800, 0x18af, 0x11660, 0x1167f},
            new Sample("\u1833 \u1834 \u1836 \u183d \u1842 \u184a \u200d\u1861\u200d \u200d\u1873\u200d", Boundary.TOP),
            new Sample("\u1843", Boundary.BOTTOM)),
    /// Myanmar alignment references.
    MYANMAR("mymr", "\u101d\u1004\u1002", false,
            new int[]{0x1000, 0x109f, 0xa9e0, 0xa9ff, 0xaa60, 0xaa7f, 0x116d0, 0x116ff},
            new Sample("\u1001\u1002\u1004\u1012\u101d\u1065\u104a\u104b", Boundary.X_HEIGHT),
            new Sample("\u1004\u100e\u1012\u1015\u1017\u101d\u104a\u104b", Boundary.BOTTOM),
            new Sample("\u1029\u103c\u104d\u104f\u1046\u102b\u102d", Boundary.TOP),
            new Sample("\u1009\u100a\u1025\u1029\u1028\u1042\u1045\u1049", Boundary.BOTTOM)),
    /// Nko alignment references.
    NKO("nkoo", "\u07cb\u07c0", false,
            new int[]{0x7c0, 0x7ff},
            new Sample("\u07d0\u07c9\u07d2\u07df\u07d6\u07dc\u07e0\u07e5", Boundary.TOP),
            new Sample("\u07c0\u07d8\u07e1\u07e0\u07e5", Boundary.BOTTOM),
            new Sample("\u07cf\u07db\u07cb", Boundary.X_HEIGHT),
            new Sample("\u07ce\u07cf\u07db\u07cb", Boundary.SMALL_BOTTOM)),
    /// Ol chiki alignment references.
    OL_CHIKI("olck", "\u1c5b", false,
            new int[]{0x1c50, 0x1c7f},
            new Sample("\u1c5b\u1c5c\u1c5d\u1c61\u1c62\u1c65", Boundary.TOP),
            new Sample("\u1c5b\u1c5c\u1c5d\u1c61\u1c62\u1c65", Boundary.BOTTOM)),
    /// Old turkic alignment references.
    OLD_TURKIC("orkh", "\ud803\udc17", false,
            new int[]{0x10c00, 0x10c4f},
            new Sample("\ud803\udc17\ud803\udc18\ud803\udc27", Boundary.TOP),
            new Sample("\ud803\udc09\ud803\udc17\ud803\udc26\ud803\udc27", Boundary.BOTTOM)),
    /// Osage alignment references.
    OSAGE("osge", "\ud801\udcc2\ud801\udcea", false,
            new int[]{0x104b0, 0x104ff},
            new Sample("\ud801\udcbe\ud801\udccd\ud801\udcd2\ud801\udcd3\ud801\udcbb\ud801\udcc2\ud801\udcb5\ud801\udcc6", Boundary.TOP),
            new Sample("\ud801\udcb0\ud801\udccd\ud801\udcc2\ud801\udcbf\ud801\udcce\ud801\udcb9", Boundary.CAPITAL_BOTTOM),
            new Sample("\ud801\udcbc\ud801\udcbd\ud801\udcbe", Boundary.BOTTOM),
            new Sample("\ud801\udcf5\ud801\udcf6\ud801\udcfa\ud801\udcfb\ud801\udcdd\ud801\udce3\ud801\udcea\ud801\udcee", Boundary.X_HEIGHT),
            new Sample("\ud801\udcd8\ud801\udcda\ud801\udce3\ud801\udcf5\ud801\udce1\ud801\udce7\ud801\udcea\ud801\udcf6", Boundary.SMALL_BOTTOM),
            new Sample("\ud801\udce4\ud801\udce6\ud801\udcf8\ud801\udcf9\ud801\udcdb", Boundary.TOP),
            new Sample("\ud801\udce4\ud801\udce5\ud801\udce6", Boundary.BOTTOM)),
    /// Osmanya alignment references.
    OSMANYA("osma", "\ud801\udc86\ud801\udca0", false,
            new int[]{0x10480, 0x104af},
            new Sample("\ud801\udc86\ud801\udc89\ud801\udc90\ud801\udc92\ud801\udc98\ud801\udc9b\ud801\udca0\ud801\udca3", Boundary.TOP),
            new Sample("\ud801\udc80\ud801\udc82\ud801\udc86\ud801\udc88\ud801\udc8a\ud801\udc92\ud801\udca0\ud801\udca9", Boundary.BOTTOM)),
    /// Hanifi rohingya alignment references.
    HANIFI_ROHINGYA("rohg", "\ud803\udd30", false,
            new int[]{0x10d00, 0x10d3f},
            new Sample("\ud803\udd03\ud803\udd00\ud803\udd06\ud803\udd16\ud803\udd15", Boundary.TOP),
            new Sample("\ud803\udd14\ud803\udd16\ud803\udd15\ud803\udd11\ud803\udd10", Boundary.BOTTOM),
            new Sample("\u0640", Boundary.NEUTRAL)),
    /// Saurashtra alignment references.
    SAURASHTRA("saur", "\ua89d\ua8d0", false,
            new int[]{0xa880, 0xa8df},
            new Sample("\ua89c\ua89e\ua8b3\ua882\ua896\ua892\ua89d\ua89b", Boundary.TOP),
            new Sample("\ua882\ua8a8\ua8ba\ua8a4\ua88e", Boundary.BOTTOM)),
    /// Shavian alignment references.
    SHAVIAN("shaw", "\ud801\udc74", false,
            new int[]{0x10450, 0x1047f},
            new Sample("\ud801\udc55\ud801\udc59", Boundary.TOP),
            new Sample("\ud801\udc54\ud801\udc56\ud801\udc57\ud801\udc79\ud801\udc7b", Boundary.BOTTOM),
            new Sample("\ud801\udc5f\ud801\udc63", Boundary.BOTTOM),
            new Sample("\ud801\udc71\ud801\udc72\ud801\udc73\ud801\udc74\ud801\udc78\ud801\udc7a\ud801\udc7c", Boundary.X_HEIGHT),
            new Sample("\ud801\udc74\ud801\udc7b\ud801\udc79", Boundary.SMALL_BOTTOM)),
    /// Sinhala alignment references.
    SINHALA("sinh", "\u0da7", false,
            new int[]{0xd80, 0xdff},
            new Sample("\u0d89\u0d9a\u0d9d\u0db3\u0db4\u0dba\u0dbd\u0dc6", Boundary.TOP),
            new Sample("\u0d91\u0d94\u0d9d\u0da2\u0da7\u0dae\u0db0\u0dbb", Boundary.BOTTOM),
            new Sample("\u0daf \u0db3 \u0d8b \u0dbd \u0dad\u0dd6 \u0dad\u0dd4 \u0db6\u0dd4 \u0daf\u0dd4", Boundary.BOTTOM)),
    /// Sundanese alignment references.
    SUNDANESE("sund", "\u1bb0", false,
            new int[]{0x1b80, 0x1bbf, 0x1cc0, 0x1ccf},
            new Sample("\u1b8b\u1b9e\u1bae\u1bbd\u1bb0\u1b88", Boundary.TOP),
            new Sample("\u1b84\u1b94\u1b95\u1b97\u1bb0\u1b86\u1b88\u1b89", Boundary.BOTTOM),
            new Sample("\u1bbc\u1cc4", Boundary.BOTTOM)),
    /// Tamil alignment references.
    TAMIL("taml", "\u0be6", false,
            new int[]{0xb80, 0xbff, 0x11fc0, 0x11fff},
            new Sample("\u0b89\u0b92\u0b93\u0bb1\u0b88\u0b95\u0b99\u0b9a", Boundary.TOP),
            new Sample("\u0b95\u0b9a\u0bb2\u0bb6\u0b89\u0b99\u0b9f\u0baa", Boundary.BOTTOM)),
    /// Tai viet alignment references.
    TAI_VIET("tavt", "\uaa92\uaaab", false,
            new int[]{0xaa80, 0xaadf},
            new Sample("\uaa86\uaa94\uaa92\uaa96\uaaab", Boundary.TOP),
            new Sample("\uaa89\uaaab\uaaae", Boundary.BOTTOM)),
    /// Telugu alignment references.
    TELUGU("telu", "\u0c66\u0c67", false,
            new int[]{0xc00, 0xc7f},
            new Sample("\u0c07\u0c0c\u0c19\u0c1e\u0c23\u0c31\u0c6f", Boundary.TOP),
            new Sample("\u0c05\u0c15\u0c1a\u0c30\u0c3d\u0c68\u0c6c", Boundary.BOTTOM)),
    /// Tifinagh alignment references.
    TIFINAGH("tfng", "\u2d54", false,
            new int[]{0x2d30, 0x2d7f},
            new Sample("\u2d54\u2d59\u2d5b\u2d5e\u2d35\u2d3c\u2d39\u2d4e", Boundary.TOP),
            new Sample("\u2d54\u2d59\u2d5b\u2d5e\u2d35\u2d3c\u2d39\u2d4e", Boundary.BOTTOM)),
    /// Thai alignment references.
    THAI("thai", "\u0e32\u0e45\u0e50", false,
            new int[]{0xe00, 0xe7f},
            new Sample("\u0e1a\u0e40\u0e41\u0e2d\u0e01\u0e32", Boundary.X_HEIGHT),
            new Sample("\u0e1a\u0e1b\u0e29\u0e2f\u0e2d\u0e22\u0e2e", Boundary.BOTTOM),
            new Sample("\u0e1b\u0e1d\u0e1f", Boundary.TOP),
            new Sample("\u0e42\u0e43\u0e44", Boundary.TOP),
            new Sample("\u0e0e\u0e0f\u0e24\u0e26", Boundary.BOTTOM),
            new Sample("\u0e0d\u0e10", Boundary.BOTTOM),
            new Sample("\u0e50\u0e51\u0e53", Boundary.BOTTOM)),
    /// Vai alignment references.
    VAI("vaii", "\ua613\ua59c\ua5b4", false,
            new int[]{0xa500, 0xa63f},
            new Sample("\ua5cd\ua616\ua619\ua61c\ua59c\ua59d\ua505\ua562", Boundary.TOP),
            new Sample("\ua5cd\ua616\ua619\ua5de\ua505\ua562\ua59c\ua506", Boundary.BOTTOM)),
    /// Scripts using the ideographic stem fitter without Han alignment zones.
    INDIC("orya", "", false, new int[]{0x1900, 0x194f, 0xb00, 0xb7f, 0xa800, 0xa82f, 0xf00, 0xfff}),
    /// Han, kana, Hangul and fallback glyphs without alphabetic coverage.
    CJK("hani", "", false, new int[]{0x1100, 0x11ff, 0x2e80, 0x2eff, 0x2f00, 0x2fdf, 0x2ff0, 0x2fff,
            0x3000, 0x303f, 0x3040, 0x309f, 0x30a0, 0x30ff, 0x3100, 0x312f,
            0x3130, 0x318f, 0x3190, 0x319f, 0x31a0, 0x31bf, 0x31c0, 0x31ef,
            0x31f0, 0x31ff, 0x3300, 0x33ff, 0x3400, 0x4dbf, 0x4dc0, 0x4dff,
            0x4e00, 0x9fff, 0xa960, 0xa97f, 0xac00, 0xd7af, 0xd7b0, 0xd7ff,
            0xf900, 0xfaff, 0xfe10, 0xfe1f, 0xfe30, 0xfe4f, 0xff00, 0xffef,
            0x1aff0, 0x1afff, 0x1b000, 0x1b0ff, 0x1b100, 0x1b12f, 0x1b130, 0x1b16f,
            0x1d300, 0x1d35f, 0x20000, 0x2a6df, 0x2a700, 0x2b73f, 0x2b740, 0x2b81f,
            0x2b820, 0x2ceaf, 0x2ceb0, 0x2ebef, 0x2ebf0, 0x2ee5d, 0x2f800, 0x2fa1f,
            0x30000, 0x3134a, 0x31350, 0x323af, 0x323b0, 0x33479});

    /// Alignment-zone roles in the alphabetic fitter.
    @NotNullByDefault
    public enum Boundary {
        /// Upper alignment.
        TOP,
        /// Lower alignment.
        BOTTOM,
        /// Upper alignment that sets the vertical scale.
        X_HEIGHT,
        /// Baseline of capitals.
        CAPITAL_BOTTOM,
        /// Baseline of lowercase letters.
        SMALL_BOTTOM,
        /// Joining stroke of either orientation.
        NEUTRAL,
        /// Joining stroke that sets the vertical scale.
        NEUTRAL_HEIGHT
    }

    /// Reference characters sharing an alignment boundary.
    @NotNullByDefault
    public record Sample(String text, Boundary boundary) {
        /// Whether this boundary measures a maximum.
        public boolean top() {
            return boundary == Boundary.TOP || adjust();
        }

        /// Whether this boundary determines the scale.
        public boolean adjust() {
            return boundary == Boundary.X_HEIGHT || boundary == Boundary.NEUTRAL_HEIGHT;
        }

        /// Whether either edge direction is accepted.
        public boolean neutral() {
            return boundary == Boundary.NEUTRAL || boundary == Boundary.NEUTRAL_HEIGHT;
        }
    }

    /// Optional alphabetic styles, in FreeType priority order.
    private static final String @Unmodifiable [] FEATURES = {
            "", "c2cp", "c2sc", "ordn", "pcap", "sinf", "smcp", "subs", "sups", "titl"
    };
    /// Stable script indices shared across all sizes and variations.
    static final AutoHintScript @Unmodifiable [] SCRIPTS = values();
    /// Mask for the profile stored below the Unicode scalar.
    public static final int PROFILE_MASK = 1023;
    /// An inferred scalar carries accent adjustments but has no direct non-base classification.
    public static final int INFERRED = 1024;
    /// Maximum number of cached script and feature combinations.
    public static final int PROFILE_COUNT = FEATURES.length * SCRIPTS.length;

    /// Retrieves the writing system of a feature-specific profile.
    public static AutoHintScript script(int profile) {
        return SCRIPTS[profile % SCRIPTS.length];
    }

    /// Returns the optional feature tag or the empty string for the default profile.
    public static String feature(int profile) {
        return FEATURES[profile / SCRIPTS.length];
    }

    /// OpenType script system for reference substitutions.
    public final String tag;
    /// Standard stem candidates, in order of preference.
    public final String standard;
    /// Whether the uppermost stroke is fitted first.
    public final boolean descending;
    /// Reference strings for measuring the alignment zones.
    public final Sample @Unmodifiable [] samples;
    /// Inclusive scalar ranges, in pairs.
    private final int @Unmodifiable [] ranges;

    /// Associates a writing system with its FreeType alignment data.
    AutoHintScript(String tag, String standard, boolean descending, int[] ranges, Sample... samples) {
        this.tag = tag;
        this.standard = standard;
        this.descending = descending;
        this.ranges = ranges;
        this.samples = samples;
    }

    /// Assigns each glyph its script in the low eleven bits and the scalar for mark adjustments above it.
    public static int @Unmodifiable [] classify(FontFace face,
                                                 java.util.function.IntPredicate adjusted) {
        var scripts = SCRIPTS;
        int[] result = new int[face.glyphCount()];
        java.util.Arrays.fill(result, -1);
        var ids = new java.util.ArrayList<Integer>(result.length);
        for (int i = 1; i < result.length; i++) ids.add(i);
        for (var entry : face.unicodeMappingsForGlyphs(ids).entrySet()) {
            int cp = entry.getValue();
            search:
            for (var script : scripts) {
                int[] ranges = script.ranges;
                for (int i = 0; i < ranges.length; i += 2) {
                    if (ranges[i] <= cp && cp <= ranges[i + 1]) {
                        result[entry.getKey()] = cp << 11 | script.ordinal();
                        break search;
                    }
                }
            }
        }
        var substitutions = face.gsub();
        if (substitutions != null) new SubstitutionScripts(substitutions, result, adjusted).assign(face);
        for (int i = 0; i < result.length; i++) if (result[i] < 0) result[i] = CJK.ordinal();
        return result;
    }
}
