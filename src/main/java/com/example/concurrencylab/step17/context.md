# Context Step 17 — ScheduledExecutorService: lên lịch retry và job định kỳ mà không giữ thread chờ

> ⚠️ **Lưu ý về tính minh bạch của file này**: Step 17 hiện **CHƯA có code Java thật trong lab**. Mọi số liệu về thời gian chờ, độ lệch lịch hoặc số thread trong file này chỉ là **minh họa** dựa trên đặc tính đã biết rộng rãi của `ScheduledExecutorService` và anti-pattern `Thread.sleep()`, **KHÔNG PHẢI số đo benchmark thật** trong `concurrency-lab`.

## 0. Khái niệm nền tảng cần biết trước

Trước khi vào Step 17, cần nhắc lại 2 điều từ các step trước:

1. **Step 2** đã cho thấy thread là tài nguyên hữu hạn; giữ một thread "sống nhưng không làm gì" lâu dài vẫn là lãng phí.
2. **Step 5** đã cho thấy kiểu chờ ngây thơ (`busy-wait`, polling, `sleep` trong vòng lặp) thường khiến ta phải trả giá bằng CPU hoặc latency.

Một anti-pattern rất hay gặp là:

```java
while (needRetry) {
    tryPayment();
    Thread.sleep(5000);
}
```

Hoặc:

```java
while (true) {
    syncOrderStatus();
    Thread.sleep(10000);
}
```

Vấn đề của `Thread.sleep()` trong các kiểu code trên:

- **Chiếm 1 thread suốt đời** chỉ để chờ.
- **Lịch chạy bị trôi (drift)**: nếu task mất 3 giây rồi mới `sleep(10s)`, chu kỳ thực tế thành 13 giây.
- **Khó quản lý shutdown/cancel**: thread đang ngủ vẫn là thread đang tồn tại.

`ScheduledExecutorService` sinh ra để tách bạch:

- **việc gì sẽ chạy**,
- **khi nào chạy**,
- và **chạy trên pool riêng** chứ không giữ request thread hiện tại.

Bảng phân biệt 2 mode định kỳ quan trọng nhất:

| API | Ý nghĩa chính | Hợp khi nào |
| --- | --- | --- |
| `scheduleAtFixedRate` | cố bám mốc thời gian đều | heartbeat, metrics scrape, sync cần "đúng nhịp" |
| `scheduleWithFixedDelay` | luôn nghỉ X thời gian SAU KHI lần trước xong | batch nặng, task không nên chồng dồn |

## Situation

Một hệ thống thương mại điện tử có 2 nhu cầu rất thực tế:

1. **Retry payment**: gateway lỗi tạm thời, muốn thử lại sau 5 giây mà request hiện tại không bị treo.
2. **Sync trạng thái định kỳ**: cứ mỗi 10 giây đồng bộ trạng thái order từ hệ ngoài.

Nếu lập trình viên xử lý cả 2 bằng `Thread.sleep()` trong request thread hoặc tự tạo raw thread chạy vòng lặp vô hạn, hệ thống vẫn "chạy được", nhưng đang âm thầm trả giá bằng thread bị giữ lâu vô ích và lịch chạy không chính xác như tưởng tượng.

## Task

Mục tiêu của Step 17 là:

- delay công việc mà **không block request thread**,
- chạy định kỳ bằng cơ chế **có semantic rõ ràng**,
- và phân biệt đúng giữa "đúng nhịp theo clock" với "nghỉ sau khi xong việc".

## Action

### 1. Retry sau delay

Thay vì:

```java
try {
    retryPayment(orderId);
} catch (Exception ex) {
    Thread.sleep(5000);
    retryPayment(orderId);
}
```

ta lên lịch trên scheduler:

```java
ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2);

scheduler.schedule(() -> {
    retryPayment(orderId);
}, 5, TimeUnit.SECONDS);
```

Request hiện tại có thể trả response kiểu "đã nhận yêu cầu retry" ngay, còn việc retry thật sự diễn ra ở background pool.

### 2. Chạy định kỳ

Hai API nhìn gần giống nhau nhưng triết lý khác nhau:

