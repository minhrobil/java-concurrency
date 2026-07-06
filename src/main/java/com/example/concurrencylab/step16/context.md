# Context Step 16 — CompletableFuture: compose async flow rõ ràng hơn Future thuần

> ⚠️ **Lưu ý về tính minh bạch của file này**: Step 16 hiện **CHƯA có code Java thật trong lab**. Mọi con số về số dòng code, latency hay mức cải thiện trong file này chỉ là **minh họa** dựa trên nội dung chính thức của `plan.md` và đặc tính đã biết rộng rãi của JDK, **KHÔNG PHẢI số đo benchmark thật** từ `concurrency-lab`.

## 0. Khái niệm nền tảng cần biết trước

Trước khi học `CompletableFuture`, bắt buộc phải nhắc lại **Step 8**: `Callable` + `Future` đã giải quyết được một việc rất quan trọng là "chạy task ở thread khác nhưng VẪN có kết quả trả về sau này". Ví dụ:

```java
Future<Order> future = executor.submit(() -> getOrder(orderId));
Order order = future.get();
```

Điều đó tốt hơn `Runnable` vì có return value, nhưng `Future` thuần có 3 hạn chế lớn:

1. **`get()` là điểm block thô sơ**: cứ gọi `get()` là thread hiện tại chờ đứng lại, nên flow async rất dễ quay về tư duy tuần tự.
2. **Khó compose nhiều bước phụ thuộc nhau**: "lấy Order xong mới gọi Pricing" thường dẫn tới `future.get()` rồi submit task mới bằng tay.
3. **Khó kết hợp nhiều future độc lập**: "Order + Payment + Shipment" thường thành một mớ `get()`/biến tạm/vòng lặp polling.

`CompletableFuture` sinh ra để lấp đúng các khoảng trống đó:

| Nhu cầu | Future thuần | CompletableFuture |
| --- | --- | --- |
| Biến A thành B | `get()` rồi xử lý tiếp | `thenApply()` |
| A xong mới gọi async B | `get()` rồi `submit()` tiếp | `thenCompose()` |
| Chờ 2 việc độc lập rồi gộp | tự gọi 2 `get()` + tự nối kết quả | `thenCombine()` |
| Chờ N việc | tự theo dõi từng future | `allOf()` |
| Fallback khi lỗi | `try/catch` quanh `get()` | `exceptionally()` |

Điểm plan.md nhấn mạnh rất hay: cùng một flow "3 API song song rồi gộp", **Future thuần thường rơi vào khoảng 20-30 dòng**, còn `CompletableFuture.allOf()` + `thenApply()` có thể chỉ khoảng **10 dòng**, tức không chỉ ngắn hơn mà còn ít chỗ để viết sai hơn.

## Situation

Trang **order detail** của một hệ thống thương mại điện tử cần trả về một payload tổng hợp từ 3 nguồn độc lập:

1. `getOrder(orderId)`
2. `getPayment(orderId)`
3. `getShipment(orderId)`

Nếu gọi tuần tự, request phải chờ từng nguồn một. Team đã học từ Step 1 rằng các tác vụ độc lập có thể chạy song song để giảm latency, và từ Step 8 rằng có thể dùng `Callable`/`Future` để lấy kết quả sau. Vấn đề là khi số bước async bắt đầu có quan hệ **"độc lập chỗ này, phụ thuộc chỗ kia, lỗi ở giữa cần fallback"**, code `Future` thuần nhanh chóng trở nên khó đọc.

## Task

Mục tiêu không chỉ là "chạy nhanh hơn" mà còn là **biểu diễn được flow async đúng bản chất của nó**:

- bước nào độc lập thì chạy song song,
- bước nào phụ thuộc thì nối tiếp đúng cách,
- chỗ nào cần fallback thì thể hiện rõ,
- và người đọc code có thể lần theo từ trên xuống mà không phải nhảy qua lại giữa `submit()`, `get()`, `try/catch`.

## Action

Cách viết bằng `Future` thuần thường đi theo hướng này:

