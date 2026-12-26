/* Copyright 2015 Google Inc. All Rights Reserved.

      Distributed under MIT license.
      See org/glavo/oruto/font/BROTLI-LICENSE.txt.
*/

package org.glavo.oruto.font.internal.brotli;

import org.jetbrains.annotations.*;

/// API for Brotli decompression.
@NotNullByDefault
public final class Decode {
    private Decode() {}

    private static final int DEFAULT_CODE_LENGTH = 8;
    private static final int CODE_LENGTH_REPEAT_CODE = 16;
    private static final int NUM_LITERAL_CODES = 256;
    private static final int NUM_INSERT_AND_COPY_CODES = 704;
    private static final int NUM_BLOCK_LENGTH_CODES = 26;
    private static final int LITERAL_CONTEXT_BITS = 6;
    private static final int DISTANCE_CONTEXT_BITS = 2;

    private static final int HUFFMAN_TABLE_BITS = 8;
    private static final int HUFFMAN_TABLE_MASK = 0xFF;

    private static final int CODE_LENGTH_CODES = 18;
    private static final int @Unmodifiable [] CODE_LENGTH_CODE_ORDER = {
            1, 2, 3, 4, 0, 5, 17, 6, 16, 7, 8, 9, 10, 11, 12, 13, 14, 15,
    };

    private static final int NUM_DISTANCE_SHORT_CODES = 16;
    private static final int @Unmodifiable [] DISTANCE_SHORT_CODE_INDEX_OFFSET = {
            3, 2, 1, 0, 3, 3, 3, 3, 3, 3, 2, 2, 2, 2, 2, 2
    };

    private static final int @Unmodifiable [] DISTANCE_SHORT_CODE_VALUE_OFFSET = {
            0, 0, 0, 0, -1, 1, -2, 2, -3, 3, -1, 1, -2, 2, -3, 3
    };

    /// Static Huffman code for the code length code lengths.
    private static final int @Unmodifiable [] FIXED_TABLE = {
            0x020000, 0x020004, 0x020003, 0x030002, 0x020000, 0x020004, 0x020003, 0x040001,
            0x020000, 0x020004, 0x020003, 0x030002, 0x020000, 0x020004, 0x020003, 0x040005
    };

    /// Decodes a number in the range [0..255], by reading 1 - 11 bits.
    private static int decodeVarLenUnsignedByte(BitReader br) {
        if (BitReader.readBits(br, 1) != 0) {
            int n = BitReader.readBits(br, 3);
            if (n == 0) {
                return 1;
            } else {
                return BitReader.readBits(br, n) + (1 << n);
            }
        }
        return 0;
    }

    private static void decodeMetaBlockLength(BitReader br, State state) {
        state.inputEnd = BitReader.readBits(br, 1) == 1;
        state.metaBlockLength = 0;
        state.isUncompressed = false;
        state.isMetadata = false;
        if (state.inputEnd && BitReader.readBits(br, 1) != 0) {
            return;
        }
        int sizeNibbles = BitReader.readBits(br, 2) + 4;
        if (sizeNibbles == 7) {
            state.isMetadata = true;
            if (BitReader.readBits(br, 1) != 0) {
                throw new BrotliRuntimeException("Corrupted reserved bit");
            }
            int sizeBytes = BitReader.readBits(br, 2);
            if (sizeBytes == 0) {
                return;
            }
            for (int i = 0; i < sizeBytes; i++) {
                int bits = BitReader.readBits(br, 8);
                if (bits == 0 && i + 1 == sizeBytes && sizeBytes > 1) {
                    throw new BrotliRuntimeException("Exuberant nibble");
                }
                state.metaBlockLength |= bits << (i * 8);
            }
        } else {
            for (int i = 0; i < sizeNibbles; i++) {
                int bits = BitReader.readBits(br, 4);
                if (bits == 0 && i + 1 == sizeNibbles && sizeNibbles > 4) {
                    throw new BrotliRuntimeException("Exuberant nibble");
                }
                state.metaBlockLength |= bits << (i * 4);
            }
        }
        state.metaBlockLength++;
        if (!state.inputEnd && !state.isMetadata) {
            state.isUncompressed = BitReader.readBits(br, 1) == 1;
        }
    }

    /// Decodes the next Huffman code from bit-stream.
    private static int readSymbol(int[] table, int offset, BitReader br) {
        int val = br.peek();
        offset += val & HUFFMAN_TABLE_MASK;
        int bits = table[offset] >> 16;
        int sym = table[offset] & 0xFFFF;
        if (bits <= HUFFMAN_TABLE_BITS) {
            br.advance(bits);
            return sym;
        }
        offset += sym;
        int mask = (1 << bits) - 1;
        offset += (val & mask) >>> HUFFMAN_TABLE_BITS;
        br.advance(((table[offset] >> 16) + HUFFMAN_TABLE_BITS));
        return table[offset] & 0xFFFF;
    }

