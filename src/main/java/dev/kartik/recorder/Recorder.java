package dev.kartik.recorder;

import org.lwjgl.glfw.GLFW;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Records the Minecraft window by running ffmpeg (gdigrab) and stops it cleanly. */
final class Recorder {
    private Recorder() {}

    private record Region(int x, int y, int w, int h) {}

    private static volatile Process process;
    private static volatile Path currentFile;
    private static volatile boolean recording;
    private static volatile boolean busy;

    /** Called on the game's main thread when K is pressed. */
    static void toggle() {
        if (busy) return;
        if (recording) {
            stopAsync();
        } else {
            startAsync();
        }
    }

    private static void startAsync() {
        if (!FFmpegManager.ready()) {
            if (FFmpegManager.working()) {
                Msg.overlay("\u00a7eFFmpeg is still downloading (first time only). Try K again in a minute.");
            } else {
                String err = FFmpegManager.error();
                Msg.chat("\u00a7c[Kartik Recorder] FFmpeg is not ready" + (err == null ? "" : ": " + err) + ". Retrying download...");
                FFmpegManager.init();
            }
            return;
        }

        // Window position/size must be read on the main (render) thread.
        long window = GLFW.glfwGetCurrentContext();
        int[] x = new int[1], y = new int[1], w = new int[1], h = new int[1];
        GLFW.glfwGetWindowPos(window, x, y);
        GLFW.glfwGetFramebufferSize(window, w, h);
        Region region = new Region(x[0], y[0], w[0] & ~1, h[0] & ~1); // x264 needs even sizes

        busy = true;
        Thread t = new Thread(() -> {
            try {
                doStart(region);
            } finally {
                busy = false;
            }
        }, "KartikRecorder-Start");
        t.setDaemon(true);
        t.start();
    }

    private static void doStart(Region region) {
        try {
            Path out = Config.outputDir().resolve("KartikRecording_"
                    + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + ".mp4");

            Process p = launch(region, out, FFmpegManager.encoder());
            if (p == null && !FFmpegManager.encoder().equals("libx264")) {
                // GPU encoder failed - fall back to the CPU encoder.
                FFmpegManager.useSoftwareEncoder();
                p = launch(region, out, "libx264");
            }
            if (p == null) {
                Msg.chat("\u00a7c[Kartik Recorder] Could not start recording. See kartik-recorder/last-recording.log in your instance folder.");
                return;
            }
            process = p;
            currentFile = out;
            recording = true;
            Msg.overlay("\u00a7c\u25cf Recording... \u00a7fpress K to stop");
        } catch (Exception e) {
            Msg.chat("\u00a7c[Kartik Recorder] Error: " + e.getMessage());
        }
    }

    /** Starts ffmpeg; returns null if it died right away. */
    private static Process launch(Region r, Path out, String encoder) throws Exception {
        List<String> cmd = new ArrayList<>();
        cmd.add(FFmpegManager.exe());
        cmd.addAll(List.of("-y", "-hide_banner",
                "-f", "gdigrab",
                "-framerate", String.valueOf(Config.fps),
                "-draw_mouse", "0",
                "-offset_x", String.valueOf(r.x()),
                "-offset_y", String.valueOf(r.y()),
                "-video_size", r.w() + "x" + r.h(),
                "-i", "desktop"));
        cmd.addAll(encoderArgs(encoder));
        cmd.addAll(List.of("-pix_fmt", "yuv420p", "-movflags", "+faststart", out.toString()));

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.environment().put("__COMPAT_LAYER", "HIGHDPIAWARE"); // correct capture size on scaled displays
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.to(Config.workDir().resolve("last-recording.log").toFile()));
        Process p = pb.start();

        if (p.waitFor(1500, TimeUnit.MILLISECONDS)) {
            return null; // exited immediately = failed
        }
        return p;
    }

    private static List<String> encoderArgs(String enc) {
        int q = Config.quality;
        return switch (enc) {
            case "h264_nvenc" -> List.of("-c:v", "h264_nvenc", "-preset", "p5", "-rc", "vbr", "-cq", String.valueOf(q), "-b:v", "0");
            case "h264_amf" -> List.of("-c:v", "h264_amf", "-quality", "quality", "-rc", "cqp",
                    "-qp_i", String.valueOf(q), "-qp_p", String.valueOf(q));
            case "h264_qsv" -> List.of("-c:v", "h264_qsv", "-global_quality", String.valueOf(q), "-preset", "medium");
            default -> List.of("-c:v", "libx264", "-preset", "veryfast", "-crf", String.valueOf(q));
        };
    }

    private static void stopAsync() {
        busy = true;
        Msg.overlay("\u00a7eSaving video...");
        Thread t = new Thread(() -> {
            try {
                Path file = currentFile;
                finish();
                recording = false;
                if (file != null && Files.exists(file) && Files.size(file) > 0) {
                    Msg.overlay("\u00a7a\u2713 Recording saved!");
                    Msg.chat("\u00a7a[Kartik Recorder] Saved: \u00a7f" + file.getFileName()
                            + " \u00a77(in " + file.getParent().getFileName() + ")");
                } else {
                    Msg.chat("\u00a7c[Kartik Recorder] The video was not saved. See kartik-recorder/last-recording.log in your instance folder.");
                }
            } catch (Exception e) {
                recording = false;
                Msg.chat("\u00a7c[Kartik Recorder] Error while saving: " + e.getMessage());
            } finally {
                busy = false;
            }
        }, "KartikRecorder-Stop");
        t.setDaemon(true);
        t.start();
    }

    /** Tells ffmpeg to quit ("q") so the mp4 is finished properly. */
    private static void finish() throws Exception {
        Process p = process;
        process = null;
        if (p == null) return;
        try (OutputStream in = p.getOutputStream()) {
            in.write('q');
            in.flush();
        } catch (Exception ignored) {
        }
        if (!p.waitFor(30, TimeUnit.SECONDS)) {
            p.destroyForcibly();
        }
    }

    /** Called when the game closes while still recording. */
    static void shutdown() {
        try {
            if (recording) finish();
        } catch (Exception ignored) {
        }
    }
}
