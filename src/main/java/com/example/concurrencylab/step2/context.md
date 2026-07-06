# Context Step 2 — Không tạo thread tùy tiện khi hệ thống đang chịu tải

> Tiếp nối trực tiếp Step 1: Step 1 dùng `new Thread()` thủ công để chạy song song, và đã cảnh
> báo trước "nếu 100 request cùng lúc thì sao?". Step 2 chính là câu trả lời cho câu hỏi đó.

## 0. Khái niệm nền tảng cần biết trước

- **OS thread là tài nguyên có giới hạn, không phải vô hạn.** Mỗi thread Java tương ứng 1-1 với
  1 thread thật của hệ điều hành (platform thread — phân biệt với "virtual thread" sẽ học ở Step
  20). Mỗi OS thread cần: (1) một vùng nhớ stack riêng (thường 512KB-1MB tùy cấu hình JVM/OS),
  (2) một số cấu trúc dữ liệu nội bộ trong kernel để hệ điều hành theo dõi và lập lịch (schedule)
  cho thread đó. Hệ điều hành và JVM đều có giới hạn thực tế cho số thread có thể tồn tại cùng
  lúc (phụ thuộc RAM, cấu hình `ulimit`/`pids_limit`...).
- **`ExecutorService` là gì?** Đây là một interface trong `java.util.concurrent` đại diện cho "một
  nhóm thread (pool) dùng để chạy nhiều task, có thể tái sử dụng thread thay vì tạo mới mỗi lần".
  Thay vì tự viết `new Thread(...).start()` mỗi khi cần chạy 1 việc, ta "nộp" (submit) task vào
  1 `ExecutorService` có sẵn, và chính executor đó quyết định lấy 1 thread rảnh trong pool để
  chạy task, hoặc xếp task vào hàng đợi nếu tất cả thread đang bận.
- **`Executors.newFixedThreadPool(n)` là gì?** Đây là 1 factory method tiện lợi tạo ra 1
  `ThreadPoolExecutor` với đúng `n` thread cố định — dù ít việc hay nhiều việc, pool luôn duy trì
  đúng `n` thread (không tự tăng/giảm). Nếu có nhiều task hơn số thread rảnh, các task thừa được
  xếp vào 1 hàng đợi nội bộ (queue) để chờ tới lượt.
- **`submit()` khác `execute()` ở điểm nào?** `submit(Callable/Runnable)` trả về 1 đối tượng
  `Future` đại diện cho "kết quả sẽ có trong tương lai" — có thể gọi `future.get()` để chờ và lấy
  kết quả (hoặc exception nếu task đó ném lỗi). `execute(Runnable)` thì chỉ "bắn và quên"
  (fire-and-forget), không trả về gì để theo dõi.

## Situation (Tình huống)

Tiếp nối câu chuyện Step 1: bạn đã sửa xong latency bằng cách tạo 3 thread riêng cho mỗi request.
Giải pháp này hoạt động tốt trong benchmark 40 connection. Nhưng rồi đội vận hành báo tin: sắp có
một chiến dịch flash sale, dự kiến traffic tăng đột biến — có thể lên tới hàng trăm request đặt
hàng đồng thời trong vài giây đầu (thay vì rải đều).

Vì mỗi request tới endpoint "fixed" của Step 1 tạo ra chính xác 3 thread mới (`new Thread()`),
nếu có 150 request đồng thời, JVM phải tạo ra tới 450 OS thread mới NGAY LẬP TỨC, cộng dồn thêm
vào số thread đã có sẵn (JVM baseline, thread của Tomcat, GC threads...). Team quyết định thử load
test thật để kiểm chứng nỗi lo này trước khi campaign diễn ra — dùng script bắn 150 connection
đồng thời trong 8 giây vào endpoint tạo raw thread, đồng thời liên tục lấy mẫu số thread JVM đang
sống qua endpoint Actuator Prometheus (`jvm_threads_live_threads`).

Kết quả: số thread JVM tăng vọt không kiểm soát theo tải. Số liệu đo được dao động giữa các lần
chạy (baseline phụ thuộc trạng thái JVM lúc đó — JIT compiler thread, GC thread, v.v. không cố
định tuyệt đối), nhưng luôn cho ra cùng 1 kết luận định tính: **thread tăng gần tuyến tính, không
có trần**. Hai lần verify độc lập cho các con số cụ thể:

- Lần 1 (test cơ bản, dùng để viết benchmark chính thức): baseline ~22 thread → tăng tới đỉnh
  khoảng ~212 thread khi bắn tải — tăng khoảng **9,6 lần**.
- Lần 2 (test ở mức tải cao hơn, 150 connection, ghi trong comment code của
  `simulator/step2.js`): baseline ~60 thread → tăng tới đỉnh khoảng ~480 thread — tăng khoảng
  **8 lần**.

