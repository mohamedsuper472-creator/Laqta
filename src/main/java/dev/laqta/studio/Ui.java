package dev.laqta.studio;

import dev.laqta.core.Lang;
import dev.laqta.edit.Fonts;

import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.TextLayout;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Buttons, sliders and lists drawn with plain Java, so the game and the computer app look the same.
 * The whole screen is described again for every click or key; a widget both draws itself and answers
 * whether it was used.
 */
final class Ui {
    static final Color BACK = new Color(0x0D0F15), PANEL = new Color(0x151822), CARD = new Color(0x1E2230), CARD_HOVER = new Color(0x2A3043), LINE = new Color(0x272C3C),
            TEXT = new Color(0xECEFF7), DIM = new Color(0x8E97B0), MINT = new Color(0x34E3C4), VIOLET = new Color(0x8B6CFF), RED = new Color(0xFF4F55), YELLOW = new Color(0xFFCB45),
            DARK = new Color(0x0B1220);
    static final int MOVE = 0, DOWN = 1, UP = 2, WHEEL = 3, KEY = 4, TYPE = 5, NONE = 6;

    enum Style { PLAIN, GHOST, MAIN, DANGER, ON }

    /** One thing the user did. */
    record Event(int kind, float x, float y, int button, double amount, String key, boolean ctrl, boolean shift) {
        static final Event NOTHING = new Event(NONE, 0, 0, 0, 0, null, false, false);
    }

    Graphics2D g;
    float width, height;
    Event event = Event.NOTHING;
    float mouseX, mouseY;
    boolean held;
    /** Something under the mouse took the click already. */
    private boolean used, inField;
    /** What is being dragged. */
    String active;
    float grabX, grabY;
    /** The text field being typed in. */
    String focus;
    private String editing;
    private int caret;
    private boolean selectAll;
    /** While a window is open on top, everything below ignores the mouse. */
    boolean blocked;
    private final List<Rectangle2D> clips = new ArrayList<>();
    private final Map<String, Float> scrolls = new HashMap<>();
    private String tip;
    private String tipShown;
    private long tipSince;
    /** Time in milliseconds after which another picture is wanted, or 0. */
    long wake;
    /** The mouse pointer to show: 0 normal, 1 hand, 2 sideways, 3 move, 4 text. */
    int pointer;
    boolean changed;
    java.util.function.Supplier<String> clipboard = () -> "";
    private long lastClick;
    private float lastX, lastY;
    boolean doubleClick;

    private static final Map<Integer, Font> FONTS = new java.util.concurrent.ConcurrentHashMap<>();

    static void forget() { FONTS.clear(); }

    static Font font(float size, boolean bold) {
        return FONTS.computeIfAbsent(Math.round(size * 8) * 2 + (bold ? 1 : 0), key -> Fonts.file(bold ? "Tajawal-Bold" : "Tajawal-Medium").deriveFont(size));
    }

