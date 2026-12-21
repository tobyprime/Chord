package chord.client;

import chord.protocol.score.Score;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AutoSchedulerTest {

    private ScheduledThreadPoolExecutor exec;
    private AutoScheduler scheduler;

    /** 记录回调（mainThread = 直接执行，回调发生在调度线程上）。 */
    private static final class Log implements AutoScheduler.Sink {
        final List<String> events = Collections.synchronizedList(new ArrayList<>());
        final CountDownLatch finished = new CountDownLatch(1);

        @Override
        public void noteOn(int index, int semitone, int velocity) {
            events.add("on" + index + ":" + semitone);
        }

        @Override
        public void noteOff(int semitone) {
            events.add("off:" + semitone);
        }

        @Override
        public void finished() {
            events.add("end");
            finished.countDown();
        }
    }

    @BeforeEach
    void setUp() {
        exec = new ScheduledThreadPoolExecutor(1);
        scheduler = new AutoScheduler(exec, Runnable::run);
    }

    @AfterEach
    void tearDown() {
        exec.shutdownNow();
    }

    private static Score score(Score.Note... notes) {
        return new Score("测试", 120_000, 4, 4, 0, List.of(notes));
    }

    @Test
    void playsEveryEventInTimeOrderThenFinishes() throws InterruptedException {
        Log log = new Log();
        // 同音高首尾相接：先 OFF 再 ON，后一个音不能被前一个的 note-off 掐掉
        scheduler.start(score(
                new Score.Note(0, 0, 20),
                new Score.Note(20, 0, 20),
                new Score.Note(40, 7, 10)), log);

        assertTrue(log.finished.await(5, TimeUnit.SECONDS));
        assertEquals(List.of("on0:0", "off:0", "on1:0", "off:0", "on2:7", "off:7", "end"), log.events);
        assertEquals(0, scheduler.queuedTasks());
    }

    @Test
    void finishesOnlyAfterLatestNoteOffNotLastOnset() throws InterruptedException {
        Log log = new Log();
        // 早起的长音（左手低音）晚于最后起音的短音结束
        scheduler.start(score(new Score.Note(0, -12, 300), new Score.Note(20, 0, 20)), log);
        assertTrue(log.finished.await(5, TimeUnit.SECONDS));
        assertEquals(List.of("on0:-12", "on1:0", "off:0", "off:-12", "end"), log.events);
    }

    @Test
    void longScoreKeepsAtMostOneQueuedTask() {
        List<Score.Note> notes = new ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            notes.add(new Score.Note(60_000 + i * 10, i % 12, 5));
        }
        scheduler.start(new Score("长曲", 120_000, 4, 4, 0, notes), new Log());
        assertTrue(scheduler.queuedTasks() <= 1, "单游标：任意时刻至多一个待执行任务（旧实现预排 2N+1 个）");
    }

    @Test
    void stopLeavesNoQueuedTasksAndNoFurtherEvents() throws InterruptedException {
        Log log = new Log();
        scheduler.start(score(
                new Score.Note(0, 0, 10),
                new Score.Note(150, 2, 10),
                new Score.Note(300, 4, 10)), log);
        Thread.sleep(40);
        scheduler.stop();

        assertEquals(0, scheduler.queuedTasks(), "取消后调度队列零残留");
        int seen = log.events.size();
        Thread.sleep(400);
        assertEquals(seen, log.events.size(), "停止后不得再有回调");
        assertTrue(log.events.contains("on0:0"));
        assertTrue(!log.events.contains("end"));
    }

    @Test
    void restartSupersedesPreviousRun() throws InterruptedException {
        Log first = new Log();
        scheduler.start(score(new Score.Note(200, 0, 10)), first);
        Log second = new Log();
        scheduler.start(score(new Score.Note(0, 5, 10)), second); // 切歌

        assertTrue(second.finished.await(5, TimeUnit.SECONDS));
        Thread.sleep(300);
        assertTrue(first.events.isEmpty(), "被替换的曲目不得再发声");
        assertEquals(List.of("on0:5", "off:5", "end"), second.events);
        assertEquals(0, scheduler.queuedTasks());
    }
}
