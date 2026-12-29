package dev.laqta.studio;

import dev.laqta.capture.Recorder;
import dev.laqta.core.Config;
import dev.laqta.core.Log;
import dev.laqta.edit.Library;
import dev.laqta.edit.Project;
import dev.laqta.edit.Template;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static dev.laqta.studio.Studio.tr;

/** The first page: recording, and everything that was made so far. */
final class Home implements Studio.Page {
    private enum Tab { VIDEOS("film"), PHOTOS("image"), PROJECTS("layers"), TEMPLATES("layout-template");
        final String icon;
        Tab(String icon) { this.icon = icon; }
    }

    private record Draft(Path file, long modified, String cover, double length, int clips) {}

    private static Tab tab = Tab.VIDEOS;
    private final Studio studio;
    private List<Library.Video> videos = List.of(), photos = List.of();
    private List<Draft> drafts = List.of();
    private final Set<Path> chosen = new LinkedHashSet<>();
    private int revision = -1;
    /** The template waiting for videos. */
    private Template template;

    Home(Studio studio) {
        this.studio = studio;
        reload();
    }

    void reload() {
        studio.pictures.worker.execute(() -> {
            List<Library.Video> v = studio.app.library.videos(), p = studio.app.library.photos();
            List<Draft> d = drafts();
            studio.stage.post(() -> {
                videos = v;
                photos = p;
                drafts = d;
                chosen.removeIf(path -> !Files.exists(path));
            });
        });
    }

    private static List<Draft> drafts() {
        List<Draft> drafts = new ArrayList<>();
        try {
            // The one project older versions kept.
            Path old = dev.laqta.core.App.get().dataDir.resolve("last-project.json");
            if (Files.exists(old)) {
                Files.createDirectories(Studio.projects());
                Files.move(old, Recorder.unique(Studio.projects(), "Laqta 1", ".json"));
            }
            if (!Files.isDirectory(Studio.projects())) return drafts;
            try (Stream<Path> files = Files.list(Studio.projects())) {
                for (Path file : files.filter(path -> path.toString().endsWith(".json")).toList()) {
                    Project project = Project.load(file);
                    if (project != null) drafts.add(new Draft(file, Files.getLastModifiedTime(file).toMillis(), project.clips.getFirst().path, project.duration(), project.clips.size()));
                }
            }
        } catch (IOException e) {
            Log.warn("Could not list the projects", e);
        }
        drafts.sort(Comparator.comparingLong(Draft::modified).reversed());
        return drafts;
    }

    @Override
    public void drop(List<Path> files) {
        List<Path> media = files.stream().filter(path -> Library.isVideo(path) || Library.isPhoto(path)).toList();
        if (media.isEmpty()) studio.say(tr("toast.bad_file")); else studio.edit(media);
    }

    @Override
    public boolean escape() {
        if (template == null && chosen.isEmpty()) return false;
        template = null;
        chosen.clear();
        return true;
    }

    @Override
    public void draw(Ui ui) {
        Recorder recorder = studio.app.recorder();
        if (revision != recorder.libraryRevision()) {
            if (revision >= 0) reload();
            revision = recorder.libraryRevision();
        }
        top(ui);
        side(ui, recorder);
        content(ui, 292, 116, ui.width - 292 - 14, ui.height - 116);
        if (recorder.isRecording() || recorder.isSaving()) ui.wakeIn(500);
    }

    private void top(Ui ui) {
        ui.image(studio.pictures.own("/assets/laqta/icon.png"), 16, 11, 36, 36, false);
        ui.text(tr("title"), 62, 18, 21, Ui.TEXT, true);
        if (studio.app.inGame() && ui.tool(ui.width - 48, 12, 34, "x", tr("studio.close"), true)) studio.host.close();
        if (ui.tool(ui.width - (studio.app.inGame() ? 88 : 48), 12, 34, "settings", tr("settings"), true)) studio.settings();
        var updates = studio.host.updates();
        if (updates != null && updates.waiting()) {
            boolean busy = updates.state() == dev.laqta.core.Updates.State.LOADING || updates.state() == dev.laqta.core.Updates.State.READY;
            String text = !busy ? tr("update.button") : updates.state() == dev.laqta.core.Updates.State.READY ? tr("update.installing") : tr("update.loading", Math.round(updates.done() * 100));
            float uw = Ui.textWidth(text, 13.5f, true) + 48;
            if (ui.button("update", ui.width - 58 - uw, 13, uw, 33, text, busy ? null : "download", Ui.Style.MAIN, !busy, tr("update.there", updates.version()))) studio.host.update();
            if (busy) ui.wakeIn(300);
        }
        float x = 292;
        for (Tab each : Tab.values()) {
            String label = tr("home." + Studio.name(each));
            float w = Ui.textWidth(label, 13.5f, true) + 48;
            if (ui.button("tab" + each, x, 14, w, 32, label, each.icon, each == tab ? Ui.Style.ON : Ui.Style.GHOST, true, null)) {
                tab = each;
                template = null;
                chosen.clear();
                ui.resetScroll("home");
            }
            x += w + 6;
        }
        ui.fill(0, 58, ui.width, 1, Ui.LINE);
    }

