package dev.laqta.studio;

import dev.laqta.audio.VoiceNote;
import dev.laqta.capture.Recorder;
import dev.laqta.core.FFmpeg;
import dev.laqta.core.Log;
import dev.laqta.edit.Anim;
import dev.laqta.edit.Content;
import dev.laqta.edit.Curve;
import dev.laqta.edit.Library;
import dev.laqta.edit.Place;
import dev.laqta.edit.Player;
import dev.laqta.edit.Project;
import dev.laqta.edit.Template;
import dev.laqta.edit.TextStyle;
import dev.laqta.edit.Tools;
import dev.laqta.edit.Transition;

import java.awt.Rectangle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

import static dev.laqta.studio.Studio.tr;

/** The editor: keeps the project, what is selected and the way back, and does the tools' work. */
final class Editor implements Studio.Page {
    enum Kind { NONE, CLIP, LAYER, TEXT, SOUND, JOINT }

    final Studio studio;
    Project project;
    private final Path file;
    private final Deque<Project> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private Project saved;
    private boolean changed;
    Kind kind = Kind.NONE;
    int index;
    double time;
    boolean snap = true;
    private Player player;
    private final Preview preview = new Preview(this);
    final Timeline timeline = new Timeline(this);
    final Browser browser = new Browser(this);
    private final Inspector inspector = new Inspector(this);
    private Object copied;
    private VoiceNote note;
    private double noteFrom;
    /** Set while the next click on the picture chooses a color. */
    boolean picking;

    Editor(Studio studio, Project project, Path file) {
        this.studio = studio;
        this.project = project;
        this.file = file;
        saved = project.copy();
    }

    // ---- what is selected ----

    void select(Kind kind, int index) {
        boolean moves = clip() != null && clip().moves();
        this.kind = kind;
        this.index = index;
        picking = false;
        if (moves || clip() != null && clip().moves()) refresh = true;
    }

    private void checkSelection() {
        int size = switch (kind) {
            case NONE -> 0;
            case CLIP -> project.clips.size();
            case JOINT -> project.clips.size() - 1;
            case LAYER -> project.layers.size();
            case TEXT -> project.texts.size();
            case SOUND -> project.sounds.size();
        };
        if (index >= size) select(Kind.NONE, 0);
    }

    /** The selected video, photo or sticker, or null. */
    Project.Clip clip() {
        List<Project.Clip> list = kind == Kind.CLIP ? project.clips : kind == Kind.LAYER ? project.layers : List.of();
        return index < list.size() ? list.get(index) : null;
    }
    Project.Text text() { return kind == Kind.TEXT ? project.texts.get(index) : null; }
    Project.Sound sound() { return kind == Kind.SOUND ? project.sounds.get(index) : null; }
    Place place() { return kind == Kind.TEXT ? text() : clip(); }

    double start(Kind kind, int index) {
        return switch (kind) {
            case CLIP, JOINT -> project.startOf(index);
            case LAYER -> project.layers.get(index).start;
            case TEXT -> project.texts.get(index).start;
            case SOUND -> project.sounds.get(index).start;
            default -> 0;
        };
    }

    double length(Kind kind, int index) {
        return switch (kind) {
            case CLIP -> project.clips.get(index).length();
            case LAYER -> project.layers.get(index).length();
            case TEXT -> project.texts.get(index).length();
            case SOUND -> project.sounds.get(index).length;
            default -> 0;
        };
    }

    double local() { return time - start(kind, index); }

    boolean under() { return kind != Kind.NONE && kind != Kind.JOINT && local() >= -0.001 && local() < length(kind, index) + 0.001; }

    /** The selected clip or layer, else the clip under the playhead. */
    Project.Clip target() {
        Project.Clip clip = clip();
        if (clip != null) return clip;
        int at = project.clipAt(time);
        if (at < 0) return null;
        select(Kind.CLIP, at);
        return project.clips.get(at);
    }

    // ---- changes ----

    /** Call after changing the project. Everything done during one drag becomes one step back. */
    void touch() {
        changed = true;
        refresh = true;
    }

    /** For texts, which the editor draws itself. */
    void touchText() { changed = true; }

    private boolean refresh = true;

    private void commit() {
        changed = false;
        if (project.sameAs(saved)) return;
        undo.push(saved);
        while (undo.size() > 60) undo.removeLast();
        redo.clear();
        saved = project.copy();
        project.save(file);
        if (playing()) play();
    }

