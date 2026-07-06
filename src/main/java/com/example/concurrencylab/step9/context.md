# Context Step 9 — Giới hạn số thread thôi chưa đủ: queue task unbounded vẫn có thể giết production

> ⚠️ **Lưu ý về tính minh bạch của số liệu trong file này**: Step 9 hiện **CHƯA có implementation
> Java thật trong `concurrency-lab`** — thư mục này mới chỉ có `context.md`. Vì vậy, mọi con số về
> dung lượng memory giữ bởi backlog, số task chờ, hay mức độ phình queue trong file này chỉ là
> **minh họa dựa trên đặc tính đã được biết rộng rãi** của `Executors.newFixedThreadPool(...)` dùng
> `LinkedBlockingQueue` unbounded ở phía sau, KHÔNG PHẢI kết quả đo thật từ lab này. Khi Step 9 có
> code stress test riêng, phần Result cần được thay bằng số liệu verify thật giống Step 1-4.

## 0. Khái niệm nền tảng cần biết trước

- **Nhắc lại Step 2: giới hạn số THREAD khác hoàn toàn với giới hạn số TASK.** Đây là điểm plan.md
  nhấn rất mạnh và cũng là chỗ nhiều người mới học dễ bị lừa nhất. `Executors.newFixedThreadPool(10)`
  đúng là đặt trần số **thread chạy song song** là 10, nhưng **không mặc định đặt trần số task chờ
  trong queue**. Nghĩa là Step 2 đã chữa xong bệnh "tạo quá nhiều thread", nhưng CHƯA chữa xong bệnh
  "nhận quá nhiều công việc rồi giữ hết chúng trong RAM".
- **`ThreadPoolExecutor` thực chất có 5 tham số lõi cần hiểu.**
  - `corePoolSize`: số thread lõi được giữ thường trực.
  - `maximumPoolSize`: số thread tối đa executor được phép tăng tới khi queue đã đầy.
  - `keepAliveTime`: thread vượt quá `corePoolSize` được giữ thêm bao lâu trước khi giải phóng.
  - `workQueue`: hàng đợi chứa task chưa chạy.
  - `RejectedExecutionHandler`: làm gì khi **không còn chỗ nào nữa** (pool đã đạt max và queue đã đầy).
- **Cơ chế nhận task của `ThreadPoolExecutor` không phải "cứ tăng thread trước".** Trình tự chuẩn là:
  1. nếu số thread hiện tại < `corePoolSize` → tạo thread mới;
  2. nếu đã đủ core → cố đưa task vào `workQueue`;
  3. nếu queue đầy và số thread < `maximumPoolSize` → tạo thêm thread;
  4. nếu queue cũng đầy và đã đạt max thread → reject theo policy.
  Hiểu đúng thứ tự này rất quan trọng, vì nhiều người nghĩ tăng `maximumPoolSize` là đủ, trong khi
  thực tế nếu queue quá lớn hoặc unbounded thì executor có thể **chưa bao giờ cần tăng vượt core**.
- **Unbounded queue nguy hiểm ở đâu?** Mỗi task chờ thường giữ tham chiếu tới request body,
  `Order`, `PaymentContext`, retry metadata, logger context... Nghĩa là "queue dài ra" chính là
  "heap giữ ngày càng nhiều object chưa được GC".
- **Rejection không phải lúc nào cũng là điều xấu.** Trong overload control, bị từ chối có kiểm soát
  thường tốt hơn rất nhiều so với giả vờ nhận thêm việc rồi chết OOM 5 phút sau. "Từ chối sớm,
  minh bạch" thường an toàn hơn "nhận hết, chết muộn".

## Situation (Tình huống)

Sau Step 2, team backend khá tự tin vì service đặt hàng đã không còn `new Thread()` vô tội vạ nữa.
Code production dùng:

```java
ExecutorService paymentExecutor = Executors.newFixedThreadPool(10);
```

Lý luận ban đầu nghe rất thuyết phục:

- "Pool chỉ có 10 thread thôi, chắc chắn không thể nổ tài nguyên như trước."
- "Task dư ra thì cứ để queue chờ, có gì đâu."

Rồi một ngày, payment gateway bên ngoài bắt đầu chậm bất thường: mỗi giao dịch không còn mất vài
trăm mili-giây mà kéo dài vài giây. Đúng lúc đó lại có một đợt marketing đẩy traffic tăng đột
biến, cộng thêm retry từ upstream vì response chậm. Các dấu hiệu quan sát được trong production rất
"khó chịu" theo đúng nghĩa khó chẩn đoán:

- số thread không tăng nhiều, nên dashboard thread nhìn qua tưởng vẫn "ổn";
- nhưng heap memory tăng dần từng phút;
- GC ngày càng bận;
- latency request kéo dài vì task mới cứ xếp hàng;
- cuối cùng service có thể chết bằng `OutOfMemoryError`.

Đây là loại bug âm thầm hơn Step 2 rất nhiều. Step 2 thường lộ mặt nhanh: thread tăng vọt, container
đụng giới hạn PID, crash khá "ồn ào". Step 9 thì ngược lại: bề ngoài pool có vẻ còn rất kỷ luật,
nhưng queue phía sau lại trở thành một kho chứa backlog khổng lồ không giới hạn.

## Task (Nhiệm vụ)

Mục tiêu của Step 9 là làm cho hệ thống **trả lời được một cách tường minh** ba câu hỏi mà
`newFixedThreadPool(...)` che giấu quá nhiều:

1. Tối đa có bao nhiêu thread chạy song song?
2. Tối đa có bao nhiêu task được phép chờ trong RAM?
3. Khi cả thread lẫn queue đều đã hết chỗ, hệ thống sẽ làm gì?

Nếu không trả lời được cả 3 câu hỏi này, ta chưa thực sự kiểm soát tài nguyên của executor.

## Action (Hành động)

### 1. Cấu hình "nghe an toàn" nhưng ẩn bẫy: `Executors.newFixedThreadPool(...)`

`newFixedThreadPool(10)` về bản chất tương đương một `ThreadPoolExecutor` mà:

| Thành phần | Giá trị ngầm bên trong |
| --- | --- |
| `corePoolSize` | 10 |
| `maximumPoolSize` | 10 |
| `workQueue` | `LinkedBlockingQueue` gần như unbounded |
| `RejectedExecutionHandler` | Gần như không có cơ hội chạy, vì queue hầu như không đầy |

Hệ quả thực tế:

- thread bị giới hạn đúng ở 10;
- nhưng task mới hầu như luôn được queue nhận vào;
- executor **không có áp lực phải từ chối sớm**;
- backlog cứ âm thầm tích tụ trong heap.

### 2. Cấu hình tường minh để biến overload thành hành vi có chủ đích

Theo đúng plan.md, cách production nên làm là tự tạo `ThreadPoolExecutor`:

```java
ThreadPoolExecutor executor = new ThreadPoolExecutor(
        10,
        20,
        60L, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(200),
        new ThreadPoolExecutor.CallerRunsPolicy()
);
```

Cấu hình này trả lời được rõ ràng:

- có ít nhất 10 worker lõi luôn sẵn sàng;
- khi tải tăng, có thể tăng tạm tới 20 thread;
- chỉ cho phép tối đa 200 task chờ trong queue;
- nếu cả queue lẫn pool đều đầy, không giả vờ nhận thêm việc nữa — sẽ chạy theo rejection policy.

### 3. So sánh nhiều cấu hình cho cùng mục tiêu "xử lý task async"

| Cấu hình | Trần số thread | Trần số task chờ | Hành vi khi quá tải | Rủi ro chính |
| --- | --- | --- | --- | --- |
| `newFixedThreadPool(10)` | Có | Không rõ ràng / gần như không giới hạn | Tiếp tục queue | OOM âm thầm, latency phình to |
| `ThreadPoolExecutor` + bounded queue | Có | Có | Reject hoặc backpressure theo policy | Phải tự chọn ngưỡng phù hợp |
| Tăng `maximumPoolSize` thật lớn để "né reject" | Yếu / gần giống bỏ trần | Có thể có hoặc không | Trì hoãn overload | Quay lại bài toán quá nhiều thread của Step 2 |

### 4. 4 rejection policy không chỉ là tên — mỗi cái là một quyết định nghiệp vụ

| Policy | Hành vi khi pool + queue đều đầy | Khi nào hợp lý | Cái giá phải trả |
| --- | --- | --- | --- |
| `AbortPolicy` | Ném `RejectedExecutionException` ngay | Khi cần biết chắc request đã bị từ chối và muốn log/metrics/catch rõ ràng | Nếu không catch ở tầng trên, request có thể thành 500; caller phải biết xử lý |
| `CallerRunsPolicy` | Thread gọi `submit()` tự chạy task đó | Khi muốn tạo backpressure tự nhiên lên producer | Nếu `submit()` diễn ra trên Tomcat request thread, chính request thread đó sẽ bị bận làm việc nặng → có thể làm chậm cả tầng HTTP |
| `DiscardPolicy` | Im lặng bỏ task | Chỉ phù hợp với tác vụ thực sự expendable như một số telemetry không quan trọng | Cực kỳ nguy hiểm cho nghiệp vụ vì mất dữ liệu mà không ai biết nếu không log riêng |
| `DiscardOldestPolicy` | Bỏ task cũ nhất trong queue để nhường chỗ task mới | Có thể cân nhắc khi "task mới nhất mới đáng giá", ví dụ refresh cache định kỳ | Task nào bị bỏ có thể chính là task quan trọng nhất nếu queue đang chứa lệnh nghiệp vụ thật |

