# Context Step 22 — Tổng hợp production-readiness với Spring Boot: checklist trước khi đưa concurrent code lên production

> ⚠️ **Lưu ý về tính minh bạch của file này**: Step 22 hiện **CHƯA có code Java thật trong lab**. Mọi checklist, ngưỡng pool size, ví dụ timeout hay khuyến nghị vận hành trong file này là **minh họa định hướng** tổng hợp từ `plan.md` và các đặc tính đã biết rộng rãi của Spring Boot/JDK, **KHÔNG PHẢI số đo verified** trong `concurrency-lab`.

## 0. Khái niệm nền tảng cần biết trước

Step 22 không dạy một API mới. Nó buộc ta nhìn lại toàn bộ Step 1-21 dưới góc nhìn **production**:

- Step 1-2: song song hóa có thể giảm latency nhưng phải có **trần tài nguyên**.
- Step 3-7: correctness không tự có; shared state, visibility, deadlock, coordination đều cần hiểu bản chất.
- Step 8-19: executor, future, timeout, cancellation, scheduling, CPU-bound vs I/O-bound là các quyết định kiến trúc, không chỉ là cú pháp.
- Step 20-21: công cụ hiện đại như Virtual Thread và Structured Concurrency mạnh hơn, nhưng vẫn phải đi cùng giới hạn downstream và lifecycle rõ ràng.

Trong Spring Boot, tất cả các khái niệm đó ẩn sau những thứ trông rất "framework":

- `@Async`
- `ThreadPoolTaskExecutor`
- MDC / logging context
- transaction
- lifecycle khi deploy/shutdown

Nếu chỉ nhớ annotation mà quên bản chất thread bên dưới, hệ thống dễ rơi vào trạng thái "chạy được trên máy dev nhưng khó debug, khó scale, khó dừng".

## Situation

Một service đã tích lũy dần nhiều kỹ thuật concurrency:

- chỗ này dùng `@Async`,
- chỗ kia có custom executor,
- một vài job định kỳ chạy nền,
- vài integration đã thêm timeout,
- có nơi muốn thử Virtual Thread.

Từng mảnh riêng lẻ đều "có vẻ ổn", nhưng trước khi đẩy lên production, team không có một checklist tổng thể để trả lời: **hệ thống này đã thật sự production-ready về concurrency chưa?**

## Task

Mục tiêu của Step 22 là biến kiến thức rời rạc từ 21 step trước thành một danh sách review thực dụng cho Spring Boot:

1. pool nào chạy ở đâu,
2. giới hạn nào còn thiếu,
3. log/context có mất khi nhảy thread không,
4. shutdown có graceful không,
5. và khi nào **không nên** dùng Virtual Thread dù nó đang rất hấp dẫn.

## Action

### 1. Checklist tổng hợp bắt buộc

| Chủ đề | Câu hỏi phải tự hỏi | Liên hệ step |
| --- | --- | --- |
| Thread pool | pool này có giới hạn rõ ràng không, queue có bounded không? | Step 2, Step 9 |
| Shared state | đoạn async này có đụng state dùng chung không? | Step 3, Step 4, Step 6, Step 7 |
| Coordination | có đang tự chế wait/notify khi JDK đã có abstraction tốt hơn không? | Step 5, Step 15 |
| Async composition | flow nhiều bước đang dùng Future thuần, CompletableFuture hay scope cha-con? | Step 16, Step 21 |
| Scheduling | job định kỳ cần fixedRate hay fixedDelay? | Step 17 |
| CPU vs I/O | task này nghẽn ở CPU hay ở chờ? | Step 18, Step 20 |
| Timeout/cancel | mọi external call async đã có timeout chưa? | Step 19 |
| Context/logging | traceId/MDC có bị mất khi nhảy thread không? | Step 14, Step 22 |
| Spring @Async | đã `@EnableAsync` chưa, executor nào thực sự được dùng? | plan.md Step 22 |
| Shutdown | deploy/scale-down có dừng pool sạch không? | Step 19 |

### 2. Spring Boot cần nhìn đúng bản chất

Ví dụ `@Async("orderExecutor")` trông rất đơn giản:

```java
@Async("orderExecutor")
public CompletableFuture<Void> sendEmailAsync(Order order) {
    sendEmail(order);
    return CompletableFuture.completedFuture(null);
}
```

