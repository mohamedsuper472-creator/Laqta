package dev.laqta.edit;

import dev.laqta.core.Lang;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

/**
 * Ready edits. Each takes the player's own clips and cuts, colors, titles and scores them. The result
 * is a normal project, so everything in it can still be changed.
 */
public enum Template {
    HIGHLIGHTS("full_power", Project.Aspect.WIDE, 2, 12), STORY("sunny_ride", Project.Aspect.TALL, 4, 8), EPIC("big_moment", Project.Aspect.CINEMA, 4, 10),
    FUNNY("small_steps", Project.Aspect.WIDE, 4, 8), CALM("easy_evening", Project.Aspect.WIDE, 4, 7), HORROR("deep_shadow", Project.Aspect.WIDE, 4, 7),
    RETRO("night_drive", Project.Aspect.CLASSIC, 4, 9), QUICK("street_bounce", Project.Aspect.TALL, 1, 16), TOP_FIVE("full_power", Project.Aspect.WIDE, 8, 5),
    SLOW_MOMENT("big_moment", Project.Aspect.WIDE, 8, 4);

    public final String song;
    public final Project.Aspect aspect;
    /** Length of a piece in beats of the song. */
    private final int beats, pieces;

    Template(String song, Project.Aspect aspect, int beats, int pieces) {
        this.song = song;
        this.aspect = aspect;
        this.beats = beats;
        this.pieces = pieces;
    }

    private static <T> T pick(int index, List<T> values) { return values.get(index % values.size()); }

    private static String tr(String key) { return Lang.tr("laqta.template.text." + key); }

    private static Project.Text add(Project project, TextStyle style, String value, double start, double end) {
        Project.Text text = style.make(value);
        text.start = Math.max(0, start);
        text.end = Math.min(project.duration(), end);
        if (text.end - text.start > 0.3) project.texts.add(text);
        return text;
    }

    private static void sound(Project project, String id, double at, float volume) throws IOException {
        if (at < 0 || at >= project.duration() - 0.2) return;
        for (List<Sounds.Item> items : Sounds.categories().values()) for (Sounds.Item item : items) if (item.id().equals(id)) {
            Project.Sound sound = new Project.Sound();
            sound.path = Sounds.file(item, dev.laqta.core.App.get().dataDir).toString();
            sound.name = "sound:" + id;
            sound.start = at;
            sound.length = sound.full = dev.laqta.core.FFmpeg.probe(java.nio.file.Path.of(sound.path)).duration();
            sound.volume = volume;
            project.sounds.add(sound);
            return;
        }
    }

    /** Slow; not for a drawing thread. {@code sources} are untouched clips. */
    public Project build(List<Project.Clip> sources) throws IOException {
        Project project = new Project();
        project.aspect = aspect;
        project.fit = aspect == Project.Aspect.TALL ? Project.Fit.BLUR : Project.Fit.FILL;
        Content.Song music = Content.SONGS.stream().filter(item -> item.id().equals(song)).findFirst().orElseThrow();
        double beat = 60.0 / music.bpm(), length = beat * beats;
        double all = sources.stream().mapToDouble(Project.Clip::length).sum();
        int count = Math.clamp((int) (all / length), 1, Math.max(pieces, sources.size()));
        count = Math.max(count, Math.min(sources.size(), 24));
        for (int i = 0; i < count; i++) {
            // Pieces are spread over all videos evenly and stay in order.
            double at = all * (i + 0.5) / count;
            Project.Clip source = sources.getLast();
            for (Project.Clip clip : sources) {
                if (at < clip.length()) { source = clip; break; }
                at -= clip.length();
            }
            at = Math.min(at, source.length());
            Project.Clip piece = Project.copy(source, Project.Clip.class);
            double wanted = this == SLOW_MOMENT && i == count - 1 ? length * 0.8 : length, half = Math.min(wanted, source.length()) / 2;
            double middle = Math.clamp(at, half, source.length() - half);
            if (source.photo) {
                piece.in = 0;
                piece.out = length;
            } else {
                piece.in = source.in + middle - half;
                piece.out = source.in + middle + half;
            }
            piece.transition = Transition.NONE;
            project.clips.add(piece);
        }
        for (int i = 0; i < count; i++) dress(project.clips.get(i), i, count);
        titles(project, beat);
        Project.Sound song = new Project.Sound();
        song.path = Content.songFile(music.id()).toString();
        song.name = "song:" + music.id();
        song.full = dev.laqta.core.FFmpeg.probe(java.nio.file.Path.of(song.path)).duration();
        song.length = project.duration();
        song.music = song.loop = true;
        song.volume = 0.7f;
        song.fadeOut = Math.min(1.5, song.length / 3);
        project.sounds.add(song);
        project.duck = this == STORY || this == FUNNY || this == TOP_FIVE;
        for (double at = 0; at < project.duration(); at += beat) project.beats.add(at);
        return project;
    }

