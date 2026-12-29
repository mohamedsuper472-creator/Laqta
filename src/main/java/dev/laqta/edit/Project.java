package dev.laqta.edit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.laqta.core.Log;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Everything on the editor's timeline. Plain data, so undo is just a stack of copies. */
public final class Project {
    private static final Gson GSON = new GsonBuilder().create();
    public static final double MIN_CLIP = 0.1;

    public enum Aspect {
        WIDE(16, 9), TALL(9, 16), SQUARE(1, 1), PORTRAIT(4, 5), CLASSIC(4, 3), CINEMA(21, 9);

        public final int w, h;

        Aspect(int w, int h) { this.w = w; this.h = h; }

        public String label() { return w + ":" + h; }

        /** Picture size whose shorter side is {@code shortSide}. */
        public int width(int shortSide) { return even(w >= h ? (double) shortSide * w / h : shortSide); }
        public int height(int shortSide) { return even(h > w ? (double) shortSide * h / w : shortSide); }

        private static int even(double value) { return (int) Math.round(value / 2) * 2; }
    }

    /** What happens when a video has another shape than the project. */
    public enum Fit { FILL, BLUR, BLACK, WHITE }

    public static final class Clip extends Place {
        public String path;
        public double sourceDuration, in, out;
        /** Only for layers: seconds on the timeline. */
        public double start;
        public int width, height;
        /** A picture: it has no length of its own. */
        public boolean photo;
        public boolean audio;
        /** The file holds the computer's sound and the microphone separately. */
        public boolean split;
        public double speed = 1;
        public Curve curve = Curve.NONE;
        /** Part of the curve this clip uses; a cut leaves each half with its own part. */
        public double curveFrom = 0, curveTo = 1;
        public float volume = 1;
        /** Only used when {@link #split} is set; then {@link #volume} is the computer's sound alone. */
        public float voiceVolume = 1;
        public Voice voice = Voice.NONE;
        /** Removes noise around a voice. */
        public boolean clean;
        public Look look = Look.NONE;
        public Effect effect = Effect.NONE;
        /** Leads into the next clip. */
        public Transition transition = Transition.NONE;
        public double transitionTime = 0.6;
        public float brightness, contrast = 1, saturation = 1, zoom = 1;
        public float warmth, tint, sharpness, vignette, grain;
        public float cropLeft, cropTop, cropRight, cropBottom;
        public boolean mirror, stabilize;
        /** Quarter turns clockwise. */
        public int turn;
        public boolean fadeIn, fadeOut;
        public Mask mask = Mask.NONE;
        public float maskSoft;
        public Blend blend = Blend.NORMAL;
        /** The color to see through, or -1. */
        public int key = -1;
        public float keyRange = 0.25f, keySoft = 0.08f;

        private double part(double from, double to) {
            // Length of the given part of the curve, for one second of video.
            double sum = 0;
            for (int i = 0; i < 10; i++) {
                double a = Math.max(from, i / 10.0), b = Math.min(to, (i + 1) / 10.0);
                if (b > a) sum += (b - a) / curve.speeds[i];
            }
            return sum;
        }

        public double length() {
            double plain = (out - in) / speed;
            return curve == Curve.NONE ? plain : plain * part(curveFrom, curveTo) / (curveTo - curveFrom);
        }

        /** Place in the file, in seconds, that shows after {@code local} seconds of this clip. */
        public double sourceAt(double local) {
            if (curve == Curve.NONE) return in + local * speed;
            double low = curveFrom, high = curveTo, scale = (out - in) / speed / (curveTo - curveFrom);
            for (int i = 0; i < 40; i++) {
                double middle = (low + high) / 2;
                if (part(curveFrom, middle) * scale < local) low = middle; else high = middle;
            }
            return in + (low - curveFrom) / (curveTo - curveFrom) * (out - in);
        }

        /** Removes {@code seconds} from the front, for playing from the middle. */
        void skip(double seconds) {
            if (whole == 0) whole = length();
            in += seconds * speed;
            fadeIn = false;
            skipped += seconds;
        }

