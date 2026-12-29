package dev.laqta.desktop;

import dev.laqta.core.FFmpeg;
import dev.laqta.edit.Fonts;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;

/** The small clock with a stop button while the screen is recorded. The video does not show it. */
final class RecordBar {
    private static final int WIDTH = 124, HEIGHT = 36;

    private final DesktopApp app;
    private Point place;
    private Window window;
    private int shown = -1;
    /** This Windows cannot keep it out of the video. */
    private boolean impossible;

    RecordBar(DesktopApp app) { this.app = app; }

    void show(boolean on) {
        if (on == (window != null) || on && impossible) return;
        if (!on) {
            window.dispose();
            window = null;
            return;
        }
        Window next = new Window(null) {
            @Override
            public void update(Graphics g) { paint(g); }
            @Override
            public void paint(Graphics graphics) { draw((Graphics2D) graphics); }
        };
        Rectangle room = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        next.setBounds(place != null ? place.x : room.x + (room.width - WIDTH) / 2, place != null ? place.y : room.y + 10, WIDTH, HEIGHT);
        next.setBackground(new Color(0x1A1E2B));
        next.setFocusableWindowState(false);
        next.setAlwaysOnTop(true);
        next.setShape(new RoundRectangle2D.Float(0, 0, WIDTH, HEIGHT, 18, 18));
        MouseAdapter mouse = new MouseAdapter() {
            private Point from;
            @Override
            public void mousePressed(MouseEvent event) {
                from = event.getPoint();
                if (event.getX() > WIDTH - 38) app.recorder().toggleRecording();
            }
            @Override
            public void mouseDragged(MouseEvent event) {
                place = new Point(event.getXOnScreen() - from.x, event.getYOnScreen() - from.y);
                next.setLocation(place);
            }
        };
        next.addMouseListener(mouse);
        next.addMouseMotionListener(mouse);
        next.setCursor(new Cursor(Cursor.HAND_CURSOR));
        next.addNotify();
        // Better no clock than a clock in the video.
        if (!(FFmpeg.WINDOWS ? Windows.hideFromRecordings(next) : Boolean.getBoolean("laqta.bar"))) {
            next.dispose();
            impossible = true;
            return;
        }
        window = next;
        shown = -1;
        next.setVisible(true);
    }

    void tick() {
        int half = (int) (app.recorder().recordingSeconds() * 2);
        if (window == null || half == shown) return;
        shown = half;
        window.repaint();
    }

    private void draw(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(0x1A1E2B));
        g.fillRect(0, 0, WIDTH, HEIGHT);
        g.setColor(shown % 2 == 0 ? new Color(0xFF3B5C) : new Color(0x6A2A3C));
        g.fillOval(14, 13, 10, 10);
        int seconds = (int) app.recorder().recordingSeconds();
        g.setColor(Color.WHITE);
        g.setFont(Fonts.file("Tajawal-Bold").deriveFont(16f));
        g.drawString(seconds >= 3600 ? "%d:%02d:%02d".formatted(seconds / 3600, seconds / 60 % 60, seconds % 60) : "%d:%02d".formatted(seconds / 60, seconds % 60), 32, 23);
        g.setColor(new Color(0xFF3B5C));
        g.fillRoundRect(WIDTH - 33, 6, 24, 24, 9, 9);
        g.setColor(Color.WHITE);
        g.fillRoundRect(WIDTH - 25, 14, 8, 8, 3, 3);
    }
}
