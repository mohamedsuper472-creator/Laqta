package dev.laqta.desktop;

import dev.laqta.capture.Recorder;
import dev.laqta.capture.ScreenRecorder;
import dev.laqta.core.App;
import dev.laqta.core.Config;
import dev.laqta.core.FFmpeg;
import dev.laqta.core.Lang;
import dev.laqta.core.Log;

import javax.imageio.ImageIO;
import java.awt.AWTException;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.EventQueue;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.MultiResolutionImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Pictures of the screen: saved as PNG and copied, ready to paste. */
final class Screenshot {
    private Screenshot() {}

    /** The screen the mouse is on, as it is right now. */
    static void whole(DesktopApp app) {
        GraphicsDevice screen = here();
        app.onWindowThread(() -> {
            BufferedImage image = take(app, screen);
            if (image != null) keep(app, image);
        });
    }

    /** Asked for with a button: the window steps aside first. */
    static void fromWindow(DesktopApp app, StudioWindow window, boolean part) {
        GraphicsDevice screen = window.getGraphicsConfiguration().getDevice();
        window.setVisible(false);
        javax.swing.Timer timer = new javax.swing.Timer(260, event -> {
            BufferedImage image = take(app, screen);
            if (image == null) window.front();
            else if (part) new Picker(app, window, screen, image);
            else {
                keep(app, image);
                window.front();
            }
        });
        timer.setRepeats(false);
        timer.start();
    }

    private static GraphicsDevice here() {
        var mouse = MouseInfo.getPointerInfo();
        return mouse == null ? GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice() : mouse.getDevice();
    }

    private static BufferedImage take(DesktopApp app, GraphicsDevice screen) {
        try {
            GraphicsConfiguration place = screen.getDefaultConfiguration();
            MultiResolutionImage versions = new Robot(screen).createMultiResolutionScreenCapture(place.getBounds());
            // The largest version has the screen's real pixels.
            BufferedImage taken = plain(versions.getResolutionVariants().getLast());
            if (!black(taken) || !FFmpeg.WINDOWS) return taken;
            BufferedImage other = throughCard(app, screen);
            return other == null ? taken : other;
        } catch (AWTException | SecurityException e) {
            Log.warn("No screenshot", e);
            app.toast(Lang.tr("laqta.toast.error"), e.getMessage());
            return null;
        }
    }

