package dev.laqta.edit;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.ToDoubleFunction;

/** Where something sits on the picture and how it moves there. Shared by videos, photos, stickers and texts. */
public class Place {
    /** One point of a movement; between two points everything glides. */
    public static final class Key {
        /** Seconds since the item appeared. */
        public double t;
        public float x, y, size, angle;
    }

    /** Center as a fraction of the picture. */
    public float x = 0.5f, y = 0.5f;
    public float size = 1;
    /** Degrees clockwise. */
    public float angle;
    public float opacity = 1;
    public List<Key> keys = new ArrayList<>();
    /** Movement on arriving and on leaving. */
    public Anim enter = Anim.NONE, leave = Anim.NONE;
    public Anim.Loop loop = Anim.Loop.NONE;
    public double enterTime = 0.5, leaveTime = 0.5;

    /** Seconds already cut off the front while previewing from the middle, so movements keep their place. */
    double skipped;
    /** Full length before such a cut; 0 when nothing was cut. */
    double whole;

    static String n(double value) { return String.format(Locale.ROOT, "%.4f", value); }

    public boolean moves() { return !keys.isEmpty() || enter != Anim.NONE || leave != Anim.NONE || loop != Anim.Loop.NONE; }

    /** Untouched, so it can be drawn the quick way. */
    boolean still() { return !moves() && x == 0.5f && y == 0.5f && size == 1 && angle == 0 && opacity == 1; }

    void repair() {
        if (keys == null) keys = new ArrayList<>();
        if (enter == null) enter = Anim.NONE;
        if (leave == null) leave = Anim.NONE;
        if (loop == null) loop = Anim.Loop.NONE;
    }

    private String keyed(ToDoubleFunction<Key> part, double fixed, String time) {
        if (keys.isEmpty()) return n(fixed);
        StringBuilder text = new StringBuilder();
        Key before = keys.getFirst();
        text.append("if(lt(").append(time).append(',').append(n(before.t)).append("),").append(n(part.applyAsDouble(before))).append(',');
        int open = 1;
        for (Key key : keys.subList(1, keys.size())) {
            double from = part.applyAsDouble(before), by = part.applyAsDouble(key) - from;
            String u = "((" + time + "-" + n(before.t) + ")/" + n(Math.max(0.001, key.t - before.t)) + ")";
            text.append("if(lt(").append(time).append(',').append(n(key.t)).append("),").append(n(from)).append("+(").append(n(by)).append(")*").append(u)
                    .append('*').append(u).append("*(3-2*").append(u).append("),");
            before = key;
            open++;
        }
        return text.append(n(part.applyAsDouble(before))).append(")".repeat(open)).toString();
    }

    private String combine(ToDoubleFunction<Key> part, double fixed, String time, double length, java.util.function.Function<Anim, String> of, java.util.function.Function<Anim.Loop, String> round, char sign) {
        String none = sign == '+' ? "0" : "1";
        StringBuilder text = new StringBuilder("(").append(keyed(part, fixed, time)).append(')');
        String arrive = of.apply(enter), depart = of.apply(leave), always = round.apply(loop);
        if (!arrive.equals(none)) text.append(sign).append('(').append(arrive.replace("P", "min(1,max(0," + time + "/" + n(enterTime) + "))")).append(')');
        if (!depart.equals(none)) text.append(sign).append('(').append(depart.replace("P", "min(1,max(0,(" + n(length) + "-" + time + ")/" + n(leaveTime) + "))")).append(')');
        if (!always.equals(none)) text.append(sign).append('(').append(always.replace("PI", "3.14159").replace("Q", time)).append(')');
        return text.toString();
    }

    private double fullLength(double length) { return whole > 0 ? whole : length; }