        public boolean filtered() {
            return look != Look.NONE || effect != Effect.NONE || brightness != 0 || contrast != 1 || saturation != 1 || warmth != 0 || tint != 0
                    || sharpness != 0 || vignette != 0 || grain != 0;
        }

        @Override
        void repair() {
            super.repair();
            if (look == null) look = Look.NONE;
            if (effect == null) effect = Effect.NONE;
            if (voice == null) voice = Voice.NONE;
            if (transition == null) transition = Transition.NONE;
            if (curve == null) curve = Curve.NONE;
            if (mask == null) mask = Mask.NONE;
            if (blend == null) blend = Blend.NORMAL;
        }
    }

    public static final class Text extends Place {
        /** How the letters arrive. */
        public enum Letters { ALL, TYPED, WORDS, KARAOKE }

        public String value = "";
        public double start, end;
        public String font = "Tajawal Black";
        public int color = 0xFFFFFF;
        /** Second color of the letters from top to bottom, or -1. */
        public int color2 = -1;
        public int outline = 0x000000;
        /** Fraction of the letter height. */
        public float outlineWidth = 0.12f;
        /** Light around the letters, or -1. */
        public int glow = -1;
        public boolean shadow;
        /** Color of the box behind the text, or -1. */
        public int box = -1;
        public Letters letters = Letters.ALL;

        public Text() {
            y = 0.8f;
            // Letter height as a fraction of the shorter side of the picture.
            size = 0.09f;
        }

        public double length() { return end - start; }
    }

    /** A sound effect, a song or a voice-over. */
    public static final class Sound {
        public String path, name;
        public double start, length, offset;
        /** Length of the whole file. */
        public double full;
        public float volume = 1;
        public boolean music, clean, loop;
        public Voice voice = Voice.NONE;
        public double fadeIn, fadeOut;
    }

    public List<Clip> clips = new ArrayList<>();
    /** Videos, photos and stickers on top of the main video; later ones are in front. */
    public List<Clip> layers = new ArrayList<>();
    public List<Text> texts = new ArrayList<>();
    public List<Sound> sounds = new ArrayList<>();
    public Aspect aspect = Aspect.WIDE;
    public Fit fit = Fit.FILL;
    /** Music gets quieter while the videos have sound. */
    public boolean duck;
    /** Moments to cut on, in seconds. */
    public List<Double> beats = new ArrayList<>();

    public double duration() { return clips.stream().mapToDouble(Clip::length).sum(); }

    public double startOf(int index) {
        double start = 0;
        for (int i = 0; i < index; i++) start += clips.get(i).length();
        return start;
    }

    /** Length of the transition after clip {@code index}. The next clip starts underneath it, so nothing on the timeline moves. */
    public double transitionAfter(int index) {
        if (index < 0 || index + 1 >= clips.size()) return 0;
        Clip clip = clips.get(index);
        if (clip.transition == Transition.NONE) return 0;
        return Math.min(clip.transitionTime, 0.9 * Math.min(clip.length(), clips.get(index + 1).length()));
    }

    /** Index of the clip playing at {@code time}, or -1 when the timeline is empty. */
    public int clipAt(double time) {
        double start = 0;
        for (int i = 0; i < clips.size(); i++) {
            start += clips.get(i).length();
            if (time < start) return i;
        }
        return clips.size() - 1;
    }

    /** Cuts {@code left} after {@code local} seconds and returns the second half, or null when too close to an edge. */
    private static Clip cut(Clip left, double local) {
        double length = left.length();
        if (local < MIN_CLIP || length - local < MIN_CLIP) return null;
        Clip right = copy(left, Clip.class);
        double cut = left.sourceAt(local);
        if (left.curve != Curve.NONE) {
            double middle = left.curveFrom + (cut - left.in) / (left.out - left.in) * (left.curveTo - left.curveFrom);
            left.curveTo = right.curveFrom = middle;
        }
        left.out = right.in = cut;
        left.fadeOut = right.fadeIn = false;
        left.transition = Transition.NONE;
        shareMovement(left, right, local);
        right.start = left.start + local;
        return right;
    }

