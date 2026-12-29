package dev.laqta.studio;

import dev.laqta.capture.Recorder;
import dev.laqta.core.App;
import dev.laqta.core.Lang;
import dev.laqta.core.Log;
import dev.laqta.edit.Library;
import dev.laqta.edit.Project;

import java.awt.Color;
import java.awt.Rectangle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Everything on Laqta's screen, in the game and in the computer app: the library, the editor and the settings. */
public final class Studio {
    /** What the window around the studio does for it. All of these may be called from the drawing thread. */
    public interface Host {
        String clipboard();
        /** Asks for files and answers later, from any thread. {@code kind}: media, sound or captions. */
        void chooseFiles(String kind, Consumer<List<Path>> then);
        void chooseFolder(Path now, Consumer<Path> then);
        void close();
        /** Opens the game's own list of keys; the computer app has none. */
        default void openKeys() {}
        /** Computer app: takes a picture of the whole screen or of a part drawn with the mouse. */
        default void screenshot(boolean part) {}
        /** Computer app: names of the screens that can be recorded. */
        default List<String> screens() { return List.of(); }
        /** Computer app: how many pixels high the recorded screen is, or 0. */
        default int screenHeight() { return 0; }
        /** Computer app: waits for a key and gives it to {@code action}. {@code then} gets a text to show, or null, on any thread. */
        default void chooseKey(String action, Consumer<String> then) {}
        /** Computer app: stops waiting for a key. */
        default void leaveKey() {}
        /** Computer app: newer versions of it, or null. */
        default dev.laqta.core.Updates updates() { return null; }
        /** Computer app: fetches the newer version, installs it and opens again. */
        default void update() {}
        /** Computer app: false when recording costs the CPU, and so the game, a lot. */
        default boolean light() { return true; }
        /** Computer app: copies what helps to find a problem. False when that did not work. */
        default boolean report() { return false; }
        /** Computer app: changed settings that the window itself follows. */
        default void settingsChanged() {}
    }

    interface Page {
        void draw(Ui ui);
        default void drop(List<Path> files) {}
        /** False when Escape should leave the page. */
        default boolean escape() { return false; }
        default void close() {}
        /** The part that changes by itself while a video plays, or null. */
        default Rectangle moving() { return null; }
        default void tick(Ui ui) {}
    }

    /** A window over the page. */
    interface Dialog {
        void draw(Ui ui, Studio studio);
        default boolean closes() { return true; }
    }

    static final Color SHADE = new Color(4, 6, 12, 190);

    final Host host;
    final Stage stage;
    final App app = App.get();
    final Pictures pictures = new Pictures(this);
    private Page page;
    Dialog dialog;
    private String message;
    private long messageUntil;
    /** The project to return to when the studio is opened again. */
    private static Path open;
    /** The version the user was already asked about since the program started. */
    private static String offered = "";
    /** A slow job going on: its title and how far it is, or -1. */
    private volatile String job;
    private volatile double jobDone;

    Studio(Host host, Stage stage) {
        this.host = host;
        this.stage = stage;
        page = new Home(this);
        // Loaded by the first thing the drawing thread does.
        if (open != null) stage.post(() -> openProject(open));
    }

    static String tr(String key, Object... args) { return Lang.tr("laqta." + key, args); }

    static String name(Enum<?> value) { return value.name().toLowerCase(java.util.Locale.ROOT); }

    static String time(double seconds) {
        int all = (int) Math.round(seconds);
        return all >= 3600 ? "%d:%02d:%02d".formatted(all / 3600, all / 60 % 60, all % 60) : "%d:%02d".formatted(all / 60, all % 60);
    }

    // ---- pages ----

    private void show(Page next) {
        page.close();
        page = next;
        dialog = null;
    }

    void home() {
        open = null;
        show(new Home(this));
    }

    void settings() { show(new Settings(this)); }
    public void openSettings() { settings(); }

    static Path projects() { return App.get().dataDir.resolve("projects"); }

    void openProject(Path file) {
        Project project = Project.load(file);
        if (project == null) {
            open = null;
            say(tr("toast.project_missing"));
            return;
        }
        open = file;
        show(new Editor(this, project, file));
    }

    void newProject(Project project) {
        String stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm"));
        open = Recorder.unique(projects(), stamp, ".json");
        project.save(open);
        show(new Editor(this, project, open));
    }

    /** Makes untouched clips from files, in the background, and hands them over on the drawing thread. */
    void clips(List<Path> files, Consumer<List<Project.Clip>> then) {
        work(tr("editor.loading"), () -> {
            List<Project.Clip> clips = new ArrayList<>();
            for (Path file : files) clips.add(clip(app, file));
            return clips;
        }, then);
    }

    static Project.Clip clip(App app, Path file) throws Exception {
        var info = app.library.info(file).get();
        if (info.width() == 0) throw new java.io.IOException("No picture in " + file.getFileName());
        Project.Clip clip = new Project.Clip();
        clip.path = file.toString();
        clip.photo = Library.isPhoto(file);
        clip.width = info.width();
        clip.height = info.height();
        clip.audio = info.audio() && !clip.photo;
        clip.split = info.split();
        clip.sourceDuration = clip.photo ? 3600 : info.duration();
        clip.out = clip.photo ? 4 : info.duration();
        return clip;
    }

