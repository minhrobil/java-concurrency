# Context Step 8 — Task chạy async nhưng vẫn cần trả kết quả về đúng chỗ

> ⚠️ **Lưu ý về tính minh bạch của nội dung trong file này**: Step 8 hiện **CHƯA có implementation
> Java thật trong `concurrency-lab`** — thư mục này mới chỉ có `context.md`. Vì vậy, mọi nhận xét về
> "số dòng code ít hơn", "ít ceremony hơn", hay bất kỳ con số ước lượng nào trong file này chỉ là
> **minh họa dựa trên đặc tính API đã được biết rộng rãi** của `Runnable`, `Callable`, `Future`,
> KHÔNG PHẢI số liệu đo đạc riêng của lab này. Step 8 thuộc loại 🟢 ENABLER / CHẤT LƯỢNG CODE theo
> `plan.md`: giá trị chính nằm ở việc dùng đúng abstraction để diễn tả bài toán, không phải ở việc
> benchmark ms hay throughput.

## 0. Khái niệm nền tảng cần biết trước

- **Nhắc lại Step 2 để không bị "nhảy cóc"**: ở Step 2, ta đã học `ExecutorService` như một cách
  gửi task vào pool thread thay vì `new Thread()` thủ công. Nhưng ở Step 2, task gần như là kiểu
  "làm xong là được", chưa đào sâu câu hỏi: **nếu task chạy ở thread khác mà caller vẫn cần KẾT
  QUẢ cuối cùng thì sao?**
- **`Runnable` sinh ra cho loại việc nào?** `Runnable` chỉ có đúng 1 method `run()` với 2 đặc điểm
  quan trọng: (1) **không trả về giá trị**, và (2) **không được khai báo `throws` checked
  exception** trong chữ ký method. Điều này không làm `Runnable` "sai" — nó chỉ có nghĩa là
  `Runnable` phù hợp với các tác vụ fire-and-forget hơn là các tác vụ cần trả lời "kết quả cuối cùng
  là gì?".
- **`Callable<V>` khác `Runnable` ở đâu?** `Callable<V>` có method `V call() throws Exception`. Nghĩa
  là task có thể trả về 1 giá trị kiểu `V` (ví dụ `Boolean`, `PaymentResult`, `RiskScore`) và có thể
  phát sinh exception theo cách tự nhiên hơn.
- **`Future<V>` là gì?** Có thể hình dung `Future` là "phiếu hẹn" cho một kết quả sẽ có trong tương
  lai. Khi `executor.submit(callable)` được gọi, caller nhận ngay 1 `Future<V>` để theo dõi task:
  đã xong chưa (`isDone()`), bị hủy chưa (`isCancelled()`), có thể hủy không (`cancel(...)`), và
  lấy kết quả (`get()` / `get(timeout, unit)`).
- **`Future.get()` là API blocking.** Đây là chi tiết cực kỳ quan trọng phải hiểu đúng ngay từ đầu:
  gọi `future.get()` nghĩa là thread hiện tại sẽ **đứng chờ** cho tới khi task xong. Nó không phải
  callback, không phải continuation, không phải "khi xong thì tự chạy tiếp". Nếu không muốn block,
  với `Future` thuần bạn chỉ có 2 lựa chọn: (1) polling bằng `isDone()`, hoặc (2) giao việc chờ đó
  cho thread khác. Hạn chế này chính là động lực để sau này học `CompletableFuture` ở **Step 16**.
- **`submit(Runnable)` vẫn trả về `Future`, nhưng không phải để lấy business result.** Đây là chi
  tiết dễ gây nhầm: `ExecutorService.submit(Runnable)` vẫn trả về `Future<?>`, nhưng `get()` của nó
  chỉ trả về `null` nếu task chạy xong bình thường. Future kiểu này hữu ích để biết task đã hoàn
  tất hay ném exception, chứ không phải để lấy dữ liệu nghiệp vụ.
