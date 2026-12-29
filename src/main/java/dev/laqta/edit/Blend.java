package dev.laqta.edit;

/** How a layer mixes with what is below it. */
public enum Blend {
    NORMAL("", ""), SCREEN("screen", "black"), ADD("addition", "black"), LIGHTEN("lighten", "black"),
    MULTIPLY("multiply", "white"), DARKEN("darken", "white"), DIFFERENCE("difference", "black");

    /** FFmpeg's name, and the color that changes nothing. */
    final String mode, nothing;

    Blend(String mode, String nothing) {
        this.mode = mode;
        this.nothing = nothing;
    }
}
