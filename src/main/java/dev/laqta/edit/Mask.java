package dev.laqta.edit;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.ConvolveOp;
import java.awt.image.Kernel;

/** Shapes a video can be cut into. */
public enum Mask {
    NONE, CIRCLE, ROUNDED, HEART, STAR, DIAMOND, HEXAGON, STRIPE, HALF;

    public Shape shape(double w, double h) {
        double r = Math.min(w, h) / 2, cx = w / 2, cy = h / 2;
        return switch (this) {
            case CIRCLE -> new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2);
            case ROUNDED -> new RoundRectangle2D.Double(0, 0, w, h, r * 0.45, r * 0.45);
            case STRIPE -> new Rectangle2D.Double(0, h * 0.25, w, h * 0.5);
            case HALF -> new Rectangle2D.Double(0, 0, w / 2, h);
            case STAR -> star(cx, cy, r, 5, 0.45);
            case DIAMOND -> star(cx, cy, r, 2, 1 / Math.sqrt(2) * 0.999);
            case HEXAGON -> star(cx, cy, r, 3, 1);
            case HEART -> {
                Path2D p = new Path2D.Double();
                p.moveTo(0, 0.95);
                p.curveTo(-1.5, -0.05, -0.95, -1.05, -0.45, -0.95);
                p.curveTo(-0.2, -0.9, -0.05, -0.7, 0, -0.5);
                p.curveTo(0.05, -0.7, 0.2, -0.9, 0.45, -0.95);
                p.curveTo(0.95, -1.05, 1.5, -0.05, 0, 0.95);
                AffineTransform t = AffineTransform.getTranslateInstance(cx, cy);
                t.scale(r, r);
                yield p.createTransformedShape(t);
            }
            default -> new Rectangle2D.Double(0, 0, w, h);
        };
    }

    private static Path2D star(double cx, double cy, double r, int points, double inner) {
        Path2D p = new Path2D.Double();
        for (int i = 0; i < points * 2; i++) {
            double a = Math.PI * i / points - Math.PI / 2, d = i % 2 == 0 ? r : r * inner;
            if (i == 0) p.moveTo(cx + Math.cos(a) * d, cy + Math.sin(a) * d); else p.lineTo(cx + Math.cos(a) * d, cy + Math.sin(a) * d);
        }
        p.closePath();
        return p;
    }

    /** White where the video stays. */
    BufferedImage image(int w, int h, float soft) {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fill(shape(w, h));
        g.dispose();
        int radius = Math.round(soft * Math.min(w, h) / 6);
        if (radius < 1) return image;
        // Two box blurs of a small copy look like one smooth big blur.
        float[] line = new float[radius * 2 + 1];
        java.util.Arrays.fill(line, 1f / line.length);
        for (int i = 0; i < 2; i++) {
            for (Kernel kernel : new Kernel[]{new Kernel(line.length, 1, line), new Kernel(1, line.length, line)}) {
                BufferedImage padded = new BufferedImage(w + radius * 2, h + radius * 2, BufferedImage.TYPE_BYTE_GRAY);
                padded.getRaster().setRect(radius, radius, image.getRaster());
                image = new ConvolveOp(kernel).filter(padded, null).getSubimage(radius, radius, w, h);
            }
        }
        return image;
    }
}