    private void step(Deque<Project> from, Deque<Project> to) {
        if (from.isEmpty()) return;
        to.push(saved);
        saved = from.pop();
        project = saved.copy();
        project.save(file);
        checkSelection();
        time = Math.min(time, project.duration());
        refresh = true;
        if (playing()) play();
    }

    void undo() { step(undo, redo); }
    void redo() { step(redo, undo); }
    boolean canUndo() { return !undo.isEmpty(); }
    boolean canRedo() { return !redo.isEmpty(); }

    // ---- playing ----

    boolean playing() { return player != null && player.isPlaying(); }
    boolean waiting() { return playing() && !player.isMoving(); }
    boolean recordingVoice() { return note != null; }

    void play() {
        if (player == null || project.clips.isEmpty()) return;
        if (time >= project.duration() - 0.05) time = 0;
        player.play(project, time);
    }

    private double showFrom, showUntil;

    /** Plays a short part to show something new, then goes back. */
    void show(double from, double to) {
        double back = showUntil > 0 && playing() ? showFrom : time;
        seek(from);
        play();
        showFrom = back;
        showUntil = Math.min(to, project.duration() - 0.1);
    }

    void pause() {
        showUntil = 0;
        if (note != null) stopVoice();
        if (player != null) player.pause();
        refresh = true;
    }

    void toggle() {
        if (playing()) pause(); else play();
    }

    void seek(double to) {
        if (note != null) stopVoice();
        showUntil = 0;
        double next = Math.clamp(to, 0, project.duration());
        if (next == time && !playing()) return;
        time = next;
        if (playing()) player.pause();
        refresh = true;
    }

    /** Pictures a second of the smoothest video used; known soon after it was added. */
    double rate() {
        double most = 0;
        for (var list : List.of(project.clips, project.layers)) for (Project.Clip clip : list) {
            if (clip.photo) continue;
            var info = studio.app.library.info(Path.of(clip.path));
            if (info.isDone() && !info.isCompletedExceptionally() && info.join() != null) most = Math.max(most, info.join().fps());
        }
        return most;
    }

    long nextPicture() { return player == null ? 30 : player.next(); }

    /** Shows only the video, as large as it goes. */
    boolean wide;
    private boolean wideDrawn;

    /** Makes the player fit the size the picture has on the screen. */
    void fit(int width, int height) {
        int fps = Player.rate(rate());
        if (player != null && player.width == width && player.height == height && player.fps == fps) return;
        boolean going = playing();
        if (player != null) player.close();
        player = new Player(width, height, fps, () -> studio.stage.post(() -> { }));
        refresh = true;
        if (going) play();
    }

    /** Fetches the newest picture. */
    boolean update(int[] pixels) {
        boolean going = playing(), fresh = player.update(pixels);
        if (going) {
            time = Math.min(player.position(), project.duration());
            if (!playing()) pause();
            else if (showUntil > 0 && time >= showUntil) {
                double back = showFrom;
                pause();
                seek(back);
                showUntil = 0;
            }
        }
        return fresh;
    }

    // ---- the page ----

    private Rectangle picture = new Rectangle(), area = new Rectangle();
    private int ticks;

    /** While playing only the video is drawn again, and every few pictures the timeline too. */
    @Override
    public Rectangle moving() {
        if (!playing() || note != null || wide != wideDrawn) return null;
        return !wide && ticks % 8 == 7 ? area : picture;
    }

    private static final float TOP = 50, LEFT = 322, RIGHT = 272;

    private float bottom(Ui ui) { return Math.max(236, ui.height * 0.37f); }

    @Override
    public void tick(Ui ui) {
        if (wide) {
            preview.draw(ui, 0, 0, ui.width, ui.height);
            if (!playing()) ui.wakeIn(1);
            return;
        }
        float bottom = bottom(ui);
        // Buttons there must not react to an event that is not one.
        preview.draw(ui, LEFT, TOP, ui.width - LEFT - RIGHT, ui.height - TOP - bottom);
        if (ticks++ % 8 == 7) timeline.move(ui, 0, ui.height - bottom, ui.width, bottom);
        if (!playing()) ui.wakeIn(1);
    }

