package dev.astra.items.util;

/**
 * 安全的数学表达式求值器（纯 Java，无脚本引擎）。
 * 支持：整数/小数、+ - * / % ^、一元正负号、括号、空白。
 * 非法输入抛出 IllegalArgumentException，调用方负责回退原文。
 */
public final class MathExpression {
    private final String src;
    private int pos;

    private MathExpression(String src) {
        this.src = src;
    }

    public static double eval(String expression) {
        if (expression == null) {
            throw new IllegalArgumentException("表达式为空");
        }
        MathExpression parser = new MathExpression(expression);
        double value = parser.parseExpression();
        parser.skipSpaces();
        if (parser.pos < parser.src.length()) {
            throw new IllegalArgumentException("表达式存在多余字符: " + parser.src.substring(parser.pos));
        }
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("表达式结果不是有限数值");
        }
        return value;
    }

    private double parseExpression() {
        double value = parseTerm();
        while (true) {
            skipSpaces();
            if (consume('+')) {
                value += parseTerm();
            } else if (consume('-')) {
                value -= parseTerm();
            } else {
                return value;
            }
        }
    }

    private double parseTerm() {
        double value = parseUnary();
        while (true) {
            skipSpaces();
            if (consume('*')) {
                value *= parseUnary();
            } else if (consume('/')) {
                double divisor = parseUnary();
                if (divisor == 0.0) {
                    throw new IllegalArgumentException("除数为 0");
                }
                value /= divisor;
            } else if (consume('%')) {
                double divisor = parseUnary();
                if (divisor == 0.0) {
                    throw new IllegalArgumentException("取模为 0");
                }
                value %= divisor;
            } else {
                return value;
            }
        }
    }

    private double parseUnary() {
        skipSpaces();
        if (consume('+')) {
            return parseUnary();
        }
        if (consume('-')) {
            return -parseUnary();
        }
        return parsePower();
    }

    private double parsePower() {
        double base = parsePrimary();
        skipSpaces();
        if (consume('^')) {
            // 右结合：2^3^2 = 2^(3^2)
            return Math.pow(base, parseUnary());
        }
        return base;
    }

    private double parsePrimary() {
        skipSpaces();
        if (consume('(')) {
            double value = parseExpression();
            skipSpaces();
            if (!consume(')')) {
                throw new IllegalArgumentException("缺少右括号");
            }
            return value;
        }
        return parseNumber();
    }

    private double parseNumber() {
        skipSpaces();
        int start = pos;
        boolean dot = false;
        while (pos < src.length()) {
            char c = src.charAt(pos);
            if (c >= '0' && c <= '9') {
                pos++;
            } else if (c == '.' && !dot) {
                dot = true;
                pos++;
            } else {
                break;
            }
        }
        if (start == pos) {
            throw new IllegalArgumentException("期望数值，位置 " + pos);
        }
        String text = src.substring(start, pos);
        if (text.equals(".")) {
            throw new IllegalArgumentException("非法数值");
        }
        return Double.parseDouble(text);
    }

    private void skipSpaces() {
        while (pos < src.length() && Character.isWhitespace(src.charAt(pos))) {
            pos++;
        }
    }

    private boolean consume(char expected) {
        if (pos < src.length() && src.charAt(pos) == expected) {
            pos++;
            return true;
        }
        return false;
    }
}
