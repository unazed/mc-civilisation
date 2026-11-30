package dev.concord.sim.forecast;

import java.util.Map;

/**
 * Arithmetic over named values, for sweep axes: numbers, names, + - * /, brackets, and round,
 * floor, ceil, min, max. "round(farmers * (mouths - 1))".
 */
final class Expr {
    private final String s;
    private final Map<String, Double> vars;
    private int i;

    private Expr(String s, Map<String, Double> vars) {
        this.s = s;
        this.vars = vars;
    }

    static double eval(String text, Map<String, Double> vars) {
        Expr e = new Expr(text, vars);
        double v = e.sum();
        e.space();
        if (e.i < e.s.length()) throw e.error("unexpected '" + e.s.charAt(e.i) + "'");
        return v;
    }

    private double sum() {
        double v = product();
        while (true) {
            if (take('+')) v += product();
            else if (take('-')) v -= product();
            else return v;
        }
    }

    private double product() {
        double v = unary();
        while (true) {
            if (take('*')) v *= unary();
            else if (take('/')) v /= unary();
            else return v;
        }
    }

    private double unary() {
        if (take('-')) return -unary();
        if (take('+')) return unary();
        return atom();
    }

    private double atom() {
        space();
        if (take('(')) {
            double v = sum();
            expect(')');
            return v;
        }
        int from = i;
        if (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) {
            while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.' || s.charAt(i) == 'e'
                    || (s.charAt(i) == '-' && s.charAt(i - 1) == 'e'))) i++;
            return Double.parseDouble(s.substring(from, i));
        }
        while (i < s.length() && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_')) i++;
        String name = s.substring(from, i);
        if (name.isEmpty()) throw error("expected a number or a name");
        if (take('(')) {
            double a = sum(), b = Double.NaN;
            if (take(',')) b = sum();
            expect(')');
            return switch (name) {
                case "round" -> Math.round(a);
                case "floor" -> Math.floor(a);
                case "ceil" -> Math.ceil(a);
                case "min" -> Math.min(a, b);
                case "max" -> Math.max(a, b);
                default -> throw error("unknown function " + name);
            };
        }
        Double v = vars.get(name);
        if (v == null) throw error("unknown name " + name);
        return v;
    }

    private void space() {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
    }

    private boolean take(char c) {
        space();
        if (i < s.length() && s.charAt(i) == c) {
            i++;
            return true;
        }
        return false;
    }

    private void expect(char c) {
        if (!take(c)) throw error("expected '" + c + "'");
    }

    private IllegalArgumentException error(String what) {
        return new IllegalArgumentException(what + " at " + i + " in \"" + s + "\"");
    }
}
