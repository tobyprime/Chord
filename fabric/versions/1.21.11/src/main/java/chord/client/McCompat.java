package chord.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 跨 MC 版本的轻量兼容层——1.21.11 overlay：混淆时代运行时是 intermediary 名，
 * 不能按 mojmap 名反射，一律直接引用（由 remapJar 重映射）。
 * 26.x 的共享实现见 fabric/src/main/java/chord/client/McCompat.java。
 */
public final class McCompat {

    private McCompat() {}

    /** 当前打开的界面（null = 无界面，游戏画面）。 */
    public static Screen currentScreen(Minecraft mc) {
        return mc.screen;
    }

    /** 打开界面（null = 关闭）；不嵌套同步 renderFrame。 */
    public static void setScreen(Minecraft mc, Screen screen) {
        mc.setScreen(screen);
    }

    static InputConstants.Type keyboardType() {
        return InputConstants.Type.KEYSYM;
    }

    static KeyMapping registerKeyMapping(KeyMapping mapping) {
        return KeyBindingHelper.registerKeyBinding(mapping);
    }

    static void registerPayloadTypes() {
        PayloadTypeRegistry.playC2S().register(ChordPayloads.ChordNotePayload.TYPE, ChordPayloads.ChordNotePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ChordPayloads.ChordAutoPayload.TYPE, ChordPayloads.ChordAutoPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ChordPayloads.ChordPedalPayload.TYPE, ChordPayloads.ChordPedalPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ChordPayloads.ChordSyncPayload.TYPE, ChordPayloads.ChordSyncPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ChordPayloads.ChordPolyPayload.TYPE, ChordPayloads.ChordPolyPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ChordPayloads.ChordEnterPayload.TYPE, ChordPayloads.ChordEnterPayload.CODEC);
    }

    /** 本地聊天栏提示（不发往服务器）。 */
    static void showChatMessage(Minecraft mc, Component message) {
        if (mc.player != null) {
            mc.player.displayClientMessage(message, false);
        }
    }
}
