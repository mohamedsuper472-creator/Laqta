package dev.laqta.edit;

import dev.laqta.core.Encoders;
import dev.laqta.core.FFmpeg;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

/** Turns a project into FFmpeg commands. The preview and the export share the same steps, so they match. */
public final class Render {
    private static final String STEREO = "aresample=48000,aformat=sample_fmts=fltp:channel_layouts=stereo";

    private final Project project;
    private final int width, height, fps;
    private final List<String> args = new ArrayList<>(), chains = new ArrayList<>();
    private final List<Path> temporary;
    private int inputs, labels;

    /** {@code project} must be {@link Project#flat}. */
    private Render(Project project, int width, int height, int fps, List<Path> temporary) {
        this.project = project;
        this.width = width;
        this.height = height;
        this.fps = fps;
        this.temporary = temporary;
    }

    private static String n(double value) { return Place.n(value); }

    private int input(String... options) {
        args.addAll(List.of(options));
        return inputs++;
    }

    private String label() { return "x" + labels++; }

    private int clipInput(Project.Clip clip, double extra) {
        if (clip.photo) return input("-i", clip.path);
        return input("-threads", "2", "-ss", n(clip.in), "-t", n(clip.out - clip.in + extra * clip.speed), "-i", clip.path);
    }

    private int image(BufferedImage image) throws IOException {
        Path file = FFmpeg.tempFile(".png");
        temporary.add(file);
        ImageIO.write(image, "png", file.toFile());
        return input("-i", file.toString());
    }

    // ---- pictures ----

    /** Turning, cropping and slowing down, before the picture gets its size. */
    private String prepare(Project.Clip clip) {
        StringBuilder chain = new StringBuilder(clip.photo ? "null" : "setpts=(PTS-STARTPTS)/" + n(clip.speed) + ",fps=" + fps);
        if (clip.stabilize && !clip.photo) chain.append(",deshake=rx=32:ry=32:edge=mirror");
        switch (clip.turn) {
            case 1 -> chain.append(",transpose=clock");
            case 2 -> chain.append(",hflip,vflip");
            case 3 -> chain.append(",transpose=cclock");
            default -> { }
        }
        if (clip.mirror) chain.append(",hflip");
        if (clip.cropLeft + clip.cropRight + clip.cropTop + clip.cropBottom > 0) {
            chain.append(",crop=iw*").append(n(1 - clip.cropLeft - clip.cropRight)).append(":ih*").append(n(1 - clip.cropTop - clip.cropBottom))
                    .append(":iw*").append(n(clip.cropLeft)).append(":ih*").append(n(clip.cropTop));
        }
        if (clip.zoom > 1.001f) chain.append(",crop=iw/").append(n(clip.zoom)).append(":ih/").append(n(clip.zoom));
        return chain.toString();
    }

    /** A photo is read once and then held. */
    private String hold(Project.Clip clip) { return clip.photo ? ",loop=loop=-1:size=1:start=0,setpts=N/" + fps + "/TB,fps=" + fps : ""; }

    /** Colors and effects. Empty when nothing was changed. */
    private String paint(Project.Clip clip, int w, int h) {
        StringBuilder chain = new StringBuilder();
        if (clip.brightness != 0 || clip.contrast != 1 || clip.saturation != 1) {
            chain.append(",eq=brightness=").append(n(clip.brightness)).append(":contrast=").append(n(clip.contrast)).append(":saturation=").append(n(clip.saturation));
        }
        if (clip.warmth != 0 || clip.tint != 0) {
            chain.append(",colorbalance=rm=").append(n(clip.warmth * 0.3 + clip.tint * 0.12)).append(":gm=").append(n(-clip.tint * 0.2)).append(":bm=").append(n(-clip.warmth * 0.3 + clip.tint * 0.12));
        }
        if (clip.look != Look.NONE) chain.append(',').append(clip.look.filter);
        if (clip.effect != Effect.NONE) {
            chain.append(",format=").append(clip.effect.needsRgb() ? "gbrp" : "yuv420p").append(',').append(clip.effect.build(w, h, fps, clip.skipped, labels++)).append(",setsar=1");
        }
        if (clip.sharpness != 0) chain.append(",format=yuv420p,unsharp=5:5:").append(n(clip.sharpness * 1.5));
        if (clip.vignette > 0) chain.append(",format=yuv420p,vignette=").append(n(clip.vignette * 1.1));
        if (clip.grain > 0) chain.append(",format=yuv420p,noise=alls=").append(Math.round(clip.grain * 40)).append(":allf=t+u");
        return chain.toString();
    }