    private static int readBlockLength(int[] table, int offset, BitReader br) {
        int code = readSymbol(table, offset, br);
        int n = Prefix.BLOCK_LENGTH_N_BITS[code];
        return Prefix.BLOCK_LENGTH_OFFSET[code] + BitReader.readBits(br, n);
    }

    private static int translateShortCodes(int code, int[] ringBuffer, int index) {
        if (code < NUM_DISTANCE_SHORT_CODES) {
            index += DISTANCE_SHORT_CODE_INDEX_OFFSET[code];
            index &= 3;
            return ringBuffer[index] + DISTANCE_SHORT_CODE_VALUE_OFFSET[code];
        }
        return code - NUM_DISTANCE_SHORT_CODES + 1;
    }

    private static void moveToFront(int[] v, int index) {
        int value = v[index];
        for (; index > 0; index--) {
            v[index] = v[index - 1];
        }
        v[0] = value;
    }

    private static void inverseMoveToFrontTransform(byte[] v, int vLen) {
        int[] mtf = new int[256];
        for (int i = 0; i < 256; i++) {
            mtf[i] = i;
        }
        for (int i = 0; i < vLen; i++) {
            int index = v[i] & 0xFF;
            v[i] = (byte) mtf[index];
            if (index != 0) {
                moveToFront(mtf, index);
            }
        }
    }

    private static void readHuffmanCodeLengths(
            int[] codeLengthCodeLengths, int numSymbols, int[] codeLengths, BitReader br) {
        int symbol = 0;
        int prevCodeLen = DEFAULT_CODE_LENGTH;
        int repeat = 0;
        int repeatCodeLen = 0;
        int space = 32768;
        int[] table = new int[32];

        Huffman.buildHuffmanTable(table, 0, 5, codeLengthCodeLengths, CODE_LENGTH_CODES);

        while (symbol < numSymbols && space > 0) {
            int p = br.peek() & 31;
            br.advance(table[p] >> 16);
            int codeLen = table[p] & 0xFFFF;
            if (codeLen < CODE_LENGTH_REPEAT_CODE) {
                repeat = 0;
                codeLengths[symbol++] = codeLen;
                if (codeLen != 0) {
                    prevCodeLen = codeLen;
                    space -= 32768 >> codeLen;
                }
            } else {
                int extraBits = codeLen - 14;
                int newLen = 0;
                if (codeLen == CODE_LENGTH_REPEAT_CODE) {
                    newLen = prevCodeLen;
                }
                if (repeatCodeLen != newLen) {
                    repeat = 0;
                    repeatCodeLen = newLen;
                }
                int oldRepeat = repeat;
                if (repeat > 0) {
                    repeat -= 2;
                    repeat <<= extraBits;
                }
                repeat += BitReader.readBits(br, extraBits) + 3;
                int repeatDelta = repeat - oldRepeat;
                if (symbol + repeatDelta > numSymbols) {
                    throw new BrotliRuntimeException("symbol + repeatDelta > numSymbols");
                }
                for (int i = 0; i < repeatDelta; i++) {
                    codeLengths[symbol++] = repeatCodeLen;
                }
                if (repeatCodeLen != 0) {
                    space -= repeatDelta << (15 - repeatCodeLen);
                }
            }
        }
        if (space != 0) {
            throw new BrotliRuntimeException("Unused space");
        }

    }

