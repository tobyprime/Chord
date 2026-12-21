package chord.protocol;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 乐器定义表（chord:sync 频道载荷）。
 *
 * <pre>
 * u16 protocolVersion       协议版本，不匹配时客户端禁用演奏
 * u8  count
 * repeat count: InstrumentDef
 * </pre>
 *
 * <p>读取时只信任首个 u16：版本与 {@link ChordChannels#PROTOCOL_VERSION} 不一致时
 * 不再按本端格式解析后续字节（对端格式可能已变），而是整体跳过并返回
 * {@link #isCompatible()} 为 false 的空载荷——由客户端拒绝启用演奏并提示更新，
 * 而不是解码异常把玩家踢下线。
 */
public final class SyncPayload {

    public final int protocolVersion;
    public final List<InstrumentDef> instruments;

    public SyncPayload(int protocolVersion, List<InstrumentDef> instruments) {
        this.protocolVersion = protocolVersion;
        this.instruments = Collections.unmodifiableList(new ArrayList<>(instruments));
    }

    public void write(DataOutputStream out) throws IOException {
        out.writeShort(protocolVersion);
        out.writeByte(instruments.size());
        for (InstrumentDef def : instruments) {
            def.write(out);
        }
    }

    /** 版本是否与本端一致（不一致 = 乐器表为空，演奏应被禁用）。 */
    public boolean isCompatible() {
        return protocolVersion == ChordChannels.PROTOCOL_VERSION;
    }

    public static SyncPayload read(DataInputStream in) throws IOException {
        int protocolVersion = in.readUnsignedShort();
        if (protocolVersion != ChordChannels.PROTOCOL_VERSION) {
            skipRemaining(in);
            return new SyncPayload(protocolVersion, List.of());
        }
        int count = in.readUnsignedByte();
        List<InstrumentDef> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(InstrumentDef.read(in));
        }
        return new SyncPayload(protocolVersion, list);
    }

    /** 跳过流中剩余字节（版本不匹配时整包丢弃，保证上层编解码器认为已读完）。 */
    private static void skipRemaining(DataInputStream in) throws IOException {
        while (in.available() > 0) {
            if (in.skipBytes(in.available()) <= 0) {
                if (in.read() < 0) {
                    return;
                }
            }
        }
    }

    public byte[] toBytes() {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(64);
        try (DataOutputStream out = new DataOutputStream(bos)) {
            write(out);
        } catch (IOException e) {
            throw new AssertionError("ByteArrayOutputStream 不会抛 IOException", e);
        }
        return bos.toByteArray();
    }

    public static SyncPayload fromBytes(byte[] bytes) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        SyncPayload payload = read(in);
        if (in.available() > 0) {
            throw new IOException("chord:sync 载荷有多余字节: " + in.available());
        }
        return payload;
    }

    public InstrumentDef byId(int id) {
        for (InstrumentDef def : instruments) {
            if (def.id == id) return def;
        }
        return null;
    }

    public InstrumentDef byKey(String key) {
        for (InstrumentDef def : instruments) {
            if (def.key.equals(key)) return def;
        }
        return null;
    }

    @Override
    public String toString() {
        return "SyncPayload{v=" + protocolVersion + ", instruments=" + instruments + "}";
    }
}
