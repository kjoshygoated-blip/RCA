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

/**
 * Records the Minecraft window (and system sound) by running ffmpeg, and stops it cleanly.
 * Output: KartikRecording_<time>.mp4 (video + sound) and KartikRecording_<time>.wav (sound only).
 */
final class Recorder {
    private Recorder() {}

    private record Region(int x, int y, int w, int h) {}

    private static volatile Process process;
    private static volatile Path currentMp4;
    private static volatile Path currentWav;
    private static volatile boolean currentHasAudio;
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
            String base = "KartikRecording_"
                    + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"));
            Path dir = Config.outputDir();
            Path mp4 = dir.resolve(base + ".mp4");
            Path wav = dir.resolve(base + ".wav");

            String enc = FFmpegManager.encoder();
            String audio = FFmpegManager.audioDevice();

            // Try the best setup first, then fall back step by step.
            List<String[]> tries = new ArrayList<>();
            tries.add(new String[]{enc, audio});
            if (!enc.equals("libx264")) tries.add(new String[]{"libx264", audio});
            if (audio != null) {
                tries.add(new String[]{enc, null});
                if (!enc.equals("libx264")) tries.add(new String[]{"libx264", null});
            }

            Process p = null;
            String usedEnc = null;
            String usedAudio = null;
            for (String[] t : tries) {
                p = launch(region, mp4, wav, t[0], t[1]);
                if (p != null) {
                    usedEnc = t[0];
                    usedAudio = t[1];
                    break;
                }
            }

            if (p == null) {
                Msg.chat("\u00a7c[Kartik Recorder] Could not start recording. See kartik-recorder/last-recording.log in your instance folder.");
                return;
            }
            if (!usedEnc.equals(enc)) FFmpegManager.useSoftwareEncoder();

            process = p;
            currentMp4 = mp4;
            currentWav = wav;
            currentHasAudio = usedAudio != null;
            recording = true;

            if (audio != null && usedAudio == null) {
                Msg.chat("\u00a7e[Kartik Recorder] The sound device would not start, so this recording has no sound.");
            }
            Msg.overlay(usedAudio != null
                    ? "\u00a7c\u25cf Recording with sound... \u00a7fpress K to stop"
                    : "\u00a7c\u25cf Recording (no sound)... \u00a7fpress K to stop");
        } catch (Exception e) {
            Msg.chat("\u00a7c[Kartik Recorder] Error: " + e.getMessage());
        }
    }

    /** Starts ffmpeg; returns null if it died right away. */
    private static Process launch(Region r, Path mp4, Path wav, String encoder, String audio) throws Exception {
        List<String> cmd = new ArrayList<>();
        cmd.add(FFmpegManager.exe());
        cmd.addAll(List.of("-y", "-hide_banner",
                "-thread_queue_size", "1024",
                "-f", "gdigrab",
                "-framerate", String.valueOf(Config.fps),
                "-draw_mouse", "0",
                "-offset_x", String.valueOf(r.x()),
                "-offset_y", String.valueOf(r.y()),
                "-video_size", r.w() + "x" + r.h(),
                "-i", "desktop"));

        if (audio != null) {
            cmd.addAll(List.of("-thread_queue_size", "1024", "-f", "dshow", "-i", "audio=" + audio));
            // Output 1: video + sound
            cmd.addAll(List.of("-map", "0:v", "-map", "1:a"));
            cmd.addAll(encoderArgs(encoder));
            cmd.addAll(List.of("-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "192k",
                    "-af", "aresample=async=1", "-movflags", "+faststart", mp4.toString()));
            // Output 2: sound only
            cmd.addAll(List.of("-map", "1:a", "-c:a", "pcm_s16le", "-af", "aresample=async=1", wav.toString()));
        } else {
            cmd.addAll(encoderArgs(encoder));
            cmd.addAll(List.of("-pix_fmt", "yuv420p", "-movflags", "+faststart", mp4.toString()));
        }

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.environment().put("__COMPAT_LAYER", "HIGHDPIAWARE"); // correct capture size on scaled displays
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.to(Config.workDir().resolve("last-recording.log").toFile()));
        Process p = pb.start();

        if (p.waitFor(1500, TimeUnit.MILLISECONDS)) {
            Files.deleteIfExists(mp4);
            Files.deleteIfExists(wav);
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
                Path mp4 = currentMp4;
                Path wav = currentWav;
                boolean hadAudio = currentHasAudio;
                finish();
                recording = false;
                if (mp4 != null && Files.exists(mp4) && Files.size(mp4) > 0) {
                    Msg.overlay("\u00a7a\u2713 Recording saved!");
                    String where = " \u00a77(in " + mp4.getParent().getFileName() + ")";
                    Msg.chat("\u00a7a[Kartik Recorder] Saved video: \u00a7f" + mp4.getFileName() + where);
                    if (hadAudio && wav != null && Files.exists(wav) && Files.size(wav) > 0) {
                        Msg.chat("\u00a7a[Kartik Recorder] Saved sound: \u00a7f" + wav.getFileName());
                    }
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

    /** Tells ffmpeg to quit ("q") so the mp4 and wav are finished properly. */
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
