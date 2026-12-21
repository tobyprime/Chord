package chord.client.mixin;

import chord.client.PlayState;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 演奏态内压制原版的全部鼠标键动作——三个鼠标键在演奏态内全部被 Chord 用作修饰键
 * （左=降八度/右=升八度/中=升半位）：
 * <ul>
 *   <li>左键：起手攻击 + 按住持续挖方块（continueAttack 的 leftClick 强制为 false）；</li>
 *   <li>右键：startUseItem 整体取消——不开箱子/门、不点世界 UI、不吃东西/放方块，
 *       也不触发副手物品（UseItemCallback 只覆盖物品使用，管不到方块/实体交互）；</li>
 *   <li>中键：选取方块。</li>
 * </ul>
 * 空闲态每个注入点只做一次布尔判断即返回。
 */
@Mixin(value = Minecraft.class, priority = 900)
abstract class MinecraftMixin {

    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void chord$suppressAttack(CallbackInfoReturnable<Boolean> cir) {
        if (PlayState.isPlaying()) {
            cir.setReturnValue(false);
        }
    }

    @ModifyVariable(method = "continueAttack", at = @At("HEAD"), argsOnly = true)
    private boolean chord$suppressContinueAttack(boolean leftClick) {
        return leftClick && !PlayState.isPlaying();
    }

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void chord$suppressUseItem(CallbackInfo ci) {
        if (PlayState.isPlaying()) {
            ci.cancel();
        }
    }

    @Inject(method = "pickBlockOrEntity", at = @At("HEAD"), cancellable = true)
    private void chord$suppressPickBlock(CallbackInfo ci) {
        if (PlayState.isPlaying()) {
            ci.cancel();
        }
    }
}
