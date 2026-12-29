package dev.laqta.studio;

import dev.laqta.audio.Microphone;
import dev.laqta.core.Config;
import dev.laqta.core.Encoders;
import dev.laqta.core.FFmpeg;
import dev.laqta.core.Updates;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import static dev.laqta.studio.Studio.tr;

final class Settings implements Studio.Page {
    private static final String[] TABS = {"video", "sound", "recording", "general"}, ICONS = {"video", "mic", "circle", "settings"};
    private static int tab;
    private final Studio studio;
    private final Config config;
    private List<String> microphones = List.of("");
    private float x, y, w;
    /** The action that gets the next key pressed. */
    private String waiting;

    Settings(Studio studio) {
        this.studio = studio;
        config = studio.app.config;
        // Asking the system for microphones can take a moment.
        studio.pictures.worker.execute(() -> {
            List<String> found = new ArrayList<>(List.of(""));
            found.addAll(Microphone.devices());
            studio.stage.post(() -> microphones = found);
        });
    }

    static String resolution(int height) {
        return switch (height) {
            case 0 -> tr("settings.height." + (dev.laqta.core.App.get().inGame() ? "window" : "screen"));
            case 1440 -> "2K";
            case 2160 -> "4K";
            default -> height + "p";
        };
    }

    @Override
    public void draw(Ui ui) {
        if (ui.button("back", 14, 12, 110, 34, tr("back"), "arrow-left", Ui.Style.PLAIN, true, null)) {
            studio.home();
            return;
        }
        ui.text(tr("settings"), 140, 19, 19, Ui.TEXT, true);
        ui.fill(0, 58, ui.width, 1, Ui.LINE);
        for (int i = 0; i < TABS.length; i++) {
            if (ui.button("tab" + i, 14, 76 + i * 46, 216, 40, tr("settings.tab." + TABS[i]), ICONS[i], i == tab ? Ui.Style.ON : Ui.Style.GHOST, true, null)) {
                tab = i;
                ui.resetScroll("settings");
            }
        }
        x = 250;
        w = Math.min(900, ui.width - x - 26);
        y = ui.scroll("settings", x, 72, w + 12, ui.height - 72);
        switch (tab) {
            case 0 -> video(ui);
            case 1 -> sound(ui);
            case 2 -> recording(ui);
            default -> general(ui);
        }
        ui.endScroll("settings", x, 72, w + 12, ui.height - 72, y + 20);
    }

