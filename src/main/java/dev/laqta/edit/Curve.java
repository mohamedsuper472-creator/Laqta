package dev.laqta.edit;

/** Speeds that change inside one clip: ten equal parts of the video, each with its own speed. */
public enum Curve {
    NONE(1, 1, 1, 1, 1, 1, 1, 1, 1, 1),
    /** Fast, a slow moment in the middle, fast again. */
    SPOTLIGHT(2.5, 2.5, 1.8, 0.6, 0.4, 0.4, 0.6, 1.8, 2.5, 2.5),
    FREEZE_HIT(4, 4, 3, 2, 0.25, 0.25, 2, 3, 4, 4),
    WAVES(2.2, 0.6, 2.2, 0.6, 2.2, 0.6, 2.2, 0.6, 2.2, 0.6),
    SPEED_UP(0.5, 0.6, 0.7, 0.9, 1.1, 1.4, 1.8, 2.3, 3, 4),
    SLOW_DOWN(4, 3, 2.3, 1.8, 1.4, 1.1, 0.9, 0.7, 0.6, 0.5),
    FAST_START(5, 4, 3, 1.5, 1, 1, 1, 1, 1, 1),
    FAST_END(1, 1, 1, 1, 1, 1, 1.5, 3, 4, 5);

    public final double[] speeds;

    Curve(double... speeds) { this.speeds = speeds; }
}