    private void mainClip(int index) throws IOException {
        Project.Clip clip = project.clips.get(index);
        double length = clip.length(), tail = project.transitionAfter(index), total = length + tail;
        // A transition keeps showing a little of what follows the cut.
        int in = clipInput(clip, tail);
        String size = width + ":" + height, exact = ",scale=" + size + ":force_original_aspect_ratio=increase:flags=bicubic,crop=" + size;
        String end = ",setsar=1,tpad=stop_mode=clone:stop_duration=" + n(1 + tail) + ",trim=duration=" + n(total);
        double fade = Math.min(0.5, length / 2);
        if (clip.fadeIn) end += ",fade=t=in:st=0:d=" + n(fade);
        if (clip.fadeOut) end += ",fade=t=out:st=" + n(length - fade) + ":d=" + n(fade);
        end += ",format=yuv420p,settb=AVTB[v" + index + "]";
        boolean plain = clip.still() && clip.mask == Mask.NONE && clip.key < 0;
        String source = "[" + in + ":v:0]" + prepare(clip);
        String color = project.fit == Project.Fit.WHITE ? "white" : "black";
        if (plain && (project.fit == Project.Fit.FILL || sameShape(clip))) {
            chains.add(source + exact + hold(clip) + ",setsar=1,format=yuv420p" + paint(clip, width, height) + end);
            return;
        }
        String back = label(), under = label();
        if (project.fit == Project.Fit.BLUR) {
            String rest = label();
            chains.add(source + hold(clip) + ",split[" + back + "][" + rest + "]");
            int w = Math.max(16, width / 8 & ~1), h = Math.max(16, height / 8 & ~1);
            chains.add("[" + back + "]scale=" + w + ":" + h + ":force_original_aspect_ratio=increase:flags=fast_bilinear,crop=" + w + ":" + h
                    + ",gblur=sigma=" + n(Math.max(2, w / 26.0)) + ",eq=brightness=-0.08,scale=" + size + ":flags=bilinear,setsar=1,format=yuv420p,trim=duration=" + n(total) + "[" + under + "]");
            source = "[" + rest + "]null";
        } else {
            chains.add("color=c=" + color + ":s=" + width + "x" + height + ":r=" + fps + ":d=" + n(total) + ",format=yuv420p[" + under + "]");
            source += hold(clip);
        }
        boolean cover = project.fit == Project.Fit.FILL;
        String out = stack(under, clip, source, 0, total, cover, tail, true);
        chains.add("[" + out + "]" + end.substring(1));
    }

    private boolean sameShape(Project.Clip clip) {
        if (clip.width == 0) return false;
        double[] size = visible(clip);
        return Math.abs(size[0] / size[1] - (double) width / height) < 0.01;
    }

    /** Size of the clip's picture after turning and cropping. */
    public static double[] visible(Project.Clip clip) {
        double w = clip.width > 0 ? clip.width : 1920, h = clip.height > 0 ? clip.height : 1080;
        if (clip.turn % 2 != 0) { double swap = w; w = h; h = swap; }
        return new double[]{Math.max(2, w * (1 - clip.cropLeft - clip.cropRight)), Math.max(2, h * (1 - clip.cropTop - clip.cropBottom))};
    }