- **Exception của task async không "bay thẳng" ra caller ngay lúc `submit()`.** Nếu `Callable`
  ném exception trong thread pool, caller chỉ thấy exception đó khi gọi `future.get()`, và nó sẽ
  được bọc trong `ExecutionException`. Đây là khác biệt quan trọng so với gọi method đồng bộ thông
  thường.

## Situation (Tình huống)

Team backend của một hệ thống thương mại điện tử đang xử lý luồng đặt hàng online. Sau Step 2, team đã chuyển từ
`new Thread()` sang `ExecutorService` để không tạo thread bừa bãi nữa. Mọi thứ trông khá ổn cho tới
khi nghiệp vụ phát sinh thêm 1 yêu cầu mới:

- API đặt hàng vẫn cần gọi sang payment gateway ở thread khác để tận dụng pool có sẵn.
- Nhưng kết quả payment **không thể bỏ qua**: nếu thanh toán thành công thì confirm order; nếu thất
  bại thì phải cancel order và trả response khác.

Vấn đề nằm ở chỗ: nếu lập trình viên tiếp tục tư duy theo kiểu `Runnable`, họ sẽ rất dễ viết theo
pattern "tự chế kết quả":

```java
class PaymentHolder {
    volatile Boolean paid;
    volatile Throwable error;
}
```

Rồi thread pool ghi kết quả vào `PaymentHolder`, còn caller thì:

- hoặc polling liên tục xem `paid` đã khác `null` chưa,
- hoặc `sleep()` vài mili-giây rồi kiểm tra lại,
- hoặc phối thêm `CountDownLatch`,
- hoặc dùng shared mutable field + lock/volatile/atomic để tránh đọc trạng thái nửa chừng.

Không phải các cách đó **không thể** làm đúng. Vấn đề là chúng buộc người viết code phải tự lắp ráp
lại nhiều mảnh concurrency nhỏ lẻ cho một nhu cầu rất phổ biến: "chạy ở thread khác, xong rồi trả
kết quả cho tôi". Đây chính xác là lúc nên dùng abstraction được thiết kế sẵn.

## Task (Nhiệm vụ)

Mục tiêu của Step 8 là mô hình hóa bài toán "task async nhưng caller vẫn cần kết quả" theo cách:

1. **Rõ ý đồ nghiệp vụ**: nhìn vào chữ ký code là biết task có trả về gì.
2. **Không phải tự chế shared mutable state** chỉ để chuyền dữ liệu từ thread này sang thread khác.
3. **Có đường đi rõ ràng cho timeout và exception**, thay vì để caller chờ vô hạn hoặc bỏ sót lỗi.

Nói ngắn gọn: Step 8 không dạy "cách chạy async" nữa — Step 2 đã làm phần đó. Step 8 dạy **cách lấy
kết quả của task async mà không biến code thành một mớ coordination thủ công**.

## Action (Hành động)

### 1. Cách tiếp cận cũ: ép `Runnable` làm việc nó không được thiết kế để làm

Nếu vẫn dùng `Runnable`, lập trình viên thường phải tự thêm một nơi lưu kết quả bên ngoài:

```java
AtomicReference<Boolean> paidRef = new AtomicReference<>();
AtomicReference<Throwable> errorRef = new AtomicReference<>();

executor.submit(() -> {
    try {
        paidRef.set(chargePayment());
    } catch (Throwable ex) {
        errorRef.set(ex);
    }
});

// Caller phải tự quyết định: polling, sleep, latch, hay block bằng cách khác
```

Nhìn qua tưởng đơn giản, nhưng thực tế có hàng loạt câu hỏi phụ kéo theo:

- lúc nào caller biết task đã chạy xong thật, chứ không chỉ "chưa kịp ghi kết quả"?
- nếu task ném exception thì propagation theo đường nào?
- nếu caller không muốn chờ mãi thì timeout đặt ở đâu?
- nếu có 3 task cùng lúc thì phải giữ 3 holder, 3 cờ hoàn tất, 3 đường xử lý lỗi riêng?

### 2. Cách đúng bài toán: `Callable<V>` + `Future<V>`