    private void side(Ui ui, Recorder recorder) {
        Config config = studio.app.config;
        float x = 14, y = 74, w = 264;
        boolean recording = recorder.isRecording();
        ui.round(x, y, w, ui.height - y - 14, 14, Ui.PANEL);
        y += 16;
        boolean over = ui.over(x + 16, y, w - 32, 64);
        ui.glow(x + 16, y, w - 32, 64, 14, over ? new Color(0xFF7A7A) : Ui.RED, recording ? new Color(0x8E1D3A) : new Color(0xE0356E));
        String big = recording ? tr("library.stop") : tr("library.record");
        float tw = Ui.textWidth(big, 19, true), start = x + (w - tw - 34) / 2;
        ui.g.setColor(Color.WHITE);
        if (recording) ui.round(start, y + 21, 22, 22, 5, Color.WHITE); else ui.g.fill(new java.awt.geom.Ellipse2D.Float(start, y + 21, 22, 22));
        ui.text(big, start + 34, recording ? y + 13 : y + 23, 19, Color.WHITE, true);
        if (recording) ui.text(Studio.time(recorder.recordingSeconds()), start + 34, y + 38, 13, Color.WHITE, true);
        if (over) {
            ui.pointer = 1;
            ui.tip(tr("home.record_key", studio.app.keyName("record")));
        }
        if (ui.clicked("record", x + 16, y, w - 32, 64)) {
            studio.app.onWindowThread(() -> {
                recorder.toggleRecording();
                studio.stage.post(() -> { });
            });
            if (!recording && studio.app.inGame()) studio.host.close();
        }
        y += 74;
        if (ui.button("clip", x + 16, y, w - 32, 34, tr("home.clip", config.clipSeconds), "history", Ui.Style.PLAIN, true, tr("home.clip.tip", studio.app.keyName("clip"))))
            studio.app.onWindowThread(recorder::saveClip);
        y += 40;
        if (!studio.app.inGame()) {
            if (ui.button("shot", x + 16, y, (w - 38) * 0.58f, 34, tr("home.screenshot"), "camera", Ui.Style.PLAIN, true, tr("home.screenshot.tip", studio.app.keyName("screenshot")))) studio.host.screenshot(false);
            if (ui.button("part", x + 22 + (w - 38) * 0.58f, y, (w - 38) * 0.42f, 34, tr("home.part"), "crop", Ui.Style.PLAIN, true, tr("home.part.tip"))) studio.host.screenshot(true);
            y += 40;
        }
        y += 8;
        ui.fill(x + 16, y, w - 32, 1, Ui.LINE);
        y += 10;
        boolean sound = config.gameSound, microphone = config.microphone, clean = config.micClean, clips = config.clipMode;
        config.gameSound = ui.toggle("sound", x + 18, y, w - 36, tr(studio.app.inGame() ? "settings.game_sound" : "home.computer_sound"), sound, null);
        config.microphone = ui.toggle("mic", x + 18, y + 31, w - 36, tr("settings.microphone"), microphone, tr("settings.microphone.tip"));
        config.micClean = ui.toggle("clean", x + 18, y + 62, w - 36, tr("settings.mic_clean"), clean, tr("settings.mic_clean.tip"));
        config.clipMode = ui.toggle("clips", x + 18, y + 93, w - 36, tr("settings.clip_mode"), clips, tr("settings.clip_mode.tip"));
        if (sound != config.gameSound || microphone != config.microphone || clean != config.micClean || clips != config.clipMode) {
            config.save();
            studio.app.onWindowThread(recorder::settingsChanged);
        }
        y += 132;
        ui.fill(x + 16, y, w - 32, 1, Ui.LINE);
        y += 12;
        String quality = Settings.resolution(config.height) + "  •  " + config.fps + " FPS  •  " + tr("settings.quality." + config.quality);
        if (ui.button("quality", x + 16, y, w - 32, 32, quality, "sliders-horizontal", Ui.Style.GHOST, true, tr("home.quality.tip"))) studio.settings();
        y += 42;
        if (recorder.isSaving()) ui.center(tr("library.saving"), x + 16, y, w - 32, 12.5f, Ui.YELLOW, true);
        else if (y < ui.height - 60) ui.paragraph(tr(studio.app.inGame() ? "home.hint.game" : "home.hint.app", studio.app.keyName("record"), studio.app.keyName("open")), x + 18, y, w - 36, 12, Ui.DIM);
    }

