package dev.kartik.recorder;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Small helper to show messages in game from any thread. */
final class Msg {
    private Msg() {}

    /** Message above the hotbar. */
    static void overlay(String text) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player != null) {
                mc.player.displayClientMessage(Component.literal(text), true);
            }
        });
    }

    /** Message in chat. */
    static void chat(String text) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player != null) {
                mc.player.displayClientMessage(Component.literal(text), false);
            }
        });
    }
}