`Callable` cho phép diễn tả thẳng nhu cầu nghiệp vụ:

```java
ExecutorService executor = Executors.newFixedThreadPool(5);

Callable<Boolean> paymentTask = () -> chargePayment();
Future<Boolean> paymentFuture = executor.submit(paymentTask);

Boolean paid = paymentFuture.get();

if (paid) {
    confirmOrder();
} else {
    cancelOrder();
}
```

Điểm đáng giá không nằm ở việc code "ngắn hơn cho đẹp", mà ở chỗ:

- **type system nói rõ** task này trả về `Boolean`;
- `Future` là nơi tập trung trạng thái hoàn tất/thất bại/hủy;
- caller không cần tự viết cơ chế đồng bộ hóa riêng chỉ để biết "xong chưa?".

### 3. So sánh nhiều cách cho cùng mục tiêu

| Cách tiếp cận | Có trả business result trực tiếp không? | Có chỗ tập trung trạng thái task không? | Caller phải tự viết coordination thêm không? | Hợp với bài toán của Step 8? |
| --- | --- | --- | --- | --- |
| `Runnable` + shared field | Không, phải "lách" bằng biến ngoài | Không chuẩn hóa | Có, khá nhiều | Kém phù hợp |
| `submit(Runnable)` + `Future<?>` | Không lấy được business result (`get()` trả `null`) | Có, nhưng chỉ cho completion/exception | Vẫn cần chỗ khác để giữ dữ liệu | Chỉ phù hợp fire-and-forget có theo dõi |
| `Callable<V>` + `Future<V>` | Có | Có | Ít nhất trong nhóm API cổ điển | Phù hợp nhất |

### 4. Timeout và kiểm soát chờ đợi

Nếu payment gateway là hệ thống bên ngoài, gọi `get()` vô hạn là một rủi ro thật. Vì vậy Step 8
phải đi kèm luôn với biến thể:

```java
Boolean paid = paymentFuture.get(2, TimeUnit.SECONDS);
```

Ý nghĩa của timeout ở đây:

- caller **không chờ vô hạn** nếu dependency treo;
- hệ thống buộc phải nghĩ rõ timeout của nghiệp vụ là bao lâu;
- khi timeout xảy ra, caller có thể cancel order, trả lỗi retryable, hoặc kích hoạt fallback.

### 5. Hạn chế có chủ đích của `Future`

`Future` giải quyết tốt bài toán "chạy xong rồi tôi lấy kết quả", nhưng nó vẫn là API tương đối
thấp tầng. Nó **không** cho bạn nói kiểu:

- "khi payment xong thì tự động gọi fraud-check",
- "khi 3 task cùng xong thì gộp kết quả",
- "nếu task A fail thì chuyển sang flow B".

Với `Future` thuần, muốn làm các luồng này, bạn vẫn phải:

- tự gọi `get()` rồi viết code tuần tự phía sau, hoặc
- tự polling `isDone()` ở đâu đó.

Đây chính là lý do Step 8 nên được hiểu như **bước quá độ quan trọng**: nó tốt hơn `Runnable` cho
bài toán có kết quả, nhưng vẫn chưa phải đích đến cuối cùng. Phần "callback/composition" sẽ được
giải quyết sạch hơn ở **Step 16 — `CompletableFuture`**.

## Result (Kết quả) — minh họa về cấu trúc code, chưa phải benchmark thật

Vì Step 8 chưa có code Java thật trong lab, "kết quả" ở đây nên hiểu là **chất lượng thiết kế được
cải thiện theo hướng có cấu trúc hơn**, chứ không phải "đã đo nhanh hơn bao nhiêu ms".