    @Override
    public void draw(Ui ui) {
        checkSelection();
        float bottom = bottom(ui);
        area = new Rectangle(0, (int) TOP, (int) ui.width + 1, (int) (ui.height - TOP) + 1);
        picture = new Rectangle((int) LEFT, (int) TOP, (int) (ui.width - LEFT - RIGHT) + 1, (int) (ui.height - TOP - bottom) + 1);
        keys(ui);
        wideDrawn = wide;
        if (wide) {
            picture = new Rectangle(0, 0, (int) ui.width + 1, (int) ui.height + 1);
            preview.draw(ui, 0, 0, ui.width, ui.height);
        } else {
            top(ui);
            browser.draw(ui, 0, TOP, LEFT, ui.height - TOP - bottom);
            preview.draw(ui, LEFT, TOP, ui.width - LEFT - RIGHT, ui.height - TOP - bottom);
            checkSelection();
            inspector.draw(ui, ui.width - RIGHT, TOP, RIGHT, ui.height - TOP - bottom);
            checkSelection();
            timeline.draw(ui, 0, ui.height - bottom, ui.width, bottom);
        }
        checkSelection();
        if (changed && ui.active == null && ui.focus == null || changed && ui.event.kind() == Ui.UP) commit();
        if (refresh && !playing() && player != null) {
            refresh = false;
            time = Math.clamp(time, 0, Math.max(0, project.duration()));
            Project shown = project;
            if (clip() != null && clip().moves()) {
                // The selected thing stands still while nothing plays, so it can be seen and moved.
                shown = project.copy();
                Place place = (kind == Kind.CLIP ? shown.clips : shown.layers).get(index);
                place.enter = place.leave = Anim.NONE;
                place.loop = Anim.Loop.NONE;
            }
            player.showStill(shown, Math.min(time, Math.max(0, project.duration() - 0.04)));
        }
    }

    private void top(Ui ui) {
        ui.fill(0, 0, ui.width, TOP, Ui.PANEL);
        if (ui.button("home", 10, 9, 96, 32, tr("editor.home"), "arrow-left", Ui.Style.GHOST, true, null)) {
            studio.home();
            return;
        }
        if (ui.tool(112, 9, 32, "undo-2", tr("editor.undo") + "  Ctrl+Z", canUndo())) undo();
        if (ui.tool(146, 9, 32, "redo-2", tr("editor.redo") + "  Ctrl+Y", canRedo())) redo();
        String name = file.getFileName().toString();
        ui.center(name.substring(0, name.length() - 5), LEFT, 17, ui.width - LEFT - RIGHT - 60, 14, Ui.DIM, true);
        float x = ui.width - 12;
        x -= 138;
        if (ui.button("export", x, 9, 138, 32, tr("editor.download"), "download", Ui.Style.MAIN, !project.clips.isEmpty(), null)) {
            pause();
            studio.dialog = new Dialogs.Export(project, rate() > 45);
        }
        x -= 40;
        if (ui.tool(x, 9, 32, "camera", tr("editor.save_picture"), !project.clips.isEmpty())) savePicture();
        x -= 38;
        if (studio.app.inGame() && ui.tool(x, 9, 32, "x", tr("editor.to_game"), true)) studio.leave();
    }

    private void keys(Ui ui) {
        if (ui.event.kind() != Ui.KEY || ui.focus != null || ui.blocked) return;
        boolean shift = ui.event.shift();
        if (ui.event.ctrl()) switch (ui.event.key()) {
            case "Z" -> { if (shift) redo(); else undo(); }
            case "Y" -> redo();
            case "C" -> copy();
            case "X" -> { copy(); delete(); }
            case "V" -> paste();
            case "D" -> duplicate();
            case "B" -> split();
            default -> { }
        }
        else switch (ui.event.key()) {
            case "SPACE" -> toggle();
            case "S", "B" -> split();
            case "DELETE", "BACK" -> delete();
            case "K" -> toggleKey();
            case "F" -> wide = !wide;
            case "N" -> snap = !snap;
            case "M" -> mark();
            case "LEFT" -> seek(time - (shift ? 1 : 1 / 30.0));
            case "RIGHT" -> seek(time + (shift ? 1 : 1 / 30.0));
            case "HOME" -> seek(0);
            case "END" -> seek(project.duration());
            default -> { }
        }
    }

