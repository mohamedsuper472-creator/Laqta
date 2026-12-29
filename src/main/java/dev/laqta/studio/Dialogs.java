package dev.laqta.studio;

import dev.laqta.capture.Recorder;
import dev.laqta.core.Config;
import dev.laqta.core.Encoders;
import dev.laqta.core.Log;
import dev.laqta.core.Updates;
import dev.laqta.edit.Exporter;
import dev.laqta.edit.Project;
import dev.laqta.share.Discord;
import dev.laqta.share.Sharer;

import java.awt.Color;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static dev.laqta.studio.Studio.tr;

/** The windows that open over a page. */
final class Dialogs {
    private Dialogs() {}

    /** Draws the frame and returns its left and top edge. */
    private static float[] frame(Ui ui, float w, float h, String title) {
        float x = (ui.width - w) / 2, y = (ui.height - h) / 2;
        ui.round(x, y, w, h, 18, Ui.PANEL);
        ui.outline(x, y, w, h, 18, Ui.LINE, 1);
        ui.center(title, x + 50, y + 20, w - 100, 18, Ui.TEXT, true);
        return new float[]{x, y};
    }

    private static void bar(Ui ui, float x, float y, float w, double done) {
        ui.round(x, y, w, 10, 5, Ui.LINE);
        ui.glow(x, y, (float) (w * Math.clamp(done, 0.02, 1)), 10, 5, Ui.MINT, new Color(0x4C97F5));
        String text = Math.round(done * 100) + "%";
        ui.center(text, x, y + 18, w, 15, Ui.TEXT, true);
    }

    static Studio.Dialog confirm(String title, String detail, Runnable yes) {
        return (ui, studio) -> {
            float[] at = frame(ui, 380, 160, title);
            ui.center(detail, at[0] + 20, at[1] + 58, 340, 13, Ui.DIM, false);
            if (ui.button("no", at[0] + 24, at[1] + 102, 160, 36, tr("cancel"), null, Ui.Style.PLAIN, true, null)) studio.dialog = null;
            if (ui.button("yes", at[0] + 196, at[1] + 102, 160, 36, tr("library.delete"), "trash-2", Ui.Style.DANGER, true, null)) {
                studio.dialog = null;
                yes.run();
            }
        };
    }

    static Studio.Dialog update(Updates updates) {
        return (ui, studio) -> {
            Updates.State state = updates.state();
            boolean busy = state == Updates.State.LOADING || state == Updates.State.READY;
            float[] at = frame(ui, 460, 236, tr("update.toast"));
            float x = at[0] + 28, y = at[1];
            ui.center(tr("update.there", updates.version()), x, y + 56, 404, 15, Ui.MINT, true);
            float line = y + 88;
            for (String part : Ui.wrap(state == Updates.State.FAILED ? tr("update.failed") : updates.news(), 404, 12.5f)) {
                if (line > y + 130) break;
                ui.center(part, x, line, 404, 12.5f, Ui.DIM, false);
                line += 18;
            }
            if (busy) {
                if (state == Updates.State.READY) ui.center(tr("update.installing"), x, y + 178, 404, 15, Ui.TEXT, true);
                else bar(ui, x, y + 166, 404, updates.done());
                ui.wakeIn(150);
                return;
            }
            if (ui.button("later", x, y + 164, 130, 46, tr("update.later"), null, Ui.Style.PLAIN, true, null)) studio.dialog = null;
            if (ui.button("yes", x + 142, y + 164, 262, 46, tr("update.get", updates.megabytes()), "download", Ui.Style.MAIN, true, null)) studio.host.update();
        };
    }