| Tiêu chí | Tự chế bằng `Runnable` + shared state | `Callable` + `Future` |
| --- | --- | --- |
| Nơi giữ kết quả | Biến ngoài do bạn tự tạo | `Future<V>` giữ theo API chuẩn |
| Biết task đã xong chưa | Tự polling / tự thêm cờ / thêm latch | `isDone()` / `get()` |
| Nhận exception từ task | Tự bắt rồi nhét vào holder | `get()` ném `ExecutionException` |
| Timeout | Tự lắp thêm logic | Có `get(timeout, unit)` |
| Độ rõ ý đồ | Dễ mờ: nhìn code chưa chắc biết task trả gì | Rõ: `Callable<Boolean>`, `Future<Boolean>` |

Nếu muốn hình dung mức giảm ceremony, có thể xem bảng sau như **ước lượng minh họa, chưa đo thật**:

| Công việc coordination phải tự viết | Không dùng `Future` | Dùng `Future` |
| --- | --- | --- |
| Holder cho kết quả | Có | Không cần |
| Holder cho exception | Thường có | Không cần tách riêng |
| Cờ "đã xong chưa" | Thường có | Không cần |
| Cơ chế chờ | Tự viết (`sleep`, polling, latch...) | `get()` / `get(timeout)` |

Điểm quan trọng nhất của Step 8 là: **nó giảm số chỗ người viết phải "tự nhớ" về concurrency**.
Mỗi mảnh coordination tự chế là một cơ hội mới để sai; dùng đúng abstraction làm giảm diện tích lỗi
tiềm ẩn đó.

## Trade-off (Những điều phải đánh đổi)

1. **`Future.get()` giải quyết bài toán lấy kết quả, nhưng đánh đổi bằng việc caller có thể bị
   block.** Nếu bạn gọi `get()` ngay trong Tomcat request thread, thread đó vẫn bị giữ lại cho tới
   khi payment xong. Nghĩa là Step 8 giải quyết đúng vấn đề "lấy kết quả", nhưng KHÔNG tự động biến
   flow thành non-blocking end-to-end.
2. **Timeout là bắt buộc phải nghĩ tới, không phải tùy chọn trang trí.** Không timeout, một
   dependency treo có thể làm request thread chờ vô hạn. Có timeout rồi thì lại phát sinh bài toán
   nghiệp vụ: timeout bao lâu là hợp lý, timeout thì trả mã lỗi gì, có retry không.
3. **Exception handling với `Future` rõ hơn, nhưng không "miễn phí".** Caller phải nhớ xử lý ít nhất
   `InterruptedException`, `ExecutionException`, và có thể cả `TimeoutException`. Nếu đội ngũ quên
   unwrap nguyên nhân gốc từ `ExecutionException`, log rất dễ trở nên mù mờ.
4. **`Future` không có callback/composition tiện dụng.** Đây là giới hạn lớn nhất của API này. Khi
   luồng xử lý bắt đầu có nhiều bước phụ thuộc nhau hoặc cần gom nhiều kết quả song song, `Future`
   nhanh chóng trở nên vụng về. Đó là lý do Step 16 tồn tại.
5. **`Future` không giải quyết các bài toán capacity của executor.** Dùng `Callable` không làm biến
   mất các rủi ro đã học ở Step 2 và Step 9. Nếu pool/queue cấu hình tệ, bạn vẫn có thể gặp backlog,
   timeout dây chuyền, thậm chí OOM vì queue unbounded.
6. **Cancellation chỉ là best-effort.** `future.cancel(true)` có thể gửi interrupt tới thread đang
   chạy, nhưng task chỉ dừng sạch nếu code bên trong biết tôn trọng interrupt. Nếu task gọi xuống
   thư viện/blocking I/O không phản ứng tốt với interrupt, "cancel" có thể không dừng ngay như ta
   kỳ vọng.

**Kết luận của Step 8**: sau khi đã biết gửi task vào `ExecutorService` ở Step 2, bước tiếp theo hợp
lý là học cách **nhận lại kết quả một cách có cấu trúc**. `Callable` + `Future` không phải API async
hoàn hảo nhất của Java, nhưng nó là nền tảng bắt buộc để hiểu vì sao `Runnable` không đủ cho bài
toán "cần trả kết quả", và vì sao về sau `CompletableFuture` lại ra đời để xử lý các hạn chế còn
thiếu.
