# Context Step 11 — `synchronized` đúng nhưng chưa đủ linh hoạt: `ReentrantLock`, `tryLock()`, `lockInterruptibly()`

> ⚠️ **Lưu ý về tính trung thực của file này**: Step 11 hiện CHƯA có code Java thật trong
> `concurrency-lab`. Mọi ví dụ tình huống, đoạn code và con số kiểu "5ms", "95/5", "2 lần retry"
> trong file này chỉ là **minh họa** dựa trên đặc tính đã biết rộng rãi của JDK và các bài toán
> concurrency phổ biến, **KHÔNG PHẢI số liệu benchmark đã đo trong lab này**. Khi Step 11 có code
> thật, phần Result cần được thay bằng bằng chứng chạy thật như các step đầu.

## 0. Khái niệm nền tảng cần biết trước

- **Nhắc lại Step 3 trước**: `synchronized` đã giải quyết rất tốt bài toán "chỉ cho 1 thread vào
  critical section tại 1 thời điểm". Với counter ở Step 3, đó đã là đủ: code ngắn, đúng, khó viết
  sai. Vì vậy Step 11 KHÔNG nói "`synchronized` sai" — nó chỉ nói "`synchronized` thiếu vài nút
  điều khiển" cho những tình huống tinh vi hơn.
- **`ReentrantLock` là gì?** Đây là 1 loại lock trong `java.util.concurrent.locks` cho cùng mục tiêu
  với `synchronized`: bảo vệ shared mutable state. Khác biệt nằm ở API: thay vì để ngôn ngữ tự
  lock/unlock khi đi vào/ra khỏi block, bạn gọi `lock()` và `unlock()` bằng tay.
- **Vì sao tên là "reentrant"?** Cùng 1 thread đang giữ lock được phép lấy lại CHÍNH lock đó thêm
  lần nữa mà không tự deadlock. JVM tăng "hold count" nội bộ; số lần `unlock()` phải khớp số lần
  `lock()`. Đây là cùng tinh thần với `synchronized`: method A đã giữ lock vẫn có thể gọi method B
  cũng lock cùng object.
- **Được gì khi phải unlock bằng tay?** Đổi lại cho sự phiền phức `try/finally`, bạn có thêm các khả
  năng mà `synchronized` không có: `tryLock()` để thử lấy lock rồi bỏ qua nếu đang bận, `tryLock`
  có timeout để không chờ vô hạn, `lockInterruptibly()` để thread đang chờ có thể bị hủy bởi
  interrupt, và các API quan sát như `isLocked()`/`getHoldCount()`.
- **Liên hệ Step 5**: `wait()/notify()` chỉ đi với monitor của `synchronized`. Sang thế giới
  `ReentrantLock`, công cụ tương đương là `Condition` với cặp `await()` / `signal()` / `signalAll()`.
  Step này chỉ cần biết mối liên hệ đó để không trộn lẫn 2 họ API với nhau.

## Situation

Đội ví nội bộ của một hệ thống thương mại điện tử có service xử lý hoàn tiền. Mỗi request hoàn tiền cần khóa account để tránh
2 thao tác cùng sửa số dư. Bản đầu tiên dùng `synchronized` và chạy ổn trong phần lớn trường hợp:

```java
synchronized (account) {
    withdrawOrRefund();
}
```

Nhưng rồi phát sinh 3 nhu cầu mà `synchronized` xử lý rất "cứng":

1. **Nếu account đang bị khóa quá lâu, request hiện tại muốn bỏ qua và trả về "bận, thử lại sau"**
   thay vì đứng chờ vô hạn.
2. **Khi hệ thống shutdown hoặc request bị client hủy**, thread đang chờ lock nên dừng chờ ngay để
   nhả tài nguyên, thay vì mắc kẹt đến khi lock rảnh.