    private void content(Ui ui, float x, float y, float w, float h) {
        if (template != null) {
            ui.label(tr("home.pick_for", tr("template." + template.id())), x, 76, w - 330, 15, Ui.TEXT, true);
            if (ui.button("make", x + w - 316, 68, 200, 34, tr("home.make", chosen.size()), "sparkles", Ui.Style.MAIN, !chosen.isEmpty(), null)) {
                Template chosenTemplate = template;
                List<Path> files = List.copyOf(chosen);
                studio.work(tr("editor.building"), () -> {
                    List<Project.Clip> clips = new ArrayList<>();
                    for (Path file : files) clips.add(Studio.clip(studio.app, file));
                    return chosenTemplate.build(clips);
                }, studio::newProject);
            }
            if (ui.button("nomake", x + w - 108, 68, 108, 34, tr("cancel"), null, Ui.Style.PLAIN, true, null)) {
                template = null;
                chosen.clear();
                tab = Tab.TEMPLATES;
            }
        } else if (!chosen.isEmpty()) {
            actions(ui, x, w);
        } else {
            String heading = tr("home." + Studio.name(tab));
            ui.label(heading, x, 76, w - 330, 17, Ui.TEXT, true);
            if (tab == Tab.VIDEOS || tab == Tab.PHOTOS) {
                if (ui.button("import", x + w - 160, 68, 160, 34, tr("home.import"), "plus", Ui.Style.MAIN, true, tr("home.import.tip"))) studio.host.chooseFiles("media", files -> studio.stage.post(() -> drop(files)));
                if (ui.button("folder", x + w - 290, 68, 122, 34, tr("library.folder"), "folder-open", Ui.Style.PLAIN, true, null)) {
                    Path folder = tab == Tab.VIDEOS ? studio.app.config.videoFolder() : Config.pictureFolder();
                    try {
                        Files.createDirectories(folder);
                        studio.app.openPath(folder);
                    } catch (IOException e) {
                        Log.warn("Could not open the folder", e);
                    }
                }
            }
        }
        float at = ui.scroll("home", x, y, w, h);
        float bottom = switch (tab) {
            case VIDEOS -> grid(ui, videos, x, at, w);
            case PHOTOS -> grid(ui, photos, x, at, w);
            case PROJECTS -> projects(ui, x, at, w);
            case TEMPLATES -> templates(ui, x, at, w);
        };
        if (bottom == at) empty(ui, x, y, w, h);
        ui.endScroll("home", x, y, w, h, bottom + 10);
    }

    private void empty(Ui ui, float x, float y, float w, float h) {
        float middle = y + h / 2 - 60;
        ui.icon(tab.icon, x + w / 2 - 26, middle - 20, 52, new Color(0x39415A));
        ui.center(tr("home.empty." + Studio.name(tab)), x, middle + 46, w, 17, Ui.TEXT, true);
        ui.center(tr("home.empty." + Studio.name(tab) + ".hint", studio.app.keyName("record"), studio.app.keyName("screenshot")), x, middle + 72, w, 13, Ui.DIM, false);
    }

