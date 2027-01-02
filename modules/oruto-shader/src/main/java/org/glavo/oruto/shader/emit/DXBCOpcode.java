package org.glavo.oruto.shader.emit;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Direct3D token numbers and explicit operand counts for the emitted SM 5.0 subset.
@NotNullByDefault
enum DXBCOpcode {
    ADD(0, 1, 2), AND(1, 1, 2), BREAKC(3, 0, 1), DISCARD(13, 0, 1), DIV(14, 1, 2),
    DP2(15, 1, 2), DP3(16, 1, 2), DP4(17, 1, 2), ELSE(18), ENDIF(21), ENDLOOP(22),
    EQ(24, 1, 2), EXP(25, 1, 1), FRC(26, 1, 1), FTOI(27, 1, 1), FTOU(28, 1, 1),
    GE(29, 1, 2), IADD(30, 1, 2), IF(31, 0, 1), IEQ(32, 1, 2), IGE(33, 1, 2),
    ILT(34, 1, 2), IMAX(36, 1, 2), IMIN(37, 1, 2), IMUL(38, 2, 2), INE(39, 1, 2),
    INEG(40, 1, 1), ISHL(41, 1, 2), ISHR(42, 1, 2), ITOF(43, 1, 1), LD(45, 1, 2),
    LOG(47, 1, 1), LOOP(48), LT(49, 1, 2), MAD(50, 1, 3), MIN(51, 1, 2), MAX(52, 1, 2),
    MOV(54, 1, 1), MOVC(55, 1, 3), MUL(56, 1, 2), NE(57, 1, 2), NOT(59, 1, 1),
    OR(60, 1, 2), RESINFO(61, 1, 2), RET(62), ROUND_NI(65, 1, 1), ROUND_PI(66, 1, 1),
    ROUND_Z(67, 1, 1), SAMPLE_C_LZ(71, 1, 4), SAMPLE_L(72, 1, 4), SQRT(75, 1, 1), UDIV(78, 2, 2),
    ULT(79, 1, 2), UGE(80, 1, 2), UMAX(83, 1, 2), UMIN(84, 1, 2), USHR(85, 1, 2),
    UTOF(86, 1, 1), XOR(87, 1, 2),
    DCL_RESOURCE(88), DCL_CONSTANT_BUFFER(89), DCL_SAMPLER(90), DCL_INPUT(95), DCL_INPUT_SGV(96),
    DCL_INPUT_PS(98), DCL_INPUT_PS_SIV(100), DCL_OUTPUT(101), DCL_OUTPUT_SIV(103),
    DCL_TEMPS(104), DCL_GLOBAL_FLAGS(106), DERIV_RTX_COARSE(0x7a, 1, 1), DERIV_RTY_COARSE(0x7c, 1, 1),
    DCL_THREAD_GROUP(0x9b), DCL_UNORDERED_ACCESS_VIEW_TYPED(0x9c),
    DCL_UNORDERED_ACCESS_VIEW_STRUCTURED(0x9e), DCL_RESOURCE_STRUCTURED(0xa2),
    STORE_UAV_TYPED(0xa4, 1, 2), LD_STRUCTURED(0xa7, 1, 3), STORE_STRUCTURED(0xa8, 1, 3),
    SYNC(0xbe);

    /// Low eleven bits of the instruction token.
    final int code;
    /// Destination operands, including null placeholders.
    final int destinations;
    /// Source operands, including resources and samplers.
    final int sources;

    /// Declarations and control instructions without arithmetic operands.
    DXBCOpcode(int code) { this(code, 0, 0); }

    /// Ordinary instruction layout.
    DXBCOpcode(int code, int destinations, int sources) {
        this.code = code;
        this.destinations = destinations;
        this.sources = sources;
    }

    /// Sparse lookup indexed by wire opcode.
    private static final @Nullable DXBCOpcode @Unmodifiable [] TABLE = table();

    /// Indexes the supported opcodes.
    private static @Nullable DXBCOpcode[] table() {
        var table = new @Nullable DXBCOpcode[SYNC.code + 1];
        for (var opcode : values()) table[opcode.code] = opcode;
        return table;
    }

    /// Rejects opcodes outside the portable subset.
    static DXBCOpcode decode(int token) {
        int index = token & 2047;
        if (index >= TABLE.length || TABLE[index] == null) throw new IllegalArgumentException("Unknown SM 5 opcode");
        return TABLE[index];
    }

    /// Whether this opcode belongs to the declaration section preceding executable code.
    boolean isDeclaration() {
        return switch (this) {
            case DCL_RESOURCE, DCL_CONSTANT_BUFFER, DCL_SAMPLER, DCL_INPUT, DCL_INPUT_SGV,
                    DCL_INPUT_PS, DCL_INPUT_PS_SIV, DCL_OUTPUT, DCL_OUTPUT_SIV, DCL_TEMPS,
                    DCL_GLOBAL_FLAGS, DCL_THREAD_GROUP, DCL_UNORDERED_ACCESS_VIEW_TYPED,
                    DCL_UNORDERED_ACCESS_VIEW_STRUCTURED, DCL_RESOURCE_STRUCTURED -> true;
            default -> false;
        };
    }

    /// Texture instructions carry resource dimension and return type extensions.
    boolean texture() { return this == LD || this == SAMPLE_L || this == SAMPLE_C_LZ || this == RESINFO; }
}