    /** Size on a picture of {@code width} x {@code height} at size 1: as big as fits, or filling everything. */
    public static double[] fitted(Project.Clip clip, int width, int height, boolean cover) {
        if (cover) return new double[]{width, height};
        double[] size = visible(clip);
        double scale = Math.min(width / size[0], height / size[1]);
        return new double[]{size[0] * scale, size[1] * scale};
    }

    private static int even(double value) { return Math.max(4, (int) Math.round(value / 2) * 2); }

    /** Draws one clip over the picture called {@code under} and returns the new picture's label. */
    private String stack(String under, Project.Clip clip, String source, double start, double length, boolean cover, double tail, boolean held) throws IOException {
        double most = Math.clamp(clip.largest(), 0.02, 3);
        double[] fitted = fitted(clip, width, height, cover);
        int w = even(fitted[0] * most), h = even(fitted[1] * most);
        String exact = cover ? ",scale=" + w + ":" + h + ":force_original_aspect_ratio=increase:flags=bicubic,crop=" + w + ":" + h : ",scale=" + w + ":" + h + ":flags=bicubic";
        // Main clips were already held above; photos on layers are held after scaling, so they are scaled only once.
        String now = source + exact + (held ? "" : hold(clip)) + ",setsar=1";
        String paint = paint(clip, w, h);
        if (clip.photo && !paint.isEmpty()) {
            String a = label(), b = label(), m = label(), c = label();
            chains.add(now + ",format=yuva420p,split[" + a + "][" + b + "]");
            chains.add("[" + b + "]alphaextract[" + m + "]");
            chains.add("[" + a + "]format=yuv420p" + paint + ",scale=" + w + ":" + h + ",format=yuv420p[" + c + "]");
            now = "[" + c + "][" + m + "]alphamerge";
        } else {
            now += paint;
        }
        now += ",format=yuva420p";
        if (clip.key >= 0) now += ",chromakey=color=0x" + String.format("%06X", clip.key) + ":similarity=" + n(Math.max(0.01, clip.keyRange)) + ":blend=" + n(clip.keySoft);
        if (clip.mask != Mask.NONE) {
            String shape = label(), cutOut = label();
            chains.add("[" + image(clip.mask.image(w, h, clip.maskSoft)) + ":v]format=gray[" + shape + "]");
            if (clip.key >= 0) {
                String a = label(), b = label(), alpha = label(), both = label();
                chains.add(now + ",split[" + a + "][" + b + "]");
                chains.add("[" + b + "]alphaextract[" + alpha + "]");
                chains.add("[" + alpha + "][" + shape + "]blend=all_mode=multiply[" + both + "]");
                chains.add("[" + a + "][" + both + "]alphamerge[" + cutOut + "]");
            } else {
                chains.add(now + "[" + cutOut + "]");
                chains.add("[" + cutOut + "][" + shape + "]alphamerge[" + (cutOut = label()) + "]");
            }
            now = "[" + cutOut + "]null";
        }
        if (clip.opacity < 0.999f) now += ",lut=a=val*" + n(clip.opacity);
        now += ",tpad=stop_mode=clone:stop_duration=" + n(1 + tail) + ",trim=duration=" + n(length) + clip.fades(length - tail);
        String[] at = move(clip, start, length - tail, w, h, most);
        now += at[0] + ",setpts=PTS+" + n(start) + "/TB";
        String layer = label(), out = label();
        String over = "overlay=x='" + at[1] + "':y='" + at[2] + "':eof_action=pass";
        if (clip.blend == Blend.NORMAL || cover) {
            chains.add(now + "[" + layer + "]");
            chains.add("[" + under + "][" + layer + "]" + over + "[" + out + "]");
            return out;
        }
        // Mixing needs a full picture, so the layer is laid on a color that changes nothing.
        String canvas = label(), full = label(), below = label();
        chains.add("color=c=" + clip.blend.nothing + ":s=" + width + "x" + height + ":r=" + fps + ":d=" + n(length) + ",setpts=PTS+" + n(start) + "/TB[" + canvas + "]");
        chains.add(now + "[" + layer + "]");
        chains.add("[" + canvas + "][" + layer + "]" + over + ",format=gbrp[" + full + "]");
        chains.add("[" + under + "]format=gbrp[" + below + "]");
        // The first input is the one the "top" formulas change; for these modes the order makes no difference.
        chains.add("[" + below + "][" + full + "]blend=all_mode=" + clip.blend.mode + ":eof_action=pass:enable='between(t," + n(start) + "," + n(start + length) + ")',format=yuv420p[" + out + "]");
        return out;
    }