Nhưng để production-ready, phải trả lời thêm:

| Vấn đề thực tế | Cách nghĩ đúng |
| --- | --- |
| `@Async` không chạy | đã bật `@EnableAsync` chưa? gọi qua proxy Spring hay tự gọi nội bộ? |
| Transaction hành xử lạ | async chạy ở thread khác, transaction context không tự "bay theo" |
| Log mất traceId | MDC/ThreadLocal không tự propagate qua thread khác |
| Pool quá lớn | có thể dội quá tải xuống DB/API downstream |
| Queue vô hạn | memory có thể phình dần như bài học Step 9 |
| Exception bị nuốt | async method trả `Future`/`CompletableFuture` hay có handler rõ ràng chưa? |

### 3. Khi nào nên và không nên dùng Virtual Thread trong Spring Boot

| Tình huống | Có nên cân nhắc Virtual Thread không? |
| --- | --- |
| service chủ yếu blocking I/O, nhiều request đồng thời | rất nên cân nhắc |
| workload CPU-bound nặng | không phải đòn bẩy chính |
| downstream pool/rate limit rất chặt | vẫn dùng được, nhưng phải giữ giới hạn khác |
| thư viện cũ chưa kiểm chứng tốt với Loom | cần thận trọng, rollout có giám sát |

### 4. Checklist observability tối thiểu

- có log tên executor/thread khi cần debug,
- có metric queue depth / active thread / rejection count nếu dùng pool truyền thống,
- có timeout ở mọi external call,
- có log rõ khi task bị cancel hoặc bị interrupt,
- có đường kiểm thử shutdown graceful trước khi đưa lên môi trường thật.

## Result

Vì Step 22 chưa có code thật, "kết quả" phù hợp nhất không phải ms hay RPS, mà là **mức độ sẵn sàng review**:

| Nếu chưa có checklist | Nếu áp dụng checklist Step 22 |
| --- | --- |
| nhiều cấu hình async tồn tại rời rạc, khó reason | biết rõ executor nào phục vụ mục đích gì |
| lỗi thường chỉ lộ khi traffic tăng hoặc deploy | phát hiện sớm qua review và observability |
| dễ thần thánh hóa 1 kỹ thuật mới | hiểu rằng mọi kỹ thuật đều có điều kiện áp dụng |

Một tình huống mở đầu rất điển hình là: hệ thống đã dùng "rải rác" nhiều kỹ thuật concurrency nhưng chưa có buổi review tổng thể trước production. Step 22 đóng vai trò buổi review đó.

## Trade-off

1. **Không có kỹ thuật concurrency nào là "lắp một lần rồi quên mãi mãi".** Pool size hợp lý hôm nay có thể thành quá lớn hoặc quá nhỏ khi traffic, nghiệp vụ, hoặc downstream thay đổi. Vì vậy production-readiness là trạng thái phải được đo và giám sát liên tục, không phải checkbox một lần.
2. **Thêm bảo vệ luôn đi kèm thêm độ phức tạp vận hành.** Timeout, bounded queue, rejection policy, MDC propagation, structured logging, graceful shutdown hook... đều làm hệ thống an toàn hơn, nhưng cũng tăng số thứ team phải hiểu và bảo trì.
3. **Virtual Thread không xóa nhu cầu kiến trúc backpressure.** Nếu dùng nó như cái cớ để bỏ qua connection pool, semaphore, rate limit hay timeout, hệ thống chỉ chuyển nghẽn từ thread layer sang downstream layer.
4. **Spring Boot giúp ẩn bớt chi tiết, nhưng không xóa bản chất của thread.** `@Async` đẹp hơn `executor.submit()`, nhưng dưới lớp áo đó vẫn là câu chuyện Step 2, Step 14, Step 19: thread nào chạy, context nào theo, lifecycle nào dừng.
5. **Kết luận cuối cùng của cả curriculum**: concurrency tốt không phải là "dùng càng nhiều API concurrent càng tốt", mà là chọn đúng công cụ cho đúng bottleneck, đặt giới hạn rõ ràng, và liên tục quan sát hệ thống dưới tải thực tế. Đây mới là production-readiness thật sự.