    @Override
    public boolean escape() {
        if (picking) picking = false;
        else if (wide) wide = false;
        else if (note != null) pause();
        else if (kind != Kind.NONE) select(Kind.NONE, 0);
        else return false;
        return true;
    }

    @Override
    public void close() {
        if (note != null) note.stop();
        note = null;
        if (changed) commit();
        project.save(file);
        if (player != null) player.close();
        player = null;
        Player.stopSound();
    }

    // ---- adding ----

    @Override
    public void drop(List<Path> files) {
        List<Path> media = files.stream().filter(path -> Library.isVideo(path) || Library.isPhoto(path)).toList();
        for (Path path : files) {
            if (Library.isAudio(path)) addSound(path, path.getFileName().toString(), true);
            else if (path.toString().toLowerCase(Locale.ROOT).endsWith(".srt")) importCaptions(path);
        }
        if (!media.isEmpty()) addMedia(media, false);
    }

    void addMedia(List<Path> files, boolean layer) {
        studio.clips(files, clips -> {
            if (layer && !project.clips.isEmpty()) {
                double at = time;
                for (Project.Clip clip : clips) {
                    clip.start = at;
                    clip.size = clip.photo ? 0.5f : 0.45f;
                    if (clip.photo) clip.out = 3;
                    clip.out = Math.min(clip.out, clip.in + Math.max(1, project.duration() - at));
                    project.layers.add(clip);
                    at += clip.length();
                }
                select(Kind.LAYER, project.layers.size() - 1);
            } else {
                int at = joint();
                project.clips.addAll(at, clips);
                select(Kind.CLIP, at);
                time = project.startOf(at);
            }
            touch();
        });
    }

    /** The cut closest to the playhead, where new videos go. */
    private int joint() {
        int best = 0;
        double nearest = Double.MAX_VALUE;
        for (int i = 0; i <= project.clips.size(); i++) {
            double away = Math.abs(project.startOf(i) - time);
            if (away <= nearest) {
                nearest = away;
                best = i;
            }
        }
        return best;
    }

    void addSticker(String id) {
        studio.work(tr("editor.loading"), () -> Studio.clip(studio.app, Content.stickerFile(id)), clip -> {
            if (project.clips.isEmpty()) {
                studio.say(tr("editor.empty"));
                return;
            }
            clip.start = Math.min(time, Math.max(0, project.duration() - 0.5));
            clip.out = Math.min(3, project.duration() - clip.start);
            clip.size = 0.35f;
            clip.enter = dev.laqta.edit.Anim.POP;
            clip.enterTime = 0.35;
            project.layers.add(clip);
            select(Kind.LAYER, project.layers.size() - 1);
            touch();
        });
    }

    void addText(TextStyle style) {
        if (project.clips.isEmpty()) {
            studio.say(tr("editor.empty"));
            return;
        }
        Project.Text text = style.make(tr("editor.text.default"));
        text.start = Math.min(time, Math.max(0, project.duration() - 1));
        text.end = Math.min(project.duration(), text.start + 3);
        project.texts.add(text);
        select(Kind.TEXT, project.texts.size() - 1);
        inspector.writeNow();
        touchText();
    }

    void addSound(Path path, String name, boolean music) {
        studio.work(tr("editor.loading"), () -> FFmpeg.probe(path).duration(), full -> {
            if (project.clips.isEmpty()) {
                studio.say(tr("editor.empty"));
                return;
            }
            Project.Sound sound = new Project.Sound();
            sound.path = path.toString();
            sound.name = name;
            sound.full = full;
            sound.music = music;
            sound.start = music && time > project.duration() - 0.5 ? 0 : Math.min(time, Math.max(0, project.duration() - 0.3));
            sound.length = Math.min(full, project.duration() - sound.start);
            if (music) {
                sound.volume = 0.7f;
                sound.fadeOut = Math.min(1, sound.length / 3);
                if (name.startsWith("song:")) {
                    sound.loop = true;
                    sound.length = project.duration() - sound.start;
                }
            }
            project.sounds.add(sound);
            select(Kind.SOUND, project.sounds.size() - 1);
            touch();
        });
    }

    void importCaptions(Path path) {
        studio.work(tr("editor.loading"), () -> Tools.captions(path), texts -> {
            texts.removeIf(text -> text.start >= project.duration());
            if (texts.isEmpty()) studio.say(tr("editor.captions.none"));
            project.texts.addAll(texts);
            touchText();
        });
    }

