package dev.laqta.studio;

import dev.laqta.edit.Content;
import dev.laqta.edit.Effect;
import dev.laqta.edit.Library;
import dev.laqta.edit.Look;
import dev.laqta.edit.Player;
import dev.laqta.edit.Project;
import dev.laqta.edit.Sounds;
import dev.laqta.edit.Stock;
import dev.laqta.edit.Template;
import dev.laqta.edit.TextImage;
import dev.laqta.edit.TextStyle;
import dev.laqta.edit.Transition;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static dev.laqta.studio.Studio.tr;

/** Everything that can be added, on the left. */
final class Browser {
    private static final String[][] TABS = {{"media", "folder"}, {"templates", "layout-template"}, {"text", "type"}, {"stickers", "sticker"}, {"sounds", "music"}, {"effects", "sparkles"}, {"looks", "palette"}, {"transitions", "blend"}};
    private static final int CELL_W = 160, CELL_H = 90, COLUMNS = 8;

    private final Editor e;
    private String tab = "media", media = "videos", sounds = "songs";
    private List<Library.Video> videos = List.of(), photos = List.of();
    private String words;
    private String playing;
    private int revision = -1;

    Browser(Editor editor) { e = editor; }

    void open(String name) { tab = name; }

    private void reload() {
        e.studio.pictures.worker.execute(() -> {
            List<Library.Video> v = e.studio.app.library.videos(), p = e.studio.app.library.photos();
            e.studio.stage.post(() -> {
                videos = v;
                photos = p;
            });
        });
    }

    void draw(Ui ui, float x, float y, float w, float h) {
        int now = e.studio.app.recorder().libraryRevision();
        if (now != revision) {
            reload();
            revision = now;
        }
        ui.fill(x, y, w, h, Ui.PANEL);
        ui.fill(x, y, w, 1, Ui.LINE);
        float rail = 66, each = Math.min(52, (h - 8) / TABS.length);
        for (int i = 0; i < TABS.length; i++) {
            float ty = y + 5 + i * each;
            boolean on = TABS[i][0].equals(tab), over = ui.over(x, ty, rail, each);
            if (on) ui.round(x + 5, ty + 1, rail - 10, each - 2, 9, new Color(0x1D3A44));
            else if (over) ui.round(x + 5, ty + 1, rail - 10, each - 2, 9, Ui.CARD);
            Color ink = on ? Ui.MINT : over ? Ui.TEXT : Ui.DIM;
            float mark = Math.min(18, each * 0.42f);
            ui.icon(TABS[i][1], x + (rail - mark) / 2, ty + each * 0.14f, mark, ink);
            ui.center(tr("browser." + TABS[i][0]), x + 5, ty + each * 0.63f, rail - 10, Math.min(10.5f, each * 0.24f), ink, true);
            if (over) ui.pointer = 1;
            if (ui.clicked("rail" + i, x, ty, rail, each)) {
                tab = TABS[i][0];
                words = null;
                ui.resetScroll("browser");
            }
        }
        ui.fill(x + rail, y, 1, h, Ui.LINE);
        ui.fill(x + w - 1, y, 1, h, Ui.LINE);
        float px = x + rail + 9, pw = w - rail - 16;
        switch (tab) {
            case "media" -> media(ui, px, y, pw, h);
            case "sounds" -> sounds(ui, px, y, pw, h);
            default -> {
                float at = ui.scroll("browser", px, y + 6, pw, h - 6);
                float bottom = switch (tab) {
                    case "templates" -> templates(ui, px, at, pw - 6);
                    case "text" -> texts(ui, px, at, pw - 6);
                    case "stickers" -> stickers(ui, px, at, pw - 6);
                    case "effects" -> effects(ui, px, at, pw - 6);
                    case "looks" -> looks(ui, px, at, pw - 6);
                    default -> transitions(ui, px, at, pw - 6);
                };
                ui.endScroll("browser", px, y + 6, pw, h - 6, bottom + 10);
            }
        }
    }

    // ---- videos and pictures ----