    static Studio.Dialog rename(Path file, Consumer<Path> done) {
        String full = file.getFileName().toString();
        int dot = full.lastIndexOf('.');
        String[] name = {full.substring(0, dot)};
        return new Studio.Dialog() {
            private boolean opened;

            @Override
            public void draw(Ui ui, Studio studio) {
                float[] at = frame(ui, 420, 160, tr("library.rename"));
                if (!opened) ui.focus = "name";
                opened = true;
                boolean typing = ui.focus != null;
                name[0] = ui.field("name", at[0] + 24, at[1] + 54, 372, 36, name[0], "", 80);
                boolean enter = typing && ui.focus == null && ui.event.kind() == Ui.KEY && "ENTER".equals(ui.event.key());
                if (ui.button("no", at[0] + 24, at[1] + 104, 180, 36, tr("cancel"), null, Ui.Style.PLAIN, true, null)) studio.dialog = null;
                if (ui.button("yes", at[0] + 216, at[1] + 104, 180, 36, tr("done"), "check", Ui.Style.MAIN, true, null) || enter) {
                    studio.dialog = null;
                    ui.unfocus();
                    String clean = name[0].replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "").strip();
                    if (clean.isEmpty() || clean.equals(full.substring(0, dot))) return;
                    try {
                        done.accept(Files.move(file, Recorder.unique(file.getParent(), clean, full.substring(dot))));
                    } catch (IOException e) {
                        Log.warn("Could not rename", e);
                        studio.say(tr("home.in_use"));
                    }
                }
            }
        };
    }

    static final class Export implements Studio.Dialog {
        private static int size = 1080, quality = 1;
        private int fps;
        private final Project project;
        private boolean share;

        /** {@code smooth}: made from videos with 60 pictures a second, so it keeps them. */
        Export(Project project, boolean smooth) {
            fps = smooth ? 60 : 30;
            this.project = project;
            Exporter.reset();
        }

        @Override
        public void draw(Ui ui, Studio studio) {
            Exporter.State state = Exporter.state();
            if (state == Exporter.State.DONE && share) {
                studio.dialog = new Share(Exporter.result());
                studio.dialog.draw(ui, studio);
                return;
            }
            float w = 500;
            if (state == Exporter.State.RUNNING) {
                float[] at = frame(ui, w, 210, tr("export.running"));
                bar(ui, at[0] + 40, at[1] + 74, w - 80, Exporter.progress());
                if (ui.button("cancel", at[0] + 40, at[1] + 144, 200, 38, tr("cancel"), null, Ui.Style.PLAIN, true, null)) Exporter.cancel();
                if (ui.button("on", at[0] + 260, at[1] + 144, 200, 38, tr(studio.app.inGame() ? "export.play_on" : "export.behind"), null, Ui.Style.MAIN, true, tr("export.behind.tip"))) {
                    studio.dialog = null;
                    if (studio.app.inGame()) studio.leave();
                }
                ui.wakeIn(200);
                return;
            }
            if (state == Exporter.State.DONE) {
                float[] at = frame(ui, w, 236, tr("export.done"));
                ui.center(Exporter.result().getFileName().toString(), at[0] + 30, at[1] + 56, w - 60, 13, Ui.DIM, false);
                if (ui.button("play", at[0] + 40, at[1] + 88, 200, 38, tr("library.play"), "play", Ui.Style.PLAIN, true, null)) studio.app.openPath(Exporter.result());
                if (ui.button("folder", at[0] + 260, at[1] + 88, 200, 38, tr("library.folder"), "folder-open", Ui.Style.PLAIN, true, null)) studio.app.openPath(Exporter.result().getParent());
                if (ui.button("share", at[0] + 40, at[1] + 134, w - 80, 38, tr("share"), "share-2", Ui.Style.MAIN, true, null)) studio.dialog = new Share(Exporter.result());
                if (ui.button("done", at[0] + 40, at[1] + 182, w - 80, 34, tr("done"), null, Ui.Style.GHOST, true, null)) studio.dialog = null;
                return;
            }
            float[] at = frame(ui, w, 392, tr(state == Exporter.State.FAILED ? "toast.export_failed" : "export"));
            float x = at[0] + 34, y = at[1] + 62, wide = w - 68;
            List<Integer> sizes = List.of(480, 720, 1080, 1440, 2160), rates = List.of(24, 30, 60);
            ui.label(tr("settings.height"), x, y, wide, 13, Ui.DIM, true);
            int hit = ui.chips("size", x, y + 20, wide, sizes.stream().map(Settings::resolution).toList(), sizes.indexOf(size));
            if (hit >= 0) size = sizes.get(hit);
            y = ui.below + 16;
            ui.label(tr("settings.fps"), x, y, wide, 13, Ui.DIM, true);
            hit = ui.chips("fps", x, y + 20, wide, rates.stream().map(rate -> rate + " FPS").toList(), rates.indexOf(fps));
            if (hit >= 0) fps = rates.get(hit);
            y = ui.below + 16;
            ui.label(tr("export.quality"), x, y, wide, 13, Ui.DIM, true);
            hit = ui.chips("quality", x, y + 20, wide, List.of(tr("export.file.0"), tr("export.file.1"), tr("export.file.2")), quality);
            if (hit >= 0) quality = hit;
            y = ui.below + 18;
            int pw = project.aspect.width(size), ph = project.aspect.height(size);
            double megabytes = (Encoders.bitrate(pw, ph, fps, quality) + 192_000) / 8e6 * project.duration();
            ui.center(tr("export.size", pw + "x" + ph, megabytes < 10 ? "%.1f".formatted(megabytes) : String.valueOf(Math.round(megabytes))) + "   •   " + Studio.time(project.duration()), x, y, wide, 13, Ui.DIM, false);
            y += 30;
            if (ui.button("save", x, y, 210, 42, tr("export.start"), "download", Ui.Style.MAIN, true, tr("export.hint"))) start(studio, false);
            if (ui.button("discord", x + 222, y, 210, 42, tr("share"), "share-2", Ui.Style.MAIN, true, tr("export.share.tip"))) start(studio, true);
            if (ui.button("back", x, y + 50, wide, 32, tr("back"), null, Ui.Style.GHOST, true, null)) studio.dialog = null;
        }

        private void start(Studio studio, boolean toShare) {
            share = toShare;
            // One made for sharing goes to the library, and the share window opens when it is ready.
            Exporter.start(project.copy(), size, fps, quality, studio.app.config.activeEncoder(), share ? studio.app.config.videoFolder() : Config.downloadsFolder(), share);
        }
    }

    static final class Share implements Studio.Dialog {
        private static final int[] LIMITS = {10, 50, 500};
        private final Path video;

        Share(Path video) {
            this.video = video;
            Sharer.reset();
        }

        @Override
        public void draw(Ui ui, Studio studio) {
            Config config = studio.app.config;
            Sharer.State state = Sharer.state();
            float w = 520;
            if (state == Sharer.State.SHRINKING || state == Sharer.State.SENDING) {
                float[] at = frame(ui, w, 200, tr(state == Sharer.State.SENDING ? "share.sending" : "share.shrinking"));
                if (state == Sharer.State.SHRINKING) bar(ui, at[0] + 40, at[1] + 70, w - 80, Sharer.progress());
                if (ui.button("cancel", at[0] + 40, at[1] + 138, 210, 38, tr("cancel"), null, Ui.Style.PLAIN, state == Sharer.State.SHRINKING, null)) Sharer.cancel();
                if (ui.button("on", at[0] + 270, at[1] + 138, 210, 38, tr(studio.app.inGame() ? "export.play_on" : "export.behind"), null, Ui.Style.MAIN, true, tr("export.behind.tip"))) {
                    studio.dialog = null;
                    if (studio.app.inGame()) studio.leave();
                }
                ui.wakeIn(200);
                return;
            }
            if (state == Sharer.State.SENT || state == Sharer.State.COPIED) {
                String key = state == Sharer.State.SENT ? "share.sent" : "share.copied";
                float[] at = frame(ui, w, 170, tr(key));
                ui.center(tr(key + ".hint"), at[0] + 24, at[1] + 60, w - 48, 14, Ui.MINT, false);
                if (ui.button("done", at[0] + 150, at[1] + 106, w - 300, 38, tr("done"), "check", Ui.Style.MAIN, true, null)) studio.dialog = null;
                return;
            }
            boolean linked = !config.discordLink.isEmpty();
            float[] at = frame(ui, w, linked ? 330 : 352, tr("share"));
            float x = at[0] + 34, y = at[1] + 52, wide = w - 68;
            ui.center(video.getFileName().toString(), x, y, wide, 12.5f, Ui.DIM, false);
            y += 28;
            ui.label(tr("share.limit"), x, y, wide, 13, Ui.DIM, true);
            int hit = ui.chips("limit", x, y + 20, wide, Arrays.stream(LIMITS).mapToObj(limit -> tr("share.megabytes", limit)).toList(), Arrays.binarySearch(LIMITS, config.shareLimit));
            if (hit >= 0) {
                config.shareLimit = LIMITS[hit];
                config.save();
            }
            ui.label(tr("share.limit.tip"), x, ui.below + 7, wide, 11.5f, Ui.DIM, false);
            y = ui.below + 32;
            if (linked) {
                if (ui.button("send", x, y, wide, 42, tr("share.send"), "share-2", Ui.Style.MAIN, true, null)) Sharer.start(video, config.shareLimit, config.discordLink);
                if (ui.button("copy", x, y + 50, wide - 158, 36, tr("share.copy"), "copy", Ui.Style.PLAIN, true, tr("share.copy.tip"))) Sharer.start(video, config.shareLimit, null);
                if (ui.button("forget", x + wide - 150, y + 50, 150, 36, tr("share.forget"), "unlink", Ui.Style.GHOST, true, null)) {
                    config.discordLink = "";
                    config.save();
                }
                y += 98;
            } else {
                if (ui.button("copy", x, y, wide, 42, tr("share.copy"), "copy", Ui.Style.MAIN, true, tr("share.copy.tip"))) Sharer.start(video, config.shareLimit, null);
                if (ui.button("link", x, y + 50, wide, 36, tr("share.paste_link"), "link", Ui.Style.PLAIN, true, tr("share.paste_link.tip"))) {
                    String link = Discord.parseLink(studio.host.clipboard());
                    if (link == null) studio.say(tr("share.bad_link")); else {
                        config.discordLink = link;
                        config.save();
                    }
                }
                y += 96;
                for (String line : tr("share.how").split("\n")) {
                    ui.center(line, x, y, wide, 11.5f, Ui.DIM, false);
                    y += 15;
                }
                y += 4;
            }
            if (state == Sharer.State.FAILED) ui.center(tr(Sharer.error().substring(6)), x - 20, at[1] + 40 - 2, wide + 40, 12.5f, Ui.RED, true);
            if (ui.button("back", x, y, wide, 32, tr("back"), null, Ui.Style.GHOST, true, null)) studio.dialog = null;
        }
    }
}