| Câu hỏi | `scheduleAtFixedRate` | `scheduleWithFixedDelay` |
| --- | --- | --- |
| Mốc thời gian tính từ đâu? | từ **thời điểm bắt đầu** của từng chu kỳ | từ **thời điểm kết thúc** của chu kỳ trước |
| Nếu task nhanh/chậm thất thường? | vẫn cố bám nhịp chung | luôn bảo đảm có khoảng nghỉ sau khi xong |
| Hợp với loại việc nào? | nhịp đồng hồ, health ping, refresh metric | batch đồng bộ nặng, cleanup, retry tuần tự |

Ví dụ fixed rate:

```java
scheduler.scheduleAtFixedRate(() -> {
    syncOrderStatus();
}, 0, 10, TimeUnit.SECONDS);
```

Nếu mỗi lần `syncOrderStatus()` mất 2 giây, scheduler vẫn cố bắt đầu lần kế tiếp ở mốc 0s, 10s, 20s...

Ví dụ fixed delay:

```java
scheduler.scheduleWithFixedDelay(() -> {
    syncOrderStatus();
}, 0, 10, TimeUnit.SECONDS);
```

Nếu mỗi lần sync mất 2 giây, chu kỳ thực tế sẽ là: chạy 2 giây → nghỉ 10 giây → mới chạy tiếp, tức khoảng 12 giây giữa 2 lần bắt đầu.

## Result

Vì lab chưa có code Step 17 thật, kết quả dưới đây là **minh họa hành vi mong đợi**:

| Cách làm | Thread request có bị giữ lúc chờ không? | Độ chính xác lịch | Rủi ro chính |
| --- | --- | --- | --- |
| `Thread.sleep()` ngay trong request | Có, giữ nguyên 1 thread suốt thời gian ngủ | không có semantic định kỳ rõ | làm cạn worker thread khi nhiều request retry cùng lúc |
| raw thread + vòng lặp `sleep()` | Không giữ request thread, nhưng giữ 1 background thread riêng lâu dài | dễ bị drift | khó quản lý lifecycle/shutdown |
| `ScheduledExecutorService` | Không giữ request thread; dùng pool chuyên trách | semantic rõ ràng theo API | vẫn phải chọn pool size và shutdown đúng |

Ví dụ minh họa để dễ hình dung sự khác nhau:

- task mất **2 giây**, chu kỳ khai báo **10 giây**
- với `scheduleAtFixedRate`: các lần bắt đầu nhắm vào mốc **0s, 10s, 20s, 30s**
- với `scheduleWithFixedDelay`: các lần bắt đầu thành **0s, 12s, 24s, 36s**

Đây không phải benchmark, mà là hệ quả logic từ định nghĩa API.

## Trade-off

1. **`scheduleAtFixedRate` tốt cho "đúng nhịp", nhưng có thể gây áp lực nếu task đôi lúc chậm.** Nếu bạn sync metrics mỗi 10 giây nhưng có đợt task kéo dài 9 giây, lịch vẫn rất sít sao. Với task nặng hoặc downstream dễ quá tải, kiểu bám nhịp này có thể làm hệ thống luôn trong trạng thái "đuổi theo đồng hồ".
2. **`scheduleWithFixedDelay` an toàn hơn cho downstream, nhưng lịch sẽ trôi theo thời gian chạy task.** Nếu business cần "mỗi phút đúng một lần", fixed delay có thể không đạt yêu cầu vì mỗi lần task lâu/chậm đều cộng dồn vào lịch.
3. **Scheduler không thay thế timeout/cancellation.** Lên lịch retry sau 5 giây không có nghĩa là bản thân `retryPayment()` được bảo vệ khỏi treo vô hạn. Step 19 sẽ chỉ ra rằng task đã được schedule vẫn phải tự tôn trọng interrupt, timeout và shutdown graceful.
4. **Pool size của scheduler vẫn là một quyết định vận hành.** Pool quá nhỏ có thể khiến nhiều scheduled task chờ nhau; pool quá lớn lại quay về bài toán Step 2: nhiều thread nền không cần thiết. Với job định kỳ ngắn và ít loại việc, pool nhỏ thường đủ hơn người mới nghĩ.
5. **Đừng nhầm ScheduledExecutorService với "cron cho mọi thứ".** Một job sống rất lâu, cần persistence lịch chạy qua restart, hoặc cần cluster-wide coordination có thể phù hợp hơn với Quartz, scheduler ngoài app, hay platform scheduler. `ScheduledExecutorService` rất tốt cho tác vụ trong-process, nhưng không phải lời giải cho mọi loại scheduling.
