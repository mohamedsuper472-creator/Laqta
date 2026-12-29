package dev.laqta.studio;

import dev.laqta.edit.Anim;
import dev.laqta.edit.Blend;
import dev.laqta.edit.Curve;
import dev.laqta.edit.Fonts;
import dev.laqta.edit.Mask;
import dev.laqta.edit.Place;
import dev.laqta.edit.Project;
import dev.laqta.edit.Transition;
import dev.laqta.edit.Voice;

import java.awt.Color;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntConsumer;

import static dev.laqta.studio.Studio.tr;

/** The settings of whatever is selected, on the right. */
final class Inspector {
    private static final int[] COLORS = {0xFFFFFF, 0x111111, 0x8E97B0, 0xFF3B5C, 0xEF2B2D, 0xFF7A1A, 0xFFD23F, 0xFFE800, 0xB6FF9C, 0x22C55E, 0x35F0C5, 0x18B8FF, 0x2F6BFF, 0x7C5CFF, 0xFF2BB5, 0xE08A00};

    private final Editor e;
    private String tab = "place";
    private boolean write;
    private float x, y, w;

    Inspector(Editor editor) { e = editor; }

    /** Puts the cursor into the words of the new text. */
    void writeNow() {
        write = true;
        tab = "words";
    }

    void draw(Ui ui, float left, float top, float width, float height) {
        ui.fill(left, top, width, height, Ui.PANEL);
        ui.fill(left, top, 1, height, Ui.LINE);
        ui.fill(left, top, width, 1, Ui.LINE);
        x = left + 14;
        w = width - 28;
        List<String> tabs = switch (e.kind) {
            case CLIP, LAYER -> e.clip().photo ? List.of("place", "motion", "color", "cut", "speed") : List.of("place", "sound", "speed", "motion", "color", "cut");
            case TEXT -> List.of("words", "place", "motion");
            default -> List.of();
        };
        float body = top + 6;
        if (!tabs.isEmpty()) {
            if (!tabs.contains(tab)) tab = tabs.getFirst();
            float each = (width - 12) / tabs.size();
            for (int i = 0; i < tabs.size(); i++) {
                String name = tabs.get(i);
                boolean on = name.equals(tab), over = ui.over(left + 6 + i * each, body, each, 40);
                Color ink = on ? Ui.MINT : over ? Ui.TEXT : Ui.DIM;
                String icon = switch (name) {
                    case "place" -> "move";
                    case "sound" -> "volume-2";
                    case "speed" -> "gauge";
                    case "motion" -> "activity";
                    case "color" -> "sliders-horizontal";
                    case "cut" -> "circle-dashed";
                    default -> "type";
                };
                ui.icon(icon, left + 6 + i * each + each / 2 - 7.5f, body + 4, 15, ink);
                ui.center(tr("inspector." + name), left + 6 + i * each, body + 23, each, 10, ink, true);
                if (on) ui.round(left + 6 + i * each + each / 2 - 12, body + 38, 24, 2.5f, 1.2f, Ui.MINT);
                if (over) ui.pointer = 1;
                if (ui.clicked("itab" + i, left + 6 + i * each, body, each, 40)) {
                    tab = name;
                    ui.unfocus();
                    ui.resetScroll("inspector");
                }
            }
            body += 45;
            ui.fill(left, body - 1, width, 1, Ui.LINE);
        }
        y = ui.scroll("inspector", left + 1, body, width - 3, top + height - body) + 12;
        switch (e.kind) {
            case NONE -> project(ui);
            case JOINT -> joint(ui);
            case SOUND -> sound(ui);
            default -> {
                switch (tab) {
                    case "place" -> place(ui);
                    case "sound" -> clipSound(ui);
                    case "speed" -> speed(ui);
                    case "motion" -> motion(ui);
                    case "color" -> color(ui);
                    case "cut" -> cut(ui);
                    default -> words(ui);
                }
            }
        }
        ui.endScroll("inspector", left + 1, body, width - 3, top + height - body, y + 12);
    }

    // ---- small helpers ----

    private void title(Ui ui, String key) {
        ui.label(tr(key), x, y, w, 12.5f, Ui.TEXT, true);
        y += 21;
    }

    private void change() { if (e.kind == Editor.Kind.TEXT) e.touchText(); else e.touch(); }

