package chord.client;

import chord.protocol.ChordChannels;
import chord.protocol.EnterPayload;
import chord.protocol.InstrumentDef;
import chord.protocol.NotePayload;
import chord.protocol.SyncPayload;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 演奏状态机的纯逻辑单测（不启动游戏：Minecraft.getInstance() 为 null，发包经记录器）。
 */
class PlayStateTest {

    private static final int PIANO = 1;
    private static final int GUITAR = 2;
    private static final int PRESS = 1;
    private static final int RELEASE = 0;

    /** 记录 PlayState 发出的全部数据包。 */
    private static final class Recorder implements PlayState.Outbound {
        record Note(int instrumentId, int semitone, int velocity, int flags) {
            boolean forceStop() {
                return (flags & NotePayload.FLAG_FORCE_STOP) != 0;
            }

            boolean noteOff() {
                return (flags & NotePayload.FLAG_NOTE_OFF) != 0;
            }
        }

        final List<Note> notes = new ArrayList<>();
        final List<Boolean> pedals = new ArrayList<>();
        final List<Integer> autos = new ArrayList<>();

        @Override
        public void note(int instrumentId, int semitone, int velocity, int flags) {
            notes.add(new Note(instrumentId, semitone, velocity, flags));
        }

        @Override
        public void pedal(boolean down) {
            pedals.add(down);
        }

        @Override
        public void auto(int action, String title) {
            autos.add(action);
        }

        int total() {
            return notes.size() + pedals.size() + autos.size();
        }

        void clear() {
            notes.clear();
            pedals.clear();
            autos.clear();
        }
    }

    private Recorder sent;

    private static SyncPayload sync() {
        return new SyncPayload(ChordChannels.PROTOCOL_VERSION, List.of(
                new InstrumentDef(PIANO, "piano", "钢琴", -39, 48, true, true, List.of()),
                new InstrumentDef(GUITAR, "guitar", "吉他", -12, 24, true, false, List.of())));
    }

    private static void enter(int instrumentId) {
        PlayState.onEnterRemote(new EnterPayload(EnterPayload.ACTION_ENTER, instrumentId, 0, 64, 0));
    }

    @BeforeEach
    void setUp() {
        sent = new Recorder();
        PlayState.outbound = sent;
        PlayState.resetConnection();
        PlayState.onSync(sync());
        sent.clear();
    }

    @AfterEach
    void tearDown() {
        PlayState.resetConnection();
        PlayState.outbound = PlayState.Outbound.NETWORK;
    }

    // ---- 断线清理 ----

    @Test
    void disconnectCleanupSendsNoPacketsButClearsState() {
        enter(GUITAR);
        PlayState.midiNoteOn(60, 100);
        PlayState.midiNoteOn(64, 100);
        PlayState.onMidiNoteOff(64); // 已松开但仍有余音
        assertEquals(3, sent.notes.size());
        sent.clear();

        PlayState.resetConnection(); // 断线/切子服 → exit(false)

        assertFalse(PlayState.isPlaying());
        assertFalse(PlayState.serverSupported());
        assertEquals(0, sent.total(), "连接已不可用：清理路径不得发包");

        // 状态确已清空：重新握手进入后立即正常退出，不会补发上一段连接残留的止音包
        PlayState.onSync(sync());
        enter(GUITAR);
        PlayState.exit();
        assertEquals(0, sent.total());
    }

    @Test
    void normalExitSendsOneForceStopPerSoundingSemitone() {
        enter(GUITAR);
        PlayState.midiNoteOn(60, 100); // 按住中
        PlayState.midiNoteOn(64, 100);
        PlayState.onMidiNoteOff(64); // 余音
        sent.clear();

        PlayState.exit();

        List<Integer> forced = sent.notes.stream()
                .filter(Recorder.Note::forceStop)
                .map(Recorder.Note::semitone)
                .sorted()
                .toList();
        assertEquals(List.of(0, 4), forced, "每个仍在响的半音恰好一条硬止音，按住中的音不重复发送");
        assertEquals(forced.size(), sent.notes.size());
    }

    // ---- 失焦 / 打开界面 ----

