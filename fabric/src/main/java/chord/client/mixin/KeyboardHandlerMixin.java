package chord.client.mixin;

import chord.client.PlayState;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 演奏态内，音级键的键盘事件在分发源头被消费：
 * 不进入原版 KeyMapping 处理，也不会触发其他 Mod 注册在同一物理键上的绑定
 * （问题二：避免我们的快捷键触发别的 Mod）。
 *
 * <p>显式优先级 900（早于默认 1000 的其他 Mod 注入）：演奏态由 Chord 先行接管；
 * 空闲态一次布尔判断立即返回，不碰任何其他状态。只处理游戏主窗口的事件。
 */
@Mixin(value = KeyboardHandler.class, priority = 900)
abstract class KeyboardHandlerMixin {

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void chord$interceptNoteKeys(long window, int action, KeyEvent event, CallbackInfo ci) {
        if (!PlayState.isPlaying() || window != Minecraft.getInstance().getWindow().handle()) {
            return;
        }
        if (PlayState.handleKeyEvent(action, event)) {
            ci.cancel();
        }
    }
}
