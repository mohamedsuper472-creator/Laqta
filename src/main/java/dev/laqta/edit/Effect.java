package dev.laqta.edit;

/**
 * Moving picture effects. Written as FFmpeg filters with placeholders: {t} is the time inside the
 * clip, {n} the same for the zoom filter, {W} and {H} the picture size and {i} a number that keeps
 * labels unique.
 */
public enum Effect {
    NONE(""),
    ZOOM_IN(zoom("1+min({n}*0.06,0.6)")),
    ZOOM_OUT(zoom("1+max(0.6-{n}*0.12,0)")),
    BEAT(zoom("1.02+0.10*pow(abs(cos({n}*PI*1.5)),8)")),
    PUNCH_IN(zoom("1+0.35*min(1,{n}*7)")),
    SHAKE("scale={W}*1.08:{H}*1.08,crop={W}:{H}:'(iw-ow)/2*(1+0.9*sin({t}*41))':'(ih-oh)/2*(1+0.9*cos({t}*53))'"),
    EARTHQUAKE("scale={W}*1.2:{H}*1.2,crop={W}:{H}:'(iw-ow)/2*(1+0.95*sin({t}*61))':'(ih-oh)/2*(1+0.95*cos({t}*47))'"),
    SWING("rotate=a='0.07*sin({t}*3)':c=black,crop=iw*0.84:ih*0.84,scale={W}:{H}"),
    GLITCH("rgbashift=rh=-{W}/90:bh={W}/90:enable='lt(mod({t},0.9),0.2)',noise=alls=36:allf=t:enable='lt(mod({t},0.9),0.14)'"),
    RGB_SPLIT("rgbashift=rh=-{W}/130:bh={W}/130"),
    VHS("rgbashift=rh={W}/320:bh=-{W}/320,gblur=sigma={W}/1100,noise=alls=13:allf=t+u,eq=saturation=1.35:contrast=.94"),
    OLD_FILM("hue=s=0,eq=brightness='0.035*sin({t}*37)':contrast=1.15:eval=frame,noise=alls=22:allf=t+u,vignette=PI/4"),
    BLUR("gblur=sigma={W}/90"),
    DREAM("split[p{i}][q{i}];[q{i}]gblur=sigma={W}/60[r{i}];[p{i}][r{i}]blend=all_mode=screen:all_opacity=0.55"),
    PIXELS("pixelize=w={H}/40:h={H}/40"),
    CARTOON("split[p{i}][q{i}];[p{i}]eq=saturation=1.5,format=gbrp,lutrgb=r='trunc(val/43)*43+22':g='trunc(val/43)*43+22':b='trunc(val/43)*43+22'[r{i}];"
            + "[q{i}]edgedetect=mode=wires:low=0.12:high=0.3,negate,format=gbrp[s{i}];[r{i}][s{i}]blend=all_mode=multiply"),
    SKETCH("edgedetect=mode=wires:low=0.05:high=0.13,negate"),
    NEGATIVE("negate"),
    RAINBOW("hue=h='{t}*120':s=1.3"),
    FLASH("eq=brightness='0.55*max(0,1-mod({t},1)*5)':eval=frame"),
    TRAILS("lagfun=decay=0.94"),
    MOTION_BLUR("tmix=frames=6"),
    FISHEYE("lenscorrection=k1=0.35:k2=0.12:i=bilinear,crop=iw*0.8:ih*0.8,scale={W}:{H}"),
    MIRROR("crop=iw/2:ih:0:0,split[p{i}][q{i}];[q{i}]hflip[r{i}];[p{i}][r{i}]hstack,scale={W}:{H}"),
    FOUR("scale={W}/2:{H}/2,split=4[p{i}][q{i}][r{i}][s{i}];[p{i}][q{i}][r{i}][s{i}]xstack=inputs=4:layout=0_0|w0_0|0_h0|w0_h0,scale={W}:{H}"),
    NIGHT_VISION("hue=s=0,eq=gamma=1.5:contrast=1.2,colorchannelmixer=.1:.1:.1:0:.5:.6:.4:0:.1:.1:.1,noise=alls=18:allf=t+u,vignette=PI/3.6"),
    VIGNETTE("vignette=PI/3.6"),
    CINEMA_BARS("drawbox=0:0:iw:ih*0.12:black:fill,drawbox=0:ih*0.88:iw:ih*0.12:black:fill"),
    SHARP("unsharp=5:5:1.4");

    final String filter;

    Effect(String filter) { this.filter = filter; }

    /** Color shifting works on red, green and blue; everything else is happier with video colors. */
    boolean needsRgb() { return this == GLITCH || this == RGB_SPLIT || this == VHS || this == DREAM; }

    /** The perspective filter moves between pixels, so slow zooms stay smooth. */
    private static String zoom(String amount) {
        String edge = "(1-1/(" + amount + "))/2";
        return "perspective=x0='W*" + edge + "':y0='H*" + edge + "':x1='W-W*" + edge + "':y1='H*" + edge
                + "':x2='W*" + edge + "':y2='H-H*" + edge + "':x3='W-W*" + edge + "':y3='H-H*" + edge + "':eval=frame";
    }

    String build(int width, int height, int fps, double skipped, int index) {
        String start = String.format(java.util.Locale.ROOT, "%.3f", skipped);
        return filter.replace("{t}", "(t+" + start + ")").replace("{n}", "(on/" + fps + "+" + start + ")")
                .replace("{W}", String.valueOf(width)).replace("{H}", String.valueOf(height)).replace("{i}", String.valueOf(index));
    }
}