    private double slide(Ui ui, String key, double value, double min, double max, double normal, String shown) {
        double next = ui.slider(key, x, y, w, tr(key), value, min, max, normal, shown);
        y += 43;
        if (next != value) change();
        return next;
    }

    private float percent(Ui ui, String key, double value, double min, double max, double normal) { return (float) slide(ui, key, value, min, max, normal, Math.round(value * 100) + "%"); }

    private boolean toggle(Ui ui, String key, boolean on, String tip) {
        boolean next = ui.toggle(key, x, y, w, tr(key), on, tip == null ? null : tr(tip));
        y += 33;
        if (next != on) change();
        return next;
    }

    private <T extends Enum<T>> T chips(Ui ui, String key, T[] values, T now) {
        int hit = ui.chips(key, x, y, w, Arrays.stream(values).map(value -> tr(key + "." + Studio.name(value))).toList(), now.ordinal());
        y = ui.below + 14;
        if (hit < 0 || values[hit] == now) return now;
        change();
        return values[hit];
    }

    /** {@code now} may be -1 for no color when {@code none} is set. */
    private void colors(Ui ui, String key, int now, boolean none, IntConsumer set) {
        ui.label(tr(key), x, y, w, 12, Ui.DIM, false);
        y += 19;
        float size = 23, gap = (w - 9 * size) / 8;
        int count = COLORS.length + (none ? 1 : 0);
        for (int i = 0; i < count; i++) {
            int color = none ? i == 0 ? -1 : COLORS[i - 1] : COLORS[i];
            float cx = x + i % 9 * (size + gap), cy = y + i / 9 * (size + 6f);
            if (color < 0) {
                ui.round(cx, cy, size, size, 7, Ui.CARD);
                ui.icon("x", cx + 5, cy + 5, 13, Ui.DIM);
            } else ui.round(cx, cy, size, size, 7, new Color(color));
            if (color == now) ui.outline(cx - 2.5f, cy - 2.5f, size + 5, size + 5, 9, Ui.MINT, 2);
            if (ui.over(cx, cy, size, size)) ui.pointer = 1;
            if (ui.clicked(key + i, cx, cy, size, size) && color != now) {
                set.accept(color);
                change();
            }
        }
        y += (count + 8) / 9 * (size + 6) + 10;
    }

    // ---- nothing selected ----

    private void project(Ui ui) {
        Project p = e.project;
        title(ui, "inspector.project");
        ui.label(tr("editor.aspect"), x, y, w, 12, Ui.DIM, false);
        y += 19;
        Project.Aspect[] all = Project.Aspect.values();
        float each = (w - 10) / 3;
        for (int i = 0; i < all.length; i++) {
            float cx = x + i % 3 * (each + 5), cy = y + (float) (i / 3) * 62;
            boolean on = p.aspect == all[i], over = ui.over(cx, cy, each, 57);
            ui.round(cx, cy, each, 57, 9, over ? Ui.CARD_HOVER : Ui.CARD);
            if (on) ui.outline(cx, cy, each, 57, 9, Ui.MINT, 1.6f);
            float sh = all[i].h > all[i].w ? 28 : 28f * all[i].h / all[i].w, sw = sh * all[i].w / all[i].h;
            if (sw > 34) { sh *= 34 / sw; sw = 34; }
            ui.outline(cx + (each - sw) / 2, cy + 6 + (28 - sh) / 2, sw, sh, 3, on ? Ui.MINT : Ui.DIM, 1.6f);
            ui.center(all[i].label(), cx, cy + 40, each, 11, on ? Ui.MINT : Ui.TEXT, true);
            if (over) {
                ui.pointer = 1;
                ui.tip(tr("editor.aspect." + Studio.name(all[i])));
            }
            if (ui.clicked("aspect" + i, cx, cy, each, 57)) {
                p.aspect = all[i];
                e.touch();
            }
        }
        y += 130;
        ui.label(tr("editor.fit"), x, y, w, 12, Ui.DIM, false);
        y += 19;
        p.fit = chips(ui, "editor.fit", Project.Fit.values(), p.fit);
        p.duck = toggle(ui, "editor.duck", p.duck, "editor.duck.tip");
        if (!p.beats.isEmpty()) {
            y += 6;
            ui.label(tr("editor.beats", p.beats.size()), x, y, w, 12, Ui.DIM, false);
            y += 20;
            if (ui.button("cutbeats", x, y, w, 32, tr("editor.beats.split"), "scissors", Ui.Style.PLAIN, true, tr("editor.beats.split.tip"))) e.cutOnBeats();
            y += 37;
            if (ui.button("nobeats", x, y, w, 30, tr("editor.beats.clear"), "x", Ui.Style.GHOST, true, null)) {
                p.beats.clear();
                e.touchText();
            }
            y += 36;
        }
        y += 8;
        ui.fill(x, y, w, 1, Ui.LINE);
        y += 12;
        title(ui, "inspector.keys");
        for (String line : tr("inspector.keys.list").split("\n")) {
            int cut = line.indexOf('|');
            String key = line.substring(0, cut);
            float kw = Ui.textWidth(key, 11, true) + 12;
            boolean arabic = dev.laqta.core.Lang.arabic();
            ui.round(arabic ? x + w - kw : x, y, kw, 19, 5, Ui.CARD);
            ui.text(key, (arabic ? x + w - kw : x) + 6, y + 4, 11, Ui.TEXT, true);
            ui.label(line.substring(cut + 1), arabic ? x : x + kw + 8, y + 4, w - kw - 8, 11.5f, Ui.DIM, false);
            y += 24;
        }
    }

