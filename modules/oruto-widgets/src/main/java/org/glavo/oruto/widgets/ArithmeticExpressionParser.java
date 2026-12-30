package org.glavo.oruto.widgets;

import java.math.BigDecimal;
import java.math.MathContext;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Zero-dependency recursive-descent evaluator for safe `+ - * / ( )` decimal arithmetic.
@NotNullByDefault
final class ArithmeticExpressionParser {
    /// Hard nesting limit preventing stack overflow on untrusted expressions.
    private static final int MAX_DEPTH = 32;
    /// Precision used for intermediate multiplication and division.
    private static final MathContext CONTEXT = MathContext.DECIMAL64;

    /// Input normalized to ASCII operators and decimal points.
    private final String input;
    /// Current parser cursor index.
    private int pos;

    /// Creates a parser for a pre-normalized expression string.
    private ArithmeticExpressionParser(String input) {
        this.input = input;
    }

    /// Evaluates {@code expression}, returning {@code null} on malformed syntax, division by zero,
    /// or excessive parenthesis nesting.
    static @Nullable BigDecimal evaluate(String expression) {
        String normalized = expression
                .replace('−', '-')
                .replace('×', '*')
                .replace('÷', '/')
                .strip();
        if (normalized.isEmpty()) return null;
        try {
            var parser = new ArithmeticExpressionParser(normalized);
            BigDecimal result = parser.parseExpression(0);
            parser.skipWhitespace();
            if (parser.pos != normalized.length()) return null;
            return result;
        } catch (ArithmeticException | IllegalArgumentException ex) {
            return null;
        }
    }

    /// Reports whether {@code raw} contains arithmetic operator or parenthesis tokens.
    static boolean looksLikeExpression(String raw) {
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (ch == '+' || ch == '-' || ch == '*' || ch == '/' || ch == '(' || ch == ')'
                    || ch == '−' || ch == '×' || ch == '÷') {
                if (i == 0 && (ch == '-' || ch == '+' || ch == '−')) continue;
                return true;
            }
        }
        return false;
    }

    /// Advances past Unicode whitespace characters.
    private void skipWhitespace() {
        while (pos < input.length() && Character.isWhitespace(input.charAt(pos))) pos++;
    }

    /// Parses `expr := term (('+' | '-') term)*`.
    private BigDecimal parseExpression(int depth) {
        if (depth > MAX_DEPTH) throw new IllegalArgumentException("Nesting depth exceeded");
        BigDecimal value = parseTerm(depth);
        while (true) {
            skipWhitespace();
            if (pos >= input.length()) return value;
            char op = input.charAt(pos);
            if (op != '+' && op != '-') return value;
            pos++;
            BigDecimal rhs = parseTerm(depth);
            value = op == '+' ? value.add(rhs, CONTEXT) : value.subtract(rhs, CONTEXT);
        }
    }

    /// Parses `term := unary (('*' | '/') unary)*`.
    private BigDecimal parseTerm(int depth) {
        BigDecimal value = parseUnary(depth);
        while (true) {
            skipWhitespace();
            if (pos >= input.length()) return value;
            char op = input.charAt(pos);
            if (op != '*' && op != '/') return value;
            pos++;
            BigDecimal rhs = parseUnary(depth);
            if (op == '*') {
                value = value.multiply(rhs, CONTEXT);
            } else {
                if (rhs.compareTo(BigDecimal.ZERO) == 0) {
                    throw new ArithmeticException("Division by zero");
                }
                value = value.divide(rhs, CONTEXT);
            }
        }
    }

    /// Parses `unary := ('+' | '-') unary | primary`.
    private BigDecimal parseUnary(int depth) {
        if (depth > MAX_DEPTH) throw new IllegalArgumentException("Nesting depth exceeded");
        skipWhitespace();
        if (pos >= input.length()) throw new IllegalArgumentException("Unexpected end");
        char ch = input.charAt(pos);
        if (ch == '+') {
            pos++;
            return parseUnary(depth + 1);
        }
        if (ch == '-') {
            pos++;
            return parseUnary(depth + 1).negate();
        }
        return parsePrimary(depth);
    }

    /// Parses `primary := NUMBER | '(' expr ')'`.
    private BigDecimal parsePrimary(int depth) {
        skipWhitespace();
        if (pos >= input.length()) throw new IllegalArgumentException("Unexpected end");
        if (input.charAt(pos) == '(') {
            pos++;
            BigDecimal inner = parseExpression(depth + 1);
            skipWhitespace();
            if (pos >= input.length() || input.charAt(pos) != ')') {
                throw new IllegalArgumentException("Missing closing parenthesis");
            }
            pos++;
            return inner;
        }
        int start = pos;
        boolean seenDot = false;
        boolean seenDigit = false;
        while (pos < input.length()) {
            char ch = input.charAt(pos);
            if (ch >= '0' && ch <= '9') {
                seenDigit = true;
                pos++;
            } else if (ch == '.' && !seenDot) {
                seenDot = true;
                pos++;
            } else {
                break;
            }
        }
        if (!seenDigit) throw new IllegalArgumentException("Expected number");
        return new BigDecimal(input.substring(start, pos));
    }
}