    private void video(Ui ui) {
        String[] presets = {"light", "sharp", "best"};
        int[][] values = {{480, 30, 0}, {1080, 30, 1}, {1080, 60, 2}};
        float each = (w - 16) / 3;
        for (int i = 0; i < 3; i++) {
            float px = x + i * (each + 8);
            boolean on = config.height == values[i][0] && config.fps == values[i][1] && config.quality == values[i][2] && config.bitrate == 0;
            ui.round(px, y, each, 74, 12, Ui.PANEL);
            if (on) ui.outline(px, y, each, 74, 12, Ui.MINT, 1.6f);
            ui.center(tr("settings." + presets[i]), px + 8, y + 13, each - 16, 15, on ? Ui.MINT : Ui.TEXT, true);
            float line = y + 36;
            for (String text : Ui.wrap(tr("settings." + presets[i] + ".tip"), each - 20, 11)) {
                if (line < y + 62) ui.center(text, px + 10, line, each - 20, 11, Ui.DIM, false);
                line += 14;
            }
            if (ui.over(px, y, each, 74)) ui.pointer = 1;
            if (ui.clicked("preset" + i, px, y, each, 74)) {
                config.height = values[i][0];
                config.fps = values[i][1];
                config.quality = values[i][2];
                config.bitrate = 0;
            }
        }
        y += 84;
        List<String> encoders = new ArrayList<>(List.of("auto", "libx264"));
        encoders.addAll(FFmpeg.hardwareEncoders());
        choice(ui, "height", List.of(360, 480, 720, 1080, 1440, 2160, 0), config.height, Settings::resolution, value -> config.height = value);
        choice(ui, "fps", List.of(24, 30, 48, 60, 90, 120), config.fps, String::valueOf, value -> config.fps = value);
        choice(ui, "quality", List.of(0, 1, 2, 3), config.quality, value -> tr("settings.quality." + value), value -> config.quality = value);
        choice(ui, "bitrate", List.of(0, 2, 4, 8, 12, 16, 24, 35, 50, 80), config.bitrate, value -> value == 0 ? tr("settings.auto") : value + " Mbps", value -> config.bitrate = value);
        choice(ui, "encoder", encoders, config.encoder, value -> tr("settings.encoder." + value), value -> config.encoder = value);
        toggle(ui, "cursor", config.cursor, value -> config.cursor = value);
        List<String> screens = studio.host.screens();
        if (screens.size() > 1) choice(ui, "screen", java.util.stream.IntStream.range(0, screens.size()).boxed().toList(), config.screen, screens::get, value -> config.screen = value);
        int real = studio.host.screenHeight(), height = config.height == 0 ? real > 0 ? real : 1080 : real > 0 ? Math.min(real, config.height) : config.height, width = height * 16 / 9;
        long bits = config.bitrate > 0 ? config.bitrate * 1_000_000L : Encoders.bitrate(width, height, config.fps, config.quality);
        boolean cpu = config.activeEncoder().equals("libx264") || !studio.host.light();
        ui.label(tr("settings.estimate", config.height == 0 ? resolution(0) : width + "x" + height, Math.round((bits + config.audioBitrate * 1000L) * 60 / 8e6)), x + 6, y + 6, w - 12, 12.5f, Ui.DIM, false);
        ui.label(tr(cpu ? "settings.using_cpu" : "settings.using_gpu"), x + 6, y + 26, w - 12, 12.5f, cpu ? Ui.DIM : Ui.MINT, false);
        if (real > 0 && config.height > real) ui.label(tr("settings.height.app.tip", real + "p"), x + 6, y + 46, w - 12, 12.5f, Ui.YELLOW, true);
        else if (cpu && (height > 1080 || height >= 1080 && config.fps > 30)) ui.label(tr("settings.warn_cpu"), x + 6, y + 46, w - 12, 12.5f, Ui.YELLOW, true);
        y += 66;
    }

    private void sound(Ui ui) {
        String of = studio.app.inGame() ? "game_sound" : "computer_sound", loud = studio.app.inGame() ? "game_volume" : "computer_volume";
        toggle(ui, of, config.gameSound, value -> config.gameSound = value);
        slider(ui, loud, config.gameVolume, value -> config.gameVolume = value);
        toggle(ui, "microphone", config.microphone, value -> config.microphone = value);
        toggle(ui, "mic_clean", config.micClean, value -> config.micClean = value);
        slider(ui, "mic_volume", config.micVolume, value -> config.micVolume = value);
        choice(ui, "mic_device", microphones, config.micDevice, value -> value.isEmpty() ? tr("settings.auto") : value, value -> config.micDevice = value);
        choice(ui, "audio_bitrate", List.of(96, 128, 192, 256, 320), config.audioBitrate, value -> value + " kbps", value -> config.audioBitrate = value);
    }

