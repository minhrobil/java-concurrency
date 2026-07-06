# Context Step 14 — Không chia sẻ thì khỏi phải khóa: `ThreadLocal`

> ⚠️ **Lưu ý về tính trung thực của file này**: Step 14 hiện CHƯA có code Java thật trong
> `concurrency-lab`. Mọi tình huống kiểu "traceId bị lẫn", "thread pool tái sử dụng sau request
> trước", hay ví dụ memory leak trong file này là **minh họa** dựa trên cách hoạt động đã biết rộng
> rãi của `ThreadLocal` và thread pool, **KHÔNG PHẢI log/benchmark đã đo trực tiếp trong lab**. Khi
> step có implementation thật, phần Result cần được thay bằng log và test case tái hiện thật.

## 0. Khái niệm nền tảng cần biết trước

- **Nhắc lại Step 3 và Step 4**: từ đầu curriculum đến giờ, phần lớn bài toán đều xoay quanh
  **shared mutable state** — nhiều thread cùng đụng vào 1 biến nên phải khóa (`synchronized`,
  `ReentrantLock`) hoặc phải đảm bảo visibility (`volatile`).
- **`ThreadLocal` là hướng giải quyết hoàn toàn khác**: thay vì "nhiều thread cùng chia sẻ 1 biến rồi
  tìm cách đồng bộ", ta để **mỗi thread có 1 bản sao riêng** của dữ liệu. Thread A gọi `set()` thì
  chỉ thread A thấy giá trị đó; thread B gọi `get()` trên cùng `ThreadLocal` vẫn nhìn thấy dữ liệu
  của riêng B.
- **Đây không phải "biến global an toàn hơn"**. Về mặt cú pháp nó trông như 1 static field, nhưng
  về mặt semantics nó là 1 ô nhớ gắn với từng thread. Đó là lý do nó hợp cho context xuyên suốt call
  chain của 1 request, như `traceId`, `locale`, `tenantId`, security context.
- **Cảnh báo quan trọng nhất của Step 14**: thread trong Tomcat/ExecutorService **được tái sử dụng**.
  Nếu quên `remove()`, dữ liệu của request trước có thể còn nằm trên thread đó khi thread được dùng
  lại cho request sau.
- **Liên hệ với async**: `ThreadLocal` gắn với thread hiện tại, nên khi công việc nhảy sang thread
  khác qua `@Async`, `CompletableFuture`, `executor.submit()`, giá trị không tự động đi theo.

## Situation

Đội platform muốn mọi log trong 1 request đều mang cùng `traceId` để điều tra sự cố dễ hơn. Một
request HTTP có thể đi qua filter, service, repository, client gọi service ngoài... Nếu truyền
`traceId` bằng tham số qua mọi method, chữ ký hàm business bắt đầu bị "ô nhiễm":

```java
placeOrder(order, traceId)
validate(order, traceId)
reserveInventory(order, traceId)
save(order, traceId)
```

Một lập trình viên khác chọn đường tắt nguy hiểm hơn:

```java
static String currentTraceId;
```

Cách này ngắn, nhưng 2 request chạy trên 2 thread khác nhau sẽ ghi đè lẫn nhau rất nhanh. Team cần
1 cách vừa giữ được chữ ký method gọn, vừa không trộn traceId giữa các request concurrent.

## Task

Mục tiêu là làm cho **context của mỗi request đi xuyên suốt call chain trong cùng thread**, nhưng:

- không phải nhét thêm tham số vào mọi method không liên quan nghiệp vụ,
- không dùng 1 static field chung nguy hiểm,
- và phải xử lý đúng rủi ro thread pool tái sử dụng thread.

Đây là một ví dụ rất hay của tư duy: **không phải mọi bài toán concurrency đều nên giải bằng lock**.

## Action

### 1. So sánh nhiều cách cho cùng 1 mục tiêu "đưa traceId đi xuyên suốt request"

| Cách | Đúng về correctness? | Ảnh hưởng chữ ký method | Rủi ro chính | Khi nào hợp |
| --- | --- | --- | --- | --- |
| Static field dùng chung | Không | Không đổi chữ ký | Request A/B ghi đè nhau | Gần như không nên dùng |
| Truyền tham số `traceId` qua mọi method | Có | Rất ồn, lan xuyên nhiều lớp | Code business bị nhiễu | Khi context thật sự là input business |
| `ThreadLocal` | Có trong cùng 1 thread | Giữ chữ ký gọn | Phải `remove()` và tự propagate qua async | Logging, tracing, security context |
| `InheritableThreadLocal` | Chỉ đúng cho thread con tạo mới | Giữ chữ ký gọn | Không giải quyết tốt thread pool | Tình huống hẹp, không phải mặc định |

### 2. `ThreadLocal` cho request context

```java
public final class TraceContext {
    private static final ThreadLocal<String> TRACE_ID = new ThreadLocal<>();

    public static void set(String traceId) {
        TRACE_ID.set(traceId);
    }

    public static String get() {
        return TRACE_ID.get();
    }

    public static void clear() {
        TRACE_ID.remove();
    }
}
```

Điều hay ở đây là business method không cần đổi chữ ký chỉ để mang theo metadata kỹ thuật:

- filter/interceptor set `traceId`,
- service/repository/client gọi `TraceContext.get()` khi cần log,
- cuối request luôn `clear()` trong `finally`.

### 3. Vì sao `remove()` là bắt buộc, không phải "nên có thì tốt"?

