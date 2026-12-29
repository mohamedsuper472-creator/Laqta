package dev.laqta.desktop;

import dev.laqta.capture.ScreenRecorder;
import dev.laqta.core.App;
import dev.laqta.core.FFmpeg;
import dev.laqta.core.Lang;
import dev.laqta.core.Log;
import dev.laqta.studio.Stage;
import dev.laqta.studio.Studio;

import java.awt.Canvas;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.FileDialog;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetAdapter;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** The window. The studio draws the picture; this only puts it on the screen and passes on mouse and keys. */
final class StudioWindow extends Frame implements Studio.Host {
    private static final Cursor[] CURSORS = {new Cursor(Cursor.DEFAULT_CURSOR), new Cursor(Cursor.HAND_CURSOR), new Cursor(Cursor.E_RESIZE_CURSOR), new Cursor(Cursor.MOVE_CURSOR), new Cursor(Cursor.TEXT_CURSOR)};

    private final DesktopApp app;
    private final View view = new View();
    private final AtomicBoolean waiting = new AtomicBoolean();
    private Stage stage;
    private BufferedImage picture;
    /** The action that gets the next key, and who wants to know. */
    private String wantedFor;
    private Consumer<String> answer;
    private long caughtAt;

    private final class View extends Canvas {
        @Override
        public void update(Graphics g) { paint(g); }

        @Override
        public void paint(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics;
            if (picture == null) {
                g.setColor(new Color(0x0D0F16));
                g.fillRect(0, 0, getWidth(), getHeight());
                return;
            }
            // One pixel of the picture is one pixel of the screen, whatever zoom Windows uses.
            AffineTransform zoom = g.getTransform();
            g.scale(1 / zoom.getScaleX(), 1 / zoom.getScaleY());
            g.drawImage(picture, 0, 0, null);
        }
    }

    StudioWindow(DesktopApp app) {
        super(Lang.tr("laqta.title"));
        this.app = app;
        setBackground(new Color(0x0D0F16));
        view.setBackground(getBackground());
        view.setFocusTraversalKeysEnabled(false);
        setIconImages(List.of(DesktopApp.icon(16, false), DesktopApp.icon(24, false), DesktopApp.icon(32, false), DesktopApp.icon(48, false), DesktopApp.icon(256, false)));
        add(view);
        Rectangle room = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setMinimumSize(new Dimension(Math.min(900, room.width), Math.min(560, room.height)));
        setSize(Math.min(1280, room.width), Math.min(760, room.height));
        setLocation(room.x + (room.width - getWidth()) / 2, room.y + (room.height - getHeight()) / 2);
        if (room.width <= 1400) setExtendedState(MAXIMIZED_BOTH);
        addNotify();
        if (FFmpeg.WINDOWS) Windows.darkTitle(this);
        listen();
        setVisible(true);
        stage = new Stage(this, pixels(view.getWidth()), pixels(view.getHeight()), this::onPicture);
        view.requestFocus();
        // Windows may throw away what is drawn while a window is still opening.
        for (int wait : new int[]{150, 400, 900, 2000}) {
            javax.swing.Timer again = new javax.swing.Timer(wait, event -> view.repaint());
            again.setRepeats(false);
            again.start();
        }
    }

    private double zoom() { return getGraphicsConfiguration().getDefaultTransform().getScaleX(); }
    private int pixels(int size) { return (int) Math.ceil(size * zoom()); }

    void front() {
        if ((getExtendedState() & ICONIFIED) != 0) setExtendedState(getExtendedState() & ~ICONIFIED);
        setVisible(true);
        toFront();
        view.requestFocus();
        if (FFmpeg.WINDOWS) Windows.front(this);
    }

    void drop(List<Path> files) { if (stage != null) stage.post(() -> stage.studio().drop(files)); }

    /** Looks for new files. */
    void refresh() { if (stage != null) stage.post(() -> stage.studio().refresh()); }

    void wake() { if (stage != null) stage.post(() -> { }); }

    /** From the drawing thread. */
    private void onPicture() { if (waiting.compareAndSet(false, true)) EventQueue.invokeLater(this::fetch); }

    private void fetch() {
        waiting.set(false);
        if (stage == null) return;
        stage.read((pixels, width, height, changed) -> {
            Rectangle area = changed;
            if (picture == null || picture.getWidth() != width || picture.getHeight() != height) {
                picture = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                area = new Rectangle(0, 0, width, height);
            }
            int[] to = ((DataBufferInt) picture.getRaster().getDataBuffer()).getData();
            for (int y = area.y; y < area.y + area.height; y++) System.arraycopy(pixels, y * width + area.x, to, y * width + area.x, area.width);
            double zoom = zoom();
            int x = (int) (area.x / zoom), y = (int) (area.y / zoom);
            view.repaint(x, y, (int) Math.ceil((area.x + area.width) / zoom) - x + 1, (int) Math.ceil((area.y + area.height) / zoom) - y + 1);
        });
        Cursor cursor = CURSORS[Math.clamp(stage.pointer(), 0, 4)];
        if (view.getCursor() != cursor) view.setCursor(cursor);
    }

