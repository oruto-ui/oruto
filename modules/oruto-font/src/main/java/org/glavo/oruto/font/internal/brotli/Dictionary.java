/* Copyright 2015 Google Inc. All Rights Reserved.

      Distributed under MIT license.
      See org/glavo/oruto/font/BROTLI-LICENSE.txt.
*/

package org.glavo.oruto.font.internal.brotli;

import org.jetbrains.annotations.*;

/// The RFC 7932 dictionary is initialized on the first word reference.
@NotNullByDefault
final class Dictionary {
    @NotNullByDefault
    private static final class Holder {
        static final byte @Unmodifiable [] DATA = read();

        private static byte[] read() {
            try (var stream = Dictionary.class.getResourceAsStream("/org/glavo/oruto/font/brotli-dict.bin")) {
                if (stream == null) throw new IllegalStateException("Missing Brotli dictionary");
                byte[] data = stream.readNBytes(122785);
                if (data.length != 122784) throw new IllegalStateException("Invalid Brotli dictionary");
                return data;
            } catch (java.io.IOException ex) {
                throw new java.io.UncheckedIOException(ex);
            }
        }
    }

    static byte @Unmodifiable [] getData() {
        return Holder.DATA;
    }

    static final int @Unmodifiable [] OFFSETS_BY_LENGTH = {
        0, 0, 0, 0, 0, 4096, 9216, 21504, 35840, 44032, 53248, 63488, 74752, 87040, 93696, 100864,
        104704, 106752, 108928, 113536, 115968, 118528, 119872, 121280, 122016
    };

    static final int @Unmodifiable [] SIZE_BITS_BY_LENGTH = {
        0, 0, 0, 0, 10, 10, 11, 11, 10, 10, 10, 10, 10, 9, 9, 8, 7, 7, 8, 7, 7, 6, 6, 5, 5
    };

    static final int MIN_WORD_LENGTH = 4;

    static final int MAX_WORD_LENGTH = 24;

    static final int MAX_TRANSFORMED_WORD_LENGTH = 5 + MAX_WORD_LENGTH + 8;
}
