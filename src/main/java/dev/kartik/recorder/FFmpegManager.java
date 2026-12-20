package dev.kartik.recorder;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Finds ffmpeg (or downloads it once on Windows) and picks the best encoder. */
final class FFmpegManager {
    private FFmpegManager() {}

    private static final String WIN_URL =
            "https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-win64-gpl.zip";

    private static volatile String exe;
    private static volatile boolean working;
    private static volatile String error;
    private static volatile String encoder = "libx264";
    private static volatile String audioDevice;

    static boolean ready() { return exe != null; }
    static boolean working() { return working; }
    static String error() { return error; }
    static String exe() { return exe; }
    static String encoder() { return encoder; }
    static String audioDevice() { return audioDevice; }
    static void useSoftwareEncoder() { encoder = "libx264"; }

    static synchronized void init() {
        if (working || exe != null) return;
        working = true;
        error = null;
        Thread t = new Thread(FFmpegManager::run, "KartikRecorder-FFmpeg");
        t.setDaemon(true);
        t.start();
    }

    private static void run() {
        try {
            Path dir = Config.workDir();
            boolean win = System.getProperty("os.name", "").toLowerCase().contains("win");
            Path local = dir.resolve(win ? "ffmpeg.exe" : "ffmpeg");

            if (Files.isRegularFile(local) && works(local.toString())) {
                exe = local.toString();
            } else if (works("ffmpeg")) {
                exe = "ffmpeg";
            } else if (win) {
                Msg.chat("\u00a7e[Kartik Recorder] Downloading FFmpeg (one time only, ~150 MB)...");
                download(dir, local);
                if (!works(local.toString())) throw new IOException("downloaded ffmpeg does not run");
                exe = local.toString();
            } else {
                throw new IOException("ffmpeg not found - install it (for example: sudo apt install ffmpeg) and restart the game");
            }

            chooseEncoder();
            findAudioDevice();
            System.out.println("[KartikRecorder] ffmpeg ready: " + exe + " encoder: " + encoder + " audio: " + audioDevice);
            Msg.chat("\u00a7a[Kartik Recorder] Ready! Press K in your world to record.");
            if (audioDevice == null && !Config.audioDevice.equalsIgnoreCase("none")) {
                Msg.chat("\u00a7e[Kartik Recorder] No system-sound device found, so videos will have no sound. "
                        + "Turn on \"Stereo Mix\" in Windows Sound settings (Recording tab), then restart the game.");
            }
        } catch (Exception e) {
            error = String.valueOf(e.getMessage());
            System.err.println("[KartikRecorder] FFmpeg setup failed: " + e);
        } finally {
            working = false;
        }
    }

    private static void download(Path dir, Path target) throws Exception {
        HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.ALWAYS)
                .connectTimeout(Duration.ofSeconds(30))
                .build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(WIN_URL)).GET().build();
        HttpResponse<InputStream> resp = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (resp.statusCode() != 200) {
            throw new IOException("FFmpeg download failed (HTTP " + resp.statusCode() + ")");
        }
        Path zip = dir.resolve("ffmpeg-download.zip");
        try (InputStream in = resp.body()) {
            Files.copy(in, zip, StandardCopyOption.REPLACE_EXISTING);
        }
        boolean found = false;
        try (ZipInputStream zin = new ZipInputStream(Files.newInputStream(zip))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                if (!e.isDirectory() && e.getName().endsWith("bin/ffmpeg.exe")) {
                    Files.copy(zin, target, StandardCopyOption.REPLACE_EXISTING);
                    found = true;
                    break;
                }
            }
        }
        Files.deleteIfExists(zip);
        if (!found) throw new IOException("ffmpeg.exe not found inside the download");
    }

    private static boolean works(String cmd) {
        try {
            Process p = new ProcessBuilder(cmd, "-version")
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            if (!p.waitFor(15, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return false;
            }
            return p.exitValue() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static void chooseEncoder() {
        String want = Config.encoder;
        if (!want.equalsIgnoreCase("auto")) {
            encoder = want;
            return;
        }
        for (String enc : List.of("h264_nvenc", "h264_amf", "h264_qsv")) {
            if (testEncoder(enc)) {
                encoder = enc;
                return;
            }
        }
        encoder = "libx264";
    }

    private static boolean testEncoder(String enc) {
        try {
            Process p = new ProcessBuilder(exe, "-hide_banner", "-loglevel", "error",
                    "-f", "lavfi", "-i", "color=c=black:s=640x360:d=0.2",
                    "-frames:v", "1", "-c:v", enc, "-f", "null", "-")
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            if (!p.waitFor(20, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return false;
            }
            return p.exitValue() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static void findAudioDevice() {
        String want = Config.audioDevice;
        if (want.equalsIgnoreCase("none")) {
            audioDevice = null;
            return;
        }
        if (!want.isBlank() && !want.equalsIgnoreCase("auto")) {
            audioDevice = want;
            return;
        }
        List<String> devices = listAudioDevices();
        try {
            Files.writeString(Config.workDir().resolve("audio-devices.txt"), String.join("\n", devices));
        } catch (IOException ignored) {
        }
        String[] prefer = {"stereo mix", "what u hear", "wave out", "virtual-audio-capturer",
                "loopback", "cable output", "vb-audio"};
        for (String key : prefer) {
            for (String d : devices) {
                if (d.toLowerCase().contains(key)) {
                    audioDevice = d;
                    return;
                }
            }
        }
        audioDevice = null;
    }

    private static List<String> listAudioDevices() {
        List<String> out = new ArrayList<>();
        try {
            Process p = new ProcessBuilder(exe, "-hide_banner", "-list_devices", "true", "-f", "dshow", "-i", "dummy")
                    .redirectErrorStream(true)
                    .start();
            String text = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            p.waitFor(15, TimeUnit.SECONDS);
            boolean inAudio = false;
            for (String line : text.split("\\R")) {
                if (line.contains("DirectShow audio devices")) { inAudio = true; continue; }
                if (line.contains("DirectShow video devices")) { inAudio = false; continue; }
                if (line.contains("Alternative name")) continue;
                int a = line.indexOf('"');
                int b = a < 0 ? -1 : line.indexOf('"', a + 1);
                if (a < 0 || b <= a) continue;
                boolean isAudio = line.contains("(audio)") || (inAudio && !line.contains("(video)"));
                if (isAudio) out.add(line.substring(a + 1, b));
            }
        } catch (Exception ignored) {
        }
        return out;
    }
}
