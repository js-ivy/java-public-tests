import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeoutException;

final class AssemblyLineFixture implements AutoCloseable {
    private static final int TIMEOUT_SECONDS = 3;

    private final AssemblyLineInterface line = new AssemblyLine();
    final int capacity;
    private final List<Operation<?>> ops = new ArrayList<>();
    private final Map<ProductType, Integer> products = new EnumMap<>(ProductType.class);
    private long next = 1;

    AssemblyLineFixture(int capacity) throws Exception {
        this.capacity = capacity;
        for (ProductType type : ProductType.values()) {
            products.put(type, 0);
        }
        start("initialize", () -> {
            line.initialize(capacity);
            return null;
        }).result();
        stock(0, 0, 0);
    }

    Operation<Void> startDelivery(ComponentType type, int count) {
        return start("deliver(" + type + ", " + count + ")", () -> {
            line.deliver(type, count);
            return null;
        });
    }

    Operation<Long> startAssembly(ProductType type) {
        return start("assemble(" + type + ")", () -> line.assemble(type));
    }

    void deliver(ComponentType type, int count) throws Exception {
        startDelivery(type, count).result();
    }

    void assemble(ProductType type) throws Exception {
        assembled(type, startAssembly(type).result());
    }

    void assembled(ProductType type, Long id) {
        assertEquals(Long.valueOf(next), id, "Numer podzespołu " + type);
        next++;
        products.merge(type, 1, Integer::sum);
    }

    void closeDeliveries() throws Exception {
        start("closeDeliveries", () -> {
            line.closeDeliveries();
            return null;
        }).result();
    }

    void stock(int gears, int springs, int crystals) throws Exception {
        start("odczyt stanu", () -> {
            assertEquals(Map.of(ComponentType.GEAR, gears, ComponentType.SPRING, springs,
                    ComponentType.CRYSTAL, crystals), line.getStock());
            assertEquals(gears + springs + crystals, line.getStoredCount());
            assertEquals(products, line.getAssembledProducts());
            assertEquals(next - 1, line.getAssembledCount());
            return null;
        }).result();
    }

    private <T> Operation<T> start(String name, Callable<T> action) {
        Operation<T> op = new Operation<>(name, action);
        ops.add(op);
        op.thread.start();
        return op;
    }

    @Override public void close() {
        for (Operation<?> op : ops) {
            if (!op.task.isDone()) {
                op.thread.interrupt();
            }
        }
    }

    static final class Operation<T> {
        private final FutureTask<T> task;
        private final Thread thread;

        private Operation(String name, Callable<T> action) {
            task = new FutureTask<>(action);
            thread = new Thread(task, name);
            thread.setDaemon(true);
        }

        T result() throws Exception {
            try {
                return task.get(TIMEOUT_SECONDS, SECONDS);
            } catch (TimeoutException exception) {
                throw new AssertionError(thread.getName() + " nie zakończyło się w wyznaczonym czasie",
                        exception);
            }
        }

        void awaitsOnMonitor() throws Exception {
            long deadline = System.nanoTime() + SECONDS.toNanos(TIMEOUT_SECONDS);
            do {
                for (StackTraceElement frame : thread.getStackTrace()) {
                    if (frame.getClassName().equals("java.lang.Object")
                            && frame.getMethodName().equals("wait")) {
                        return;
                    }
                }
                assertFalse(task.isDone(), () -> thread.getName() + " zakończyło się przedwcześnie");
                Thread.sleep(1);
            } while (System.nanoTime() < deadline);
            fail(thread.getName() + " nie oczekuje w Object.wait()");
        }

        static <T> Operation<T> firstCompleted(Operation<T> first, Operation<T> second)
                throws InterruptedException {
            long deadline = System.nanoTime() + SECONDS.toNanos(TIMEOUT_SECONDS);
            do {
                if (first.task.isDone()) {
                    return first;
                }
                if (second.task.isDone()) {
                    return second;
                }
                Thread.sleep(1);
            } while (System.nanoTime() < deadline);
            return fail("Żadna z dwóch oczekujących operacji się nie zakończyła");
        }
    }
}
