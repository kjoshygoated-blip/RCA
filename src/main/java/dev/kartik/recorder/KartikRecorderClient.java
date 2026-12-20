package dev.kartik.recorder;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import org.lwjgl.glfw.GLFW;

public class KartikRecorderClient implements ClientModInitializer {
    private boolean wasDown = false;

    @Override
    public void onInitializeClient() {
        Config.load();
        FFmpegManager.init(); // finds or downloads ffmpeg in the background
        Runtime.getRuntime().addShutdownHook(new Thread(Recorder::shutdown));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            long window = GLFW.glfwGetCurrentContext();
            if (window == 0L) return;

            boolean down = GLFW.glfwGetKey(window, GLFW.GLFW_KEY_K) == GLFW.GLFW_PRESS;
            boolean pressed = down && !wasDown;
            wasDown = down;

            // Only react in a world, and not while a menu or chat is open (so typing "k" is safe).
            if (pressed && client.player != null && client.screen == null) {
                Recorder.toggle();
            }
        });
    }
}