    /** Turning and resizing for an item drawn {@code w} x {@code h} big, then its corner on the picture. The filters run in the item's own time. */
    private String[] move(Place place, double start, double length, int w, int h, double most) {
        StringBuilder chain = new StringBuilder();
        String turn = place.formulaTurn(0, length);
        boolean turning = place.enter.turn.length() > 1 || place.leave.turn.length() > 1 || place.loop.turn.length() > 1 || place.keys.stream().anyMatch(key -> key.angle != 0);
        if (turning) chain.append(",rotate=a='").append(turn).append("':ow='2*ceil(hypot(iw,ih)/2)':oh=ow:c=black@0");
        else if (place.angle != 0) chain.append(",rotate=a=").append(n(Math.toRadians(place.angle))).append(":ow='2*ceil(rotw(").append(n(Math.toRadians(place.angle)))
                .append(")/2)':oh='2*ceil(roth(").append(n(Math.toRadians(place.angle))).append(")/2)':c=black@0");
        boolean growing = place.enter.size.length() > 1 || place.leave.size.length() > 1 || place.loop.size.length() > 1 || place.keys.stream().anyMatch(key -> key.size != place.keys.getFirst().size);
        if (growing) {
            String factor = "(" + place.formulaSize(0, length) + ")/" + n(most);
            chain.append(",scale=w='max(4,2*round(iw*").append(factor).append("/2))':h='max(4,2*round(ih*").append(factor).append("/2))':eval=frame:flags=bilinear");
        }
        String x = place.formulaX(start, length), y = place.formulaY(start, length);
        return new String[]{chain.toString(), "main_w*(" + x + ")-overlay_w/2", "main_h*(" + y + ")-overlay_h/2"};
    }

    /** Joins the pictures one after the other, through a transition where one was chosen. */
    private String joinVideo() {
        String current = "[v0]";
        for (int i = 1; i < project.clips.size(); i++) {
            String next = "[j" + i + "]";
            double transition = project.transitionAfter(i - 1);
            chains.add(current + "[v" + i + "]" + (transition > 0
                    ? "xfade=transition=" + project.clips.get(i - 1).transition.filter + ":duration=" + n(transition) + ":offset=" + n(project.startOf(i))
                    : "concat=n=2:v=1:a=0") + ",fps=" + fps + ",settb=AVTB" + next);
            current = next;
        }
        String out = label();
        chains.add(current + "null[" + out + "]");
        return out;
    }

    private String pictures(boolean onlyStart) throws IOException {
        for (int i = 0; i < project.clips.size(); i++) mainClip(i);
        String picture = joinVideo();
        double total = project.duration();
        for (Project.Clip layer : project.layers) {
            if (layer.start >= (onlyStart ? 0.02 : total)) continue;
            picture = layer(picture, layer, Math.min(layer.length(), total - layer.start));
        }
        return picture;
    }

    private String layer(String under, Project.Clip clip, double length) throws IOException {
        int in = clipInput(clip, 0);
        return stack(under, clip, "[" + in + ":v:0]" + prepare(clip), clip.start, length, false, 0, false);
    }

