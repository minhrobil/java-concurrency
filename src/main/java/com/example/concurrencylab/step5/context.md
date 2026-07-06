# Context Step 5 — Chờ đúng lúc thay vì hỏi liên tục (busy-wait vs wait/notify)

> ⚠️ **Cập nhật 2026-07-05**: Step 5 hiện đã có implementation Java thật trong
> `Step5Controller.java` và simulator riêng `simulator/step5.js`. Context này vẫn giữ phần giải
> thích lý thuyết về CPU usage của busy-wait, nhưng số liệu verified mới nhất nằm trong
> `PROGRESS.md`: simulator local đã đo được busy-wait quay hàng trăm triệu vòng trong lúc chờ,
> còn bản `wait()/notify()` chỉ `wait` một lần rồi được đánh thức.

## 0. Khái niệm nền tảng cần biết trước

- **"Chờ" trong lập trình có nghĩa là gì, và tại sao có 2 cách chờ khác hẳn nhau?** Khi 1 thread
  cần dữ liệu/điều kiện mà thread khác sẽ tạo ra trong tương lai, nó có 2 lựa chọn triết học hoàn
  toàn khác nhau: (1) liên tục hỏi "xong chưa? xong chưa? xong chưa?" hàng triệu lần/giây cho tới
  khi có câu trả lời — gọi là **busy-wait** (hay "spin-wait"/polling); hoặc (2) báo cho hệ điều
  hành/JVM biết "tôi sẽ ngủ, đánh thức tôi khi có gì đó xảy ra" rồi thực sự NGỪNG chiếm CPU cho
  tới khi được đánh thức — gọi là **blocking wait** (chờ có điều kiện/event-driven).
- **Monitor là gì? (khái niệm nền cho `wait()`/`notify()`)** Trong Step 3, ta đã biết mỗi object
  Java tự mang theo 1 lock ẩn (monitor lock), và `synchronized` là cách "mượn" lock đó. Thực ra,
  mỗi object còn mang theo thêm 1 "wait set" (tập hợp các thread đang chờ) gắn liền với chính
  monitor lock đó. `wait()`, `notify()`, `notifyAll()` là 3 phương thức của class `Object` (mọi
  object Java đều có) dùng để thao tác với wait set này — nhưng chúng CHỈ được gọi hợp lệ khi
  thread hiện tại đang giữ lock của chính object đó (tức là phải đứng trong khối `synchronized`
  trên object đó), nếu không sẽ ném `IllegalMonitorStateException`.
- **`wait()` làm gì chính xác?** Khi 1 thread đang giữ lock gọi `object.wait()`, nó làm 2 việc
  cùng lúc: (1) NHẢ lock đang giữ (để thread khác có thể vào `synchronized` block và làm việc),
  và (2) tự đưa mình vào trạng thái ngủ (block), được xếp vào "wait set" của object đó, không
  chiếm CPU nữa. Thread này sẽ ở trạng thái này cho tới khi có thread khác gọi `notify()` (đánh
  thức 1 thread ngẫu nhiên trong wait set) hoặc `notifyAll()` (đánh thức tất cả).
- **Vì sao luôn phải gọi `wait()` trong 1 vòng lặp `while`, không phải `if`?** Đây là quy tắc bắt
  buộc, không phải "khuyến nghị". Có 2 lý do: (1) **spurious wakeup** — JVM/hệ điều hành được
  PHÉP đánh thức 1 thread đang `wait()` mà không có `notify()` nào cả (một đặc tính hiếm gặp
  nhưng hợp lệ theo đặc tả JVM, do cách hiện thực ở tầng hệ điều hành bên dưới); (2) ngay cả khi
  có `notify()` thật, giữa lúc thread được đánh thức và lúc nó thực sự giành lại được lock để chạy
  tiếp, một thread KHÁC có thể đã chen vào và làm điều kiện chờ không còn đúng nữa. Vì cả 2 lý do
  này, code luôn phải kiểm tra lại điều kiện SAU khi tỉnh dậy: `while (điều kiện chưa đúng) {
  wait(); }`, không phải `if (điều kiện chưa đúng) { wait(); }`.

## Situation (Tình huống)

Hãy tưởng tượng một hệ thống xử lý order theo mô hình producer-consumer đơn giản: 1 thread
"producer" nhận order mới từ HTTP request và đẩy vào 1 hàng đợi nội bộ (queue); 1 thread
"consumer" riêng biệt liên tục lấy order ra khỏi queue để xử lý (gọi DB, tính phí...). Câu hỏi
thiết kế quan trọng: khi queue rỗng (chưa có order nào để xử lý), consumer nên làm gì?

Cách làm đầu tiên (naive, chưa tối ưu) mà một lập trình viên mới thường nghĩ tới là: cứ liên tục
kiểm tra queue trong 1 vòng lặp:

```java
while (true) {
    if (!queue.isEmpty()) {
        Order order = queue.poll();
        process(order);
    }
    // Không có gì ở đây -> vòng lặp quay lại NGAY LẬP TỨC, hàng triệu lần/giây
}
```

