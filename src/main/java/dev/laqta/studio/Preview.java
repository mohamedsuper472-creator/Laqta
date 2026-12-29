package dev.laqta.studio;

import dev.laqta.edit.Place;
import dev.laqta.edit.Player;
import dev.laqta.edit.Project;
import dev.laqta.edit.Render;
import dev.laqta.edit.TextImage;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.LinkedHashMap;
import java.util.Map;

import static dev.laqta.studio.Studio.tr;

/** The picture in the middle, where things are moved, resized and turned with the mouse. */
final class Preview {
    private final Editor e;
    private BufferedImage picture;
    private int[] pixels;
    private int wantedWidth, wantedHeight;
    private long wantedSince;
    private float px, py, pw, ph;
    private final Map<String, BufferedImage> letters = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> eldest) { return size() > 40; }
    };
    private float[] from;
    private double fromDistance, fromTurn;
    private boolean middleX, middleY;

    Preview(Editor editor) { e = editor; }

    void draw(Ui ui, float x, float y, float w, float h) {
        ui.fill(x, y, w, h, Ui.BACK);
        Project project = e.project;
        float bar = 38, room = h - bar - 14;
        double shape = (double) project.aspect.w / project.aspect.h;
        pw = (float) Math.min(w - 20, room * shape);
        ph = (float) (pw / shape);
        px = x + (w - pw) / 2;
        py = y + 8 + (room - ph) / 2;
        // Exactly as many pixels as the screen shows, so nothing has to be resized here, but never more than this computer can play.
        float scale = e.studio.stage.scale();
        int iw = Math.max(16, Math.round(pw * scale)) & ~1, ih = Math.max(16, Math.round(ph * scale)) & ~1;
        if (Math.min(iw, ih) > Player.detail()) {
            iw = project.aspect.width(Player.detail());
            ih = project.aspect.height(Player.detail());
        }
        // While the window is being resized the picture keeps its size.
        if (iw != wantedWidth || ih != wantedHeight) {
            wantedWidth = iw;
            wantedHeight = ih;
            wantedSince = System.nanoTime();
        }
        if (picture != null && (iw != picture.getWidth() || ih != picture.getHeight()) && System.nanoTime() - wantedSince < 200_000_000L) {
            iw = picture.getWidth();
            ih = picture.getHeight();
            ui.wakeIn(210);
        }
        e.fit(iw, ih);
        if (picture == null || picture.getWidth() != iw || picture.getHeight() != ih) {
            picture = new BufferedImage(iw, ih, BufferedImage.TYPE_INT_RGB);
            pixels = ((DataBufferInt) picture.getRaster().getDataBuffer()).getData();
        }
        if (project.clips.isEmpty()) {
            ui.round(px, py, pw, ph, 10, Ui.PANEL);
            ui.icon("film", px + pw / 2 - 24, py + ph / 2 - 50, 48, new Color(0x3A425B));
            ui.center(tr("editor.empty"), px, py + ph / 2 + 10, pw, 16, Ui.TEXT, true);
            ui.center(tr("editor.empty.hint"), px + 10, py + ph / 2 + 36, pw - 20, 12.5f, Ui.DIM, false);
        } else {
            e.update(pixels);
            e.voiceTick();
            if (Math.abs(iw - pw * scale) < 3 && Math.abs(ih - ph * scale) < 3) {
                AffineTransform before = ui.g.getTransform();
                ui.g.setTransform(new AffineTransform());
                ui.g.drawImage(picture, Math.round(px * scale), Math.round(py * scale), null);
                ui.g.setTransform(before);
            } else {
                ui.g.drawImage(picture, new AffineTransform(pw / iw, 0, 0, ph / ih, px, py), null);
            }
            ui.clip(px, py, pw, ph);
            for (Project.Text text : project.texts) if (e.time >= text.start && e.time < text.end) paint(ui, text);
            ui.unclip();
            if (e.waiting()) {
                ui.round(px + pw / 2 - 46, py + ph / 2 - 16, 92, 32, 16, new Color(10, 12, 20, 190));
                ui.center(tr("editor.loading"), px + pw / 2 - 42, py + ph / 2 - 7, 84, 12.5f, Ui.TEXT, true);
            }
            if (!e.playing()) mouse(ui, x, y, w, h - bar);
        }
        controls(ui, x, y + h - bar, w);
        if (e.playing()) ui.wakeIn(e.nextPicture());
    }

    private void controls(Ui ui, float x, float y, float w) {
        float middle = x + w / 2;
        Project project = e.project;
        ui.text(clock(e.time), middle - 150, y + 11, 13, Ui.MINT, true);
        ui.text(clock(project.duration()), middle + 98, y + 11, 13, Ui.DIM, false);
        if (ui.tool(middle - 68, y + 3, 30, "skip-back", tr("editor.start"), true)) e.seek(0);
        if (ui.button("play", middle - 17, y + 1, 34, 34, null, e.playing() ? "pause" : "play", Ui.Style.MAIN, !project.clips.isEmpty(), tr("editor.play"))) e.toggle();
        if (ui.tool(middle + 38, y + 3, 30, "skip-forward", tr("editor.end"), true)) e.seek(project.duration());
        if (ui.tool(x + w - 42, y + 3, 32, e.wide ? "x" : "maximize", tr(e.wide ? "editor.small" : "editor.wide") + "  F", true)) {
            e.wide = !e.wide;
            ui.wakeIn(1);
        }
        Project.Aspect[] all = Project.Aspect.values();
        if (ui.button("aspect", x + 10, y + 4, 66, 28, project.aspect.label(), null, Ui.Style.PLAIN, true, tr("editor.aspect"))) {
            project.aspect = all[(project.aspect.ordinal() + 1) % all.length];
            e.touch();
        }
    }

    static String clock(double seconds) {
        int all = (int) (seconds * 100 + 0.5);
        return "%02d:%02d.%02d".formatted(all / 6000, all / 100 % 60, all % 100);
    }

    private BufferedImage image(Project.Text text, int step) {
        float scale = e.studio.stage.scale();
        int w = Math.round(pw * scale), h = Math.round(ph * scale);
        String key = text.value + '|' + text.font + '|' + text.color + '|' + text.color2 + '|' + text.outline + '|' + text.outlineWidth + '|' + text.glow + '|' + text.shadow + '|' + text.box + '|' + text.letters
                + '|' + text.largest() + '|' + step + '|' + w + '|' + h;
        BufferedImage image = letters.get(key);
        if (image == null) {
            image = TextImage.render(text, w, h, text.largest(), step);
            if (image != null) letters.put(key, image);
        }
        return image;
    }

    /** The selected thing stands still while nothing plays, so it can be seen and moved. */
    private double[] at(Place place, double local, double length) { return !e.playing() && place == e.place() ? place.resting(local) : place.at(local, length); }

    private void paint(Ui ui, Project.Text text) {
        double local = e.time - text.start;
        BufferedImage image = image(text, TextImage.stepAt(text, local));
        if (image == null) return;
        double[] at = at(text, local, text.length());
        double scale = at[2] / text.largest() / e.studio.stage.scale();
        AffineTransform move = AffineTransform.getTranslateInstance(px + at[0] * pw, py + at[1] * ph);
        move.rotate(at[3]);
        move.scale(scale, scale);
        move.translate(-image.getWidth() / 2.0, -image.getHeight() / 2.0);
        if (at[4] < 0.999) ui.g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) Math.clamp(at[4], 0, 1)));
        ui.g.drawImage(image, move, null);
        ui.g.setComposite(AlphaComposite.SrcOver);
    }

    /** Center, half width, half height and turn on the screen right now, or null when it is not visible. */
    private double[] box(Editor.Kind kind, int index) {
        double start = e.start(kind, index), length = e.length(kind, index), local = e.time - start;
        if (local < -0.001 || local >= length && !(kind == Editor.Kind.CLIP && local < length + 0.05)) return null;
        double w, h;
        Place place;
        if (kind == Editor.Kind.TEXT) {
            Project.Text text = e.project.texts.get(index);
            place = text;
            BufferedImage image = image(text, TextImage.stepAt(text, local));
            if (image == null) return null;
            w = image.getWidth() / text.largest() / e.studio.stage.scale();
            h = image.getHeight() / text.largest() / e.studio.stage.scale();
        } else {
            Project.Clip clip = kind == Editor.Kind.CLIP ? e.project.clips.get(index) : e.project.layers.get(index);
            place = clip;
            double[] size = Render.fitted(clip, 1600, (int) Math.round(1600 * ph / pw), kind == Editor.Kind.CLIP && e.project.fit == Project.Fit.FILL);
            w = size[0] * pw / 1600;
            h = size[1] * pw / 1600;
        }
        double[] at = at(place, Math.max(0, local), length);
        return new double[]{px + at[0] * pw, py + at[1] * ph, w * at[2] / 2, h * at[2] / 2, at[3]};
    }

    private static boolean inside(double[] box, double x, double y) {
        double dx = x - box[0], dy = y - box[1], cos = Math.cos(-box[4]), sin = Math.sin(-box[4]);
        return Math.abs(dx * cos - dy * sin) <= box[2] && Math.abs(dx * sin + dy * cos) <= box[3];
    }

    private static Point2D corner(double[] box, double x, double y) {
        double cos = Math.cos(box[4]), sin = Math.sin(box[4]);
        return new Point2D.Double(box[0] + x * cos - y * sin, box[1] + x * sin + y * cos);
    }

    private void mouse(Ui ui, float x, float y, float w, float h) {
        if (e.picking) {
            if (ui.over(px, py, pw, ph)) {
                ui.pointer = 1;
                int rgb = picture.getRGB(Math.clamp((int) ((ui.mouseX - px) / pw * picture.getWidth()), 0, picture.getWidth() - 1), Math.clamp((int) ((ui.mouseY - py) / ph * picture.getHeight()), 0, picture.getHeight() - 1)) & 0xFFFFFF;
                ui.g.setColor(new Color(rgb));
                ui.g.fill(new Ellipse2D.Float(ui.mouseX + 12, ui.mouseY - 34, 28, 28));
                ui.g.setColor(Color.WHITE);
                ui.g.setStroke(new BasicStroke(2));
                ui.g.draw(new Ellipse2D.Float(ui.mouseX + 12, ui.mouseY - 34, 28, 28));
                if (ui.pressed(px, py, pw, ph)) {
                    Project.Clip clip = e.clip();
                    if (clip != null) {
                        clip.key = rgb;
                        e.touch();
                    }
                    e.picking = false;
                }
            }
            return;
        }
        ui.clip(x, y, w, h);
        Place place = e.place();
        double[] box = place == null ? null : box(e.kind, e.index);
        if (box != null) {
            handles(ui, place, box);
        }
        if (ui.event.kind() == Ui.DOWN && ui.active == null && ui.over(x, y, w, h)) {
            choose(ui);
            place = e.place();
            if (place != null && box(e.kind, e.index) != null && ui.grab("move", x, y, w, h)) {
                from = place.raw(e.local());
            } else if (place == null && ui.pressed(x, y, w, h)) {
                e.select(Editor.Kind.NONE, 0);
            }
        }
        if (ui.dragging("move") && place != null && from != null) {
            float nx = from[0] + (ui.mouseX - ui.grabX) / pw, ny = from[1] + (ui.mouseY - ui.grabY) / ph;
            middleX = Math.abs(nx - 0.5f) < 0.012f;
            middleY = Math.abs(ny - 0.5f) < 0.016f;
            if (Math.abs(ui.mouseX - ui.grabX) + Math.abs(ui.mouseY - ui.grabY) > 2) put(place, middleX ? 0.5f : Math.clamp(nx, -0.5f, 1.5f), middleY ? 0.5f : Math.clamp(ny, -0.5f, 1.5f), from[2], from[3]);
            if (middleX) ui.fill(px + pw / 2 - 0.5f, py, 1, ph, Ui.YELLOW);
            if (middleY) ui.fill(px, py + ph / 2 - 0.5f, pw, 1, Ui.YELLOW);
            ui.pointer = 3;
        }
        ui.unclip();
    }

    private void put(Place place, float x, float y, float size, float angle) {
        place.put(e.local(), e.length(e.kind, e.index), x, y, size, angle);
        if (e.kind == Editor.Kind.TEXT) e.touchText(); else e.touch();
    }

    /** Selects what is under the mouse, the front one first. */
    private void choose(Ui ui) {
        double[] now = e.place() == null ? null : box(e.kind, e.index);
        for (int i = e.project.texts.size() - 1; i >= 0; i--) {
            double[] box = box(Editor.Kind.TEXT, i);
            if (box != null && inside(box, ui.mouseX, ui.mouseY)) { e.select(Editor.Kind.TEXT, i); return; }
        }
        for (int i = e.project.layers.size() - 1; i >= 0; i--) {
            double[] box = box(Editor.Kind.LAYER, i);
            if (box != null && inside(box, ui.mouseX, ui.mouseY)) { e.select(Editor.Kind.LAYER, i); return; }
        }
        if (now != null && e.kind == Editor.Kind.CLIP && inside(now, ui.mouseX, ui.mouseY)) return;
        if (ui.over(px, py, pw, ph)) e.select(Editor.Kind.CLIP, Math.max(0, e.project.clipAt(e.time))); else e.select(Editor.Kind.NONE, 0);
    }

    private void handles(Ui ui, Place place, double[] box) {
        double[][] corners = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};
        Path2D line = new Path2D.Double();
        for (int i = 0; i < 4; i++) {
            Point2D point = corner(box, corners[i][0] * box[2], corners[i][1] * box[3]);
            if (i == 0) line.moveTo(point.getX(), point.getY()); else line.lineTo(point.getX(), point.getY());
        }
        line.closePath();
        ui.g.setStroke(new BasicStroke(1.6f));
        ui.g.setColor(Ui.MINT);
        ui.g.draw(line);
        // A picture filling everything keeps its handles where they can be reached.
        double hx = Math.min(box[2], pw / 2 - 8), hy = Math.min(box[3], ph / 2 - 8);
        if (box[4] != 0) { hx = box[2]; hy = box[3]; }
        for (int i = 0; i < 4; i++) {
            Point2D point = corner(box, corners[i][0] * hx, corners[i][1] * hy);
            float cx = (float) point.getX(), cy = (float) point.getY();
            ui.g.setColor(Color.WHITE);
            ui.g.fill(new Ellipse2D.Float(cx - 5.5f, cy - 5.5f, 11, 11));
            if (ui.over(cx - 9, cy - 9, 18, 18)) ui.pointer = 3;
            if (ui.grab("size", cx - 9, cy - 9, 18, 18)) {
                from = place.raw(e.local());
                fromDistance = Math.max(4, Math.hypot(ui.mouseX - box[0], ui.mouseY - box[1]));
            }
        }
        double away = hy + 24 > ph / 2 && box[4] == 0 ? hy - 20 : hy + 24;
        // Near the upper edge it goes to the other side.
        if (corner(box, 0, -away).getY() < py + 12) away = -away;
        Point2D top = corner(box, 0, -away);
        float tx = (float) top.getX(), ty = (float) top.getY();
        ui.round(tx - 11, ty - 11, 22, 22, 11, Color.WHITE);
        ui.icon("rotate-cw", tx - 7, ty - 7, 14, Ui.DARK);
        if (ui.over(tx - 12, ty - 12, 24, 24)) ui.pointer = 1;
        if (ui.grab("turn", tx - 12, ty - 12, 24, 24)) {
            from = place.raw(e.local());
            fromTurn = Math.atan2(ui.mouseY - box[1], ui.mouseX - box[0]);
        }
        if (ui.dragging("size") && from != null) {
            double factor = Math.hypot(ui.mouseX - box[0], ui.mouseY - box[1]) / fromDistance;
            float most = e.kind == Editor.Kind.TEXT ? 0.8f : 3;
            float size = (float) Math.clamp(from[2] * factor, e.kind == Editor.Kind.TEXT ? 0.02 : 0.05, most);
            if (e.kind != Editor.Kind.TEXT && Math.abs(size - 1) < 0.02) size = 1;
            put(place, from[0], from[1], size, from[3]);
        }
        if (ui.dragging("turn") && from != null) {
            double angle = from[3] + Math.toDegrees(Math.atan2(ui.mouseY - box[1], ui.mouseX - box[0]) - fromTurn);
            angle = ((angle + 180) % 360 + 360) % 360 - 180;
            for (int stop = -180; stop <= 180; stop += 45) if (Math.abs(angle - stop) < 3) angle = stop;
            put(place, from[0], from[1], from[2], (float) angle);
        }
    }
}