    /** Draws a text. Moving or typed ones become a short run of pictures. */
    private String text(String under, Project.Text text) throws IOException {
        double length = Math.min(text.length(), project.duration() - text.start);
        double most = text.largest();
        List<TextImage.Step> steps = TextImage.steps(text, width, height, most);
        if (steps.isEmpty() || length <= 0.02) return under;
        String out = label();
        int w = steps.getFirst().image().getWidth(), h = steps.getFirst().image().getHeight();
        if (steps.size() == 1 && !text.moves() && text.angle == 0 && text.opacity > 0.999f) {
            chains.add("[" + under + "][" + image(steps.getFirst().image()) + ":v]overlay=x=" + Math.round(text.x * width - w / 2f) + ":y=" + Math.round(text.y * height - h / 2f)
                    + ":enable='gte(t," + n(text.start) + ")*lt(t," + n(text.start + length) + ")'[" + out + "]");
            return out;
        }
        String chain;
        if (steps.size() == 1) {
            chain = "[" + image(steps.getFirst().image()) + ":v]format=yuva420p,loop=loop=-1:size=1:start=0,setpts=N/" + fps + "/TB,fps=" + fps;
        } else {
            StringBuilder list = new StringBuilder("ffconcat version 1.0\n");
            for (int i = 0; i < steps.size(); i++) {
                Path file = FFmpeg.tempFile(".png");
                temporary.add(file);
                ImageIO.write(steps.get(i).image(), "png", file.toFile());
                double until = i + 1 < steps.size() ? steps.get(i + 1).time() : Math.max(length, steps.get(i).time() + 0.1);
                list.append("file ").append(file.getFileName()).append("\nduration ").append(n(until - steps.get(i).time())).append('\n');
            }
            Path file = FFmpeg.tempFile(".txt");
            temporary.add(file);
            Files.writeString(file, list);
            chain = "[" + input("-f", "concat", "-i", file.toString()) + ":v]format=yuva420p,fps=" + fps + ",tpad=stop_mode=clone:stop_duration=" + n(length);
        }
        if (text.opacity < 0.999f) chain += ",lut=a=val*" + n(text.opacity);
        String[] at = move(text, text.start, length, w, h, most);
        String layer = label();
        chains.add(chain + ",trim=duration=" + n(length) + text.fades(length) + at[0] + ",setpts=PTS+" + n(text.start) + "/TB[" + layer + "]");
        chains.add("[" + under + "][" + layer + "]overlay=x='" + at[1] + "':y='" + at[2] + "':eof_action=pass[" + out + "]");
        return out;
    }

    // ---- sound ----

    private static String track(int input, int track, double speed, Voice voice, boolean clean, float volume) {
        StringBuilder chain = new StringBuilder("[" + input + ":a:" + track + "]asetpts=PTS-STARTPTS," + STEREO);
        if (clean) chain.append(',').append(Voice.CLEAN).append(',').append(STEREO);
        // Changing the pitch resamples, so the length and format are settled again afterwards.
        if (voice != Voice.NONE) chain.append(',').append(voice.filter).append(',').append(STEREO);
        for (; speed < 0.5; speed *= 2) chain.append(",atempo=0.5");
        for (; speed > 2; speed /= 2) chain.append(",atempo=2");
        if (speed != 1) chain.append(",atempo=").append(n(speed));
        return chain.append(",volume=").append(n(volume)).toString();
    }

    /** The clip's own sound, or null when it has none. */
    private String clipSound(Project.Clip clip) {
        if (!clip.audio || clip.photo || clip.volume == 0 && (!clip.split || clip.voiceVolume == 0)) return null;
        int in = clipInput(clip, 0);
        double length = clip.length(), fade = Math.min(0.5, length / 2);
        String chain;
        if (clip.split) {
            String game = label(), voice = label();
            chains.add(track(in, 1, clip.speed, Voice.NONE, false, clip.volume) + "[" + game + "]");
            chains.add(track(in, 2, clip.speed, clip.voice, clip.clean, clip.voiceVolume) + "[" + voice + "]");
            chain = "[" + game + "][" + voice + "]amix=inputs=2:normalize=0,alimiter=limit=0.97:level=0";
        } else {
            chain = track(in, 0, clip.speed, clip.voice, clip.clean, clip.volume);
        }
        chain += ",apad,atrim=duration=" + n(length);
        if (clip.fadeIn) chain += ",afade=t=in:st=0:d=" + n(fade);
        if (clip.fadeOut) chain += ",afade=t=out:st=" + n(length - fade) + ":d=" + n(fade);
        return chain;
    }