    private static final String END = ".*[.!?؟…،,:]";

    /** Spreads the words over the parts where somebody is talking. */
    void spreadCaptions(String words) {
        Project now = project.copy();
        studio.work(tr("editor.listening"), () -> {
            List<double[]> loud = new ArrayList<>();
            for (int i = 0; i < now.clips.size(); i++) {
                Project.Clip clip = now.clips.get(i);
                double start = now.startOf(i), length = clip.length();
                if (!clip.audio) continue;
                double scale = length / (clip.out - clip.in);
                for (double[] part : Tools.loudParts(Path.of(clip.path), clip.split ? 2 : 0, clip.in, clip.out)) loud.add(new double[]{start + (part[0] - clip.in) * scale, start + (part[1] - clip.in) * scale});
                studio.progress((i + 1.0) / now.clips.size());
            }
            if (loud.isEmpty()) loud.add(new double[]{0, now.duration()});
            return loud;
        }, loud -> {
            List<String> lines = new ArrayList<>();
            for (String line : words.strip().split("\n")) {
                // About five words together, and never over the end of a sentence.
                StringBuilder together = new StringBuilder();
                int count = 0;
                String[] parts = line.strip().split("\\s+");
                for (int i = 0; i < parts.length; i++) {
                    together.append(count == 0 ? "" : " ").append(parts[i]);
                    count++;
                    boolean nearEnd = i + 2 >= parts.length || parts[i + 1].matches(END) || parts[i + 2].matches(END);
                    if (count > 1 && parts[i].matches(END) || count >= 5 && !nearEnd) {
                        lines.add(together.toString());
                        together.setLength(0);
                        count = 0;
                    }
                }
                lines.add(together.toString());
            }
            lines.removeIf(String::isBlank);
            double all = loud.stream().mapToDouble(part -> part[1] - part[0]).sum(), letters = lines.stream().mapToInt(String::length).sum(), done = 0;
            for (String line : lines) {
                double from = place(loud, done / letters * all), to = place(loud, (done + line.length()) / letters * all - 0.01);
                done += line.length();
                Project.Text text = TextStyle.WORD_BY_WORD.make(line);
                text.size = 0.075f;
                text.y = 0.84f;
                text.start = from;
                text.end = Math.min(project.duration(), Math.max(from + 0.4, to));
                if (text.end > text.start + 0.1) project.texts.add(text);
            }
            touchText();
            studio.say(tr("editor.captions.done"));
        });
    }

    private static double place(List<double[]> parts, double at) {
        for (double[] part : parts) {
            double length = part[1] - part[0];
            if (at <= length) return part[0] + at;
            at -= length;
        }
        return parts.getLast()[1];
    }

    void applyTemplate(Template template) {
        if (project.clips.isEmpty()) {
            studio.say(tr("editor.empty"));
            return;
        }
        List<Project.Clip> sources = new ArrayList<>();
        for (Project.Clip clip : project.clips) {
            // Only which part of which video; the template brings its own looks.
            Project.Clip plain = new Project.Clip();
            plain.path = clip.path;
            plain.photo = clip.photo;
            plain.width = clip.width;
            plain.height = clip.height;
            plain.audio = clip.audio;
            plain.split = clip.split;
            plain.sourceDuration = clip.sourceDuration;
            plain.in = clip.in;
            plain.out = clip.out;
            plain.turn = clip.turn;
            plain.clean = clip.clean;
            sources.add(plain);
        }
        studio.work(tr("editor.building"), () -> template.build(sources), built -> {
            project = built;
            select(Kind.NONE, 0);
            time = 0;
            touch();
            studio.say(tr("editor.template_done"));
        });
    }

    // ---- tools ----

    void split() {
        boolean done = false;
        int right = index + 1;
        if (under()) {
            done = switch (kind) {
                case CLIP -> project.split(time);
                case LAYER -> project.splitLayer(index, time);
                case TEXT -> project.splitText(index, time);
                case SOUND -> project.splitSound(index, time);
                default -> false;
            };
        } else if (kind == Kind.NONE || kind == Kind.JOINT) {
            right = project.clipAt(time) + 1;
            done = project.split(time);
            if (done) select(Kind.CLIP, right);
        }
        if (!done) {
            studio.say(tr("editor.split.hint"));
            return;
        }
        index = right;
        touch();
    }

