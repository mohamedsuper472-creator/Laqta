package dev.laqta.studio;

import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Line icons (Lucide, ISC licence) kept as plain lines, so they are sharp at every size. */
final class Icons {
    private static final Map<String, Path2D> PATHS = new HashMap<>();
    private static final BasicStroke PEN = new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

    static {
        try (InputStream in = Icons.class.getResourceAsStream("/laqta-ui/icons.txt")) {
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).strip().split("\n")) {
                int bar = line.indexOf('|');
                Path2D path = new Path2D.Float();
                for (String part : line.substring(bar + 1).split(";")) {
                    boolean first = true;
                    for (String point : part.split(" ")) {
                        int comma = point.indexOf(',');
                        float x = Float.parseFloat(point.substring(0, comma)), y = Float.parseFloat(point.substring(comma + 1));
                        if (first) path.moveTo(x, y); else path.lineTo(x, y);
                        first = false;
                    }
                }
                PATHS.put(line.substring(0, bar), path);
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private Icons() {}

    static void draw(Graphics2D g, String name, double x, double y, double size, boolean solid) {
        Path2D path = PATHS.get(name);
        if (path == null) return;
        AffineTransform before = g.getTransform();
        g.translate(x, y);
        g.scale(size / 24, size / 24);
        g.setStroke(PEN);
        if (solid) g.fill(path);
        g.draw(path);
        g.setTransform(before);
    }
}