    private void joint(Ui ui) {
        Project.Clip clip = e.project.clips.get(e.index);
        title(ui, "editor.transition");
        ui.label(tr("editor.transition." + Studio.name(clip.transition)), x, y, w, 15, Ui.MINT, true);
        y += 32;
        if (clip.transition != Transition.NONE) {
            clip.transitionTime = slide(ui, "editor.transition_time", clip.transitionTime, 0.1, 2, 0.6, "%.1f".formatted(clip.transitionTime));
            if (ui.button("notrans", x, y, w, 32, tr("editor.transition.remove"), "trash-2", Ui.Style.PLAIN, true, null)) e.delete();
            y += 40;
        }
        ui.paragraph(tr("editor.transition.tip"), x, y, w, 11.5f, Ui.DIM);
        y += 40;
    }

    // ---- videos, photos and stickers ----

    private void place(Ui ui) {
        Place place = e.place();
        boolean text = e.kind == Editor.Kind.TEXT, under = e.under();
        double local = Math.clamp(e.local(), 0, e.length(e.kind, e.index));
        float[] now = place.raw(local);
        float most = text ? 0.5f : 3;
        ui.g.setComposite(java.awt.AlphaComposite.SrcOver);
        float size = percent(ui, "editor.size", now[2], text ? 0.02 : 0.05, most, text ? 0.09 : e.kind == Editor.Kind.CLIP ? 1 : 0.5);
        float px = percent(ui, "editor.x", now[0], -0.5, 1.5, 0.5), py = percent(ui, "editor.y", now[1], -0.5, 1.5, 0.5);
        float angle = (float) slide(ui, "editor.angle", now[3], -180, 180, 0, Math.round(now[3]) + "°");
        if (size != now[2] || px != now[0] || py != now[1] || angle != now[3]) place.put(local, e.length(e.kind, e.index), px, py, size, angle);
        place.opacity = percent(ui, "editor.opacity", place.opacity, 0, 1, 1);
        boolean key = under && place.keyAt(local) != null;
        if (ui.button("key", x, y, w, 32, tr(key ? "editor.key.remove" : "editor.key.add"), key ? "diamond" : "diamond-plus", key ? Ui.Style.ON : Ui.Style.PLAIN, under, tr("editor.key.tip"))) e.toggleKey();
        y += 38;
        if (!place.keys.isEmpty()) {
            if (ui.button("nokeys", x, y, w, 30, tr("editor.key.clear", place.keys.size()), "x", Ui.Style.GHOST, true, null)) {
                float[] kept = place.raw(local);
                place.keys.clear();
                place.put(0, 0, kept[0], kept[1], kept[2], kept[3]);
                change();
            }
            y += 36;
        }
        if (ui.button("center", x, y, w, 30, tr("editor.reset"), "refresh-cw", Ui.Style.GHOST, true, null)) {
            place.keys.clear();
            place.put(0, 0, 0.5f, text ? 0.8f : 0.5f, text ? 0.09f : e.kind == Editor.Kind.CLIP ? 1 : 0.5f, 0);
            place.opacity = 1;
            change();
        }
        y += 40;
        Project.Clip clip = e.clip();
        if (clip == null) return;
        ui.fill(x, y, w, 1, Ui.LINE);
        y += 14;
        float half = (w - 6) / 2;
        if (ui.button("mirror", x, y, half, 32, tr("editor.mirror"), "flip-horizontal-2", clip.mirror ? Ui.Style.ON : Ui.Style.PLAIN, true, null)) {
            clip.mirror = !clip.mirror;
            change();
        }
        if (ui.button("turn", x + half + 6, y, half, 32, tr("editor.turn"), "rotate-cw", clip.turn != 0 ? Ui.Style.ON : Ui.Style.PLAIN, true, null)) {
            clip.turn = (clip.turn + 1) % 4;
            change();
        }
        y += 44;
        title(ui, "editor.crop");
        clip.cropLeft = percent(ui, "editor.crop.left", clip.cropLeft, 0, 0.45, 0);
        clip.cropRight = percent(ui, "editor.crop.right", clip.cropRight, 0, 0.45, 0);
        clip.cropTop = percent(ui, "editor.crop.top", clip.cropTop, 0, 0.45, 0);
        clip.cropBottom = percent(ui, "editor.crop.bottom", clip.cropBottom, 0, 0.45, 0);
        if (!clip.photo) clip.stabilize = toggle(ui, "editor.stabilize", clip.stabilize, "editor.stabilize.tip");
    }

