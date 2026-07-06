# Context Step 21 — Structured Concurrency: cha-con cùng sống cùng chết, tránh task mồ côi

> ⚠️ **Lưu ý về tính minh bạch của file này**: Step 21 hiện **CHƯA có code Java thật trong lab**. Mọi ví dụ về số task bị hủy, thời gian tiết kiệm hay hành vi cleanup trong file này chỉ là **minh họa** dựa trên đặc tính đã biết rộng rãi của `StructuredTaskScope` trong Java 21 preview và so sánh với `CompletableFuture`, **KHÔNG PHẢI số đo benchmark thật** trong `concurrency-lab`.

## 0. Khái niệm nền tảng cần biết trước

Step 21 bắt buộc phải nhìn lại **Step 16**.

Ở Step 16, `CompletableFuture.allOf()` giúp gọi nhiều API song song rất gọn. Nhưng nó có một điểm thiếu mà plan.md nhấn mạnh rất đúng:

- nếu 1 future lỗi,
- hoặc thread cha không còn cần kết quả nữa,
- các future còn lại **không tự động bị hủy một cách có cấu trúc**.

Muốn hành vi "1 cái lỗi thì dừng cả nhóm", bạn thường phải tự viết:

- `List<Future>` để track,
- `whenComplete`/`exceptionally`,
- vòng lặp `cancel(true)` cho từng task còn lại.

Đó không hẳn là bug của `CompletableFuture`; nó là dấu hiệu cho thấy ta đang thiếu một mô hình **cha-con** rõ ràng.

Structured Concurrency đưa ra đúng mô hình đó:

| Tư duy cũ | Tư duy mới |
| --- | --- |
| nhiều future rời rạc | một scope chứa các subtask con |
| cha có thể quên con vẫn chạy | cha chỉ kết thúc khi các con đã kết thúc hoặc bị hủy |
| logic cancel viết tay | policy cancel là một phần của scope |

API tiêu biểu là `StructuredTaskScope`, đặc biệt `ShutdownOnFailure`.

## Situation

Trang order detail vẫn là ví dụ rất thực tế:

1. lấy `Order`
2. lấy `Payment`
3. lấy `Shipment`

Ở Step 16, `CompletableFuture` đã làm flow này ngắn hơn nhiều. Nhưng giả sử `Payment` nổ exception rất sớm, trong khi `Shipment` vẫn đang gọi một API chậm 5 giây. Kết quả cuối cùng đã chắc chắn thất bại, nhưng `Shipment` vẫn tiếp tục chạy nếu ta không chủ động hủy nó. Nếu code kiểu này lặp lại ở nhiều nơi, hệ thống tích lũy những **task mồ côi**: không ai còn cần kết quả, nhưng chúng vẫn chạy ngầm và giữ tài nguyên.

## Task

Mục tiêu của Step 21 là quản lý **vòng đời** của một nhóm async task như một đơn vị thống nhất:

- cha fork ra con,
- con thành công hoặc thất bại trong cùng scope,
- và khi scope kết thúc thì không còn task "lang thang" ở ngoài.

## Action

### 1. CompletableFuture giải quyết được gì, còn thiếu gì?

| Tiêu chí | `CompletableFuture.allOf()` |
| --- | --- |
| Gọi nhiều task song song | tốt |
| Compose pipeline | tốt |
| Tự hủy các future còn lại khi 1 cái lỗi | **không mặc định** |
| Ràng buộc lifecycle cha-con | yếu hơn |

### 2. StructuredTaskScope

Ví dụ dưới đây dùng syntax Java 21-24 preview. Các bản JDK mới hơn đang đổi API theo hướng
`StructuredTaskScope.open(...)` và Joiner, nên khi dùng thật phải kiểm tra đúng version JDK.

```java
try (var scope = new StructuredTaskScope.ShutdownOnFailure()) {
    Supplier<Order> orderTask = scope.fork(() -> getOrder(orderId));
    Supplier<Payment> paymentTask = scope.fork(() -> getPayment(orderId));
    Supplier<Shipment> shipmentTask = scope.fork(() -> getShipment(orderId));

    scope.join();
    scope.throwIfFailed();

    return new OrderDetail(
            orderTask.get(),
            paymentTask.get(),
            shipmentTask.get());
}
```

Ý nghĩa của `ShutdownOnFailure`:

- nếu một subtask lỗi,
- scope chuyển sang shutdown,
- các subtask còn lại bị yêu cầu hủy,
- và owner thread chỉ rời scope sau khi lifecycle của nhóm con đã được xử lý tới nơi tới chốn.

### 3. Bảng so sánh bắt buộc: CompletableFuture vs Structured Concurrency

| Tiêu chí | CompletableFuture | StructuredTaskScope |
| --- | --- | --- |
| Mô hình | future rời rạc/chained | scope cha-con rõ ràng |
| Hủy phần còn lại khi 1 task lỗi | viết tay | có policy sẵn (`ShutdownOnFailure`) |
| Đọc code từ trên xuống | ổn với flow vừa phải | rất tự nhiên, gần kiểu đồng bộ |
| Rủi ro task mồ côi | cao hơn nếu quên cancel | thấp hơn vì scope quản lý lifecycle |
| Mức ổn định API | ổn định lâu năm | preview/đang hoàn thiện theo JDK |