Tomcat và executor thường tái sử dụng cùng 1 thread cho nhiều request. Nếu thread `http-nio-8080-exec-7`
vừa xử lý request A với traceId `A-123`, rồi quay lại pool, request B có thể được gán lại đúng thread
đó. Nếu A không `remove()`, B có thể nhìn thấy traceId cũ trước khi set giá trị mới, hoặc tệ hơn là
log nhầm toàn bộ phần đầu request.

Đây cũng là nguồn memory leak: `ThreadLocalMap` gắn với thread sống lâu. Dữ liệu lớn hoặc tham chiếu
khó giải phóng có thể nằm lại trên thread pool rất lâu nếu không dọn.

### 4. Điểm nối với Step 2 và Step 16

Step 2 dạy rằng executor tái sử dụng thread để kiểm soát tài nguyên. Chính vì thread được tái sử dụng
nên Step 14 mới có rủi ro leak nếu quên `remove()`. Và khi sang Step 16/17 với async composition,
`ThreadLocal` lại phát sinh câu hỏi mới: context có đi qua thread khác hay không? Câu trả lời mặc định
là **không**.

## Result

Vì lab chưa có demo thật, Result ở đây là **kỳ vọng hành vi cần quan sát khi sau này implement**:

| Kịch bản minh họa | Static field chung | Truyền tham số | `ThreadLocal` |
| --- | --- | --- | --- |
| 2 request đồng thời, mỗi request cần traceId riêng | Dễ lẫn traceId | Đúng | Đúng nếu cùng 1 thread |
| Code business có sạch không | Ngắn nhưng sai | Dài và ồn | Gọn nhất cho cross-cutting context |
| Chạy qua thread pool nhiều vòng | Không tự gây leak kiểu ThreadLocal, nhưng vẫn sai vì shared | Đúng | Đúng **chỉ khi có `remove()`** |
| Nhảy sang `executor.submit()` / `@Async` | Không liên quan | Phải truyền tay | Không tự propagate |

Nếu sau này lab bổ sung code, bài chứng minh nên có ít nhất 2 phần:

1. stress test để cho thấy static field làm traceId lẫn nhau;
2. demo request A/B chạy trên thread pool để thấy quên `remove()` làm log của request sau bị dính
   giá trị cũ.

## Trade-off

1. **`ThreadLocal` giảm shared state, nhưng tăng "hidden dependency"**. Một method gọi
   `TraceContext.get()` nhìn chữ ký thì tưởng không phụ thuộc gì, nhưng thực ra nó phụ thuộc ngầm vào
   việc ai đó đã `set()` context trước đó. Điều này làm test đơn vị phải chuẩn bị context cẩn thận
   hơn so với cách truyền tham số tường minh.
2. **Rủi ro lớn nhất là leak dữ liệu giữa các request trong thread pool**. Đây là nhược điểm cụ thể
   nhất và nguy hiểm nhất: không `remove()` không chỉ là "tốn ít bộ nhớ", mà còn có thể làm request B
   vô tình đọc traceId, userId, tenantId của request A. Với security context, đây có thể biến thành
   bug nghiêm trọng chứ không chỉ là log sai.
3. **`ThreadLocal` không tự đi qua async boundary**. Nếu method hiện tại gọi
   `CompletableFuture.supplyAsync(...)`, task mới chạy trên thread khác sẽ không thấy context cũ trừ
   khi bạn chủ động copy nó sang. Đây là trade-off lớn: trong code hoàn toàn synchronous, `ThreadLocal`
   rất tiện; sang async nhiều tầng, sự tiện lợi giảm mạnh nếu không có framework context propagation.
4. **`InheritableThreadLocal` không phải thuốc tiên**. Nó chỉ copy giá trị từ thread cha sang thread
   con tại thời điểm tạo thread mới. Với thread pool, thread thường được tạo từ trước rồi tái sử
   dụng, nên cơ chế này không giải quyết đúng bài toán web server hiện đại.
5. **Chỉ nên dùng cho cross-cutting context, không phải dữ liệu business cốt lõi**. `traceId`,
   `locale`, MDC, security context là ứng viên tốt. Nhưng nếu business rule thật sự phụ thuộc vào
   `customerTier` hay `discountPolicy`, việc giấu nó trong `ThreadLocal` thay vì truyền tham số sẽ làm
   code khó hiểu và khó suy luận hơn nhiều.
6. **`ScopedValue` là hướng đi hiện đại hơn cho code mới, nhưng Step 14 chưa phải nơi thay `ThreadLocal`
   bằng 1 khẩu hiệu đơn giản.** Step 21 sẽ giải thích kỹ hơn vì sao `ScopedValue` giải được 2 điểm yếu
   lớn của `ThreadLocal` trong thế giới async mới: immutable trong 1 phạm vi rõ ràng, tự dọn dẹp khi
   scope kết thúc, và tự propagate cho subtask con của `StructuredTaskScope`. Nhưng trong code Spring
   hiện tại, `ThreadLocal` vẫn là nền tảng phải hiểu thật chắc, vì rất nhiều framework production đang
   dựa trên nó.

**Kết luận của Step 14**: `ThreadLocal` rất mạnh khi bài toán thật sự là "mỗi thread cần 1 context
riêng", nhưng sức mạnh đó chỉ an toàn khi bạn nhớ đây là context gắn với **vòng đời thread**, không
phải "biến global tiện dụng". Step 21 sẽ cho thấy với virtual thread + structured concurrency, Java
đang dần chuyển sang mô hình context theo **phạm vi thực thi** (`ScopedValue`) rõ ràng hơn.
