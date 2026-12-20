package dev.kartik.recorder;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Settings file: <instance folder>/config/kartik-recorder.properties */
final class Config {
    private Config() {}

    static int fps = 60;
    static int quality = 17;          // lower = better quality / bigger file (CRF / CQ)
    static String encoder = "auto";   // auto, libx264, h264_nvenc, h264_amf, h264_qsv
    static String outputFolder = "";  // empty = the instance folder itself
    static String audioDevice = "auto"; // auto, none, or the exact Windows recording device name

    static Path gameDir() {
        return FabricLoader.getInstance().getGameDir();
    }

    /** Folder for ffmpeg and the log. */
    static Path workDir() throws IOException {
        Path dir = gameDir().resolve("kartik-recorder");
        Files.createDirectories(dir);
        return dir;
    }

    static Path outputDir() throws IOException {
        Path dir = outputFolder.isBlank() ? gameDir() : gameDir().resolve(outputFolder);
        Files.createDirectories(dir);
        return dir;
    }

    static void load() {
        try {
            Path file = FabricLoader.getInstance().getConfigDir().resolve("kartik-recorder.properties");
            Properties p = new Properties();
            if (Files.exists(file)) {
                try (InputStream in = Files.newInputStream(file)) {
                    p.load(in);
                }
            }
            fps = clamp(parse(p.getProperty("fps"), 60), 10, 120);
            quality = clamp(parse(p.getProperty("quality"), 17), 10, 35);
            encoder = p.getProperty("encoder", "auto").trim();
            outputFolder = p.getProperty("output_folder", "").trim();
            audioDevice = p.getProperty("audio_device", "auto").trim();

            p.setProperty("fps", String.valueOf(fps));
            p.setProperty("quality", String.valueOf(quality));
            p.setProperty("encoder", encoder);
            p.setProperty("output_folder", outputFolder);
            p.setProperty("audio_device", audioDevice);
            Files.createDirectories(file.getParent());
            try (OutputStream out = Files.newOutputStream(file)) {
                p.store(out, "Kartik Recorder - fps, quality (lower=better, 10-35), encoder (auto/libx264/h264_nvenc/h264_amf/h264_qsv), output_folder (empty = instance folder), audio_device (auto/none/exact device name)");
            }
        } catch (Exception e) {
            System.err.println("[KartikRecorder] Could not load config: " + e);
        }
    }

    private static int parse(String s, int def) {
        try {
            return s == null ? def : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