Đây chính là **busy-wait**: vòng lặp `while` chạy liên tục không ngừng nghỉ, kiểm tra điều kiện
hàng triệu lần mỗi giây dù phần lớn thời gian câu trả lời vẫn là "chưa có gì". Về mặt CPU
scheduler, vòng lặp rỗng chạy không dừng như vậy sẽ NGỐN TRỌN 1 CPU core ở mức gần 100% sử dụng —
đây là đặc tính đã được biết rõ và ghi nhận rộng rãi trong tài liệu hệ điều hành/CPU scheduling
(không cần đo lại để biết điều này, giống như "vòng lặp `while(true){}` rỗng luôn chiếm 100% CPU"
là một sự thật hiển nhiên về cách CPU scheduler hoạt động). Nếu team thêm biến thể "ngủ 1 chút mỗi
vòng" (`Thread.sleep(5)` giữa các lần kiểm tra) để giảm tải CPU, vấn đề CPU giảm bớt nhưng lại phát
sinh vấn đề khác: độ trễ phản hồi (latency) từ lúc producer đẩy order vào tới lúc consumer NHẬN RA
có order mới sẽ dao động ngẫu nhiên, trung bình bằng một nửa thời gian sleep (ví dụ sleep 5ms thì
độ trễ trung bình phát hiện thêm ~2.5ms) — không tệ với queue đơn giản, nhưng đây vẫn là 1 dạng
"đoán mò" thời gian ngủ hợp lý, không có gì đảm bảo, và vẫn lãng phí CPU dù ít hơn.

Trong 1 hệ thống thật có nhiều loại worker khác nhau (không chỉ 1 consumer, mà có thể hàng chục
consumer cho hàng chục loại queue khác nhau), nếu MỖI worker đều áp dụng kiểu polling này, tổng
lượng CPU lãng phí cộng dồn lại có thể trở thành đáng kể, làm nóng máy chủ và ảnh hưởng tới các
tác vụ CPU-bound khác đang cần chạy trên cùng máy.

## Task (Nhiệm vụ)

Mục tiêu là làm cho consumer thread THỰC SỰ "ngủ" (không chiếm CPU) khi không có việc để làm, và
chỉ "tỉnh dậy" đúng vào thời điểm có order mới được đưa vào queue — không sớm hơn (lãng phí CPU
để kiểm tra vô ích) và không trễ hơn (tăng latency không cần thiết như kiểu polling).

## Action (Hành động)

Giải pháp: dùng `wait()` (phía consumer) và `notify()`/`notifyAll()` (phía producer), phối hợp
với `synchronized` để đảm bảo thao tác kiểm tra + chờ diễn ra an toàn (không bị race giữa việc
kiểm tra queue rỗng và việc producer thêm phần tử mới):

```java
class OrderQueue {
    private final Queue<Order> queue = new LinkedList<>();
    private final int capacity = 5;

    public synchronized void put(Order order) throws InterruptedException {
        while (queue.size() == capacity) {
            wait(); // hàng đợi đầy, producer phải chờ, nhả lock trong lúc chờ
        }
        queue.add(order);
        notifyAll(); // báo cho consumer đang chờ (nếu có) biết đã có hàng mới
    }

    public synchronized Order take() throws InterruptedException {
        while (queue.isEmpty()) {
            wait(); // KHÔNG bận rộn kiểm tra liên tục — thread thực sự ngủ, nhả lock, không tốn CPU
        }
        Order order = queue.poll();
        notifyAll(); // báo cho producer đang chờ (nếu queue từng đầy) biết đã có chỗ trống
        return order;
    }
}
```

Điểm mấu chốt: khi `queue.isEmpty()` đúng, `take()` gọi `wait()` — thread consumer LẬP TỨC nhả
lock và chuyển sang trạng thái ngủ, không tiêu tốn CPU cycle nào cho tới khi có `notifyAll()` từ
`put()`. Ngược lại với busy-wait, nơi CPU vẫn chạy vòng lặp kiểm tra dù không có gì để làm.

## Result (Kết quả) — số liệu lý thuyết + số liệu lab mới nhất

Bảng dưới đây vẫn là mô hình lý thuyết để giải thích bản chất của busy-wait vs blocking wait. Sau
khi Step 5 có code thật, simulator local đã xác nhận đúng xu hướng: BUGGY nhận đúng order nhưng
phải quay vòng rất nhiều lần (`spinCount`), còn FIXED chỉ `wait()` một lần rồi được `notifyAll()`.

| Cách tiếp cận | CPU usage của riêng thread chờ (ước lượng minh họa) | Độ trễ phát hiện có việc mới |
| --- | --- | --- |
| Busy-wait (vòng lặp rỗng, không sleep) | Gần 100% của 1 CPU core, LIÊN TỤC kể cả khi không có việc | Gần như tức thời (nhưng phải trả giá bằng CPU) |
| Busy-wait + `Thread.sleep(5)` mỗi vòng | Giảm đáng kể so với không sleep, nhưng vẫn > 0% liên tục do phải tỉnh dậy kiểm tra định kỳ | Trung bình ~2,5ms (một nửa thời gian sleep), dao động ngẫu nhiên |
| `wait()`/`notify()` | Gần 0% khi không có việc — thread thực sự không được CPU scheduler cấp thời gian chạy trong lúc ngủ | Gần như tức thời khi có `notify()` — thread được đánh thức ngay khi có event, không phải chờ tới "lượt kiểm tra" tiếp theo |