### 5. Vì sao `CallerRunsPolicy` vừa hấp dẫn vừa nguy hiểm?

Nhiều tài liệu thích `CallerRunsPolicy` vì nó tạo backpressure rất "tự nhiên": khi hệ thống quá tải,
producer submit nhanh bao nhiêu thì chính nó phải chậm lại bấy nhiêu vì phải tự làm việc.

Điều đó đúng — **nhưng phải hỏi producer là ai**.

- Nếu producer là một background scheduler riêng, `CallerRunsPolicy` có thể rất đẹp: scheduler tự
  chậm lại, hệ thống ổn định hơn.
- Nếu producer là **Tomcat worker thread đang xử lý HTTP request**, cái giá là request thread bỗng
  biến thành worker của payment task. Khi đó latency của request tăng vọt, có thể kéo theo timeout ở
  gateway/load balancer, rồi upstream retry thêm, tạo vòng lặp xấu hơn.

Nói cách khác: `CallerRunsPolicy` không phải "policy hay nhất", mà là policy có lợi khi đúng chỗ và
gây hại khi đặt sai chỗ.

### 6. Quan sát executor tại runtime — biết trước khi bị reject

Nếu chỉ dừng ở việc cấu hình `core/max/queue/rejection policy`, ta mới giải quyết được nửa bài toán.
Nửa còn lại là: **làm sao biết executor đang tiến gần giới hạn ở runtime để phản ứng SỚM**, thay vì
đợi tới lúc request đã bị reject hoặc heap đã phình to rõ rệt mới phát hiện?

#### 6.1. Đặt tên thread có ý nghĩa ngay từ đầu bằng `ThreadFactory`

Tên mặc định kiểu `pool-1-thread-3` gần như vô ích khi điều tra production. Trong thread dump, log,
hoặc metric tag, cái tên đó không cho ta biết thread đang phục vụ payment, notification hay cache
refresh. Vì vậy, nếu Step 9 sau này có Java implementation thật, executor nên được tạo với
`ThreadFactory` tự đặt tên rõ nghiệp vụ:

```java
AtomicLong sequence = new AtomicLong();

ThreadFactory paymentThreadFactory = task -> {
    Thread thread = new Thread(task);
    thread.setName("payment-worker-" + sequence.incrementAndGet());
    return thread;
};

ThreadPoolExecutor executor = new ThreadPoolExecutor(
        10,
        20,
        60L, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(200),
        paymentThreadFactory,
        new ThreadPoolExecutor.CallerRunsPolicy()
);
```

Lợi ích của việc này rất thực dụng:

- nhìn thread dump là biết pool nào đang bận;
- log chậm có thể gắn ngay với đúng nhóm worker;
- khi một pool bị block hoặc backlog tăng, điều tra production nhanh hơn rất nhiều so với tên mặc định.

#### 6.2. Các method introspection của `ThreadPoolExecutor` — đo trực tiếp tình trạng pool

`ThreadPoolExecutor` không chỉ là nơi nhận task; nó còn tự cung cấp sẵn các chỉ số runtime cực hữu
ích. Đây là các method nên nhớ:

| Method | Cho biết điều gì |
| --- | --- |
| `getActiveCount()` | Có bao nhiêu thread đang THỰC SỰ chạy task ngay lúc này |
| `getPoolSize()` | Hiện tại pool đang có bao nhiêu thread, kể cả thread đang rảnh |
| `getQueue().size()` | Có bao nhiêu task đang phải XẾP HÀNG chờ; đây thường là tín hiệu sớm quan trọng nhất của backlog |
| `getCompletedTaskCount()` | Từ lúc pool khởi tạo tới giờ đã hoàn thành bao nhiêu task |
| `getTaskCount()` | Tổng số task đã từng được submit vào pool |
| `getLargestPoolSize()` | Đỉnh lịch sử: pool từng phình tối đa tới bao nhiêu thread |