    private String delayed(String chain, double start) {
        String out = label();
        chains.add(chain + ",adelay=" + Math.round(start * 1000) + ":all=1[" + out + "]");
        return out;
    }

    /** Mixes every sound and returns the label. */
    private String sounds() {
        double total = project.duration();
        StringBuilder joined = new StringBuilder();
        for (Project.Clip clip : project.clips) {
            String out = label(), chain = clipSound(clip);
            chains.add((chain != null ? chain : "anullsrc=r=48000:cl=stereo,atrim=duration=" + n(clip.length()) + "," + STEREO) + "[" + out + "]");
            joined.append('[').append(out).append(']');
        }
        String main = label();
        chains.add(joined + "concat=n=" + project.clips.size() + ":v=0:a=1[" + main + "]");
        List<String> voices = new ArrayList<>(), songs = new ArrayList<>();
        for (Project.Clip layer : project.layers) {
            if (layer.start >= total) continue;
            String chain = clipSound(layer);
            if (chain != null) voices.add(delayed(chain, layer.start));
        }
        for (Project.Sound sound : project.sounds) {
            if (sound.start >= total) continue;
            double length = Math.min(sound.length, total - sound.start);
            int in;
            if (sound.loop && sound.full > 0.1) in = input("-stream_loop", "-1", "-ss", n(sound.offset % sound.full), "-t", n(length), "-vn", "-i", sound.path);
            else in = input("-ss", n(sound.offset), "-t", n(length), "-vn", "-i", sound.path);
            String chain = track(in, 0, 1, sound.voice, sound.clean, sound.volume);
            if (sound.fadeIn > 0) chain += ",afade=t=in:st=0:d=" + n(Math.min(sound.fadeIn, length));
            if (sound.fadeOut > 0) chain += ",afade=t=out:st=" + n(Math.max(0, length - sound.fadeOut)) + ":d=" + n(Math.min(sound.fadeOut, length));
            (sound.music ? songs : voices).add(delayed(chain, sound.start));
        }
        if (voices.isEmpty() && songs.isEmpty()) return main;
        if (project.duck && !songs.isEmpty()) {
            String song = join(songs), trigger = label(), quiet = label(), rest = label();
            chains.add("[" + main + "]asplit[" + trigger + "][" + rest + "]");
            String padded = label();
            chains.add("[" + song + "]apad,atrim=duration=" + n(total) + "[" + padded + "]");
            chains.add("[" + padded + "][" + trigger + "]sidechaincompress=threshold=0.02:ratio=8:attack=60:release=700[" + quiet + "]");
            main = rest;
            songs = List.of(quiet);
        }
        voices.addFirst(main);
        voices.addAll(songs);
        String mixed = label();
        chains.add("[" + String.join("][", voices) + "]amix=inputs=" + voices.size() + ":duration=first:normalize=0,alimiter=limit=0.95:level=0[" + mixed + "]");
        return mixed;
    }

    private String join(List<String> labels) {
        if (labels.size() == 1) return labels.getFirst();
        String out = label();
        chains.add("[" + String.join("][", labels) + "]amix=inputs=" + labels.size() + ":duration=longest:normalize=0[" + out + "]");
        return out;
    }

    private String graph() { return String.join(";", chains); }

    // ---- commands ----