    private static BufferedImage plain(Image image) {
        BufferedImage plain = new BufferedImage(image.getWidth(null), image.getHeight(null), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = plain.createGraphics();
        g.drawImage(image, 0, 0, null);
        g.dispose();
        return plain;
    }

    /** Some games that own the whole screen only show Windows a black picture. */
    private static boolean black(BufferedImage image) {
        for (int y = 5; y < image.getHeight(); y += 37) for (int x = 5; x < image.getWidth(); x += 41) if ((image.getRGB(x, y) & 0xF8F8F8) != 0) return false;
        return true;
    }

    /** Reads the picture from the graphics card, the way videos are recorded. */
    private static BufferedImage throughCard(DesktopApp app, GraphicsDevice screen) {
        GraphicsDevice[] all = GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices();
        Path file = app.dataDir.resolve("cache").resolve("shot.png");
        try {
            Files.createDirectories(file.getParent());
            FFmpeg.run(List.of("-nostdin", "-loglevel", "error", "-y", "-filter_complex", "ddagrab=output_idx=" + List.of(all).indexOf(screen) + ":framerate=30,hwdownload,format=bgra,format=rgb24", "-frames:v", "1", file.toString()), 6);
            return ImageIO.read(file.toFile());
        } catch (IOException e) {
            Log.warn("No picture from the graphics card either", e);
            return null;
        }
    }

    private static void keep(DesktopApp app, BufferedImage image) {
        copy(image);
        new Thread(() -> {
            try {
                Path folder = Files.createDirectories(Config.pictureFolder());
                Path file = Recorder.unique(folder, "Screenshot_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")), ".png");
                ImageIO.write(image, "png", file.toFile());
                App.notify("laqta.toast.screenshot", file.getFileName().toString());
                EventQueue.invokeLater(() -> {
                    if (app.studioWindow() != null) app.studioWindow().refresh();
                });
            } catch (IOException e) {
                Log.warn("Could not save the screenshot", e);
                App.notify("laqta.toast.error", e.getMessage());
            }
        }, "laqta-screenshot").start();
    }

    private static void copy(BufferedImage image) {
        Transferable data = new Transferable() {
            public DataFlavor[] getTransferDataFlavors() { return new DataFlavor[]{DataFlavor.imageFlavor}; }
            public boolean isDataFlavorSupported(DataFlavor flavor) { return flavor.equals(DataFlavor.imageFlavor); }
            public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
                if (!isDataFlavorSupported(flavor)) throw new UnsupportedFlavorException(flavor);
                return image;
            }
        };
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(data, null);
        } catch (IllegalStateException e) {
            Log.warn("The clipboard is busy", e);
        }
    }

    /** The frozen screen, on which the wanted part is drawn with the mouse. */
    private static final class Picker extends Window {
        private final BufferedImage image;
        private Point from, to;

        Picker(DesktopApp app, StudioWindow window, GraphicsDevice screen, BufferedImage image) {
            super(new Frame(screen.getDefaultConfiguration()), screen.getDefaultConfiguration());
            this.image = image;
            setBounds(screen.getDefaultConfiguration().getBounds());
            setAlwaysOnTop(true);
            setCursor(new Cursor(Cursor.CROSSHAIR_CURSOR));
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent event) {
                    if (event.getButton() != MouseEvent.BUTTON1) {
                        finish(app, window, null);
                        return;
                    }
                    from = to = event.getPoint();
                }
                @Override
                public void mouseDragged(MouseEvent event) {
                    if (from == null) return;
                    to = event.getPoint();
                    repaint();
                }
                @Override
                public void mouseReleased(MouseEvent event) {
                    if (from == null) return;
                    to = event.getPoint();
                    Rectangle area = area();
                    if (area.width < 6 || area.height < 6) {
                        from = null;
                        repaint();
                    } else finish(app, window, area);
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
            KeyAdapter keys = new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent event) { if (event.getKeyCode() == KeyEvent.VK_ESCAPE) finish(app, window, null); }
            };
            addKeyListener(keys);
            getOwner().addKeyListener(keys);
            ((Frame) getOwner()).setUndecorated(true);
            getOwner().setBounds(getX(), getY(), 1, 1);
            getOwner().setVisible(true);
            setVisible(true);
            requestFocus();
        }

        /** In the pixels of the picture. */
        private Rectangle area() {
            double sx = (double) image.getWidth() / getWidth(), sy = (double) image.getHeight() / getHeight();
            int x = (int) Math.round(Math.min(from.x, to.x) * sx), y = (int) Math.round(Math.min(from.y, to.y) * sy);
            return new Rectangle(x, y, (int) Math.round(Math.abs(from.x - to.x) * sx), (int) Math.round(Math.abs(from.y - to.y) * sy)).intersection(new Rectangle(image.getWidth(), image.getHeight()));
        }

        private void finish(DesktopApp app, StudioWindow window, Rectangle area) {
            dispose();
            getOwner().dispose();
            if (area != null) keep(app, plain(image.getSubimage(area.x, area.y, area.width, area.height)));
            window.front();
        }

        @Override
        public void update(Graphics g) { paint(g); }

        @Override
        public void paint(Graphics graphics) {
            BufferedImage back = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = back.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.drawImage(image, 0, 0, null);
            g.setColor(new Color(6, 8, 16, 130));
            g.fillRect(0, 0, back.getWidth(), back.getHeight());
            if (from != null) {
                Rectangle area = area();
                if (!area.isEmpty()) g.drawImage(image.getSubimage(area.x, area.y, area.width, area.height), area.x, area.y, null);
                g.setColor(new Color(0x35F0C5));
                g.setStroke(new BasicStroke(2));
                g.drawRect(area.x - 1, area.y - 1, area.width + 1, area.height + 1);
                label(g, area.width + " × " + area.height, area.x + area.width / 2, area.y > 40 ? area.y - 22 : area.y + area.height + 24);
            } else label(g, Lang.tr("laqta.desktop.pick"), back.getWidth() / 2, back.getHeight() / 2);
            g.dispose();
            Graphics2D screen = (Graphics2D) graphics;
            AffineTransform zoom = screen.getTransform();
            screen.scale(1 / zoom.getScaleX(), 1 / zoom.getScaleY());
            screen.drawImage(back, 0, 0, null);
        }

        private static void label(Graphics2D g, String text, int x, int y) {
            g.setFont(dev.laqta.edit.Fonts.file("Tajawal-Bold").deriveFont(18f));
            int width = g.getFontMetrics().stringWidth(text);
            g.setColor(new Color(20, 24, 36, 235));
            g.fillRoundRect(x - width / 2 - 14, y - 17, width + 28, 34, 17, 17);
            g.setColor(Color.WHITE);
            g.drawString(text, x - width / 2, y + 6);
        }
    }
}
