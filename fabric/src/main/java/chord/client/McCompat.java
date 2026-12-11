package chord.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * 跨 MC 版本的轻量兼容层（26.x 共享实现；1.21.11 在版本目录有直连 overlay）。
 *
 * <p>当前界面在 26.1.x 是 {@code Minecraft.screen} 字段 + {@code Minecraft.setScreen}，
 * 26.2 起迁到 {@code Gui.screen()} / {@code Gui.setScreen}。26.x 无混淆、名字稳定，
 * 这里在类初始化时按名字探测一次并缓存 {@link MethodHandle}——同一份字节码即可跨
 * 26.1.2 / 26.2 / 26.3 运行（allinone jar 的 chord.v26 套件依赖这一点）。
 */
public final class McCompat {

    /** (Minecraft) → Screen */
    private static final MethodHandle GET_SCREEN;
    /** (Minecraft, Screen) → void */
    private static final MethodHandle SET_SCREEN;

    static {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        MethodHandle get;
        MethodHandle set;
        try {
            // 26.2+：界面归 Gui 管
            MethodHandle gui = lookup.findGetter(Minecraft.class, "gui", Gui.class);
            get = MethodHandles.filterReturnValue(gui,
                    lookup.findVirtual(Gui.class, "screen", MethodType.methodType(Screen.class)));
            set = MethodHandles.filterArguments(
                    lookup.findVirtual(Gui.class, "setScreen", MethodType.methodType(void.class, Screen.class)),
                    0, gui);
        } catch (ReflectiveOperationException modern) {
            try {
                // 26.1.x：界面仍在 Minecraft 上
                get = lookup.findGetter(Minecraft.class, "screen", Screen.class);
                set = lookup.findVirtual(Minecraft.class, "setScreen",
                        MethodType.methodType(void.class, Screen.class));
            } catch (ReflectiveOperationException legacy) {
                legacy.addSuppressed(modern);
                throw new ExceptionInInitializerError(legacy);
            }
        }
        GET_SCREEN = get;
        SET_SCREEN = set;
    }

    private McCompat() {}

    /** 当前打开的界面（null = 无界面，游戏画面）。 */
    public static Screen currentScreen(Minecraft mc) {
        try {
            return (Screen) GET_SCREEN.invokeExact(mc);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /**
     * 打开界面（null = 关闭）。不同于 setScreenAndShow：不在按键回调/tick 内嵌套同步
     * renderFrame，界面在下一帧正常渲染。
     */
    public static void setScreen(Minecraft mc, Screen screen) {
        try {
            SET_SCREEN.invokeExact(mc, screen);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /**
     * 键盘输入类型：26.3 起 InputConstants.Type.KEYSYM 改名 KEYBOARD（枚举值等价）。
     * 按名称探测让同一份字节码跨 26.x 运行（allinone jar 不需要 26.3 overlay）。
     */
    static InputConstants.Type keyboardType() {
        try {
            return InputConstants.Type.valueOf("KEYBOARD");
        } catch (IllegalArgumentException e) {
            return InputConstants.Type.valueOf("KEYSYM");
        }
    }

    static KeyMapping registerKeyMapping(KeyMapping mapping) {
        return KeyMappingHelper.registerKeyMapping(mapping);
    }

    static void registerPayloadTypes() {
        PayloadTypeRegistry.serverboundPlay().register(ChordPayloads.ChordNotePayload.TYPE, ChordPayloads.ChordNotePayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ChordPayloads.ChordAutoPayload.TYPE, ChordPayloads.ChordAutoPayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ChordPayloads.ChordPedalPayload.TYPE, ChordPayloads.ChordPedalPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ChordPayloads.ChordSyncPayload.TYPE, ChordPayloads.ChordSyncPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ChordPayloads.ChordPolyPayload.TYPE, ChordPayloads.ChordPolyPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ChordPayloads.ChordEnterPayload.TYPE, ChordPayloads.ChordEnterPayload.CODEC);
    }

    /** 本地聊天栏提示（不发往服务器）。 */
    static void showChatMessage(Minecraft mc, Component message) {
        if (mc.player != null) {
            mc.player.sendSystemMessage(message);
        }
    }

    private static RuntimeException rethrow(Throwable t) {
        if (t instanceof RuntimeException re) {
            return re;
        }
        if (t instanceof Error err) {
            throw err;
        }
        return new IllegalStateException(t);
    }
}
