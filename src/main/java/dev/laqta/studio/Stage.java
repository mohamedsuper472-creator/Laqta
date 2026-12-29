package dev.laqta.studio;

import dev.laqta.core.Log;

import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;

/**
 * Draws the studio on its own thread. The game or the window only picks up finished pictures, so
 * slow drawing never holds the game back, and nothing is drawn while nothing changes.
 */
public final class Stage implements AutoCloseable {
    /** Receives the part of the picture that changed. {@code pixels} are rows of {@code stride} RGB values. */
    public interface Reader { void read(int[] pixels, int stride, int height, Rectangle changed); }

    private record Resize(int width, int height) {}

    private final LinkedBlockingDeque<Object> queue = new LinkedBlockingDeque<>();
    private final Ui ui = new Ui();
    private final Studio studio;
    private final Runnable onPicture;
    private BufferedImage back;
    private int[] front;
    private int width, height;
    private float scale = 1;
    private Rectangle dirty;
    private volatile boolean closed;
    private volatile int pointer;
    private final Object lock = new Object();

    /** {@code onPicture} is called from the drawing thread when there is something new to pick up. */
    public Stage(Studio.Host host, int width, int height, Runnable onPicture) {
        this.onPicture = onPicture;
        resize(width, height);
        ui.clipboard = host::clipboard;
        studio = new Studio(host, this);
        Thread thread = new Thread(this::run, "laqta-studio");
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        thread.start();
    }

    /** Lets go of what is kept for the next picture, once no studio is open. */
    public static void forget() {
        Ui.forget();
        dev.laqta.edit.Fonts.forget();
    }

    public Studio studio() { return studio; }
    public int pointer() { return pointer; }

    /** Runs a task between two pictures and draws again. */
    public void post(Runnable task) { if (!closed) queue.add(task); }

    public void resize(int width, int height) { queue.add(new Resize(Math.max(64, width), Math.max(64, height))); }

    private void event(int kind, double x, double y, int button, double amount, String key, boolean ctrl, boolean shift) {
        queue.add(new Ui.Event(kind, (float) x, (float) y, button, amount, key, ctrl, shift));
    }

    /** Places are in real pixels of the picture. */
    public void mouseMoved(double x, double y) { event(Ui.MOVE, x, y, 0, 0, null, false, false); }
    public void mousePressed(double x, double y, int button) { event(Ui.DOWN, x, y, button, 0, null, false, false); }
    public void mouseReleased(double x, double y, int button) { event(Ui.UP, x, y, button, 0, null, false, false); }
    /** Positive turns away from the user. */
    public void wheel(double x, double y, double amount, boolean ctrl, boolean shift) { event(Ui.WHEEL, x, y, 0, amount, null, ctrl, shift); }
    /** {@code key}: a capital letter, a digit, or SPACE, ENTER, ESCAPE, BACK, DELETE, LEFT, RIGHT, UP, DOWN, HOME, END. */
    public void key(String key, boolean ctrl, boolean shift) { event(Ui.KEY, 0, 0, 0, 0, key, ctrl, shift); }
    public void typed(String text) { event(Ui.TYPE, 0, 0, 0, 0, text, false, false); }

    /** Hands over what changed since the last call. Returns false when nothing did. */
    public boolean read(Reader reader) {
        synchronized (lock) {
            if (dirty == null || front == null) return false;
            reader.read(front, width, height, dirty);
            dirty = null;
            return true;
        }
    }

    /** Real pixels for one unit of the layout. */
    float scale() { return scale; }

    private void run() {
        long wake = 0;
        while (!closed) {
            try {
                Object next = wake > 0 ? queue.poll(wake, TimeUnit.MILLISECONDS) : queue.take();
                if (closed) break;
                Ui.Event event = Ui.Event.NOTHING;
                boolean onlyTick = next == null;
                if (next instanceof Resize size) {
                    while (queue.peek() instanceof Resize newer) {
                        size = newer;
                        queue.poll();
                    }
                    start(size);
                } else if (next instanceof Runnable task) {
                    task.run();
                    while (queue.peek() instanceof Runnable more) {
                        queue.poll();
                        more.run();
                    }
                } else if (next instanceof Ui.Event given) {
                    // Only the newest place of the mouse matters.
                    while (given.kind() == Ui.MOVE && queue.peek() instanceof Ui.Event newer && newer.kind() == Ui.MOVE) {
                        given = newer;
                        queue.poll();
                    }
                    event = new Ui.Event(given.kind(), given.x() / scale, given.y() / scale, given.button(), given.amount(), given.key(), given.ctrl(), given.shift());
                }
                if (back == null) continue;
                wake = paint(event, onlyTick);
            } catch (InterruptedException e) {
                break;
            } catch (Throwable e) {
                Log.warn("The studio had a problem", e);
                wake = 500;
            }
        }
        studio.close();
    }

    private void start(Resize size) {
        if (back != null && size.width == back.getWidth() && size.height == back.getHeight()) return;
        back = new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_RGB);
        scale = Math.clamp(Math.min(size.width / 1180f, size.height / 660f), 0.5f, 4);
        synchronized (lock) {
            width = size.width;
            height = size.height;
            front = new int[width * height];
            dirty = null;
        }
    }

    private long paint(Ui.Event event, boolean onlyTick) {
        float w = back.getWidth() / scale, h = back.getHeight() / scale;
        Graphics2D g = back.createGraphics();
        g.scale(scale, scale);
        // While a video plays only its own area and the timeline need new pictures.
        Rectangle area = onlyTick ? studio.moving() : null;
        ui.begin(g, w, h, event);
        if (area != null) studio.tick(ui); else studio.frame(ui);
        ui.end();
        g.dispose();
        pointer = ui.pointer;
        Rectangle changed = new Rectangle(0, 0, back.getWidth(), back.getHeight());
        if (area != null) {
            changed = changed.intersection(new Rectangle((int) (area.x * scale) - 1, (int) (area.y * scale) - 1, (int) Math.ceil(area.width * scale) + 3, (int) Math.ceil(area.height * scale) + 3));
        }
        int[] pixels = ((DataBufferInt) back.getRaster().getDataBuffer()).getData();
        synchronized (lock) {
            for (int y = changed.y; y < changed.y + changed.height; y++) System.arraycopy(pixels, y * width + changed.x, front, y * width + changed.x, changed.width);
            dirty = dirty == null ? changed : dirty.union(changed);
        }
        onPicture.run();
        // Something set during this picture, such as a pressed button, may need one more to show.
        return event.kind() == Ui.DOWN || event.kind() == Ui.UP || event.kind() == Ui.KEY || event.kind() == Ui.TYPE ? 1 : ui.wake;
    }

    @Override
    public void close() {
        closed = true;
        queue.add(Ui.Event.NOTHING);
    }
}
