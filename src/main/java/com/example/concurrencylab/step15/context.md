# Context Step 15 — Phối hợp nhiều thread đúng mục đích: `CountDownLatch`, `Semaphore`, `CyclicBarrier`

> ⚠️ **Lưu ý về tính trung thực của file này**: Step 15 hiện CHƯA có code Java thật trong
> `concurrency-lab`. Mọi ví dụ số worker, số permit, số round hay nhận xét kiểu "ngắn từ ~15 dòng
> còn 3 dòng" trong file này chỉ là **minh họa** dựa trên các pattern coordination đã được chuẩn hóa
> trong JDK, **KHÔNG PHẢI số liệu benchmark hay số đo chạy thật trong lab**. Khi step có
> implementation thật, phần Result nên được thay bằng log và bài test tái hiện hành vi thật.

## 0. Khái niệm nền tảng cần biết trước

- **Nhắc lại Step 2**: `ExecutorService` giúp quản lý thread tốt hơn `new Thread()` bừa bãi, nhưng nó
  không tự giải bài toán "nhiều task phải chờ nhau thế nào". Có pool rồi vẫn cần primitive để nói
  rõ: chờ ai, chờ bao nhiêu người, chờ 1 lần hay nhiều vòng.
- **Nhắc lại Step 5**: về mặt lý thuyết, ta có thể tự viết coordination bằng `wait()/notify()`. Nhưng
  cách đó đòi hỏi rất nhiều chi tiết dễ sai: phải giữ đúng lock, dùng `while` thay vì `if`, nhớ
  `notifyAll()` khi có nhiều waiter, xử lý `InterruptedException` rõ ràng.
- **Bản chất của Step 15**: đây không phải "sửa bug" mới, mà là **dùng thư viện chuẩn để đóng gói 3
  pattern chờ đợi rất hay gặp**:
  - 1 thread chờ N việc khác xong 1 lần,
  - giới hạn chỉ N thread được vào cùng lúc,
  - N thread ngang hàng phải đợi nhau ở mỗi round.
- **Hình ảnh dễ nhớ**:
  - `CountDownLatch` = bảng đếm ngược về 0,
  - `Semaphore` = chùm vé vào cửa,
  - `CyclicBarrier` = vạch xuất phát mà phải đủ người mới được sang vòng tiếp theo.

## Situation

Đội order orchestration đang có 3 nhu cầu rất khác nhau nhưng đều liên quan tới "chờ":

1. Một request chỉ được `confirmOrder()` sau khi **inventory**, **payment**, **fraud check** đều
   xong.
2. Service gọi API đối tác có quota và chỉ muốn tối đa **10 request đồng thời** đi ra ngoài tại 1
   thời điểm.
3. Hệ thống xử lý batch theo từng round: **4 worker** chia dữ liệu, ai cũng phải xong round hiện tại
   rồi mới được sang round tiếp theo để gộp kết quả.

Nếu nhìn hời hợt, cả 3 đều giống nhau ở chữ "đợi". Nhưng nếu dùng sai primitive, code sẽ vừa dài vừa
khó lý giải.

## Task

Mục tiêu là nhận diện đúng **3 mục đích coordination khác nhau**, thay vì thấy đâu có thread là dùng
1 cơ chế duy nhất:

- chờ completion một lần,
- giới hạn concurrency,
- đồng bộ theo từng mốc lặp lại.

Đây là bài học về **chọn đúng abstraction**: không phải vì 3 class này cùng nằm trong
`java.util.concurrent` mà chúng thay thế lẫn nhau.

## Action

### 1. So sánh nhanh 3 công cụ

| Công cụ | Mục đích chính | Reset dùng lại được không? | Hình dung ngắn |
| --- | --- | --- | --- |
| `CountDownLatch` | 1 thread chờ N việc khác hoàn tất | Không | Đồng hồ đếm ngược về 0 rồi xong |
| `Semaphore` | Giới hạn số thread được vào cùng lúc | Có, miễn còn `release()` đúng | Vé vào cửa / permit |
| `CyclicBarrier` | N thread ngang hàng chờ nhau ở từng điểm | Có | Hàng rào theo vòng/round |

### 2. `CountDownLatch`: chờ đủ N việc xong rồi đi tiếp

```java
CountDownLatch latch = new CountDownLatch(3);
// task 1 xong -> countDown()
// task 2 xong -> countDown()
// task 3 xong -> countDown()
latch.await();
confirmOrder();
```

Điểm cần nhớ: latch chỉ đi **1 chiều** từ 3 → 2 → 1 → 0. Khi đã về 0 thì xong, không "nạp lại" để
dùng cho vòng sau.

### 3. `Semaphore`: không phải "chờ xong", mà là "chỉ N người được vào"

```java
Semaphore semaphore = new Semaphore(10);
semaphore.acquire();
try {
    callExternalApi();
} finally {
    semaphore.release();
}
```

Nếu đang có 10 request cầm permit, request thứ 11 phải chờ. Khi 1 request xong và `release()`, 1
request chờ khác mới được đi tiếp.

