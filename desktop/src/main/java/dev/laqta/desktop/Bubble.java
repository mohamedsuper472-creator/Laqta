package dev.laqta.desktop;

import dev.laqta.core.FFmpeg;
import dev.laqta.core.Lang;
import dev.laqta.edit.Fonts;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.font.TextAttribute;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.text.AttributedString;

/** A short message in the corner of the screen. It never takes the keyboard away from a game. */
final class Bubble extends Window {
    private static Bubble current;

    private final String title, detail;
    private final BufferedImage icon = DesktopApp.icon(64, false);

    static void show(String title, String detail) {
        if (current != null) current.dispose();
        current = new Bubble(title, detail);
    }

    private Bubble(String title, String detail) {
        super(null);
        this.title = title;
        this.detail = detail == null ? "" : detail;
        Rectangle room = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        int text = Math.max(getFontMetrics(bold()).stringWidth(title), getFontMetrics(plain()).stringWidth(this.detail));
        setSize(Math.clamp(text + 82, 200, 380), 60);
        setLocation(room.x + room.width - getWidth() - 16, room.y + room.height - getHeight() - 16);
        setBackground(new Color(0x1A1E2B));
        setFocusableWindowState(false);
        setAlwaysOnTop(true);
        setShape(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 20, 20));
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) { dispose(); }
        });
        addNotify();
        if (FFmpeg.WINDOWS) Windows.hideFromRecordings(this);
        setVisible(true);
        javax.swing.Timer timer = new javax.swing.Timer(3600, event -> dispose());
        timer.setRepeats(false);
        timer.start();
    }

    private static Font bold() { return Fonts.file("Tajawal-Bold").deriveFont(15f); }
    private static Font plain() { return Fonts.file("Tajawal-Medium").deriveFont(12.5f); }

    @Override
    public void paint(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setColor(getBackground());
        g.fillRect(0, 0, getWidth(), getHeight());
        boolean arabic = Lang.arabic();
        g.drawImage(icon, arabic ? getWidth() - 48 : 14, 13, 34, 34, null);
        line(g, title, bold(), Color.WHITE, detail.isEmpty() ? 36 : 27, arabic);
        line(g, detail, plain(), new Color(0xA3ACC4), 45, arabic);
    }

    private void line(Graphics2D g, String text, Font font, Color color, int y, boolean arabic) {
        if (text.isEmpty()) return;
        String shown = text;
        while (shown.length() > 4 && g.getFontMetrics(font).stringWidth(shown) > getWidth() - 74) shown = shown.substring(0, shown.length() - 2) + "…";
        if (font.canDisplayUpTo(shown) >= 0) font = new Font(Font.SANS_SERIF, font.getStyle(), 1).deriveFont(font.getSize2D());
        AttributedString words = new AttributedString(shown);
        words.addAttribute(TextAttribute.FONT, font);
        words.addAttribute(TextAttribute.RUN_DIRECTION, arabic ? TextAttribute.RUN_DIRECTION_RTL : TextAttribute.RUN_DIRECTION_LTR);
        g.setColor(color);
        g.drawString(words.getIterator(), arabic ? getWidth() - 60 - g.getFontMetrics(font).stringWidth(shown) : 60, y);
    }
}