    private static void shareMovement(Place left, Place right, double local) {
        if (!left.keys.isEmpty()) {
            left.addKey(local, 0);
            right.keys.clear();
            for (Place.Key key : left.keys) {
                if (key.t < local - 0.001) continue;
                Place.Key moved = copy(key, Place.Key.class);
                moved.t -= local;
                right.keys.add(moved);
            }
            left.keys.removeIf(key -> key.t > local + 0.051);
        }
        left.leave = Anim.NONE;
        right.enter = Anim.NONE;
    }

    /** Cuts the clip under {@code time} in two. */
    public boolean split(double time) {
        int index = clipAt(time);
        if (index < 0) return false;
        Clip right = cut(clips.get(index), time - startOf(index));
        if (right == null) return false;
        clips.add(index + 1, right);
        return true;
    }

    public boolean splitLayer(int index, double time) {
        Clip layer = layers.get(index);
        Clip right = cut(layer, time - layer.start);
        if (right == null) return false;
        layers.add(index + 1, right);
        return true;
    }

    public boolean splitText(int index, double time) {
        Text left = texts.get(index);
        if (time - left.start < MIN_CLIP || left.end - time < MIN_CLIP) return false;
        Text right = copy(left, Text.class);
        shareMovement(left, right, time - left.start);
        left.end = right.start = time;
        texts.add(index + 1, right);
        return true;
    }

    public boolean splitSound(int index, double time) {
        Sound left = sounds.get(index);
        double local = time - left.start;
        if (local < MIN_CLIP || left.length - local < MIN_CLIP) return false;
        Sound right = copy(left, Sound.class);
        right.start = time;
        right.offset += local;
        right.length -= local;
        right.fadeIn = 0;
        left.length = local;
        left.fadeOut = 0;
        sounds.add(index + 1, right);
        return true;
    }

    /** Turns changing speeds into several clips of one speed each, which is what gets played and saved. */
    Project flat() {
        Project flat = copy();
        flat.clips = flatten(clips);
        flat.layers = flatten(layers);
        return flat;
    }