    static void readHuffmanCode(int alphabetSize, int[] table, int offset, BitReader br) {
        boolean ok = true;
        int simpleCodeOrSkip;

        int[] codeLengths = new int[alphabetSize];
        simpleCodeOrSkip = BitReader.readBits(br, 2);
        if (simpleCodeOrSkip == 1) { // Read symbols, codes & code lengths directly.
            int maxBitsCounter = alphabetSize - 1;
            int maxBits = 0;
            int[] symbols = new int[4];
            int numSymbols = BitReader.readBits(br, 2) + 1;
            while (maxBitsCounter != 0) {
                maxBitsCounter >>= 1;
                maxBits++;
            }

            for (int i = 0; i < numSymbols; i++) {
                symbols[i] = BitReader.readBits(br, maxBits);
                if (symbols[i] >= alphabetSize) throw new BrotliRuntimeException("Invalid symbol");
                codeLengths[symbols[i]] = 2;
            }
            codeLengths[symbols[0]] = 1;
            switch (numSymbols) {
                case 1:
                    break;
                case 2:
                    ok = symbols[0] != symbols[1];
                    codeLengths[symbols[1]] = 1;
                    break;
                case 3:
                    ok = symbols[0] != symbols[1] && symbols[0] != symbols[2] && symbols[1] != symbols[2];
                    break;
                case 4:
                default:
                    ok = symbols[0] != symbols[1] && symbols[0] != symbols[2] && symbols[0] != symbols[3]
                            && symbols[1] != symbols[2] && symbols[1] != symbols[3] && symbols[2] != symbols[3];
                    if (BitReader.readBits(br, 1) == 1) {
                        codeLengths[symbols[2]] = 3;
                        codeLengths[symbols[3]] = 3;
                    } else {
                        codeLengths[symbols[0]] = 2;
                    }
                    break;
            }
        } else { // Decode Huffman-coded code lengths.
            int[] codeLengthCodeLengths = new int[CODE_LENGTH_CODES];
            int space = 32;
            int numCodes = 0;
            for (int i = simpleCodeOrSkip; i < CODE_LENGTH_CODES && space > 0; i++) {
                int codeLenIdx = CODE_LENGTH_CODE_ORDER[i];
                int p = br.peek() & 15;

                br.advance(FIXED_TABLE[p] >> 16);
                int v = FIXED_TABLE[p] & 0xFFFF;
                codeLengthCodeLengths[codeLenIdx] = v;
                if (v != 0) {
                    space -= (32 >> v);
                    numCodes++;
                }
            }
            if (numCodes != 1 && space != 0) throw new BrotliRuntimeException("Invalid code lengths");
            readHuffmanCodeLengths(codeLengthCodeLengths, alphabetSize, codeLengths, br);
        }
        if (!ok) {
            throw new BrotliRuntimeException("Can't readHuffmanCode");
        }
        Huffman.buildHuffmanTable(table, offset, HUFFMAN_TABLE_BITS, codeLengths, alphabetSize);
    }

    private static int decodeContextMap(int contextMapSize, byte[] contextMap, BitReader br) {
        int numTrees = decodeVarLenUnsignedByte(br) + 1;

        if (numTrees == 1) {
            return numTrees;
        }

        boolean useRleForZeros = BitReader.readBits(br, 1) == 1;
        int maxRunLengthPrefix = 0;
        if (useRleForZeros) {
            maxRunLengthPrefix = BitReader.readBits(br, 4) + 1;
        }
        int[] table = new int[Huffman.HUFFMAN_MAX_TABLE_SIZE];
        readHuffmanCode(numTrees + maxRunLengthPrefix, table, 0, br);
        for (int i = 0; i < contextMapSize; ) {
            int code = readSymbol(table, 0, br);
            if (code == 0) {
                contextMap[i] = 0;
                i++;
            } else if (code <= maxRunLengthPrefix) {
                int reps = (1 << code) + BitReader.readBits(br, code);
                while (reps != 0) {
                    if (i >= contextMapSize) {
                        throw new BrotliRuntimeException("Corrupted context map");
                    }
                    contextMap[i] = 0;
                    i++;
                    reps--;
                }
            } else {
                contextMap[i] = (byte) (code - maxRunLengthPrefix);
                i++;
            }
        }
        if (BitReader.readBits(br, 1) == 1) {
            inverseMoveToFrontTransform(contextMap, contextMapSize);
        }
        return numTrees;
    }

    private static void decodeBlockTypeAndLength(State state, int treeType) {
        final BitReader br = state.br;
        final int[] ringBuffers = state.blockTypeRb;
        final int offset = treeType * 2;
        int blockType = readSymbol(
                state.blockTypeTrees, treeType * Huffman.HUFFMAN_MAX_TABLE_SIZE, br);
        state.blockLength[treeType] = readBlockLength(state.blockLenTrees,
                treeType * Huffman.HUFFMAN_MAX_TABLE_SIZE, br);

        if (blockType == 1) {
            blockType = ringBuffers[offset + 1] + 1;
        } else if (blockType == 0) {
            blockType = ringBuffers[offset];
        } else {
            blockType -= 2;
        }
        if (blockType >= state.numBlockTypes[treeType]) {
            blockType -= state.numBlockTypes[treeType];
        }
        ringBuffers[offset] = ringBuffers[offset + 1];
        ringBuffers[offset + 1] = blockType;
    }

