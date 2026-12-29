package dev.laqta.studio;

import dev.laqta.edit.Library;
import dev.laqta.edit.Place;
import dev.laqta.edit.Project;
import dev.laqta.edit.Transition;

import java.awt.Color;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntToDoubleFunction;

import static dev.laqta.studio.Studio.tr;

/** The tools and the lanes at the bottom. */
final class Timeline {
    private static final Color CLIP = new Color(0x1C6E75), LAYER = new Color(0x4C4FC4), TEXT = new Color(0xB0702A), SOUND = new Color(0x2B7A52), MUSIC = new Color(0x8A3F7E);
    private static final float GUTTER = 44, BAR = 40, RULER = 22, MAIN = 52;
    private static final double[] STEPS = {0.1, 0.2, 0.5, 1, 2, 5, 10, 15, 30, 60, 120, 300, 600};

    private record Item(Editor.Kind kind, int index, float y, float h) {}

    private final Editor e;
    /** Pixels for one second; 0 until the first look fits everything. */
    private double zoom;
    private double scroll;
    private float up, content;
    // What is being dragged, as it was at the start.
    private Object original;
    private double grabTime;
    private double snapped = -1;

    Timeline(Editor editor) { e = editor; }

    private float left, right;

    private float x(double time) { return (float) (left + (time - scroll) * zoom); }
    private double at(float x) { return scroll + (x - left) / zoom; }

    private float drawnAt = -1;

    /** While a video plays only the white line moves, so only the part around it is drawn again. */
    void move(Ui ui, float x, float y, float w, float h) {
        float now = x(e.time);
        if (drawnAt < left - 1 || drawnAt > right || now < left || now > right - 40) {
            draw(ui, x, y, w, h);
            return;
        }
        float from = Math.min(drawnAt, now) - 9, to = Math.max(drawnAt, now) + 9;
        ui.clip(from, y + BAR, to - from, h - BAR);
        draw(ui, x, y, w, h);
        ui.unclip();
    }

    void draw(Ui ui, float x, float y, float w, float h) {
        ui.fill(x, y, w, h, Ui.PANEL);
        ui.fill(x, y, w, 1, Ui.LINE);
        left = x + GUTTER;
        right = x + w;
        double duration = e.project.duration();
        if (zoom == 0 && duration > 0) fit();
        tools(ui, x, y, w);
        float top = y + BAR + RULER, room = h - BAR - RULER;
        if (e.playing() && (x(e.time) > right - 40 || x(e.time) < left)) scroll = Math.max(0, e.time - (right - left) * 0.1 / zoom);
        ruler(ui, y + BAR);
        List<Item> items = layout(top - up);
        // Dragging starts on the piece in front, so pieces are asked before the empty space behind them.
        ui.clip(x, top, w, room);
        for (Item item : items) piece(ui, item);
        joints(ui, items);
        gutter(ui, items, x, top);
        if (duration == 0) ui.center(tr("editor.timeline.empty"), left, top + room / 2 - 10, right - left, 13, Ui.DIM, false);
        ui.unclip();
        drag(ui);
        for (double beat : e.project.beats) {
            float bx = x(beat);
            if (bx >= left && bx < right) {
                ui.g.setColor(Ui.YELLOW);
                ui.g.fill(new java.awt.geom.Ellipse2D.Float(bx - 2.5f, y + BAR + RULER - 7, 5, 5));
            }
        }
        if (snapped >= 0 && ui.active != null) ui.fill(x(snapped) - 0.5f, y + BAR, 1, h - BAR, Ui.YELLOW);
        float px = drawnAt = x(e.time);
        if (px >= left - 1 && px <= right) {
            ui.fill(px - 0.75f, y + BAR + 6, 1.5f, h - BAR - 6, Color.WHITE);
            Path2D head = new Path2D.Float();
            head.moveTo(px - 6, y + BAR + 1);
            head.lineTo(px + 6, y + BAR + 1);
            head.lineTo(px + 6, y + BAR + 9);
            head.lineTo(px, y + BAR + 15);
            head.lineTo(px - 6, y + BAR + 9);
            head.closePath();
            ui.g.setColor(Color.WHITE);
            ui.g.fill(head);
        }
        if (ui.pressed(left, top, right - left, room)) {
            e.select(Editor.Kind.NONE, 0);
            e.seek(at(ui.mouseX));
            ui.active = "seek";
        }
        wheel(ui, x, y + BAR, w, h - BAR);
        up = Math.clamp(up, 0, Math.max(0, content - room));
        if (content > room) {
            float size = room * room / content;
            ui.round(right - 5, top + up / content * room, 3, size, 1.5f, new Color(0x4A5470));
        }
    }

