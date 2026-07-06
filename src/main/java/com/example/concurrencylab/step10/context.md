# Context Step 10 — BlockingQueue: backpressure và producer-consumer mà không phải tự viết wait/notify

> ⚠️ **Lưu ý về tính minh bạch của nội dung trong file này**: Step 10 hiện **CHƯA có implementation
> Java thật trong `concurrency-lab`** — thư mục này mới chỉ có `context.md`. Vì vậy, mọi nhận xét về
> queue capacity, backlog, hoặc các con số ví dụ trong file này chỉ là **minh họa dựa trên đặc tính
> đã được biết rộng rãi** của `BlockingQueue` và producer-consumer pattern, KHÔNG PHẢI benchmark đo
> riêng từ lab này. Đây cũng là step hỗn hợp đúng như `plan.md`: một phần là 🔴 rủi ro thật về queue
> phình to nếu không có backpressure, một phần là 🟢 chất lượng code vì `BlockingQueue` đóng gói sẵn
> coordination thay cho việc tự viết `wait()/notify()` thủ công.

## 0. Khái niệm nền tảng cần biết trước

- **`BlockingQueue` là gì?** Đây là interface trong `java.util.concurrent` đại diện cho một queue
  thread-safe có khả năng **chờ** khi chưa thỏa điều kiện thao tác. "Blocking" ở đây nghĩa là:
  thread gọi method có thể bị dừng lại một cách có chủ đích cho tới khi điều kiện đúng, chứ không
  phải exception hay crash.
- **`put()` và `take()` khác bản chất với `add()` và `remove()`.**
  - `put(item)`: nếu queue đầy thì **chờ** cho tới khi có chỗ trống.
  - `take()`: nếu queue rỗng thì **chờ** cho tới khi có phần tử.
  - `add(item)`: nếu queue đầy thì thường ném exception ngay.
  - `remove()`: nếu queue rỗng thì ném exception ngay.
  Nghĩa là `put()/take()` sinh ra cho flow producer-consumer dài hạn; `add()/remove()` hợp hơn với
  tình huống caller muốn fail-fast.
- **`offer()` / `poll()` là biến thể trung gian đáng nhớ.**
  - `offer(item)`: thử thêm, nếu đầy thì trả `false`, không block.
  - `offer(item, timeout, unit)`: chờ một thời gian rồi bỏ cuộc nếu vẫn đầy.
  - `poll()`: thử lấy, nếu rỗng thì trả `null`.
  - `poll(timeout, unit)`: chờ một thời gian để lấy.
  Vì vậy Step 10 không chỉ có đúng 1 lựa chọn "put hoặc thôi", mà là một phổ hành vi từ fail-fast
  đến block vô thời hạn.
- **Backpressure là gì?** Đó là cơ chế làm cho producer phải chậm lại khi consumer không theo kịp.
  `put()` trên queue bounded chính là backpressure ở dạng rất trực tiếp: queue đầy thì producer không
  thể tiếp tục nhồi thêm việc.
- **Liên hệ ngược với Step 5**: plan.md đã ghi rất rõ rằng `BlockingQueue` chính là bản đóng gói sẵn
  của kỹ thuật `wait()/notify()` đã học ở Step 5. Điều này cực kỳ quan trọng: Step 10 không phải
  "học một thứ hoàn toàn mới", mà là học **cách dùng abstraction cao hơn để khỏi tự viết lại một
  cơ chế coordination thấp tầng vốn rất dễ sai**.

## Situation (Tình huống)

Hãy hình dung một service xử lý order theo pipeline 2 tầng:

1. tầng nhận request HTTP nhận order rất nhanh;
2. tầng xử lý payment/fulfillment ở phía sau chậm hơn đáng kể.

Khi traffic bình thường, producer (tầng nhận request) và consumer (worker xử lý) gần như cân bằng.
Nhưng trong giờ cao điểm, request có thể vào nhanh hơn nhiều so với tốc độ payment xử lý. Lúc đó team
đứng trước hai kiểu thiết kế:

- **Kiểu 1: cứ submit thẳng vào executor** và hy vọng queue bên trong tự lo hết;
- **Kiểu 2: tạo một buffer hữu hạn, tường minh** giữa producer và consumer để biết rõ khi nào hệ
  thống đã đầy.

Nếu chọn kiểu 1 mà queue phía sau là unbounded, team đang quay lại đúng nỗi đau của Step 9: backlog
phình to trong RAM mà không có tín hiệu sớm. Nếu tự viết kiểu 2 bằng `List + synchronized +
wait()/notify()`, team lại quay về nỗi đau của Step 5: coordination thủ công rất dễ sai. Step 10
chính là câu trả lời dung hòa hai vấn đề đó.

## Task (Nhiệm vụ)

Mục tiêu của Step 10 là xây một kênh trao đổi giữa producer và consumer sao cho:

