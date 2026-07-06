# Context Step 12 — Workload đọc nhiều, ghi ít: `ReadWriteLock` và `StampedLock`

> ⚠️ **Lưu ý về tính trung thực của file này**: Step 12 hiện CHƯA có code Java thật trong
> `concurrency-lab`. Mọi tỷ lệ kiểu "95% read / 5% write", nhận xét "nhanh hơn vài %" hay ví dụ
> latency trong file chỉ là **minh họa** dựa trên đặc tính đã biết rộng rãi của `ReadWriteLock` và
> `StampedLock`, **KHÔNG PHẢI benchmark đã đo trên lab này**. Khi step có implementation thật, cần
> thay phần Result bằng số liệu benchmark và profiling thực tế.

## 0. Khái niệm nền tảng cần biết trước

- **Nhắc lại Step 11**: `ReentrantLock` đã cho ta nhiều quyền điều khiển hơn `synchronized`
  (`tryLock`, timeout, interruptible wait), nhưng về bản chất nó vẫn là **exclusive lock**:
  thread A đang giữ lock thì thread B, C, D đều phải chờ, kể cả B/C/D chỉ muốn ĐỌC dữ liệu.
- **Vấn đề mới của workload read-heavy**: có nhiều hệ thống gần như chỉ đọc cache/config/session và
  rất ít khi ghi. Nếu cứ dùng exclusive lock cho mọi thao tác, 100 reader cũng phải xếp hàng như
  thể tất cả đều đang sửa dữ liệu, trong khi thực ra các reader không làm hỏng nhau.
- **`ReadWriteLock` giải quyết gì?** Nó tách lock thành 2 loại: `readLock()` cho phép nhiều reader
  cùng vào song song, và `writeLock()` giữ độc quyền khi có writer. Đây vẫn là "lock thật" — reader
  phải acquire/release read lock mỗi lần đọc.
- **`StampedLock` thêm gì mới?** Ngoài read lock và write lock, nó có **optimistic read**:
  reader đọc "không khóa thật" trước, rồi `validate(stamp)` để kiểm tra xem trong lúc đọc có writer
  xen vào không. Nếu có, reader fallback về read lock thật và đọc lại.
- **Cảnh báo rất quan trọng**: `StampedLock` **không reentrant**. Cùng 1 thread tự lấy lại write lock
  hoặc read lock theo cách không đúng có thể tự deadlock chính nó. Đây là khác biệt lớn với
  `synchronized` và `ReentrantLock`.

## Situation

Đội catalog của một hệ thống thương mại điện tử có 1 in-memory cache cho thông tin sản phẩm. Trong giờ bình thường, hàng nghìn
request `GET /products/{id}` mỗi phút chỉ đọc dữ liệu; việc cập nhật giá hoặc tồn kho vào cache chỉ
xảy ra khi có event từ hệ thống khác, ít hơn rất nhiều. Nếu minh họa bằng 1 workload read-heavy,
team có thể hình dung tỉ lệ kiểu **95% thao tác là read, 5% là write** — nhắc lại: đây chỉ là ví dụ
để dễ hình dung, không phải số đo từ lab.

Bản đầu tiên bảo vệ cache bằng exclusive lock:

```java
lock.lock();
try {
    return cache.get(id);
} finally {
    lock.unlock();
}
```

Code đúng, nhưng có 1 điều vô lý: 50 request chỉ đọc product `P1`, `P2`, `P3` ở cùng thời điểm vẫn
phải đi thành 1 hàng dài, dù không ai đang sửa dữ liệu cả.

## Task

Mục tiêu là cải thiện throughput cho workload **đọc nhiều - ghi ít**, nhưng không được hy sinh
correctness. Quan trọng hơn, phải hiểu đây là bài toán **so sánh nhiều cách cho cùng 1 mục tiêu**:

- cách nào đơn giản nhất,
- cách nào đủ nhanh cho đa số trường hợp,
- cách nào nhanh hơn nữa nhưng phức tạp hơn và dễ dùng sai hơn.

## Action

### 1. Bảng so sánh 3 họ giải pháp cho cùng 1 mục tiêu "bảo vệ cache dùng chung"

| Cách | Reader có chặn nhau không? | Writer có độc quyền không? | Độ phức tạp | Khi nào hợp lý |
| --- | --- | --- | --- | --- |
| `synchronized` / `ReentrantLock` | Có, reader vẫn phải xếp hàng | Có | Thấp | Workload cân bằng hoặc code đơn giản là ưu tiên số 1 |
| `ReadWriteLock` | Không, nhiều reader cùng vào được | Có | Trung bình | Đọc nhiều hơn ghi rõ rệt |
| `StampedLock` + optimistic read | Thường không chặn ở đường đọc nhanh | Có | Cao | Đọc cực nhiều, đã profile thấy read lock overhead là bottleneck thật |

### 2. `ReadWriteLock`: bước nâng cấp "vừa đủ"

```java
class ProductCache {
    private final ReadWriteLock lock = new ReentrantReadWriteLock();

    public Product get(String id) {
        lock.readLock().lock();
        try {
            return cache.get(id);
        } finally {
            lock.readLock().unlock();
        }
    }

    public void put(String id, Product value) {
        lock.writeLock().lock();
        try {
            cache.put(id, value);
        } finally {
            lock.writeLock().unlock();
        }
    }
}
```