## Result

Vì lab chưa có code Step 21 thật, kết quả ở đây là **lợi ích kiến trúc mong đợi**:

1. ít phải tự viết logic cancel dây chuyền,
2. ít khả năng để subtask tiếp tục chạy sau khi kết quả tổng đã thất bại,
3. code mang tính "nhiệm vụ cha quản lý đám con" rõ ràng hơn hẳn.

Một bảng minh họa hành vi:

| Sự kiện | CompletableFuture nếu không viết thêm | StructuredTaskScope.ShutdownOnFailure |
| --- | --- | --- |
| 1 task lỗi sớm | các task khác có thể vẫn chạy | scope yêu cầu dừng phần còn lại |
| cha bị rời scope/abort | dễ để lại việc cleanup rải rác | scope là nơi cleanup tập trung |
| thêm task thứ 4, thứ 5 | tăng số chỗ phải nhớ cancel | policy cũ vẫn áp dụng cho cả nhóm |

Lưu ý trung thực: đây là **kỳ vọng từ semantic của API**, chưa phải chứng minh runtime của lab hiện tại.

## ScopedValue — người bạn đồng hành của Structured Concurrency

Structured Concurrency giải quyết rất tốt bài toán **vòng đời cha-con**:

- cha fork ra nhiều subtask,
- chờ cả nhóm trong cùng 1 scope,
- và nếu 1 task lỗi thì policy như `ShutdownOnFailure` có thể dừng phần còn lại.

Nhưng production không chỉ có lifecycle. Gần như mọi request thật còn mang theo **context kỹ thuật**
đi cùng:

- `traceId` để log,
- `userId` hoặc tenant hiện tại,
- correlation id khi gọi service khác,
- đôi khi là security context hoặc metadata chẩn đoán.

Đây chính là điểm nối trực tiếp với Step 14. `ThreadLocal` từng giúp giữ các context này gọn hơn so
với việc truyền tham số qua mọi method, nhưng khi bước sang structured concurrency, 2 điểm yếu cũ của
`ThreadLocal` lộ ra rõ hơn:

1. nó **mutable** — bất kỳ đoạn code nào cũng có thể gọi `set()` đổi giá trị giữa chừng;
2. nó **không tự propagate** an toàn sang các subtask con theo mô hình mới.

### 1. Bài toán thật: lifecycle đã có scope, context cũng nên có scope

Một cách nói ngắn gọn là:

- `StructuredTaskScope` trả lời câu hỏi: "nhóm subtask này sống và chết cùng nhau thế nào?"
- `ScopedValue` trả lời câu hỏi: "context nào có hiệu lực trong đúng phạm vi công việc cha-con này?"

Tư duy này rất khác với `ThreadLocal`. `ThreadLocal` gắn dữ liệu theo **thread**. `ScopedValue` gắn
dữ liệu theo **phạm vi thực thi**. Trong thế giới virtual thread và structured concurrency, mô hình
"theo phạm vi" thường khớp tư duy nghiệp vụ hơn hẳn mô hình "theo vòng đời thread".

### 2. `ScopedValue` giải quyết bài toán truyền context cho subtask con như thế nào?

`ScopedValue<T>` được thiết kế để giá trị:

- được thiết lập **một lần cho một phạm vi** bằng `ScopedValue.where(...).run(...)`,
- **không bị đổi giữa chừng** bởi các đoạn code ở sâu bên dưới,
- **tự hết hiệu lực** khi scope kết thúc,
- và khi fork subtask bên trong `StructuredTaskScope`, các subtask đó tự thấy đúng context của cha.

Ví dụ minh họa:

```java
public final class TraceContext {
    public static final ScopedValue<String> TRACE_ID = ScopedValue.newInstance();

    private TraceContext() {
    }
}

ScopedValue.where(TraceContext.TRACE_ID, UUID.randomUUID().toString())
        .run(() -> {
            try (var scope = new StructuredTaskScope.ShutdownOnFailure()) {
                Supplier<Order> orderTask = scope.fork(() -> {
                    log.info("Order traceId={}", TraceContext.TRACE_ID.get());
                    return getOrder(orderId);
                });

                Supplier<Payment> paymentTask = scope.fork(() -> {
                    log.info("Payment traceId={}", TraceContext.TRACE_ID.get());
                    return getPayment(orderId);
                });

                Supplier<Shipment> shipmentTask = scope.fork(() -> {
                    log.info("Shipment traceId={}", TraceContext.TRACE_ID.get());
                    return getShipment(orderId);
                });

                scope.join();
                scope.throwIfFailed();

                OrderDetail detail = new OrderDetail(
                        orderTask.get(),
                        paymentTask.get(),
                        shipmentTask.get());
                log.info("Done traceId={}", TraceContext.TRACE_ID.get());
            }
        });
```

Điểm đáng chú ý trong ví dụ trên:

1. Không có method nào phải nhận thêm tham số `traceId` chỉ vì nhu cầu logging.
2. Không có `set()`/`remove()` rải rác ở nhiều nơi như `ThreadLocal`.
3. Các subtask con fork trong scope tự nhìn thấy cùng một giá trị `TRACE_ID`.
4. Khi khối `run()` kết thúc, giá trị tự biến mất; không có khái niệm "quên dọn" trên thread pool.

### 3. So sánh `ThreadLocal` và `ScopedValue` theo đúng nhu cầu của Step 21

| Tiêu chí | `ThreadLocal` | `ScopedValue` |
| --- | --- | --- |
| Khả năng đổi giá trị giữa chừng | Có, bất kỳ đâu cũng có thể `set()` | Không, immutable trong suốt scope đã bind |
| Dọn dẹp | Thủ công, phải nhớ `remove()` | Tự động khi `run()` kết thúc |
| Tự propagate cho subtask con | Không mặc định | Có, đây là điểm mạnh chính khi đi cùng Structured Concurrency |
| Rủi ro leak qua thread pool | Có nếu quên dọn | Rất thấp vì scope đóng là giá trị hết hiệu lực |
| Cách suy nghĩ | Context gắn với thread | Context gắn với phạm vi thực thi |
| Hợp với tình huống nào | Code cũ, framework hiện tại, mô hình chưa structured | Code mới dùng virtual thread + StructuredTaskScope |

Điều này cũng giải thích vì sao plan.md thêm `ScopedValue` vào Step 21 chứ không dừng ở Step 14:
`ThreadLocal` vẫn là kiến thức nền bắt buộc để hiểu các framework hiện tại, nhưng khi học đến
structured concurrency, Java đã đưa ra một cách mô hình hóa context **khớp hơn** với tư duy cha-con.

## Trade-off

1. **Structured Concurrency hiện vẫn mang tính preview/đang hoàn thiện theo JDK.** Đây là rào cản thực tế lớn nhất: muốn dùng thật có thể cần `--enable-preview`, review kỹ version JDK, và cân nhắc readiness của team/tooling.
2. **Không phải mọi flow async đều cần scope cha-con.** Nếu bạn chỉ có 1-2 future đơn giản và không có yêu cầu cancel theo nhóm, `CompletableFuture` ổn định lâu năm có thể vẫn đủ tốt và ít rào cản vận hành hơn.
3. **Structured Concurrency giúp lifecycle rõ hơn, nhưng không thay thế timeout ở downstream.** Nếu `getPayment()` treo vì external API không có timeout, scope vẫn phải chờ cho tới khi cơ chế hủy thực sự có hiệu lực. Nó giải quyết mô hình quản lý task, không thay thế hygiene của Step 19.
4. **Lợi ích lớn nhất là giảm lỗi do con người quên cleanup.** Trade-off ở đây là phải học một abstraction mới. Với team quen `Future`/`CompletableFuture`, chi phí học ban đầu là có thật, nhưng đổi lại code ít "bẫy quên cancel" hơn.
5. **Step 21 không phủ nhận Step 16; nó kế thừa và sửa điểm yếu của Step 16.** Nếu chưa hiểu vì sao `allOf()` đã là một tiến bộ lớn so với Future thuần, bạn cũng sẽ khó thấy hết giá trị của `StructuredTaskScope`.
6. **Trạng thái ổn định của `ScopedValue` và `StructuredTaskScope` không giống nhau qua mọi JDK.** `ScopedValue` đã tiến tới ổn định sớm hơn, còn Structured Concurrency vẫn tiếp tục preview ở các bản mới. Vì vậy quyết định dùng production vẫn phải đi qua checklist version, compiler flag, syntax API hiện hành và khả năng hỗ trợ của framework.
7. **Mô hình "chỉ bind trong 1 khối `run()`" đòi hỏi redesign tư duy luồng dữ liệu context.** Với `ThreadLocal`, nhiều team quen kiểu "vào request thì set, xong thì remove ở finally". `ScopedValue` buộc bạn nghĩ theo phạm vi có cấu trúc hơn: context chỉ hợp lệ trong đúng khối công việc đó. Đây không phải đổi tên class, mà là đổi cách mô hình hóa dữ liệu đi xuyên qua hệ thống.
8. **`ScopedValue` không khiến mọi framework cũ tự động tương thích.** Thực tế hiện nay nhiều thư viện logging, security, transaction vẫn dựa mạnh vào `ThreadLocal`. Vì vậy trong giai đoạn chuyển tiếp, team có thể phải sống với cả hai thế giới cùng lúc: hiểu `ThreadLocal` để vận hành stack hiện tại, đồng thời hiểu `ScopedValue` để chuẩn bị cho hướng thiết kế mới sạch hơn.

**Kết luận của Step 21**: Structured Concurrency làm rõ vòng đời của nhóm async task, còn
`ScopedValue` làm rõ phạm vi sống của context đi cùng nhóm đó. Khi ghép hai mảnh lại với nhau, tư duy
concurrency chuyển từ "nhiều thread rời rạc và nhiều biến ngầm" sang "một khối công việc cha-con có
lifecycle rõ ràng và context rõ ràng" — đó mới là bước tiến lớn thật sự của Step 21.