    private void listen() {
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) { dispose(); }
            @Override
            public void windowClosed(WindowEvent event) { app.closed(); }
            @Override
            public void windowDeiconified(WindowEvent event) { refresh(); }
        });
        view.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) { if (stage != null && view.getWidth() > 0) stage.resize(pixels(view.getWidth()), pixels(view.getHeight())); }
        });
        MouseAdapter mouse = new MouseAdapter() {
            private double x(MouseEvent event) { return event.getX() * zoom(); }
            private double y(MouseEvent event) { return event.getY() * zoom(); }
            private int button(MouseEvent event) { return event.getButton() == MouseEvent.BUTTON3 ? 1 : event.getButton() == MouseEvent.BUTTON2 ? 2 : 0; }
            @Override
            public void mousePressed(MouseEvent event) {
                view.requestFocus();
                stage.mousePressed(x(event), y(event), button(event));
            }
            @Override
            public void mouseReleased(MouseEvent event) { if (stage != null) stage.mouseReleased(x(event), y(event), button(event)); }
            @Override
            public void mouseMoved(MouseEvent event) { if (stage != null) stage.mouseMoved(x(event), y(event)); }
            @Override
            public void mouseDragged(MouseEvent event) { if (stage != null) stage.mouseMoved(x(event), y(event)); }
            @Override
            public void mouseExited(MouseEvent event) { if (stage != null && event.getModifiersEx() == 0) stage.mouseMoved(-1, -1); }
            @Override
            public void mouseWheelMoved(MouseWheelEvent event) { stage.wheel(x(event), y(event), -event.getPreciseWheelRotation(), event.isControlDown(), event.isShiftDown()); }
        };
        view.addMouseListener(mouse);
        view.addMouseMotionListener(mouse);
        view.addMouseWheelListener(mouse);
        view.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent event) {
                if (caught(event)) return;
                String key = switch (event.getKeyCode()) {
                    case KeyEvent.VK_SPACE -> "SPACE";
                    case KeyEvent.VK_ENTER -> "ENTER";
                    case KeyEvent.VK_ESCAPE -> "ESCAPE";
                    case KeyEvent.VK_BACK_SPACE -> "BACK";
                    case KeyEvent.VK_DELETE -> "DELETE";
                    case KeyEvent.VK_LEFT -> "LEFT";
                    case KeyEvent.VK_RIGHT -> "RIGHT";
                    case KeyEvent.VK_UP -> "UP";
                    case KeyEvent.VK_DOWN -> "DOWN";
                    case KeyEvent.VK_HOME -> "HOME";
                    case KeyEvent.VK_END -> "END";
                    default -> letter(event);
                };
                if (key != null) stage.key(key, event.isControlDown() && !event.isAltGraphDown(), event.isShiftDown());
            }
            @Override
            public void keyReleased(KeyEvent event) {
                // Windows tells about this one only when it is let go.
                if (event.getKeyCode() == KeyEvent.VK_PRINTSCREEN) caught(event);
            }
            @Override
            public void keyTyped(KeyEvent event) {
                if (System.nanoTime() - caughtAt < 300_000_000L) return;
                char typed = event.getKeyChar();
                if (typed >= 32 && typed != 127 && typed != KeyEvent.CHAR_UNDEFINED && (!event.isControlDown() || event.isAltGraphDown())) stage.typed(String.valueOf(typed));
            }
        });
        new DropTarget(view, new DropTargetAdapter() {
            @Override
            public void drop(DropTargetDropEvent event) {
                if (!event.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                    event.rejectDrop();
                    return;
                }
                event.acceptDrop(DnDConstants.ACTION_COPY);
                try {
                    List<?> list = (List<?>) event.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    StudioWindow.this.drop(list.stream().map(file -> ((File) file).toPath()).toList());
                    event.dropComplete(true);
                } catch (UnsupportedFlavorException | IOException e) {
                    Log.warn("Could not take the dropped files", e);
                    event.dropComplete(false);
                }
            }
        });
    }

    /** Takes the key someone waits for. False when the key is meant for the studio. */
    private boolean caught(KeyEvent event) {
        String action = wantedFor;
        if (action == null || event.getKeyCode() == KeyEvent.VK_ESCAPE) return false;
        caughtAt = System.nanoTime();
        boolean none = event.getKeyCode() == KeyEvent.VK_BACK_SPACE && event.getModifiersEx() == 0;
        int code = none ? 0 : Hotkeys.code(event);
        if (code == 0 && !none) return true;
        if (!none && Hotkeys.neededForTyping(code)) {
            answer.accept(Lang.tr("laqta.settings.key.typing", Hotkeys.name(code)));
            return true;
        }
        Hotkeys.choose(app.config, action, code);
        app.config.save();
        Consumer<String> tell = answer;
        wantedFor = null;
        app.follow();
        app.holdKeys(true);
        tell.accept(null);
        return true;
    }

    /** Shortcuts go by the place of the key, so they also work while an Arabic keyboard is chosen. */
    private static String letter(KeyEvent event) {
        int code = event.getKeyCode();
        if (code >= KeyEvent.VK_A && code <= KeyEvent.VK_Z || code >= KeyEvent.VK_0 && code <= KeyEvent.VK_9) return String.valueOf((char) code);
        if (!FFmpeg.WINDOWS) return null;
        int scan = Windows.scanCode(event);
        String keys = "\0\0001234567890\0\0\0\0QWERTYUIOP\0\0\0\0ASDFGHJKL\0\0\0\0\0ZXCVBNM";
        return scan > 0 && scan < keys.length() && keys.charAt(scan) != 0 ? String.valueOf(keys.charAt(scan)) : null;
    }

    @Override
    public void dispose() {
        if (wantedFor != null) app.holdKeys(true);
        wantedFor = null;
        if (stage != null) stage.close();
        stage = null;
        picture = null;
        super.dispose();
    }

    // ---- what the studio asks for ----

    @Override
    public String clipboard() {
        try {
            return (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
        } catch (UnsupportedFlavorException | IOException | IllegalStateException e) {
            return "";
        }
    }

    @Override
    public void chooseFiles(String kind, Consumer<List<Path>> then) {
        EventQueue.invokeLater(() -> {
            FileDialog dialog = new FileDialog(this, Lang.tr("laqta.home.import"), FileDialog.LOAD);
            dialog.setMultipleMode(true);
            if (FFmpeg.WINDOWS) dialog.setFile(switch (kind) {
                case "sound" -> "*.mp3;*.wav;*.ogg;*.m4a;*.flac;*.aac;*.opus;*.wma";
                case "captions" -> "*.srt";
                default -> "*.mp4;*.mov;*.mkv;*.webm;*.avi;*.m4v;*.wmv;*.png;*.jpg;*.jpeg;*.webp;*.bmp;*.gif;*.mp3;*.wav;*.ogg;*.m4a";
            });
            dialog.setVisible(true);
            List<Path> files = Arrays.stream(dialog.getFiles()).map(File::toPath).filter(Files::isRegularFile).toList();
            dialog.dispose();
            if (!files.isEmpty()) then.accept(files);
        });
    }

    @Override
    public void chooseFolder(Path now, Consumer<Path> then) {
        EventQueue.invokeLater(() -> {
            if (FFmpeg.WINDOWS) {
                var owner = Windows.owner(this);
                new Thread(() -> {
                    Path chosen = Windows.chooseFolder(owner, Lang.tr("laqta.settings.save_folder"));
                    if (chosen != null) then.accept(chosen);
                }, "laqta-folder").start();
                return;
            }
            javax.swing.JFileChooser dialog = new javax.swing.JFileChooser(now.toFile());
            dialog.setFileSelectionMode(javax.swing.JFileChooser.DIRECTORIES_ONLY);
            if (dialog.showOpenDialog(this) == javax.swing.JFileChooser.APPROVE_OPTION) then.accept(dialog.getSelectedFile().toPath());
        });
    }

    @Override
    public void close() { EventQueue.invokeLater(() -> dispatchEvent(new WindowEvent(this, WindowEvent.WINDOW_CLOSING))); }

    @Override
    public void screenshot(boolean part) { EventQueue.invokeLater(() -> Screenshot.fromWindow(app, this, part)); }

    @Override
    public List<String> screens() {
        List<String> names = new ArrayList<>();
        GraphicsDevice[] all = GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices();
        for (int i = 0; i < all.length; i++) {
            Rectangle size = ScreenRecorder.pixels(all[i]);
            names.add(i + 1 + " (" + size.width + "×" + size.height + ")");
        }
        return names;
    }

    @Override
    public int screenHeight() { return ScreenRecorder.pixels(ScreenRecorder.screen(app.config)).height; }

    @Override
    public void chooseKey(String action, Consumer<String> then) {
        EventQueue.invokeLater(() -> {
            answer = then;
            wantedFor = action;
            app.holdKeys(false);
            view.requestFocus();
        });
    }

    @Override
    public void leaveKey() {
        EventQueue.invokeLater(() -> {
            if (wantedFor == null) return;
            wantedFor = null;
            app.holdKeys(true);
        });
    }

    @Override
    public dev.laqta.core.Updates updates() { return app.updates(); }

    @Override
    public boolean light() { return app.light(); }

    @Override
    public boolean report() {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(app.report()), null);
            return true;
        } catch (IllegalStateException e) {
            return false; // another program holds the clipboard
        }
    }

    @Override
    public void update() {
        app.update();
        wake();
    }

    @Override
    public void settingsChanged() {
        EventQueue.invokeLater(() -> {
            app.follow();
            setTitle(Lang.tr("laqta.title"));
        });
    }
}