    private void dress(Project.Clip clip, int i, int count) {
        boolean last = i == count - 1;
        switch (this) {
            case HIGHLIGHTS -> {
                clip.look = Look.VIVID;
                clip.effect = pick(i, List.of(Effect.PUNCH_IN, Effect.NONE, Effect.BEAT, Effect.NONE, Effect.SHAKE));
                clip.transition = pick(i, List.of(Transition.NONE, Transition.WHITE, Transition.NONE, Transition.ZOOM));
                clip.transitionTime = 0.25;
                clip.volume = 0.5f;
            }
            case STORY -> {
                clip.transition = pick(i, List.of(Transition.SMOOTH_LEFT, Transition.ZOOM, Transition.SMOOTH_RIGHT));
                clip.transitionTime = 0.35;
                clip.effect = i % 2 == 0 ? Effect.ZOOM_IN : Effect.NONE;
            }
            case EPIC -> {
                clip.look = Look.TEAL;
                clip.effect = pick(i, List.of(Effect.ZOOM_IN, Effect.ZOOM_OUT));
                clip.vignette = 0.5f;
                clip.transition = pick(i, List.of(Transition.BLACK, Transition.NONE, Transition.FADE));
                clip.volume = 0.35f;
            }
            case FUNNY -> {
                clip.effect = pick(i, List.of(Effect.NONE, Effect.PUNCH_IN, Effect.NONE, Effect.SWING, Effect.FISHEYE));
                clip.transition = pick(i, List.of(Transition.NONE, Transition.CIRCLE_CLOSE, Transition.SLIDE_LEFT));
                clip.transitionTime = 0.3;
            }
            case CALM -> {
                clip.look = Look.SUNSET;
                clip.effect = i % 2 == 0 ? Effect.ZOOM_IN : Effect.DREAM;
                clip.transition = Transition.DISSOLVE;
                clip.transitionTime = 1;
                clip.volume = 0.4f;
            }
            case HORROR -> {
                clip.look = Look.MOON;
                clip.effect = pick(i, List.of(Effect.OLD_FILM, Effect.GLITCH, Effect.ZOOM_IN));
                clip.vignette = 0.8f;
                clip.transition = pick(i, List.of(Transition.BLACK, Transition.NONE));
            }
            case RETRO -> {
                clip.look = Look.PURPLE;
                clip.effect = Effect.VHS;
                clip.transition = pick(i, List.of(Transition.BLINDS, Transition.WIND, Transition.NONE));
                clip.transitionTime = 0.4;
                clip.volume = 0.4f;
            }
            case QUICK -> {
                clip.look = Look.VIVID;
                clip.effect = pick(i, List.of(Effect.PUNCH_IN, Effect.NONE, Effect.RGB_SPLIT, Effect.NONE));
                clip.volume = 0.4f;
            }
            case TOP_FIVE -> {
                clip.transition = Transition.WHITE;
                clip.transitionTime = 0.4;
                clip.effect = Effect.PUNCH_IN;
            }
            case SLOW_MOMENT -> {
                clip.look = last ? Look.DRAMA : Look.CINEMA;
                if (last) {
                    clip.speed = 0.4;
                    clip.effect = Effect.ZOOM_IN;
                } else if (!clip.photo) {
                    clip.curve = Curve.FAST_START;
                }
                clip.transition = Transition.FADE;
                clip.volume = 0.5f;
            }
        }
        if (last) {
            clip.transition = Transition.NONE;
            clip.fadeOut = true;
        }
    }

    private void titles(Project project, double beat) throws IOException {
        double end = project.duration();
        switch (this) {
            case HIGHLIGHTS -> { add(project, TextStyle.FIRE, tr("highlights"), 0, beat * 4); sound(project, "bass_drop", 0, 0.5f); sound(project, "whoosh", beat * 4 - 0.4, 0.5f); }
            case STORY -> { add(project, TextStyle.TITLE, tr("story"), 0, beat * 4); add(project, TextStyle.LABEL, tr("follow"), end - 2.5, end); }
            case EPIC -> { add(project, TextStyle.CINEMA, tr("epic"), 0.3, beat * 8); sound(project, "cinematic_hit", 0, 0.8f); }
            case FUNNY -> { add(project, TextStyle.LAUGH, tr("funny"), 0, beat * 4); sound(project, "boing", project.startOf(Math.min(1, project.clips.size() - 1)), 0.7f); sound(project, "rimshot", end - 1.6, 0.7f); }
            case CALM -> { add(project, TextStyle.CINEMA, tr("calm"), 0.5, 5); }
            case HORROR -> { Project.Text text = add(project, TextStyle.CINEMA, tr("horror"), 0.4, 4.5); text.color = 0xD01B1B; text.loop = Anim.Loop.TREMBLE; sound(project, "heartbeat", 0, 0.8f); }
            case RETRO -> { add(project, TextStyle.NEON_PINK, tr("retro"), 0, beat * 6); sound(project, "tape_stop", end - 1.4, 0.5f); }
            case QUICK -> { add(project, TextStyle.WORD_BY_WORD, tr("quick"), 0, beat * 6); }
            case TOP_FIVE -> {
                int count = project.clips.size();
                for (int i = 0; i < count; i++) {
                    double at = project.startOf(i);
                    add(project, TextStyle.COUNTER, "#" + (count - i), at, at + project.clips.get(i).length());
                    sound(project, "whoosh_fast", at, 0.6f);
                }
            }
            case SLOW_MOMENT -> {
                double at = project.startOf(project.clips.size() - 1);
                add(project, TextStyle.WORD_BY_WORD, tr("slow_moment"), at + 0.3, end);
                sound(project, "boom", at, 0.8f);
            }
        }
    }

    public String id() { return name().toLowerCase(Locale.ROOT); }
}
