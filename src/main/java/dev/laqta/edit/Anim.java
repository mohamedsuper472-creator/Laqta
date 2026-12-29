package dev.laqta.edit;

/**
 * How something appears or leaves. In the formulas {@code P} runs from 0 (away) to 1 (in place);
 * leaving plays the same movement backwards.
 */
public enum Anim {
    NONE("0", "0", "1", "0", false),
    FADE("0", "0", "1", "0", true),
    POP("0", "0", "max(0.01,1+2.7*pow(P-1,3)+1.7*pow(P-1,2))", "0", false),
    GROW("0", "0", "max(0.01,1-pow(1-P,3))", "0", false),
    SHRINK("0", "0", "1+1.6*pow(1-P,3)", "0", true),
    ELASTIC("0", "0", "max(0.01,1-pow(2,-9*P)*cos(P*14)*(1-P))", "0", false),
    FROM_LEFT("-1.2*pow(1-P,3)", "0", "1", "0", false),
    FROM_RIGHT("1.2*pow(1-P,3)", "0", "1", "0", false),
    FROM_TOP("0", "-1.2*pow(1-P,3)", "1", "0", false),
    FROM_BOTTOM("0", "1.2*pow(1-P,3)", "1", "0", false),
    RISE("0", "0.15*pow(1-P,3)", "1", "0", true),
    BOUNCE("0", "-0.9*pow(1-P,2)*abs(cos(P*9))", "1", "0", false),
    SPIN("0", "0", "max(0.01,1-pow(1-P,3))", "-6.2832*pow(1-P,2)", false),
    SWING("0", "0", "1", "0.7*pow(1-P,2)*cos(P*14)", true),
    ROLL("-1.2*pow(1-P,3)", "0", "1", "-6.2832*pow(1-P,3)", false),
    SHAKE("0.04*(1-P)*sin(P*50)", "0.03*(1-P)*cos(P*43)", "1", "0", false);

    /** Offsets as fractions of the picture, a size factor and a turn in radians. */
    final String x, y, size, turn;
    final boolean fade;

    Anim(String x, String y, String size, String turn, boolean fade) {
        this.x = x;
        this.y = y;
        this.size = size;
        this.turn = turn;
        this.fade = fade;
    }

    /** Movement that goes on the whole time. {@code Q} is seconds. */
    public enum Loop {
        NONE("0", "0", "1", "0"),
        PULSE("0", "0", "1+0.07*sin(Q*6)", "0"),
        BEAT("0", "0", "1+0.16*pow(abs(cos(Q*PI)),8)", "0"),
        FLOAT("0", "0.02*sin(Q*3)", "1", "0"),
        SWAY("0.03*sin(Q*2)", "0", "1", "0"),
        WIGGLE("0", "0", "1", "0.12*sin(Q*9)"),
        SPIN("0", "0", "1", "Q*2"),
        TREMBLE("0.007*sin(Q*45)", "0.007*cos(Q*37)", "1", "0"),
        JUMP("0", "-0.06*abs(sin(Q*5))", "1", "0"),
        DANCE("0.02*sin(Q*6)", "-0.03*abs(sin(Q*6))", "1", "0.1*sin(Q*6)");

        final String x, y, size, turn;

        Loop(String x, String y, String size, String turn) {
            this.x = x;
            this.y = y;
            this.size = size;
            this.turn = turn;
        }
    }
}
