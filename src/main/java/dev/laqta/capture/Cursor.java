package dev.laqta.capture;

/** The mouse pointer belongs to the system, not the game's picture, so it is painted in here. */
public final class Cursor {
    private static final String[] SHAPE = {
            "X           ",
            "XX          ",
            "X.X         ",
            "X..X        ",
            "X...X       ",
            "X....X      ",
            "X.....X     ",
            "X......X    ",
            "X.......X   ",
            "X........X  ",
            "X.........X ",
            "X......XXXXX",
            "X...X..X    ",
            "X..XX..X    ",
            "X.X  X..X   ",
            "XX   X..X   ",
            "X     X..X  ",
            "      X..X  ",
            "       XX   ",
    };

    private Cursor() {}

    static void draw(byte[] rgba, int width, int height, int x, int y) {
        int scale = Math.max(1, Math.round(height / 800f));
        for (int row = 0; row < SHAPE.length * scale; row++) {
            int py = y + row;
            if (py < 0 || py >= height) continue;
            String line = SHAPE[row / scale];
            for (int column = 0; column < line.length() * scale; column++) {
                int px = x + column;
                char c = line.charAt(column / scale);
                if (c == ' ' || px < 0 || px >= width) continue;
                int at = (py * width + px) * 4;
                rgba[at] = rgba[at + 1] = rgba[at + 2] = (byte) (c == 'X' ? 0 : 255);
            }
        }
    }
}