    private void media(Ui ui, float x, float y, float w, float h) {
        List<String> names = List.of("videos", "photos", "stock");
        int hit = ui.chips("media", x, y + 9, w, names.stream().map(name -> tr("browser." + name)).toList(), names.indexOf(media));
        if (hit >= 0) {
            media = names.get(hit);
            ui.resetScroll("media");
        }
        float top = ui.below + 7;
        if (!media.equals("stock")) {
            if (ui.button("import", x, top, w, 32, tr("home.import"), "plus", Ui.Style.PLAIN, true, tr("browser.import.tip"))) e.studio.host.chooseFiles("media", files -> e.studio.stage.post(() -> e.drop(files)));
            top += 40;
        }
        float at = ui.scroll("media", x, top, w, y + h - top);
        float cw = (w - 14) / 2, picture = cw * 9 / 16, ch = picture + 20;
        int count = 0;
        if (media.equals("stock")) {
            for (Stock item : Stock.values()) {
                float cx = x + count % 2 * (cw + 8), cy = at + (float) (count / 2) * (ch + 7);
                count++;
                if (!ui.visible(cx, cy, cw, ch)) continue;
                String name = tr("editor.stock." + Studio.name(item));
                sheet(ui, "stock", item.ordinal(), cx, cy, cw, picture);
                caption(ui, name, cx, cy, cw, picture, ch);
                add(ui, "stock" + item, cx, cy, cw, picture, ch, layer -> e.studio.work(tr("editor.loading"), () -> item.file(e.studio.app.dataDir), path -> e.studio.stage.post(() -> e.addMedia(List.of(path), layer))));
            }
        } else {
            List<Library.Video> items = media.equals("videos") ? videos : photos;
            for (Library.Video item : items) {
                float cx = x + count % 2 * (cw + 8), cy = at + (float) (count / 2) * (ch + 7);
                count++;
                if (!ui.visible(cx, cy, cw, ch)) continue;
                BufferedImage image = e.studio.pictures.thumb(item.path());
                ui.fill(cx, cy, cw, picture, Ui.BACK);
                if (image != null) ui.image(image, cx, cy, cw, picture, true);
                caption(ui, item.name(), cx, cy, cw, picture, ch);
                add(ui, "media" + item.path(), cx, cy, cw, picture, ch, layer -> e.addMedia(List.of(item.path()), layer));
            }
            if (items.isEmpty()) ui.paragraph(tr("home.empty." + media), x, at + 14, w, 12.5f, Ui.DIM);
        }
        ui.endScroll("media", x, top, w, y + h - top, at + (float) ((count + 1) / 2) * (ch + 7) + 6);
    }

    private static void caption(Ui ui, String name, float x, float y, float w, float picture, float h) {
        ui.label(name, x + 1, y + picture + 4, w - 2, 11, Ui.DIM, false);
    }

    /** A click puts it on the main line; the small button puts it on top of the video. */
    private void add(Ui ui, String id, float x, float y, float w, float picture, float h, java.util.function.Consumer<Boolean> add) {
        if (!ui.over(x, y, w, h)) return;
        ui.outline(x, y, w, picture, 4, Ui.MINT, 1.6f);
        boolean above = ui.over(x + w - 30, y + 4, 26, 26);
        ui.round(x + w - 30, y + 4, 26, 26, 8, above ? Ui.MINT : new Color(10, 12, 20, 200));
        ui.icon("layers", x + w - 24, y + 10, 14, above ? Ui.DARK : Color.WHITE);
        ui.round(x + 4, y + 4, 26, 26, 8, above ? new Color(10, 12, 20, 200) : Ui.MINT);
        ui.icon("plus", x + 10, y + 10, 14, above ? Color.WHITE : Ui.DARK);
        ui.pointer = 1;
        ui.tip(tr(above ? "browser.on_top" : "browser.on_main"));
        if (ui.clicked(id, x, y, w, h)) add.accept(above);
    }

    /** One small picture out of a sheet made ahead. */
    private void sheet(Ui ui, String name, int index, float x, float y, float w, float h) {
        BufferedImage sheet = e.studio.pictures.own("/laqta-ui/" + name + ".jpg");
        if (sheet == null) {
            ui.fill(x, y, w, h, Ui.BACK);
            return;
        }
        int sx = index % COLUMNS * CELL_W, sy = index / COLUMNS * CELL_H;
        ui.g.drawImage(sheet, Math.round(x), Math.round(y), Math.round(x + w), Math.round(y + h), sx, sy, sx + CELL_W, sy + CELL_H, null);
    }