Điểm mấu chốt không nằm ở con số baseline tuyệt đối (22 hay 60 — số này phụ thuộc môi trường chạy
tại thời điểm đo), mà ở TỶ LỆ TĂNG: cả 2 lần đo đều cho thấy mức tăng 8-10 lần khi tải tăng, và
KHÔNG có giới hạn trên nào cả — càng tăng tải, thread càng tăng theo, không dừng ở đâu. Nếu tải đủ
cao (script `--advanced` cố tình đẩy tới 220 connection để vượt giới hạn `pids_limit=400` của
container), JVM thực sự đã ném ra lỗi thật:

```
java.lang.OutOfMemoryError: unable to create new native thread
    at com.example.concurrencylab.step2.Step2Controller.placeOrderBuggy(...)
```

Đây không phải lý thuyết suông — lỗi này đã được xác nhận xảy ra thật ít nhất 1 lần trong quá
trình kiểm thử, kèm theo hệ quả nghiêm trọng hơn: ở mức tải cực cao, có khả năng cả các thread nội
bộ của Tomcat (Acceptor, Poller — chịu trách nhiệm nhận connection mới) cũng bị OOM giết chết,
khiến toàn bộ container "đơ" (wedge) và cần restart thủ công để hồi phục — không chỉ riêng request
đang xử lý bị lỗi, mà CẢ SERVICE ngừng nhận request mới.

## Task (Nhiệm vụ)

Mục tiêu không còn đơn thuần là "giảm thời gian xử lý" như Step 1 nữa — mà là **giữ hệ thống ổn
định và có thể dự đoán được mức tiêu thụ tài nguyên, ngay cả khi tải tăng đột biến không báo
trước**. Cụ thể: phải trả lời được câu hỏi "worst case, hệ thống này dùng tối đa bao nhiêu
thread?" bằng MỘT con số cụ thể, thay vì "không biết, phụ thuộc traffic".

## Action (Hành động)

**Phiên bản buggy** (Step2Controller, endpoint `/buggy/place-order`): mỗi request tạo mới 2 raw
`Thread` để chạy song song `reserveInventory()` và `chargePayment()`, y hệt cách làm ở bản fixed
của Step 1 — không có gì giới hạn số thread được tạo.

```java
Thread inventoryThread = new Thread(OrderWork::reserveInventory);
Thread paymentThread = new Thread(OrderWork::chargePayment);
inventoryThread.start(); // request A tạo 2 thread mới
paymentThread.start();
// Nếu 150 request cùng tới -> 300 thread mới được tạo NGAY LẬP TỨC, không hàng đợi, không giới hạn
```

**Phiên bản fixed** (Step2Config + Step2Controller, endpoint `/fixed/place-order`): tạo SẴN 1
`ExecutorService` với đúng 20 thread cố định khi ứng dụng khởi động (không phải mỗi request), rồi
mọi request đều `submit()` task vào pool DÙNG CHUNG này:

```java
// Step2Config.java — tạo 1 lần khi app khởi động, dùng CHUNG cho mọi request
@Bean(name = "step2Executor", destroyMethod = "shutdown")
public ExecutorService step2Executor() {
    return Executors.newFixedThreadPool(20); // CHỈ 20 thread, bất kể tải bao nhiêu
}
```

```java
// Step2Controller.java — mỗi request KHÔNG tạo thread mới, chỉ "gửi việc" vào pool có sẵn
Future<?> inventoryFuture = step2Executor.submit(OrderWork::reserveInventory);
Future<?> paymentFuture = step2Executor.submit(OrderWork::chargePayment);
inventoryFuture.get(); // chờ kết quả, tương tự join() nhưng thread lấy từ pool có sẵn, không tạo mới
paymentFuture.get();
```

Khác biệt cốt lõi: dù có 1 hay 1000 request đồng thời gửi tới endpoint fixed, JVM CHỈ BAO GIỜ có
tối đa 20 thread phục vụ việc này. Request thứ 21 trở đi không bị từ chối — nó chỉ đơn giản phải
CHỜ trong hàng đợi nội bộ của executor tới khi có 1 trong 20 thread rảnh ra.

## Result (Kết quả) — số đo thật, đã verify qua load test

- **Trước khi fix**: số thread JVM tăng từ baseline ~22 lên tối đa ~212 khi bắn tải 150
  connection trong 8 giây (tăng ~9,6 lần) — không có giới hạn trên, tăng theo tải. Ở mức tải cao
  hơn nữa (220 connection, vượt `pids_limit=400` của container), đã ghi nhận
  `OutOfMemoryError: unable to create new native thread` thật.
