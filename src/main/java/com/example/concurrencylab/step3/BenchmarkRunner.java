package com.example.concurrencylab.step3;

import java.util.concurrent.CountDownLatch;

/**
 * Chạy benchmark THUẦN TRONG JVM (không qua HTTP) để so sánh CHÍNH XÁC chi phí của
 * `synchronized` (lock, chặn thread) so với `AtomicInteger` (CAS, lock-free) khi tranh
 * chấp (contention) cao.
 *
 * Vì sao cần benchmark riêng, không dùng luôn số liệu từ simulator (autocannon qua HTTP)?
 * Khi đo qua HTTP, mỗi request tốn ~30-50ms round-trip (network + Tomcat + serialize JSON),
 * trong khi 1 lần lock/CAS chỉ tốn vài chục NANO giây. Chi phí HTTP lớn hơn hàng triệu lần
 * chi phí đồng bộ hóa, nên nó "che mất" hoàn toàn sự khác biệt thật giữa 2 cơ chế. Benchmark
 * này cho N thread gọi increment() liên tục hàng triệu lần TRỰC TIẾP trong bộ nhớ, để lộ ra
 * đúng chi phí của lock contention.
 */
public final class BenchmarkRunner {

    private BenchmarkRunner() {
    }

    public record Result(String label, long elapsedMillis, long finalCount, long expectedCount) {
        public long lost() {
            return expectedCount - finalCount;
        }
    }

    // Cho `threadCount` thread cùng gọi increment() `iterationsPerThread` lần vào UnsafeCounter,
    // đo tổng thời gian hoàn tất (join hết) bằng System.nanoTime().
    public static Result runUnsafe(int threadCount, int iterationsPerThread) throws InterruptedException {
        warmup(threadCount, UnsafeCounter::new, UnsafeCounter::increment);
        UnsafeCounter counter = new UnsafeCounter();
        long elapsed = runThreads(threadCount, iterationsPerThread, counter::increment);
        long expected = (long) threadCount * iterationsPerThread;
        return new Result("synchronized-free (UnsafeCounter)", elapsed, counter.getCount(), expected);
    }

    // Tương tự nhưng dùng SynchronizedCounter (monitor lock - chặn thread khi tranh chấp)
    public static Result runSynchronized(int threadCount, int iterationsPerThread) throws InterruptedException {
        warmup(threadCount, SynchronizedCounter::new, SynchronizedCounter::increment);
        SynchronizedCounter counter = new SynchronizedCounter();
        long elapsed = runThreads(threadCount, iterationsPerThread, counter::increment);
        long expected = (long) threadCount * iterationsPerThread;
        return new Result("synchronized (SynchronizedCounter)", elapsed, counter.getCount(), expected);
    }

    // Tương tự nhưng dùng SafeCounter (AtomicInteger/CAS - lock-free)
    public static Result runAtomic(int threadCount, int iterationsPerThread) throws InterruptedException {
        warmup(threadCount, SafeCounter::new, SafeCounter::increment);
        SafeCounter counter = new SafeCounter();
        long elapsed = runThreads(threadCount, iterationsPerThread, counter::increment);
        long expected = (long) threadCount * iterationsPerThread;
        return new Result("AtomicInteger (SafeCounter)", elapsed, counter.getCount(), expected);
    }

    // Chạy 1 lượt "khởi động" trên 1 counter DÙNG RIÊNG (bỏ kết quả), để JIT compiler kịp
    // biên dịch increment() sang native code (C1/C2) TRƯỚC lượt đo thật. Nếu bỏ qua bước này,
    // lượt đo đầu tiên sẽ bị cộng thêm chi phí chạy bằng interpreter, làm số liệu sai lệch
    // và không so sánh công bằng được giữa các cơ chế.
    private static <T> void warmup(int threadCount, java.util.function.Supplier<T> factory, java.util.function.Consumer<T> increment) throws InterruptedException {
        T warmupCounter = factory.get();
        runThreads(threadCount, 200_000, () -> increment.accept(warmupCounter));
    }

    // Tạo đúng `threadCount` thread, mỗi thread gọi `task` (increment()) đúng `iterationsPerThread`
    // lần, dùng CountDownLatch để mọi thread START gần như CÙNG LÚC (tránh sai lệch do thread
    // trước chạy trước thread sau), rồi join() hết để đo tổng thời gian hoàn tất chính xác.
    private static long runThreads(int threadCount, int iterationsPerThread, Runnable task) throws InterruptedException {
        // CountDownLatch(1) ở đây là "cổng xuất phát": tất cả worker await ở cổng, thread chính
        // countDown đúng 1 lần để thả toàn bộ cùng chạy. Dùng trong benchmark/test concurrency khi
        // muốn nhiều thread bắt đầu gần cùng thời điểm thay vì thread tạo trước chạy trước.
        CountDownLatch startGate = new CountDownLatch(1);
        // Giữ reference tới Thread để thread chính join từng worker và đo khi toàn bộ đã kết thúc.
        Thread[] threads = new Thread[threadCount];
        for (int i = 0; i < threadCount; i++) {
            threads[i] = new Thread(() -> {
                try {
                    startGate.await(); // chờ tín hiệu bắt đầu chung, tránh thread này chạy sớm hơn thread khác
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                for (int j = 0; j < iterationsPerThread; j++) {
                    task.run();
                }
            });
            threads[i].start();
        }

        long start = System.nanoTime();
        startGate.countDown(); // thả cổng, toàn bộ thread bắt đầu chạy gần như đồng thời
        for (Thread t : threads) {
            t.join();
        }
        long elapsedNanos = System.nanoTime() - start;
        return elapsedNanos / 1_000_000; // đổi ra milliseconds cho dễ đọc
    }
}