Nếu phải chọn 1 chỉ số để nhìn đầu tiên trong bài toán Step 9, thường nên nhìn `getQueue().size()`
trước. Lý do: Step 9 là bug backlog phình trong queue. Thread count đứng yên chưa chắc là tốt; nó có
thể chỉ là dấu hiệu pool đã chạm `corePoolSize` và đang nhét toàn bộ tải dư vào queue.

#### 6.3. Gắn Micrometer để biến observability thành dữ liệu thật, không phải log cảm tính

Step 22 của lab này đã có Prometheus/Grafana trong lộ trình tổng thể, nên Step 9 là nơi rất tự nhiên
để nghĩ trước về việc wire metric cho executor một cách bài bản. Khi Step 9 có code thật, nên expose
các số liệu chính qua Micrometer:

```java
@Bean
MeterBinder paymentExecutorMetrics(ThreadPoolExecutor executor) {
    return registry -> {
        Gauge.builder("payment.executor.active.count", executor, ThreadPoolExecutor::getActiveCount)
                .register(registry);
        Gauge.builder("payment.executor.queue.size", executor, e -> e.getQueue().size())
                .register(registry);
        Gauge.builder("payment.executor.completed.task.count", executor, ThreadPoolExecutor::getCompletedTaskCount)
                .register(registry);
    };
}
```

Điểm đáng chú ý là: Step 9 hiện mới có `context.md`, chưa có Java implementation hay dashboard thật,
nên đoạn trên tiếp tục chỉ là **mẫu tích hợp minh họa**. Nhưng nó cho thấy rất rõ hướng production:

- Prometheus scrape số liệu pool theo thời gian;
- Grafana vẽ được backlog tăng dần trước khi reject;
- team có thể đặt alert thay vì chờ người dùng báo "hệ thống chậm".

#### 6.4. Rejection cũng phải được đếm — rejection handler mặc định không tự báo cáo hộ bạn

Một sai lầm khá phổ biến là nghĩ rằng "đã dùng `CallerRunsPolicy` thì khi quá tải kiểu gì mình cũng
nhìn thấy". Không hẳn. `CallerRunsPolicy`, `DiscardPolicy`, thậm chí `DiscardOldestPolicy` không tự
phát metric hay log cảnh báo theo cách bạn muốn. Nếu không bọc thêm thống kê, overload có thể đã xảy
ra nhiều lần nhưng chỉ hiện ra gián tiếp qua latency tăng.

Ví dụ minh họa:

```java
RejectedExecutionHandler countingCallerRuns = (task, exec) -> {
    rejectionCounter.increment();
    new ThreadPoolExecutor.CallerRunsPolicy().rejectedExecution(task, exec);
};
```

Khi đã có counter này, team có thể định nghĩa rule vận hành rõ ràng hơn:

- `rejectionCounter > 0` trong 5 phút gần nhất → hệ thống đã bắt đầu chạm trần;
- `queue.size() > 80% capacity` kéo dài 1-2 phút → cần cảnh báo SỚM trước khi reject thật;
- `largestPoolSize == maximumPoolSize` lặp lại thường xuyên → pool thường xuyên đụng trần, cần xem lại capacity hoặc downstream.

Thông điệp chính của phần observability là: **đừng chỉ biết hệ thống đã quá tải sau khi thiệt hại đã
xảy ra**. Executor tốt không chỉ là executor có cấu hình đúng, mà còn là executor có tín hiệu đo đạc
đủ sớm để đội vận hành kịp phản ứng.

## Result (Kết quả) — minh họa cấu trúc rủi ro, chưa phải số đo thật

Vì Step 9 chưa có stress test thật trong lab, Result của file này phải được đọc như một mô hình hóa
rủi ro:

| Câu hỏi vận hành | `newFixedThreadPool(10)` | `ThreadPoolExecutor(10, 20, queue=200, ...)` |
| --- | --- | --- |
| Biết tối đa bao nhiêu thread? | Có, 10 | Có, 20 |
| Biết tối đa bao nhiêu task chờ? | Không rõ ràng với người đọc code, thực chất gần như unbounded | Có, 200 |
| Khi quá tải thì điều gì xảy ra? | Queue dài thêm | Theo policy đã chọn |
| Dễ alert/observe không? | Khó hơn, vì lỗi đến muộn | Dễ hơn, vì có signal reject hoặc backpressure |
| Biết backlog đang TIẾN GẦN ngưỡng nguy hiểm trước khi nổ ra sự cố không? | Rất khó nếu chỉ nhìn thread count; thường chỉ phát hiện muộn khi heap tăng hoặc latency đã phình | Dễ hơn nhiều nếu đo `getQueue().size()`, `getActiveCount()` và rejection counter rồi gắn alert rõ ràng |