Ý tưởng rất trực quan: nếu chỉ đọc thì nhiều người có thể cùng vào thư viện đọc sách; nhưng nếu có
người đang viết lại nội dung, mọi reader phải chờ để tránh thấy dữ liệu nửa cũ nửa mới.

### 3. `StampedLock`: tối ưu thêm cho đường đọc

```java
long stamp = lock.tryOptimisticRead();
Product current = cache.get(id);
if (!lock.validate(stamp)) {
    stamp = lock.readLock();
    try {
        current = cache.get(id);
    } finally {
        lock.unlockRead(stamp);
    }
}
return current;
```

Ở đường đi lý tưởng không có writer xen vào, reader gần như tránh được chi phí acquire/release read
lock thật. Nhưng để đổi lấy điều đó, code phải nhớ đủ 3 bước:

1. lấy optimistic stamp,
2. đọc dữ liệu,
3. `validate(stamp)` và fallback nếu stamp không còn hợp lệ.

Quên bước 3 là sai logic ngay lập tức.

### 4. Vì sao Step 12 ghép `ReadWriteLock` và `StampedLock` cùng nhau?

Vì đây là 1 trục quyết định duy nhất:

- **exclusive lock**: đơn giản, an toàn, chặn mọi người như nhau;
- **read/write split**: cho reader song song;
- **optimistic read**: giảm tiếp overhead ở đường đọc.

Nếu học tách rời, người mới rất dễ hiểu nhầm `StampedLock` là "công cụ thần kỳ mới hơn nên tốt hơn".
Thực tế nó chỉ là **bước tối ưu hẹp hơn**, không phải "phiên bản nâng cấp mặc định" của mọi lock.

## Result

Vì Step 12 chưa có benchmark thật trong lab, Result ở đây chỉ nên hiểu là **kỳ vọng hành vi**:

| Kịch bản minh họa | Exclusive lock (`synchronized` / `ReentrantLock`) | `ReadWriteLock` | `StampedLock` |
| --- | --- | --- | --- |
| 100 request chỉ đọc cache | Phải xếp hàng qua 1 cửa | Có thể nhiều reader cùng chạy | Thường còn nhẹ hơn nếu validate thành công |
| Writer cập nhật dữ liệu | Chặn mọi reader khác | Reader bị chặn trong lúc write diễn ra | Reader optimistic có thể phải đọc lại nếu writer xen vào |
| Code review / maintain | Dễ hiểu nhất | Phức tạp vừa phải | Dễ quên `validate`, dễ sai nhất |
| Debug nested calls | Quen thuộc, reentrant | Quen thuộc hơn | Dễ tự deadlock nếu gọi lồng nhau sai cách |

Kết luận đúng của Step 12 không phải "`StampedLock` nhanh hơn nên hãy dùng nó", mà là:
**chỉ cân nhắc `StampedLock` sau khi đã đo đạc và xác nhận `ReadWriteLock` hoặc `ConcurrentHashMap`
thực sự là bottleneck**.

## Trade-off

1. **`ReadWriteLock` cải thiện concurrency cho reader, nhưng không miễn phí**. Mỗi lần đọc vẫn phải
   acquire/release read lock, vẫn có bookkeeping nội bộ. Nếu workload không thật sự read-heavy, lợi
   ích có thể rất nhỏ so với việc chỉ dùng `synchronized` hay `ReentrantLock` cho dễ đọc.
2. **`StampedLock` nhanh hơn ở đường lý tưởng, nhưng complexity tăng vọt**. Chỉ cần quên
   `validate(stamp)` hoặc quên fallback đọc lại bằng read lock thật là bạn đã trả dữ liệu có thể
   không nhất quán. Đây là lỗi logic rất khó phát hiện bằng mắt nếu reviewer không cực kỳ chú ý.
3. **`StampedLock` không reentrant**. Đây là trade-off cụ thể, không phải "nhược điểm chung chung":
   nếu method A đang cầm write lock rồi gọi method B cũng cố lấy write lock hoặc read lock theo cách
   không phù hợp, thread đó có thể tự kẹt chính mình. Với `ReentrantLock`, tình huống tương tự lại
   hợp lệ. Người quen tư duy Step 11 rất dễ chủ quan ở điểm này.
4. **`StampedLock` cũng không có `Condition`**. Nếu bài toán vừa cần read-heavy optimization, vừa cần
   pattern chờ/báo kiểu Step 5-11, code thường trở nên khó tổ chức hơn nhiều. Lúc đó lợi ích hiệu
   năng vài phần trăm chưa chắc xứng với chi phí maintain.
5. **Không phải read-heavy nào cũng nên dùng lock chuyên biệt**. Nếu dữ liệu là cache key/value điển
   hình, nhiều khi `ConcurrentHashMap` ở Step 13 đã giải quyết tốt hơn với API business tự nhiên
   hơn (`computeIfAbsent`, `putIfAbsent`) và ít mã đồng bộ hóa thủ công hơn. Step 12 dạy cách nghĩ
   theo workload; Step 13 đưa ra collection thread-safe cụ thể cho một nhánh workload rất phổ biến.