- **Sau khi fix**: cùng điều kiện tải, số thread JVM chỉ tăng lên tối đa ~112 (con số này KHÔNG
  phải riêng 20 thread của pool — nó bao gồm cả baseline threads của JVM/Tomcat cộng với 20
  thread pool, cộng thêm các thread tạm thời khác của framework; điểm quan trọng là con số này
  ỔN ĐỊNH, không tiếp tục tăng thêm dù tải có tăng cao hơn nữa).
- **Ý nghĩa thực tế**: bản fixed biến "số thread không thể đoán trước" thành "số thread có trần
  rõ ràng, biết trước". Đây là thứ đội vận hành cần để lập kế hoạch capacity (dự trù RAM, số pod,
  giới hạn container) trước khi campaign diễn ra.

## Trade-off (Những điều phải đánh đổi)

1. **Đánh đổi lớn nhất: latency có thể tăng khi pool bận, vì request phải xếp hàng.** Nếu pool
   chỉ có 20 worker nhưng có 200 request đồng thời, 20 request đầu được xử lý ngay, còn 180 request
   còn lại phải chờ trong hàng đợi tới khi có thread rảnh. Nếu mỗi task tốn ~1 giây, request thứ
   180 trong hàng đợi có thể phải chờ tới 9 giây (180/20 × 1s) trước khi bắt đầu được xử lý — tệ
   hơn nhiều so với việc "cứ tạo thread mới cho nhanh", XÉT VỀ LATENCY CỦA 1 REQUEST ĐƠN LẺ. Đây
   chính xác là điều user hỏi: "chuyện gì xảy ra nếu đầy hàng đợi (queue)?" — câu trả lời đầy đủ
   nằm ở điểm số 2 ngay dưới đây, vì thực ra "hàng đợi" ở bản fixed hiện tại KHÔNG có giới hạn.
2. **Cạm bẫy ẩn: `Executors.newFixedThreadPool()` giới hạn ĐÚNG số THREAD, nhưng KHÔNG giới hạn
   số TASK được xếp hàng chờ.** Đây là phát hiện quan trọng cần nói rõ, vì nó dễ tạo cảm giác an
   toàn sai: nhìn bề ngoài, `newFixedThreadPool(20)` "nghe có vẻ" đã giới hạn tài nguyên hoàn
   toàn. Nhưng thực chất, bên trong nó dùng một `LinkedBlockingQueue` KHÔNG GIỚI HẠN dung lượng
   (unbounded) để xếp các task chưa chạy được. Nếu có 1 triệu request submit dồn dập trong khi
   pool chỉ xử lý kịp một phần nhỏ mỗi giây, 999.980 task còn lại sẽ nằm trong queue này — mỗi
   task giữ tham chiếu tới object công việc (Order, Payment...) trong bộ nhớ heap. Nói cách khác:
   bản fixed của Step 2 ĐÃ giải quyết xong vấn đề "số THREAD không kiểm soát", nhưng CHƯA giải
   quyết vấn đề "số TASK xếp hàng không kiểm soát" — nếu traffic tăng đủ cao và đủ lâu, RAM vẫn
   có thể tăng dần tới `OutOfMemoryError`, dù số thread thật sự chưa bao giờ vượt quá 20. Đây
   chính là chủ đề trọng tâm của **Step 9** — "executor cấu hình sai gây OOM production" — nơi
   vấn đề này được mổ xẻ kỹ và có cách khắc phục bằng `ThreadPoolExecutor` cấu hình tường minh với
   `bounded queue` + `rejection policy`.
3. **Chọn pool size bao nhiêu cũng là một đánh đổi, không có con số "đúng" tuyệt đối.** Pool quá
   nhỏ (ví dụ 5) → backlog dồn nhanh, throughput thấp, latency từng request tăng khi tải cao. Pool
   quá lớn (ví dụ 500) → quay lại gần giống vấn đề của bản buggy (nhiều OS thread, context-switch
   overhead, tốn RAM cho stack), mất đi lợi ích "giới hạn tài nguyên" ban đầu. Số 20 trong demo
   này là một con số minh họa, KHÔNG phải công thức chuẩn cho mọi hệ thống — pool size hợp lý
   trong thực tế phụ thuộc vào: task là CPU-bound hay I/O-bound (xem Step 18), số core CPU thực
   tế của máy, và mức độ chịu đựng latency của nghiệp vụ.
4. **Kết luận cốt lõi của Step 2**: "đúng" trong concurrency không phải là "thread nhiều" hay
   "thread ít" một cách tuyệt đối, mà là chọn một mức phù hợp với workload và có TRẦN rõ ràng để
   hệ thống luôn ở trạng thái có thể dự đoán được — thay vì "hên xui" tùy theo traffic thực tế.