    /** Raw BGRA pictures on standard output. Texts are left out; the editor draws them on top. Files put in {@code temporary} are needed while it runs. */
    static List<String> previewVideo(Project flat, int width, int height, int fps, boolean one, List<Path> temporary) throws IOException {
        Render render = new Render(flat, width, height, fps, temporary);
        render.args.addAll(List.of("-nostdin", "-loglevel", "error"));
        String picture = render.pictures(one);
        render.chains.add("[" + picture + "]format=bgra[out]");
        render.args.addAll(List.of("-filter_complex", render.graph(), "-map", "[out]"));
        if (one) render.args.addAll(List.of("-frames:v", "1"));
        render.args.addAll(List.of("-f", "rawvideo", "pipe:1"));
        return render.args;
    }

    /** Raw 48 kHz stereo sound on standard output. */
    static List<String> previewAudio(Project flat) {
        Render render = new Render(flat, 16, 16, 30, new ArrayList<>());
        render.args.addAll(List.of("-nostdin", "-loglevel", "error"));
        String sound = render.sounds();
        render.args.addAll(List.of("-filter_complex", render.graph(), "-map", "[" + sound + "]", "-f", "s16le", "-ar", "48000", "-ac", "2", "pipe:1"));
        return render.args;
    }

    /** Writes the finished video. Runs at low priority, so everything else stays quick meanwhile. */
    public static void export(Project project, Path output, int shortSide, int fps, int quality, String encoder,
                              DoubleConsumer progress, Consumer<Process> onStart) throws IOException {
        Project flat = project.flat();
        int width = flat.aspect.width(shortSide), height = flat.aspect.height(shortSide);
        List<Path> temporary = new ArrayList<>();
        Path partial = output.resolveSibling(output.getFileName() + ".part");
        temporary.add(partial);
        try {
            Render render = new Render(flat, width, height, fps, temporary);
            render.args.addAll(List.of("-y", "-filter_complex_threads", "2"));
            String picture = render.pictures(false);
            for (Project.Text text : flat.texts) picture = render.text(picture, text);
            String sound = render.sounds();
            render.chains.add("[" + picture + "]format=" + Encoders.pixelFormat(encoder) + "[out]");
            List<String> args = render.args;
            args.addAll(List.of("-filter_complex", render.graph(), "-map", "[out]", "-map", "[" + sound + "]"));
            args.addAll(Encoders.export(encoder, width, height, fps, quality));
            args.addAll(List.of("-c:a", "aac", "-b:a", "192k", "-t", n(flat.duration()), "-movflags", "+faststart", "-f", "mp4", partial.toString()));
            double total = Math.max(0.1, flat.duration());
            FFmpeg.runWithProgress(args, seconds -> progress.accept(Math.clamp(seconds / total, 0, 1)), onStart);
            Files.move(partial, output);
        } finally {
            for (Path path : temporary) Files.deleteIfExists(path);
        }
    }

    /** Saves one moment as a picture. */
    public static void picture(Project project, double time, Path output, int shortSide) throws IOException {
        Project flat = project.from(time);
        List<Path> temporary = new ArrayList<>();
        try {
            Render render = new Render(flat, project.aspect.width(shortSide), project.aspect.height(shortSide), 30, temporary);
            render.args.addAll(List.of("-nostdin", "-loglevel", "error", "-y"));
            for (Project.Text text : flat.texts) {
                text.start -= time;
                text.end -= time;
                if (text.start >= 0) continue;
                text.whole = text.length();
                text.skipped = -text.start;
                text.start = 0;
            }
            String picture = render.pictures(true);
            for (Project.Text text : flat.texts) if (text.start <= 0.01 && text.end > 0.03) picture = render.text(picture, text);
            render.args.addAll(List.of("-filter_complex", render.graph(), "-map", "[" + picture + "]", "-frames:v", "1", output.toString()));
            FFmpeg.run(render.args, 60);
        } finally {
            for (Path path : temporary) Files.deleteIfExists(path);
        }
    }
}
