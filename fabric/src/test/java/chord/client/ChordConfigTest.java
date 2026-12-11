package chord.client;

import com.mojang.blaze3d.platform.InputConstants;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChordConfigTest {

    @Test
    void explicitlyUnboundFunctionKeySurvivesSaveAndReload() {
        ChordConfig config = ChordConfig.defaults();
        config.autoKey = ChordConfig.UNBOUND;    // 配置页 Delete
        config.latchLowKey = ChordConfig.UNBOUND;

        ChordConfig reloaded = ChordConfig.fromJson(config.toJson());

        assertEquals(ChordConfig.UNBOUND, reloaded.autoKey, "迁移不得把显式解绑写回默认键");
        assertEquals(ChordConfig.UNBOUND, reloaded.latchLowKey);
        assertEquals("key.keyboard.k", reloaded.pedalKey);
        assertEquals("key.keyboard.i", reloaded.latchHighKey);
    }

    @Test
    void unboundKeyResolvesToNoKeyInsteadOfDefault() {
        int unknown = InputConstants.UNKNOWN.getValue();
        assertEquals(unknown, ChordClient.keyCodeOf(ChordConfig.UNBOUND, "key.keyboard.g"));
        int g = InputConstants.getKey("key.keyboard.g").getValue();
        assertEquals(g, ChordClient.keyCodeOf(null, "key.keyboard.g"));
        assertEquals(g, ChordClient.keyCodeOf("", "key.keyboard.g"));
    }

    @Test
    void malformedKeyNameFallsBackToDefaultInsteadOfCrashing() {
        int g = InputConstants.getKey("key.keyboard.g").getValue();
        assertEquals(g, ChordClient.keyCodeOf("key.keyboard.no_such_key", "key.keyboard.g"));
        assertEquals(g, ChordClient.keyCodeOf("garbage", "key.keyboard.g"));
        // scancode / 鼠标键的数值不在键盘键码空间里：按非法处理，不能误劫持同数值的普通键
        assertEquals(g, ChordClient.keyCodeOf("scancode.65", "key.keyboard.g"));
        assertEquals(g, ChordClient.keyCodeOf("key.mouse.left", "key.keyboard.g"));
    }

    @Test
    void missingOrBlankFunctionKeysStillMigrateToDefaults() {
        ChordConfig legacy = ChordConfig.fromJson("{\"auto_key\": \"\", \"slots\": []}");
        assertEquals("key.keyboard.g", legacy.autoKey);
        assertEquals("key.keyboard.k", legacy.pedalKey);
        assertEquals(ChordConfig.MAX_SLOTS, legacy.slots.size());
        assertEquals("key.keyboard.z", legacy.slots.get(0).key);
    }

    @Test
    void nullFunctionKeyIsWrittenAsDefault() {
        ChordConfig config = ChordConfig.defaults();
        config.pedalKey = null;
        assertEquals("key.keyboard.k", ChordConfig.fromJson(config.toJson()).pedalKey);
    }

    @Test
    void restoreDefaultsResetsKeysSemitonesAndLabels() {
        List<ChordConfig.Slot> slots = new ArrayList<>();
        String[] labels = new String[ChordConfig.MAX_SLOTS];
        for (int i = 0; i < ChordConfig.MAX_SLOTS; i++) {
            ChordConfig.Slot slot = new ChordConfig.Slot();
            slot.key = "key.keyboard.f" + (i % 12 + 1);
            slot.semitone = 30;
            slot.label = "自定义" + i;
            slots.add(slot);
            labels[i] = slot.label;
        }

        ChordConfig.resetSlotsToDefaults(slots, labels);

        ChordConfig def = ChordConfig.defaults();
        for (int i = 0; i < ChordConfig.MAX_SLOTS; i++) {
            assertEquals(def.slots.get(i).key, slots.get(i).key);
            assertEquals(def.slots.get(i).semitone, slots.get(i).semitone);
            assertNull(slots.get(i).label);
            assertEquals("", labels[i], "配置页输入框内容同样清空");
        }
    }

    @Test
    void shortKeyNameHandlesUnbound() {
        assertEquals("K", ChordConfig.shortKeyName("key.keyboard.k"));
        assertEquals("—", ChordConfig.shortKeyName(ChordConfig.UNBOUND));
        assertTrue(ChordConfig.isUnbound(ChordConfig.UNBOUND));
    }
}