```java
Future<Order> orderFuture = executor.submit(() -> getOrder(orderId));
Future<Payment> paymentFuture = executor.submit(() -> getPayment(orderId));
Future<Shipment> shipmentFuture = executor.submit(() -> getShipment(orderId));

Order order = orderFuture.get();
Payment payment = paymentFuture.get();
Shipment shipment = shipmentFuture.get();
return new OrderDetail(order, payment, shipment);
```

Đoạn trên vẫn đúng cho case đơn giản, nhưng ngay khi phát sinh "payment lỗi thì fallback", "order xong mới gọi pricing", hoặc "2 kết quả xong mới tạo DTO", code sẽ phình ra nhanh.

`CompletableFuture` cho phép mô tả từng loại quan hệ rõ ràng hơn:

| Quan hệ giữa các bước | API nên dùng | Ví dụ tư duy |
| --- | --- | --- |
| 1 kết quả đổi thành 1 kết quả khác | `thenApply` | lấy `Order` xong thì map thành `OrderView` |
| xong A rồi mới gọi async B | `thenCompose` | lấy `Order` xong mới gọi `getPricing(order)` |
| A và B độc lập, xong cả 2 mới gộp | `thenCombine` | gộp `Order` + `Payment` |
| N task độc lập cùng chạy | `allOf` | đợi `Order`, `Payment`, `Shipment` |
| lỗi thì trả giá trị thay thế | `exceptionally` | payment lỗi thì dùng `Payment.failed()` |

Ví dụ flow đúng tinh thần Step 16:

```java
CompletableFuture<Order> orderFuture =
        CompletableFuture.supplyAsync(() -> getOrder(orderId), executor);

CompletableFuture<Payment> paymentFuture =
        CompletableFuture.supplyAsync(() -> getPayment(orderId), executor)
                .exceptionally(ex -> Payment.failed());

CompletableFuture<Shipment> shipmentFuture =
        CompletableFuture.supplyAsync(() -> getShipment(orderId), executor);

OrderDetail detail = CompletableFuture
        .allOf(orderFuture, paymentFuture, shipmentFuture)
        .thenApply(v -> new OrderDetail(
                orderFuture.join(),
                paymentFuture.join(),
                shipmentFuture.join()))
        .join();
```

Điểm quan trọng là flow này đọc **gần như đúng thứ tự tư duy nghiệp vụ**: khởi chạy 3 việc độc lập → chờ đủ → gộp → kết thúc. Không cần tự viết biến cờ, không cần vòng lặp hỏi "future nào xong chưa?" như kiểu polling thủ công.

### 1. Timeout không chỉ là "có lỗi hay không", mà là chọn CHÍNH SÁCH khi downstream chậm quá lâu

`exceptionally()` chỉ giúp khi stage đã **ném exception**. Nhưng downstream thực tế còn có một kiểu
thất bại rất khó chịu hơn: **không nổ lỗi, chỉ treo hoặc chậm mãi**. Nếu `getPayment(orderId)` đứng
im 20 giây vì gateway không phản hồi, `exceptionally()` chưa có dịp chạy, vì chưa có exception nào
được hoàn tất để mà bắt.

Đó là lý do Step 16 phải bổ sung 2 API timeout riêng:

```java
CompletableFuture<Payment> paymentFuture =
        CompletableFuture.supplyAsync(() -> getPayment(orderId), executor)
                .orTimeout(2, TimeUnit.SECONDS);

CompletableFuture<Payment> paymentWithFallback =
        CompletableFuture.supplyAsync(() -> getPayment(orderId), executor)
                .completeOnTimeout(Payment.failed(), 2, TimeUnit.SECONDS);
```

Hai dòng code nhìn rất giống nhau, nhưng ý nghĩa vận hành khác hẳn:

| Câu hỏi | `orTimeout()` | `completeOnTimeout()` |
| --- | --- | --- |
| Sau khi quá hạn, future hoàn tất kiểu gì? | Hoàn tất **thất bại** với `TimeoutException` | Hoàn tất **thành công** với giá trị fallback |
| Upstream còn thấy đây là timeout không? | Có, vì exception còn nguyên | Không tự thấy, trừ khi bạn tự log/đánh dấu |
| Hợp khi nào? | Timeout là sự cố phải lan lên caller hoặc circuit breaker | Có giá trị thay thế an toàn, ví dụ payment status "UNKNOWN" |
| Rủi ro chính | Nếu không bắt tiếp, cả chain fail | Dễ ngụy trang sự cố thành "kết quả bình thường" |

Ví dụ thực tế hơn:

```java
CompletableFuture<Payment> paymentFuture =
        CompletableFuture.supplyAsync(() -> getPayment(orderId), executor)
                .orTimeout(2, TimeUnit.SECONDS)
                .exceptionally(ex -> {
                    log.warn("Payment timeout hoặc lỗi thật sự: {}", ex.toString());
                    return Payment.failed();
                });

CompletableFuture<Payment> paymentWithFallback =
        CompletableFuture.supplyAsync(() -> getPayment(orderId), executor)
                .completeOnTimeout(Payment.failed(), 2, TimeUnit.SECONDS)
                .whenComplete((payment, ex) -> {
                    if (ex == null && payment == Payment.failed()) {
                        log.warn("Payment đang dùng fallback sau timeout, không phải kết quả thật");
                    }
                });
```

Điểm cần trung thực với bản thân: cả 2 cách trên chỉ quyết định **future tổng** kết thúc thế nào.
Nó không tự đảm bảo HTTP client/driver bên dưới dừng ngay tức khắc nếu thư viện downstream không
tôn trọng timeout/interrupt đúng cách. Đây là lý do Step 19 vẫn còn giá trị độc lập.

### 2. `exceptionally()`, `handle()`, `whenComplete()` khác nhau ở CHỖ NÀO?

Đây là nhóm method người mới học rất dễ dùng lẫn, vì cả 3 đều "đứng gần chỗ xử lý lỗi". Nhưng bản
chất của chúng khác nhau:

| Method | Chạy khi nào | Nhìn thấy kết quả thành công? | Có được đổi kết quả trả về không? | Dùng khi nào |
| --- | --- | --- | --- | --- |
| `exceptionally()` | Chỉ khi stage lỗi | Không | Có, bằng cách trả fallback | Khi chỉ cần cứu lỗi đơn giản |
| `handle()` | Cả thành công lẫn lỗi | Có | Có, vì luôn trả về giá trị mới | Khi muốn gom logic thành công/lỗi vào 1 chỗ |
| `whenComplete()` | Cả thành công lẫn lỗi | Có | Không, chỉ side-effect | Khi chỉ muốn log, metric, audit |

Ví dụ đặt cạnh nhau cho cùng một flow:

```java
CompletableFuture<Payment> paymentFuture =
        CompletableFuture.supplyAsync(() -> getPayment(orderId), executor);

CompletableFuture<Payment> fallbackOnly =
        paymentFuture.exceptionally(ex -> Payment.failed());

CompletableFuture<PaymentView> normalized =
        paymentFuture.handle((payment, ex) -> {
            if (ex != null) {
                return PaymentView.fromFallback(Payment.failed(), ex.getClass().getSimpleName());
            }
            return PaymentView.fromSuccess(payment);
        });

CompletableFuture<Payment> observedOnly =
        paymentFuture.whenComplete((payment, ex) -> {
            if (ex != null) {
                metricRegistry.counter("payment.error").increment();
            } else {
                metricRegistry.counter("payment.success").increment();
            }
        });
```

Một cách nhớ rất thực dụng:

1. **`exceptionally()`** = "chỉ cứu khi rơi xuống hố".
2. **`handle()`** = "dù thành công hay thất bại, tôi đều tạo ra 1 kết quả mới".
3. **`whenComplete()`** = "tôi chỉ nhìn qua và ghi nhận, không đổi ý nghĩa business của kết quả gốc".