    void delete() {
        switch (kind) {
            case CLIP -> {
                project.clips.remove(index);
                if (index >= project.clips.size()) index--;
                if (index < 0) select(Kind.NONE, 0);
            }
            case JOINT -> project.clips.get(index).transition = Transition.NONE;
            case LAYER -> project.layers.remove(index);
            case TEXT -> project.texts.remove(index);
            case SOUND -> project.sounds.remove(index);
            case NONE -> { return; }
        }
        if (kind != Kind.CLIP) select(Kind.NONE, 0);
        touch();
    }

    void copy() {
        copied = switch (kind) {
            case CLIP, LAYER -> Project.copy(clip(), Project.Clip.class);
            case TEXT -> Project.copy(text(), Project.Text.class);
            case SOUND -> Project.copy(sound(), Project.Sound.class);
            default -> copied;
        };
        copiedMain = kind == Kind.CLIP || copiedMain && kind != Kind.LAYER;
    }

    private boolean copiedMain;

    void paste() {
        if (copied instanceof Project.Clip clip) {
            Project.Clip next = Project.copy(clip, Project.Clip.class);
            if (copiedMain) {
                int at = joint();
                project.clips.add(at, next);
                select(Kind.CLIP, at);
            } else {
                next.start = time;
                project.layers.add(next);
                select(Kind.LAYER, project.layers.size() - 1);
            }
        } else if (copied instanceof Project.Text text) {
            Project.Text next = Project.copy(text, Project.Text.class);
            next.end = time + text.length();
            next.start = time;
            project.texts.add(next);
            select(Kind.TEXT, project.texts.size() - 1);
        } else if (copied instanceof Project.Sound sound) {
            Project.Sound next = Project.copy(sound, Project.Sound.class);
            next.start = time;
            project.sounds.add(next);
            select(Kind.SOUND, project.sounds.size() - 1);
        } else {
            return;
        }
        touch();
    }

    void duplicate() {
        Object before = copied;
        boolean main = copiedMain;
        double at = time;
        if (kind == Kind.NONE || kind == Kind.JOINT) return;
        double end = start(kind, index) + length(kind, index);
        copy();
        time = end;
        paste();
        time = at;
        copied = before;
        copiedMain = main;
    }

    void toggleKey() {
        Place place = place();
        if (place == null || !under()) return;
        Place.Key key = place.keyAt(local());
        if (key != null) place.keys.remove(key); else place.addKey(local(), length(kind, index));
        touch();
    }

    /** Moves a video between the main line and the layers on top. */
    void swapLane() {
        Project.Clip clip = clip();
        if (clip == null) return;
        if (kind == Kind.CLIP) {
            if (project.clips.size() < 2) {
                studio.say(tr("editor.last_clip"));
                return;
            }
            double start = project.startOf(index);
            project.clips.remove(index);
            clip.start = Math.min(start, Math.max(0, project.duration() - 0.3));
            clip.size = Math.min(clip.size, 0.5f);
            clip.transition = Transition.NONE;
            project.layers.add(clip);
            select(Kind.LAYER, project.layers.size() - 1);
        } else {
            project.layers.remove(index);
            clip.size = 1;
            clip.x = clip.y = 0.5f;
            clip.angle = 0;
            clip.keys.clear();
            int at = joint();
            project.clips.add(at, clip);
            select(Kind.CLIP, at);
        }
        touch();
    }

    private Path made(String name, String extension) throws java.io.IOException {
        Path folder = Files.createDirectories(studio.app.dataDir.resolve("made"));
        return Recorder.unique(folder, name, extension);
    }