3. **Khi debug production**, team muốn biết thread hiện tại đã lock lồng nhau bao nhiêu lần, hoặc
   lock có đang bị giữ hay không, để đọc log dễ hơn.

`synchronized` vẫn đúng về correctness, nhưng quá ít nút điều khiển cho các yêu cầu vận hành như
trên.

## Task

Mục tiêu là vẫn giữ được correctness của Step 3 (không cho nhiều thread cùng sửa shared state), nhưng
thêm khả năng điều khiển việc chờ lock theo ngữ cảnh nghiệp vụ:

- chờ bình thường khi thật sự nên chờ,
- bỏ qua nhanh khi chỉ là tác vụ phụ,
- hủy chờ khi request/thread bị interrupt,
- và quan sát trạng thái lock khi debug.

Nói cách khác: đây là bài toán **"cùng mục tiêu mutual exclusion, nhưng cần nhiều chính sách chờ
khác nhau"**.

## Action

### 1. Cách cũ: `synchronized` — đơn giản nhất, nhưng "all or nothing"

`synchronized` tự lock khi vào block và tự unlock khi ra khỏi block, nên rất an toàn với người mới.
Nhược điểm là một khi đã cố vào block, thread chỉ có đúng 1 lựa chọn: **chờ**.

### 2. Cách mới: `ReentrantLock` — thêm quyền điều khiển, đổi lại phải tự kỷ luật

```java
class AccountService {
    private final ReentrantLock lock = new ReentrantLock();

    public void updateBalance() {
        lock.lock();
        try {
            doUpdate();
        } finally {
            lock.unlock();
        }
    }
}
```

Điểm quan trọng nhất của Step 11 là: **`unlock()` bắt buộc phải nằm trong `finally`**. Nếu quên, bug
không phải "chậm hơn" mà là **lock leak**: mọi thread sau đó sẽ chờ mãi.

### 3. Nhiều cách cho cùng 1 mục tiêu "bảo vệ critical section"

| Cách tiếp cận | Chờ lock kiểu gì | Có thể timeout / bỏ qua? | Có thể hủy bằng interrupt? | Đổi lại |
| --- | --- | --- | --- | --- |
| `synchronized` | Chờ tới khi vào được | Không | Không trực tiếp | Code ngắn nhất, ít rủi ro quên unlock |
| `lock.lock()` | Chờ tới khi vào được | Không | Không | Linh hoạt hơn về API quan sát, nhưng phải tự `unlock()` |
| `lock.tryLock()` | Không chờ; được thì vào, không được thì thôi | Có, bản không timeout trả lời ngay | Không | Hợp tác vụ phụ / best-effort |
| `lock.tryLock(timeout, unit)` | Chờ có giới hạn | Có | Có vì method này ném `InterruptedException` | Phải chọn timeout hợp lý |
| `lock.lockInterruptibly()` | Chờ như bình thường | Không timeout, nhưng cho phép bị hủy | Có | Hợp request có thể bị cancel giữa chừng |

### 4. `tryLock()` cho tình huống "bận thì bỏ qua"

```java
if (lock.tryLock()) {
    try {
        refreshCache();
    } finally {
        lock.unlock();
    }
} else {
    skipThisRound();
}
```

Đây là thứ `synchronized` không làm được: thay vì xếp hàng vô hạn cho 1 tác vụ phụ như refresh cache
hay thống kê nền, ta có thể chủ động bỏ qua vòng hiện tại.

### 5. `lockInterruptibly()` cho tình huống request bị hủy

Nếu 1 thread đang chờ lock mà upstream timeout hoặc server đang shutdown, `lockInterruptibly()` cho
phép thread đó thức dậy vì interrupt và kết thúc sớm. Với `synchronized`, thread gần như không có
"cửa thoát" ở giữa lúc đang block chờ monitor.

### 6. API quan sát trạng thái lock

`isLocked()` và `getHoldCount()` không thay thế correctness, nhưng rất hữu ích khi log:

