import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ParallelProcessorSimpleTest {
    @Test void singleWorker() throws Exception {
        checkWorkers(1, 0);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void twoWorkers(int lastWorker) throws Exception {
        checkWorkers(2, lastWorker);
    }

    @Test void emptySequence() throws Exception {
        check(SubtaskType.INTEGER, new Object[0], (Object) null);
    }

    @Test void integerSum() throws Exception {
        check(SubtaskType.INTEGER, new Object[] {4, -4, 0, 7}, null, 4, 0, 0, 7);
    }

    @Test void characterSequence() throws Exception {
        check(SubtaskType.CHARACTER, new Object[] {'J', 'A', 'V', 'A'},
                null, "J", "JA", "JAV", "JAVA");
    }

    @Test void nullIntegers() throws Exception {
        check(SubtaskType.INTEGER, new Object[] {null, 2, null, 5, null},
                null, null, 2, 2, 7, 7);
    }

    @Test void nullCharacters() throws Exception {
        check(SubtaskType.CHARACTER, new Object[] {null, null, 'A', null, 'B'},
                null, null, null, "A", "A", "AB");
    }

    @Test void allNullValues() throws Exception {
        check(SubtaskType.INTEGER, new Object[] {null, null}, null, null, null);
        check(SubtaskType.CHARACTER, new Object[] {null, null}, null, null, null);
    }

    private void checkWorkers(int count, int lastWorker) throws Exception {
        CountDownLatch started = new CountDownLatch(count);
        CountDownLatch atEnd = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Runnable startTogether = () -> {
            started.countDown();
            await(started);
        };
        Runnable holdAtEnd = () -> {
            atEnd.countDown();
            await(release);
        };
        Runnable finish = () -> {};
        TestTaskProvider.Subtask[] subtasks = new TestTaskProvider.Subtask[count];
        subtasks[0] = new TestTaskProvider.Subtask(SubtaskType.INTEGER, startTogether,
                lastWorker == 0 ? holdAtEnd : finish, new Object[] {2}, null, 2);
        if (count == 2) {
            subtasks[1] = new TestTaskProvider.Subtask(SubtaskType.CHARACTER, startTogether,
                    lastWorker == 1 ? holdAtEnd : finish, new Object[] {'A'}, null, "A");
        }

        FutureTask<Void> run = new TestTaskProvider(subtasks).start(new ParallelProcessor());
        try {
            assertTrue(atEnd.await(TestTaskProvider.TIMEOUT_SECONDS, SECONDS),
                    "Watki nie podjely pracy wspolbieznie lub wybrany watek nie dotarl do konca");
            assertThrows(TimeoutException.class, () -> run.get(150, MILLISECONDS),
                    "process() zakonczylo sie, gdy watek wciaz pracowal");
        } finally {
            release.countDown();
        }
        run.get(TestTaskProvider.TIMEOUT_SECONDS, SECONDS);
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(TestTaskProvider.TIMEOUT_SECONDS, SECONDS),
                    "Przekroczono limit czasu oczekiwania watku");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Przerwano prace podzadania", exception);
        }
    }

    private void check(SubtaskType type, Object[] values, Object... expectedArguments) throws Exception {
        new TestTaskProvider(new TestTaskProvider.Subtask(type, values, expectedArguments))
                .run(new ParallelProcessor());
    }
}
