Bạn nên học theo 1 project xuyên suốt:

Order Service

Ban đầu xử lý order đơn giản. Sau đó thêm payment, inventory, email, Kafka, retry, timeout, cache, batch job. Mỗi lần hệ thống gặp lỗi mới, bạn học thêm 1 component concurrency để sửa lỗi đó.

Java có concurrency từ language level và thư viện chuẩn. Từ Java 5, nhóm API java.util.concurrent được thêm để xử lý các bài toán concurrency ở level cao hơn. Executor sinh ra để tách "task cần chạy" khỏi "thread chạy task đó". CompletableFuture dùng để xử lý flow async theo nhiều stage. Virtual thread trong Java 21 giúp viết concurrent code dễ hơn cho workload I/O cao. ([Oracle Docs][1])

Lộ trình này được chia thành 8 PHASE, đi từ nền tảng thread đến production Spring Boot. Mỗi phase có mục tiêu rõ ràng, không học phase sau khi chưa xong phase trước.

LỘ TRÌNH TỔNG QUAN

| Phase | Vấn đề bạn gặp                                | Component học                                          | Mục tiêu hiểu                    |
| ----- | --------------------------------------------- | ------------------------------------------------------ | --------------------------------- |
| 1     | Nền tảng thread và shared state                | Thread, Runnable, synchronized, volatile, Atomic, wait/notify, deadlock, JMM | Hiểu bản chất race condition, visibility, monitor |
| 2     | Quản lý thread và lấy kết quả async            | ExecutorService, Callable, Future, executor pitfalls, BlockingQueue | Quản lý pool đúng cách, tránh OOM |
| 3     | Lock nâng cao và collection thread-safe        | ReentrantLock, ReadWriteLock, StampedLock, ConcurrentHashMap, ThreadLocal | Kiểm soát locking tốt hơn synchronized |
| 4     | Coordination giữa nhiều thread                 | CountDownLatch, Semaphore, CyclicBarrier                | Nhiều task chờ nhau đúng cách     |
| 5     | Compose nhiều async flow                       | CompletableFuture, ScheduledExecutorService             | Gọi song song, retry, schedule    |
| 6     | Xử lý CPU-heavy và dừng task an toàn           | ForkJoinPool, RecursiveTask, interrupt, timeout, shutdown | Chia nhỏ bài toán, cancel sạch  |
| 7     | Backend traffic lớn, nhiều I/O                 | Virtual Thread, Structured Concurrency                  | Scale blocking I/O hiện đại       |
| 8     | Production Spring Boot                         | @Async, pool sizing, MDC, transaction                   | Áp dụng vào service thật          |

GHI CHÚ QUAN TRỌNG TRƯỚC KHI HỌC: KHÔNG PHẢI STEP NÀO CŨNG LÀ "BUG CẦN SỬA"

Nhiều step trong lộ trình này không phải kiểu "code sai -> code đúng" mà là "code chạy đúng
nhưng dài dòng/tốn tài nguyên -> code gọn hơn/tiết kiệm hơn". Cái ĐƯỢC và cái MẤT ở đây là về
CODING STYLE và BEST PRACTICE, không phải về tính đúng sai. Nhầm lẫn 2 loại này khiến việc học
bị lệch trọng tâm: bạn có thể tốn công "stress test" một thứ vốn dĩ không có gì để chứng minh
sai/đúng (ví dụ ThreadLocal, CompletableFuture), hoặc ngược lại chủ quan bỏ qua 1 bug thật chỉ
vì nó không "trông giống bug" (ví dụ Step 9 - executor tưởng an toàn nhưng vẫn OOM).

Mỗi step dưới đây có khối ">>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG <<<" ngay đầu, phân loại theo 3
nhóm:

| Ký hiệu | Ý nghĩa | Cách chứng minh phù hợp |
| ------- | ------- | ------------------------ |
| 🔴 BUG THẬT | Code cũ cho kết quả SAI, CRASH thật, hoặc TREO vĩnh viễn - có "đúng" và "sai" rõ ràng | Stress test / load test đồng thời để tái hiện lỗi thật (như đã làm trong concurrency-lab cho Step 1-4; Step 9 nên làm tương tự khi có thời gian) |
| 🟡 HIỆU NĂNG / TRADE-OFF | Cả 2 cách đều cho kết quả ĐÚNG, chỉ khác nhau về tốc độ, khả năng scale, hoặc mức độ phức tạp cần đánh đổi để lấy hiệu năng | Benchmark (đo thời gian/throughput), KHÔNG gọi cách chậm hơn là "bug" |
| 🟢 CHẤT LƯỢNG CODE / ENABLER | Không có gì để "test sai/đúng" bằng runtime - giá trị nằm ở việc code NGẮN hơn, DỄ ĐỌC hơn, ÍT RỦI RO VIẾT SAI hơn, hoặc làm được việc mà cách cũ phải viết rất dài để làm | So sánh SỐ DÒNG CODE và độ phức tạp giữa 2 cách viết, không cần stress test |

Danh sách phân loại toàn bộ 22 step (tổng hợp nhanh, xem chi tiết lý do trong từng STEP bên dưới):

| Step | Chủ đề | Phân loại |
| ---- | ------ | --------- |
| 1  | Sequential vs Thread+join                    | 🟡 Hiệu năng |
| 2  | Raw Thread vs ExecutorService                | 🔴 Bug thật (resource-safety) |
| 3  | Race condition vs AtomicInteger              | 🔴 Bug thật (correctness) |
| 4  | volatile/Atomic visibility                   | 🔴 Bug thật nhưng khó tái hiện ổn định (flaky) |
| 5  | wait/notify vs busy-wait                     | 🟢 Chất lượng code / hiệu năng CPU |
| 6  | Deadlock/lock ordering                       | 🔴 Bug thật (liveness) |
| 7  | JMM / happens-before                         | 🟢 Lý thuyết nền tảng (không demo runtime) |
| 8  | Callable/Future                              | 🟢 Enabler (Runnable không làm được) |
| 9  | Executor pitfalls (OOM do unbounded queue)   | 🔴 Bug thật (resource-safety) |
| 10 | BlockingQueue producer-consumer              | 🔴 Bug thật + 🟢 Chất lượng code |
| 11 | ReentrantLock/ReadWriteLock vs synchronized  | 🟢 Enabler (thêm khả năng, không sửa lỗi) |
| 12 | StampedLock                                  | 🟡 Hiệu năng hẹp (ví dụ điển hình "được-mất") |
| 13 | ConcurrentHashMap vs HashMap                 | 🔴 Bug thật (correctness/crash) |
| 14 | ThreadLocal                                  | 🟢 Chất lượng code + 🔴 Bug thật nếu dùng static field thay thế |
| 15 | CountDownLatch/Semaphore/CyclicBarrier        | 🟢 Chất lượng code (thay thế wait/notify thủ công) |
| 16 | CompletableFuture                             | 🟡 Hiệu năng (song song hóa) + 🟢 Chất lượng code (compose) |
| 17 | ScheduledExecutorService (retry)              | 🟢 Enabler (tránh block request thread) |
| 18 | ForkJoinPool/RecursiveTask                    | 🟡 Hiệu năng (CPU-bound) |
| 19 | interrupt/timeout/shutdown                    | 🔴 Bug thật (resource-leak) |
| 20 | Virtual Thread                                | 🟡 Hiệu năng/scale (không phải bug của platform thread) |
| 21 | Structured Concurrency                        | 🟢 Chất lượng code (thay thế quản lý cancel thủ công) |
| 22 | Spring Boot production                        | Tổng hợp - áp dụng thực tế |

### Câu chuyện STAR ngắn cho từng step

Đây là bản tóm tắt theo kiểu kể chuyện để bạn thấy “bối cảnh -> mục tiêu -> hành động -> kết quả” cho từng step trước khi đi vào chi tiết kỹ thuật.

- Step 1 — S: Hệ thống order phải đi qua nhiều bước tốn thời gian (trừ kho, thanh toán, gửi email). T: Giảm thời gian xử lý cho cùng một batch order. A: Chạy các bước không phụ thuộc nhau song song bằng Thread+join. R: Tổng thời gian xử lý giảm rõ rệt.
- Step 2 — S: Traffic tăng lên, mỗi request tạo thread mới khiến hệ thống sắp hết tài nguyên. T: Giữ app ổn định khi tải cao. A: Thay raw Thread bằng ExecutorService pool cố định. R: Thread count bị giới hạn, nguy cơ crash vì thiếu resource giảm đáng kể.
- Step 3 — S: Nhiều thread cùng tăng một counter để đếm order thành công. T: Đảm bảo kết quả đúng. A: Bảo vệ shared state bằng synchronized/AtomicInteger. R: Counter không còn bị mất update nữa.
- Step 4 — S: Một background worker cần dừng khi service shutdown nhưng có thể không thấy tín hiệu. T: Dừng worker đúng lúc. A: Dùng volatile/Atomic cho flag điều khiển. R: Worker dừng đúng và không chạy vô hạn.
- Step 5 — S: Consumer đang chờ order mới nhưng vòng lặp busy-wait tốn CPU. T: Giảm tải CPU mà vẫn nhận được event đúng lúc. A: Dùng wait/notify thay busy-wait. R: CPU thấp hơn, hệ thống vẫn xử lý đúng.
- Step 6 — S: Hai giao dịch cố tình lock hai tài nguyên theo thứ tự ngược nhau. T: Tránh deadlock. A: Thống nhất thứ tự lock cố định (lock ordering) HOẶC dùng tryLock kèm timeout - 2 cách khác nhau cho cùng mục tiêu. R: Hệ thống không treo giữa chừng nữa, dù mỗi cách có đánh đổi riêng (xem context.md).
- Step 7 — S: Một demo có vẻ “đúng” trên máy phát triển nhưng khó giải thích vì sao. T: Hiểu đúng nền tảng JMM. A: Học happens-before và các nguyên tắc visibility. R: Bạn biết khi nào code an toàn và khi nào cần thêm đồng bộ.
- Step 8 — S: Một task async cần trả kết quả về cho caller. T: Lấy kết quả sau khi task chạy xong. A: Dùng Callable/Future. R: Flow async trở nên có cấu trúc và dễ kiểm soát.
- Step 9 — S: Queue nhiều task tăng nhanh nhưng executor vẫn nhận thêm mà không giới hạn. T: Tránh OOM và backlog không kiểm soát. A: Dùng bounded queue + rejection policy. R: Hệ thống có backpressure thay vì sập.
- Step 10 — S: Producer và consumer cần trao đổi dữ liệu giữa nhiều thread. T: Không để data race hoặc mất task. A: Dùng BlockingQueue làm đường dây trung gian. R: Việc sản xuất và tiêu thụ diễn ra trơn tru.
- Step 11 — S: Một service đọc dữ liệu rất nhiều nhưng ghi ít. T: Cải thiện throughput mà vẫn an toàn. A: Dùng ReadWriteLock/ReentrantLock. R: Đọc có thể chạy song song nhiều hơn.
- Step 12 — S: Một workload đọc nhiều và ghi ít nhưng cần tốc độ cao. T: Tìm cách tối ưu hơn synchronized. A: Dùng StampedLock. R: Độ phức tạp tăng nhưng có thể tăng hiệu năng ở một số trường hợp.
- Step 13 — S: HashMap bị hỏng khi nhiều thread update cùng lúc. T: Giữ dữ liệu đúng. A: Dùng ConcurrentHashMap. R: Bản đồ dữ liệu vẫn an toàn khi concurrent.
- Step 14 — S: Mỗi request cần giữ một context riêng (user/session) khi chạy trên thread pool. T: Tránh rò dữ liệu giữa request. A: Dùng ThreadLocal. R: Mỗi request có dữ liệu context riêng của nó.
- Step 15 — S: Nhiều worker cần cùng chờ một điểm bắt đầu hoặc điểm hoàn tất. T: Đồng bộ workflow. A: Dùng CountDownLatch/Semaphore/CyclicBarrier. R: Các bước phối hợp với nhau đúng thời điểm.
- Step 16 — S: Flow async gồm nhiều stage phụ thuộc nhau và cần compose. T: Viết code dễ đọc hơn. A: Dùng CompletableFuture. R: Pipeline async trở nên rõ ràng và linh hoạt.
- Step 17 — S: Service cần retry sau lỗi network nhưng không muốn block request thread. T: Thực hiện retry ở background. A: Dùng ScheduledExecutorService. R: Request không bị treo và retry vẫn diễn ra.
- Step 18 — S: Một bài toán CPU-heavy cần chia nhỏ và parallelize. T: Tăng throughput. A: Dùng ForkJoinPool/RecursiveTask. R: Công việc được phân tán hiệu quả hơn.
- Step 19 — S: Một task chạy lâu bị hủy giữa chừng. T: Dừng task sạch sẽ và giải phóng tài nguyên. A: Dùng interrupt/timeout/shutdown. R: Không leak thread hoặc resource.
- Step 20 — S: Service có rất nhiều request I/O-bound nhưng platform thread quá đắt. T: Scale tốt hơn. A: Dùng Virtual Thread. R: Có thể xử lý nhiều kết nối hơn với code đơn giản hơn.
- Step 21 — S: Nhiều subtask con cần chạy cùng nhau và cancel theo nhóm. T: Quản lý lifecycle async rõ ràng. A: Dùng Structured Concurrency. R: Code dễ reason về và cleanup đúng lúc.
- Step 22 — S: Service production cần vừa chạy đúng, vừa dễ debug và vận hành. T: Áp dụng concurrency vào hệ thống thực tế. A: Kết hợp @Async, pool sizing, MDC, transaction. R: Hệ thống ổn định hơn khi traffic tăng.

=====================================================================
PHASE 1: NỀN TẢNG THREAD VÀ SHARED STATE (Tuần 1)
=====================================================================

STEP 1: Code tuần tự quá chậm, cần chạy song song

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: 🟡 HIỆU NĂNG (không phải bug đúng/sai). Code tuần tự KHÔNG sai, nó vẫn cho ra kết quả
đúng 100%. Vấn đề chỉ là chậm hơn mức cần thiết khi 3 việc độc lập với nhau hoàn toàn có thể
chạy song song. Nên đo bằng benchmark (so sánh thời gian xử lý), không nên gọi bản tuần tự là
"bug".
Học được gì: cách nhận diện 2 đoạn code có ĐỘC LẬP DỮ LIỆU với nhau hay không (điều kiện bắt
buộc để chạy song song an toàn) - inventory và payment không đọc/ghi chung biến nào nên chạy
song song không có rủi ro race condition.
Giúp ích gì: giảm latency cho các luồng xử lý có nhiều I/O độc lập (gọi nhiều service khác
nhau) - áp dụng trực tiếp được vào flow đặt hàng, thanh toán, hoặc bất kỳ chỗ nào gọi nhiều
API không phụ thuộc nhau.
<<<

Vấn đề:

Khi tạo order, bạn gọi 3 việc:

1. Trừ kho
2. Thanh toán
3. Gửi email

Nếu mỗi việc mất 1 giây, tổng là 3 giây.

Code ban đầu:

```java
public void placeOrder() {
    reserveInventory();
    chargePayment();
    sendEmail();
}
```

Giải pháp đầu tiên: Thread.

```java
public void placeOrder() throws InterruptedException {
    Thread inventoryThread = new Thread(() -> reserveInventory());
    Thread paymentThread = new Thread(() -> chargePayment());

    inventoryThread.start();
    paymentThread.start();

    inventoryThread.join();
    paymentThread.join();

    sendEmail();
}
```

Bạn học được:

| Concept  | Sinh ra để làm gì               |
| -------- | -------------------------------- |
| Thread   | Đại diện cho 1 luồng chạy riêng  |
| Runnable | Đóng gói việc cần chạy           |
| start()  | Bắt đầu thread mới               |
| join()   | Chờ thread khác chạy xong        |

Vòng đời của 1 Thread (Thread.State):

Đoạn code trên vừa tạo ra thread bằng `new Thread(...)`, gọi `.start()`, rồi gọi `.join()`. Trước khi
đi tiếp sang các step sau, cần hiểu rõ 1 thread thực sự "sống" qua những trạng thái nào - vì các tên
trạng thái này sẽ quay lại liên tục trong suốt lộ trình (Step 3 khi lock bị tranh chấp, Step 5 với
wait/notify, Step 6 khi phân biệt deadlock/livelock/starvation, và công cụ đọc thread dump ở roadmap
cuối tài liệu). Nếu bỏ qua phần này, các step sau sẽ dùng từ "BLOCKED", "WAITING" như thể bạn đã biết
sẵn, trong khi thực ra chưa ai định nghĩa rõ.

Java biểu diễn vòng đời này bằng enum `Thread.State`, đúng 6 giá trị, không hơn không kém:

| Trạng thái     | Khi nào thread ở trạng thái này                                                                                                                    |
| -------------- | --------------------------------------------------------------------------------------------------------------------------------------------------- |
| `NEW`            | Đã gọi `new Thread(...)` nhưng CHƯA gọi `.start()` - object đã tồn tại trong bộ nhớ nhưng chưa thực sự chạy dòng code nào                              |
| `RUNNABLE`       | Đã gọi `.start()`; đang thực thi HOẶC đang xếp hàng chờ được cấp CPU (JVM gộp chung 2 trường hợp này thành 1 trạng thái - "ai chạy trước" là việc của OS scheduler, Java không phân biệt) |
| `BLOCKED`        | Đang chờ để LẤY ĐƯỢC 1 monitor lock (`synchronized`) mà thread khác đang giữ - khái niệm này xuất hiện thật từ Step 3                                  |
| `WAITING`        | Đang chờ VÔ THỜI HẠN vì gọi `wait()` (không tham số), `join()` (không tham số), hoặc `LockSupport.park()` - phải có thread khác `notify()`/chạy xong/`unpark()` thì mới tỉnh lại được |
| `TIMED_WAITING`  | Giống `WAITING` nhưng có giới hạn thời gian: `Thread.sleep(ms)`, `wait(ms)`, `join(ms)`, `Lock.tryLock(timeout)` - tự tỉnh dậy khi hết giờ dù không ai đánh thức |
| `TERMINATED`     | `run()` đã chạy xong (bình thường hoặc vì exception) - trạng thái này VĨNH VIỄN, không thể gọi lại `.start()` lần 2 (ném `IllegalThreadStateException`) |