    private void recording(Ui ui) {
        toggle(ui, "clip_mode", config.clipMode, value -> config.clipMode = value);
        choice(ui, "clip_length", List.of(15, 30, 45, 60, 90, 120, 180, 300, 600), config.clipSeconds, value -> Studio.time(value), value -> config.clipSeconds = value);
        choice(ui, "max_minutes", List.of(0, 5, 10, 15, 30, 60, 120), config.maxMinutes, value -> value == 0 ? tr("settings.max_minutes.never") : tr("settings.minutes", value), value -> config.maxMinutes = value);
        if (studio.app.inGame()) {
            toggle(ui, "auto_record", config.autoRecord, value -> config.autoRecord = value);
            toggle(ui, "indicator", config.indicator, value -> config.indicator = value);
            action(ui, "keys", tr("settings.change"), studio.host::openKeys);
        } else {
            toggle(ui, "bar", config.indicator, value -> config.indicator = value);
            y += 6;
            ui.label(tr("settings.hotkeys"), x + 4, y, w - 8, 14, Ui.TEXT, true);
            ui.label(tr("settings.hotkeys.tip"), x + 4, y + 20, w - 8, 11.5f, Ui.DIM, false);
            y += 42;
            for (String key : List.of("record", "clip", "screenshot", "open")) keyRow(ui, key);
        }
    }

    /** One action and its key. A click waits for the new key. */
    private void keyRow(Ui ui, String key) {
        boolean arabic = dev.laqta.core.Lang.arabic(), mine = key.equals(waiting);
        ui.round(x, y, w, 46, 12, Ui.PANEL);
        if (mine) ui.outline(x, y, w, 46, 12, Ui.MINT, 1.6f);
        ui.label(tr("settings.key." + key), arabic ? x + w * 0.5f : x + 16, y + 15, w * 0.5f - 16, 13.5f, Ui.TEXT, true);
        float bw = 210, bx = arabic ? x + 10 : x + w - bw - 10;
        if (ui.button("key" + key, bx, y + 7, bw, 32, mine ? tr("settings.key.press") : studio.app.keyName(key), null, mine ? Ui.Style.ON : Ui.Style.PLAIN, true, tr("settings.key.tip"))) {
            studio.host.leaveKey();
            waiting = mine ? null : key;
            if (!mine) studio.host.chooseKey(key, problem -> studio.stage.post(() -> {
                if (problem != null) studio.say(problem); else if (key.equals(waiting)) waiting = null;
            }));
        }
        y += 52;
    }

    private void general(Ui ui) {
        if (studio.host.updates() != null) update(ui, studio.host.updates());
        choice(ui, "language", List.of("auto", "en", "ar"), config.language, value -> tr("settings.language." + value), value -> config.language = value);
        if (studio.app.inGame()) toggle(ui, "menu_buttons", config.menuButtons, value -> config.menuButtons = value);
        else toggle(ui, "tray", config.tray, value -> config.tray = value);
        if (!studio.app.inGame()) action(ui, "report", tr("settings.report.copy"), () -> studio.say(tr(studio.host.report() ? "settings.report.done" : "settings.report.busy")));
        action(ui, "save_folder", tr("settings.change"), () -> studio.host.chooseFolder(config.videoFolder(), folder -> studio.stage.post(() -> config.folder = folder.toString())));
        ui.label(config.videoFolder().toString(), x + 16, y, w - 32, 12.5f, Ui.DIM, false);
        y += 34;
        ui.paragraph(tr("settings.about", version()), x + 16, y, w - 32, 12, Ui.DIM);
        y += 50;
    }

    private String version() { return studio.host.updates() == null ? "2" : studio.host.updates().now(); }