    void fit() {
        zoom = Math.clamp((right - left - 60) / Math.max(1, e.project.duration()), 0.5, 160);
        scroll = 0;
    }

    private void zoom(double factor, double around) {
        double next = Math.clamp(zoom * factor, 0.5, 600), px = x(around);
        zoom = next;
        scroll = Math.max(0, around - (px - left) / zoom);
    }

    private void wheel(Ui ui, float x, float y, float w, float h) {
        double turn = ui.wheel(x, y, w, h);
        if (turn == 0) return;
        ui.useWheel();
        if (ui.event.ctrl()) zoom(turn > 0 ? 1.25 : 0.8, at(Math.max(left, ui.mouseX)));
        else if (ui.event.shift()) up -= (float) turn * 30;
        else scroll = Math.clamp(scroll - turn * 90 / zoom, 0, Math.max(0, e.project.duration() - 40 / zoom));
        ui.wakeIn(1);
    }

    private void tools(Ui ui, float x, float y, float w) {
        float at = x + 8, top = y + 4;
        boolean some = e.kind != Editor.Kind.NONE && e.kind != Editor.Kind.JOINT;
        Project.Clip clip = e.clip();
        if (ui.button("split", at, top, 92, 32, tr("editor.split"), "square-split-horizontal", Ui.Style.PLAIN, !e.project.clips.isEmpty(), tr("editor.split.tip") + "  (S)")) e.split();
        at += 98;
        Object[][] tools = {
                {"trash-2", "delete", e.kind != Editor.Kind.NONE, (Runnable) e::delete}, {"copy", "duplicate", some, (Runnable) e::duplicate}, null,
                {"snowflake", "freeze", true, (Runnable) e::freeze}, {"rewind", "reverse", true, (Runnable) e::reverse}, {"unlink", "detach", true, (Runnable) e::detach},
                {"audio-lines", "silence", true, (Runnable) e::cutSilence}, {"layers", "swap", clip != null, (Runnable) e::swapLane},
                {"diamond-plus", "key", e.place() != null && e.under(), (Runnable) e::toggleKey}, null, {"drum", "mark", true, (Runnable) e::mark}};
        for (Object[] tool : tools) {
            if (tool == null) {
                ui.fill(at + 4, top + 7, 1, 18, Ui.LINE);
                at += 10;
                continue;
            }
            boolean on = tool[1].equals("key") && e.place() != null && e.under() && e.place().keyAt(e.local()) != null;
            if (ui.button("tool" + tool[1], at, top, 32, 32, null, (String) tool[0], on ? Ui.Style.ON : Ui.Style.GHOST, (boolean) tool[2], tr("editor.tool." + tool[1]))) ((Runnable) tool[3]).run();
            at += 35;
        }
        boolean talking = e.recordingVoice();
        if (ui.button("voice", at + 4, top, 118, 32, tr(talking ? "editor.voice.stop" : "editor.voice.start"), talking ? "square" : "mic", talking ? Ui.Style.DANGER : Ui.Style.PLAIN, !e.project.clips.isEmpty(), tr("editor.voice.tip"))) e.voice();
        if (talking) {
            ui.round(at + 128, top + 13, 70, 6, 3, Ui.LINE);
            ui.round(at + 128, top + 13, 70 * Math.min(1, e.voiceLevel() * 1.3f), 6, 3, Ui.MINT);
        }
        at = x + w - 12;
        at -= 32;
        if (ui.tool(at, top, 32, "zoom-in", tr("editor.zoom_in"), true)) zoom(1.4, e.time);
        at -= 32;
        if (ui.tool(at, top, 32, "maximize", tr("editor.zoom_fit"), true)) fit();
        at -= 32;
        if (ui.tool(at, top, 32, "zoom-out", tr("editor.zoom_out"), true)) zoom(1 / 1.4, e.time);
        at -= 38;
        if (ui.button("snap", at, top, 32, 32, null, "magnet", e.snap ? Ui.Style.ON : Ui.Style.GHOST, true, tr("editor.snap"))) e.snap = !e.snap;
    }