    private static void decodeLiteralBlockSwitch(State state) {
        decodeBlockTypeAndLength(state, 0);
        int literalBlockType = state.blockTypeRb[1];
        state.contextMapSlice = literalBlockType << LITERAL_CONTEXT_BITS;
        int contextMode = state.contextModes[literalBlockType];
        state.contextLookupOffset1 = Context.LOOKUP_OFFSETS[contextMode];
        state.contextLookupOffset2 = Context.LOOKUP_OFFSETS[contextMode + 1];
    }

    private static void decodeCommandBlockSwitch(State state) {
        decodeBlockTypeAndLength(state, 1);
        state.treeCommandOffset = state.hGroup1.trees[state.blockTypeRb[3]];
    }

    private static void decodeDistanceBlockSwitch(State state) {
        decodeBlockTypeAndLength(state, 2);
        state.distContextMapSlice = state.blockTypeRb[5] << DISTANCE_CONTEXT_BITS;
    }

    private static void readMetablockHuffmanCodesAndContextMaps(State state) {
        final BitReader br = state.br;

        for (int i = 0; i < 3; i++) {
            state.numBlockTypes[i] = decodeVarLenUnsignedByte(br) + 1;
            state.blockLength[i] = 1 << 28;
            if (state.numBlockTypes[i] > 1) {
                readHuffmanCode(state.numBlockTypes[i] + 2, state.blockTypeTrees,
                        i * Huffman.HUFFMAN_MAX_TABLE_SIZE, br);
                readHuffmanCode(NUM_BLOCK_LENGTH_CODES, state.blockLenTrees,
                        i * Huffman.HUFFMAN_MAX_TABLE_SIZE, br);
                state.blockLength[i] = readBlockLength(state.blockLenTrees,
                        i * Huffman.HUFFMAN_MAX_TABLE_SIZE, br);
            }
        }

        state.distancePostfixBits = BitReader.readBits(br, 2);
        state.numDirectDistanceCodes =
                NUM_DISTANCE_SHORT_CODES + (BitReader.readBits(br, 4) << state.distancePostfixBits);
        state.distancePostfixMask = (1 << state.distancePostfixBits) - 1;
        int numDistanceCodes = state.numDirectDistanceCodes + (48 << state.distancePostfixBits);

        state.contextModes = new byte[state.numBlockTypes[0]];
        for (int i = 0; i < state.numBlockTypes[0]; i++) {
            state.contextModes[i] = (byte) (BitReader.readBits(br, 2) << 1);
        }

        state.contextMap = new byte[state.numBlockTypes[0] << LITERAL_CONTEXT_BITS];
        int numLiteralTrees = decodeContextMap(state.numBlockTypes[0] << LITERAL_CONTEXT_BITS,
                state.contextMap, br);
        state.distContextMap = new byte[state.numBlockTypes[2] << DISTANCE_CONTEXT_BITS];
        int numDistTrees = decodeContextMap(state.numBlockTypes[2] << DISTANCE_CONTEXT_BITS,
                state.distContextMap, br);

        HuffmanTreeGroup.init(state.hGroup0, NUM_LITERAL_CODES, numLiteralTrees);
        HuffmanTreeGroup.init(state.hGroup1, NUM_INSERT_AND_COPY_CODES, state.numBlockTypes[1]);
        HuffmanTreeGroup.init(state.hGroup2, numDistanceCodes, numDistTrees);

        HuffmanTreeGroup.decode(state.hGroup0, br);
        HuffmanTreeGroup.decode(state.hGroup1, br);
        HuffmanTreeGroup.decode(state.hGroup2, br);

        state.contextMapSlice = 0;
        state.distContextMapSlice = 0;
        state.contextLookupOffset1 = Context.LOOKUP_OFFSETS[state.contextModes[0]];
        state.contextLookupOffset2 = Context.LOOKUP_OFFSETS[state.contextModes[0] + 1];
        state.treeCommandOffset = state.hGroup1.trees[0];

        state.blockTypeRb[0] = state.blockTypeRb[2] = state.blockTypeRb[4] = 1;
        state.blockTypeRb[1] = state.blockTypeRb[3] = state.blockTypeRb[5] = 0;
    }

