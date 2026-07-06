package com.example.concurrencylab.step6;

import com.example.concurrencylab.common.StepResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * STEP 6 - plan.md: "Nhiều lock gây treo hệ thống".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🔴 BUG THẬT. Deadlock là lỗi liveness thật: task không crash, không nhất thiết ném
 * exception, nhưng không thể tiến tiếp vì các thread giữ lock và chờ nhau theo vòng tròn.
 * Học được gì: nhận diện vòng chờ lock, phân biệt correctness với liveness, và hiểu vì sao lock
 * ordering cố định phá vòng chờ ngay từ thiết kế.
 * Giúp ích gì: áp dụng trực tiếp cho transfer tiền/tồn kho/cập nhật nhiều resource cùng lúc; nếu
 * không có thứ tự lock thống nhất, production có thể treo ngẫu nhiên dưới tải đồng thời.
 *
 * BUGGY: hai thread lock hai account theo thứ tự ngược nhau.
 * FIXED: mọi transfer đều lock theo thứ tự cố định.
 *
 * @ConditionalOnProperty: controller này chỉ được Spring đăng ký khi lab.step6.enabled=true
 * (profile "step6"). Chạy profile khác thì endpoint Step 6 trả 404 để số liệu không bị nhiễu.
 */
@RestController
@RequestMapping("/api/step6")
@ConditionalOnProperty(prefix = "lab.step6", name = "enabled", havingValue = "true")
public class Step6Controller {

    @PostMapping("/buggy/transfer")
    public StepResponse transferBuggy() throws InterruptedException {
        long start = System.currentTimeMillis();
        // Object ở đây đóng vai trò lock đại diện cho 2 account. Dùng object riêng làm lock khi
        // cần bảo vệ từng resource độc lập; không dùng String/Integer interned làm lock.
        Object accountA = new Object();
        Object accountB = new Object();
        // CountDownLatch(2) vì có đúng 2 thread transfer. Latch này buộc cả hai cùng giữ lock đầu
        // tiên trước khi đi tiếp, nhờ vậy race window deadlock lộ ra ổn định hơn trong demo.
        CountDownLatch enteredFirstLock = new CountDownLatch(2);
        // Latch thứ hai cũng có count=2 vì request thread cần biết cả hai worker đã xong chưa.
        // Dùng CountDownLatch khi một thread cha cần chờ N task con hoàn tất một lần; latch không reset.
        CountDownLatch finished = new CountDownLatch(2);

        // Thread 1 giữ accountA trước rồi cố lấy accountB.
        Thread t1 = new Thread(() -> lockInOrder(accountA, accountB, enteredFirstLock, finished), "step6-A-then-B");
        // Thread 2 giữ accountB trước rồi cố lấy accountA, tạo đúng vòng chờ deadlock.
        Thread t2 = new Thread(() -> lockInOrder(accountB, accountA, enteredFirstLock, finished), "step6-B-then-A");
        t1.start();
        t2.start();

        // Không join vô hạn; deadline biến bug treo thành số liệu quan sát được cho simulator.
        boolean completed = finished.await(250, TimeUnit.MILLISECONDS);
        return StepResponse.of("step6", "buggy", start, Map.of(
                "completedWithinDeadline", completed,
                "deadlockDetected", !completed,
                "detectionDeadlineMillis", 250,
                "lockOrderThread1", "A -> B",
                "lockOrderThread2", "B -> A",
                "lesson", "Lock ngược thứ tự làm 2 thread giữ lock của nhau và cùng đứng chờ"
        ));
    }

    @PostMapping("/fixed/transfer")
    public StepResponse transferFixed() throws InterruptedException {
        long start = System.currentTimeMillis();
        // Account có name để tạo thứ tự lock ổn định. Với domain thật có thể dùng id/accountNumber.
        Account accountA = new Account("A");
        Account accountB = new Account("B");
        // Chờ cả 2 transfer demo hoàn tất; count=2 khớp với số worker thread được start bên dưới.
        CountDownLatch finished = new CountDownLatch(2);

        // Dù caller truyền A,B hay B,A, lockByName sẽ tự chuẩn hóa thứ tự lock.
        Thread t1 = new Thread(() -> {
            lockByName(accountA, accountB);
            finished.countDown();
        }, "step6-fixed-1");
        Thread t2 = new Thread(() -> {
            lockByName(accountB, accountA);
            finished.countDown();
        }, "step6-fixed-2");
        t1.start();
        t2.start();

        boolean completed = finished.await(1, TimeUnit.SECONDS);
        return StepResponse.of("step6", "fixed", start, Map.of(
                "completedWithinDeadline", completed,
                "deadlockDetected", !completed,
                "canonicalLockOrder", "A -> B",
                "lesson", "Lock ordering cố định loại bỏ vòng chờ deadlock"
        ));
    }

    private static void lockInOrder(Object first, Object second, CountDownLatch enteredFirstLock, CountDownLatch finished) {
        synchronized (first) {
            // Báo rằng thread đã giữ lock đầu tiên; chỉ khi cả 2 thread giữ lock đầu tiên mới đi tiếp.
            enteredFirstLock.countDown();
            await(enteredFirstLock);
            // Delay nhỏ giúp cả hai thread có đủ thời gian giữ lock đầu tiên trước khi tranh lock thứ hai.
            sleep(80);
            synchronized (second) {
                finished.countDown();
            }
        }
    }

    private static void lockByName(Account left, Account right) {
        // Tất cả caller đều quy về cùng thứ tự alphabet, nên không thể có A->B và B->A cùng lúc.
        Account first = left.name.compareTo(right.name) <= 0 ? left : right;
        Account second = first == left ? right : left;
        synchronized (first) {
            sleep(20);
            synchronized (second) {
                // Giả lập transfer ngắn, không cần state thật cho demo deadlock.
            }
        }
    }

    private record Account(String name) {
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
