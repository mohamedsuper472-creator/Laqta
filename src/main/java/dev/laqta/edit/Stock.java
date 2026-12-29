package dev.laqta.edit;

import dev.laqta.core.FFmpeg;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** Ready clips such as a countdown or TV static. Each is drawn on this computer the first time it is used. */
public enum Stock {
    COUNTDOWN(5, null, "sine=f=880:r=48000,volume='if(lt(mod(t,1),0.12),0.5,0)':eval=frame"),
    TV_STATIC(3, "color=gray:s=640x360:r=30,noise=alls=100:allf=t+u,hue=s=0,eq=contrast=2.2,scale=1280:720:flags=neighbor", "anoisesrc=r=48000:a=0.12"),
    COLOR_BARS(3, "smptehdbars=s=1280x720:r=30", "sine=f=1000:r=48000,volume=0.25"),
    FILM_GRAIN(4, "color=0x30302c:s=1280x720:r=30,noise=alls=40:allf=t+u,hue=s=0,eq=brightness='0.05*sin(t*31)':eval=frame,vignette=PI/3", null),
    GRADIENT(5, "gradients=s=1280x720:r=30:c0=0x2FCDB4:c1=0x8C78F0:c2=0xF0443E:n=3:speed=0.03", null),
    PLASMA(5, "gradients=s=1280x720:r=30:type=spiral:c0=0xF2B33D:c1=0xF0443E:c2=0x14151A:n=3:speed=0.05", null),
    PIXEL_WORLD(5, "life=s=160x90:r=12:mold=12:ratio=0.35:life_color=0x6AB04C:death_color=0x1C2A18:mold_color=0x2E4A22:seed=7,scale=1280:720:flags=neighbor,fps=30", null),
    FRACTAL(6, "mandelbrot=s=1280x720:r=30:end_pts=200:end_scale=0.002", null),
    GREEN_SCREEN(5, "color=0x00B140:s=1280x720:r=30", null),
    BLACK(3, "color=black:s=1280x720:r=30", null),
    WHITE(3, "color=white:s=1280x720:r=30", null);

    private final int seconds;
    private final String picture, sound;

    Stock(int seconds, String picture, String sound) {
        this.seconds = seconds;
        this.picture = picture;
        this.sound = sound;
    }

    /** Slow the first time; call it in the background. */
    public Path file(Path dataDir) throws IOException {
        Path folder = dataDir.resolve("stock"), file = folder.resolve(name().toLowerCase(java.util.Locale.ROOT) + ".mp4");
        if (Files.exists(file)) return file;
        Files.createDirectories(folder);
        List<Path> temporary = new ArrayList<>();
        Path partial = folder.resolve("partial.mp4");
        temporary.add(partial);
        try {
            List<String> args = new ArrayList<>(List.of("-nostdin", "-loglevel", "error", "-y"));
            if (picture == null) {
                for (int i = 0; i < seconds; i++) {
                    Path image = folder.resolve("number" + i + ".png");
                    temporary.add(image);
                    ImageIO.write(number(seconds - i), "png", image.toFile());
                }
                args.addAll(List.of("-framerate", "1", "-i", folder.resolve("number%d.png").toString()));
            } else {
                args.addAll(List.of("-f", "lavfi", "-i", picture));
            }
            if (sound != null) args.addAll(List.of("-f", "lavfi", "-i", sound, "-c:a", "aac", "-b:a", "128k"));
            args.addAll(List.of("-t", String.valueOf(seconds), "-r", "30", "-g", "15", "-pix_fmt", "yuv420p", "-c:v", "libx264", "-preset", "veryfast", "-crf", "26", "-maxrate", "12M", "-bufsize", "12M",
                    "-threads", "2", "-movflags", "+faststart", partial.toString()));
            FFmpeg.run(args, 120);
            Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            for (Path path : temporary) Files.deleteIfExists(path);
        }
        return file;
    }

    /** One picture of the old cinema countdown. */
    private static BufferedImage number(int value) {
        BufferedImage image = new BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0x14151A));
        g.fillRect(0, 0, 1280, 720);
        g.setColor(new Color(0x3A3E4E));
        g.setStroke(new BasicStroke(4));
        g.drawLine(0, 360, 1280, 360);
        g.drawLine(640, 0, 640, 720);
        g.setColor(new Color(0x2FCDB4));
        g.setStroke(new BasicStroke(10));
        g.drawOval(380, 100, 520, 520);
        g.drawOval(410, 130, 460, 460);
        TextLayout layout = new TextLayout(String.valueOf(value), new Font(Font.SANS_SERIF, Font.BOLD, 380), new FontRenderContext(null, true, true));
        var bounds = layout.getBounds();
        g.setColor(Color.WHITE);
        layout.draw(g, (float) (640 - bounds.getCenterX()), (float) (360 - bounds.getCenterY()));
        g.dispose();
        return image;
    }
}