Sai lầm hay gặp nhất là dùng `whenComplete()` rồi tưởng mình đã fallback xong. Không phải. Nếu stage
gốc nổ exception, `whenComplete()` chạy xong thì exception đó vẫn tiếp tục đi lên stage sau.

### 3. `thenApply()` khác `thenApplyAsync()` không chỉ ở chữ `Async`, mà ở executor thật sự bên dưới

Khi chain bắt đầu dài, câu hỏi "đoạn này chạy trên thread nào?" trở nên cực kỳ quan trọng.

```java
CompletableFuture<Order> orderFuture =
        CompletableFuture.supplyAsync(() -> getOrder(orderId), executor);

CompletableFuture<OrderView> mappedInline =
        orderFuture.thenApply(order -> enrich(order));

CompletableFuture<OrderView> mappedAsyncWrongPool =
        orderFuture.thenApplyAsync(order -> enrich(order));

CompletableFuture<OrderView> mappedAsyncSafe =
        orderFuture.thenApplyAsync(order -> enrich(order), executor);
```

Ý nghĩa của 3 biến trên:

| Biến thể | Chạy ở đâu? | Khi nào hợp | Rủi ro |
| --- | --- | --- | --- |
| `thenApply()` | Ngay trên thread vừa hoàn thành stage trước | Transform rất nhanh, thuần CPU nhẹ | Nếu nhét I/O/chạy lâu vào đây sẽ giữ luôn thread của stage trước |
| `thenApplyAsync(fn)` | Mặc định lên `ForkJoinPool.commonPool()` | Hiếm khi nên để mặc định trong backend | Âm thầm dùng chung common pool với phần khác của app |
| `thenApplyAsync(fn, executor)` | Lên executor bạn chỉ định | Cách an toàn nhất cho công việc tốn thời gian | Phải chủ động quản lý pool |

Liên hệ ngược lại Step 18 rất quan trọng: `ForkJoinPool.commonPool()` được thiết kế tốt cho nhiều
workload CPU-bound nhỏ, không phải nơi lý tưởng để vô tình nhét thêm các bước block I/O của backend.
Nguy hiểm ở chỗ lỗi này **không có cảnh báo biên dịch, không có exception runtime**. Code vẫn chạy,
chỉ là đang chạy trên **pool sai**, khiến việc nghẽn tài nguyên về sau khó truy ra nguyên nhân.

Nguyên tắc thực chiến có thể ghi nhớ ngắn gọn:

- `thenApply()` cho việc biến đổi cực nhanh như map DTO, format field, tính toán nhỏ.
- `thenApplyAsync(..., executor)` cho việc nặng hơn hoặc có khả năng block.
- Tránh dùng mọi biến thể `...Async()` mà không truyền executor trong code backend production, trừ khi
  bạn CỐ Ý muốn dùng `ForkJoinPool.commonPool()` và hiểu rất rõ hậu quả chia sẻ đó.

## Result

Vì lab chưa có code Step 16 thật, "kết quả" ở đây là **minh họa định tính** dựa trên `plan.md`:

| Khía cạnh | Future thuần | CompletableFuture |
| --- | --- | --- |
| Chạy 3 API độc lập song song | Làm được | Làm được |
| Biểu diễn quan hệ phụ thuộc | Thường phải `get()` rồi `submit()` tiếp | Có `thenCompose()` rõ nghĩa |
| Chờ nhiều task rồi gộp | Tự quản lý nhiều `get()` | `allOf()` + `thenApply()` |
| Fallback khi lỗi | `try/catch` thủ công | `exceptionally()` |
| Độ dài code minh họa | khoảng **20-30 dòng** theo plan.md | khoảng **10 dòng** theo plan.md |

Nếu sau này lab bổ sung code benchmark, điều nên đo không chỉ là latency mà còn là:

1. số dòng code cho cùng một flow,
2. số nhánh xử lý lỗi phải viết tay,
3. số điểm block rõ ràng (`get()`/`join()`),
4. khả năng đọc và sửa khi thêm một bước async mới.

