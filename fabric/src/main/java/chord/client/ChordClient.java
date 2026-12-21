package chord.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;


import java.util.List;

/**
 * Chord 客户端入口。
 *
 * <p>0.7.0 起演奏输入完全自管：物理键、半音、显示名、功能键（自动演奏/踏板/高低八度锁）
 * 全部在「演奏配置」页（默认 J 打开）配置，存 chord.json，按 GLFW 键码在演奏态内
 * 直接匹配——不再注册原版按键设置条目（唯一保留的是打开配置页的 J 本身）。
 * 演奏态内按键在分发源头被拦截消费，天然不与其他 Mod 的绑定冲突。
 */
public final class ChordClient implements ClientModInitializer {

    /** 当前配置（演奏配置页可改写并热应用）。 */
    static ChordConfig config;

    /** 演奏配置页入口键（默认 J；唯一保留的原版按键设置条目）。 */
    public static KeyMapping configKey;

    public static final KeyMapping.Category CHORD_CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("chord", "instrument"));

    @Override
    public void onInitializeClient() {
        ChordPayloads.init();

        config = ChordConfig.load();
        applyInputConfig();
        // 实时 MIDI 不在启动时初始化：首次进入演奏态或打开 MIDI 中心时才懒加载并扫描设备
        //（PlayState.tick → MidiInput.setActive），空闲时暂停轮询

        // 演奏配置页入口（默认 J，任意时刻可开；正在演奏时打开会照常松开按住的音）
        configKey = McCompat.registerKeyMapping(new KeyMapping(
                "key.chord.config",
                McCompat.keyboardType(),
                keyCodeOf(null, "key.keyboard.j"),
                CHORD_CATEGORY));
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK
                .register(client -> {
                    while (configKey.consumeClick()) {
                        McCompat.setScreen(client, new ChordConfigScreen(config));
                    }
                });

        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(PlayState::tick);

        // 右键举起：手持 Chord 乐器时接管使用键（阻止山羊角原生吹奏）；
        // 演奏态内（含钢琴等世界乐器）右键是「升八度」修饰键，一律阻止使用；
        // 蹲下+右键放行原版交互：手持乐器时仍可放置 CraftEngine 家具等（不被举起顶掉）。
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (hand != InteractionHand.MAIN_HAND) {
                return InteractionResult.PASS;
            }
            if (PlayState.isPlaying()) {
                return InteractionResult.FAIL;
            }
            // 蹲下即演奏态退出条件（PlayState.tick），走到这里必然已不在演奏态；
            // 放行让手持乐器时仍能正常放置方块/家具、与方块交互
            if (player.isShiftKeyDown()) {
                return InteractionResult.PASS;
            }
            if (!PlayState.isInstrument(player.getItemInHand(hand))) {
                return InteractionResult.PASS;
            }
            boolean entered = PlayState.tryEnter(Minecraft.getInstance());
            return entered ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        });

        ChordHud.init();
    }

    /** 把 chord.json 的输入配置应用到演奏态（启动与配置页保存共用）。 */
    static void applyInputConfig() {
        PlayState.initSlots(config.slots);
        PlayState.setAutoKey(keyCodeOf(config.autoKey, "key.keyboard.g"));
        PlayState.setPedalKey(keyCodeOf(config.pedalKey, "key.keyboard.k"));
        PlayState.setLatchKeys(keyCodeOf(config.latchHighKey, "key.keyboard.i"),
                keyCodeOf(config.latchLowKey, "key.keyboard.u"));
    }

    /** 演奏配置页保存：写入 chord.json 并立即生效（正在演奏先退出演奏态）。 */
    static void applyConfig(List<ChordConfig.Slot> slots, String autoKey, String pedalKey,
                            String latchHighKey, String latchLowKey) {
        config.slots = slots;
        config.autoKey = autoKey;
        config.pedalKey = pedalKey;
        config.latchHighKey = latchHighKey;
        config.latchLowKey = latchLowKey;
        config.save();
        if (PlayState.isPlaying()) {
            PlayState.exit();
        }
        applyInputConfig();
    }

    /**
     * 键名（"key.keyboard.z"）→ 键码；空/非法回落 defaultName；显式解绑
     * （{@link ChordConfig#UNBOUND}）→ InputConstants.UNKNOWN（不匹配任何按键）。
     * 一律运行时解析：26.3 起键码整体重编号（弃 GLFW），KEY_* 常量内联会跨版本错位。
     * chord.json 里的坏键名不能打崩启动：解析失败一律回落默认键。
     */
    static int keyCodeOf(String keyName, String defaultName) {
        if (ChordConfig.isUnbound(keyName)) {
            return InputConstants.UNKNOWN.getValue();
        }
        if (keyName != null && !keyName.isBlank()) {
            try {
                return keyCode(keyName);
            } catch (RuntimeException e) {
                // 非法键名：回落默认
            }
        }
        return keyCode(defaultName);
    }

    /** 键名 → 键码（非法名抛异常，调用方兜底）。 */
    static int keyCode(String name) {
        InputConstants.Key key = InputConstants.getKey(name);
        if (key.getType() != McCompat.keyboardType()) {
            // scancode.* / key.mouse.* 的数值不在键盘键码空间里，按非法键名处理
            throw new IllegalArgumentException("非键盘键: " + name);
        }
        int value = key.getValue();
        if (value == InputConstants.UNKNOWN.getValue()) {
            throw new IllegalArgumentException("未知键名: " + name);
        }
        return value;
    }
}
