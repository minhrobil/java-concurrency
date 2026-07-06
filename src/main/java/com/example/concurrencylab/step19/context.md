# Context Step 19 — interrupt / cancellation / shutdown graceful: dừng task sạch sẽ để app thoát được

> ⚠️ **Lưu ý về tính minh bạch của file này**: Step 19 hiện **CHƯA có code Java thật trong lab**. Mọi ví dụ về thời gian timeout, số task còn treo hay số giây shutdown trong file này chỉ là **minh họa** dựa trên đặc tính đã biết rộng rãi của `Future`, `interrupt` và `ExecutorService`, **KHÔNG PHẢI số đo thật** từ `concurrency-lab`.

## 0. Khái niệm nền tảng cần biết trước

Step 19 xử lý một sự thật mà người mới rất hay quên: **khởi động task không khó; dừng task đúng mới khó**.

### Interrupt flag là gì?

`interrupt` trong Java **không phải nút "kill thread ngay lập tức"`**. Nó chỉ là:

- một **tín hiệu hợp tác**,
- được biểu diễn bằng **interrupt flag** trên thread,
- và thread đích phải **tự kiểm tra / tự phản ứng**.

Ví dụ:

```java
while (!Thread.currentThread().isInterrupted()) {
    doSmallWork();
}
```

Hoặc nếu thread đang block ở `sleep()`, `wait()`, `join()`, nhiều API sẽ ném `InterruptedException`.

### Ba trạng thái shutdown rất khác nhau

| Cách làm | Ý nghĩa |
| --- | --- |
| `shutdown()` | không nhận task mới, nhưng **cho task đang chạy xong tự nhiên** |
| `shutdownNow()` | cố gắng interrupt task đang chạy, trả về **danh sách task chưa kịp chạy** |
| không gọi gì cả | pool non-daemon có thể làm JVM **không thoát được** |

### Cạm bẫy quan trọng nhất: nuốt `InterruptedException`

Đoạn code như sau rất nguy hiểm:

```java
try {
    Thread.sleep(1000);
} catch (InterruptedException ignored) {
}
```

Vì nó làm mất tín hiệu dừng. Thread lẽ ra phải kết thúc graceful thì lại tiếp tục chạy như chưa có gì xảy ra. Đây là một trong những lý do phổ biến khiến shutdown toàn hệ thống trở nên "cứng đầu" bất ngờ.

## Situation

Một task gọi external API hoặc xử lý batch dài có thể bị treo, hoặc đơn giản là đang chạy đúng nhưng **quá lâu** so với kỳ vọng. Trong lúc đó, app cần restart để deploy bản mới. Nếu không có timeout, cancel, và shutdown sequence đúng, thread pool cũ vẫn còn thread sống, pod cũ có thể đứng mãi ở trạng thái terminating, hoặc JVM trên local không thoát hẳn sau khi nhấn stop.

Tệ hơn nữa: nếu task bắt `InterruptedException` rồi bỏ qua, toàn bộ cơ chế "dừng mềm" của hệ thống gần như bị vô hiệu hóa.

## Task

Mục tiêu của Step 19 là:

1. không chờ task vô hạn,
2. có thể yêu cầu hủy task đang chạy,
3. và đóng `ExecutorService` theo trình tự graceful trước, mạnh tay sau.

## Action

### 1. Timeout ở điểm chờ kết quả

```java
Future<String> future = executor.submit(() -> callSlowApi());