1. producer **không thể** đẩy vô hạn khi consumer không theo kịp;
2. consumer **không cần** busy-wait hay polling khi queue rỗng;
3. code coordination **không phải tự viết bằng tay** với `wait()/notify()`;
4. team có thể chọn rõ hành vi khi queue đầy: block, timeout, hay fail-fast.

Nói cách khác, Step 10 không chỉ giải bài toán "queue thread-safe", mà còn giải bài toán "đặt buffer
ở tầng nào để hệ thống degrade gracefully".

## Action (Hành động)

### 1. Cách thủ công: tự viết queue với `List + synchronized + wait()/notify()`

Về mặt lý thuyết, team hoàn toàn có thể tự viết:

- producer `while (queue.size() == capacity) wait();`
- consumer `while (queue.isEmpty()) wait();`
- mỗi lần `put`/`take` xong thì `notifyAll()`

Đó chính là thứ Step 5 đã mô tả. Vấn đề là cách này kéo theo nhiều điểm dễ sai:

- quên dùng `while` mà dùng `if`;
- quên `notifyAll()`;
- nuốt `InterruptedException`;
- vô tình đồng bộ sai object monitor;
- đọc code xong người mới khó phân biệt chỗ nào là nghiệp vụ, chỗ nào là coordination plumbing.

### 2. Cách dùng đúng abstraction: `BlockingQueue`

`BlockingQueue` cho phép viết ý đồ ngắn gọn hơn nhiều:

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

Chỉ với `put()` và `take()`, hai điều quan trọng đã xảy ra:

- producer sẽ bị chặn khi queue đầy → backpressure;
- consumer sẽ ngủ khi queue rỗng → không busy-wait.

### 3. So sánh các nhóm API thao tác queue

| Method | Khi queue đầy/rỗng | Có block không? | Phù hợp khi nào |
| --- | --- | --- | --- |
| `add()` | Đầy thì exception | Không | Muốn fail-fast ngay |
| `offer()` | Đầy thì `false` | Không | Muốn thử nhẹ nhàng, tự xử lý ở caller |
| `offer(timeout)` | Đầy thì chờ có giới hạn | Có, nhưng có timeout | Muốn backpressure nhưng không chờ vô hạn |
| `put()` | Đầy thì chờ tới khi có chỗ | Có | Producer bắt buộc phải chậm lại |
| `remove()` | Rỗng thì exception | Không | Muốn fail-fast khi consumer không được phép chờ |
| `poll()` | Rỗng thì `null` | Không | Polling nhẹ, batch cleanup |
| `poll(timeout)` | Rỗng thì chờ có giới hạn | Có, nhưng có timeout | Worker muốn chờ nhưng vẫn có cơ hội thoát vòng lặp |
| `take()` | Rỗng thì chờ tới khi có item | Có | Consumer dài hạn, chuẩn producer-consumer |

Điểm đáng nhớ ở đây là: Step 10 **không ép** mọi hệ thống dùng `put()`/`take()` vô điều kiện. Nếu
HTTP API của bạn không được phép treo lâu, có thể `offer(timeout)` hợp hơn `put()`.

### 4. So sánh các loại `BlockingQueue` cụ thể

Đây là phần plan.md chưa nói kỹ nhưng rất đáng bổ sung để người học có trực giác chọn công cụ:

| Loại queue | Đặc điểm chính | Khi nào hợp | Điểm cần cẩn trọng |
| --- | --- | --- | --- |
| `ArrayBlockingQueue` | Mảng cố định, bounded rõ ràng, 1 lock chung cho put/take | Khi muốn buffer đơn giản, predictable, capacity rõ | Throughput có thể thấp hơn khi nhiều producer và consumer cùng tranh chấp 1 lock |
| `LinkedBlockingQueue` | Danh sách liên kết, có thể bounded hoặc unbounded; thường dùng 2 lock riêng cho put/take | Khi cần throughput tốt hơn với producer/consumer đông | Nếu tạo kiểu mặc định không truyền capacity thì rất dễ vô tình thành unbounded — chính là gốc bug của Step 9 khi đi qua `newFixedThreadPool(...)` |
| `SynchronousQueue` | Capacity = 0, không lưu item; mỗi `put()` phải gặp một `take()` đang chờ | Khi muốn handoff trực tiếp, không muốn backlog nội bộ | Producer và consumer phải gần như "gặp nhau" đúng nhịp, nếu không sẽ block rất nhiều |

### 5. Chọn backpressure ở tầng nào cũng là một quyết định kiến trúc

Cùng một mục tiêu "không để backlog phình to", nhưng có ít nhất ba nơi có thể đặt kiểm soát:

| Tầng áp backpressure | Ví dụ | Hệ quả |
| --- | --- | --- |
| Ngay tại HTTP/request boundary | `offer(timeout)` thất bại thì trả 429/503 | Caller biết sớm service đang quá tải |
| Trong internal worker queue | `put()` trên `BlockingQueue` bounded | Request có thể bị chậm trước khi trả response |
| Trong executor qua rejection policy | `ThreadPoolExecutor` reject | Phù hợp khi đã quyết định dùng executor làm buffer |