    void freeze() {
        Project.Clip clip = target();
        if (clip == null || clip.photo || !under()) {
            studio.say(tr("editor.need_video"));
            return;
        }
        double local = local(), source = clip.sourceAt(local);
        String path = clip.path;
        Kind lane = kind;
        int at = index;
        studio.work(tr("editor.freeze"), () -> {
            Path picture = made("freeze", ".png");
            Tools.freeze(Path.of(path), source, picture);
            return picture;
        }, picture -> {
            Project.Clip still = Project.copy(clip, Project.Clip.class);
            still.path = picture.toString();
            still.photo = true;
            still.audio = still.split = still.clean = false;
            still.in = 0;
            still.out = 2;
            still.sourceDuration = 3600;
            still.speed = 1;
            still.curve = Curve.NONE;
            still.keys.clear();
            still.transition = Transition.NONE;
            still.fadeIn = still.fadeOut = false;
            if (lane == Kind.CLIP) {
                boolean cut = project.split(time);
                int place = cut ? at + 1 : local < 0.2 ? at : at + 1;
                project.clips.add(Math.min(place, project.clips.size()), still);
                select(Kind.CLIP, Math.min(place, project.clips.size() - 1));
            } else {
                still.start = clip.start + clip.length();
                project.layers.add(still);
                select(Kind.LAYER, project.layers.size() - 1);
            }
            touch();
        });
    }

    void reverse() {
        Project.Clip clip = target();
        if (clip == null || clip.photo) {
            studio.say(tr("editor.need_video"));
            return;
        }
        Path source = Path.of(clip.path);
        double in = clip.in, out = clip.out;
        studio.work(tr("editor.reversing"), () -> {
            Path video = made("reverse", ".mp4");
            Tools.reverse(source, in, out, clip.audio, video, studio::progress);
            return Studio.clip(studio.app, video);
        }, turned -> {
            clip.path = turned.path;
            clip.in = 0;
            clip.out = clip.sourceDuration = turned.sourceDuration;
            clip.audio = turned.audio;
            clip.split = false;
            touch();
        });
    }

    void detach() {
        Project.Clip clip = target();
        if (clip == null || !clip.audio) {
            studio.say(tr("editor.need_sound"));
            return;
        }
        if (clip.speed != 1 || clip.curve != Curve.NONE) {
            studio.say(tr("editor.detach.speed"));
            return;
        }
        Project.Sound sound = new Project.Sound();
        sound.path = clip.path;
        sound.name = tr("editor.detached");
        sound.start = start(kind, index);
        sound.length = clip.length();
        sound.offset = clip.in;
        sound.full = clip.sourceDuration;
        sound.volume = clip.volume;
        sound.clean = clip.clean;
        sound.voice = clip.voice;
        project.sounds.add(sound);
        clip.volume = clip.voiceVolume = 0;
        select(Kind.SOUND, project.sounds.size() - 1);
        touch();
    }

    void cutSilence() {
        Project.Clip clip = target();
        if (clip == null || !clip.audio || kind != Kind.CLIP) {
            studio.say(tr("editor.need_sound"));
            return;
        }
        int at = index;
        studio.work(tr("editor.listening"), () -> Tools.loudParts(Path.of(clip.path), clip.split ? 2 : 0, clip.in, clip.out), parts -> {
            double kept = parts.stream().mapToDouble(part -> part[1] - part[0]).sum();
            if (parts.isEmpty() || kept > clip.out - clip.in - 0.3) {
                studio.say(tr("editor.silence.none"));
                return;
            }
            double before = project.duration(), start = project.startOf(at), length = clip.length(), scale = length / (clip.out - clip.in);
            // What lies on top moves along with the part of the video it belongs to.
            java.util.function.DoubleUnaryOperator move = when -> {
                if (when <= start) return when;
                double left = 0, inside = clip.in + (when - start) / scale;
                for (double[] part : parts) left += Math.clamp(inside - part[0], 0, part[1] - part[0]);
                return start + left * scale + Math.max(0, when - start - length);
            };
            for (Project.Text text : project.texts) {
                double end = move.applyAsDouble(text.end);
                text.start = move.applyAsDouble(text.start);
                text.end = Math.max(text.start + 0.2, end);
            }
            for (Project.Clip layer : project.layers) layer.start = move.applyAsDouble(layer.start);
            for (Project.Sound sound : project.sounds) if (!sound.music) sound.start = move.applyAsDouble(sound.start);
            project.clips.remove(at);
            for (int i = 0; i < parts.size(); i++) {
                Project.Clip part = Project.copy(clip, Project.Clip.class);
                part.in = parts.get(i)[0];
                part.out = parts.get(i)[1];
                part.keys.clear();
                part.curve = Curve.NONE;
                if (i < parts.size() - 1) part.transition = Transition.NONE;
                part.fadeIn &= i == 0;
                part.fadeOut &= i == parts.size() - 1;
                project.clips.add(at + i, part);
            }
            touch();
            studio.say(tr("editor.silence.done", Studio.time(Math.max(0, before - project.duration()))));
        });
    }