    /// Uses the bounded output as history. Only the last window minus 16 bytes is addressable.
    public static byte[] decompress(byte[] input, int size) {
        var state = new State(input);
        var br = state.br;
        byte[] output = new byte[size];
        byte[] word = new byte[Dictionary.MAX_TRANSFORMED_WORD_LENGTH];
        int pos = 0;
        while (!state.inputEnd) {
            decodeMetaBlockLength(br, state);
            if (state.isMetadata) {
                br.align();
                br.skip(state.metaBlockLength);
                continue;
            }
            if (state.metaBlockLength == 0) continue;
            if (state.metaBlockLength > size - pos) throw new BrotliRuntimeException("Output overflow");
            int end = pos + state.metaBlockLength;
            if (state.isUncompressed) {
                br.align();
                br.copy(output, pos, state.metaBlockLength);
                pos = end;
                continue;
            }
            readMetablockHuffmanCodesAndContextMaps(state);
            while (pos < end) {
                if (state.blockLength[1] == 0) decodeCommandBlockSwitch(state);
                state.blockLength[1]--;
                int cmd = readSymbol(state.hGroup1.codes, state.treeCommandOffset, br);
                int range = cmd < 128 ? cmd >>> 6 : (cmd >>> 6) - 2;
                int insert = Prefix.INSERT_RANGE_LUT[range] + ((cmd >>> 3) & 7);
                int copy = Prefix.COPY_RANGE_LUT[range] + (cmd & 7);
                int literals = Prefix.INSERT_LENGTH_OFFSET[insert] + BitReader.readBits(br, Prefix.INSERT_LENGTH_N_BITS[insert]);
                int length = Prefix.COPY_LENGTH_OFFSET[copy] + BitReader.readBits(br, Prefix.COPY_LENGTH_N_BITS[copy]);
                if (literals > end - pos) throw new BrotliRuntimeException("Literal overflow");
                for (int i = 0; i < literals; i++) {
                    if (state.blockLength[0] == 0) decodeLiteralBlockSwitch(state);
                    state.blockLength[0]--;
                    int a = pos == 0 ? 0 : output[pos - 1] & 255;
                    int b = pos < 2 ? 0 : output[pos - 2] & 255;
                    int context = Context.LOOKUP[state.contextLookupOffset1 + a] | Context.LOOKUP[state.contextLookupOffset2 + b];
                    int tree = state.contextMap[state.contextMapSlice + context] & 255;
                    output[pos++] = (byte)readSymbol(state.hGroup0.codes, state.hGroup0.trees[tree], br);
                }
                if (pos == end) break;
                int code = cmd < 128 ? 0 : distanceCode(state, length);
                int distance = translateShortCodes(code, state.distRb, state.distRbIdx);
                if (distance <= 0) throw new BrotliRuntimeException("Invalid distance");
                int limit = Math.min(pos, state.maxBackwardDistance);
                if (distance > limit) {
                    if (length < Dictionary.MIN_WORD_LENGTH || length > Dictionary.MAX_WORD_LENGTH)
                        throw new BrotliRuntimeException("Invalid dictionary length");
                    int id = distance - limit - 1;
                    int shift = Dictionary.SIZE_BITS_BY_LENGTH[length];
                    int offset = Dictionary.OFFSETS_BY_LENGTH[length] + (id & ((1 << shift) - 1)) * length;
                    int transform = id >>> shift;
                    if (transform >= Transform.TRANSFORMS.length) throw new BrotliRuntimeException("Invalid transform");
                    int actual = Transform.transformDictionaryWord(word, 0, Dictionary.getData(), offset, length,
                            Transform.TRANSFORMS[transform]);
                    if (actual > end - pos) throw new BrotliRuntimeException("Dictionary overflow");
                    System.arraycopy(word, 0, output, pos, actual);
                    pos += actual;
                } else {
                    if (length > end - pos) throw new BrotliRuntimeException("Copy overflow");
                    if (code != 0) state.distRb[state.distRbIdx++ & 3] = distance;
                    for (int i = 0; i < length; i++, pos++) output[pos] = output[pos - distance];
                }
            }
        }
        br.align();
        if (pos != size || !br.finished()) throw new BrotliRuntimeException("Unexpected stream length");
        return output;
    }

    /// Restores postfix and extra bits before consulting the short-distance ring.
    private static int distanceCode(State s, int length) {
        if (s.blockLength[2] == 0) decodeDistanceBlockSwitch(s);
        s.blockLength[2]--;
        int tree = s.distContextMap[s.distContextMapSlice + Math.min(3, length - 2)] & 255;
        int code = readSymbol(s.hGroup2.codes, s.hGroup2.trees[tree], s.br);
        if (code < s.numDirectDistanceCodes) return code;
        code -= s.numDirectDistanceCodes;
        int postfix = code & s.distancePostfixMask;
        code >>>= s.distancePostfixBits;
        int n = (code >>> 1) + 1;
        int offset = ((2 + (code & 1)) << n) - 4;
        return s.numDirectDistanceCodes + postfix + ((offset + BitReader.readBits(s.br, n)) << s.distancePostfixBits);
    }
}