try {
    String result = future.get(2, TimeUnit.SECONDS);
} catch (TimeoutException e) {
    future.cancel(true);
}
```

Ý nghĩa rất thực tế: thread cha không chờ vô hạn. Sau 2 giây, nó ra quyết định: task này không còn đáng chờ tiếp nữa.

### 2. Task con phải tôn trọng interrupt

```java
public void process() {
    while (!Thread.currentThread().isInterrupted()) {
        doSmallWork();
    }
}
```

Nếu task có `sleep`, `wait`, `BlockingQueue.take()`, hoặc gọi API có thể ném `InterruptedException`, ta nên:

```java
catch (InterruptedException e) {
    Thread.currentThread().interrupt();
    return;
}
```

Tức là **khôi phục interrupt flag** rồi thoát, thay vì nuốt exception.

### 3. Shutdown app đúng trình tự

| Trình tự | Mục đích |
| --- | --- |
| `shutdown()` | lịch sự: ngừng nhận việc mới |
| `awaitTermination(...)` | cho task đang chạy cơ hội kết thúc |
| `shutdownNow()` | nếu vẫn lì, gửi interrupt |

Ví dụ kinh điển:

```java
executor.shutdown();

if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
    executor.shutdownNow();
}
```

### 4. So sánh bắt buộc

| Tình huống | `shutdown()` | `shutdownNow()` | Không gọi gì |
| --- | --- | --- | --- |
| Task đang chạy ngắn, tử tế | rất phù hợp | hơi thô | có thể vẫn thoát chậm hoặc không thoát |
| Task đang treo / ignore interrupt | không đủ | vẫn có thể không dừng nếu task không hợp tác | nguy hiểm nhất |
| Task chưa chạy | sẽ không chạy thêm sau khi đóng queue | được trả về trong list kết quả | còn nằm đó |

## Result

Vì lab chưa có code Step 19 thật, "kết quả" hiện tại là checklist hành vi mong đợi:

1. task bình thường có timeout thì **không giữ thread cha vô hạn**,
2. task bị cancel mà có kiểm tra `isInterrupted()` thì **thoát sớm**,
3. app shutdown đúng sequence thì **không để pool sống dai sau khi service đã nhận tín hiệu dừng**.

Bảng diễn giải:

| Mức trưởng thành | Hành vi khi task treo |
| --- | --- |
| Không timeout, không cancel | request hoặc thread chờ mãi |
| Có timeout nhưng task không tôn trọng interrupt | cha thoát được, nhưng thread con có thể vẫn chạy ngầm |
| Có timeout + task tôn trọng interrupt + shutdown đúng | cả cha lẫn con đều có đường thoát rõ ràng |

Nếu sau này lab có code thật, điều nên đo là:

- số giây app dừng sau SIGTERM,
- số thread còn sống sau shutdown,
- và tỷ lệ task thoát đúng hạn khi bị `cancel(true)`.

## Trade-off

1. **Interrupt là cơ chế hợp tác, không phải búa đập chết thread.** Nếu task gọi thư viện bên thứ ba không tôn trọng interrupt, `cancel(true)` có thể chỉ mới gửi tín hiệu chứ chưa giải phóng được thread ngay. Đây là giới hạn bản chất của mô hình.
2. **Timeout quá ngắn có thể giết oan task hợp lệ; timeout quá dài lại gần như vô dụng.** Ví dụ external API bình thường mất 800ms nhưng thi thoảng 2.5s; đặt timeout 1s có thể làm tăng false timeout, còn đặt 60s thì khác gì chờ vô hạn trong bối cảnh web request.
3. **`shutdownNow()` không phải phép màu.** Nó chỉ cố interrupt. Nếu code bên trong đang chạy tight CPU loop không kiểm tra cờ interrupt, hoặc đang block trong API không phản ứng với interrupt, pool vẫn có thể lì lợm.
4. **Nuốt `InterruptedException` là phá vỡ contract của cả hệ thống.** Một catch rỗng nhỏ ở tầng thấp có thể làm deploy kẹt, batch không dừng, hoặc structured cancellation ở Step 21 mất tác dụng dây chuyền. Đây là một lỗi "trông vô hại" nhưng tác hại rất rộng.
5. **Step 19 là bước nối từ concurrency kỹ thuật sang vận hành production.** Viết code chạy được khi hệ thống khỏe là chưa đủ; code còn phải biết dừng đúng lúc khi hệ thống mệt, khi deploy, khi scale-down, hoặc khi business không còn cần kết quả nữa.