    private interface Pick { void pick(int index); }

    private float gallery(Ui ui, String name, String key, Enum<?>[] items, int chosen, float x, float y, float w, Pick pick) {
        float cw = (w - 14) / 3, picture = cw * 9 / 16, ch = picture + 19;
        for (int i = 0; i < items.length; i++) {
            float cx = x + i % 3 * (cw + 7), cy = y + (float) (i / 3) * (ch + 5);
            if (!ui.visible(cx, cy, cw, ch)) continue;
            boolean over = ui.over(cx, cy, cw, ch);
            sheet(ui, name, i, cx, cy, cw, picture);
            if (i == chosen || over) ui.outline(cx, cy, cw, picture, 4, i == chosen ? Ui.MINT : Ui.DIM, i == chosen ? 2.2f : 1.2f);
            String label = tr("editor." + key + "." + Studio.name(items[i]));
            ui.center(label, cx, cy + picture + 4, cw, 10.5f, i == chosen ? Ui.MINT : Ui.DIM, i == chosen);
            if (over) {
                ui.pointer = 1;
                ui.tip(label);
            }
            if (ui.clicked(name + i, cx, cy, cw, ch)) pick.pick(i);
        }
        return y + (float) ((items.length + 2) / 3) * (ch + 5);
    }

    private float effects(Ui ui, float x, float y, float w) {
        ui.label(tr("browser.effects.tip"), x, y + 4, w, 11.5f, Ui.DIM, false);
        Project.Clip clip = shown();
        return gallery(ui, "effects", "effect", Effect.values(), clip == null ? -1 : clip.effect.ordinal(), x, y + 26, w, i -> {
            Project.Clip target = e.target();
            if (target == null) return;
            target.effect = Effect.values()[i];
            e.touch();
        });
    }

    private float looks(Ui ui, float x, float y, float w) {
        Project.Clip clip = shown();
        float at = y + 4;
        if (ui.button("alllooks", x, at, w, 30, tr("editor.apply_all"), "check", Ui.Style.PLAIN, clip != null, null)) {
            for (Project.Clip each : e.project.clips) each.look = clip.look;
            e.touch();
        }
        return gallery(ui, "looks", "look", Look.values(), clip == null ? -1 : clip.look.ordinal(), x, at + 40, w, i -> {
            Project.Clip target = e.target();
            if (target == null) return;
            target.look = Look.values()[i];
            e.touch();
        });
    }

    private float transitions(Ui ui, float x, float y, float w) {
        boolean joint = e.kind == Editor.Kind.JOINT;
        Transition now = joint ? e.project.clips.get(e.index).transition : null;
        float at = y + 4;
        if (!joint) at = ui.paragraph(tr("browser.transitions.tip"), x, at, w, 11.5f, Ui.DIM) + 4;
        else if (ui.button("alljoints", x, at, w, 30, tr("editor.apply_joints"), "check", Ui.Style.PLAIN, true, null)) {
            Project.Clip clip = e.project.clips.get(e.index);
            for (int i = 0; i + 1 < e.project.clips.size(); i++) {
                e.project.clips.get(i).transition = clip.transition;
                e.project.clips.get(i).transitionTime = clip.transitionTime;
            }
            e.touch();
        }
        return gallery(ui, "transitions", "transition", Transition.values(), now == null ? -1 : now.ordinal(), x, joint ? at + 40 : at, w, i -> {
            int index = joint ? e.index : nearestJoint();
            if (index < 0) {
                e.studio.say(tr("editor.transition.need"));
                return;
            }
            Project.Clip clip = e.project.clips.get(index);
            clip.transition = Transition.values()[i];
            e.select(Editor.Kind.JOINT, index);
            e.touch();
            // Shows it right away.
            double join = e.project.startOf(index + 1);
            e.show(Math.max(0, join - 0.7), join + clip.transitionTime + 0.5);
        });
    }

    private int nearestJoint() {
        int best = -1;
        for (int i = 0; i + 1 < e.project.clips.size(); i++) if (best < 0 || Math.abs(e.project.startOf(i + 1) - e.time) < Math.abs(e.project.startOf(best + 1) - e.time)) best = i;
        return best;
    }