    private void actions(Ui ui, float x, float w) {
        Path first = chosen.iterator().next();
        boolean one = chosen.size() == 1;
        float at = x + w;
        at -= 36;
        if (ui.tool(at, 67, 34, "x", tr("home.unselect"), true)) chosen.clear();
        at -= 38;
        if (ui.tool(at, 67, 34, "trash-2", tr("library.delete"), true)) studio.dialog = Dialogs.confirm(tr("library.delete.title"), chosen.size() == 1 ? first.getFileName().toString() : tr("home.count", chosen.size()), () -> {
            for (Path path : chosen) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    Log.warn("Could not delete a file", e);
                    studio.say(tr("home.in_use"));
                }
            }
            chosen.clear();
            reload();
        });
        at -= 38;
        if (ui.tool(at, 67, 34, "pencil", tr("library.rename"), one)) studio.dialog = Dialogs.rename(first, renamed -> {
            chosen.clear();
            reload();
        });
        at -= 38;
        if (ui.tool(at, 67, 34, "download", tr("library.download"), one)) studio.app.library.download(first).thenAccept(path -> studio.stage.post(() -> studio.say(tr("toast.downloaded") + ": " + path.getFileName())));
        at -= 38;
        if (ui.tool(at, 67, 34, "share-2", tr("share"), one && Library.isVideo(first))) studio.dialog = new Dialogs.Share(first);
        at -= 38;
        if (ui.tool(at, 67, 34, "play", tr("library.play"), one)) studio.app.openPath(first);
        at -= 138;
        if (ui.button("edit", at, 67, 130, 34, tr("library.edit"), "scissors", Ui.Style.MAIN, true, null)) studio.edit(List.copyOf(chosen));
        ui.label(one ? first.getFileName().toString() : tr("home.count", chosen.size()), x, 76, at - x - 12, 14.5f, Ui.TEXT, true);
    }

    private float grid(Ui ui, List<Library.Video> items, float x, float y, float w) {
        if (items.isEmpty()) return y;
        int columns = Math.max(2, (int) (w / 215));
        float gap = 12, cw = (w - 10 - gap * (columns - 1)) / columns, picture = cw * 9 / 16, ch = picture + 44;
        for (int i = 0; i < items.size(); i++) {
            Library.Video item = items.get(i);
            float cx = x + i % columns * (cw + gap), cy = y + (float) (i / columns) * (ch + gap);
            if (!ui.visible(cx, cy, cw, ch)) continue;
            Path path = item.path();
            boolean on = chosen.contains(path), over = ui.over(cx, cy, cw, ch);
            card(ui, cx, cy, cw, ch, picture, path, over);
            var info = studio.app.library.info(path);
            if (info.isDone() && !info.isCompletedExceptionally()) {
                if (info.join().duration() > 0 && Library.isVideo(path)) badge(ui, Studio.time(info.join().duration()), cx + cw - 8, cy + picture - 26);
            } else if (!info.isDone()) {
                info.whenComplete((value, error) -> studio.stage.post(() -> { }));
            }
            ui.label(item.name(), cx + 10, cy + picture + 7, cw - 20, 13, Ui.TEXT, true);
            ui.label(details(item), cx + 10, cy + picture + 25, cw - 20, 11, Ui.DIM, false);
            float box = 22;
            if (over || on || template != null) {
                ui.round(cx + 8, cy + 8, box, box, 11, on ? Ui.MINT : new Color(10, 12, 20, 170));
                if (on) ui.icon("check", cx + 12, cy + 12, 14, Ui.DARK); else ui.outline(cx + 8, cy + 8, box, box, 11, Color.WHITE, 1.4f);
            }
            if (on) ui.outline(cx, cy, cw, ch, 12, Ui.MINT, 2);
            if (ui.clicked("mark" + path, cx + 4, cy + 4, 32, 32) || template != null && ui.clicked("item" + path, cx, cy, cw, ch)) {
                if (!chosen.remove(path)) chosen.add(path);
            } else if (ui.pressed(cx, cy, cw, ch)) {
                if (ui.doubleClick) studio.edit(List.of(path));
                chosen.clear();
                chosen.add(path);
            }
        }
        return y + (float) ((items.size() + columns - 1) / columns) * (ch + gap);
    }

    private static String details(Library.Video item) {
        String size = item.bytes() >= 1e9 ? "%.1f GB".formatted(item.bytes() / 1e9) : item.bytes() >= 1e6 ? "%d MB".formatted(Math.round(item.bytes() / 1e6)) : "%d KB".formatted(Math.max(1, item.bytes() / 1000));
        return java.time.Instant.ofEpochMilli(item.modified()).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("d/M/yyyy  HH:mm")) + "   " + size;
    }

    private void card(Ui ui, float x, float y, float w, float h, float picture, Path path, boolean over) {
        ui.round(x, y, w, h, 12, over ? Ui.CARD_HOVER : Ui.CARD);
        java.awt.Shape before = ui.g.getClip();
        ui.g.clip(new java.awt.geom.RoundRectangle2D.Float(x, y, w, picture + 14, 24, 24));
        BufferedImage image = studio.pictures.thumb(path);
        if (image != null) ui.image(image, x, y, w, picture, true); else ui.fill(x, y, w, picture, new Color(0x11141D));
        ui.g.setClip(before);
        if (over) ui.pointer = 1;
    }

    private static void badge(Ui ui, String text, float right, float y) {
        float w = Ui.textWidth(text, 11.5f, true) + 12;
        ui.round(right - w, y, w, 19, 6, new Color(8, 10, 18, 200));
        ui.text(text, right - w + 6, y + 4, 11.5f, Color.WHITE, true);
    }

    private float projects(Ui ui, float x, float y, float w) {
        if (drafts.isEmpty()) return y;
        int columns = Math.max(2, (int) (w / 215));
        float gap = 12, cw = (w - 10 - gap * (columns - 1)) / columns, picture = cw * 9 / 16, ch = picture + 44;
        for (int i = 0; i < drafts.size(); i++) {
            Draft draft = drafts.get(i);
            float cx = x + i % columns * (cw + gap), cy = y + (float) (i / columns) * (ch + gap);
            if (!ui.visible(cx, cy, cw, ch)) continue;
            boolean over = ui.over(cx, cy, cw, ch);
            card(ui, cx, cy, cw, ch, picture, Path.of(draft.cover), over);
            badge(ui, Studio.time(draft.length), cx + cw - 8, cy + picture - 26);
            String name = draft.file.getFileName().toString();
            ui.label(name.substring(0, name.length() - 5), cx + 10, cy + picture + 7, cw - 20, 13, Ui.TEXT, true);
            ui.label(tr("home.pieces", draft.clips), cx + 10, cy + picture + 25, cw - 20, 11, Ui.DIM, false);
            if (over) {
                ui.round(cx + cw - 72, cy + 6, 66, 30, 9, new Color(10, 12, 20, 200));
                if (ui.tool(cx + cw - 70, cy + 6, 30, "pencil", tr("library.rename"), true)) studio.dialog = Dialogs.rename(draft.file, path -> reload());
                if (ui.tool(cx + cw - 38, cy + 6, 30, "trash-2", tr("library.delete"), true)) studio.dialog = Dialogs.confirm(tr("home.delete_project"), tr("home.delete_project.hint"), () -> {
                    try {
                        Files.deleteIfExists(draft.file);
                    } catch (IOException e) {
                        Log.warn("Could not delete the project", e);
                    }
                    reload();
                });
            }
            if (ui.clicked("draft" + i, cx, cy, cw, ch)) {
                studio.openProject(draft.file);
                return y;
            }
        }
        return y + (float) ((drafts.size() + columns - 1) / columns) * (ch + gap);
    }

    private float templates(Ui ui, float x, float y, float w) {
        int columns = Math.max(2, (int) (w / 250));
        float gap = 12, cw = (w - 10 - gap * (columns - 1)) / columns, ch = cw * 9 / 16 + 62;
        Template[] all = Template.values();
        for (int i = 0; i < all.length; i++) {
            float cx = x + i % columns * (cw + gap), cy = y + (float) (i / columns) * (ch + gap);
            if (template(studio, ui, all[i], cx, cy, cw, ch)) {
                template = all[i];
                tab = Tab.VIDEOS;
                chosen.clear();
                ui.resetScroll("home");
            }
        }
        return y + (float) ((all.length + columns - 1) / columns) * (ch + gap);
    }

    /** One template with its picture; also used in the editor. */
    static boolean template(Studio studio, Ui ui, Template item, float x, float y, float w, float h) {
        if (!ui.visible(x, y, w, h)) return false;
        boolean over = ui.over(x, y, w, h);
        float picture = w * 9 / 16;
        ui.round(x, y, w, h, 12, over ? Ui.CARD_HOVER : Ui.CARD);
        java.awt.Shape before = ui.g.getClip();
        ui.g.clip(new java.awt.geom.RoundRectangle2D.Float(x, y, w, picture + 14, 24, 24));
        ui.fill(x, y, w, picture, new Color(0x11141D));
        ui.image(studio.pictures.own("/laqta-ui/templates/" + item.id() + ".jpg"), x, y, w, picture, false);
        ui.g.setClip(before);
        badge(ui, item.aspect.label(), x + w - 8, y + picture - 26);
        ui.label(tr("template." + item.id()), x + 10, y + picture + 7, w - 20, 13.5f, Ui.TEXT, true);
        float line = y + picture + 26;
        for (String part : Ui.wrap(tr("template." + item.id() + ".tip"), w - 20, 11)) {
            if (line + 12 > y + h) break;
            ui.label(part, x + 10, line, w - 20, 11, Ui.DIM, false);
            line += 14.5f;
        }
        if (over) ui.pointer = 1;
        return ui.clicked("template" + item, x, y, w, h);
    }
}
