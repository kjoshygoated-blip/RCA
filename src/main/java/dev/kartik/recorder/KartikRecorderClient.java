package dev.kartik.recorder;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

public class KartikRecorderClient implements ClientModInitializer {
    private static KeyMapping recordKey;

    @Override
    public void onInitializeClient() {
        Config.load();
        FFmpegManager.init(); // finds or downloads ffmpeg in the background
        Runtime.getRuntime().addShutdownHook(new Thread(Recorder::shutdown));

        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("kartik-recorder", "main"));

        recordKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.kartik-recorder.record", InputConstants.KEY_K, category));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            // consumeClick() is true once per press, and not while a menu or chat is open.
            while (recordKey.consumeClick()) {
                if (client.player != null) {
                    Recorder.toggle();
                }
            }
        });
    }
}
