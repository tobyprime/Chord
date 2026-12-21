package chord.protocol;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SyncPayloadTest {

    private static InstrumentDef piano() {
        return new InstrumentDef(1, "piano", "钢琴", -39, 48, true, true, List.of());
    }

    @Test
    void roundTripsMatchingVersion() throws IOException {
        SyncPayload original = new SyncPayload(ChordChannels.PROTOCOL_VERSION, List.of(piano()));
        SyncPayload decoded = SyncPayload.fromBytes(original.toBytes());
        assertTrue(decoded.isCompatible());
        assertEquals(1, decoded.instruments.size());
        assertNotNull(decoded.byKey("piano"));
    }

    @Test
    void newerServerVersionIsSkippedWholeInsteadOfFailing() throws IOException {
        // 模拟未来服务端：版本号 +1，且后续字节已是本端看不懂的格式
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bos)) {
            out.writeShort(ChordChannels.PROTOCOL_VERSION + 1);
            out.writeInt(0xDEADBEEF);
            out.writeUTF("未来格式的任意内容");
            out.writeByte(250);
        }
        byte[] bytes = bos.toByteArray();
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        SyncPayload decoded = SyncPayload.read(in);

        assertFalse(decoded.isCompatible());
        assertEquals(ChordChannels.PROTOCOL_VERSION + 1, decoded.protocolVersion);
        assertTrue(decoded.instruments.isEmpty());
        assertEquals(0, in.available(), "不匹配的载荷必须整体消费，避免上层报多余字节");
        // fromBytes 的「多余字节」严格校验同样不会误报
        assertFalse(SyncPayload.fromBytes(bytes).isCompatible());
    }

    @Test
    void olderServerVersionIsRejected() throws IOException {
        SyncPayload old = new SyncPayload(ChordChannels.PROTOCOL_VERSION - 1, List.of(piano()));
        SyncPayload decoded = SyncPayload.fromBytes(old.toBytes());
        assertFalse(decoded.isCompatible());
        assertTrue(decoded.instruments.isEmpty());
        assertEquals(ChordChannels.PROTOCOL_VERSION - 1, decoded.protocolVersion);
    }
}
