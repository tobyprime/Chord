package chord.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 每个 MC 版本各跑一遍：26.1.x 走 Minecraft.screen 回退、26.2+ 走 Gui.screen()，
 * 1.21.11 为直连 overlay。类初始化（MethodHandle 探测）在任一版本上都不能失败。
 */
class McCompatTest {

    @Test
    void screenAccessorsResolveOnThisVersion() {
        assertDoesNotThrow(() -> Class.forName("chord.client.McCompat", true, McCompatTest.class.getClassLoader()));
        // 句柄确实绑定到真实成员：对 null 实例调用应得到 NPE，而不是初始化/签名错误
        assertThrows(NullPointerException.class, () -> McCompat.currentScreen(null));
        assertThrows(NullPointerException.class, () -> McCompat.setScreen(null, null));
    }
}