    private void clipSound(Ui ui) {
        Project.Clip clip = e.clip();
        if (!clip.audio) {
            ui.paragraph(tr("editor.no_sound"), x, y, w, 12.5f, Ui.DIM);
            y += 40;
            return;
        }
        clip.volume = percent(ui, clip.split ? "editor.game_volume" : "editor.volume", clip.volume, 0, 2, 1);
        if (clip.split) clip.voiceVolume = percent(ui, "editor.voice_volume", clip.voiceVolume, 0, 2, 1);
        clip.clean = toggle(ui, "editor.clean", clip.clean, "editor.clean.tip");
        if (e.kind == Editor.Kind.CLIP) {
            clip.fadeIn = toggle(ui, "editor.fade_in", clip.fadeIn, null);
            clip.fadeOut = toggle(ui, "editor.fade_out", clip.fadeOut, null);
        }
        y += 6;
        title(ui, "editor.panel.voice");
        clip.voice = chips(ui, "editor.voice", Voice.values(), clip.voice);
    }

    private void speed(Ui ui) {
        Project.Clip clip = e.clip();
        if (clip.photo) {
            clip.out = slide(ui, "editor.length", clip.out, 0.3, 20, 4, "%.1f".formatted(clip.out));
            return;
        }
        List<Double> speeds = List.of(0.25, 0.5, 0.75, 1.0, 1.25, 1.5, 2.0, 3.0, 4.0);
        // Halves are as far from normal as doubles.
        double place = Math.log(clip.speed) / Math.log(2);
        double next = slide(ui, "editor.speed", place, -3, 3, 0, Timeline.speed(clip.speed));
        if (next != place) clip.speed = Math.round(Math.pow(2, next) * 20) / 20.0;
        clip.speed = Math.clamp(clip.speed, 0.125, 8);
        int hit = ui.chips("speeds", x, y, w, speeds.stream().map(Timeline::speed).toList(), speeds.indexOf(clip.speed));
        if (hit >= 0) {
            clip.speed = speeds.get(hit);
            change();
        }
        y = ui.below + 18;
        title(ui, "editor.curve");
        Curve[] all = Curve.values();
        float cw = (w - 7) / 2, ch = 58;
        for (int i = 0; i < all.length; i++) {
            float cx = x + i % 2 * (cw + 7), cy = y + (float) (i / 2) * (ch + 6);
            boolean on = clip.curve == all[i], over = ui.over(cx, cy, cw, ch);
            ui.round(cx, cy, cw, ch, 9, over ? Ui.CARD_HOVER : Ui.CARD);
            if (on) ui.outline(cx, cy, cw, ch, 9, Ui.MINT, 1.6f);
            java.awt.geom.Path2D line = new java.awt.geom.Path2D.Float();
            for (int j = 0; j < 10; j++) {
                double up = (Math.log(all[i].speeds[j]) / Math.log(5) + 1) / 2;
                float lx = cx + 10 + (cw - 20) * j / 9, ly = cy + 34 - (float) up * 26;
                if (j == 0) line.moveTo(lx, ly); else line.lineTo(lx, ly);
            }
            ui.g.setColor(on ? Ui.MINT : Ui.VIOLET);
            ui.g.setStroke(new java.awt.BasicStroke(2, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
            ui.g.draw(line);
            ui.center(tr("editor.curve." + Studio.name(all[i])), cx + 4, cy + 40, cw - 8, 11, on ? Ui.MINT : Ui.TEXT, true);
            if (over) ui.pointer = 1;
            if (ui.clicked("curve" + i, cx, cy, cw, ch) && !on) {
                clip.curve = all[i];
                clip.curveFrom = 0;
                clip.curveTo = 1;
                change();
            }
        }
        y += (float) ((all.length + 1) / 2) * (ch + 6);
    }

    private void motion(Ui ui) {
        Place place = e.place();
        title(ui, "editor.enter");
        Anim enter = place.enter, leave = place.leave;
        Anim.Loop loop = place.loop;
        place.enter = chips(ui, "editor.anim", Anim.values(), place.enter);
        if (place.enter != Anim.NONE) place.enterTime = slide(ui, "editor.anim_time", place.enterTime, 0.1, 2, 0.5, "%.1f".formatted(place.enterTime));
        // The two lists share their names, so their buttons need different ones.
        title(ui, "editor.leave");
        int hit = ui.chips("leave", x, y, w, Arrays.stream(Anim.values()).map(value -> tr("editor.anim." + Studio.name(value))).toList(), place.leave.ordinal());
        y = ui.below + 14;
        if (hit >= 0) {
            place.leave = Anim.values()[hit];
            change();
        }
        if (place.leave != Anim.NONE) {
            double next = ui.slider("leavetime", x, y, w, tr("editor.anim_time"), place.leaveTime, 0.1, 2, 0.5, "%.1f".formatted(place.leaveTime));
            y += 43;
            if (next != place.leaveTime) {
                place.leaveTime = next;
                change();
            }
        }
        title(ui, "editor.loop");
        place.loop = chips(ui, "editor.loop", Anim.Loop.values(), place.loop);
        double start = e.start(e.kind, e.index), length = e.length(e.kind, e.index);
        // Shows the new movement at once.
        if (place.enter != enter && place.enter != Anim.NONE || place.loop != loop && place.loop != Anim.Loop.NONE) e.show(start, start + Math.min(length, place.enterTime + 1.5));
        else if (place.leave != leave && place.leave != Anim.NONE) e.show(start + length - place.leaveTime - 0.3, start + length - 0.02);
    }

    private void color(Ui ui) {
        Project.Clip clip = e.clip();
        clip.brightness = percent(ui, "editor.brightness", clip.brightness, -0.5, 0.5, 0);
        clip.contrast = percent(ui, "editor.contrast", clip.contrast, 0.5, 2, 1);
        clip.saturation = percent(ui, "editor.saturation", clip.saturation, 0, 3, 1);
        clip.warmth = percent(ui, "editor.warmth", clip.warmth, -1, 1, 0);
        clip.tint = percent(ui, "editor.tint", clip.tint, -1, 1, 0);
        clip.sharpness = percent(ui, "editor.sharpness", clip.sharpness, 0, 1, 0);
        clip.vignette = percent(ui, "editor.vignette", clip.vignette, 0, 1, 0);
        clip.grain = percent(ui, "editor.grain", clip.grain, 0, 1, 0);
        if (ui.button("plain", x, y, w, 30, tr("editor.reset"), "refresh-cw", Ui.Style.GHOST, clip.filtered(), null)) {
            clip.brightness = clip.warmth = clip.tint = clip.sharpness = clip.vignette = clip.grain = 0;
            clip.contrast = clip.saturation = 1;
            clip.look = dev.laqta.edit.Look.NONE;
            clip.effect = dev.laqta.edit.Effect.NONE;
            change();
        }
        y += 36;
        if (e.kind == Editor.Kind.CLIP && ui.button("allcolors", x, y, w, 30, tr("editor.apply_all"), "check", Ui.Style.PLAIN, true, null)) {
            for (Project.Clip each : e.project.clips) {
                each.brightness = clip.brightness;
                each.contrast = clip.contrast;
                each.saturation = clip.saturation;
                each.warmth = clip.warmth;
                each.tint = clip.tint;
                each.sharpness = clip.sharpness;
                each.vignette = clip.vignette;
                each.grain = clip.grain;
                each.look = clip.look;
            }
            change();
        }
        y += 36;
    }

    private void cut(Ui ui) {
        Project.Clip clip = e.clip();
        title(ui, "editor.mask");
        Mask[] all = Mask.values();
        float size = (w - 24) / 5;
        for (int i = 0; i < all.length; i++) {
            float cx = x + i % 5 * (size + 6), cy = y + (float) (i / 5) * (size + 6);
            boolean on = clip.mask == all[i], over = ui.over(cx, cy, size, size);
            ui.round(cx, cy, size, size, 9, over ? Ui.CARD_HOVER : Ui.CARD);
            if (on) ui.outline(cx, cy, size, size, 9, Ui.MINT, 1.6f);
            if (all[i] == Mask.NONE) ui.icon("x", cx + size / 2 - 9, cy + size / 2 - 9, 18, Ui.DIM);
            else {
                ui.g.setColor(on ? Ui.MINT : Ui.TEXT);
                ui.g.fill(java.awt.geom.AffineTransform.getTranslateInstance(cx + 10, cy + 10).createTransformedShape(all[i].shape(size - 20, size - 20)));
            }
            if (over) {
                ui.pointer = 1;
                ui.tip(tr("editor.mask." + Studio.name(all[i])));
            }
            if (ui.clicked("mask" + i, cx, cy, size, size) && !on) {
                clip.mask = all[i];
                change();
            }
        }
        y += (float) ((all.length + 4) / 5) * (size + 6) + 8;
        if (clip.mask != Mask.NONE) clip.maskSoft = percent(ui, "editor.mask_soft", clip.maskSoft, 0, 1, 0);
        title(ui, "editor.key_color");
        ui.label(tr("editor.key_color.tip"), x, y - 2, w, 11, Ui.DIM, false);
        y += 18;
        int[] keys = {-1, 0x00B140, 0x0047BB, 0x000000, 0xFFFFFF};
        float each = 30;
        for (int i = 0; i < keys.length; i++) {
            float cx = x + i * (each + 6);
            if (keys[i] < 0) {
                ui.round(cx, y, each, each, 8, Ui.CARD);
                ui.icon("x", cx + 7, y + 7, 16, Ui.DIM);
            } else ui.round(cx, y, each, each, 8, new Color(keys[i]));
            if (clip.key == keys[i]) ui.outline(cx - 2.5f, y - 2.5f, each + 5, each + 5, 10, Ui.MINT, 2);
            if (ui.over(cx, y, each, each)) ui.pointer = 1;
            if (ui.clicked("keycolor" + i, cx, y, each, each) && clip.key != keys[i]) {
                clip.key = keys[i];
                change();
            }
        }
        if (ui.button("pick", x + w - 52, y, 52, each, null, "pipette", e.picking ? Ui.Style.ON : Ui.Style.PLAIN, true, tr("editor.key_color.pick"))) {
            e.picking = !e.picking;
            if (e.playing()) e.pause();
        }
        y += each + 14;
        if (clip.key >= 0) {
            clip.keyRange = percent(ui, "editor.key_range", clip.keyRange, 0.02, 0.6, 0.25);
            clip.keySoft = percent(ui, "editor.key_soft", clip.keySoft, 0, 0.5, 0.08);
        }
        if (e.kind == Editor.Kind.LAYER) {
            title(ui, "editor.blend");
            clip.blend = chips(ui, "editor.blend", Blend.values(), clip.blend);
        }
    }

    // ---- texts and sounds ----

    private void words(Ui ui) {
        Project.Text text = e.text();
        if (write) {
            write = false;
            ui.focus = "value";
        }
        String next = ui.field("value", x, y, w, 74, text.value, tr("editor.text"), 400);
        if (!next.equals(text.value)) {
            text.value = next;
            change();
        }
        y += 86;
        title(ui, "editor.font");
        List<String> fonts = Fonts.names();
        float cw = (w - 12) / 3;
        for (int i = 0; i < fonts.size(); i++) {
            String name = fonts.get(i);
            float cx = x + i % 3 * (cw + 6), cy = y + (float) (i / 3) * 36;
            boolean on = name.equals(text.font), over = ui.over(cx, cy, cw, 31);
            ui.round(cx, cy, cw, 31, 8, over ? Ui.CARD_HOVER : Ui.CARD);
            if (on) ui.outline(cx, cy, cw, 31, 8, Ui.MINT, 1.6f);
            String sample = Fonts.get(name, "أبج").canDisplayUpTo("Ab") >= 0 || !name.equals("Bangers") && !name.equals("Bebas Neue") && !name.equals("Pacifico") && !name.equals("Press Start") ? "Ab أبج" : name;
            java.awt.Font font = Fonts.get(name, sample).deriveFont(name.equals("Press Start") ? 9f : 15f);
            ui.g.setFont(font);
            ui.g.setColor(on ? Ui.MINT : Ui.TEXT);
            var bounds = ui.g.getFontMetrics().getStringBounds(sample, ui.g);
            double shrink = Math.min(1, (cw - 10) / bounds.getWidth());
            ui.g.setFont(font.deriveFont((float) (font.getSize2D() * shrink)));
            ui.g.drawString(sample, (float) (cx + (cw - bounds.getWidth() * shrink) / 2), cy + 21);
            if (over) {
                ui.pointer = 1;
                ui.tip(name);
            }
            if (ui.clicked("font" + i, cx, cy, cw, 31) && !on) {
                text.font = name;
                change();
            }
        }
        y += (float) ((fonts.size() + 2) / 3) * 36 + 8;
        text.size = percentSize(ui, text);
        title(ui, "editor.letters");
        text.letters = chips(ui, "editor.letters", Project.Text.Letters.values(), text.letters);
        colors(ui, "editor.color", text.color, false, value -> text.color = value);
        colors(ui, "editor.color2", text.color2, true, value -> text.color2 = value);
        text.outlineWidth = percent(ui, "editor.outline_width", text.outlineWidth, 0, 0.35, 0.12);
        if (text.outlineWidth > 0) colors(ui, "editor.outline", text.outline, false, value -> text.outline = value);
        colors(ui, "editor.text_box", text.box, true, value -> text.box = value);
        colors(ui, "editor.glow", text.glow, true, value -> text.glow = value);
        text.shadow = toggle(ui, "editor.shadow", text.shadow, null);
    }

    private float percentSize(Ui ui, Project.Text text) {
        if (!text.keys.isEmpty()) return text.size;
        return percent(ui, "editor.size", text.size, 0.02, 0.5, 0.09);
    }

    private void sound(Ui ui) {
        Project.Sound sound = e.sound();
        ui.label(Timeline.soundName(sound), x, y, w, 14, Ui.MINT, true);
        y += 30;
        sound.volume = percent(ui, "editor.volume", sound.volume, 0, 2, 1);
        sound.fadeIn = slide(ui, "editor.sound_in", sound.fadeIn, 0, 5, 0, "%.1f".formatted(sound.fadeIn));
        sound.fadeOut = slide(ui, "editor.sound_out", sound.fadeOut, 0, 5, 0, "%.1f".formatted(sound.fadeOut));
        sound.music = toggle(ui, "editor.is_music", sound.music, "editor.is_music.tip");
        if (sound.music) e.project.duck = toggle(ui, "editor.duck", e.project.duck, "editor.duck.tip");
        boolean loop = sound.loop;
        sound.loop = toggle(ui, "editor.repeat", sound.loop, null);
        if (loop && !sound.loop) sound.length = Math.max(0.1, Math.min(sound.length, sound.full - sound.offset));
        if (sound.loop && !loop) sound.length = Math.max(sound.length, e.project.duration() - sound.start);
        y += 4;
        if (ui.button("beats", x, y, w, 32, tr("editor.beats.find"), "drum", Ui.Style.PLAIN, true, tr("editor.beats.find.tip"))) e.findBeats();
        y += 38;
        if (!e.project.beats.isEmpty()) {
            if (ui.button("cutbeats", x, y, w, 32, tr("editor.beats.split"), "scissors", Ui.Style.PLAIN, true, tr("editor.beats.split.tip"))) e.cutOnBeats();
            y += 38;
        }
        y += 6;
        sound.clean = toggle(ui, "editor.clean", sound.clean, "editor.clean.tip");
        title(ui, "editor.panel.voice");
        sound.voice = chips(ui, "editor.voice", Voice.values(), sound.voice);
    }
}
