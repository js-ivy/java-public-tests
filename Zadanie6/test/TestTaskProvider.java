import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

final class TestTaskProvider implements TaskProviderInterface {
    static final int TIMEOUT_SECONDS = 5;

    private final Subtask[] subtasks;
    private final AtomicBoolean cR = new AtomicBoolean();
    private final AtomicBoolean rBC = new AtomicBoolean();
    private final AtomicInteger reqs = new AtomicInteger();

    TestTaskProvider(Subtask... subtasks) {
        this.subtasks = subtasks;
    }

    @Override
    public int getThreadCount() {
        cR.set(true);
        return subtasks.length;
    }

    @Override
    public SubtaskInterface getSubtask() {
        if (!cR.get()) {
            rBC.set(true);
        }
        int index = reqs.getAndIncrement();
        if (index >= subtasks.length) {
            throw new AssertionError("Pobrano nadmiarowe podzadanie");
        }
        return subtasks[index];
    }

    FutureTask<Void> start(ParallelProcessorInterface processor) {
        ThreadGroup group = new ThreadGroup("Test ParallelProcessor");
        FutureTask<Void> run = new FutureTask<>(() -> {
            processor.process(this);
            verify(Thread.currentThread(), group);
            return null;
        });
        Thread caller = new Thread(group, run, "Wywolanie process");
        caller.setDaemon(true);
        caller.start();
        return run;
    }

    void run(ParallelProcessorInterface processor) throws Exception {
        start(processor).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    private void verify(Thread caller, ThreadGroup group) {
        assertTrue(cR.get(), "Nie pobrano liczby watkow");
        assertFalse(rBC.get(), "Pobrano podzadanie przed liczba watkow");
        assertEquals(subtasks.length, reqs.get(), "Liczba wywolan getSubtask()");
        Set<Thread> workers = new HashSet<>();
        for (Subtask subtask : subtasks) {
            Thread worker = subtask.worker.get();
            assertNotNull(worker, "Nie rozpoczeto podzadania");
            assertNotSame(caller, worker, "Podzadanie wykonano w watku wywolujacym process()");
            assertTrue(workers.add(worker), "Ten sam watek obslugiwal kilka podzadan");
            assertNull(subtask.failure.get(), () -> "Blad podzadania: " + subtask.failure.get());
            assertEquals(subtask.expectedArguments.length, subtask.calls.get(),
                    "Liczba wywolan getNext() wraz z koncowym null");
            assertFalse(worker.isAlive(), "process() wrocilo przed zakonczeniem watku");
        }
        Thread[] active = new Thread[group.activeCount() + 1];
        int count = group.enumerate(active);
        for (int i = 0; i < count; i++) {
            assertSame(caller, active[i], "Po process() pozostal dodatkowy aktywny watek");
        }
    }

    static final class Subtask implements SubtaskInterface {
        private final SubtaskType type;
        private final Object[] values;
        private final Object[] expectedArguments;
        private final AtomicInteger calls = new AtomicInteger();
        private final AtomicReference<Thread> worker = new AtomicReference<>();
        private final AtomicReference<AssertionError> failure = new AtomicReference<>();
        private final Runnable onFirstCall;
        private final Runnable beforeEnd;

        Subtask(SubtaskType type, Object[] values, Object... expectedArguments) {
            this(type, () -> {}, () -> {}, values, expectedArguments);
        }

        Subtask(SubtaskType type, Runnable onFirstCall, Runnable beforeEnd,
                Object[] values, Object... expectedArguments) {
            assertEquals(values.length + 1, expectedArguments.length);
            this.type = type;
            this.values = values;
            this.expectedArguments = expectedArguments;
            this.onFirstCall = onFirstCall;
            this.beforeEnd = beforeEnd;
        }

        Thread worker() {
            return worker.get();
        }

        @Override
        public SubtaskType getType() {
            return type;
        }

        @Override
        public TaskObjectInterface getNext(Object previousResult) {
            try {
                Thread current = Thread.currentThread();
                worker.compareAndSet(null, current);
                assertSame(worker.get(), current, "Podzadanie zmienilo watek");
                int step = calls.getAndIncrement();
                assertTrue(step < expectedArguments.length, "Wywolano getNext() po zwroceniu null");
                assertEquals(expectedArguments[step], previousResult,
                        () -> type + ", argument getNext() w kroku " + (step + 1));
                if (step == 0) {
                    onFirstCall.run();
                }
                if (step == values.length) {
                    beforeEnd.run();
                    return null;
                }
                return new TaskValue(type, values[step]);
            } catch (AssertionError error) {
                failure.compareAndSet(null, error);
                return null;
            }
        }
    }

    private record TaskValue(SubtaskType type, Object value) implements TaskObjectInterface {
        @Override
        public SubtaskType getType() {
            return type;
        }

        @Override
        public Object getValue() {
            return value;
        }
    }
}