    private void ruler(Ui ui, float y) {
        ui.fill(left, y + RULER - 1, right - left, 1, Ui.LINE);
        if (zoom == 0) return;
        double step = STEPS[STEPS.length - 1];
        for (double each : STEPS) if (each * zoom >= 62) { step = each; break; }
        ui.clip(left, y, right - left, RULER);
        for (long i = (long) (scroll / step); x(i * step) < right; i++) {
            float tx = x(i * step);
            ui.fill(tx, y + 13, 1, 8, new Color(0x4A5470));
            double t = i * step;
            ui.text(step < 1 ? "%.1f".formatted(t) : Studio.time(t), tx + 4, y + 5, 10.5f, Ui.DIM, false);
            for (int j = 1; j < 5; j++) ui.fill(tx + (float) (step * zoom * j / 5), y + 17, 1, 4, Ui.LINE);
        }
        ui.unclip();
        if (ui.grab("seek", left, y, right - left, RULER) || ui.dragging("seek")) e.seek(snap(at(Math.clamp(ui.mouseX, left, right)), null, -1));
        else snapped = ui.active == null ? -1 : snapped;
    }

    // ---- lanes ----

    /** Something that overlaps an earlier piece goes one row up, which is also in front. */
    private static int[] rows(int count, IntToDoubleFunction start, IntToDoubleFunction end) {
        int[] rows = new int[count];
        for (int i = 0; i < count; i++) for (int j = 0; j < i; j++) {
            if (start.applyAsDouble(i) < end.applyAsDouble(j) - 0.001 && start.applyAsDouble(j) < end.applyAsDouble(i) - 0.001) rows[i] = Math.max(rows[i], rows[j] + 1);
        }
        return rows;
    }

    private static int height(int[] rows) {
        int most = 0;
        for (int row : rows) most = Math.max(most, row + 1);
        return most;
    }

    private List<Item> layout(float y) {
        Project p = e.project;
        List<Item> items = new ArrayList<>();
        float begin = y;
        y += 6;
        int[] texts = rows(p.texts.size(), i -> p.texts.get(i).start, i -> p.texts.get(i).end), layers = rows(p.layers.size(), i -> p.layers.get(i).start, i -> p.layers.get(i).start + p.layers.get(i).length()),
                sounds = rows(p.sounds.size(), i -> p.sounds.get(i).start, i -> p.sounds.get(i).start + p.sounds.get(i).length);
        int high = height(texts);
        for (int i = 0; i < texts.length; i++) items.add(new Item(Editor.Kind.TEXT, i, y + (high - 1 - texts[i]) * 26, 23));
        y += high * 26;
        high = height(layers);
        for (int i = 0; i < layers.length; i++) items.add(new Item(Editor.Kind.LAYER, i, y + (high - 1 - layers[i]) * 37, 34));
        y += high * 37;
        for (int i = 0; i < p.clips.size(); i++) items.add(new Item(Editor.Kind.CLIP, i, y, MAIN));
        main = y;
        y += MAIN + 4;
        for (int i = 0; i < sounds.length; i++) items.add(new Item(Editor.Kind.SOUND, i, y + sounds[i] * 31, 28));
        y += height(sounds) * 31;
        content = y - begin + 8;
        return items;
    }

    private float main;

