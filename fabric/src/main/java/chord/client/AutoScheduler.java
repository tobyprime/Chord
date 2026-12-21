package chord.client;

import chord.protocol.score.Score;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 自动演奏的单游标调度器（不依赖 MC，可单测）。
 *
 * <p>旧实现一次性为整首曲子预调度 2N+1 个 {@link ScheduledFuture}（长曲上万个），
 * 停止/切歌时取消的任务仍滞留在延迟队列里直到到期。这里改为：事件表按时刻排好，
 * 调度线程上任意时刻<b>至多一个</b>待执行任务——到点后把所有已到期事件打包成
 * 一批交给 {@code mainThread}（客户端线程）执行，再按下一事件时刻重新排程；
 * 时刻以开始时的 {@link System#nanoTime()} 为基准，调度抖动不累积。
 * 停止 = 取消唯一的那个任务 + 运行代次失效（配合 removeOnCancelPolicy，队列零残留）。
 */
final class AutoScheduler {

    /** 播放回调（一律在 mainThread 上调用，且只对当前运行代次调用）。 */
    interface Sink {
        void noteOn(int index, int semitone, int velocity);

        void noteOff(int semitone);

        void finished();
    }

    /** 曲末收尾余量（毫秒）：最后一个 note-off 之后再判定播放完毕。 */
    static final long END_PADDING_MS = 60;

    private static final int ON = 0;
    private static final int OFF = 1;
    private static final int END = 2;

    private record Event(long atMs, int kind, int index, int semitone, int velocity) {}

    private final ScheduledThreadPoolExecutor exec;
    private final Executor mainThread;

    /** 运行代次：start/stop 递增，旧批次凭此失效（读写都在客户端线程或经 volatile 发布）。 */
    private volatile int runId;
    private ScheduledFuture<?> pending;

    AutoScheduler(ScheduledThreadPoolExecutor exec, Executor mainThread) {
        this.exec = exec;
        this.mainThread = mainThread;
        exec.setRemoveOnCancelPolicy(true);
    }

    /** 开始播放（先停掉上一首）。 */
    synchronized void start(Score score, Sink sink) {
        stop();
        int run = ++runId;
        List<Event> events = buildEvents(score);
        Cursor cursor = new Cursor(run, events, sink, System.nanoTime());
        cursor.scheduleNext();
    }

    /** 停止：取消唯一待执行任务；已投递到客户端线程的批次因代次失效而空转。 */
    synchronized void stop() {
        runId++;
        if (pending != null) {
            pending.cancel(false);
            pending = null;
        }
    }

    /** 调度队列中的待执行任务数（测试用：停止后应为 0）。 */
    int queuedTasks() {
        return exec.getQueue().size();
    }

    private static List<Event> buildEvents(Score score) {
        List<Event> events = new ArrayList<>(score.notes.size() * 2 + 1);
        long lastOffMs = 0;
        for (int i = 0; i < score.notes.size(); i++) {
            Score.Note note = score.notes.get(i);
            int semitone = score.semitoneOf(note);
            long offMs = note.startMs() + (long) note.durationMs();
            events.add(new Event(note.startMs(), ON, i, semitone, note.velocity()));
            events.add(new Event(offMs, OFF, i, semitone, 0));
            lastOffMs = Math.max(lastOffMs, offMs);
        }
        // 以最晚的 note-off 为准（多声部里早起的长音可能晚于最后起音的短音结束）
        events.add(new Event(lastOffMs + END_PADDING_MS, END, -1, 0, 0));
        // 同一时刻先 OFF 再 ON：上一个音的 note-off 不能掐掉刚起的同音高新音
        events.sort(Comparator.comparingLong(Event::atMs)
                .thenComparingInt(e -> e.kind == OFF ? 0 : e.kind == ON ? 1 : 2));
        return events;
    }

    private final class Cursor implements Runnable {
        private final int run;
        private final List<Event> events;
        private final Sink sink;
        private final long startNanos;
        private int next;

        Cursor(int run, List<Event> events, Sink sink, long startNanos) {
            this.run = run;
            this.events = events;
            this.sink = sink;
            this.startNanos = startNanos;
        }

        /** 在调度线程上执行：收集已到期事件、投递一批、排下一次。 */
        @Override
        public void run() {
            if (run != runId) {
                return;
            }
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
            int from = next;
            while (next < events.size() && events.get(next).atMs() <= elapsedMs) {
                next++;
            }
            if (next > from) {
                List<Event> batch = events.subList(from, next);
                mainThread.execute(() -> dispatch(batch));
            }
            scheduleNext();
        }

        void scheduleNext() {
            synchronized (AutoScheduler.this) {
                if (run != runId) {
                    return;
                }
                if (next >= events.size()) {
                    pending = null;
                    return;
                }
                long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
                long delay = Math.max(0, events.get(next).atMs() - elapsedMs);
                pending = exec.schedule(this, delay, TimeUnit.MILLISECONDS);
            }
        }

        /** 在客户端线程上执行一批事件；期间被 stop 则立即停手。 */
        private void dispatch(List<Event> batch) {
            for (Event e : batch) {
                if (run != runId) {
                    return;
                }
                switch (e.kind()) {
                    case ON -> sink.noteOn(e.index(), e.semitone(), e.velocity());
                    case OFF -> sink.noteOff(e.semitone());
                    default -> sink.finished();
                }
            }
        }
    }
}