- thread này có đang giữ lock không,
- nó đã re-enter bao nhiêu lần,
- có đang nghi ngờ lock leak hay recursion bất thường không.

Đây là lợi ích vận hành, không phải lợi ích logic nghiệp vụ.

## Result

Vì lab chưa có code thật, "kết quả" ở Step 11 phải hiểu là **khả năng biểu đạt đúng chính sách chờ**
chứ không phải "đã benchmark nhanh hơn". Minh họa kỳ vọng:

| Nhu cầu thực tế | `synchronized` | `ReentrantLock` phù hợp nhất |
| --- | --- | --- |
| Chỉ cần mutual exclusion đơn giản | Đủ tốt, nên ưu tiên vì dễ đọc | Dùng được nhưng chưa cần |
| Tác vụ phụ, bận thì bỏ qua | Không làm được sạch sẽ | `tryLock()` |
| Chờ tối đa 200ms rồi fail-fast | Không làm được trực tiếp | `tryLock(200, MILLISECONDS)` |
| Request bị cancel cần dừng chờ ngay | Khó kiểm soát | `lockInterruptibly()` |
| Cần log/quan sát trạng thái lock | Rất hạn chế | `isLocked()`, `getHoldCount()` |

Điều quan trọng cần ghi nhớ: Step 11 **không chứng minh `ReentrantLock` luôn nhanh hơn**
`synchronized`. Trong nhiều workload, JVM hiện đại tối ưu `synchronized` rất tốt. Giá trị chính ở
đây là **thêm khả năng điều khiển**.

## Trade-off

1. **Đánh đổi lớn nhất là rủi ro quên `unlock()`**. Với `synchronized`, compiler/runtime tự nhả lock
   khi ra khỏi block, kể cả có exception. Với `ReentrantLock`, chỉ cần thiếu 1 `finally` là có thể
   tạo lock leak khiến hệ thống treo dần theo thời gian. Đây là lý do nhiều team vẫn mặc định ưu
   tiên `synchronized` nếu không thật sự cần API nâng cao.
2. **Nhiều API hơn nghĩa là nhiều cơ hội dùng sai hơn**. `tryLock()` rất hữu ích, nhưng nếu fail rồi
   lặng lẽ bỏ qua mà không log/không retry đúng chỗ, nghiệp vụ có thể "mất việc" mà không ai biết.
   `lockInterruptibly()` cũng đòi hỏi phải xử lý `InterruptedException` đúng cách, thường là restore
   interrupt status hoặc kết thúc request rõ ràng.
3. **Reentrancy vừa tiện vừa nguy hiểm**. Việc cùng 1 thread lock lồng nhau không bị deadlock là
   tiện, nhưng cũng dễ che giấu thiết kế method phụ thuộc lẫn nhau quá sâu. Nếu `getHoldCount()`
   tăng lên 4-5 ở một luồng business đơn giản, đó thường là dấu hiệu code layering đang quá rối.
4. **Có thể thêm fairness, nhưng fairness không miễn phí**. `new ReentrantLock(true)` giúp giảm nguy
   cơ starvation bằng cách ưu tiên thread chờ trước, nhưng throughput thường thấp hơn lock mặc định
   vì giảm khả năng tối ưu "ai vừa chạy xong chạy tiếp". Đây là đánh đổi cụ thể giữa công bằng và
   hiệu năng, không có đáp án chung cho mọi hệ thống.
5. **`ReentrantLock` vẫn chỉ là exclusive lock**. Dù API linh hoạt hơn `synchronized`, nó vẫn giữ tư
   duy "1 thread vào, các thread khác chờ". Nếu workload là cache đọc rất nhiều, ghi rất ít, bài
   toán không còn là "chờ thế nào" mà là "có nhất thiết reader phải chặn nhau không?" — đó chính là
   cầu nối sang Step 12 với `ReadWriteLock` và `StampedLock`.