    private void gutter(Ui ui, List<Item> items, float x, float top) {
        ui.fill(x, top, GUTTER - 1, 2000, Ui.PANEL);
        ui.fill(left - 1, top, 1, 2000, Ui.LINE);
        float before = -1;
        for (Item item : items) {
            if (item.kind != Editor.Kind.CLIP && item.y == before) continue;
            before = item.y;
            if (item.kind == Editor.Kind.CLIP) continue;
            String icon = item.kind == Editor.Kind.TEXT ? "type" : item.kind == Editor.Kind.LAYER ? "layers" : e.project.sounds.get(item.index).music ? "music" : "volume-2";
            ui.icon(icon, x + 14, item.y + item.h / 2 - 7.5f, 15, Ui.DIM);
        }
        if (e.project.clips.isEmpty()) return;
        boolean quiet = e.project.clips.stream().allMatch(clip -> clip.volume == 0 && clip.voiceVolume == 0);
        if (ui.tool(x + 7, main + MAIN / 2 - 15, 30, quiet ? "volume-x" : "volume-2", tr(quiet ? "editor.unmute" : "editor.mute"), true)) {
            for (Project.Clip clip : e.project.clips) clip.volume = clip.voiceVolume = quiet ? 1 : 0;
            e.touch();
        }
    }

    private void piece(Ui ui, Item item) {
        double start = e.start(item.kind, item.index), length = e.length(item.kind, item.index);
        float x = x(start), w = (float) (length * zoom), gap = item.kind == Editor.Kind.CLIP ? 1 : 0;
        float from = Math.max(x + gap, left), to = Math.min(x + w - gap, right);
        if (to - from < 0.5f || !ui.visible(from, item.y, to - from, item.h)) return;
        boolean on = item.kind == e.kind && item.index == e.index;
        java.awt.Shape before = ui.g.getClip();
        ui.g.clip(new java.awt.geom.RoundRectangle2D.Float(x + gap, item.y, w - gap * 2, item.h, 12, 12));
        ui.g.clip(new java.awt.geom.Rectangle2D.Float(left, item.y, right - left, item.h));
        switch (item.kind) {
            case CLIP, LAYER -> video(ui, item.kind == Editor.Kind.CLIP ? e.project.clips.get(item.index) : e.project.layers.get(item.index), item, x, w, from, to);
            case TEXT -> {
                ui.fill(from, item.y, to - from, item.h, TEXT);
                ui.text(Ui.fit(e.project.texts.get(item.index).value.replace('\n', ' '), to - from - 14, 11.5f, true), from + 7, item.y + 6, 11.5f, Color.WHITE, true);
            }
            case SOUND -> sound(ui, e.project.sounds.get(item.index), item, x, from, to);
            default -> { }
        }
        Place place = item.kind == Editor.Kind.TEXT ? e.project.texts.get(item.index) : item.kind == Editor.Kind.CLIP ? e.project.clips.get(item.index) : item.kind == Editor.Kind.LAYER ? e.project.layers.get(item.index) : null;
        if (place != null) for (Place.Key key : place.keys) {
            float kx = x(start + key.t), ky = item.y + item.h - 8;
            Path2D diamond = new Path2D.Float();
            diamond.moveTo(kx, ky - 5);
            diamond.lineTo(kx + 5, ky);
            diamond.lineTo(kx, ky + 5);
            diamond.lineTo(kx - 5, ky);
            diamond.closePath();
            ui.g.setColor(Ui.YELLOW);
            ui.g.fill(diamond);
        }
        ui.g.setClip(before);
        if (on) {
            ui.outline(x + gap, item.y, w - gap * 2, item.h, 6, Color.WHITE, 2);
            ui.round(x + gap + 2, item.y + item.h / 2 - 8, 3, 16, 1.5f, Color.WHITE);
            ui.round(x + w - gap - 5, item.y + item.h / 2 - 8, 3, 16, 1.5f, Color.WHITE);
        }
        float edge = Math.min(8, w / 4);
        if (ui.over(from, item.y, to - from, item.h)) ui.pointer = ui.mouseX < x + edge || ui.mouseX > x + w - edge ? 2 : 1;
        String way = ui.mouseX < x + edge ? "trimleft" : ui.mouseX > x + w - edge ? "trimright" : "carry";
        if (ui.grab(way, from, item.y, to - from, item.h)) {
            e.select(item.kind, item.index);
            grabTime = at(ui.mouseX);
            original = copy();
            grabStart = start;
        }
    }

    private double grabStart;