    /** Opens the editor with these files on the timeline. */
    void edit(List<Path> files) {
        clips(files, clips -> {
            Project project = new Project();
            project.clips.addAll(clips);
            Project.Clip first = clips.getFirst();
            if (first.height > first.width * 1.2) project.aspect = Project.Aspect.TALL;
            newProject(project);
        });
    }

    // ---- slow jobs ----

    interface Work<T> { T run() throws Exception; }

    /** One slow job at a time; the screen stays alive and shows how far it is. */
    <T> void work(String title, Work<T> work, Consumer<T> then) {
        if (job != null) {
            say(tr("studio.busy"));
            return;
        }
        job = title;
        jobDone = -1;
        Page from = page;
        Thread thread = new Thread(() -> {
            try {
                T result = work.run();
                stage.post(() -> {
                    job = null;
                    if (page == from) then.accept(result);
                });
            } catch (Exception e) {
                Log.warn("A job failed", e);
                stage.post(() -> {
                    job = null;
                    say(e instanceof Message known ? known.getMessage() : tr("toast.bad_file"));
                });
            }
        }, "laqta-job");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    /** A failure with a text made for the user. */
    static final class Message extends Exception {
        Message(String text) { super(text); }
    }

    void progress(double part) { jobDone = part; }

    void say(String text) {
        message = text;
        messageUntil = System.currentTimeMillis() + 3500;
    }

    // ---- the window ----

    public void drop(List<Path> files) {
        if (dialog == null && !files.isEmpty()) page.drop(files);
    }

    /** Escape was pressed and nothing on the screen wanted it. */
    private void escape() {
        if (dialog != null) {
            if (dialog.closes()) dialog = null;
        } else if (!page.escape()) {
            if (page instanceof Home) host.close(); else home();
        }
    }

    /** Closes the studio from the editor and comes back to the same place next time. */
    void leave() { host.close(); }

    Rectangle moving() { return dialog == null && job == null && message == null ? page.moving() : null; }

    /** Set by the owner when recordings changed. */
    public void refresh() {
        if (page instanceof Home home) home.reload();
    }

    /** Draws only what moves while a video plays. */
    void tick(Ui ui) { page.tick(ui); }

    /** Shows a newer version once, in the middle of the first page, so that nobody has to look for it. */
    private void offerUpdate() {
        var updates = host.updates();
        if (updates == null || updates.state() != dev.laqta.core.Updates.State.AVAILABLE || offered.equals(updates.version())) return;
        if (dialog != null || job != null || !(page instanceof Home)) return;
        offered = updates.version();
        dialog = Dialogs.update(updates);
    }

    void frame(Ui ui) {
        offerUpdate();
        boolean typing = ui.focus != null;
        ui.blocked = dialog != null;
        ui.fill(0, 0, ui.width, ui.height, Ui.BACK);
        page.draw(ui);
        ui.blocked = false;
        if (dialog != null) {
            ui.fill(0, 0, ui.width, ui.height, SHADE);
            Dialog shown = dialog;
            shown.draw(ui, this);
        }
        String title = job;
        if (title != null) {
            float w = Math.max(230, Ui.textWidth(title, 13, true) + 60), x = (ui.width - w) / 2, y = ui.height - 78;
            ui.round(x, y, w, 46, 12, new Color(0x2A3146));
            ui.center(title, x + 12, y + 9, w - 24, 13, Ui.TEXT, true);
            ui.round(x + 16, y + 31, w - 32, 4, 2, Ui.LINE);
            double done = jobDone;
            if (done >= 0) ui.round(x + 16, y + 31, (float) ((w - 32) * Math.clamp(done, 0.02, 1)), 4, 2, Ui.MINT);
            else ui.round(x + 16 + (float) ((w - 32) * 0.7 * (0.5 + 0.5 * Math.sin(System.currentTimeMillis() / 350.0))), y + 31, (w - 32) * 0.3f, 4, 2, Ui.MINT);
            ui.wakeIn(80);
        } else if (message != null) {
            long left = messageUntil - System.currentTimeMillis();
            if (left <= 0) {
                message = null;
                ui.wakeIn(1);
            } else {
                float w = Math.min(ui.width - 40, Ui.textWidth(message, 13.5f, true) + 40), x = (ui.width - w) / 2, y = ui.height - 66;
                ui.round(x, y, w, 36, 18, new Color(0x323B54));
                ui.center(message, x + 14, y + 11, w - 28, 13.5f, Ui.TEXT, true);
                ui.wakeIn(left);
            }
        }
        if (!typing && ui.event.kind() == Ui.KEY && "ESCAPE".equals(ui.event.key())) {
            escape();
            ui.wakeIn(1);
        }
    }

    void close() {
        page.close();
        pictures.close();
        dev.laqta.edit.Player.stopSound();
    }

    static boolean exists(Path path) { return Files.exists(path); }
}