## Trade-off

1. **`CompletableFuture` không làm logic "tự đúng" nếu chain được thiết kế sai.** Ví dụ dùng `thenApply()` thay cho `thenCompose()` sẽ tạo ra nested future kiểu `CompletableFuture<CompletableFuture<T>>`, code vẫn compile nhưng ý nghĩa async bị méo. Nó ít lỗi hơn `Future` thuần, nhưng không miễn nhiễm lỗi tư duy.
2. **`join()` vẫn là block ở ranh giới cuối.** Nhiều người mới học thấy chữ "async" rồi nghĩ toàn bộ flow là non-blocking hoàn toàn. Thực ra ở điểm controller cần kết quả cuối cùng để trả response, bạn vẫn phải có một ranh giới chờ. Khác biệt là bạn trì hoãn điểm chờ đó tới CUỐI flow thay vì `get()` giữa chừng nhiều lần.
3. **Debug stack trace có thể khó hơn code tuần tự.** Khi chain dài 5-7 stage, việc xác định lỗi nổ ở stage nào đòi hỏi log/đặt tên stage rõ ràng; nếu không, callback chain vẫn có thể gây khó đọc dù ngắn dòng hơn.
4. **Exception propagation tinh vi hơn `try/catch` đồng bộ.** `CompletableFuture` bọc lỗi trong `CompletionException`, và các method như `handle`, `whenComplete`, `exceptionally` có semantics khác nhau. Nếu dùng lẫn lộn mà không hiểu, rất dễ "nuốt" lỗi hoặc fallback nhầm chỗ.
5. **Step 16 không thay thế Step 8, mà xây trên Step 8.** Nếu chưa hiểu `Callable`, `Future`, `ExecutorService` từ Step 8, `CompletableFuture` sẽ chỉ giống "phép thần chú API". Hiểu hạn chế của `Future` trước thì mới thấy vì sao `thenApply/thenCompose/thenCombine/allOf` thực sự có giá trị.
6. **`completeOnTimeout()` rất tiện, nhưng cũng là con dao hai lưỡi về mặt vận hành.** Nó biến 1 sự cố timeout thành 1 kết quả nhìn bề ngoài hoàn toàn "thành công". Nếu không log rõ, gắn cờ rõ, hoặc đưa metric riêng cho fallback, team rất dễ có ảo giác rằng hệ thống đang ổn định trong khi thực tế downstream đang chậm hoặc đang chết lâm sàng.
7. **`handle()` mạnh hơn `exceptionally()`, nhưng càng mạnh càng dễ bị lạm dụng.** Vì `handle()` luôn trả ra 1 giá trị mới, nó có thể vô tình biến cả lỗi hệ thống nghiêm trọng thành object business "trông có vẻ hợp lệ". Khi đó caller phía trên mất luôn tín hiệu để fail fast, circuit breaker khó kích hoạt, và bug chuyển từ "nổ to" thành "sai âm thầm".
8. **Quên truyền executor cho các method `*Async` là 1 trong những lỗi ẩn phổ biến nhất khi mới dùng `CompletableFuture`.** Code vẫn compile, test đơn giản vẫn pass, thậm chí staging nhỏ tải cũng chưa chắc lộ vấn đề. Chỉ tới lúc `ForkJoinPool.commonPool()` bị tranh chấp với workload khác, bạn mới thấy latency tăng bất thường mà rất khó liên hệ ngược về dòng `thenApplyAsync(...)` tưởng như vô hại.

**Kết luận của Step 16**: `CompletableFuture` không chỉ là cách "viết async ngắn hơn". Giá trị thật của
nó nằm ở chỗ buộc bạn nói rõ **quan hệ** giữa các bước (biến đổi, nối tiếp, gộp, fallback, timeout)
và **nơi thực thi** của từng bước. Viết đúng chain nghĩa là không chỉ có kết quả đúng, mà còn có hành
vi timeout, propagation lỗi và sử dụng thread pool đúng như bạn thật sự mong muốn.