    private Object copy() {
        return switch (e.kind) {
            case CLIP, LAYER -> Project.copy(e.clip(), Project.Clip.class);
            case TEXT -> Project.copy(e.text(), Project.Text.class);
            case SOUND -> Project.copy(e.sound(), Project.Sound.class);
            default -> null;
        };
    }

    private void video(Ui ui, Project.Clip clip, Item item, float x, float w, float from, float to) {
        Color color = item.kind == Editor.Kind.CLIP ? CLIP : LAYER;
        ui.fill(from, item.y, to - from, item.h, color);
        Path path = Path.of(clip.path);
        float head = item.h > 40 ? 14 : 0, th = item.h - head, tw = th * 16 / 9;
        BufferedImage strip = clip.photo ? e.studio.pictures.thumb(path) : e.studio.pictures.strip(path);
        if (strip != null) {
            for (float tx = x + (float) Math.floor((from - x) / tw) * tw; tx < to; tx += tw) {
                int column = 0, part = strip.getWidth();
                if (!clip.photo) {
                    double local = Math.clamp((tx - x + tw / 2) / zoom, 0, clip.length());
                    part = Library.STRIP_WIDTH;
                    column = Math.clamp((int) (clip.sourceAt(local) / Math.max(0.1, clip.sourceDuration) * Library.STRIP_COUNT), 0, Library.STRIP_COUNT - 1);
                }
                ui.g.drawImage(strip, Math.round(tx), Math.round(item.y + head), Math.round(tx + tw), Math.round(item.y + item.h), column * part, 0, column * part + part, strip.getHeight(), null);
            }
        }
        if (head == 0) return;
        StringBuilder label = new StringBuilder(Studio.time(clip.length()));
        if (clip.speed != 1) label.append("  ").append(speed(clip.speed));
        if (clip.curve != dev.laqta.edit.Curve.NONE) label.append("  ~");
        ui.text(label.toString(), from + 6, item.y + 2, 10, Color.WHITE, true);
        float ix = from + 12 + Ui.textWidth(label.toString(), 10, true);
        if (clip.effect != dev.laqta.edit.Effect.NONE) { ui.icon("sparkles", ix, item.y + 2, 10, Color.WHITE); ix += 14; }
        if (clip.look != dev.laqta.edit.Look.NONE) { ui.icon("palette", ix, item.y + 2, 10, Color.WHITE); ix += 14; }
        if (clip.audio && clip.volume == 0 && (!clip.split || clip.voiceVolume == 0)) ui.icon("volume-x", ix, item.y + 2, 10, Color.WHITE);
    }

    static String speed(double value) { return (value == Math.rint(value) ? "%.0f" : value * 10 == Math.rint(value * 10) ? "%.1f" : "%.2f").formatted(value) + "x"; }

    /** Name people understand for one of Laqta's own sounds. */
    static String soundName(Project.Sound sound) {
        if (sound.name == null) return "";
        if (sound.name.startsWith("song:")) return tr("song." + sound.name.substring(5));
        if (sound.name.startsWith("sound:")) return tr("editor.sound." + sound.name.substring(6));
        return sound.name;
    }

    private void sound(Ui ui, Project.Sound sound, Item item, float x, float from, float to) {
        Color color = sound.music ? MUSIC : SOUND;
        ui.fill(from, item.y, to - from, item.h, color);
        float[] wave = sound.full < 1200 ? e.studio.pictures.wave(Path.of(sound.path), sound.full) : null;
        if (wave != null && wave.length > 0) {
            ui.g.setColor(new Color(255, 255, 255, 120));
            double per = wave.length / Math.max(0.05, sound.full);
            for (float px = (float) Math.floor(from); px < to; px += 2) {
                double t = sound.offset + (px - x) / zoom;
                if (sound.loop) t %= sound.full;
                int a = (int) (t * per), b = Math.max(a + 1, (int) ((t + 2 / zoom) * per));
                float top = 0;
                for (int i = a; i < b && i < wave.length; i++) top = Math.max(top, wave[i]);
                float h = Math.max(1, Math.min(1, top * sound.volume) * (item.h - 6));
                ui.g.fill(new java.awt.geom.Rectangle2D.Float(px, item.y + (item.h - h) / 2, 1.2f, h));
            }
        }
        String name = Ui.fit(soundName(sound), to - from - 12, 11, true);
        float tw = Ui.textWidth(name, 11, true);
        if (tw > 8) {
            ui.round(from + 4, item.y + 5, Math.min(tw + 8, to - from), 17, 4, new Color(0, 0, 0, 110));
            ui.text(name, from + 8, item.y + 8, 11, Color.WHITE, true);
        }
    }