Nếu cần hình dung quy mô memory, có thể dùng bảng **minh họa, chưa đo thật** sau:

| Số task đang chờ | Nếu mỗi task giữ ~50KB object graph *(minh họa, chưa đo thật)* | Nếu mỗi task giữ ~200KB object graph *(minh họa, chưa đo thật)* |
| --- | --- | --- |
| 10.000 task | ~500MB | ~2GB |
| 50.000 task | ~2,5GB | ~10GB |
| 100.000 task | ~5GB | ~20GB |

Bảng trên không phải "kết quả benchmark của lab", nhưng nó minh họa rõ bản chất nguy hiểm: **OOM
không đến từ số thread nữa, mà đến từ số object backlog bị giữ lại trong queue**.

## Trade-off (Những điều phải đánh đổi)

1. **Queue bounded bảo vệ memory, nhưng đổi lại phải chấp nhận reject hoặc block sớm hơn.** Đây là
   đánh đổi cốt lõi: bạn không thể vừa giữ mọi request mãi mãi trong RAM, vừa đòi không bao giờ bị
   từ chối khi tải vượt khả năng xử lý thật sự.
2. **Queue quá nhỏ có thể làm hệ thống "gắt" quá mức.** Nếu queue chỉ 10 nhưng downstream đôi khi
   chậm đột xuất trong 1-2 giây, hệ thống có thể reject quá sớm dù về tổng thể vẫn chịu được nếu có
   chút buffer. Nói cách khác, bounded queue không có nghĩa là "càng nhỏ càng tốt".
3. **Queue quá lớn có thể biến overload thành "chết chậm".** Queue 10.000 trông có vẻ an toàn hơn
   queue 200 vì ít reject hơn, nhưng thực chất lại có thể làm latency đội lên hàng chục giây và giữ
   quá nhiều object trong heap. Người dùng không thấy lỗi ngay, nhưng cả hệ thống xuống cấp dần.
4. **`AbortPolicy` minh bạch nhất về mặt quan sát, nhưng đòi hỏi code phía trên trưởng thành hơn.**
   Bạn phải catch `RejectedExecutionException`, log đúng, trả response phù hợp, và có thể đếm metrics.
   Nếu không làm phần này, reject sớm chỉ biến thành lỗi 500 khó hiểu.
5. **`CallerRunsPolicy` tạo backpressure tốt, nhưng có thể kéo producer xuống bùn cùng consumer.**
   Đặc biệt nguy hiểm khi producer là request thread, Kafka listener thread, hoặc bất kỳ thread nào
   còn phải giữ trách nhiệm khác ngoài chuyện "tự chạy task".
6. **`DiscardPolicy` và `DiscardOldestPolicy` chỉ phù hợp với workload mất mát chấp nhận được.** Với
   order, payment, notification bắt buộc, hai policy này rất dễ tạo bug nghiệp vụ âm thầm. Chúng chỉ
   nên được cân nhắc cho các tác vụ kiểu refresh, sampling, telemetry không critical.
7. **Tăng `maximumPoolSize` không phải thuốc tiên.** Nếu tăng max thread quá cao để "đỡ reject", bạn
   đang từ từ quay lại vấn đề của Step 2: nhiều OS thread, context-switch tăng, memory stack tăng.
   Step 9 không thay thế Step 2; nó bổ sung Step 2 bằng lớp kiểm soát backlog.
8. **Thêm observability nghĩa là thêm code, thêm dependency, và một chút overhead đo đạc.** Micrometer,
   gauge, counter, naming convention cho metric... đều là chi phí thật. Nhưng trong đa số hệ thống
   production, cái giá đó nhỏ hơn rất nhiều so với chi phí điều tra một sự cố OOM hoặc latency tăng
   kéo dài mà không có dữ liệu runtime để bám vào.
9. **Có metric thôi vẫn chưa đủ — phải có alert vận hành thực sự trên đúng ngưỡng.** Một dashboard
   đẹp nhưng không ai nhìn thường không cứu được production. Nếu không chốt rõ rule kiểu "queue size
   > 80% capacity trong 2 phút thì cảnh báo" hoặc "rejection counter > 0 thì paging", observability
   rất dễ dừng lại ở mức trang trí hơn là công cụ phản ứng sớm.

**Kết luận của Step 9**: bài học thật sự không phải là "đừng dùng `newFixedThreadPool`" một cách máy
móc, mà là **đừng để factory method che mất các quyết định capacity quan trọng**. Một executor chỉ
thực sự "được kiểm soát" khi bạn biết rõ cả trần thread, trần queue, và hành vi overload.
