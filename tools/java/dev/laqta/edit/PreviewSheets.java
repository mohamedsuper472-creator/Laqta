package dev.laqta.edit;

import dev.laqta.core.App;
import dev.laqta.core.FFmpeg;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Build tool: makes the small preview pictures of every effect, filter, transition, ready clip and template. Arguments: data folder, scene folder, output folder. */
public final class PreviewSheets {
    private static final int W = 160, H = 90, COLUMNS = 8;
    private static String a, b;
    private static Path out, work;

    interface Shot { BufferedImage make(int index, Path file) throws Exception; }

    private static Project.Clip clip(String path, double in, double length) {
        Project.Clip clip = new Project.Clip();
        clip.path = path;
        clip.in = in;
        clip.out = in + length;
        clip.sourceDuration = 12;
        clip.width = 1280;
        clip.height = 720;
        clip.audio = true;
        return clip;
    }

    private static BufferedImage picture(Project project, double time, Path file, int side) throws Exception {
        Render.picture(project, time, file, side);
        return ImageIO.read(file.toFile());
    }

    private static void jpeg(BufferedImage image, Path file, float quality) throws Exception {
        Files.createDirectories(file.getParent());
        var writer = ImageIO.getImageWritersByFormatName("jpg").next();
        try (var stream = ImageIO.createImageOutputStream(Files.newOutputStream(file))) {
            writer.setOutput(stream);
            var param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.write(null, new IIOImage(image, null, null), param);
        }
    }

    private static void sheet(String name, int count, Shot shot) throws Exception {
        BufferedImage sheet = new BufferedImage(W * COLUMNS, (count + COLUMNS - 1) / COLUMNS * H, BufferedImage.TYPE_INT_RGB);
        try (var pool = Executors.newFixedThreadPool(4)) {
            for (int i = 0; i < count; i++) {
                int index = i;
                pool.submit(() -> {
                    try {
                        BufferedImage image = shot.make(index, work.resolve(name + index + ".png"));
                        synchronized (sheet) {
                            var g = sheet.createGraphics();
                            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                            g.drawImage(image, index % COLUMNS * W, index / COLUMNS * H, W, H, null);
                            g.dispose();
                        }
                    } catch (Exception e) {
                        System.out.println(name + " " + index + ": " + e);
                    }
                });
            }
            pool.shutdown();
            pool.awaitTermination(5, TimeUnit.MINUTES);
        }
        jpeg(sheet, out.resolve(name + ".jpg"), 0.86f);
    }

    public static void main(String[] args) throws Exception {
        Path data = Path.of(args[0]);
        new App(data, data.resolve("tool.json")) {
            public boolean inGame() { return false; }
            public String systemLanguage() { return "en"; }
            public String keyName(String action) { return ""; }
            public void toast(String title, String detail) {}
            public void onWindowThread(Runnable task) { task.run(); }
            public long window() { return 0; }
            public void openPath(Path path) {}
            public InputStream gameSound(String path) { return null; }
        };
        App.get().config.language = "en";
        FFmpeg.ensure();
        a = args[1] + "/a.mp4";
        b = args[1] + "/b.mp4";
        work = Files.createDirectories(Path.of(args[1], "work"));
        out = Path.of(args[2]);
        sheet("effects", Effect.values().length, (i, file) -> {
            Project project = new Project();
            Project.Clip clip = clip(a, 0, 3);
            clip.effect = Effect.values()[i];
            project.clips.add(clip);
            // Movements are caught away from their resting place.
            return picture(project, 0.92, file, 180);
        });
        sheet("looks", Look.values().length, (i, file) -> {
            Project project = new Project();
            Project.Clip clip = clip(a, 0, 3);
            clip.look = Look.values()[i];
            project.clips.add(clip);
            return picture(project, 0.5, file, 180);
        });
        sheet("transitions", Transition.values().length, (i, file) -> {
            Project project = new Project();
            Project.Clip clip = clip(a, 0, 2);
            clip.transition = Transition.values()[i];
            clip.transitionTime = 1;
            project.clips.add(clip);
            project.clips.add(clip(b, 0, 2));
            // A picture taken from the middle would shorten the transition, so the whole is made.
            Path video = work.resolve("transition" + i + ".mp4");
            Files.deleteIfExists(video);
            Render.export(project, video, 180, 30, 1, "libx264", done -> { }, running -> { });
            FFmpeg.run(List.of("-nostdin", "-loglevel", "error", "-y", "-ss", "2.4", "-i", video.toString(), "-frames:v", "1", file.toString()), 60);
            return ImageIO.read(file.toFile());
        });
        sheet("stock", Stock.values().length, (i, file) -> {
            Path video;
            synchronized (Stock.class) {
                video = Stock.values()[i].file(data);
            }
            FFmpeg.run(List.of("-nostdin", "-loglevel", "error", "-y", "-ss", "1.5", "-i", video.toString(), "-frames:v", "1", "-vf", "scale=320:180", file.toString()), 60);
            return ImageIO.read(file.toFile());
        });
        if (args.length > 3) System.exit(0);
        for (Template template : Template.values()) {
            Project project = template.build(List.of(clip(a, 0, 12), clip(b, 0, 12), clip(a, 4, 8)));
            double at = switch (template) {
                case SLOW_MOMENT -> project.duration() - 1.2;
                case HORROR, CALM, EPIC -> 1.9;
                default -> 0.75;
            };
            BufferedImage image = picture(project, at, work.resolve(template.id() + ".png"), template.aspect == Project.Aspect.TALL ? 220 : 190);
            BufferedImage plain = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
            plain.createGraphics().drawImage(image, 0, 0, null);
            jpeg(plain, out.resolve("templates").resolve(template.id() + ".jpg"), 0.86f);
        }
        System.exit(0);
    }
}