    /** The small buttons between two clips. */
    private void joints(Ui ui, List<Item> items) {
        for (int i = 0; i + 1 < e.project.clips.size(); i++) {
            float jx = x(e.project.startOf(i + 1));
            if (jx < left + 6 || jx > right) continue;
            double shortest = Math.min(e.project.clips.get(i).length(), e.project.clips.get(i + 1).length()) * zoom;
            Transition transition = e.project.clips.get(i).transition;
            boolean set = transition != Transition.NONE, on = e.kind == Editor.Kind.JOINT && e.index == i;
            if (shortest < 40 && !set && !on) continue;
            float size = 20, y = main + MAIN / 2 - size / 2 + 5;
            if (set) {
                float tw = (float) (e.project.transitionAfter(i) * zoom);
                ui.fill(jx, main, tw, 3, Ui.YELLOW);
            }
            boolean over = ui.over(jx - size / 2, y, size, size);
            ui.round(jx - size / 2, y, size, size, 6, on ? Ui.MINT : over ? Color.WHITE : set ? Ui.YELLOW : new Color(0xDFE5F2));
            ui.icon(set ? "blend" : "plus", jx - 6.5f, y + 3.5f, 13, Ui.DARK);
            if (over) {
                ui.pointer = 1;
                ui.tip(set ? tr("editor.transition." + Studio.name(transition)) : tr("editor.transition.tip"));
            }
            // It lies on top of the pieces, which already took the click.
            if (ui.event.kind() == Ui.DOWN && ui.event.button() == 0 && over) {
                e.select(Editor.Kind.JOINT, i);
                e.browser.open("transitions");
                ui.take("joint");
            }
        }
    }

    // ---- dragging ----

    private double snap(double time, Editor.Kind kind, int index) {
        snapped = -1;
        if (!e.snap) return time;
        double best = 8 / zoom, result = time;
        List<Double> points = new ArrayList<>(e.project.beats);
        points.add(0.0);
        if (kind != null) points.add(e.time);
        for (int i = 0; i <= e.project.clips.size(); i++) if (kind != Editor.Kind.CLIP) points.add(e.project.startOf(i));
        for (Editor.Kind each : new Editor.Kind[]{Editor.Kind.LAYER, Editor.Kind.TEXT, Editor.Kind.SOUND}) {
            int count = each == Editor.Kind.LAYER ? e.project.layers.size() : each == Editor.Kind.TEXT ? e.project.texts.size() : e.project.sounds.size();
            for (int i = 0; i < count; i++) {
                if (each == kind && i == index) continue;
                points.add(e.start(each, i));
                points.add(e.start(each, i) + e.length(each, i));
            }
        }
        for (double point : points) {
            double away = Math.abs(point - time);
            if (away < best) {
                best = away;
                result = point;
                snapped = point;
            }
        }
        return result;
    }

    private void drag(Ui ui) {
        boolean carry = ui.dragging("carry"), trimLeft = ui.dragging("trimleft"), trimRight = ui.dragging("trimright");
        if (!carry && !trimLeft && !trimRight || original == null) return;
        // Pieces can be pulled past the edge of the screen.
        if (ui.mouseX > right - 16 || ui.mouseX < left + 6 && scroll > 0) {
            scroll = Math.max(0, scroll + (ui.mouseX > right - 16 ? 12 : -12) / zoom);
            ui.wakeIn(30);
        }
        ui.pointer = carry ? 3 : 2;
        double by = at(ui.mouseX) - grabTime;
        if (Math.abs(ui.mouseX - ui.grabX) < 3 && Math.abs(by * zoom) < 3) return;
        if (carry) carry(by); else if (trimLeft) trimLeft(by); else trimRight(by);
    }