Step 10 nghiêng về tầng **internal queue tường minh** để người học thấy rõ producer-consumer và
backpressure hoạt động ra sao, thay vì để mọi thứ ẩn bên trong executor.

## Result (Kết quả) — minh họa hành vi hệ thống, chưa phải benchmark thật

Vì chưa có code lab thật, "kết quả" ở đây nên hiểu là các **bảo đảm cấu trúc** mà thiết kế mang lại:

| Thiết kế | Khi queue rỗng | Khi queue đầy | Có trần backlog rõ ràng không? | Mức độ tự viết coordination |
| --- | --- | --- | --- | --- |
| `List` thường + polling | Consumer phải hỏi liên tục | Producer thường vẫn đẩy tiếp nếu quên chặn | Không chắc | Cao |
| `List` + `wait()/notify()` tự viết | Consumer ngủ đúng cách | Producer có thể chờ đúng cách nếu code chuẩn | Có nếu tự quản lý đúng | Cao, dễ sai |
| `BlockingQueue` bounded | `take()` ngủ | `put()` chờ hoặc `offer(timeout)` bỏ cuộc | Có | Thấp hơn nhiều |
| Executor có queue ẩn unbounded | Consumer nằm trong pool | Backlog tiếp tục tăng | Không rõ ràng | Thấp, nhưng rủi ro bị che mất |

Một ví dụ **mang tính cấu trúc, không phải benchmark**: nếu bạn chọn `new ArrayBlockingQueue<>(100)`,
thì tại mọi thời điểm, số item đang **chờ trong buffer** không thể vượt quá 100. Đây không phải "số
đo thực nghiệm", mà là một **cam kết của cấu trúc dữ liệu**. Nhờ đó, team có thể lý luận capacity rõ
hơn nhiều so với một queue không giới hạn.

## Trade-off (Những điều phải đánh đổi)

1. **`put()` bảo vệ hệ thống bằng cách làm producer chậm lại, nhưng producer chậm đi thật.** Nếu
   producer là HTTP request thread, thời gian chờ queue trống sẽ biến thành latency mà người dùng cảm
   nhận được. Backpressure luôn có giá của nó; câu hỏi là trả giá ở đâu.
2. **`put()` không phải lúc nào cũng đúng hơn `offer(timeout)`.** Với một số API đồng bộ, chờ vô hạn
   là không chấp nhận được. Khi đó `offer(timeout)` giúp nói rõ: "tôi sẵn sàng đợi tối đa 200ms,
   quá nữa thì trả lỗi". Đây là trade-off giữa ổn định hệ thống và trải nghiệm caller.
3. **Queue quá nhỏ có thể làm worker thiếu việc hoặc producer block quá thường xuyên.** Ví dụ
   consumer thỉnh thoảng chỉ chậm trong những spike ngắn, nhưng queue quá nhỏ khiến producer cứ liên
   tục bị chặn rồi được mở lại, làm throughput dao động mạnh. Bounded queue tốt không đồng nghĩa với
   capacity cực nhỏ.
4. **Queue quá lớn lại quay về bài toán backlog cũ.** Dù dùng `BlockingQueue`, nếu capacity là 50.000
   thì bạn vẫn đang giữ 50.000 item trong RAM trước khi có backpressure thực sự. Công cụ đúng không
   tự động cứu được nếu tham số bị chọn quá rộng.
5. **`BlockingQueue` đơn giản hóa coordination, nhưng không tự xử lý logic shutdown/cancel.** Worker
   dùng `take()` có thể block lâu; khi service shutdown, code phải decide cách đánh thức worker
   (interrupt, poison pill, cờ dừng...) thay vì giả định queue tự kết thúc.
6. **Chọn implementation cũng là trade-off hiệu năng.** `ArrayBlockingQueue` đơn giản và bounded rõ,
   nhưng dùng 1 lock chung; `LinkedBlockingQueue` thường scale tốt hơn khi vừa nhiều producer vừa
   nhiều consumer, nhưng lại dễ bị dùng sai theo kiểu unbounded; `SynchronousQueue` gần như không có
   backlog, nhưng đòi producer-consumer bắt nhịp chặt hơn hẳn.
7. **Đừng quên gốc rễ của Step 10 là tránh tự viết coordination bằng tay.** Về mặt lý thuyết, bạn có
   thể tự cài lại toàn bộ hành vi của `BlockingQueue` bằng `wait()/notify()`. Nhưng đó là kiểu "có
   thể làm" chứ không phải "nên làm" trong code thật — y hệt tinh thần Step 8 với `Future`.

**Kết luận của Step 10**: `BlockingQueue` đáng học không chỉ vì nó thread-safe, mà vì nó biến hai
ý tưởng quan trọng của concurrency — **backpressure** và **producer-consumer coordination** — thành
một API rõ ràng, ngắn gọn, ít chỗ sai hơn rất nhiều so với việc tự ráp `List + synchronized +
wait()/notify()` bằng tay.