**Việc còn nên làm nếu muốn nâng benchmark lên mức production hơn**: đo thêm % CPU usage thật của
JVM process qua metric/OS tool khi chạy busy-wait vs wait/notify trong cùng thời lượng, và đo độ
trễ từ lúc `put()` tới lúc `take()` xử lý xong bằng `System.nanoTime()`.

## Trade-off (Những điều phải đánh đổi)

1. **Đổi "tiết kiệm CPU" lấy "độ phức tạp coordination cao hơn hẳn".** Busy-wait chỉ cần 1 vòng
   `while` đơn giản, ai đọc cũng hiểu ngay. `wait()/notify()` đòi hỏi hiểu đúng nhiều quy tắc tinh
   vi cùng lúc: phải gọi trong `synchronized`, phải dùng `while` chứ không phải `if` (spurious
   wakeup), phải nhớ gọi `notifyAll()` chứ không chỉ `notify()` khi có NHIỀU loại thread đang chờ
   những điều kiện khác nhau (nếu chỉ gọi `notify()`, có thể vô tình đánh thức nhầm 1 thread đang
   chờ điều kiện KHÁC, trong khi thread đúng cần được đánh thức vẫn tiếp tục ngủ — một bug rất khó
   phát hiện vì hệ thống trông như bị "treo ngẫu nhiên" không rõ lý do).
2. **`notify()` vs `notifyAll()` — một đánh đổi cụ thể cần cân nhắc mỗi lần dùng.** `notify()`
   chỉ đánh thức ĐÚNG 1 thread (ngẫu nhiên trong wait set) — hiệu quả hơn nếu chắc chắn mọi thread
   đang chờ đều tương đương nhau và chỉ cần 1 thread xử lý. Nhưng nếu chọn nhầm dùng `notify()`
   trong khi có nhiều nhóm thread chờ các điều kiện khác nhau trên cùng 1 object, thread bị đánh
   thức "nhầm" có thể kiểm tra lại điều kiện của nó (vẫn sai) rồi `wait()` lại ngay — trong khi
   thread lẽ ra cần được đánh thức vẫn tiếp tục chờ vô thời hạn (missed signal). `notifyAll()` an
   toàn hơn (đánh thức tất cả, ai đủ điều kiện thì chạy tiếp, ai chưa đủ thì `wait()` lại) nhưng
   tốn hiệu năng hơn vì đánh thức nhiều thread không cần thiết rồi phần lớn lại ngủ tiếp ngay.
3. **`wait()/notify()` gắn chặt với `synchronized`, không dùng được với `ReentrantLock`.** Đây là
   một giới hạn thiết kế: `wait()/notify()` là phương thức của `Object`, chỉ hoạt động cùng
   monitor lock của `synchronized`. Khi hệ thống cần các khả năng nâng cao hơn của `Lock` (Step
   11) như `tryLock()` hay timeout, không thể trộn lẫn `wait()/notify()` vào đó được — đây chính
   là lý do JDK cung cấp `Condition` (học ở Step 11) — bản tương đương của `wait()/notify()`
   nhưng gắn với `Lock` thay vì `synchronized` (`condition.await()` ~ `wait()`,
   `condition.signal()`/`signalAll()` ~ `notify()`/`notifyAll()`). Điểm mạnh hơn hẳn của
   `Condition`: một `Lock` có thể tạo ra NHIỀU `Condition` độc lập (ví dụ 1 điều kiện riêng cho
   "queue không rỗng" dành cho consumer, 1 điều kiện khác riêng cho "queue chưa đầy" dành cho
   producer) — trong khi `synchronized` chỉ có đúng 1 "wait set" chung cho mọi mục đích chờ trên
   cùng 1 object, buộc phải dùng `notifyAll()` để tránh bug missed-signal như mô tả ở điểm 2.
4. **Không phải lúc nào "chờ" cũng là thiết kế tốt nhất.** Nếu hệ thống có RẤT NHIỀU cặp
   producer-consumer, mỗi cặp tự quản lý `wait()/notify()` riêng, độ phức tạp code tăng nhanh.
   Đây là lý do JDK cung cấp sẵn các cấu trúc dữ liệu cao cấp hơn như `BlockingQueue` (Step 10) —
   đã đóng gói sẵn toàn bộ logic `wait()/notify()` này bên trong, không cần tự viết tay.
5. **Kết luận của Step 5**: chuyển từ polling sang event-driven waiting luôn là hướng đi đúng khi
   cần tiết kiệm CPU cho các thread chờ đợi lâu dài — nhưng cái giá phải trả là độ phức tạp
   coordination logic tăng lên đáng kể, và dễ mắc các bug tinh vi (spurious wakeup, missed signal,
   quên `notifyAll()`) nếu không hiểu đúng và đầy đủ các quy tắc của `wait()/notify()`.