    private void carry(double by) {
        if (e.kind == Editor.Kind.CLIP) {
            double middle = grabStart + by + e.clip().length() / 2;
            List<Project.Clip> clips = e.project.clips;
            while (e.index > 0 && middle < e.project.startOf(e.index - 1) + clips.get(e.index - 1).length() / 2) swap(-1);
            while (e.index + 1 < clips.size() && middle > e.project.startOf(e.index + 1) + clips.get(e.index + 1).length() / 2) swap(1);
            return;
        }
        double length = e.length(e.kind, e.index), start = Math.max(0, grabStart + by), end = start + length;
        double a = snap(start, e.kind, e.index), pointA = snapped, b = snap(end, e.kind, e.index);
        if (snapped >= 0 && (pointA < 0 || Math.abs(b - end) < Math.abs(a - start))) start = Math.max(0, b - length);
        else if (pointA >= 0) {
            start = a;
            snapped = pointA;
        }
        start = Math.min(start, Math.max(0, e.project.duration() - 0.1));
        switch (e.kind) {
            case LAYER -> e.clip().start = start;
            case SOUND -> e.sound().start = start;
            case TEXT -> {
                e.text().start = start;
                e.text().end = start + length;
            }
            default -> { }
        }
        e.touch();
    }

    private void swap(int by) {
        java.util.Collections.swap(e.project.clips, e.index, e.index + by);
        e.index += by;
        // The transition belongs to the place between two clips, not to the clip that moved away.
        e.project.clips.getLast().transition = Transition.NONE;
        e.touch();
    }

    private void trimLeft(double by) {
        double edge = grabStart + by;
        by = snap(edge, e.kind, e.index) - grabStart;
        switch (original) {
            case Project.Clip old -> {
                Project.Clip clip = e.clip();
                double length = old.length(), per = (old.out - old.in) / length;
                by = Math.min(by, length - Project.MIN_CLIP);
                if (e.kind == Editor.Kind.LAYER) by = Math.max(by, -old.start);
                if (old.photo) {
                    clip.out = old.out - by * per;
                } else {
                    by = Math.max(by, -old.in / per);
                    clip.in = old.in + by * per;
                }
                if (e.kind == Editor.Kind.LAYER) clip.start = old.start + by;
                clip.keys = shifted(old, by);
            }
            case Project.Text old -> {
                by = Math.clamp(by, -old.start, old.length() - Project.MIN_CLIP);
                e.text().start = old.start + by;
                e.text().keys = shifted(old, by);
            }
            case Project.Sound old -> {
                by = Math.clamp(by, Math.max(-old.start, old.loop ? -old.start : -old.offset), old.length - Project.MIN_CLIP);
                Project.Sound sound = e.sound();
                sound.start = old.start + by;
                sound.length = old.length - by;
                sound.offset = old.loop && old.full > 0 ? ((old.offset + by) % old.full + old.full) % old.full : old.offset + by;
            }
            default -> { }
        }
        e.touch();
    }

    private static List<Place.Key> shifted(Place old, double by) {
        List<Place.Key> keys = new ArrayList<>();
        for (Place.Key key : old.keys) {
            Place.Key moved = Project.copy(key, Place.Key.class);
            moved.t = Math.max(0, key.t - by);
            keys.add(moved);
        }
        return keys;
    }

    private void trimRight(double by) {
        switch (original) {
            case Project.Clip old -> {
                double length = old.length(), per = (old.out - old.in) / length, end = snap(grabStart + length + by, e.kind, e.index) - grabStart;
                e.clip().out = Math.clamp(old.in + Math.max(Project.MIN_CLIP, end) * per, old.in + Project.MIN_CLIP * per, Math.max(old.sourceDuration, old.out));
            }
            case Project.Text old -> e.text().end = Math.max(old.start + Project.MIN_CLIP, snap(old.end + by, e.kind, e.index));
            case Project.Sound old -> {
                double end = snap(old.start + old.length + by, e.kind, e.index) - old.start;
                e.sound().length = Math.clamp(end, Project.MIN_CLIP, old.loop ? 36000 : Math.max(Project.MIN_CLIP, old.full - old.offset));
            }
            default -> { }
        }
        e.touch();
    }
}