Chiếu đúng vào code Step 1 vừa viết ở trên:

1. `new Thread(() -> reserveInventory())` → thread `inventoryThread` đang ở trạng thái `NEW`.
2. `inventoryThread.start()` → chuyển sang `RUNNABLE` (được phép chạy; còn có thực sự đang chiếm CPU
   hay không tại một thời điểm cụ thể là do OS quyết định, Java không hứa hẹn điều đó).
3. Dòng `inventoryThread.join()` KHÔNG làm đổi trạng thái của `inventoryThread` - nó làm thread ĐANG
   GỌI `join()` (tức main thread) chuyển sang `WAITING`, chờ `inventoryThread` chạy xong. Đây là điểm
   dễ hiểu nhầm nhất khi mới học: `join()` đổi trạng thái của thread GỌI nó, không phải thread được
   join.
4. Khi `reserveInventory()` chạy xong, `inventoryThread` chuyển sang `TERMINATED`; main thread lúc đó
   mới thoát khỏi `WAITING` và chạy tiếp dòng kế tiếp (`paymentThread.join()`).

Xem trạng thái thật của 1 thread bằng code: `thread.getState()` trả về đúng 1 trong 6 giá trị trên. Ở
tầm production, cách xem NHANH trạng thái của TẤT CẢ thread trong JVM cùng lúc là lấy thread dump
(`jstack <pid>`, hoặc gọi `Thread.getAllStackTraces()` trong code) - mỗi thread trong thread dump đều
in kèm đúng tên trạng thái này, ví dụ dòng `java.lang.Thread.State: BLOCKED (on object monitor)`. Đây
chính là công cụ sẽ dùng để chẩn đoán deadlock ở Step 6, và được nhắc lại chi tiết hơn ở mục
"Concurrency testing" trong roadmap cuối tài liệu.

Lưu ý quan trọng - đừng biến `getState()` thành công cụ điều khiển logic: trạng thái thread chỉ là 1
ảnh chụp tức thời (snapshot). Giữa lúc bạn gọi `getState()` và lúc bạn dùng kết quả đó để quyết định
bước tiếp theo, thread hoàn toàn có thể đã đổi sang trạng thái khác - đây là một dạng race condition
khác, giữa "đọc trạng thái" và "hành động dựa trên trạng thái đó". Vì vậy `getState()` chỉ nên dùng để
QUAN SÁT/DEBUG (log, thread dump, dashboard giám sát), không nên dùng để thay thế `join()` (ví dụ viết
`while (thread.getState() != Thread.State.TERMINATED) {}` để "chờ thread xong" vừa là busy-wait tốn
CPU vô ích - lý do sẽ học kỹ ở Step 5 - vừa kém chính xác hơn hẳn so với gọi thẳng `join()`).

Bài tập:

Viết chương trình gọi 3 method giả lập bằng Thread.sleep(1000). Đo thời gian chạy tuần tự và chạy bằng thread.

(Mở rộng) Thêm các dòng in `inventoryThread.getState()` tại 4 thời điểm: ngay sau `new Thread(...)`,
ngay sau `.start()`, trong lúc `Thread.sleep(1000)` bên trong `reserveInventory()` đang chạy (gợi ý:
`Thread.sleep(500)` ở main thread trước khi in để canh đúng lúc), và sau khi `.join()` kết thúc. Bạn
sẽ tự thấy rõ chuỗi `NEW → RUNNABLE → TIMED_WAITING → TERMINATED` diễn ra ngay trong chính code mình
vừa viết, thay vì chỉ đọc lý thuyết suông.

STEP 2: Tạo thread thủ công làm app khó kiểm soát

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: 🔴 BUG THẬT (resource-safety bug, nên stress test). Khác Step 1, đây KHÔNG chỉ là vấn đề
hiệu năng - tạo thread không giới hạn có thể dẫn tới crash thật (OutOfMemoryError: unable to
create native thread) khi tải đủ cao. Đây là bug đáng để chứng minh bằng tải đồng thời thật,
không phải lý thuyết suông.
Học được gì: OS thread là tài nguyên GIỚI HẠN (mỗi thread tốn ~1MB stack + thời gian context-
switch), không phải "cứ new Thread() là miễn phí". ExecutorService không phải để "code gọn
hơn" mà để ĐẶT TRẦN rõ ràng cho tài nguyên được dùng. Lưu ý: pool cố định mới chỉ đặt trần cho
SỐ THREAD, chưa đặt trần cho SỐ TASK xếp hàng chờ - đây là khoảng trống sẽ lộ ra ở Step 9.
Giúp ích gì: mọi service production xử lý traffic thật đều cần trả lời được câu hỏi "worst
case tôi tốn tối đa bao nhiêu thread/memory" - pool cố định giúp trả lời câu hỏi đó, tránh 1
đợt traffic tăng đột biến làm sập cả service (không chỉ riêng request đó).
<<<

Vấn đề mới:

Nếu mỗi request tạo 3 thread mới, 1.000 request có thể tạo 3.000 thread. App dễ hết memory, context switching cao, khó shutdown.

Code xấu:

```java
for (int i = 0; i < 1000; i++) {
    new Thread(() -> processOrder()).start();
}
```

Giải pháp: ExecutorService.

```java
ExecutorService executor = Executors.newFixedThreadPool(10);

for (int i = 0; i < 1000; i++) {
    executor.submit(() -> processOrder());
}

executor.shutdown();
```

Bạn học được:

| Concept         | Sinh ra để làm gì   |
| --------------- | -------------------- |
| ExecutorService | Quản lý pool thread  |
| submit()        | Gửi task vào pool    |
| fixedThreadPool | Giới hạn số thread   |
| shutdown()      | Dừng nhận task mới   |

Lưu ý quan trọng (đừng vội nghĩ đã "an toàn tuyệt đối"): `Executors.newFixedThreadPool(10)` giới
hạn ĐÚNG số THREAD tối đa là 10, nhưng bên trong nó dùng `LinkedBlockingQueue` KHÔNG GIỚI HẠN dung
lượng (unbounded) để xếp hàng các task chưa chạy được. Nếu 1.000.000 task được submit dồn dập
trong khi pool chỉ xử lý kịp một phần nhỏ, 999.990+ task còn lại sẽ nằm chờ trong queue này, mỗi
task giữ tham chiếu object (Order, Payment...) trong bộ nhớ - RAM vẫn có thể tăng dần tới
OutOfMemoryError dù số THREAD chưa bao giờ vượt quá 10. Nói cách khác: Step 2 mới chỉ giải quyết
"số thread không kiểm soát", CHƯA giải quyết "số task xếp hàng không kiểm soát" - đây chính xác là
bug sẽ được mổ xẻ kỹ ở Step 9 (executor pitfalls). Đừng nhầm lẫn "đã dùng ExecutorService" với "đã
an toàn hoàn toàn" - phải kiểm tra CẢ pool size LẪN queue capacity.

Bài tập:

Tạo 100 order. Chỉ cho phép 5 order chạy cùng lúc.

STEP 3: Nhiều thread sửa chung dữ liệu làm kết quả sai

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: 🔴 BUG THẬT (correctness bug, nên stress test). Đây là ví dụ rõ ràng nhất về "đúng/sai":
count++ không atomic, dưới tải đồng thời kết quả cuối cùng SAI so với số lần gọi thực tế. Không
có "trade-off" ở đây - nếu cần đếm đúng dưới nhiều thread, code không đồng bộ ĐƠN GIẢN LÀ SAI.
(Lưu ý: một khi ĐÃ chọn đồng bộ hóa, GIỮA các cách đồng bộ hóa với nhau - `synchronized` vs
`AtomicInteger` - lại CÓ trade-off, nhưng đó là trade-off về hiệu năng giữa 2 cách đều ĐÚNG, khác
hẳn với "đồng bộ vs không đồng bộ" là đúng/sai rõ ràng.)
Học được gì: phân biệt được "code chạy không lỗi" (không exception) với "code cho kết quả
đúng" (correctness) - đây là 2 khái niệm khác nhau. Nhiều bug concurrency không ném exception
gì cả, chỉ âm thầm cho ra số liệu sai.
Giúp ích gì: mọi bộ đếm/số dư/tồn kho dùng chung giữa nhiều thread (ví dụ đếm số lượng còn lại
của 1 sản phẩm, số dư tài khoản) đều cần cơ chế đồng bộ đúng - nếu không, hệ thống có thể bán
vượt tồn kho hoặc trừ tiền sai mà KHÔNG hề có log lỗi nào để phát hiện.
<<<

Vấn đề mới:

Bạn cần đếm số order xử lý thành công.

Code tưởng đúng nhưng sai:

```java
class Counter {
    private int count = 0;

    public void increment() {
        count++;
    }

    public int getCount() {
        return count;
    }
}
```

Vì count++ không phải 1 hành động. Nó gồm đọc, cộng, ghi. Hai thread có thể đọc cùng 1 giá trị và ghi đè nhau.

Trước khi xem giải pháp, cần hiểu 1 khái niệm nền tảng: LOCK LÀ GÌ?

