package dev.laqta.edit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Works out the small formulas that are also handed to FFmpeg, so the editor and the finished video always agree. */
public final class Expr {
    private interface Node { double at(double t); }

    private static final Map<String, Node> KNOWN = new ConcurrentHashMap<>();

    private final String text;
    private int at;

    private Expr(String text) { this.text = text; }

    /** The formula's value where the variable {@code t} has the given value. */
    public static double eval(String formula, double t) {
        if (KNOWN.size() > 2000) KNOWN.clear();
        return KNOWN.computeIfAbsent(formula, text -> new Expr(text).all()).at(t);
    }

    private Node all() {
        Node node = sum();
        if (at < text.length()) throw new IllegalArgumentException("Bad formula at " + at + ": " + text);
        return node;
    }

    private boolean take(char c) {
        if (at >= text.length() || text.charAt(at) != c) return false;
        at++;
        return true;
    }

    private Node sum() {
        Node left = product();
        while (true) {
            Node a = left;
            if (take('+')) { Node b = product(); left = t -> a.at(t) + b.at(t); }
            else if (take('-')) { Node b = product(); left = t -> a.at(t) - b.at(t); }
            else return left;
        }
    }

    private Node product() {
        Node left = value();
        while (true) {
            Node a = left;
            if (take('*')) { Node b = value(); left = t -> a.at(t) * b.at(t); }
            else if (take('/')) { Node b = value(); left = t -> a.at(t) / b.at(t); }
            else return left;
        }
    }

    private Node value() {
        if (take('-')) { Node a = value(); return t -> -a.at(t); }
        if (take('(')) {
            Node inside = sum();
            if (!take(')')) throw new IllegalArgumentException("Missing ) in " + text);
            return inside;
        }
        int start = at;
        if (Character.isLetter(text.charAt(at))) {
            while (at < text.length() && Character.isLetter(text.charAt(at))) at++;
            String name = text.substring(start, at);
            if (name.equals("t")) return t -> t;
            if (name.equals("PI")) return t -> Math.PI;
            if (!take('(')) throw new IllegalArgumentException("Unknown " + name);
            List<Node> in = new ArrayList<>();
            do in.add(sum()); while (take(','));
            if (!take(')')) throw new IllegalArgumentException("Missing ) in " + text);
            Node a = in.getFirst(), b = in.size() > 1 ? in.get(1) : a, c = in.size() > 2 ? in.get(2) : a;
            return switch (name) {
                case "sin" -> t -> Math.sin(a.at(t));
                case "cos" -> t -> Math.cos(a.at(t));
                case "abs" -> t -> Math.abs(a.at(t));
                case "pow" -> t -> Math.pow(a.at(t), b.at(t));
                case "min" -> t -> Math.min(a.at(t), b.at(t));
                case "max" -> t -> Math.max(a.at(t), b.at(t));
                case "lt" -> t -> a.at(t) < b.at(t) ? 1 : 0;
                case "if" -> t -> a.at(t) != 0 ? b.at(t) : c.at(t);
                default -> throw new IllegalArgumentException("Unknown " + name);
            };
        }
        while (at < text.length() && (Character.isDigit(text.charAt(at)) || text.charAt(at) == '.')) at++;
        double number = Double.parseDouble(text.substring(start, at));
        return t -> number;
    }
}