    void begin(Graphics2D graphics, float w, float h, Event next) {
        g = graphics;
        width = w;
        height = h;
        event = next;
        used = inField = blocked = changed = false;
        tip = null;
        pointer = 0;
        wake = 0;
        if (next.kind <= WHEEL) {
            mouseX = next.x;
            mouseY = next.y;
        }
        if (next.kind == DOWN) {
            held = true;
            long now = System.currentTimeMillis();
            doubleClick = now - lastClick < 380 && Math.abs(lastX - next.x) < 5 && Math.abs(lastY - next.y) < 5;
            lastClick = doubleClick ? 0 : now;
            lastX = next.x;
            lastY = next.y;
        }
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    void end() {
        blocked = false;
        if (event.kind == DOWN && focus != null && !inField) unfocus();
        if (tip == null || held) {
            tipShown = null;
        } else {
            if (!tip.equals(tipShown)) {
                tipShown = tip;
                tipSince = System.currentTimeMillis();
            }
            long left = tipSince + 450 - System.currentTimeMillis();
            if (left > 0) wakeIn(left); else drawTip();
        }
        if (event.kind == UP) {
            held = false;
            active = null;
        }
    }

    void wakeIn(long millis) { wake = wake == 0 ? millis : Math.min(wake, millis); }

    void unfocus() { focus = editing = null; }

    private void drawTip() {
        List<String> lines = wrap(tip, 250, 12);
        float w = 0;
        for (String line : lines) w = Math.max(w, textWidth(line, 12, false));
        float h = lines.size() * 16 + 12, x = Math.min(mouseX + 12, width - w - 24), y = mouseY + 20 + h > height ? mouseY - h - 8 : mouseY + 20;
        round(x, y, w + 18, h, 8, new Color(0x2C3347));
        for (int i = 0; i < lines.size(); i++) label(lines.get(i), x + 9, y + 6 + i * 16, w + 1, 12, TEXT, false);
    }

    void tip(String text) { if (text != null && !text.isEmpty()) tip = text; }

    // ---- where the mouse is ----

    boolean over(float x, float y, float w, float h) {
        if (blocked || mouseX < x || mouseY < y || mouseX >= x + w || mouseY >= y + h) return false;
        for (Rectangle2D clip : clips) if (!clip.contains(mouseX, mouseY)) return false;
        return true;
    }

    /** True once, when the left button goes down here. */
    boolean pressed(float x, float y, float w, float h) {
        if (event.kind != DOWN || event.button != 0 || used || !over(x, y, w, h)) return false;
        return used = true;
    }

    /** Takes hold of something here; it stays {@link #active} until the button is let go. */
    boolean grab(String id, float x, float y, float w, float h) {
        if (!pressed(x, y, w, h)) return false;
        active = id;
        grabX = mouseX;
        grabY = mouseY;
        return true;
    }

    /** Takes over a press, even when something below already has it. */
    void take(String id) {
        used = true;
        active = id;
    }

    boolean dragging(String id) { return id.equals(active); }

    /** A full click: pressed and let go in the same place. */
    boolean clicked(String id, float x, float y, float w, float h) {
        grab(id, x, y, w, h);
        return event.kind == UP && id.equals(active) && over(x, y, w, h);
    }

    boolean key(String name) { return event.kind == KEY && focus == null && !blocked && !event.ctrl && name.equals(event.key); }
    boolean ctrl(String name) { return event.kind == KEY && focus == null && !blocked && event.ctrl && name.equals(event.key); }

    double wheel(float x, float y, float w, float h) { return event.kind == WHEEL && !used && over(x, y, w, h) ? event.amount : 0; }
    void useWheel() { used = true; }

    void clip(float x, float y, float w, float h) {
        clips.add(new Rectangle2D.Float(x, y, w, h));
        shapes.add(g.getClip());
        g.clip(new Rectangle2D.Float(x, y, w, h));
    }

    private final List<Shape> shapes = new ArrayList<>();

    void unclip() {
        clips.removeLast();
        g.setClip(shapes.removeLast());
    }

    boolean visible(float x, float y, float w, float h) { return g.hitClip((int) x - 1, (int) y - 1, (int) w + 2, (int) h + 2); }

    // ---- drawing ----

    void fill(float x, float y, float w, float h, Color color) {
        g.setColor(color);
        g.fill(new Rectangle2D.Float(x, y, w, h));
    }

    void round(float x, float y, float w, float h, float r, Color color) {
        g.setColor(color);
        g.fill(new RoundRectangle2D.Float(x, y, w, h, r * 2, r * 2));
    }

    void outline(float x, float y, float w, float h, float r, Color color, float thick) {
        g.setColor(color);
        g.setStroke(new java.awt.BasicStroke(thick));
        g.draw(new RoundRectangle2D.Float(x + thick / 2, y + thick / 2, w - thick, h - thick, r * 2, r * 2));
    }

    void glow(float x, float y, float w, float h, float r, Color from, Color to) {
        g.setPaint(new GradientPaint(x, y, from, x + w, y + h, to));
        g.fill(new RoundRectangle2D.Float(x, y, w, h, r * 2, r * 2));
    }

    void image(BufferedImage image, float x, float y, float w, float h, boolean cover) {
        if (image == null) return;
        double scale = cover ? Math.max(w / image.getWidth(), h / image.getHeight()) : Math.min(w / image.getWidth(), h / image.getHeight());
        double iw = image.getWidth() * scale, ih = image.getHeight() * scale;
        Shape before = g.getClip();
        if (cover) g.clip(new Rectangle2D.Float(x, y, w, h));
        java.awt.geom.AffineTransform at = java.awt.geom.AffineTransform.getTranslateInstance(x + (w - iw) / 2, y + (h - ih) / 2);
        at.scale(scale, scale);
        g.drawImage(image, at, null);
        g.setClip(before);
    }

    static float textWidth(String text, float size, boolean bold) {
        Font font = font(size, bold);
        if (font.canDisplayUpTo(text) >= 0) font = new Font(Font.SANS_SERIF, bold ? Font.BOLD : Font.PLAIN, 1).deriveFont(size);
        return (float) font.getStringBounds(text, CONTEXT).getWidth();
    }

    private static final java.awt.font.FontRenderContext CONTEXT = new java.awt.font.FontRenderContext(null, true, true);

    /** {@code y} is the top of the line. */
    void text(String text, float x, float y, float size, Color color, boolean bold) {
        if (text.isEmpty()) return;
        Font font = font(size, bold);
        if (font.canDisplayUpTo(text) >= 0) font = new Font(Font.SANS_SERIF, bold ? Font.BOLD : Font.PLAIN, 1).deriveFont(size);
        g.setFont(font);
        g.setColor(color);
        // Arabic sentences that begin with a key or a name still read from the right.
        g.drawString(dev.laqta.core.Lang.arabic() && arabic(text) ? '\u200F' + text : text, x, y + size * 0.96f);
    }

    private static boolean arabic(String text) {
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) >= 0x600 && text.charAt(i) < 0x700) return true;
        return false;
    }

    static String fit(String text, float w, float size, boolean bold) {
        if (text.isEmpty() || textWidth(text, size, bold) <= w) return text;
        int low = 0, high = text.length();
        while (low < high) {
            int middle = (low + high + 1) / 2;
            if (textWidth(text.substring(0, middle) + "…", size, bold) <= w) low = middle; else high = middle - 1;
        }
        return text.substring(0, low) + "…";
    }

    static List<String> wrap(String text, float w, float size) {
        List<String> lines = new ArrayList<>();
        for (String paragraph : text.split("\n")) {
            String line = "";
            for (String word : paragraph.split(" ")) {
                String longer = line.isEmpty() ? word : line + " " + word;
                if (textWidth(longer, size, false) > w && !line.isEmpty()) {
                    lines.add(line);
                    line = word;
                } else {
                    line = longer;
                }
            }
            lines.add(line);
        }
        return lines;
    }

    void center(String text, float x, float y, float w, float size, Color color, boolean bold) {
        String cut = fit(text, w, size, bold);
        text(cut, x + (w - textWidth(cut, size, bold)) / 2, y, size, color, bold);
    }

    /** Starts at the left, or at the right in Arabic. */
    void label(String text, float x, float y, float w, float size, Color color, boolean bold) {
        String cut = fit(text, w, size, bold);
        text(cut, Lang.arabic() ? x + w - textWidth(cut, size, bold) : x, y, size, color, bold);
    }

    float paragraph(String text, float x, float y, float w, float size, Color color) {
        for (String line : wrap(text, w, size)) {
            label(line, x, y, w, size, color, false);
            y += size * 1.45f;
        }
        return y;
    }

    void icon(String name, float x, float y, float size, Color color) {
        g.setColor(color);
        Icons.draw(g, name, x, y, size, false);
    }

    // ---- widgets ----

    boolean button(String id, float x, float y, float w, float h, String label, String icon, Style style, boolean enabled, String tip) {
        boolean over = over(x, y, w, h);
        Color ink = TEXT;
        if (!enabled) {
            if (style != Style.GHOST) round(x, y, w, h, 9, CARD);
            ink = new Color(0x4E566D);
        } else switch (style) {
            case MAIN -> {
                glow(x, y, w, h, 9, over ? new Color(0x5CF0D6) : MINT, over ? new Color(0x5AA9FF) : new Color(0x4C97F5));
                ink = DARK;
            }
            case DANGER -> round(x, y, w, h, 9, over ? new Color(0xFF6B70) : RED);
            case ON -> {
                round(x, y, w, h, 9, new Color(0x1D4A4C));
                outline(x, y, w, h, 9, MINT, 1.3f);
                ink = MINT;
            }
            case GHOST -> { if (over) round(x, y, w, h, 9, CARD); }
            default -> round(x, y, w, h, 9, over ? CARD_HOVER : CARD);
        }
        float size = Math.min(13.5f, h * 0.46f), mark = Math.min(17, h * 0.56f);
        if (label == null || label.isEmpty()) {
            if (icon != null) icon(icon, x + (w - mark) / 2, y + (h - mark) / 2, mark, ink);
        } else {
            float room = w - 14 - (icon != null ? mark + 6 : 0);
            String cut = fit(label, room, size, true);
            float tw = textWidth(cut, size, true), all = tw + (icon != null ? mark + 6 : 0), at = x + (w - all) / 2;
            if (icon != null) {
                icon(icon, at, y + (h - mark) / 2, mark, ink);
                at += mark + 6;
            }
            text(cut, at, y + (h - size) / 2 + 0.5f, size, ink, true);
            if (tip == null && !cut.equals(label)) tip = label;
        }
        if (over) {
            tip(tip);
            if (enabled) pointer = 1;
        }
        return clicked(id, x, y, w, h) && enabled;
    }

    boolean button(float x, float y, float w, float h, String label, String icon, Style style) {
        return button("b" + x + "," + y + label, x, y, w, h, label, icon, style, true, null);
    }

    boolean tool(float x, float y, float size, String icon, String tip, boolean enabled) {
        return button("t" + icon + x, x, y, size, size, null, icon, Style.GHOST, enabled, tip);
    }

    /** Small choices that wrap onto more lines. Returns the clicked one or -1; {@link #below} is where the next thing goes. */
    int chips(String id, float x, float y, float w, List<String> labels, int chosen) {
        float at = x, line = y;
        int result = -1;
        for (int i = 0; i < labels.size(); i++) {
            float cw = Math.min(w, textWidth(labels.get(i), 12, true) + 20);
            if (at + cw > x + w + 0.5f && at > x) {
                at = x;
                line += 32;
            }
            if (button(id + i, at, line, cw, 27, labels.get(i), null, i == chosen ? Style.ON : Style.PLAIN, true, null)) result = i;
            at += cw + 5;
        }
        below = line + 27;
        return result;
    }

    float below;

    /** Title and value on one line, the bar below; double-click goes back to {@code normal}. 42 high. */
    double slider(String id, float x, float y, float w, String label, double value, double min, double max, double normal, String shown) {
        float vw = textWidth(shown, 12, true);
        boolean arabic = Lang.arabic();
        text(shown, arabic ? x : x + w - vw, y, 12, TEXT, true);
        String cut = fit(label, w - vw - 8, 12.5f, false);
        text(cut, arabic ? x + w - textWidth(cut, 12.5f, false) : x, y, 12.5f, DIM, false);
        float bar = y + 25;
        boolean over = over(x - 4, y + 14, w + 8, 24);
        if (over) pointer = 1;
        if (grab(id, x - 4, y + 14, w + 8, 24) && doubleClick) {
            active = null;
            return normal;
        }
        if (dragging(id)) {
            double part = Math.clamp((mouseX - x - 6) / (w - 12), 0, 1);
            value = min + part * (max - min);
            // Easy to land exactly on the normal value.
            if (Math.abs(value - normal) < (max - min) * 0.018) value = normal;
        }
        float part = (float) Math.clamp((value - min) / (max - min), 0, 1), zero = (float) Math.clamp((normal - min) / (max - min), 0, 1);
        float knob = x + 6 + part * (w - 12), from = min < 0 ? x + 6 + zero * (w - 12) : x + 6;
        round(x, bar - 2, w, 4, 2, LINE);
        round(Math.min(from, knob), bar - 2, Math.abs(knob - from), 4, 2, MINT);
        g.setColor(over || dragging(id) ? Color.WHITE : TEXT);
        g.fill(new java.awt.geom.Ellipse2D.Float(knob - 6.5f, bar - 6.5f, 13, 13));
        return value;
    }

    /** 30 high. */
    boolean toggle(String id, float x, float y, float w, String label, boolean on, String tip) {
        boolean arabic = Lang.arabic(), over = over(x, y, w, 28);
        float sx = arabic ? x : x + w - 36;
        label(label, arabic ? x + 44 : x, y + 7, w - 46, 12.5f, over ? TEXT : new Color(0xC5CBDC), false);
        round(sx, y + 4, 36, 20, 10, on ? new Color(0x2CC9AE) : LINE);
        g.setColor(Color.WHITE);
        g.fill(new java.awt.geom.Ellipse2D.Float(on ? sx + 18 : sx + 2, y + 6, 16, 16));
        if (over) {
            pointer = 1;
            tip(tip);
        }
        boolean hit = clicked(id, x, y, w, 28);
        return hit != on;
    }

    /** Shift+Enter starts a new line when {@code lines} allows it. Returns the text as typed so far. */
    private boolean aim;

    /** Rows of a text field: together they are exactly the text, line ends and spaces included. */
    private static List<String> rows(String text, float w) {
        List<String> rows = new ArrayList<>();
        int from = 0, space = -1;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                rows.add(text.substring(from, i + 1));
                from = i + 1;
                space = -1;
                continue;
            }
            if (c == ' ') space = i;
            else if (i > from && textWidth(text.substring(from, i + 1), 13.5f, false) > w) {
                int cut = space >= from ? space + 1 : i;
                rows.add(text.substring(from, cut));
                from = cut;
                space = -1;
            }
        }
        rows.add(text.substring(from));
        return rows;
    }

    String field(String id, float x, float y, float w, float h, String value, String hint, int most) {
        boolean focused = id.equals(focus), over = over(x, y, w, h);
        if (over) pointer = 4;
        if (pressed(x, y, w, h)) {
            boolean fresh = !focused;
            inField = true;
            focus = id;
            editing = value;
            focused = true;
            aim = !fresh;
            caret = Math.min(caret, value.length());
            selectAll = fresh || doubleClick;
        }
        if (focused && editing == null) {
            editing = value;
            caret = value.length();
            selectAll = true;
        }
        if (focused) value = type(value, h > 50, most);
        round(x, y, w, h, 9, new Color(0x0F121A));
        outline(x, y, w, h, 9, focused ? MINT : LINE, 1.2f);
        clip(x + 6, y + 2, w - 12, h - 4);
        boolean tall = h > 50;
        List<String> lines = tall ? rows(value, w - 22) : List.of(value);
        float line = y + (tall ? 9 : (h - 14) / 2);
        if (value.isEmpty()) label(hint, x + 9, line, w - 18, 13, new Color(0x5B647D), false);
        int offset = 0, current = 0;
        for (int i = 0; i < lines.size(); i++) {
            if (caret >= offset) current = i;
            offset += lines.get(i).length();
        }
        // The line being written stays in sight.
        if (focused) line -= Math.max(0, current - (int) ((h - 14) / 18) + 1) * 18;
        offset = 0;
        for (int i = 0; i < lines.size(); i++) {
            String row = lines.get(i), part = row.endsWith("\n") ? row.substring(0, row.length() - 1) : row;
            boolean right = !new java.text.Bidi(part.isEmpty() ? " " : part, java.text.Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).baseIsLeftToRight();
            float tw = textWidth(part, 13.5f, false), px = right ? x + w - 10 - tw : x + 10;
            boolean here = focused && i == current;
            if (!right && here && tw > w - 20) px = x + w - 10 - tw;
            TextLayout layout = null;
            if (here && !part.isBlank() || aim && !part.isBlank()) {
                Font font = font(13.5f, false);
                if (font.canDisplayUpTo(part) >= 0) font = new Font(Font.SANS_SERIF, Font.PLAIN, 1).deriveFont(13.5f);
                layout = new TextLayout(part, font, CONTEXT);
            }
            if (aim && mouseY >= line - 2 && (mouseY < line + 16 || i == lines.size() - 1)) {
                caret = offset + (layout == null ? 0 : Math.clamp(layout.hitTestChar(mouseX - px, 0).getInsertionIndex(), 0, part.length()));
                aim = false;
                wakeIn(1);
            }
            if (focused && selectAll && !part.isEmpty()) fill(px - 1, line - 2, tw + 2, 18, new Color(0x2B6F74));
            text(part, px, line, 13.5f, TEXT, false);
            if (here && !selectAll) {
                float cx = px + (layout == null ? 0 : (float) layout.getCaretInfo(java.awt.font.TextHitInfo.beforeOffset(Math.clamp(caret - offset, 0, part.length())))[0]);
                fill(cx, line - 1, 1.5f, 16, MINT);
            }
            offset += row.length();
            line += 18;
        }
        aim = false;
        unclip();
        return value;
    }

    private String type(String value, boolean lines, int most) {
        caret = Math.clamp(caret, 0, value.length());
        String add = null;
        if (event.kind == TYPE) add = event.key;
        if (event.kind == KEY) {
            if (event.ctrl) switch (event.key) {
                case "V" -> add = clipboard.get().replace("\r", "");
                case "A" -> selectAll = true;
                default -> { }
            }
            else switch (event.key) {
                case "BACK" -> {
                    if (selectAll) value = "";
                    else if (caret > 0) {
                        int from = value.offsetByCodePoints(caret, -1);
                        value = value.substring(0, from) + value.substring(caret);
                        caret = from;
                    }
                    selectAll = false;
                }
                case "DELETE" -> {
                    if (selectAll) value = "";
                    else if (caret < value.length()) value = value.substring(0, caret) + value.substring(value.offsetByCodePoints(caret, 1));
                    selectAll = false;
                }
                case "LEFT", "RIGHT" -> {
                    int row = value.lastIndexOf('\n', Math.max(0, caret - 1)) + 1;
                    int next = value.indexOf('\n', row);
                    String part = value.substring(row, next < 0 ? value.length() : next);
                    boolean right = !part.isEmpty() && !new java.text.Bidi(part, java.text.Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).baseIsLeftToRight();
                    caret = Math.clamp(caret + (event.key.equals("LEFT") == right ? 1 : -1), 0, value.length());
                    selectAll = false;
                }
                case "HOME" -> { caret = 0; selectAll = false; }
                case "END" -> { caret = value.length(); selectAll = false; }
                case "ENTER" -> { if (lines) add = "\n"; else unfocus(); }
                case "ESCAPE" -> unfocus();
                default -> { }
            }
        }
        if (add != null) {
            StringBuilder clean = new StringBuilder();
            add.codePoints().filter(c -> c >= 32 || c == '\n' && lines).forEach(clean::appendCodePoint);
            if (selectAll) {
                value = "";
                caret = 0;
                selectAll = false;
            }
            caret = Math.min(caret, value.length());
            clean.setLength(Math.clamp(most - value.length(), 0, clean.length()));
            if (!clean.isEmpty()) {
                value = value.substring(0, caret) + clean + value.substring(caret);
                caret += clean.length();
            }
        }
        editing = value;
        return value;
    }

    /** Begins a list that scrolls. Returns the y where its content starts; finish with {@link #endScroll}. */
    float scroll(String id, float x, float y, float w, float h) {
        clip(x, y, w, h);
        return y - scrolls.getOrDefault(id, 0f);
    }

    void endScroll(String id, float x, float y, float w, float h, float bottom) {
        float at = scrolls.getOrDefault(id, 0f), content = bottom + at - y, most = Math.max(0, content - h);
        double turn = wheel(x, y, w, h);
        if (turn != 0) {
            at -= (float) turn * 48;
            used = changed = true;
        }
        if (dragging("scroll" + id)) at = (mouseY - grabY) / h * content + grabScroll;
        float next = Math.clamp(at, 0, most);
        if (most > 0) {
            float size = Math.max(28, h * h / content), ty = y + next / most * (h - size);
            unclip();
            if (grab("scroll" + id, x + w - 7, ty, 7, size)) grabScroll = next;
            round(x + w - 4, ty, 3, size, 1.5f, over(x, y, w, h) || dragging("scroll" + id) ? new Color(0x4A5470) : LINE);
        } else {
            unclip();
        }
        if (next != scrolls.getOrDefault(id, 0f)) {
            scrolls.put(id, next);
            wakeIn(1);
        }
    }

    private float grabScroll;

    void resetScroll(String id) { scrolls.remove(id); }


}