    @Test
    void suspendReleasesStuckPedalOnceOnEdge() {
        enter(PIANO);
        PlayState.handlePedalKey(PRESS);
        assertTrue(PlayState.pedalHeld());
        assertEquals(List.of(true), sent.pedals);
        PlayState.midiNoteOn(60, 90);
        sent.clear();

        // Alt+Tab / 打开聊天：收不到踏板键的松开事件
        assertTrue(PlayState.updateInputSuspended(true));
        assertFalse(PlayState.pedalHeld(), "进入暂停必须抬起物理踏板");
        assertEquals(List.of(false), sent.pedals);
        assertEquals(1, sent.notes.size(), "按住中的音普通 note-off 一次");
        assertTrue(sent.notes.get(0).noteOff());
        assertFalse(sent.notes.get(0).forceStop());

        // 暂停期间每 tick 都会调用：不得重复释放/发包
        sent.clear();
        PlayState.updateInputSuspended(true);
        PlayState.updateInputSuspended(true);
        assertEquals(0, sent.total());

        // 恢复焦点：不发包，演奏态保持
        assertFalse(PlayState.updateInputSuspended(false));
        assertEquals(0, sent.total());
        assertTrue(PlayState.isPlaying());
    }

    @Test
    void doubleTapPedalDoesNotResendUnchangedState() {
        enter(PIANO);
        PlayState.handlePedalKey(PRESS);   // 有效延音：开
        PlayState.handlePedalKey(RELEASE); // 关
        PlayState.handlePedalKey(PRESS);   // 双击：切延音模式 + 按住 = 临时止音 → 有效状态仍为关
        assertTrue(PlayState.pedalLatched());
        assertEquals(List.of(true, false), sent.pedals);
        PlayState.handlePedalKey(RELEASE); // 松开：延音模式下默认延音 → 开
        assertEquals(List.of(true, false, true), sent.pedals);
    }

    @Test
    void midiDeviceDisconnectReleasesStuckMidiPedalAndNotes() {
        enter(PIANO);
        PlayState.onMidiSustain(true);
        PlayState.midiNoteOn(60, 90);
        assertTrue(PlayState.pedalHeld());
        sent.clear();

        PlayState.onMidiDisconnected(); // 拔线：设备再也不会发 CC64=0 / NOTE_OFF

        assertFalse(PlayState.pedalHeld(), "MIDI 踏板不得卡死");
        assertEquals(List.of(false), sent.pedals);
        assertEquals(1, sent.notes.size());
        assertTrue(sent.notes.get(0).noteOff());
        assertEquals("", PlayState.heldNotesLabel().trim());
    }

    // ---- 滚轮 ----

    @Test
    void horizontalScrollDoesNotChangeVelocity() {
        enter(PIANO);
        assertEquals(100, PlayState.velocityLevel());
        assertTrue(PlayState.handleScroll(0.0), "演奏态内横向滚动仍消费（避免被原版当作切快捷栏）");
        assertEquals(100, PlayState.velocityLevel(), "触控板横向滚动不得误降力度");
        assertTrue(PlayState.handleScroll(1.0));
        assertEquals(106, PlayState.velocityLevel());
        assertTrue(PlayState.handleScroll(-1.0));
        assertEquals(100, PlayState.velocityLevel());
    }

    @Test
    void scrollOutsidePlayStateIsNotConsumed() {
        assertFalse(PlayState.handleScroll(1.0));
        assertFalse(PlayState.handleScroll(0.0));
    }

    // ---- 协议版本 ----

    @Test
    void protocolMismatchRejectsPlayAndExitsSilently() throws IOException {
        enter(PIANO);
        PlayState.midiNoteOn(60, 100);
        sent.clear();

        // 服务端升级了协议：后续字节本端看不懂，解码不能失败
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bos)) {
            out.writeShort(ChordChannels.PROTOCOL_VERSION + 1);
            out.writeLong(-1L);
        }
        SyncPayload future = SyncPayload.read(new DataInputStream(new ByteArrayInputStream(bos.toByteArray())));
        PlayState.onSync(future);

        assertFalse(PlayState.isPlaying());
        assertFalse(PlayState.serverSupported());
        assertTrue(PlayState.protocolMismatch());
        assertEquals(0, sent.total(), "对端协议不同：不再按本端格式发包");
        assertEquals("chord.protocol_mismatch", translationKey(PlayState.protocolMismatchMessage()));

        // 世界乐器进入指令被忽略
        enter(PIANO);
        assertFalse(PlayState.isPlaying());

        // 换到协议一致的服务器：恢复
        PlayState.onSync(sync());
        assertTrue(PlayState.serverSupported());
        assertFalse(PlayState.protocolMismatch());
    }

    private static String translationKey(net.minecraft.network.chat.Component component) {
        return ((net.minecraft.network.chat.contents.TranslatableContents) component.getContents()).getKey();
    }
}