    /** What the gallery marks as chosen: like {@link Editor#target()}, but without selecting anything. */
    private Project.Clip shown() {
        Project.Clip clip = e.clip();
        if (clip != null) return clip;
        int at = e.project.clipAt(e.time);
        return at < 0 ? null : e.project.clips.get(at);
    }

    // ---- templates, texts, stickers ----

    private float templates(Ui ui, float x, float y, float w) {
        y = ui.paragraph(tr("browser.templates.tip"), x, y + 4, w, 11.5f, Ui.DIM) + 4;
        float ch = w * 9 / 16 + 60;
        for (Template template : Template.values()) {
            if (Home.template(e.studio, ui, template, x, y, w, ch)) e.applyTemplate(template);
            y += ch + 10;
        }
        return y;
    }

    private float texts(Ui ui, float x, float y, float w) {
        if (words != null) return captions(ui, x, y, w);
        y += 4;
        if (ui.button("captions", x, y, w, 34, tr("editor.captions"), "captions", Ui.Style.MAIN, !e.project.clips.isEmpty(), tr("editor.captions.tip"))) words = "";
        y += 44;
        float cw = (w - 8) / 2, ch = 62;
        TextStyle[] all = TextStyle.values();
        for (int i = 0; i < all.length; i++) {
            float cx = x + i % 2 * (cw + 8), cy = y + (float) (i / 2) * (ch + 8);
            if (!ui.visible(cx, cy, cw, ch)) continue;
            TextStyle style = all[i];
            boolean over = ui.over(cx, cy, cw, ch), text = e.kind == Editor.Kind.TEXT;
            ui.round(cx, cy, cw, ch, 9, over ? Ui.CARD_HOVER : Ui.CARD);
            BufferedImage image = e.studio.pictures.get("style" + style + dev.laqta.core.Lang.arabic(), () -> {
                Project.Text sample = style.make(tr("browser.sample"));
                sample.angle = 0;
                sample.letters = sample.letters == Project.Text.Letters.KARAOKE ? sample.letters : Project.Text.Letters.ALL;
                return TextImage.render(sample, 600, 170, 0.5, 1);
            });
            if (image != null) ui.image(image, cx + 7, cy + 7, cw - 14, ch - 14, false);
            if (over) {
                ui.pointer = 1;
                ui.tip(tr(text ? "browser.text.restyle" : "browser.text.add"));
            }
            if (ui.clicked("style" + i, cx, cy, cw, ch)) {
                if (text) {
                    style.apply(e.text());
                    e.touchText();
                } else e.addText(style);
            }
        }
        return y + (float) ((all.length + 1) / 2) * (ch + 8);
    }

    private float captions(Ui ui, float x, float y, float w) {
        y += 4;
        ui.label(tr("editor.captions"), x, y + 2, w, 14, Ui.TEXT, true);
        y = ui.paragraph(tr("editor.captions.how"), x, y + 26, w, 11.5f, Ui.DIM) + 6;
        words = ui.field("words", x, y, w, 120, words, tr("editor.captions.hint"), 4000);
        y += 130;
        if (ui.button("spread", x, y, w, 34, tr("editor.captions.spread"), "wand-sparkles", Ui.Style.MAIN, !words.isBlank(), null)) {
            ui.unfocus();
            e.spreadCaptions(words);
            words = null;
            return y;
        }
        y += 42;
        if (ui.button("srt", x, y, w, 32, tr("editor.captions.file"), "folder-open", Ui.Style.PLAIN, true, tr("editor.captions.file.tip"))) e.studio.host.chooseFiles("captions", files -> e.studio.stage.post(() -> files.forEach(e::importCaptions)));
        y += 40;
        if (ui.button("nowords", x, y, w, 30, tr("back"), null, Ui.Style.GHOST, true, null)) {
            words = null;
            ui.unfocus();
        }
        return y + 36;
    }

    private float stickers(Ui ui, float x, float y, float w) {
        float size = (w - 18) / 4;
        y += 4;
        for (int i = 0; i < Content.STICKERS.size(); i++) {
            String id = Content.STICKERS.get(i);
            float cx = x + i % 4 * (size + 6), cy = y + (float) (i / 4) * (size + 6);
            if (!ui.visible(cx, cy, size, size)) continue;
            boolean over = ui.over(cx, cy, size, size);
            ui.round(cx, cy, size, size, 9, over ? Ui.CARD_HOVER : Ui.CARD);
            ui.image(e.studio.pictures.own("/laqta-stickers/" + id + ".png"), cx + 5, cy + 5, size - 10, size - 10, false);
            if (over) ui.pointer = 1;
            if (ui.clicked("sticker" + id, cx, cy, size, size)) e.addSticker(id);
        }
        return y + (float) ((Content.STICKERS.size() + 3) / 4) * (size + 6);
    }

