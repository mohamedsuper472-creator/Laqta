package dev.laqta.edit;

/** How one video turns into the next. */
public enum Transition {
    NONE(""), FADE("fade"), DISSOLVE("dissolve"), BLACK("fadeblack"), WHITE("fadewhite"), GRAY("fadegrays"),
    ZOOM("zoomin"), BLUR("hblur"), PIXELS("pixelize"), CIRCLE_OPEN("circleopen"), CIRCLE_CLOSE("circleclose"), CLOCK("radial"),
    SLIDE_LEFT("slideleft"), SLIDE_RIGHT("slideright"), SLIDE_UP("slideup"), SLIDE_DOWN("slidedown"),
    SMOOTH_LEFT("smoothleft"), SMOOTH_RIGHT("smoothright"), WIPE_LEFT("wipeleft"), WIPE_RIGHT("wiperight"),
    COVER("coverleft"), REVEAL("revealleft"), DIAGONAL("diagtl"), CORNER("wipetl"), CURTAIN("vertopen"), DOORS("horzopen"),
    SQUEEZE("squeezeh"), SLICES("hlslice"), BLINDS("vuslice"), WIND("hlwind"), RECTANGLE("rectcrop"), MELT("distance");

    final String filter;

    Transition(String filter) { this.filter = filter; }
}