Lock là một cơ chế đảm bảo tại một thời điểm, chỉ đúng 1 thread được chạy trong đoạn code "nhạy
cảm" (gọi là critical section - đoạn code đụng vào dữ liệu dùng chung giữa nhiều thread); mọi
thread khác muốn vào cùng đoạn đó đều phải CHỜ (bị block) tới khi thread đang giữ lock đi ra. Đây
chính xác là lúc JVM chuyển trạng thái của (các) thread đang chờ đó thành `BLOCKED` - trạng thái đã
giới thiệu ở phần "Vòng đời của 1 Thread" trong Step 1. Từ Step 3 trở đi, `BLOCKED` không còn là lý
thuyết suông nữa - bạn sẽ thấy nó xuất hiện thật trong thread dump bất cứ khi nào có tranh chấp lock.
`synchronized` là cách lấy lock có sẵn trong chính ngôn ngữ Java (gọi là "monitor lock"/"intrinsic
lock") - mỗi object Java đều tự mang theo 1 lock ẩn, từ khóa `synchronized` chỉ là cú pháp để
"mượn" lock đó trong lúc chạy đoạn code cần bảo vệ.

Tên gọi TỔNG QUÁT hơn cho đúng khái niệm "lock nhị phân, ai giữ thì người khác phải chờ" này -
không riêng gì Java - là MUTEX (viết tắt của "mutual exclusion" - loại trừ lẫn nhau). Nếu bạn từng
nghe qua C/C++ (`pthread_mutex_t`), Python (`threading.Lock`), hay môn hệ điều hành, "mutex" chính
là cái tên phổ quát mà `synchronized`/`ReentrantLock` của Java đang hiện thực. Một điểm cần phân
biệt rõ về thuật ngữ: `synchronized` trong Java về kỹ thuật là một MONITOR - nó gói sẵn 1 mutex
CỘNG THÊM 1 "phòng chờ" (wait-set) để hỗ trợ `wait()`/`notify()` (học ở Step 5); còn "mutex" đúng
nghĩa hẹp chỉ là phần khóa loại trừ lẫn nhau, tự nó không mang theo cơ chế chờ/đánh thức nào cả.

`synchronized` KHÔNG PHẢI là cách duy nhất để giải quyết bài toán "đếm đúng dưới nhiều thread".
Có 2 hướng đi hoàn toàn khác nhau cho CÙNG 1 mục tiêu, và nên biết cả hai để so sánh thay vì học
thuộc 1 cách duy nhất:

Giải pháp 1: `synchronized` (dùng LOCK - chặn/block thread khác trong lúc 1 thread đang tăng counter).

```java
class Counter {
    private int count = 0;

    public synchronized void increment() {
        count++;
    }

    public synchronized int getCount() {
        return count;
    }
}
```

Giải pháp 2: `AtomicInteger` (LOCK-FREE - dùng CAS/compare-and-swap ở tầng CPU, KHÔNG chặn thread
nào cả; thread nào "thua" trong lần ghi thì tự đọc lại giá trị mới và thử ghi lại, không hề bị
block hay ngủ).

```java
class Counter {
    private final AtomicInteger count = new AtomicInteger(0);

    public void increment() {
        count.incrementAndGet();
    }

    public int getCount() {
        return count.get();
    }
}
```

CAS (Compare-And-Swap) hoạt động thế nào? Đây là 1 lệnh có sẵn ở tầng CPU (không phải code Java
thuần túy), nhận 3 tham số: (1) địa chỉ ô nhớ cần sửa, (2) giá trị MONG ĐỢI hiện đang có ở đó, (3)
giá trị MỚI muốn ghi vào. CPU so sánh giá trị thực tế trong ô nhớ với giá trị mong đợi:

- Nếu KHỚP: ghi giá trị mới vào ngay và báo thành công. Toàn bộ "so sánh rồi ghi" này xảy ra như
  1 hành động không thể chia cắt (atomic) - không thread nào có thể xen vào giữa lúc so sánh và
  lúc ghi.
- Nếu KHÔNG khớp (nghĩa là có thread khác đã tranh thủ đổi giá trị trước): CAS báo thất bại, không
  ghi gì cả.

`AtomicInteger.incrementAndGet()` bên trong chỉ là 1 vòng lặp retry dùng CAS:

```
do {
    old = đọc giá trị hiện tại;
    new = old + 1;
} while (CAS(old, new) thất bại); // thất bại thì đọc lại giá trị mới nhất và thử lại từ đầu
```

Đây chính là lý do CAS không cần ai "chờ" cả (lock-free): thread thua chỉ tốn công thử lại một lần
nữa, không bị block/ngủ như khi dùng mutex. Đánh đổi lại, dưới tranh chấp rất cao, số lần retry có
thể tăng vọt (xem số liệu Result bên dưới). CAS còn 1 cạm bẫy nổi tiếng gọi là ABA problem (giá trị
đổi từ A sang B rồi quay lại A khiến CAS tưởng nhầm là "không có gì thay đổi") - xem thêm ở mục
"Roadmap nâng cao" cuối tài liệu (Lock-free programming, `AtomicStampedReference`).

Một biến thể đáng biết: nếu chỉ cần ĐẾM/CỘNG DỒN (không cần đọc giá trị chính xác tức thời trong
lúc thread khác đang ghi), JDK có `LongAdder` (cùng package `java.util.concurrent.atomic`) - thường
nhanh hơn `AtomicInteger`/`AtomicLong` nhiều lần dưới tranh chấp cực cao, vì nó chia bộ đếm thành
nhiều "cell" nội bộ (các thread có xu hướng cộng vào các cell khác nhau, giảm tranh chấp CAS trên
CÙNG 1 ô nhớ), chỉ cộng dồn các cell lại thành 1 số khi gọi `sum()`. Đánh đổi: `sum()` không phải
là 1 snapshot atomic tuyệt đối nếu có thread khác đang `add()` cùng lúc (kết quả có thể lệch nhẹ
ngay tại thời điểm đọc) - phù hợp để đếm số liệu thống kê (request count, hit count, số lần retry)
hơn là số dư tài khoản cần chính xác tuyệt đối tại MỌI thời điểm đọc.

Cả 2 giải pháp đều cho kết quả ĐÚNG TUYỆT ĐỐI - không có "cách nào đúng hơn cách nào" xét về
correctness. Khác biệt duy nhất nằm ở HIỆU NĂNG, và số liệu đo thật (xem
`concurrency-lab/src/main/java/com/homex/lab/step3/context.md`) cho ra một kết luận khá bất ngờ:
KHÔNG có bên nào luôn thắng tuyệt đối.

- Đo qua HTTP (5.000 request tăng counter, 200 connection đồng thời): cả 2 cho thời gian gần như
  giống hệt nhau (~1,03 giây cả hai). Lý do: mỗi request tốn 30-50ms cho network + Tomcat +
  serialize JSON, trong khi 1 lần lock/CAS chỉ tốn vài chục NANO giây - chi phí HTTP che mất hoàn
  toàn chênh lệch thật giữa 2 cơ chế.
- Đo trực tiếp trong JVM (không qua HTTP, 8 thread x 1 triệu lần tăng liên tục - tranh chấp cao,
  gần bằng số core máy): `synchronized` đo được 202-262ms, `AtomicInteger` đo được 237-249ms qua 3
  lần chạy lặp lại - `synchronized` KHÔNG hề chậm hơn, thậm chí nhỉnh hơn 1 chút. Lý do: JVM hiện
  đại tối ưu `synchronized` rất tốt (adaptive spinning/lightweight lock), trong khi CAS dưới tranh
  chấp cao phải retry liên tục vì nhiều thread cùng giành 1 cache line.
- Bài học quan trọng hơn con số cụ thể: đừng tin theo "kiến thức phổ biến" kiểu "lock-free luôn
  nhanh hơn lock" mà không tự đo trên chính workload của mình - kết quả phụ thuộc rất nhiều vào
  mức độ tranh chấp thực tế.

Bạn học được:

| Concept          | Sinh ra để làm gì                    |
| ---------------- | -------------------------------------- |
| Race condition    | Nhiều thread tranh nhau sửa dữ liệu    |
| Critical section  | Đoạn code chỉ 1 thread được vào       |
| Mutex             | Tên TỔNG QUÁT (không riêng Java) cho "khóa nhị phân, ai giữ thì người khác phải chờ" |
| Lock              | Cơ chế đảm bảo "loại trừ lẫn nhau" (mutual exclusion) khi vào critical section - Java hiện thực mutex qua Lock |
| synchronized      | Cách lấy lock có sẵn trong Java (thực ra là MONITOR = mutex + wait-set) - 1 TRONG NHIỀU loại lock (xem bảng dưới) |
| CAS (Compare-And-Swap) | Lệnh CPU: so sánh giá trị mong đợi với giá trị thật, khớp thì ghi đè (atomic), không khớp thì báo thất bại để bên gọi tự thử lại |
| AtomicInteger     | Đảm bảo thao tác atomic MÀ KHÔNG CẦN lock, dùng vòng lặp retry trên CAS (lock-free) |

`synchronized` chỉ là MỘT trong nhiều loại lock của Java. Các loại khác sẽ học ở các step sau,
khi bài toán cần thêm khả năng mà `synchronized` không có sẵn - biết trước bảng này để không nghĩ
"synchronized là lock duy nhất tồn tại":

| Loại lock            | Học ở đâu | Thêm được gì so với synchronized                                |
| --------------------- | --------- | ------------------------------------------------------------------ |
| `synchronized`        | Step 3 (ở đây) | Baseline: tự động lock/unlock, đơn giản nhất, không cấu hình được gì thêm |
| `ReentrantLock`       | Step 11   | `tryLock()` (thử lấy, không được thì bỏ qua thay vì chờ), có timeout, nhưng phải tự `unlock()` trong `finally` |
| `ReadWriteLock`       | Step 11   | Nhiều thread ĐỌC được chạy song song, chỉ chặn khi có thread GHI   |
| `StampedLock`         | Step 12   | Thêm "optimistic read" không cần lock thật sự, nhanh hơn ReadWriteLock khi đọc rất nhiều so với ghi |

Bài tập:

Tạo 10 thread. Mỗi thread tăng counter 100.000 lần. So sánh kết quả VÀ thời gian chạy giữa 3
cách: không đồng bộ (sai), `synchronized`, `AtomicInteger`.

Ghi chú về luồng học: Step 3 giới thiệu khái niệm lock/critical section bằng `synchronized`, và
giới thiệu hướng đi lock-free bằng `AtomicInteger` để bạn thấy ngay từ đầu rằng "đồng bộ hóa" có
nhiều cách làm khác nhau, không chỉ 1 con đường duy nhất. Đây cũng là nền tảng để hiểu Step 6:
deadlock không phải là một khái niệm "đột nhiên xuất hiện", mà là tình huống nhiều thread cùng giữ
và chờ các LOCK của nhau (khái niệm này không áp dụng cho AtomicInteger, vì lock-free không có gì
để "giữ" cả - đây cũng là lý do AtomicInteger không thể deadlock).

STEP 4: Thread không thấy dữ liệu mới của thread khác

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: 🔴 BUG THẬT nhưng KHÓ TÁI HIỆN ỔN ĐỊNH (visibility bug do JIT compiler tối ưu hóa/cache
giá trị vào register). Đây là bug có thật về mặt lý thuyết (Java Memory Model không đảm bảo
visibility nếu thiếu volatile/synchronized), nhưng việc nó có XUẤT HIỆN RÕ RÀNG khi bạn chạy
demo hay không phụ thuộc vào JVM, hệ điều hành, và cả may rủi (JIT có tối ưu hóa hay không tại
thời điểm đó). ĐỪNG kỳ vọng stress test luôn ra kết quả treo 100% các lần chạy - nếu chạy vài
lần không thấy bug, không có nghĩa là code đúng, chỉ là chưa "trúng" điều kiện để lộ ra.
Học được gì: có những bug KHÔNG THỂ chứng minh bằng "chạy thử xem có lỗi không" - phải hiểu
đúng lý thuyết (JMM) để biết code có AN TOÀN hay không, độc lập với việc test có bắt được lỗi
hay không. Đây là lý do vì sao "code chạy ổn trên máy tôi" không phải bằng chứng code đúng.
Giúp ích gì: giúp nhận diện đúng loại rủi ro để áp dụng volatile/Atomic một cách chủ động ngay
từ đầu design, thay vì chờ production báo lỗi ngẫu nhiên rồi mới đi tìm nguyên nhân (rất khó
debug vì không tái hiện được theo yêu cầu).
<<<

Vấn đề mới:

Bạn có 1 background worker chạy đến khi flag stop = true.

Code có thể lỗi:

```java
class Worker {
    private boolean running = true;

    public void run() {
        while (running) {
            // do work
        }
    }

    public void stop() {
        running = false;
    }
}
```

Một thread đổi running = false, nhưng thread khác có thể không thấy ngay.

Giải pháp: volatile.

```java
class Worker {
    private volatile boolean running = true;

    public void run() {
        while (running) {
            // do work
        }
    }

    public void stop() {
        running = false;
    }
}
```

Nhưng nếu cần tăng số (không chỉ đọc/ghi 1 cờ boolean), volatile vẫn CHƯA ĐỦ - đây là lúc nhắc lại
bài học ở Step 3: volatile chỉ đảm bảo VISIBILITY (nhìn thấy giá trị mới), không đảm bảo ATOMICITY
(thao tác đọc-sửa-ghi diễn ra trọn vẹn, không bị thread khác chen ngang giữa chừng). Hai vấn đề
này độc lập với nhau, và count++ cần cả 2 chứ không chỉ visibility.

Sai (chỉ có visibility, không có atomicity):

```java
private volatile int count = 0;

public void increment() {
    count++; // vẫn là đọc-cộng-ghi 3 bước, volatile không gộp 3 bước này thành 1 hành động atomic
}
```

Đúng: quay lại `AtomicInteger` đã học ở Step 3 (đảm bảo cả visibility LẪN atomicity trong 1 API),
hoặc `synchronized` nếu cần bảo vệ nhiều dòng code cùng lúc chứ không chỉ 1 biến:

```java
AtomicInteger count = new AtomicInteger(0);

public void increment() {
    count.incrementAndGet();
}
```

Bạn học được:

| Concept       | Sinh ra để làm gì                                        |
| ------------- | ----------------------------------------------------------|
| volatile      | Đảm bảo visibility                                        |
| AtomicInteger | Đảm bảo thao tác atomic                                   |
| CAS           | Update dữ liệu không cần synchronized trong một số case  |

Cách nhớ nhanh:

| Tình huống                          | Dùng                    |
| ------------------------------------ | ----------------------- |
| 1 thread ghi flag, thread khác đọc  | volatile                |
| Nhiều thread tăng số                | AtomicInteger           |
| Nhiều field cần update cùng nhau    | synchronized hoặc Lock |

STEP 5: Thread cần chờ nhau thay vì busy-wait (MỚI)

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: 🟢 CHẤT LƯỢNG CODE / HIỆU NĂNG TÀI NGUYÊN (không phải bug đúng/sai). Busy-wait (vòng lặp
while liên tục kiểm tra) vẫn cho kết quả ĐÚNG - consumer vẫn lấy được order đúng lúc. Vấn đề
duy nhất là NÓ TỐN CPU VÔ ÍCH (chiếm 100% 1 core chỉ để "hỏi liên tục xem có gì mới chưa"). Nên
đo bằng % CPU usage (benchmark), không nên gọi busy-wait là "sai".
Học được gì: phân biệt "đúng nhưng lãng phí tài nguyên" với "sai kết quả". wait()/notify() là
cách để 1 thread THỰC SỰ NGỦ (không tốn CPU) và được đánh thức đúng lúc, thay vì liên tục hỏi.
Giúp ích gì: hiểu cơ chế NỀN TẢNG (monitor) mà mọi class cấp cao hơn như BlockingQueue,
CountDownLatch, Semaphore đều xây dựng dựa trên đó - biết wait/notify giúp đọc hiểu code thư
viện chuẩn dễ hơn, dù trong code thực tế gần như luôn nên dùng BlockingQueue có sẵn (Step 10)
thay vì tự viết lại bằng tay.
<<<

Vấn đề mới:

Bạn có 1 hàng đợi order nội bộ (không dùng BlockingQueue). Consumer phải chờ khi hàng rỗng, producer phải báo khi có item mới. Nếu dùng vòng lặp while liên tục kiểm tra (busy-wait), CPU bị tốn vô ích.

Giải pháp: wait() / notify() / notifyAll() — cơ chế monitor gốc của Java, nền tảng cho mọi lock cấp cao hơn.

```java
class SimpleQueue {
    private final Queue<Order> orders = new LinkedList<>();
    private final Object lock = new Object();

    public void produce(Order order) {
        synchronized (lock) {
            orders.add(order);
            lock.notify(); // đánh thức 1 thread đang wait
        }
    }

    public Order consume() throws InterruptedException {
        synchronized (lock) {
            while (orders.isEmpty()) {
                lock.wait(); // nhả lock và ngủ đến khi được notify
            }
            return orders.poll();
        }
    }
}
```

Điểm quan trọng:

- wait()/notify()/notifyAll() chỉ được gọi bên trong khối synchronized trên chính object đó, nếu không sẽ ném IllegalMonitorStateException.
- Luôn dùng while (không dùng if) để check điều kiện sau khi wait() tỉnh dậy, vì có thể bị "spurious wakeup" hoặc nhiều thread cùng tranh nhau sau notifyAll().
- notify() chỉ đánh thức 1 thread ngẫu nhiên đang wait; notifyAll() đánh thức tất cả. Dùng notifyAll() khi không chắc thread nào nên được đánh thức trước.
- BlockingQueue (Step 10) thực chất được cài đặt dựa trên nguyên lý wait/notify (hoặc Condition của Lock) này, nên hiểu cơ chế này giúp hiểu BlockingQueue hoạt động ra sao bên trong.
- Nối lại với vòng đời thread (Step 1): gọi `wait()` không tham số làm thread gọi nó chuyển sang `WAITING`; nếu dùng overload `wait(timeout)` thì chuyển sang `TIMED_WAITING` thay vì chờ vô thời hạn. Khi được `notify()`/`notifyAll()` đánh thức, giành lại được lock, và điều kiện trong `while` đúng, thread mới thực sự quay về `RUNNABLE`. Nếu bạn từng thắc mắc vì sao thread "đang wait" không tốn CPU như busy-wait ở trên - đây chính là lý do: `WAITING`/`TIMED_WAITING` là trạng thái ngủ thật, khác hẳn `RUNNABLE` (dù `RUNNABLE` cũng bao gồm cả lúc đang xếp hàng, không chỉ lúc đang chạy).

Bạn học được:

| Concept      | Sinh ra để làm gì                              |
| ------------ | ------------------------------------------------ |
| wait()       | Nhả lock, cho thread khác chạy, ngủ chờ notify   |
| notify()     | Đánh thức 1 thread đang wait trên cùng object    |
| notifyAll()  | Đánh thức tất cả thread đang wait                |
| Spurious wakeup | Thread có thể tỉnh dậy dù chưa được notify, luôn check lại điều kiện bằng while |

Ghi chú liên hệ Step 11: `wait()/notify()` chỉ hoạt động cùng với `synchronized`. Khi học tới
`ReentrantLock` (Step 11), bạn sẽ gặp `Condition` - đây chính là PHIÊN BẢN TƯƠNG ĐƯƠNG của
wait/notify nhưng dùng cho `Lock` thay vì `synchronized` (`condition.await()` ~ `wait()`,
`condition.signal()` ~ `notify()`). Điểm mạnh hơn của Condition: 1 Lock có thể tạo NHIỀU Condition
riêng biệt (ví dụ 1 điều kiện cho "queue không rỗng", 1 điều kiện khác cho "queue chưa đầy"), thay
vì chỉ có 1 "hàng chờ" chung như monitor của synchronized.

Bài tập:

Viết lại producer-consumer bằng wait/notify với queue giới hạn 5 phần tử (producer phải chờ khi đầy).

STEP 6: Nhiều lock gây treo hệ thống (MỚI)

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: 🔴 BUG THẬT (liveness bug, tái hiện ổn định nếu cố tình tạo điều kiện race). Deadlock
không phải "chậm hơn" hay "trade-off" - nó là treo VĨNH VIỄN, request không bao giờ trả về.
Đây là 1 trong số ít bug liveness có thể tái hiện gần như 100% nếu thiết kế đúng kịch bản (2
thread lock chéo thứ tự + có điểm chờ đủ lâu để đảm bảo cả 2 cùng giữ 1 lock trước khi thử lấy
lock còn lại).
Học được gì: nhận diện được PATTERN gây deadlock (lock nhiều hơn 1 resource theo thứ tự không
nhất quán giữa các thread), để tránh ngay từ lúc thiết kế thay vì phát hiện qua production bị
treo rồi mới điều tra bằng thread dump. Step này cũng dạy 2 "họ hàng" của deadlock hay bị nhầm
lẫn hoặc bỏ sót - livelock (thread vẫn chạy 100% CPU nhưng không tiến được việc gì) và starvation
(1 thread cụ thể luôn bị các thread khác giành trước) - vì cả 3 đều thuộc nhóm "liveness bug"
nhưng biểu hiện và cách phòng tránh khác nhau hoàn toàn.
Giúp ích gì: bug này cực kỳ tốn kém trong thực tế vì "treo" khác "lỗi" - hệ thống trông như vẫn
"đang chạy" (process còn sống) nhưng không xử lý được gì, healthcheck có thể vẫn pass trong khi
toàn bộ request bị nghẽn - dễ khiến team mất nhiều giờ điều tra nếu không biết trước dấu hiệu.
Phân biệt được deadlock/livelock/starvation qua triệu chứng (CPU rảnh hay CPU cao, 1 thread hay
tất cả thread bị ảnh hưởng) giúp điều tra production nhanh hơn nhiều so với chỉ biết mỗi deadlock.
<<<

Vấn đề mới:

Order service lock account A rồi lock account B để transfer tiền. Cùng lúc, 1 thread khác lock B trước rồi lock A. Hai thread chờ nhau vĩnh viễn.

Ví dụ deadlock:

```java
// Thread 1
synchronized (accountA) {
    synchronized (accountB) {
        transfer();
    }
}

// Thread 2 (thứ tự lock ngược lại)
synchronized (accountB) {
    synchronized (accountA) {
        transfer();
    }
}
```

Giải pháp: luôn lock theo 1 thứ tự cố định (ví dụ theo accountId tăng dần), hoặc dùng tryLock với timeout để tránh chờ vô hạn.

```java
Account first = accountA.getId() < accountB.getId() ? accountA : accountB;
Account second = accountA.getId() < accountB.getId() ? accountB : accountA;

synchronized (first) {
    synchronized (second) {
        transfer();
    }
}
```

Deadlock không phải bug liveness DUY NHẤT. Cùng nhóm "liveness bug" (thread không tiến được việc
gì, dù cách biểu hiện khác nhau) còn 2 loại nữa, rất dễ nhầm với deadlock nếu chỉ học 1 loại:

**Livelock** — thread(s) VẪN đang chạy, VẪN đổi trạng thái liên tục (không hề bị BLOCK như
deadlock), nhưng không ai tiến được việc gì cả. Giống 2 người đi ngược chiều trong hành lang, cùng
né sang 1 bên để tránh nhau, nhưng cả 2 luôn né cùng lúc sang CÙNG 1 hướng nên cứ đụng nhau mãi.

Ví dụ code livelock (dùng `tryLock()` để "tránh deadlock" nhưng làm sai):

```java
// Cả 2 thread cùng logic: thử lấy lock A, không được B thì BUÔNG NGAY rồi thử lại từ đầu
while (true) {
    if (lockA.tryLock()) {
        try {
            if (lockB.tryLock()) {
                try {
                    transfer();
                    return;
                } finally {
                    lockB.unlock();
                }
            }
        } finally {
            lockA.unlock(); // buông A vì không lấy được B
        }
    }
    // Không có delay ngẫu nhiên -> nếu 2 thread cùng nhịp, lấy A rồi buông A mãi mãi
}
```

Nếu Thread 1 giữ A thử lấy B, Thread 2 giữ B thử lấy A, cả 2 đều thất bại, đều buông lock đang giữ,
đều thử lại NGAY LẬP TỨC với cùng nhịp độ — có thể lặp vô hạn mà không ai transfer thành công, dù
CPU chạy 100% (khác hẳn deadlock, nơi CPU rảnh vì thread đang ngủ chờ WAITING). Cách giảm nguy cơ:
thêm độ trễ NGẪU NHIÊN trước khi thử lại, để phá vỡ "nhịp đồng bộ" giữa các thread:

```java
if (!lockB.tryLock()) {
    lockA.unlock();
    Thread.sleep(ThreadLocalRandom.current().nextInt(5, 20)); // random để lệch nhịp giữa các thread
    continue;
}
```

**Starvation** — 1 (hoặc một số) thread cụ thể bị các thread khác liên tục "cướp" tài nguyên/lock
trước, dẫn tới không BAO GIỜ được chạy, dù không hề có vòng lặp chờ nhau như deadlock hay livelock.
Ví dụ thực tế: `synchronized` mặc định trong Java KHÔNG đảm bảo công bằng (unfair) — khi nhiều
thread cùng chờ 1 monitor, JVM được PHÉP chọn bất kỳ thread nào trong hàng chờ để trao lock tiếp
theo, không nhất thiết theo thứ tự FIFO. Nếu nhiều thread khác liên tục "may mắn" request đúng lúc
lock vừa nhả, 1 thread cụ thể có thể chờ rất lâu (về lý thuyết là vô hạn) mà không bao giờ tới lượt:

```java
// 10 thread gọi liên tục không nghỉ -> 1 thread cụ thể có thể luôn "tới sau" trong hàng chờ
synchronized (sharedLock) {
    doWork();
}
```

Cách giảm nguy cơ: dùng `ReentrantLock` với cờ fairness (Step 11) thay vì `synchronized` khi cần
đảm bảo thứ tự chờ công bằng:

```java
Lock fairLock = new ReentrantLock(true); // true = fair mode, FIFO cho thread đang chờ
```

Đánh đổi của fair lock: fair mode chậm hơn đáng kể so với unfair (mặc định) trong đa số trường hợp,
vì phải duy trì hàng đợi và luôn chuyển quyền đúng thứ tự thay vì cho phép thread mới tới "chen
ngang" khi lock vừa rảnh (barging) — Javadoc của `ReentrantLock` khuyến cáo chỉ bật fair mode khi
thực sự cần, vì đa số ứng dụng không cần FIFO tuyệt đối và sẽ chịu throughput thấp hơn không cần
thiết một cách lãng phí.

So sánh 3 loại liveness bug (cột "Trạng thái thread" dùng đúng tên trạng thái `Thread.State` đã học ở
Step 1 - nếu chưa quen `BLOCKED`/`RUNNABLE`/`WAITING`, nên quay lại đọc mục "Vòng đời của 1 Thread"
trước khi đọc tiếp bảng dưới):

| Loại       | Trạng thái thread          | CPU usage                  | Ví dụ điển hình                            | Cách phòng tránh chính             |
| ---------- | --------------------------- | --------------------------- | --------------------------------------------- | -------------------------------------- |
| Deadlock   | BLOCKED/WAITING vĩnh viễn   | Rảnh (thread ngủ chờ)      | 2 thread lock chéo thứ tự A→B và B→A          | Lock ordering, tryLock + timeout       |
| Livelock   | RUNNABLE liên tục           | Cao nhưng vô ích            | 2 thread cùng nhường nhau đúng nhịp            | Random backoff khi retry               |
| Starvation | RUNNABLE nhưng hiếm khi được lock | Bình thường (chỉ 1 thread cụ thể bị đói) | synchronized unfair, 1 thread luôn "tới sau" | Fair lock (`ReentrantLock(true)`), ưu tiên rõ ràng |

Bạn học được:

| Concept     | Sinh ra để làm gì / bản chất                                          |
| ----------- | ------------------------------------------------------------------------ |
| Deadlock    | 2+ thread giữ lock của nhau và chờ lock còn lại, không ai nhường          |
| Livelock    | Thread liên tục đổi trạng thái để tránh deadlock nhưng không ai tiến được (giống 2 người tránh đường nhưng luôn đi cùng hướng) |
| Starvation  | 1 thread luôn bị các thread khác giành tài nguyên trước, không bao giờ được chạy |
| Lock ordering | Kỹ thuật tránh deadlock bằng cách luôn lock theo thứ tự cố định         |
| Random backoff | Kỹ thuật tránh livelock bằng cách thêm độ trễ ngẫu nhiên trước khi retry |
| Fair lock   | Kỹ thuật tránh starvation bằng cách đảm bảo thứ tự chờ FIFO (đánh đổi throughput) |

Bài tập:

Viết code tái hiện deadlock giữa 2 thread transfer tiền 2 chiều (A→B và B→A). Sau đó fix bằng lock
ordering. Nâng cao: thử viết lại bằng `tryLock()` không có random backoff để tự tay tái hiện
livelock, rồi thêm backoff để thấy sự khác biệt.

STEP 7: Hiểu vì sao volatile/synchronized hoạt động (MỚI)

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: 🟢 LÝ THUYẾT NỀN TẢNG (không có demo runtime để "chạy thử xem đúng sai"). Đây là bước
DUY NHẤT trong lộ trình không có code buggy/fixed để so sánh - JMM là mô hình lý thuyết giải
thích CÁC BƯỚC TRƯỚC (Step 3, 4, 6) hoạt động đúng vì sao, không phải 1 tính năng để bật/tắt.
Học được gì: khái niệm happens-before - hiểu ĐÚNG BẢN CHẤT thay vì học thuộc "cứ thêm volatile/
synchronized là an toàn" mà không biết tại sao. Việc này giúp áp dụng đúng trong các trường hợp
MỚI mà sách/tutorial chưa dạy sẵn, thay vì chỉ rập khuôn các pattern đã học.
Giúp ích gì: khi review code hoặc debug 1 bug visibility lạ chưa từng gặp, hiểu JMM giúp bạn tự
suy luận ra được "chỗ này có happens-before không" thay vì phải tra cứu từng pattern cụ thể.
Đây là kiến thức đầu tư 1 lần, dùng lại mãi mãi cho mọi bài toán concurrency sau này. Step này
cũng là nơi ÁP DỤNG happens-before vào 1 bài toán cụ thể rất hay gặp nhưng ít ai để ý: publish 1
object cho thread khác dùng (safe publication) - lỗi "this-escape" là 1 dạng bug visibility tinh vi
mà nếu không hiểu JMM sẽ rất khó tự phát hiện ra khi review code.
<<<

Vấn đề mới:

Bạn đã dùng volatile và synchronized ở Step 3, 4 nhưng chưa hiểu tại sao chúng đảm bảo được visibility. Đây là lúc học Java Memory Model (JMM) — nền tảng lý thuyết phía sau mọi API concurrency.

Khái niệm cốt lõi: happens-before.

Nếu hành động A "happens-before" hành động B, thì kết quả của A chắc chắn thread thực hiện B nhìn thấy được. Không có quan hệ happens-before, compiler và CPU được phép reorder code, và thread khác có thể thấy giá trị cũ (stale) do cache riêng của từng core.

Các nguồn tạo happens-before phổ biến:

| Hành động                          | Quan hệ happens-before tạo ra                              |
| ------------------------------------ | -------------------------------------------------------------|
| unlock một monitor (thoát synchronized) | happens-before lần lock tiếp theo trên cùng monitor đó   |
| Ghi vào biến volatile                | happens-before lần đọc biến volatile đó sau này              |
| Thread.start()                       | happens-before mọi hành động bên trong thread mới            |
| Thread.join() thành công             | mọi hành động trong thread đó happens-before đoạn code sau join() |
| Đưa task vào executor.submit()       | happens-before task đó bắt đầu chạy                          |

Vì sao code này có thể lỗi (không có happens-before):

```java
class Config {
    private boolean initialized = false; // không volatile
    private String value;

    public void init() {
        value = "loaded";
        initialized = true; // có thể bị reorder trước dòng trên
    }

    public String read() {
        if (initialized) {
            return value; // có thể đọc value = null do reorder
        }
        return null;
    }
}
```

Ứng dụng thực tế của happens-before: Safe Publication.

"Publish" 1 object nghĩa là làm cho tham chiếu tới object đó VISIBLE được với thread khác. Câu hỏi
quan trọng không chỉ là "field có đổi giá trị đúng không" (như ví dụ Config ở trên) mà còn là "khi
thread khác nhận được tham chiếu tới 1 object, nó có chắc chắn thấy object đó đã khởi tạo ĐẦY ĐỦ
chưa, hay có thể thấy 1 object nửa vời (partially constructed)?".

Vấn đề "this-escape": để tham chiếu `this` thoát ra ngoài TRƯỚC KHI constructor chạy xong.

```java
public class UnsafeListener {
    private int data;

    public UnsafeListener(EventBus bus) {
        bus.register(this); // NGUY HIỂM: this thoát ra khi constructor CHƯA xong (data chưa gán)
        data = compute();   // dòng này chạy SAU register() ở trên
    }
}
```

Nếu `EventBus` chạy trên thread khác và gọi 1 method trên object `UnsafeListener` này ngay sau
`register()`, thread đó CÓ THỂ thấy `data = 0` (giá trị mặc định) thay vì giá trị thật đã compute,
vì không có quan hệ happens-before nào đảm bảo thread kia thấy dòng `data = compute()` chạy sau.
Đây gọi là "this-escape" - lỗi rất dễ mắc khi start 1 thread, đăng ký listener, hoặc lưu `this` vào
1 collection dùng chung NGAY TRONG constructor, trước khi mọi field đã gán xong.

4 cách publish AN TOÀN (safe publication) phổ biến nhất, đều dựa trên các nguồn happens-before đã
học ở bảng trên:

| Cách publish                                              | Vì sao an toàn                                                          |
| ------------------------------------------------------------ | -------------------------------------------------------------------------- |
| Gán qua static initializer (`static Config C = new Config();`) | JVM đảm bảo class initialization có happens-before với lần dùng đầu tiên |
| Gán reference vào field `volatile`                            | Ghi reference vào volatile happens-before lần đọc volatile sau đó              |
| Object immutable, field bên trong là `final`, không this-escape | Final field guarantee đảm bảo thread khác thấy đúng giá trị final sau constructor |
| Gán bên trong khối `synchronized`/`Lock` dùng chung          | unlock happens-before lock tiếp theo trên cùng monitor/lock đó             |
| Đưa vào collection thread-safe (`ConcurrentHashMap` - Step 13, `BlockingQueue` - Step 10) | Bản thân các class này tự đảm bảo happens-before khi put/take           |

`final` field có 1 đảm bảo ĐẶC BIỆT trong JMM (mạnh hơn field thường): nếu constructor KHÔNG làm lộ
`this` ra ngoài (không this-escape như ví dụ trên), thì bất kỳ thread nào cầm được tham chiếu tới
object đó SAU KHI constructor chạy xong đều CHẮC CHẮN thấy đúng giá trị đã gán cho field `final` -
kể cả khi không có volatile/synchronized nào khác giữa 2 thread. Đây là lý do "ưu tiên immutable
object với field final" luôn được khuyến khích trong concurrent code: object tự động an toàn để
publish mà không cần thêm đồng bộ hóa nào - immutable object (mọi field đều final, không có setter,
không this-escape trong constructor) là dạng "safe publication" đơn giản và ít lỗi nhất.

Bạn học được:

| Concept              | Sinh ra để làm gì                                                |
| ---------------------- | -------------------------------------------------------------------|
| Java Memory Model (JMM) | Định nghĩa khi nào 1 thread chắc chắn thấy write của thread khác |
| happens-before        | Quan hệ đảm bảo visibility và ordering giữa 2 hành động          |
| Reordering             | Compiler/CPU được phép sắp xếp lại lệnh nếu không ảnh hưởng single-thread |
| Instruction reorder do thiếu sync | Nguyên nhân sâu xa của nhiều bug "chạy được lúc có lúc không" |
| Safe publication       | Đảm bảo thread khác thấy object đã khởi tạo ĐẦY ĐỦ, không phải bản nửa vời |
| This-escape            | Lỗi để `this` thoát khỏi constructor trước khi field gán xong hết |
| Final field guarantee  | Field `final` (không this-escape) luôn visible đúng cho thread nhận object SAU constructor, kể cả không có volatile/sync khác |

Ghi chú: Không cần học sâu spec JMM ngay, chỉ cần nhớ nguyên tắc — mọi shared mutable state phải đi qua ít nhất 1 quan hệ happens-before (volatile, synchronized, Lock, hoặc các API java.util.concurrent) thì mới đảm bảo đúng giữa nhiều thread.

=====================================================================
PHASE 2: QUẢN LÝ TASK VÀ LẤY KẾT QUẢ ASYNC (Tuần 2)
=====================================================================

STEP 8: Task chạy async nhưng cần trả kết quả

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: 🟢 ENABLER / CHẤT LƯỢNG CODE (không phải bug, mà là "làm được việc mà cách cũ không làm
được hoặc phải viết dài dòng"). Runnable.run() không có return type và không được throw checked
exception - đây là GIỚI HẠN CỦA API, không phải bug. Nếu cố dùng Runnable để lấy kết quả, bạn
phải tự chế: khai báo 1 biến ngoài (mutable field) để thread ghi kết quả vào, rồi tự đồng bộ hóa
việc đọc/ghi biến đó (thêm nguy cơ race condition mới!), code dài hơn và dễ sai hơn hẳn.
Học được gì: Callable<V> + Future<V> giải quyết đúng vấn đề "cần lấy kết quả từ 1 tác vụ chạy ở
thread khác" bằng API được thiết kế sẵn, đã xử lý đúng phần đồng bộ hóa nội bộ - không cần bạn
tự viết lại.
Giúp ích gì: so sánh cụ thể - không dùng Future thì cần ~15-20 dòng code (field + lock/volatile
+ polling để biết khi nào xong) cho mỗi tác vụ cần lấy kết quả; dùng Future chỉ cần
`future.get()`. Đây là ví dụ điển hình: "không dùng thì code dài và dễ có bug ẩn, dùng thì code
ngắn và đúng ngay" - không phải nghi ngại "đúng/sai" của Runnable, mà là công cụ phù hợp hơn với
bài toán.
<<<

Vấn đề mới:

Bạn gọi payment ở thread khác, nhưng cần biết kết quả để quyết định order thành công hay thất bại.

Dùng Runnable không có return value.

Giải pháp: Callable + Future.

```java
ExecutorService executor = Executors.newFixedThreadPool(5);

Callable<Boolean> paymentTask = () -> {
    return chargePayment();
};

Future<Boolean> paymentResult = executor.submit(paymentTask);

Boolean paid = paymentResult.get();

if (paid) {
    confirmOrder();
} else {
    cancelOrder();
}

executor.shutdown();
```

Bạn học được:

| Concept     | Sinh ra để làm gì                     |
| ----------- | ---------------------------------------|
| Callable    | Task có return value                  |
| Future      | Đại diện cho kết quả trong tương lai   |
| get()       | Chờ kết quả                           |
| timeout get | Tránh chờ vô hạn                      |

Ví dụ timeout:

```java
Boolean paid = paymentResult.get(2, TimeUnit.SECONDS);
```

Bài tập:

Gọi payment service giả lập mất 1 đến 5 giây. Nếu quá 2 giây thì timeout.

STEP 9: Executor cấu hình sai gây OOM production (MỚI)

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: 🔴 BUG THẬT (resource-safety bug, RẤT nên stress test bằng code thật trong
concurrency-lab để thấy queue phình to bằng mắt). Khác với Step 2 (bug lộ ra
NGAY khi tải cao vì tạo quá nhiều thread), bug này ÂM THẦM hơn: pool trông có vẻ "an toàn" vì
số thread bị giới hạn, nhưng queue phía sau lại KHÔNG giới hạn - nên tưởng đã fix xong Step 2
vẫn có thể dính bug tương tự dưới dạng khác.
Học được gì: "giới hạn số thread" và "giới hạn tài nguyên tổng thể" là 2 việc KHÁC NHAU - phải
kiểm tra CẢ pool size LẪN queue capacity, không chỉ 1 trong 2. Đây là bug thường bị bỏ sót vì
Executors.newFixedThreadPool() trông "an toàn" qua tên gọi nhưng ẩn giấu unbounded queue bên
trong.
Giúp ích gì: đây là 1 trong những nguyên nhân OOM phổ biến nhất trong hệ thống Java production
thực tế (traffic tăng đột biến, retry storm, hoặc downstream chậm làm queue phình to) - biết
cách cấu hình ThreadPoolExecutor tường minh với bounded queue + rejection policy giúp hệ thống
"chịu tải kém duyên dáng" (degrade gracefully) thay vì chết đột ngột.
<<<

Vấn đề mới:

Bạn dùng Executors.newFixedThreadPool(10) và nghĩ đã an toàn. Nhưng khi traffic tăng đột biến, RAM tăng dần rồi app OutOfMemoryError, dù pool chỉ có 10 thread.

Nguyên nhân: `Executors.newFixedThreadPool` dùng `LinkedBlockingQueue` không giới hạn dung lượng (unbounded) làm queue chờ. Task dồn vào queue vô hạn thay vì bị từ chối, mỗi task giữ tham chiếu object (Order, Payment...) làm memory tăng dần đến khi crash.

Cách production hay dùng: tự tạo ThreadPoolExecutor với queue có giới hạn và rejection policy rõ ràng, thay vì dùng các factory method mặc định của Executors.

```java
ThreadPoolExecutor executor = new ThreadPoolExecutor(
        10,                              // core pool size
        20,                              // max pool size
        60L, TimeUnit.SECONDS,           // giữ thread thừa trong 60s rồi giải phóng
        new ArrayBlockingQueue<>(200),    // queue GIỚI HẠN, không unbounded
        new ThreadPoolExecutor.CallerRunsPolicy() // rejection policy khi đầy
);
```

Các rejection policy có sẵn:

| Policy               | Hành vi khi pool + queue đều đầy                          |
| ---------------------- | ------------------------------------------------------------|
| AbortPolicy (default) | Ném RejectedExecutionException                              |
| CallerRunsPolicy      | Thread gọi submit() tự chạy task đó, làm chậm lại producer (tự nhiên tạo backpressure) |
| DiscardPolicy         | Âm thầm bỏ task, rất nguy hiểm nếu không log                |
| DiscardOldestPolicy   | Bỏ task cũ nhất trong queue để nhường chỗ task mới          |

Quan sát executor trong production: biết cấu hình bounded queue + rejection policy là chưa đủ -
bạn còn cần BIẾT khi nào pool đang tới gần giới hạn TRƯỚC KHI nó thực sự bị reject, để có thời gian
phản ứng (scale thêm instance, tăng pool size, hoặc điều tra vì sao downstream chậm).

Đặt tên thread rõ ràng bằng `ThreadFactory`: mặc định, thread tự tạo trong executor có tên vô nghĩa
dạng `pool-1-thread-3` - khi xem thread dump hoặc log lúc có sự cố, tên này không nói lên đây là
pool xử lý việc gì. Luôn tự cấu hình `ThreadFactory` để đặt tên có ý nghĩa:

```java
ThreadFactory factory = r -> {
    Thread t = new Thread(r);
    t.setName("payment-worker-" + t.threadId());
    return t;
};

ThreadPoolExecutor executor = new ThreadPoolExecutor(
        10, 20, 60L, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(200),
        factory,
        new ThreadPoolExecutor.CallerRunsPolicy()
);
```

`ThreadPoolExecutor` có sẵn các method introspection để đo tình trạng pool NGAY TẠI RUNTIME, không
cần đợi tới lúc bị reject mới biết:

| Method                     | Cho biết gì                                                  |
| ---------------------------- | ---------------------------------------------------------------|
| `getActiveCount()`         | Số thread đang thực sự chạy task (không phải đang rảnh)       |
| `getPoolSize()`            | Số thread hiện có trong pool (kể cả đang rảnh)                |
| `getQueue().size()`        | Số task đang xếp hàng chờ - CHỈ SỐ QUAN TRỌNG NHẤT để biết queue có đang phình không |
| `getCompletedTaskCount()`  | Tổng số task đã hoàn thành từ lúc pool khởi tạo               |
| `getTaskCount()`           | Tổng số task đã submit (completed + đang chạy + đang chờ)      |
| `getLargestPoolSize()`     | Số thread lớn nhất từng đạt được - biết pool có từng chạm max chưa |

Lab này đã có sẵn Prometheus/Grafana (xem Step 22) - nên expose các chỉ số trên qua Micrometer thay
vì tự log tay:

```java
@Bean
MeterBinder executorMetrics(ThreadPoolExecutor executor) {
    return registry -> {
        Gauge.builder("executor.active.count", executor, ThreadPoolExecutor::getActiveCount)
                .register(registry);
        Gauge.builder("executor.queue.size", executor, e -> e.getQueue().size())
                .register(registry);
        Gauge.builder("executor.completed.count", executor, ThreadPoolExecutor::getCompletedTaskCount)
                .register(registry);
    };
}
```

Rejection cũng cần được ĐO, không chỉ xử lý: `CallerRunsPolicy`/`DiscardPolicy` không tự log hay
báo cáo gì khi kích hoạt - nếu không chủ động đếm, bạn sẽ không biết hệ thống từng quá tải cho tới
khi khách hàng report. Bọc thêm 1 counter vào rejection handler:

```java
RejectedExecutionHandler countingCallerRuns = (task, exec) -> {
    rejectionCounter.increment(); // Micrometer Counter, alert khi > 0 trong 1 khoảng thời gian
    new ThreadPoolExecutor.CallerRunsPolicy().rejectedExecution(task, exec);
};
```

Nguyên tắc chung: đừng đợi tới khi bị `RejectedExecutionException` mới biết pool quá tải. Alert nên
đặt trên `getQueue().size()` tiệm cận capacity (ví dụ > 80% dung lượng queue) để có thời gian phản
ứng trước khi hệ thống thực sự từ chối request.

Bạn học được:

| Concept                       | Sinh ra để làm gì                                             |
| -------------------------------- | ------------------------------------------------------------- |
| Unbounded queue risk           | newFixedThreadPool có thể gây OOM vì dùng LinkedBlockingQueue không giới hạn |
| Unbounded thread risk          | newCachedThreadPool có thể gây OOM theo hướng khác: max thread gần như không giới hạn với SynchronousQueue |
| ThreadPoolExecutor tường minh | Kiểm soát core/max/queue/rejection policy rõ ràng thay vì factory mặc định |
| RejectedExecutionHandler       | Quyết định làm gì khi hệ thống quá tải thay vì để crash        |
| keepAliveTime                  | Giải phóng thread thừa khi hết task để tiết kiệm resource      |
| ThreadFactory                  | Đặt tên thread có ý nghĩa để thread dump/log dễ điều tra khi có sự cố |
| Executor introspection        | getActiveCount/getQueue().size()/getCompletedTaskCount - đo tình trạng pool runtime, không cần đợi reject |
| Rejection metrics              | Đếm số lần bị reject để cảnh báo sớm, vì rejection handler mặc định không tự báo cáo |

Bài tập:

Viết load test submit 100.000 task cực nhanh vào newFixedThreadPool(5) và quan sát memory tăng. Sau đó thay bằng ThreadPoolExecutor có bounded queue + CallerRunsPolicy và so sánh. Nâng cao: thêm
ThreadFactory đặt tên thread và log `getQueue().size()` mỗi giây trong lúc load test để quan sát
queue phình to dần TRƯỚC KHI bị reject.

STEP 10: Task quá nhiều, app quá tải

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: HỖN HỢP 🔴 + 🟢. Phần "bounded queue chống phình to vô hạn" là 🔴 BUG THẬT giống Step 9
(không giới hạn queue = rủi ro OOM thật, đáng stress test). Nhưng phần "dùng BlockingQueue thay
vì tự viết queue bằng List + synchronized/wait/notify" lại là 🟢 CHẤT LƯỢNG CODE - tự viết vẫn
CÓ THỂ đúng, nhưng dài hơn nhiều và dễ có bug tinh vi (quên notifyAll, quên check lại điều kiện
bằng while, quên xử lý interrupt) so với dùng BlockingQueue có sẵn đã được test kỹ.
Học được gì: backpressure là kỹ thuật CHỦ ĐỘNG làm chậm producer khi consumer không theo kịp,
thay vì để queue phình to tới khi hết memory. `put()` block khi đầy CHÍNH LÀ cơ chế backpressure
đó, không cần code thêm gì.
Giúp ích gì: producer-consumer là pattern cực kỳ phổ biến (nhận request rồi xử lý bất đồng bộ,
consume message queue...) - biết giới hạn buffer ở TẦNG NÀO (API nhận request, hay internal
queue xử lý) quyết định hệ thống có kiểm soát được tải hay không khi traffic vượt khả năng xử lý.
<<<

Vấn đề mới:

API nhận order rất nhanh. Nhưng xử lý payment chậm. Nếu cứ submit task vào executor, queue có thể phình to.

Giải pháp: BlockingQueue.

```java
BlockingQueue<Order> queue = new ArrayBlockingQueue<>(100);

public void submitOrder(Order order) throws InterruptedException {
    queue.put(order);
}

public void worker() throws InterruptedException {
    while (true) {
        Order order = queue.take();
        processOrder(order);
    }
}
```

Bạn học được:

| Concept       | Sinh ra để làm gì                            |
| ------------- | ----------------------------------------------|
| BlockingQueue | Queue thread-safe có khả năng chờ            |
| put()         | Thêm item, nếu đầy thì chờ                   |
| take()        | Lấy item, nếu rỗng thì chờ                   |
| backpressure  | Làm producer chậm lại khi consumer quá tải   |

Ghi chú: BlockingQueue chính là bản đóng gói sẵn của kỹ thuật wait/notify học ở Step 5, không cần tự viết lại bằng tay trong code thật.

Bài tập:

Viết 2 producer tạo order và 3 consumer xử lý order. Queue size chỉ 10.

=====================================================================
PHASE 3: LOCK NÂNG CAO VÀ COLLECTION THREAD-SAFE (Tuần 3)
=====================================================================

STEP 11: synchronized quá đơn giản, cần kiểm soát lock tốt hơn

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: 🟢 ENABLER (không phải bug của synchronized, mà là GIỚI HẠN của nó). synchronized vẫn
hoàn toàn ĐÚNG và an toàn cho phần lớn trường hợp - vấn đề là nó THIẾU 1 số khả năng: không thể
tryLock (thử lấy lock, nếu không được thì làm việc khác), không thể set timeout khi chờ lock,
không tách được "nhiều reader đọc song song" khỏi "writer độc quyền". Nếu bài toán của bạn
không cần các khả năng này, synchronized vẫn là lựa chọn ĐƠN GIẢN HƠN, không cần đổi.
Học được gì: ReentrantLock/ReadWriteLock không "sửa" synchronized, mà MỞ RỘNG khả năng cho các
tình huống cụ thể hơn. Đây là ví dụ điển hình về việc thêm phức tạp (phải nhớ gọi unlock() bằng
tay trong finally, không tự động như synchronized) để ĐỔI LẤY tính linh hoạt cao hơn.
Giúp ích gì: với cache đọc nhiều/ghi ít (ReadWriteLock), throughput đọc có thể tăng đáng kể vì
nhiều reader chạy song song thay vì phải xếp hàng như synchronized (đáng benchmark để thấy con
số cụ thể) - nhưng CHỈ nên đổi khi bài toán thực sự có đặc điểm "đọc nhiều hơn ghi rất nhiều",
không nên đổi mặc định vì "nghe có vẻ advanced hơn".
<<<

Vấn đề mới:

Bạn dùng synchronized để lock account balance.

Nhưng bạn cần:

1. Thử lock, nếu không được thì bỏ qua
2. Lock có timeout
3. Unlock trong finally
4. Nhiều reader đọc cùng lúc, writer thì độc quyền

Giải pháp: ReentrantLock.

```java
class Account {
    private final ReentrantLock lock = new ReentrantLock();
    private int balance = 1000;

    public void withdraw(int amount) {
        lock.lock();
        try {
            if (balance >= amount) {
                balance -= amount;
            }
        } finally {
            lock.unlock();
        }
    }
}
```

tryLock:

```java
if (lock.tryLock()) {
    try {
        updateBalance();
    } finally {
        lock.unlock();
    }
}
```

ReadWriteLock:

```java
class ProductCache {
    private final ReadWriteLock lock = new ReentrantReadWriteLock();
    private final Map<String, String> cache = new HashMap<>();

    public String get(String key) {
        lock.readLock().lock();
        try {
            return cache.get(key);
        } finally {
            lock.readLock().unlock();
        }
    }

    public void put(String key, String value) {
        lock.writeLock().lock();
        try {
            cache.put(key, value);
        } finally {
            lock.writeLock().unlock();
        }
    }
}
```

Bạn học được:

| Concept        | Sinh ra để làm gì                      |
| -------------- | ---------------------------------------|
| ReentrantLock  | Lock linh hoạt hơn synchronized        |
| tryLock        | Tránh chờ vô hạn                       |
| finally unlock | Đảm bảo không quên mở lock             |
| ReadWriteLock  | Nhiều read song song, write độc quyền |

STEP 12: ReadWriteLock vẫn ưu tiên writer, cần lock tối ưu hơn (MỚI)

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: 🟡 HIỆU NĂNG HẸP (ĐÂY CHÍNH LÀ VÍ DỤ RÕ NHẤT CHO ĐIỀU BẠN LƯU Ý: "được và mất" không phải
"đúng và sai"). StampedLock nhanh hơn ReadWriteLock trong benchmark hẹp (đọc cực nhiều, ghi cực
ít), NHƯNG đổi lại: code phức tạp hơn (phải tự validate/fallback thủ công), KHÔNG hỗ trợ
reentrant (gọi lock 2 lần trong cùng thread sẽ deadlock chính nó), KHÔNG hỗ trợ Condition. Với
phần lớn ứng dụng, cái "mất" (độ phức tạp, rủi ro dùng sai) lớn hơn cái "được" (vài % latency),
nên ReadWriteLock hoặc ConcurrentHashMap vẫn là lựa chọn mặc định tốt hơn.
Học được gì: không phải "công cụ mới hơn/phức tạp hơn = tốt hơn". Phải ĐO ĐẠC (profiling) để
xác nhận ReadWriteLock THỰC SỰ là bottleneck trước khi đổi sang StampedLock - nếu không đo mà
đổi theo cảm tính, code phức tạp hơn nhưng chưa chắc nhanh hơn đáng kể trong thực tế.
Giúp ích gì: đây là kỹ năng ra quyết định kỹ thuật quan trọng hơn bản thân StampedLock - biết
KHI NÀO nên chấp nhận thêm độ phức tạp để đổi lấy hiệu năng, và khi nào nên ưu tiên code dễ đọc/
dễ maintain hơn dù "chậm hơn 1 chút" trên lý thuyết.
<<<

Vấn đề mới:

Cache sản phẩm được đọc rất nhiều, ghi rất ít. ReentrantReadWriteLock ổn nhưng vẫn có overhead vì mỗi lần read vẫn phải acquire/release read lock (có counting, có thể tranh chấp giữa các reader ở mức thấp).

Giải pháp: StampedLock (Java 8+) — hỗ trợ thêm "optimistic read" không cần lock thật sự, chỉ verify lại sau khi đọc xong.

```java
class ProductCache {
    private final StampedLock lock = new StampedLock();
    private String data = "";

    public String read() {
        long stamp = lock.tryOptimisticRead(); // không chặn ai cả
        String current = data;
        if (!lock.validate(stamp)) {
            // có writer xen vào lúc đọc, phải đọc lại bằng lock thật
            stamp = lock.readLock();
            try {
                current = data;
            } finally {
                lock.unlockRead(stamp);
            }
        }
        return current;
    }

    public void write(String value) {
        long stamp = lock.writeLock();
        try {
            data = value;
        } finally {
            lock.unlockWrite(stamp);
        }
    }
}
```

Bạn học được:

| Concept              | Sinh ra để làm gì                                                |
| ---------------------- | -------------------------------------------------------------------|
| StampedLock           | Lock nhanh hơn ReadWriteLock cho workload đọc nhiều hơn ghi rất nhiều |
| Optimistic read       | Đọc không cần lock, chỉ verify lại nếu nghi ngờ có writer xen vào  |
| validate(stamp)       | Kiểm tra xem có writer nào ghi đè trong lúc đọc optimistic không   |
| Khi nào KHÔNG nên dùng | Logic phức tạp, dễ viết sai vì StampedLock không reentrant và không hỗ trợ Condition |

Quy tắc thực tế: chỉ dùng StampedLock khi đã đo đạc (profiling) thấy ReadWriteLock là bottleneck thật sự. Mặc định vẫn nên dùng ReentrantReadWriteLock hoặc ConcurrentHashMap vì dễ đọc và ít bug hơn.

STEP 13: HashMap bị lỗi khi nhiều thread dùng chung

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: 🔴 BUG THẬT (nên stress test) + 🟢 (computeIfAbsent gọn hơn tự check-then-put). HashMap
thường (không đồng bộ) dưới tải ghi đồng thời có thể: ném ConcurrentModificationException, mất
dữ liệu đã put, hoặc trong 1 số phiên bản Java cũ (Java 7) còn có thể gây vòng lặp vô hạn khi
resize (infinite loop nổi tiếng). Đây là bug đáng chứng minh bằng tải thật.
Học được gì: không phải collection nào cũng an toàn khi dùng chung giữa nhiều thread - phải chủ
động chọn đúng loại (ConcurrentHashMap, CopyOnWriteArrayList) dựa theo tỷ lệ đọc/ghi, không mặc
định dùng HashMap/ArrayList rồi thêm synchronized bên ngoài (vẫn đúng nhưng chậm hơn nhiều).
Giúp ích gì: cache trong bộ nhớ (token, session, product data...) là use-case cực phổ biến -
biết chọn đúng collection ngay từ đầu tránh được bug rất khó tái hiện lại khi debug production
(vì phụ thuộc đúng thời điểm nhiều thread cùng resize/ghi).
<<<

Vấn đề mới:

Bạn cache token hoặc product data bằng HashMap. Nhiều thread vừa đọc vừa ghi có thể lỗi hoặc dữ liệu sai.

Code nguy hiểm:

```java
Map<String, Product> cache = new HashMap<>();
```

Có 2 hướng sửa, cả 2 đều làm HashMap "an toàn" với nhiều thread, nhưng KHÔNG tương đương nhau về
hiệu năng - đây là ví dụ khác của việc phải so sánh nhiều cách thay vì chọn đại 1 cách rồi coi là
duy nhất đúng:

Giải pháp 1 (đủ dùng nhưng thô sơ): bọc HashMap bằng `Collections.synchronizedMap`. Cách này thêm
1 lock DUY NHẤT bao quanh TOÀN BỘ map - mọi thao tác đọc/ghi, dù ở 2 key hoàn toàn khác nhau, đều
phải xếp hàng chờ chung 1 lock đó (giống hệt việc bọc `synchronized` quanh cả object).

```java
Map<String, Product> cache = Collections.synchronizedMap(new HashMap<>());
```

Giải pháp 2 (thiết kế riêng cho concurrency): `ConcurrentHashMap`. Bên trong, nó chia dữ liệu
thành nhiều "phân vùng" (bucket) và mỗi phân vùng có cơ chế khóa/CAS RIÊNG - 2 thread ghi vào 2
key rơi vào 2 phân vùng khác nhau có thể chạy THỰC SỰ song song, không phải xếp hàng chờ nhau như
`synchronizedMap`. Đây là lý do `ConcurrentHashMap` có throughput cao hơn hẳn khi nhiều thread
cùng truy cập, dù cả 2 đều "đúng" như nhau về correctness.

```java
ConcurrentHashMap<String, Product> cache = new ConcurrentHashMap<>();

public Product getProduct(String id) {
    return cache.computeIfAbsent(id, key -> loadProductFromDb(key));
}
```

Bạn học được:

| Concept              | Sinh ra để làm gì                          |
| ---------------------- | ---------------------------------------------|
| Collections.synchronizedMap | An toàn nhưng chỉ có 1 lock DUY NHẤT cho cả map - đơn giản, đủ dùng khi ít tranh chấp |
| ConcurrentHashMap    | An toàn VÀ chia nhỏ lock theo phân vùng dữ liệu - nhanh hơn hẳn khi nhiều thread cùng truy cập |
| computeIfAbsent      | Tránh check rồi put thủ công (và bản thân computeIfAbsent trên ConcurrentHashMap cũng atomic) |
| CopyOnWriteArrayList | Hợp với list đọc nhiều, ghi ít               |

Quy tắc thực tế: mặc định nên dùng `ConcurrentHashMap` cho cache dùng chung giữa nhiều thread -
`Collections.synchronizedMap` chỉ còn hữu ích khi cần bọc nhanh 1 Map đã có sẵn (ví dụ từ code cũ)
mà không tiện đổi hẳn kiểu dữ liệu, hoặc khi tranh chấp thực sự rất thấp nên chênh lệch hiệu năng
không đáng kể.

Bài tập:

Tạo cache product. 50 thread cùng gọi getProduct("P1"). Đảm bảo load DB chỉ chạy ít nhất có thể.

STEP 14: Mỗi thread cần dữ liệu riêng, không dùng chung (MỚI)

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: HỖN HỢP 🟢 + 🔴. Mục tiêu CHÍNH của ThreadLocal là 🟢 CHẤT LƯỢNG CODE - tránh phải truyền
traceId qua tham số của MỌI method (code sạch hơn nhiều). Nhưng NẾU cố tình thay ThreadLocal
bằng 1 static field dùng chung (sai cách làm phổ biến), đó lại là 🔴 BUG THẬT: traceId của
request A có thể bị request B đọc nhầm khi 2 request chạy trên 2 thread khác nhau nhưng cùng
truy cập field static đó - đáng để stress test bằng cách bắn nhiều request đồng thời rồi kiểm
tra traceId trong log có bị lẫn giữa các request không.
Học được gì: so sánh code KHÔNG có ThreadLocal (phải thêm tham số `traceId` vào chữ ký của mọi
method dọc theo call chain - code "ô nhiễm" tham số không liên quan tới nghiệp vụ) với code CÓ
ThreadLocal (method giữ nguyên chữ ký, chỉ gọi `TraceContext.get()` khi cần) - đây là ví dụ điển
hình về "không dùng thì code dài dòng khắp nơi, dùng thì code sạch nhưng phải cẩn thận 1 điểm
duy nhất (nhớ gọi remove())".
Giúp ích gì: cực kỳ phổ biến trong logging/tracing (MDC), context bảo mật (SecurityContext của
Spring Security cũng dùng ThreadLocal bên trong) - hiểu đúng cách dùng VÀ đúng rủi ro leak khi
tái sử dụng thread (thread pool) giúp tránh 1 lớp bug rất khó phát hiện qua code review thông
thường.
<<<

Vấn đề mới:

Bạn cần gắn traceId vào log của mỗi request để trace được request đó xuyên suốt nhiều method, nhưng không muốn truyền traceId qua tham số của mọi hàm. Ngược lại, bạn cũng không thể lưu traceId vào 1 field static dùng chung, vì nhiều request (nhiều thread) sẽ ghi đè lẫn nhau.

Giải pháp: ThreadLocal — mỗi thread có 1 bản sao dữ liệu riêng, thread này không thấy được giá trị của thread khác dù cùng truy cập 1 biến ThreadLocal.

```java
public class TraceContext {
    private static final ThreadLocal<String> TRACE_ID = new ThreadLocal<>();

    public static void set(String traceId) {
        TRACE_ID.set(traceId);
    }

    public static String get() {
        return TRACE_ID.get();
    }

    public static void clear() {
        TRACE_ID.remove(); // BẮT BUỘC khi dùng thread pool
    }
}
```

Vì sao clear() bắt buộc:

Thread trong ExecutorService/Tomcat thread pool được tái sử dụng cho nhiều request khác nhau. Nếu không gọi remove(), traceId của request cũ vẫn còn trong thread khi thread đó được tái sử dụng cho request mới, gây lộ dữ liệu log sai hoặc leak memory dần theo thời gian (đây là bug rất phổ biến trong Spring Boot filter/interceptor).

```java
public class TraceFilter implements Filter {
    public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain)
            throws IOException, ServletException {
        try {
            TraceContext.set(UUID.randomUUID().toString());
            chain.doFilter(req, res);
        } finally {
            TraceContext.clear(); // luôn dọn dẹp, kể cả khi có exception
        }
    }
}
```

Điểm quan trọng khi kết hợp với @Async / CompletableFuture: ThreadLocal KHÔNG tự động truyền sang thread con hoặc thread pool khác. Nếu code async cần traceId, phải chủ động đọc giá trị ở thread cha rồi truyền tay (hoặc dùng InheritableThreadLocal, hoặc thư viện hỗ trợ context propagation).

Hướng đi hiện đại hơn: `ScopedValue` (JEP, hoàn thiện dần từ Java 21+). Nếu team dùng virtual
thread + structured concurrency (Step 20, 21), có 1 lựa chọn thay ThreadLocal đáng cân nhắc là
`ScopedValue` - immutable trong suốt 1 scope, tự động dọn dẹp khi scope kết thúc (không cần nhớ gọi
`remove()` như ThreadLocal ở trên), và tự động truyền đúng giá trị cho các subtask con khi fork qua
`StructuredTaskScope` - giải quyết đúng điểm yếu "Không tự propagate qua async" ở bảng dưới. Xem so
sánh chi tiết ThreadLocal vs ScopedValue ở Step 21.

Bạn học được:

| Concept                  | Sinh ra để làm gì                                                    |
| --------------------------- | -----------------------------------------------------------------------|
| ThreadLocal               | Lưu dữ liệu riêng cho từng thread, không chia sẻ giữa các thread      |
| remove()                  | Dọn dẹp bắt buộc khi dùng chung với thread pool để tránh leak         |
| InheritableThreadLocal    | Cho phép thread con kế thừa giá trị từ thread cha lúc tạo             |
| Không tự propagate qua async | ThreadLocal bị "mất" khi task nhảy sang thread khác (executor, @Async) |
| ScopedValue (Step 21)     | Lựa chọn hiện đại hơn: immutable trong 1 scope, tự dọn dẹp, tự propagate cho subtask con qua StructuredTaskScope |

Bài tập:

Viết filter set traceId vào ThreadLocal, log traceId ở 3 method khác nhau trong cùng request, sau đó thử submit task vào executor.submit() và quan sát traceId có còn không.

=====================================================================
PHASE 4: COORDINATION GIỮA NHIỀU THREAD (Tuần 3-4)
=====================================================================

STEP 15: Nhiều task cần chờ nhau

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: 🟢 CHẤT LƯỢNG CODE (đúng như bạn nói - "không dùng thì code dài, dùng thì code ngắn").
CountDownLatch/Semaphore/CyclicBarrier KHÔNG sửa bug gì cả - nếu tự viết bằng wait/notify thủ
công (Step 5) vẫn có thể đúng, nhưng sẽ dài hơn nhiều lần và dễ quên các chi tiết tinh vi (dùng
if thay vì while khi check điều kiện, quên notifyAll khi có nhiều waiter, quên xử lý
InterruptedException đúng cách). Các class này là "đóng gói sẵn" cho các pattern chờ đợi phổ
biến, đã được test kỹ trong JDK.
Học được gì: nhận diện được 3 pattern chờ đợi khác nhau và chọn đúng: (1) 1 thread chờ N thread
khác xong việc 1 lần - CountDownLatch, (2) giới hạn số thread chạy đồng thời - Semaphore, (3) N
thread ngang hàng chờ nhau tại từng mốc, lặp lại được nhiều vòng - CyclicBarrier.
Giúp ích gì: so sánh cụ thể - tự viết CountDownLatch bằng tay cần ít nhất 1 lock + 1 counter +
đúng logic wait/notifyAll (~15 dòng, dễ sai), dùng CountDownLatch có sẵn chỉ cần
`new CountDownLatch(3)` + `countDown()` + `await()` (3 dòng, luôn đúng). Đây là lý do nên ưu
tiên dùng thư viện chuẩn thay vì tự chế, không phải vì tự chế "sai" mà vì tốn công và rủi ro cao
hơn để đạt cùng 1 kết quả.
<<<

Vấn đề mới:

Bạn chỉ cho phép order được confirm khi cả 3 bước xong:

1. Inventory done
2. Payment done
3. Fraud check done

Giải pháp: CountDownLatch.

```java
CountDownLatch latch = new CountDownLatch(3);

executor.submit(() -> {
    reserveInventory();
    latch.countDown();
});

executor.submit(() -> {
    chargePayment();
    latch.countDown();
});

executor.submit(() -> {
    fraudCheck();
    latch.countDown();
});

latch.await();
confirmOrder();
```

Vấn đề khác:

Chỉ cho phép tối đa 10 request gọi external API cùng lúc.

Giải pháp: Semaphore.

```java
Semaphore semaphore = new Semaphore(10);

public void callExternalApi() throws InterruptedException {
    semaphore.acquire();
    try {
        doHttpCall();
    } finally {
        semaphore.release();
    }
}
```

Vấn đề khác nữa:

Bạn có 4 worker cùng xử lý 1 batch dữ liệu theo từng "vòng" (round). Mỗi worker phải xử lý xong phần của mình rồi mới được sang round tiếp theo, và tất cả phải chờ nhau ở mỗi ranh giới round — khác CountDownLatch (chỉ dùng 1 lần, đếm xuống 1 chiều), đây là hàng rào có thể tái sử dụng nhiều lần.

Giải pháp: CyclicBarrier.

```java
int workerCount = 4;
CyclicBarrier barrier = new CyclicBarrier(workerCount, () -> {
    System.out.println("Tất cả worker đã xong 1 round, gộp kết quả round này");
});

Runnable worker = () -> {
    for (int round = 0; round < 3; round++) {
        processChunk(round);
        try {
            barrier.await(); // chờ đủ 4 worker mới sang round tiếp theo
        } catch (InterruptedException | BrokenBarrierException e) {
            Thread.currentThread().interrupt();
        }
    }
};

for (int i = 0; i < workerCount; i++) {
    executor.submit(worker);
}
```

Bạn học được:

| Concept        | Sinh ra để làm gì                                                  |
| -------------- | ---------------------------------------------------------------------|
| CountDownLatch | Chờ N task hoàn thành, dùng 1 lần rồi không reset được              |
| Semaphore      | Giới hạn số task chạy cùng lúc                                     |
| CyclicBarrier  | Nhiều thread chờ nhau tại 1 điểm, có thể tái sử dụng qua nhiều vòng, có action chạy khi đủ người |

Cách phân biệt nhanh: CountDownLatch dùng khi 1 thread (thường là main) chờ N thread khác xong việc. CyclicBarrier dùng khi N thread ngang hàng phải đợi lẫn nhau tại từng mốc rồi cùng tiếp tục.

=====================================================================
PHASE 5: COMPOSE NHIỀU ASYNC FLOW (Tuần 4)
=====================================================================

STEP 16: Gọi nhiều API song song và combine kết quả

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: HỖN HỢP 🟡 + 🟢. Phần "gọi song song thay vì tuần tự" là 🟡 HIỆU NĂNG giống Step 1 (đo
được bằng latency, không phải đúng/sai). Nhưng phần "dùng CompletableFuture thay vì tự quản lý
Future + Thread thủ công để compose nhiều bước phụ thuộc nhau" lại là 🟢 CHẤT LƯỢNG CODE RÕ
RỆT: nếu không có CompletableFuture, code compose "gọi A xong thì gọi B, xong cả 2 thì gọi C"
bằng Future thường sẽ phải tự viết callback lồng nhau hoặc polling thủ công - dài dòng, khó đọc,
dễ quên xử lý lỗi ở giữa chuỗi.
Học được gì: phân biệt được các loại quan hệ giữa các bước async (transform 1-1: thenApply, nối
tiếp async khác: thenCompose, chờ 2 việc độc lập rồi gộp: thenCombine, chờ N việc: allOf) để
chọn đúng method thay vì đoán mò. Học thêm 2 pitfall RẤT hay bị bỏ sót khi mới dùng
CompletableFuture: (1) quên giới hạn timeout nên 1 downstream treo là cả chuỗi treo theo, và (2)
dùng `...Async()` mà quên truyền executor nên âm thầm chạy chung `ForkJoinPool.commonPool()` với
phần còn lại của ứng dụng.
Giúp ích gì: so sánh cụ thể - compose 3 API gọi song song rồi gộp kết quả bằng Future thuần cần
tự viết vòng lặp chờ + biến cờ theo dõi trạng thái từng future (~20-30 dòng dễ sai); bằng
CompletableFuture.allOf() + thenApply() chỉ cần ~10 dòng, đọc tuyến tính từ trên xuống, và tự
động xử lý exception qua exceptionally() - đây là ví dụ rõ nhất về "code ngắn hơn VÀ đúng hơn"
mà bạn nhắc tới.
<<<

Vấn đề mới:

Trang order detail cần lấy:

1. Order
2. Payment
3. Shipment

Nếu gọi tuần tự sẽ chậm.

Giải pháp: CompletableFuture.

```java
CompletableFuture<Order> orderFuture =
        CompletableFuture.supplyAsync(() -> getOrder(orderId), executor);

CompletableFuture<Payment> paymentFuture =
        CompletableFuture.supplyAsync(() -> getPayment(orderId), executor);

CompletableFuture<Shipment> shipmentFuture =
        CompletableFuture.supplyAsync(() -> getShipment(orderId), executor);

OrderDetail detail = CompletableFuture
        .allOf(orderFuture, paymentFuture, shipmentFuture)
        .thenApply(v -> new OrderDetail(
                orderFuture.join(),
                paymentFuture.join(),
                shipmentFuture.join()
        ))
        .join();
```

Xử lý lỗi:

```java
CompletableFuture<Payment> paymentFuture =
        CompletableFuture.supplyAsync(() -> getPayment(orderId), executor)
                .exceptionally(ex -> Payment.failed());
```

`exceptionally()` chỉ xử lý được TRƯỜNG HỢP LỖI (không đụng tới kết quả thành công), và không giới
hạn THỜI GIAN chờ - nếu `getPayment()` bị treo (downstream không phản hồi, không throw exception
nào cả), CompletableFuture trên sẽ chờ MÃI MÃI. Đây là lý do cần thêm timeout tường minh.

Giới hạn thời gian chờ: `orTimeout()` và `completeOnTimeout()`:

```java
CompletableFuture<Payment> paymentFuture =
        CompletableFuture.supplyAsync(() -> getPayment(orderId), executor)
                .orTimeout(2, TimeUnit.SECONDS); // quá 2s -> complete EXCEPTIONALLY với TimeoutException

CompletableFuture<Payment> paymentWithFallback =
        CompletableFuture.supplyAsync(() -> getPayment(orderId), executor)
                .completeOnTimeout(Payment.failed(), 2, TimeUnit.SECONDS); // quá 2s -> complete THÀNH CÔNG với fallback
```

Khác biệt quan trọng: `orTimeout()` biến timeout thành 1 EXCEPTION (`TimeoutException`) - vẫn phải
xử lý tiếp bằng `exceptionally`/`handle` phía sau. `completeOnTimeout()` biến timeout thành 1 KẾT
QUẢ BÌNH THƯỜNG (giá trị fallback bạn cung cấp) - không cần xử lý exception thêm, nhưng dễ che giấu
vấn đề nếu quên log rằng đây là 1 timeout chứ không phải kết quả thật.

Nuance production rất quan trọng: timeout của `CompletableFuture` làm FUTURE hoàn tất theo timeout,
nhưng không bảo đảm tự hủy được công việc đang chạy bên dưới. Nếu supplier đang kẹt trong HTTP/DB
call không có timeout riêng, thread/task thật vẫn có thể tiếp tục chạy sau khi future đã trả timeout
cho caller. Vì vậy timeout ở CompletableFuture phải đi cùng timeout ở HTTP client/JDBC driver và
cancel/interrupt hygiene ở Step 19, không được coi là "nút kill task".

3 cách xử lý kết quả/lỗi, rất dễ nhầm vì tên gần giống nhau:

| Method            | Chạy khi nào                    | Thấy được kết quả THÀNH CÔNG? | Transform (đổi) được kết quả? | Dùng khi nào                                |
| ------------------- | ---------------------------------- | -------------------------------- | ---------------------------------- | -----------------------------------------------|
| `exceptionally()` | CHỈ khi có lỗi                     | Không                            | Có (trả fallback)                  | Chỉ cần fallback đơn giản khi lỗi              |
| `handle()`        | Cả 2 (thành công/lỗi)             | Có (`result` null nếu lỗi)       | Có (BiFunction, luôn trả giá trị mới) | Cần xử lý VÀ transform cả 2 trường hợp      |
| `whenComplete()`  | Cả 2 (thành công/lỗi)             | Có (`result` null nếu lỗi)       | KHÔNG (BiConsumer, chỉ side-effect) - kết quả/exception gốc giữ nguyên, truyền tiếp | Chỉ "nhìn qua" để log/metric |

`thenApply` vs `thenApplyAsync` - chạy TRÊN THREAD NÀO: điểm rất hay bị bỏ qua. `thenApply()`
(không hậu tố Async) chạy TIẾP TỤC trên CHÍNH thread vừa hoàn thành stage trước đó (thread của
executor truyền vào `supplyAsync`, hoặc thậm chí thread gọi `complete()` nếu future đã xong trước
khi gọi `thenApply`). `thenApplyAsync()` LUÔN submit vào 1 executor - nếu KHÔNG truyền executor
tường minh, nó mặc định chạy trên `ForkJoinPool.commonPool()` (xem cảnh báo common pool ở Step 18)
- dễ vô tình dùng chung pool với các tác vụ khác trong ứng dụng mà không hề hay biết.

```java
// Nguy hiểm nếu quên truyền executor: âm thầm dùng ForkJoinPool.commonPool()
orderFuture.thenApplyAsync(order -> enrich(order));

// An toàn: luôn truyền executor tường minh cho MỌI method có hậu tố Async
orderFuture.thenApplyAsync(order -> enrich(order), executor);
```

Nguyên tắc thực dùng: luôn dùng biến thể `...Async(fn, executor)` với executor TƯỜNG MINH cho việc
gì tốn thời gian (gọi API, query DB) để tránh vô tình chặn thread hệ thống - chỉ dùng `thenApply`
(không Async) cho transform CỰC NHANH, thuần CPU (map DTO sang DTO khác), không có I/O.

Bạn học được:

| Concept       | Sinh ra để làm gì                          |
| ------------- | ---------------------------------------------|
| supplyAsync   | Chạy task async có return                   |
| thenApply     | Transform kết quả                           |
| thenCompose   | Chạy async tiếp theo, tránh nested future    |
| thenCombine   | Combine 2 future                            |
| allOf         | Chờ nhiều future                            |
| exceptionally | Fallback khi lỗi                            |
| orTimeout     | Giới hạn thời gian chờ, quá hạn complete EXCEPTIONALLY với TimeoutException |
| completeOnTimeout | Giới hạn thời gian chờ, quá hạn complete THÀNH CÔNG với giá trị fallback |
| handle        | Xử lý VÀ transform cả 2 trường hợp thành công/lỗi trong 1 hàm |
| whenComplete  | "Nhìn qua" kết quả/lỗi để log/đo metric, không đổi kết quả gốc |
| thenApplyAsync + executor | Kiểm soát rõ task chạy trên pool nào, tránh âm thầm dùng chung ForkJoinPool.commonPool() |

Cách nhớ:

| Case                  | Dùng          |
| --------------------- | -------------- |
| A xong biến thành B   | thenApply      |
| A xong gọi async B    | thenCompose    |
| A và B xong mới tạo C | thenCombine    |
| Chờ nhiều task        | allOf          |
| Có lỗi thì fallback   | exceptionally  |
| Sợ chờ quá lâu        | orTimeout / completeOnTimeout |
| Vừa xử lý lỗi vừa transform | handle    |
| Chỉ log/đo, không đổi kết quả | whenComplete |

STEP 17: Cần retry, delay, scheduled job

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: 🟢 ENABLER (tránh 1 anti-pattern nguy hiểm, không phải "sửa lỗi crash"). Nếu không có
ScheduledExecutorService, cách "tự chế" retry sau N giây thường là gọi `Thread.sleep(5000)`
NGAY TRONG request thread rồi retry - cách này VẪN CHẠY ĐÚNG nhưng chiếm 1 Tomcat worker thread
trong suốt 5 giây chờ vô ích (liên hệ ngược lại Step 2: đây cũng là 1 dạng lãng phí tài nguyên
thread, dù không đến mức "bug crash").
Học được gì: tách được "công việc cần làm SAU 1 khoảng delay" ra khỏi thread đang xử lý request
hiện tại - request trả response ngay, không cần đợi cả chuỗi retry xong mới trả về.
Giúp ích gì: so sánh cụ thể - tự viết retry bằng vòng lặp + Thread.sleep() cần thêm 1 thread
riêng để không block request (code quản lý thread thủ công), còn `scheduler.schedule(...)` xử
lý sẵn phần lên lịch + chạy trên pool riêng, code chỉ còn vài dòng khai báo "làm gì, sau bao
lâu".
<<<

Vấn đề mới:

Payment gateway lỗi tạm thời. Bạn muốn retry sau 5 giây.

Giải pháp: ScheduledExecutorService.

```java
ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2);

scheduler.schedule(() -> {
    retryPayment(orderId);
}, 5, TimeUnit.SECONDS);
```

Chạy định kỳ:

```java
scheduler.scheduleAtFixedRate(() -> {
    syncOrderStatus();
}, 0, 10, TimeUnit.SECONDS);
```

Bạn học được:

| Concept                | Sinh ra để làm gì                                     |
| ---------------------- | --------------------------------------------------------|
| schedule               | Chạy sau delay                                        |
| scheduleAtFixedRate    | Chạy định kỳ theo mốc cố định                        |
| scheduleWithFixedDelay | Chạy sau khi task trước kết thúc một khoảng delay    |

Bài tập:

Viết retry payment tối đa 3 lần. Mỗi lần cách nhau 2 giây.

=====================================================================
PHASE 6: XỬ LÝ CPU-HEAVY VÀ DỪNG TASK AN TOÀN (Tuần 5)
=====================================================================

STEP 18: Xử lý dữ liệu lớn, CPU-heavy

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: 🟡 HIỆU NĂNG (không phải bug đúng/sai - tính tuần tự vẫn ra đúng kết quả, chỉ chậm hơn).
Khác Step 1 (song song hóa các tác vụ I/O ĐỘC LẬP), đây là chia nhỏ 1 bài toán TÍNH TOÁN THUẦN
CPU thành nhiều phần con để tận dụng nhiều CPU core cùng lúc - nên đo bằng thời gian thực thi
(benchmark), không nên coi vòng lặp tuần tự là "sai".
Học được gì: phân biệt CPU-bound (nghẽn vì tính toán, cần nhiều core) với I/O-bound (nghẽn vì
chờ mạng/disk, cần nhiều thread nhàn rỗi trong lúc chờ) - đây là 2 loại vấn đề cần 2 CÁCH GIẢI
KHÁC NHAU, dùng nhầm loại pool cho nhau (ví dụ dùng ForkJoinPool cho I/O chờ lâu) sẽ phản tác
dụng.
Giúp ích gì: hiểu đúng bản chất giúp KHÔNG lạm dụng parallelStream cho mọi vòng lặp - nếu dùng
trong request thread của web server, nó mặc định dùng chung ForkJoinPool.commonPool() với toàn
bộ ứng dụng, có thể vô tình làm chậm các tác vụ CPU-bound khác đang chạy song song mà không hề
biết.
<<<

Vấn đề mới:

Bạn cần tính tổng doanh thu từ 10 triệu records. Đây là CPU-bound, không phải I/O-bound.

Giải pháp: ForkJoinPool hoặc parallel stream.

Ví dụ đơn giản:

```java
long total = orders.parallelStream()
        .mapToLong(Order::amount)
        .sum();
```

Nhưng trong backend service, đừng lạm dụng parallelStream nếu đang chạy trong request thread. Nó có thể dùng common pool và ảnh hưởng task khác.

Ví dụ dùng trực tiếp ForkJoinPool với RecursiveTask (khi cần kiểm soát chia nhỏ bài toán rõ ràng hơn parallelStream, ví dụ tính tổng đệ quy chia đôi mảng):

```java
class SumTask extends RecursiveTask<Long> {
    private static final int THRESHOLD = 1000;
    private final long[] data;
    private final int start;
    private final int end;

    SumTask(long[] data, int start, int end) {
        this.data = data;
        this.start = start;
        this.end = end;
    }

    @Override
    protected Long compute() {
        int length = end - start;
        if (length <= THRESHOLD) {
            long sum = 0;
            for (int i = start; i < end; i++) {
                sum += data[i];
            }
            return sum;
        }
        int mid = start + length / 2;
        SumTask left = new SumTask(data, start, mid);
        SumTask right = new SumTask(data, mid, end);

        left.fork();                 // chạy nhánh trái async trên pool
        long rightResult = right.compute(); // nhánh phải chạy ngay trên thread hiện tại
        long leftResult = left.join();      // chờ nhánh trái xong

        return leftResult + rightResult;
    }
}

ForkJoinPool pool = ForkJoinPool.commonPool();
long total = pool.invoke(new SumTask(data, 0, data.length));
```

Bạn học được:

| Concept          | Sinh ra để làm gì                              |
| ---------------- | -------------------------------------------------|
| CPU-bound        | Nghẽn do tính toán                              |
| I/O-bound        | Nghẽn do chờ DB, API, file, network             |
| ForkJoinPool     | Chia nhỏ task tính toán rồi gộp kết quả (work-stealing) |
| RecursiveTask    | Task chia nhỏ đệ quy, có trả về kết quả          |
| RecursiveAction  | Giống RecursiveTask nhưng không trả về kết quả  |
| fork()/join()    | fork = giao nhánh cho pool chạy async, join = chờ kết quả nhánh đó |
| parallelStream   | Dễ dùng nhưng khó kiểm soát pool                |

Quy tắc thực tế:

| Workload         | Hướng xử lý                          |
| ---------------- | ---------------------------------------|
| Gọi DB/API nhiều | Executor hoặc virtual thread          |
| Tính toán nặng   | Pool size gần số CPU core             |
| Task blocking    | Không dùng chung pool với CPU task    |

STEP 19: Task bị treo, app không shutdown được

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: 🔴 BUG THẬT (resource-leak bug, đáng stress test qua nhiều chu kỳ start/stop). Task
"treo" (ví dụ gọi API bên ngoài không bao giờ trả lời) mà không có timeout/cancel đúng cách sẽ
giữ thread MÃI MÃI - đây không phải trade-off, mà là thiếu sót thực sự có thể làm cạn kiệt pool
theo thời gian, hoặc khiến app không bao giờ shutdown xong (leak resource khi restart/redeploy).
Học được gì: mọi tác vụ async PHẢI có ít nhất 1 trong 2: timeout (không chờ vô hạn) hoặc cách
hủy chủ động (cancel/interrupt) - không có gì đảm bảo external call luôn trả lời đúng hạn.
Giúp ích gì: đây là nguyên nhân phổ biến của hiện tượng "restart app bị treo/rất chậm" trong
production - shutdownNow() + awaitTermination() với timeout hợp lý giúp app dừng dứt khoát thay
vì chờ vô thời hạn các task đã bị treo từ trước.
<<<

Vấn đề mới:

Task gọi external API bị treo. App shutdown nhưng thread vẫn chạy.

Bạn cần học interrupt, timeout, cancellation.

Ví dụ:

```java
Future<String> future = executor.submit(() -> callSlowApi());

try {
    String result = future.get(2, TimeUnit.SECONDS);
} catch (TimeoutException e) {
    future.cancel(true);
}
```

Task nên tôn trọng interrupt:

```java
public void process() {
    while (!Thread.currentThread().isInterrupted()) {
        doSmallWork();
    }
}
```

Shutdown đúng:

```java
executor.shutdown();

if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
    executor.shutdownNow();
}
```

Bạn học được:

| Concept      | Sinh ra để làm gì             |
| ------------ | -------------------------------|
| interrupt    | Tín hiệu yêu cầu thread dừng   |
| cancel(true) | Cố interrupt task              |
| timeout      | Không chờ vô hạn                |
| shutdownNow  | Cố dừng task đang chạy          |

=====================================================================
PHASE 7: MODERN JAVA CONCURRENCY (Tuần 5-6)
=====================================================================

STEP 20: Backend có rất nhiều request blocking I/O

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: 🟡 HIỆU NĂNG/SCALE (không phải bug - platform thread vẫn cho kết quả đúng, chỉ giới hạn
về SỐ LƯỢNG concurrent request có thể phục vụ hiệu quả). Virtual Thread không sửa lỗi gì, nó mở
rộng khả năng SCALE cho workload I/O-bound - nên đo bằng benchmark (số request đồng thời xử lý
được, memory per thread), không nên gọi platform thread là "sai cách làm cũ".
Học được gì: virtual thread giúp viết code BLOCKING STYLE (dễ đọc, dễ debug - giống Step 1-19
đã học) nhưng vẫn scale tốt cho hàng chục nghìn request I/O đồng thời, điều mà platform thread
khó làm được vì mỗi platform thread tốn ~1MB stack thật trên OS.
Giúp ích gì: virtual thread KHÔNG làm DB nhanh hơn hay tăng connection pool - đây là điểm dễ
hiểu lầm nhất. Nếu DB pool giới hạn 20 connection, dù có 100.000 virtual thread gọi đồng thời,
vẫn chỉ 20 query chạy thật cùng lúc, phần còn lại xếp hàng chờ connection - virtual thread chỉ
giải quyết việc "không tốn resource để GIỮ các request đang chờ", không giải quyết giới hạn ở
tầng downstream (DB, API bên ngoài). Điểm dễ hiểu lầm THỨ HAI là "pinning" - code cũ dùng
`synchronized` bao quanh I/O có thể âm thầm làm mất lợi ích scale của virtual thread mà không hề
báo lỗi gì, phải biết cách phát hiện (tracePinnedThreads, JFR) mới nhận ra được.
<<<

Vấn đề mới:

Một service gọi DB, Redis, HTTP API. Mỗi request phần lớn là chờ I/O. Nếu dùng platform thread, bạn phải tính pool cẩn thận.

Giải pháp hiện đại: Virtual Thread, phù hợp với nhiều blocking I/O task. Oracle mô tả virtual threads là lightweight threads giúp giảm effort khi viết, maintain và debug ứng dụng concurrent throughput cao. ([Oracle Docs][2])

Ví dụ:

```java
try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
    Future<String> result = executor.submit(() -> callExternalApi());
    System.out.println(result.get());
}
```

Spring Boot concept:

```java
@Bean
ExecutorService taskExecutor() {
    return Executors.newVirtualThreadPerTaskExecutor();
}
```

Bạn học được:

| Concept         | Sinh ra để làm gì                                          |
| --------------- | --------------------------------------------------------------|
| Virtual Thread  | Chạy nhiều blocking task với code dễ đọc                     |
| Platform Thread | Thread truyền thống gắn với OS thread                        |
| Thread pool     | Vẫn hữu ích cho CPU-bound hoặc giới hạn tài nguyên           |
| Connection pool | Vẫn phải giới hạn DB connection, dù virtual thread nhiều     |
| Carrier thread  | Platform thread thật chạy bên dưới, virtual thread mount/unmount lên đó |
| Pinning         | Virtual thread bị "ghim" cứng vào carrier thread khi block trong synchronized/native, mất lợi ích scale |
| tracePinnedThreads / JFR | Công cụ phát hiện pinning: in stack trace hoặc ghi event jdk.VirtualThreadPinned |

Cạm bẫy khác của virtual thread: PINNING.

Virtual thread chạy trên "carrier thread" (1 platform thread thật, lấy từ 1 ForkJoinPool ẩn bên
trong JDK) - khi virtual thread block (chờ I/O), bình thường JDK sẽ "unmount" nó khỏi carrier
thread, để carrier thread đó rảnh ra phục vụ virtual thread KHÁC ngay lập tức. Đây chính là lý do
virtual thread scale tốt cho khối lượng lớn request I/O-bound.

Nhưng có 2 trường hợp virtual thread KHÔNG unmount được, gọi là "pinning" - nó bị "ghim" cứng vào
carrier thread trong suốt thời gian block:

1. Đang thực thi bên trong khối `synchronized` (không nhất thiết phải block ngay trong khối đó -
   chỉ cần đang ở trong khối `synchronized` mà gọi 1 việc block khác như I/O là đã bị pin).
2. Đang gọi vào code native (JNI/foreign function).

```java
public synchronized void unsafeForVirtualThread() {
    // Nếu bên trong đây có network call/DB call block lâu,
    // virtual thread bị PIN vào carrier thread suốt thời gian đó -
    // carrier thread không thể phục vụ virtual thread khác trong lúc này.
    callSlowExternalApi();
}
```

Hậu quả: nếu code chạy trên virtual thread có nhiều đoạn `synchronized` bao quanh I/O chậm, số
carrier thread thực tế bị chiếm dụng có thể tăng cao đúng như platform thread truyền thống - làm
mất lợi ích scale của virtual thread mà không ai nhận ra, vì code vẫn "chạy đúng", chỉ là không
scale như kỳ vọng (bug loại 🟡 hiệu năng, không phải bug đúng/sai, giống tinh thần của step này).

Ghi chú quan trọng: từ JDK 24 (JEP 491), JVM đã loại bỏ phần lớn tình huống pinning do
`synchronized` gây ra - nhưng nếu team đang chạy JDK 21-23, pinning do `synchronized` vẫn là rủi ro
thật, cần kiểm tra kỹ trước khi kết luận "virtual thread ổn với code cũ dùng synchronized". Luôn
kiểm tra version JDK thực tế trước khi áp dụng kết luận này.

Cách phát hiện pinning:

- Chạy JVM với flag `-Djdk.tracePinnedThreads=full` (hoặc `short`) - JVM in ra stack trace mỗi khi
  1 virtual thread bị pin đủ lâu, chỉ thẳng dòng code gây pinning.
- Dùng JDK Flight Recorder (JFR): bật recording rồi tìm event `jdk.VirtualThreadPinned` - phù hợp
  hơn để quan sát production vì overhead thấp hơn tracePinnedThreads.

Cách giảm pinning trên JDK 21-23: thay `synchronized` bằng `ReentrantLock` (Step 11) ở đoạn code có
I/O bên trong khối lock, vì `ReentrantLock` không gây pinning:

```java
private final ReentrantLock lock = new ReentrantLock();

public void safeForVirtualThread() {
    lock.lock();
    try {
        callSlowExternalApi(); // an toàn, không pin carrier thread khi dùng ReentrantLock
    } finally {
        lock.unlock();
    }
}
```

Nhưng đây KHÔNG có nghĩa là giữ lock quanh I/O chậm bỗng trở thành thiết kế tốt. `ReentrantLock`
chỉ tránh carrier-thread pinning; lock contention, thời gian chờ lock và khả năng nghẽn tài nguyên
vẫn còn nguyên. Nếu có thể, thiết kế tốt hơn là không giữ bất kỳ lock nào trong lúc gọi I/O.

Điểm quan trọng:

Virtual thread không làm DB nhanh hơn. Nếu DB pool chỉ có 20 connections, bạn vẫn chỉ có 20 query DB chạy thật cùng lúc.

STEP 21: Nhiều virtual thread con cần quản lý vòng đời cùng nhau (MỚI)

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: 🟢 CHẤT LƯỢNG CODE (không phải bug của CompletableFuture, mà là thiếu sót cần code thêm
để bù). CompletableFuture.allOf() KHÔNG tự động hủy các future còn lại khi 1 cái lỗi - nếu muốn
hành vi "1 lỗi thì hủy tất cả", bạn phải TỰ VIẾT thêm logic gọi cancel() cho từng future còn
lại trong khối exceptionally/whenComplete, dễ quên hoặc quên gọi đủ, dẫn tới task mồ côi tiếp
tục chạy tốn tài nguyên dù kết quả không còn cần dùng nữa.
Học được gì: khái niệm "structured" - coi 1 nhóm subtask cha-con như 1 đơn vị duy nhất, cha chỉ
kết thúc khi mọi con đã kết thúc (thành công hoặc bị hủy) - giúp code dễ suy luận về vòng đời
hơn nhiều so với các future rời rạc không ai quản lý chung.
Giúp ích gì: so sánh cụ thể - tự viết "hủy các task còn lại khi 1 task lỗi" bằng CompletableFuture
cần thêm List<Future> để track + vòng lặp gọi cancel() thủ công; với StructuredTaskScope, hành
vi này là MẶC ĐỊNH của ShutdownOnFailure, không cần viết thêm dòng nào - code ngắn hơn và khó
viết sai hơn. Step này cũng giới thiệu `ScopedValue` - người bạn đồng hành của StructuredTaskScope,
giải quyết đúng điểm yếu "không tự propagate cho subtask con" của ThreadLocal đã học ở Step 14.
<<<

Vấn đề mới:

Bạn dùng CompletableFuture.allOf() để gọi 3 API song song (Step 16). Nhưng nếu 1 API lỗi, các API còn lại vẫn tiếp tục chạy tốn tài nguyên, và code xử lý lỗi/hủy khá thủ công, dễ leak virtual thread nếu quên xử lý exception.

Giải pháp: Structured Concurrency (API preview từ Java 21, hoàn thiện dần ở các bản mới) — coi 1 nhóm subtask chạy song song như 1 đơn vị công việc duy nhất, có vòng đời rõ ràng: hoặc tất cả cùng thành công, hoặc hủy tất cả khi 1 task lỗi.

Ví dụ dưới đây dùng syntax Java 21-24 preview (`new StructuredTaskScope.ShutdownOnFailure()`). Từ
JDK 25/26, API Structured Concurrency đang đổi theo hướng `StructuredTaskScope.open(...)` và Joiner,
nên khi dùng thật phải kiểm tra đúng version JDK đang chạy thay vì copy syntax máy móc.

```java
try (var scope = new StructuredTaskScope.ShutdownOnFailure()) {
    Supplier<Order> orderTask = scope.fork(() -> getOrder(orderId));
    Supplier<Payment> paymentTask = scope.fork(() -> getPayment(orderId));
    Supplier<Shipment> shipmentTask = scope.fork(() -> getShipment(orderId));

    scope.join();           // chờ tất cả xong hoặc 1 task lỗi
    scope.throwIfFailed();  // nếu có lỗi, ném exception ngay, các task khác đã tự bị hủy

    OrderDetail detail = new OrderDetail(
            orderTask.get(), paymentTask.get(), shipmentTask.get());
}
```

Bạn học được:

| Concept                  | Sinh ra để làm gì                                                     |
| --------------------------- | --------------------------------------------------------------------- |
| Structured Concurrency    | Nhóm nhiều subtask thành 1 đơn vị công việc có vòng đời rõ ràng (cha chỉ kết thúc khi mọi con kết thúc) |
| StructuredTaskScope        | Scope quản lý fork/join các subtask, tự động hủy phần còn lại khi lỗi |
| ShutdownOnFailure          | Policy: 1 task lỗi thì hủy toàn bộ scope ngay lập tức                 |
| So với CompletableFuture   | CompletableFuture không tự hủy các future còn lại khi 1 cái lỗi; Structured Concurrency làm điều này mặc định, code cũng đọc tuần tự dễ hiểu hơn callback chain |

Ghi chú: Đây là API còn đang preview/hoàn thiện qua các bản JDK (tùy version cần bật flag `--enable-preview`). Không bắt buộc dùng ngay trong production nếu team chưa lên JDK mới, nhưng nên hiểu tư duy "cha con cùng sống cùng chết" vì đây là hướng đi tương lai của Java concurrency, thay thế dần các pattern CompletableFuture phức tạp.

ScopedValue - người bạn đồng hành của Structured Concurrency.

`StructuredTaskScope` giải quyết vấn đề "vòng đời" của các subtask (step này). Nhưng còn 1 vấn đề
khác hay gặp khi có nhiều subtask chạy song song: làm sao TRUYỀN dữ liệu context (traceId, user
hiện tại, transaction...) từ thread cha xuống các subtask con 1 cách AN TOÀN? Step 14 đã học
ThreadLocal cho việc này, nhưng ThreadLocal có 2 điểm yếu đúng vào lúc cần dùng cùng structured
concurrency:

1. ThreadLocal là MUTABLE - bất kỳ đâu trong code cũng có thể gọi `set()` để đổi giá trị, không có
   gì đảm bảo giá trị không bị thay đổi giữa chừng bởi 1 đoạn code khác dùng chung thread.
2. ThreadLocal KHÔNG tự propagate sang thread/subtask con - đã nêu ở Step 14, phải tự truyền tay.

`ScopedValue<T>` (JEP, ổn định dần cùng lộ trình với Structured Concurrency vì cả 2 được thiết kế
để dùng CÙNG NHAU) giải quyết cả 2 điểm yếu trên:

```java
public class TraceContext {
    public static final ScopedValue<String> TRACE_ID = ScopedValue.newInstance();
}

// Thiết lập giá trị CHỈ trong phạm vi của khối run() - tự động dọn dẹp khi khối này kết thúc
ScopedValue.where(TraceContext.TRACE_ID, UUID.randomUUID().toString())
        .run(() -> {
            try (var scope = new StructuredTaskScope.ShutdownOnFailure()) {
                // Các subtask fork bên trong đây tự động THẤY được TRACE_ID.get() giống thread cha,
                // không cần truyền tay như với ThreadLocal
                var orderTask = scope.fork(() -> getOrder(orderId));
                var paymentTask = scope.fork(() -> getPayment(orderId));
                scope.join();
                scope.throwIfFailed();
            }
        });
```

Bên trong bất kỳ method nào được gọi trong khối `run()` ở trên (kể cả trong các subtask con), gọi
`TraceContext.TRACE_ID.get()` sẽ luôn trả về đúng giá trị đã set - không cần truyền tham số, không
cần InheritableThreadLocal, và giá trị này KHÔNG THỂ bị đổi giữa chừng (immutable trong scope) như
ThreadLocal cho phép qua `set()`.

So sánh ThreadLocal vs ScopedValue:

| Đặc điểm                        | ThreadLocal                                              | ScopedValue                                                |
| ----------------------------------- | ------------------------------------------------------------ | --------------------------------------------------------------|
| Có thể đổi giá trị giữa chừng?     | Có, gọi `set()` bất kỳ lúc nào                              | Không - immutable trong suốt khối `run()`                    |
| Dọn dẹp                           | Thủ công, PHẢI nhớ gọi `remove()`                            | Tự động khi khối `run()` kết thúc, không thể quên            |
| Truyền cho subtask con             | KHÔNG tự động (trừ InheritableThreadLocal, vẫn hạn chế)      | Tự động, thiết kế sẵn để dùng cùng StructuredTaskScope        |
| Rủi ro leak qua thread pool         | Có nếu quên remove() (Step 14 đã học)                        | Không, vì không có "giá trị còn sót lại" sau khi scope đóng   |
| Phù hợp nhất khi nào               | Code cũ, chưa dùng structured concurrency/virtual thread     | Code mới dùng virtual thread + StructuredTaskScope            |

Đánh đổi: trạng thái ổn định của `ScopedValue` và `StructuredTaskScope` không giống nhau qua mọi JDK
(`ScopedValue` đã tiến tới ổn định sớm hơn, còn Structured Concurrency vẫn tiếp tục preview ở các
bản mới). Vì vậy khi dùng production phải kiểm tra version JDK thật. Ngoài ra, mô hình "immutable,
chỉ set trong 1 khối run()" đòi hỏi thiết kế lại code so với thói
quen "set() rồi remove() ở finally" quen thuộc của ThreadLocal - không phải chỉ đổi tên class là
xong, cần tư duy lại luồng dữ liệu context theo hướng "khối phạm vi" (scope) thay vì "vòng đời
thread".

Bạn học được (bổ sung):

| Concept                    | Sinh ra để làm gì                                                          |
| ----------------------------- | ------------------------------------------------------------------------------|
| ScopedValue                 | Context immutable, tự dọn dẹp, tự propagate cho subtask con - hiện đại hơn ThreadLocal khi dùng cùng structured concurrency |
| ScopedValue.where().run()   | Định nghĩa PHẠM VI (scope) mà giá trị có hiệu lực, tự hết hiệu lực khi khối kết thúc |

STEP 22: Áp dụng vào Spring Boot production

>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG
Loại: TỔNG HỢP (không phải 1 concept riêng lẻ). Đây là bước ÁP DỤNG mọi kiến thức Phase 1-7 vào
1 framework thật (Spring Boot), nơi các khái niệm trừu tượng (thread pool, ThreadLocal, timeout)
gặp thêm các ràng buộc thực tế: transaction chạy theo thread nào, log context (MDC) có xuyên
suốt qua thread khác không, @Async có thực sự bật hay bị âm thầm bỏ qua.
Học được gì: các lỗi cấu hình Spring @Async phổ biến (quên @EnableAsync, nhầm tưởng
transaction tự động theo qua thread khác - KHÔNG TỰ ĐỘNG vì transaction cũng dựa trên
ThreadLocal ở tầng dưới, liên hệ trực tiếp Step 14) đều là 🔴 BUG THẬT nếu cấu hình sai, không
phải trade-off.
Giúp ích gì: đây là bước kết nối lý thuyết với công việc hàng ngày thực tế trên Spring Boot -
mọi kiến thức Thread/Executor/ThreadLocal (Phase 1-3) đều tái xuất hiện ở đây dưới lớp áo
@Async, nên nếu các Phase trước chưa vững, Phase này sẽ chỉ là "làm theo mẫu" mà không hiểu tại
sao mẫu đó đúng.
<<<

Vấn đề mới:

Bạn dùng @Async nhưng không hiểu nó chạy ở đâu.

Ví dụ:

```java
@Async("orderExecutor")
public CompletableFuture<Void> sendEmailAsync(Order order) {
    sendEmail(order);
    return CompletableFuture.completedFuture(null);
}
```

Config:

```java
@Bean(name = "orderExecutor")
public Executor orderExecutor() {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(10);
    executor.setMaxPoolSize(20);
    executor.setQueueCapacity(100);
    executor.setThreadNamePrefix("order-");
    executor.initialize();
    return executor;
}
```

Bạn cần nhớ:

| Vấn đề production                        | Cách nghĩ đúng                        |
| ------------------------------------------- | ---------------------------------------|
| @Async không chạy                         | Có enable @EnableAsync chưa           |
| Transaction không hoạt động như kỳ vọng  | Async chạy thread khác                |
| Log mất traceId                           | Cần truyền MDC/context (xem lại Step 14 - ThreadLocal) |
| Pool quá lớn                              | Có thể làm DB/API downstream quá tải  |
| Queue vô hạn                              | Có thể làm memory tăng (xem lại Step 9) |
| Không biết pool có đang nghẽn không       | Expose active count/queue size/rejection count qua Micrometer (xem lại Step 9 - executor observability) |
| Exception bị nuốt                         | Cần handler hoặc return Future        |

=====================================================================
PROJECT LUYỆN TẬP THEO 8 GIAI ĐOẠN
=====================================================================

| Giai đoạn | Bài toán                                                        | Component cần dùng                                          |
| --------- | ------------------------------------------------------------------ | --------------------------------------------------------------|
| 1         | Tạo order tuần tự, sau đó chạy inventory và payment song song, tái hiện và fix 1 deadlock | Thread, join, wait/notify, lock ordering        |
| 2         | Xử lý 1.000 order nhưng chỉ 10 order chạy cùng lúc, load test thấy OOM rồi fix | ExecutorService, ThreadPoolExecutor tường minh |
| 3         | Đếm số order thành công chính xác                                 | synchronized, AtomicInteger                                  |
| 4         | Tách order submit và order processing                             | BlockingQueue                                                |
| 5         | Cache product đọc nhiều, gắn traceId xuyên suốt request            | ConcurrentHashMap, ThreadLocal                               |
| 6         | 4 worker xử lý batch theo từng round, 3 bước phải chờ nhau xong mới confirm | CyclicBarrier, CountDownLatch, Semaphore     |
| 7         | Lấy order detail từ 3 API song song, thêm timeout, retry, shutdown an toàn | CompletableFuture, ScheduledExecutorService, Future timeout, cancel |
| 8         | Chuyển workload I/O sang virtual thread, đưa vào Spring Boot       | Virtual Thread, Structured Concurrency, @Async, custom executor, MDC, transaction |

=====================================================================
THỨ TỰ HỌC CHI TIẾT TRONG 6 TUẦN
=====================================================================

| Tuần   | Học gì                                                                               | Output cần làm được                                          |
| ------ | ---------------------------------------------------------------------------------------| ----------------------------------------------------------------|
| Tuần 1 | Thread, Runnable, join, synchronized, volatile, AtomicInteger, wait/notify, deadlock/livelock/starvation, JMM & happens-before | Giải thích được race condition, visibility, và vì sao deadlock xảy ra |
| Tuần 2 | ExecutorService, Callable, Future, timeout, executor pitfalls (unbounded queue, rejection policy), BlockingQueue | Viết được async task có kết quả, dừng đúng, và cấu hình pool an toàn cho production |
| Tuần 3 | ReentrantLock, ReadWriteLock, StampedLock, ConcurrentHashMap, ThreadLocal              | Thiết kế lock tối ưu và quản lý context (traceId) đúng cách qua thread pool |
| Tuần 4 | CountDownLatch, Semaphore, CyclicBarrier, CompletableFuture, ScheduledExecutorService  | Thiết kế được producer-consumer, coordination nhiều thread, và compose async flow |
| Tuần 5 | ForkJoinPool, RecursiveTask, interrupt, timeout, cancellation, shutdown an toàn        | Chia nhỏ bài toán CPU-bound và dừng task/app sạch sẽ          |
| Tuần 6 | Virtual Thread, Structured Concurrency, Spring @Async, pool sizing, MDC, transaction   | Build được order service async giống production               |

=====================================================================
CÁCH HỌC ĐỂ KHÔNG CHỈ NHỚ KEYWORD
=====================================================================

| Khi gặp keyword    | Đừng hỏi                        | Hãy hỏi                                         |
| ------------------- | ---------------------------------- | -----------------------------------------------|
| synchronized        | Cú pháp là gì                     | Shared state nào đang bị tranh chấp             |
| volatile            | Nó có giống synchronized không   | Vấn đề là visibility hay atomicity              |
| wait/notify         | Khi nào gọi hàm nào               | Có đang busy-wait tốn CPU không                 |
| ExecutorService     | Có mấy loại pool                  | Task này CPU-bound hay I/O-bound                |
| BlockingQueue       | Queue nào nhanh hơn                | Producer có thể đẩy nhanh hơn consumer không    |
| ThreadLocal         | API dùng sao                      | Dữ liệu này có bị leak khi thread bị tái sử dụng không |
| CompletableFuture   | thenApply khác thenCompose gì     | Flow async này phụ thuộc nhau hay độc lập       |
| Semaphore           | Dùng để lock à                   | Mình cần giới hạn bao nhiêu task chạy cùng lúc  |
| Virtual Thread      | Có thay Executor không            | Workload này có blocking I/O nhiều không        |
| Structured Concurrency | API mới này cú pháp sao         | Các subtask có nên sống chết cùng nhau không    |

=====================================================================
ROADMAP KẾT THÚC Ở LEVEL NÂNG CAO
=====================================================================

Sau khi đi hết 8 phase trên, bạn học tiếp 5 phần này:

| Chủ đề nâng cao       | Khi nào học                    | Mục tiêu                                     |
| ---------------------- | ---------------------------------| ------------------------------------------------|
| Lock-free programming | Sau AtomicInteger, StampedLock  | Hiểu CAS sâu hơn, ABA problem, `AtomicStampedReference`, `LongAdder`/`LongAccumulator` (đếm dồn hiệu năng cao), `VarHandle` (truy cập field ở mức thấp, thay thế dần `Unsafe`) |
| Thread pool tuning    | Sau ExecutorService, executor pitfalls | Biết set core, max, queue, rejection policy theo tải thực tế; dùng `ThreadFactory`, `getActiveCount()`, metrics của executor để quan sát production (xem thêm Step 9) |
| Reactive programming  | Sau CompletableFuture           | Hiểu khác nhau giữa async và non-blocking, Project Reactor/RxJava |
| Concurrency testing   | Sau Spring Boot async           | Lấy thread dump bằng `jstack` hoặc `Thread.getAllStackTraces()`, phát hiện deadlock bằng `ThreadMXBean.findDeadlockedThreads()`, test race condition/timing bằng thư viện `jcstress` (JCStress - chuyên cho concurrency), hoặc chờ điều kiện async trong test bằng `Awaitility` thay vì `Thread.sleep()` đoán mò |
| Coordination nâng cao | Sau CountDownLatch/Semaphore    | `Phaser` (barrier nhiều pha, số party có thể thay đổi động), `LockSupport` (park/unpark - nền tảng để tự viết lock/queue riêng, chính AQS bên trong Lock cũng dùng cái này) |

Mini checklist khi nhìn một bài concurrency:

| Câu hỏi                                              | Lý do                                                |
| --------------------------------------------------------| --------------------------------------------------------|
| Có shared mutable state không                          | Nếu có, cần lock hoặc atomic                          |
| Task là CPU-bound hay I/O-bound                        | Quyết định pool size và virtual thread                |
| Có cần kết quả trả về không                            | Chọn Runnable, Callable, Future, CompletableFuture     |
| Có cần chờ nhiều task không                            | Chọn CountDownLatch, CyclicBarrier hoặc allOf          |
| Có nguy cơ quá tải không                               | Cần bounded queue hoặc Semaphore, rejection policy rõ ràng |
| Có timeout không                                       | Không để thread chờ vô hạn                            |
| Có shutdown đúng không                                 | Tránh leak thread khi app stop                        |
| Có context như traceId, security, transaction không    | Rất quan trọng trong Spring Boot, dùng ThreadLocal đúng cách |
| Có nguy cơ deadlock không                              | Kiểm tra thứ tự lock giữa các resource                |

Nên học theo thứ tự phase này. Đừng nhảy ngay vào CompletableFuture hoặc Virtual Thread. Nếu chưa hiểu race condition, visibility, deadlock, lock và pool, các API cao hơn sẽ chỉ là keyword.

[1]: https://docs.oracle.com/javase/tutorial/essential/concurrency/index.html?utm_source=chatgpt.com "Lesson: Concurrency (The Java™ Tutorials > Essential ..."
[2]: https://docs.oracle.com/en/java/javase/21/core/virtual-threads.html?utm_source=chatgpt.com "Virtual Threads - Java"
