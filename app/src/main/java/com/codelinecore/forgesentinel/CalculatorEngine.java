package com.codelinecore.forgesentinel;

import java.util.Locale;

/**
 * Dependency-free mathematical expression evaluator and unit/data converter.
 */
final class CalculatorEngine {
    private CalculatorEngine() {}

    static String evaluateFormatted(String expr) {
        double val = evaluate(expr);
        if (Double.isNaN(val) || Double.isInfinite(val)) {
            return "Error";
        }
        if (val == Math.rint(val) && Math.abs(val) < 1e15) {
            return String.format(Locale.US, "%.0f", val);
        }
        return String.format(Locale.US, "%.8f", val).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    static double evaluate(String expr) {
        if (expr == null || expr.trim().isEmpty()) {
            throw new IllegalArgumentException("Empty expression");
        }
        Parser p = new Parser(expr);
        double res = p.parseExpression();
        p.skipWhitespace();
        if (p.pos < p.str.length()) {
            throw new IllegalArgumentException("Unexpected character: " + p.str.charAt(p.pos));
        }
        return res;
    }

    static String convertDataSize(double value, String fromUnit) {
        double bytes;
        switch (fromUnit) {
            case "B": bytes = value; break;
            case "KiB": bytes = value * 1024.0; break;
            case "MiB": bytes = value * 1048576.0; break;
            case "GiB": bytes = value * 1073741824.0; break;
            case "TiB": bytes = value * 1099511627776.0; break;
            default: bytes = value;
        }
        return String.format(Locale.US,
                "%.0f B\n%.2f KiB\n%.3f MiB\n%.4f GiB\n%.5f TiB",
                bytes,
                bytes / 1024.0,
                bytes / 1048576.0,
                bytes / 1073741824.0,
                bytes / 1099511627776.0
        );
    }

    static String convertTemperature(double value, String fromUnit) {
        double c;
        switch (fromUnit) {
            case "F": c = (value - 32.0) * 5.0 / 9.0; break;
            case "K": c = value - 273.15; break;
            default: c = value;
        }
        return String.format(Locale.US, "%.2f °C  |  %.2f °F  |  %.2f K",
                c, (c * 9.0 / 5.0) + 32.0, c + 273.15);
    }

    static String convertLength(double value, String fromUnit) {
        double km = "mi".equals(fromUnit) ? value * 1.609344 : ("m".equals(fromUnit) ? value / 1000.0 : value);
        return String.format(Locale.US, "%.2f m  |  %.4f km  |  %.4f mi",
                km * 1000.0, km, km / 1.609344);
    }

    static String convertWeight(double value, String fromUnit) {
        double kg = "lb".equals(fromUnit) ? value * 0.45359237 : value;
        return String.format(Locale.US, "%.3f kg  |  %.3f lb", kg, kg / 0.45359237);
    }

    private static final class Parser {
        final String str;
        int pos;

        Parser(String s) {
            this.str = s;
        }

        void skipWhitespace() {
            while (pos < str.length() && Character.isWhitespace(str.charAt(pos))) {
                pos++;
            }
        }

        boolean eat(char ch) {
            skipWhitespace();
            if (pos < str.length() && str.charAt(pos) == ch) {
                pos++;
                return true;
            }
            return false;
        }

        double parseExpression() {
            double x = parseTerm();
            while (true) {
                if (eat('+')) x += parseTerm();
                else if (eat('-')) x -= parseTerm();
                else return x;
            }
        }

        double parseTerm() {
            double x = parsePower();
            while (true) {
                if (eat('*')) x *= parsePower();
                else if (eat('/')) {
                    double d = parsePower();
                    if (d == 0.0) throw new ArithmeticException("Division by zero");
                    x /= d;
                } else if (eat('%')) {
                    double d = parsePower();
                    if (d == 0.0) throw new ArithmeticException("Modulo by zero");
                    x %= d;
                } else return x;
            }
        }

        double parsePower() {
            double x = parseFactor();
            if (eat('^')) {
                return Math.pow(x, parsePower());
            }
            return x;
        }

        double parseFactor() {
            if (eat('+')) return parseFactor();
            if (eat('-')) return -parseFactor();

            skipWhitespace();
            int start = pos;
            if (eat('(')) {
                double x = parseExpression();
                if (!eat(')')) throw new IllegalArgumentException("Missing ')'");
                return x;
            }

            if (pos < str.length() && (Character.isDigit(str.charAt(pos)) || str.charAt(pos) == '.')) {
                while (pos < str.length() && (Character.isDigit(str.charAt(pos)) || str.charAt(pos) == '.')) {
                    pos++;
                }
                return Double.parseDouble(str.substring(start, pos));
            }

            if (pos < str.length() && Character.isLetter(str.charAt(pos))) {
                while (pos < str.length() && Character.isLetter(str.charAt(pos))) {
                    pos++;
                }
                String fn = str.substring(start, pos).toLowerCase(Locale.US);
                if ("pi".equals(fn)) return Math.PI;
                if ("e".equals(fn)) return Math.E;
                if (!eat('(')) throw new IllegalArgumentException("Expected '(' after " + fn);
                double arg = parseExpression();
                if (!eat(')')) throw new IllegalArgumentException("Missing ')' after " + fn);
                switch (fn) {
                    case "sqrt": return Math.sqrt(arg);
                    case "sin": return Math.sin(Math.toRadians(arg));
                    case "cos": return Math.cos(Math.toRadians(arg));
                    case "tan": return Math.tan(Math.toRadians(arg));
                    case "log": return Math.log10(arg);
                    case "ln": return Math.log(arg);
                    case "abs": return Math.abs(arg);
                    default: throw new IllegalArgumentException("Unknown function: " + fn);
                }
            }

            throw new IllegalArgumentException("Invalid syntax at position " + pos);
        }
    }
}