    private void update(Ui ui, Updates updates) {
        boolean arabic = dev.laqta.core.Lang.arabic(), there = updates.waiting();
        Updates.State state = updates.state();
        ui.round(x, y, w, 62, 12, Ui.PANEL);
        if (there) ui.outline(x, y, w, 62, 12, Ui.MINT, 1.6f);
        float bw = 190, bx = arabic ? x + 14 : x + w - bw - 14, tx = arabic ? x + bw + 30 : x + 16, tw = w - bw - 46;
        ui.label(there ? tr("update.there", updates.version()) : tr("update.now", updates.now()), tx, y + 13, tw, 14, there ? Ui.MINT : Ui.TEXT, true);
        ui.label(state == Updates.State.FAILED ? tr("update.failed") : there ? updates.news() : tr("update." + (state == Updates.State.NEWEST ? "newest" : "tip")), tx, y + 35, tw, 11.5f, Ui.DIM, false);
        boolean busy = state == Updates.State.CHECKING || state == Updates.State.LOADING || state == Updates.State.READY;
        String label = switch (state) {
            case CHECKING -> tr("update.checking");
            case LOADING -> tr("update.loading", Math.round(updates.done() * 100));
            case READY -> tr("update.installing");
            default -> there ? tr("update.get", updates.megabytes()) : tr("update.check");
        };
        if (ui.button("update", bx, y + 14, bw, 34, label, busy ? null : "download", there ? Ui.Style.MAIN : Ui.Style.PLAIN, !busy, null)) {
            if (there) studio.host.update();
            else Thread.ofVirtual().start(() -> {
                updates.check();
                studio.stage.post(() -> { });
            });
        }
        if (busy) ui.wakeIn(200);
        y += 68;
        toggle(ui, "updates", config.updates, value -> config.updates = value);
    }

    /** A line with a name and an explanation. Returns the edge its control should touch. */
    private float row(Ui ui, String key, float h) {
        ui.round(x, y, w, h, 12, Ui.PANEL);
        boolean arabic = dev.laqta.core.Lang.arabic();
        float text = w * 0.4f;
        ui.label(tr("settings." + key), arabic ? x + w - text - 16 : x + 16, y + 9, text, 14, Ui.TEXT, true);
        float line = y + 28;
        for (String part : Ui.wrap(tr("settings." + key + ".tip"), text, 11)) {
            if (line > y + h - 12) break;
            ui.label(part, arabic ? x + w - text - 16 : x + 16, line, text, 11, Ui.DIM, false);
            line += 14;
        }
        return arabic ? x + 14 : x + text + 40;
    }

    private void toggle(Ui ui, String key, boolean now, Consumer<Boolean> set) {
        row(ui, key, 56);
        boolean next = ui.toggle(key, dev.laqta.core.Lang.arabic() ? x + 16 : x + w - 60, y + 14, 44, "", now, null);
        if (ui.over(x, y, w, 56)) ui.pointer = 1;
        if (next == now && ui.clicked(key + "row", x, y, w, 56)) next = !now;
        if (next != now) set.accept(next);
        y += 62;
    }

    private <T> void choice(Ui ui, String key, List<T> values, T now, Function<T, String> label, Consumer<T> set) {
        float room = w * 0.6f - 54, at = 0;
        int lines = 1;
        List<String> labels = values.stream().map(label).toList();
        for (String text : labels) {
            float cw = Math.min(room, Ui.textWidth(text, 12, true) + 20);
            if (at + cw > room + 0.5f && at > 0) {
                at = 0;
                lines++;
            }
            at += cw + 5;
        }
        float h = Math.max(58, lines * 32 + 24), cx = row(ui, key, h);
        int hit = ui.chips(key, cx, y + (h - lines * 32 + 5) / 2, room, labels, values.indexOf(now));
        if (hit >= 0) set.accept(values.get(hit));
        y += h + 6;
    }

    private void slider(Ui ui, String key, float now, Consumer<Float> set) {
        float cx = row(ui, key, 58);
        double next = ui.slider(key, cx, y + 12, w * 0.6f - 60, "", now, 0, 2, 1, Math.round(now * 100) + "%");
        if (next != now) set.accept((float) next);
        y += 64;
    }

    private void action(Ui ui, String key, String label, Runnable action) {
        float cx = row(ui, key, 58);
        if (ui.button(key, cx, y + 13, 150, 32, label, null, Ui.Style.PLAIN, true, null)) action.run();
        y += 64;
    }

    @Override
    public boolean escape() {
        if (waiting == null) return false;
        waiting = null;
        studio.host.leaveKey();
        return true;
    }

    @Override
    public void close() {
        studio.host.leaveKey();
        config.save();
        studio.app.onWindowThread(studio.app.recorder()::settingsChanged);
        studio.host.settingsChanged();
    }
}