    /** Puts a mark for cutting where the playhead is, or takes it away. */
    void mark() {
        if (!project.beats.removeIf(beat -> Math.abs(beat - time) < 0.06)) {
            project.beats.add(time);
            project.beats.sort(null);
        }
        touchText();
    }

    void findBeats() {
        Project.Sound sound = sound();
        if (sound == null) return;
        studio.work(tr("editor.listening"), () -> Tools.beats(Path.of(sound.path), sound.offset, Math.min(sound.length, sound.full - sound.offset)), found -> {
            if (found.isEmpty()) {
                studio.say(tr("editor.beats.none"));
                return;
            }
            project.beats.removeIf(beat -> beat >= sound.start && beat < sound.start + sound.length);
            double part = sound.full - sound.offset;
            // A song that repeats keeps its rhythm.
            for (double shift = 0; shift < sound.length; shift += sound.loop && part > 1 ? part : sound.length) for (double beat : found) if (shift + beat < sound.length) project.beats.add(sound.start + shift + beat);
            project.beats.sort(null);
            touchText();
            studio.say(tr("editor.beats.done", project.beats.size()));
        });
    }

    /** Cuts the videos on every second mark. */
    void cutOnBeats() {
        int cuts = 0;
        double last = 0;
        for (double beat : project.beats) {
            if (beat - last < 0.7 || !project.split(beat)) continue;
            last = beat;
            cuts++;
        }
        if (cuts > 0) touch();
        studio.say(tr("editor.beats.cut", cuts));
    }

    // ---- talking over the video ----

    float voiceLevel() { return note == null ? 0 : note.level(); }

    void voice() {
        if (note != null) {
            pause();
            return;
        }
        if (project.clips.isEmpty()) return;
        try {
            note = new VoiceNote(studio.app.config.micDevice, studio.app.config.micVolume);
        } catch (Exception e) {
            Log.warn("No microphone", e);
            studio.say(tr("editor.voice.missing"));
            return;
        }
        if (time >= project.duration() - 0.2) time = 0;
        noteFrom = time;
        noteAt = System.nanoTime();
        // Silent, so the speakers do not end up in the microphone.
        Project quiet = project.copy();
        quiet.sounds.clear();
        for (Project.Clip clip : quiet.clips) clip.audio = false;
        for (Project.Clip clip : quiet.layers) clip.audio = false;
        player.play(quiet, time);
    }

    private long noteAt, movedAt;

    /** Called while recording; notices when the picture really started to move. */
    void voiceTick() { if (note != null && movedAt == 0 && player.isMoving()) movedAt = System.nanoTime(); }

    private void stopVoice() {
        byte[] pcm = note.stop();
        note = null;
        if (player != null) player.pause();
        // What was said while the first picture was still loading comes before the start.
        int early = movedAt == 0 ? 0 : (int) ((movedAt - noteAt) / 1e9 * 48000) * 4;
        movedAt = 0;
        if (pcm.length - early < 48000) return;
        byte[] rest = java.util.Arrays.copyOfRange(pcm, Math.max(0, early), pcm.length);
        double start = noteFrom, seconds = rest.length / 4 / 48000.0;
        studio.work(tr("editor.loading"), () -> {
            Path path = made("voice", ".wav");
            Tools.wav(rest, path);
            return path;
        }, path -> {
            Project.Sound sound = new Project.Sound();
            sound.path = path.toString();
            sound.name = tr("editor.voice");
            sound.start = start;
            sound.length = Math.min(seconds, project.duration() - start);
            sound.full = seconds;
            sound.clean = studio.app.config.micClean;
            project.sounds.add(sound);
            select(Kind.SOUND, project.sounds.size() - 1);
            time = start;
            touch();
        });
    }

    private void savePicture() {
        Project now = project.copy();
        double at = Math.min(time, project.duration() - 0.04);
        studio.work(tr("editor.save_picture"), () -> {
            Path folder = Files.createDirectories(dev.laqta.core.Config.pictureFolder());
            Path picture = Recorder.unique(folder, "Laqta_" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")), ".png");
            dev.laqta.edit.Render.picture(now, at, picture, 1080);
            return picture;
        }, picture -> studio.say(tr("editor.picture_saved") + ": " + picture.getFileName()));
    }
}