    /** Formulas in the variable {@code t}, which starts at {@code start} for this item. */
    String formulaX(double start, double length) { return combine(k -> k.x, x, time(start), fullLength(length), a -> a.x, l -> l.x, '+'); }
    String formulaY(double start, double length) { return combine(k -> k.y, y, time(start), fullLength(length), a -> a.y, l -> l.y, '+'); }
    String formulaSize(double start, double length) { return combine(k -> k.size, size, time(start), fullLength(length), a -> a.size, l -> l.size, '*'); }
    /** Radians. */
    String formulaTurn(double start, double length) { return combine(k -> Math.toRadians(k.angle), Math.toRadians(angle), time(start), fullLength(length), a -> a.turn, l -> l.turn, '+'); }

    private String time(double start) { return "(t-(" + n(start - skipped) + "))"; }

    /** The biggest size it ever gets on its own, so it is drawn sharp enough. */
    public double largest() { return keys.isEmpty() ? size : keys.stream().mapToDouble(key -> key.size).max().orElse(1); }

    /** Where it is after {@code t} seconds of its {@code length}: x, y, size, turn in radians, visibility. */
    public double[] at(double t, double length) {
        double arrive = enter.fade ? Math.clamp((t + skipped) / enterTime, 0, 1) : 1;
        double depart = leave.fade ? Math.clamp((fullLength(length) - t - skipped) / leaveTime, 0, 1) : 1;
        return new double[]{Expr.eval(formulaX(0, length), t), Expr.eval(formulaY(0, length), t), Expr.eval(formulaSize(0, length), t),
                Expr.eval(formulaTurn(0, length), t), opacity * Math.min(arrive, depart)};
    }

    /** Place without the arriving and leaving movements: x, y, size, degrees. */
    public float[] raw(double t) {
        return new float[]{(float) Expr.eval(keyed(k -> k.x, x, "t"), t), (float) Expr.eval(keyed(k -> k.y, y, "t"), t),
                (float) Expr.eval(keyed(k -> k.size, size, "t"), t), (float) Expr.eval(keyed(k -> k.angle, angle, "t"), t)};
    }

    /** Like {@link #at}, without the movements. */
    public double[] resting(double t) {
        float[] now = raw(t);
        return new double[]{now[0], now[1], now[2], Math.toRadians(now[3]), opacity};
    }

    /** Puts it somewhere else at {@code t}. With points set, this makes or changes the point there. */
    public void put(double t, double length, float x, float y, float size, float angle) {
        if (keys.isEmpty()) {
            this.x = x;
            this.y = y;
            this.size = size;
            this.angle = angle;
            return;
        }
        Key key = addKey(Math.clamp(t, 0, Math.max(0, length)), length);
        key.x = x;
        key.y = y;
        key.size = size;
        key.angle = angle;
    }

    /** The point set at {@code t}, or null. */
    public Key keyAt(double t) {
        for (Key key : keys) if (Math.abs(key.t - t) < 0.05) return key;
        return null;
    }

    /** Remembers the place at {@code t}, starting from where it is now. */
    public Key addKey(double t, double length) {
        Key key = keyAt(t);
        if (key != null) return key;
        key = new Key();
        key.t = t;
        key.x = (float) Expr.eval(keyed(k -> k.x, x, "t"), t);
        key.y = (float) Expr.eval(keyed(k -> k.y, y, "t"), t);
        key.size = (float) Expr.eval(keyed(k -> k.size, size, "t"), t);
        key.angle = (float) Expr.eval(keyed(k -> k.angle, angle, "t"), t);
        keys.add(key);
        keys.sort(java.util.Comparator.comparingDouble(k -> k.t));
        return key;
    }

    /** Alpha fades for the parts of the movement that are not cut off. */
    String fades(double length) {
        StringBuilder text = new StringBuilder();
        if (enter.fade && skipped < enterTime) text.append(",fade=t=in:st=0:d=").append(n(enterTime - skipped)).append(":alpha=1");
        if (leave.fade) text.append(",fade=t=out:st=").append(n(Math.max(0, length - leaveTime))).append(":d=").append(n(leaveTime)).append(":alpha=1");
        return text.toString();
    }
}