    private static List<Clip> flatten(List<Clip> clips) {
        List<Clip> flat = new ArrayList<>();
        for (Clip clip : clips) {
            if (clip.curve == Curve.NONE) {
                flat.add(copy(clip, Clip.class));
                continue;
            }
            double total = clip.length(), done = 0, span = clip.curveTo - clip.curveFrom;
            List<Clip> parts = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                double a = Math.max(clip.curveFrom, i / 10.0), b = Math.min(clip.curveTo, (i + 1) / 10.0);
                if (b - a < 1e-4) continue;
                Clip part = copy(clip, Clip.class);
                part.curve = Curve.NONE;
                part.in = clip.in + (a - clip.curveFrom) / span * (clip.out - clip.in);
                part.out = clip.in + (b - clip.curveFrom) / span * (clip.out - clip.in);
                part.speed = clip.speed * clip.curve.speeds[i];
                part.transition = Transition.NONE;
                part.fadeIn = part.fadeOut = false;
                part.skipped = done;
                part.whole = total;
                part.start = clip.start + done;
                done += part.length();
                parts.add(part);
            }
            parts.getFirst().fadeIn = clip.fadeIn;
            parts.getLast().fadeOut = clip.fadeOut;
            parts.getLast().transition = clip.transition;
            flat.addAll(parts);
        }
        return flat;
    }

    /** The rest of the project from {@code time} on, for playing from the middle. */
    public Project from(double time) {
        Project rest = flat();
        double skip = Math.clamp(time, 0, Math.max(0, duration() - 0.04));
        double left = skip;
        while (rest.clips.size() > 1 && rest.clips.getFirst().length() <= left) left -= rest.clips.removeFirst().length();
        if (left > 0 && !rest.clips.isEmpty()) rest.clips.getFirst().skip(left);
        rest.layers.removeIf(layer -> layer.start + layer.length() <= skip + 0.01);
        for (Clip layer : rest.layers) {
            layer.start -= skip;
            if (layer.start >= 0) continue;
            layer.skip(-layer.start);
            layer.start = 0;
        }
        for (Sound sound : rest.sounds) {
            sound.start -= skip;
            if (sound.start >= 0) continue;
            sound.offset -= sound.start;
            sound.length += sound.start;
            sound.fadeIn = Math.max(0, sound.fadeIn + sound.start);
            sound.start = 0;
        }
        rest.sounds.removeIf(sound -> sound.length <= 0.02);
        return rest;
    }

    public boolean sameAs(Project other) { return GSON.toJson(this).equals(GSON.toJson(other)); }

    public Project copy() { return copy(this, Project.class); }

    public static <T> T copy(T value, Class<T> type) { return GSON.fromJson(GSON.toJson(value), type); }

    public void save(Path file) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(this));
        } catch (IOException e) {
            Log.warn("Could not save the project", e);
        }
    }

    private static boolean missing(String path) { return path == null || !Files.exists(Path.of(path)); }

    /** Loads a project, leaving out videos that were deleted. Returns null if there is none. */
    public static Project load(Path file) {
        if (!Files.exists(file)) return null;
        try {
            String text = Files.readString(file);
            Project project = GSON.fromJson(upgrade(text), Project.class);
            if (project == null || project.clips == null || project.texts == null) return null;
            if (project.layers == null) project.layers = new ArrayList<>();
            if (project.sounds == null) project.sounds = new ArrayList<>();
            if (project.beats == null) project.beats = new ArrayList<>();
            project.clips.removeIf(clip -> missing(clip.path));
            project.layers.removeIf(clip -> missing(clip.path));
            project.sounds.removeIf(sound -> missing(sound.path));
            if (project.aspect == null) project.aspect = Aspect.WIDE;
            if (project.fit == null) project.fit = Fit.FILL;
            project.clips.forEach(Clip::repair);
            project.layers.forEach(Clip::repair);
            for (Text text1 : project.texts) {
                text1.repair();
                if (text1.letters == null) text1.letters = Text.Letters.ALL;
            }
            for (Sound sound : project.sounds) {
                if (sound.voice == null) sound.voice = Voice.NONE;
                if (sound.full == 0) sound.full = sound.offset + sound.length;
            }
            return project.clips.isEmpty() ? null : project;
        } catch (IOException | RuntimeException e) {
            Log.warn("Could not open the last project", e);
            return null;
        }
    }

    /** Projects from before version 2 kept a few things under other names. */
    private static JsonObject upgrade(String text) {
        JsonObject root = GSON.fromJson(text, JsonObject.class);
        if (root.has("fill") && !root.has("fit")) root.addProperty("fit", root.get("fill").getAsBoolean() ? "FILL" : "BLACK");
        if (root.has("texts")) root.getAsJsonArray("texts").forEach(item -> {
            JsonObject old = item.getAsJsonObject();
            if (old.has("box") && old.getAsJsonPrimitive("box").isBoolean()) old.addProperty("box", old.get("box").getAsBoolean() ? 0 : -1);
        });
        if (root.has("music") && root.has("clips")) {
            Sound song = new Sound();
            song.path = root.get("music").getAsString();
            song.name = Path.of(song.path).getFileName().toString();
            song.music = song.loop = true;
            song.length = GSON.fromJson(root, Project.class).duration();
            if (root.has("musicVolume")) song.volume = root.get("musicVolume").getAsFloat();
            if (root.has("musicOffset")) song.offset = root.get("musicOffset").getAsDouble();
            root.getAsJsonArray("sounds").add(GSON.toJsonTree(song));
        }
        return root;
    }
}