### 4. `CyclicBarrier`: mọi người phải gặp nhau ở cùng 1 mốc

```java
CyclicBarrier barrier = new CyclicBarrier(4, this::mergeRoundResult);
for (int round = 0; round < 3; round++) {
    processChunk(round);
    barrier.await();
}
```

Khác với latch, ở đây **4 worker ngang hàng chờ lẫn nhau**. Sau khi đủ 4 người tới barrier, barrier
mở, tất cả cùng sang round tiếp theo, rồi barrier lại được tái sử dụng cho round sau.

### 5. Vì sao Step 15 được xem là "code ngắn hơn và ít rủi ro hơn"?

Plan.md đã nêu điểm rất thực tế: nếu tự viết pattern kiểu latch bằng `wait()/notify()` thủ công, bạn
thường phải có ít nhất:

- 1 lock,
- 1 biến counter,
- logic `while (counter > 0) wait();`,
- logic giảm counter,
- và `notifyAll()` khi counter về 0.

Tổng cộng khoảng **~15 dòng coordination thủ công**, chưa kể xử lý lỗi. Với `CountDownLatch`, ý tưởng
đó co lại còn khoảng **3 dòng cốt lõi**: `new CountDownLatch(3)`, `countDown()`, `await()`.

### 6. Bảng so sánh "tự viết tay" và "dùng thư viện chuẩn"

| Mục tiêu | Tự viết bằng `wait()/notify()` | Dùng utility của JDK |
| --- | --- | --- |
| Chờ 3 task xong rồi confirm order | ~15 dòng coordination, dễ quên `while`/`notifyAll` | `CountDownLatch` với 3 API cốt lõi |
| Giới hạn 10 request gọi đối tác | Tự giữ counter + lock + logic chờ/đánh thức | `Semaphore.acquire()` / `release()` |
| 4 worker chờ nhau qua từng round | Tự quản phase hiện tại + số người đến điểm hẹn | `CyclicBarrier.await()` + barrier action |

## Result

Vì lab chưa có demo thật, Result ở đây là **kỳ vọng semantic** cần đúng khi sau này implement:

| Nhu cầu | Chọn đúng | Vì sao |
| --- | --- | --- |
| Main/request thread chờ 3 task con xong 1 lần | `CountDownLatch` | Đếm xuống 1 lần rồi thôi |
| Chỉ cho tối đa 10 lời gọi external API đồng thời | `Semaphore` | Bài toán là giới hạn "số người trong phòng" |
| 4 worker phải đợi nhau ở cuối mỗi round | `CyclicBarrier` | Bài toán là đồng bộ mốc lặp lại |

Điểm học quan trọng nhất của Step 15 là: **ba công cụ này không cạnh tranh để thay thế nhau**; chúng
phục vụ **ba mục đích khác nhau**. Chọn sai thường không làm code crash ngay, mà làm abstraction trở
nên méo mó: ví dụ dùng `CountDownLatch` cho bài toán nhiều round rồi sau đó ngạc nhiên vì nó không
reset được.

## Trade-off

1. **`CountDownLatch` rất rõ nghĩa, nhưng chỉ dùng một lần**. Nếu business có 10 round lặp lại, bạn
   phải tạo latch mới cho từng round. Cố ép latch vào bài toán barrier thường làm code rối và dễ sai
   hơn là dùng đúng `CyclicBarrier` ngay từ đầu.
2. **`Semaphore` cực hợp để giới hạn concurrency, nhưng quên `release()` là bug nặng**. Đây là trade-
   off tương tự Step 11 với `unlock()`: permit leak sẽ làm số permit giảm dần tới 0 và toàn bộ request
   sau đó bị kẹt. Vì vậy `release()` phải luôn nằm trong `finally`.
3. **`CyclicBarrier` mạnh cho batch nhiều round, nhưng failure model phức tạp hơn**. Chỉ cần 1 worker
   bị interrupt hoặc ném exception trước khi tới barrier, barrier có thể chuyển sang trạng thái
   `broken`; các worker còn lại đang `await()` sẽ thất bại theo. Nghĩa là abstraction này đúng bài,
   nhưng code xử lý lỗi phải nghĩ theo "cả nhóm cùng fail", không phải từng task độc lập.
4. **Các utility này làm code ngắn hơn, nhưng không tự thay thế thiết kế timeout/cancel**. Nếu task
   con có thể treo, `latch.await()` hay `barrier.await()` cũng có thể chờ rất lâu nếu không dùng bản
   timeout. Tức là thư viện chuẩn giảm lỗi cơ học, chứ không thay bạn ra quyết định vận hành.
5. **Không nên lạm dụng khi bài toán đơn giản hơn abstraction**. Nếu chỉ có 1 thread gọi 1 API, thêm
   `Semaphore(1)` hay `CountDownLatch(1)` chỉ làm code ồn hơn. Giá trị của Step 15 là học cách chọn
   đúng công cụ cho đúng pattern, không phải cứ thấy concurrent là thêm primitive cho "chuyên nghiệp".