    // ---- sounds ----

    private Boolean minecraft;

    /** Minecraft's own sounds are only offered where a copy of the game is found. */
    private boolean gameSounds() {
        if (minecraft == null) {
            try (var in = e.studio.app.gameSound("random/levelup")) {
                minecraft = in != null;
            } catch (java.io.IOException error) {
                minecraft = false;
            }
        }
        return minecraft;
    }

    private void sounds(Ui ui, float x, float y, float w, float h) {
        List<String> names = new ArrayList<>(List.of("songs"));
        for (String name : Sounds.categories().keySet()) if (!name.startsWith("mc_") || gameSounds()) names.add(name);
        int hit = ui.chips("category", x, y + 9, w, names.stream().map(name -> tr(name.equals("songs") ? "browser.songs" : "editor.sounds." + name)).toList(), names.indexOf(sounds));
        if (hit >= 0) {
            sounds = names.get(hit);
            ui.resetScroll("sounds");
        }
        float top = ui.below + 7;
        if (ui.button("file", x, top, w, 30, tr("editor.sounds.file"), "folder-open", Ui.Style.PLAIN, true, null)) e.studio.host.chooseFiles("sound", files -> e.studio.stage.post(() -> e.drop(files)));
        top += 37;
        float at = ui.scroll("sounds", x, top, w, y + h - top), line = at;
        if (sounds.equals("songs")) {
            for (Content.Song song : Content.SONGS) {
                row(ui, "song" + song.id(), tr("song." + song.id()), song.bpm() + " BPM", x, line, w - 8, () -> Content.songFile(song.id()), "song:" + song.id());
                line += 41;
            }
            line = ui.paragraph(tr("browser.songs.tip"), x, line + 4, w - 8, 11, Ui.DIM);
        } else {
            for (Sounds.Item item : Sounds.categories().getOrDefault(sounds, List.of())) {
                row(ui, "sound" + item.id(), tr("editor.sound." + item.id()), null, x, line, w - 8, () -> Sounds.file(item, e.studio.app.dataDir), "sound:" + item.id());
                line += 41;
            }
        }
        ui.endScroll("sounds", x, top, w, y + h - top, line + 6);
    }

    private void row(Ui ui, String id, String name, String detail, float x, float y, float w, Studio.Work<Path> file, String kept) {
        if (!ui.visible(x, y, w, 36)) return;
        boolean over = ui.over(x, y, w, 36), on = id.equals(playing);
        ui.round(x, y, w, 36, 9, over ? Ui.CARD_HOVER : Ui.CARD);
        if (ui.button("play" + id, x + 4, y + 4, 28, 28, null, on ? "square" : "play", on ? Ui.Style.ON : Ui.Style.GHOST, true, tr("editor.listen"))) {
            if (on) {
                playing = null;
                Player.stopSound();
            } else {
                playing = id;
                e.studio.pictures.worker.execute(() -> {
                    try {
                        Player.playSound(file.run(), null, 30);
                    } catch (Exception error) {
                        dev.laqta.core.Log.warn("Could not play the sound", error);
                    }
                });
            }
        }
        ui.text(Ui.fit(name, w - 78 - (detail == null ? 0 : 54), 12.5f, true), x + 38, y + 12, 12.5f, Ui.TEXT, true);
        if (detail != null) ui.text(detail, x + w - 88, y + 13, 10.5f, Ui.DIM, false);
        if (ui.button("add" + id, x + w - 32, y + 4, 28, 28, null, "plus", over ? Ui.Style.MAIN : Ui.Style.GHOST, true, tr("editor.sounds.add"))) {
            playing = null;
            Player.stopSound();
            e.studio.work(tr("editor.loading"), file, path -> e.studio.stage.post(() -> e.addSound(path, kept, kept.startsWith("song:"))));
        }
    }

}
