package dev.laqta.edit;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;

/** Draws a caption the same way for the preview and the export. Java's text engine joins Arabic letters correctly. */
public final class TextImage {
    /** What a typed text looks like from {@code time} on. All steps of one text have the same size. */
    public record Step(double time, BufferedImage image) {}

    private TextImage() {}

    /** Number of steps for the way the letters arrive. */
    private static List<Integer> cuts(Project.Text text) {
        List<Integer> cuts = new ArrayList<>();
        String value = text.value;
        BreakIterator parts = text.letters == Project.Text.Letters.TYPED ? BreakIterator.getCharacterInstance() : BreakIterator.getWordInstance();
        parts.setText(value);
        parts.first();
        for (int end; (end = parts.next()) != BreakIterator.DONE; ) if (end > 0 && !Character.isWhitespace(value.charAt(end - 1))) cuts.add(end);
        // Very long texts arrive in bigger bites.
        while (cuts.size() > 60) for (int i = cuts.size() - 2; i >= 0; i -= 2) cuts.remove(i);
        return cuts;
    }

    private static double pace(Project.Text text, int count) {
        double all = text.length() * (text.letters == Project.Text.Letters.KARAOKE ? 0.95 : 0.6);
        return Math.min(all / Math.max(1, count), text.letters == Project.Text.Letters.TYPED ? 0.07 : text.letters == Project.Text.Letters.WORDS ? 0.25 : 10);
    }

    /** Which step shows {@code time} seconds after the text appeared. */
    public static int stepAt(Project.Text text, double time) {
        if (text.letters == Project.Text.Letters.ALL) return 0;
        int count = cuts(text).size();
        return Math.clamp((int) ((time + text.skipped) / pace(text, count)), 0, Math.max(0, count - 1));
    }

    static List<Step> steps(Project.Text text, int width, int height, double size) {
        List<Step> steps = new ArrayList<>();
        if (text.value.isBlank()) return steps;
        int count = text.letters == Project.Text.Letters.ALL ? 1 : cuts(text).size();
        double pace = pace(text, count);
        for (int i = 0; i < Math.max(1, count); i++) {
            if ((i + 1) * pace <= text.skipped && i + 1 < count) continue;
            steps.add(new Step(steps.isEmpty() ? 0 : i * pace - text.skipped, render(text, width, height, size, i)));
        }
        return steps;
    }

    /** Returns null for empty text. {@code size} is the letter height as a fraction of the shorter side. */
    public static BufferedImage render(Project.Text text, int pictureWidth, int pictureHeight, double size, int step) {
        if (text.value.isBlank()) return null;
        float letters = (float) Math.max(4, size * Math.min(pictureWidth, pictureHeight));
        String[] lines = text.value.strip().split("\\R");
        Font font = Fonts.get(text.font, text.value).deriveFont(letters);
        // Long text shrinks to stay inside the picture.
        double widest = 0;
        for (String line : lines) if (!line.isBlank()) widest = Math.max(widest, layout(line, font).getBounds().getWidth());
        double tooWide = (widest + letters * 0.7) / (pictureWidth * 0.94);
        if (tooWide > 1 && text.largest() <= size * 1.001) {
            letters = (float) Math.max(4, letters / tooWide);
            font = font.deriveFont(letters);
        }
        int[] range = new int[]{0, text.value.length()};
        List<Integer> cuts = text.letters == Project.Text.Letters.ALL ? List.of() : cuts(text);
        if (!cuts.isEmpty()) {
            range[1] = cuts.get(Math.min(step, cuts.size() - 1));
            if (text.letters == Project.Text.Letters.KARAOKE) {
                int before = Math.min(step, cuts.size() - 1) - 1;
                range[0] = before < 0 ? 0 : cuts.get(before);
            }
        }
        Area all = new Area(), shown = new Area();
        float lineHeight = letters * 1.25f;
        int offset = text.value.indexOf(lines[0]);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (i > 0) offset = text.value.indexOf(line, offset);
            if (!line.isBlank()) {
                TextLayout layout = layout(line, font);
                Rectangle2D bounds = layout.getBounds();
                AffineTransform move = AffineTransform.getTranslateInstance(-bounds.getCenterX(), i * lineHeight);
                Area whole = new Area(layout.getOutline(move));
                all.add(whole);
                int from = Math.clamp(range[0] - offset, 0, line.length()), to = Math.clamp(range[1] - offset, 0, line.length());
                if (from == 0 && to == line.length()) shown.add(whole);
                else if (to > from) {
                    // Cutting the finished line keeps Arabic letters joined.
                    Area part = new Area(move.createTransformedShape(layout.getLogicalHighlightShape(from, to, new Rectangle2D.Double(bounds.getX() - letters, -letters * 2, bounds.getWidth() + letters * 2, letters * 4))));
                    part.intersect(whole);
                    shown.add(part);
                }
            }
            offset += line.length();
        }
        Rectangle2D bounds = all.getBounds2D();
        float outline = text.outlineWidth * letters;
        boolean boxed = text.box >= 0;
        double padding = Math.ceil(Math.max(outline + 2, Math.max(boxed ? letters * 0.38 : 0, text.glow >= 0 ? letters * 0.55 : text.shadow ? letters * 0.2 : 0)));
        int width = even(bounds.getWidth() + padding * 2), height = even(bounds.getHeight() + padding * 2);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        AffineTransform place = AffineTransform.getTranslateInstance(width / 2.0 - bounds.getCenterX(), height / 2.0 - bounds.getCenterY());
        boolean karaoke = text.letters == Project.Text.Letters.KARAOKE;
        Shape shape = place.createTransformedShape(karaoke ? all : shown);
        if (boxed && !(shown.isEmpty() && !karaoke)) {
            g.setColor(new Color(text.box >> 16 & 255, text.box >> 8 & 255, text.box & 255, 225));
            int round = Math.round(letters * 0.35f);
            g.fillRoundRect(0, 0, width, height, round, round);
        }
        if (text.glow >= 0) {
            for (int i = 9; i > 0; i--) {
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.09f));
                g.setColor(new Color(text.glow));
                g.setStroke(new BasicStroke(letters * 0.11f * i, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(shape);
            }
            g.setComposite(AlphaComposite.SrcOver);
        }
        if (text.shadow) {
            g.translate(letters * 0.07, letters * 0.09);
            g.setColor(new Color(0, 0, 0, 150));
            g.fill(shape);
            if (outline > 0.3) {
                g.setStroke(new BasicStroke(outline * 2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(shape);
            }
            g.translate(-letters * 0.07, -letters * 0.09);
        }
        if (outline > 0.3 && !boxed) {
            g.setColor(new Color(text.outline));
            g.setStroke(new BasicStroke(outline * 2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(shape);
        }
        Rectangle2D area = place.createTransformedShape(bounds).getBounds2D();
        g.setPaint(text.color2 < 0 || karaoke ? new Color(text.color) : new GradientPaint(0, (float) area.getY(), new Color(text.color), 0, (float) area.getMaxY(), new Color(text.color2)));
        g.fill(shape);
        if (karaoke) {
            // The word being said lights up in the second color.
            g.setColor(new Color(text.color2 < 0 ? 0xFFD94A : text.color2));
            g.fill(place.createTransformedShape(shown));
        }
        g.dispose();
        return image;
    }

    private static int even(double value) { return Math.max(4, (int) Math.ceil(value / 2) * 2); }

    private static TextLayout layout(String value, Font font) { return new TextLayout(value, font, new FontRenderContext(null, true, true)); }
}
