# Context Step 3 — Khi nhiều thread cùng sửa dữ liệu, kết quả có thể sai dù code không crash

## Situation (Tình huống)
Một hệ thống đang đếm số order đã xử lý thành công. Nếu chỉ có một thread, `count++` trông như một phép toán rất đơn giản. Nhưng khi có nhiều request cùng tới, nhiều thread có thể cùng đọc giá trị cũ rồi ghi lại giá trị mới. Kết quả là một số lần tăng bị "mất đi" mà không có exception nào xuất hiện. Đây là kiểu bug rất nguy hiểm vì hệ thống vẫn chạy, nhưng dữ liệu sai.

Ví dụ thực tế: một cửa hàng online có thể ghi nhận "đã xử lý 10.000 order" trong dashboard, trong khi thực tế chỉ có 7.000 order thật sự được tăng counter. Điều này thường gây ra sai lệch về báo cáo, tồn kho hoặc số liệu bán hàng.

## Task (Nhiệm vụ)
Mục tiêu là đảm bảo counter luôn đúng bằng số lần increment thực tế, dù nhiều request gọi đồng thời. Nhưng "đúng" không chỉ có 1 cách để đạt được — đây là lúc cần nhìn nhiều lựa chọn thay vì chọn đại 1 cách rồi coi đó là "chân lý".

## Lock là gì, và tại sao `synchronized` chỉ là MỘT trong nhiều loại lock
Trước khi so sánh, cần thống nhất một khái niệm nền tảng: **lock** là một cơ chế đảm bảo chỉ 1 thread được chạy trong critical section (đoạn code đụng vào shared state) tại 1 thời điểm; các thread khác phải **chờ** (bị block) cho tới khi thread đang giữ lock đi ra.

**Mutex là gì, và nó khác "lock" ở chỗ nào?** "Lock" là từ chung Java hay dùng, nhưng tên gọi **tổng quát trong toàn ngành CS** (không riêng Java) cho đúng khái niệm "khóa nhị phân, ai giữ thì người khác phải chờ" này là **mutex** — viết tắt của **mutual exclusion** (loại trừ lẫn nhau). Nếu bạn từng học C/C++ (`pthread_mutex_t`, `std::mutex`), Python (`threading.Lock`), Go (`sync.Mutex`), hay môn hệ điều hành, thì "mutex" chính là cái tên phổ quát mà `synchronized`/`ReentrantLock` của Java đang hiện thực — chúng không phải là "một thứ khác với mutex", mà LÀ mutex, chỉ là được đặt tên khác trong Java.

Một điểm cần phân biệt kỹ hơn về thuật ngữ, vì rất dễ nhầm: `synchronized` trong Java về kỹ thuật là một **monitor**, không chỉ là mutex đơn thuần. Monitor = mutex + 1 "phòng chờ" (wait-set) đi kèm để hỗ trợ `wait()`/`notify()` (sẽ học kỹ ở Step 5). Một mutex "thuần" (như `pthread_mutex_t`, hay `ReentrantLock` khi dùng một mình không kèm `Condition`) chỉ lo phần loại trừ lẫn nhau, không tự mang theo cơ chế chờ/đánh thức. Nói cách khác: mọi monitor đều CHỨA 1 mutex bên trong, nhưng không phải mutex nào cũng là monitor đầy đủ.

`synchronized` là cách lấy lock (mutex/monitor) **có sẵn trong ngôn ngữ Java** (còn gọi là "monitor lock" hay "intrinsic lock") — mỗi object đều tự mang theo 1 lock ẩn, `synchronized` chỉ là cú pháp để "mượn" lock đó. Đây KHÔNG PHẢI là loại lock duy nhất tồn tại. Java còn có các loại lock khác, mạnh hơn về khả năng nhưng phức tạp hơn để dùng, sẽ học ở các step sau:

| Loại | Học ở đâu | Khác biệt chính so với `synchronized` |
| --- | --- | --- |
| `synchronized` (Step 3 — bước này) | Ở đây | Tự động lock/unlock, đơn giản nhất, nhưng không thể tryLock/timeout, không tách được đọc/ghi |
| `ReentrantLock` (Step 11) | Sau | Có thể `tryLock()` (thử lấy, không được thì bỏ qua), có timeout, nhưng phải tự `unlock()` trong `finally` |
| `ReadWriteLock` (Step 11) | Sau | Cho nhiều thread ĐỌC song song, chỉ chặn khi có thread GHI |
| `StampedLock` (Step 12) | Sau | Có "optimistic read" không cần lock thật sự, nhanh hơn ReadWriteLock ở workload đọc cực nhiều |

Ngoài các loại lock trên, còn có hướng đi **hoàn toàn không dùng lock/mutex**: `AtomicInteger` dùng CAS (Compare-And-Swap) — một lệnh phần cứng cho phép "thử ghi, nếu bị thread khác ghi trước thì đọc lại và thử lại", chứ không bắt thread khác phải dừng lại chờ. Đây là lý do `AtomicInteger` được gọi là **lock-free**, không phải là "1 loại lock nhanh hơn".

**CAS (Compare-And-Swap) hoạt động chi tiết thế nào?** Đây là 1 lệnh có sẵn ở tầng CPU (không phải code Java thuần túy), nhận 3 tham số: (1) địa chỉ ô nhớ cần sửa, (2) giá trị **mong đợi** hiện đang có ở đó, (3) giá trị **mới** muốn ghi vào. CPU so sánh giá trị thực tế trong ô nhớ với giá trị mong đợi:

- Nếu **khớp**: ghi giá trị mới vào ngay và báo thành công. Toàn bộ "so sánh rồi ghi" xảy ra như 1 hành động không thể chia cắt (atomic) — không thread nào có thể xen vào giữa lúc so sánh và lúc ghi, kể cả trên hệ thống nhiều core.
- Nếu **không khớp** (nghĩa là có thread khác đã tranh thủ đổi giá trị trước): CAS báo thất bại, không ghi gì cả, trả về giá trị hiện tại để bên gọi tự quyết định làm gì tiếp.

`AtomicInteger.incrementAndGet()` bên trong chỉ là 1 vòng lặp retry dùng CAS, đại khái như sau (giả lập, không phải code thật của JDK):

```java
int incrementAndGet() {
    int old, updated;
    do {
        old = get();          // đọc giá trị hiện tại
        updated = old + 1;    // tính giá trị mới, CHƯA ghi vội
    } while (!compareAndSet(old, updated)); // CAS thất bại thì lặp lại từ đầu
    return updated;
}
```

Đây chính là lý do CAS không cần ai "chờ" cả (lock-free đúng nghĩa): thread thua chỉ tốn công đọc lại và thử thêm 1 lần, không bị block/ngủ như khi dùng mutex. Đánh đổi lại, dưới tranh chấp rất cao (nhiều thread cùng CAS 1 ô nhớ liên tục), số lần retry có thể tăng vọt — đây chính là lý do số liệu Result bên dưới cho thấy `AtomicInteger` không phải lúc nào cũng thắng `synchronized`.

CAS còn có 1 cạm bẫy nổi tiếng gọi là **ABA problem**: nếu giá trị đổi từ A → B → A trước khi thread hiện tại kịp CAS, CAS vẫn thấy "giá trị mong đợi khớp" (vì đang là A giống lúc đầu) và cho qua, dù thực tế đã có thay đổi xen giữa mà thread này không hề biết. Với phép đếm đơn giản như Step 3, ABA không gây hại (số vẫn cộng đúng), nhưng với các cấu trúc dữ liệu phức tạp hơn (ví dụ con trỏ trong linked list lock-free), ABA có thể gây lỗi logic nghiêm trọng. JDK giải quyết bằng `AtomicStampedReference` (gắn thêm 1 "số phiên bản" để phân biệt "A giống hệt" với "A đã bị đổi rồi quay lại") — xem thêm ở mục "Roadmap nâng cao" cuối `plan.md`.

## Action (Hành động) — 3 cách cho CÙNG 1 mục tiêu, đo thật cả 3
Lab hiện có đúng 3 cách hiện thực cho cùng bài toán "đếm đúng dưới tải đồng thời", được benchmark thật (không chỉ mô tả lý thuyết):

1. **Buggy — `UnsafeCounter`**: `count++` tách thành read → yield → write, không có cơ chế bảo vệ nào. Dùng để chứng minh bug có thật.
2. **`SynchronizedCounter`** (mới thêm để so sánh trực tiếp): dùng từ khóa `synchronized` — LOCK, chặn thread khác trong lúc 1 thread đang tăng counter.
3. **`SafeCounter`**: dùng `AtomicInteger.incrementAndGet()` — LOCK-FREE, dùng CAS ở tầng CPU, không chặn thread nào cả, chỉ có thread "thua" phải thử lại.

Có 2 cách đo, vì đo qua HTTP không đủ nhạy để thấy khác biệt thật giữa 2 cơ chế đồng bộ (xem giải thích ở phần Result):
- **Đo qua HTTP** (`simulator/step3.js`, dùng autocannon bắn request thật): đo được tính ĐÚNG/SAI và độ trễ tổng thể của cả hệ thống.
- **Đo trực tiếp trong JVM** (endpoint `GET /api/step3/benchmark?threads=N&iterationsPerThread=M`, class `BenchmarkRunner`): cho N thread gọi `increment()` hàng triệu lần liên tục KHÔNG qua HTTP, để đo đúng chi phí CPU thật của lock vs lock-free, có bước warm-up để JIT compile trước khi đo.

## Result (Kết quả) — số liệu đo thật

**Mức 1 — Qua HTTP (5.000 request increment đồng thời, 200 connection, dùng `npm run step3`):**

| Phiên bản | Update bị mất | Tổng thời gian | Latency avg / p99 |
| --- | --- | --- | --- |
| BUGGY (UnsafeCounter) | 2.082/5.000 (41,6%) — con số này DAO ĐỘNG mỗi lần chạy (từng đo 59,3% ở lần chạy trước), vì race condition có tính xác suất | 2,07s | 47ms / 222ms |
| SYNC (SynchronizedCounter) | 0/5.000 (0%) | 1,03s | 35,6ms / 139ms |
| FIXED (SafeCounter, AtomicInteger) | 0/5.000 (0%) | 1,03s | 33,3ms / 178ms |

Nhận xét quan trọng: ở mức đo qua HTTP, SYNC và FIXED gần như **giống hệt nhau về hiệu năng** (1,03s cả hai). Lý do: mỗi request tốn ~30-50ms cho network + Tomcat + serialize JSON, trong khi 1 lần lock/CAS chỉ tốn vài chục **nano giây** — chi phí HTTP lớn hơn hàng triệu lần chi phí đồng bộ hóa, nên nó che mất hoàn toàn sự khác biệt thật giữa 2 cơ chế. Đây chính là lý do phải đo thêm ở mức JVM thuần.

**Mức 2 — Trong JVM thuần, không qua HTTP (endpoint `/api/step3/benchmark`, có warm-up):**

| Kịch bản | synchronized | AtomicInteger | Nhận xét |
| --- | --- | --- | --- |
| 8 thread × 1.000.000 lần (tranh chấp cao, bằng số core) — 3 lần chạy | 202ms / 205ms / 262ms | 237ms / 249ms / 249ms | **synchronized nhanh hơn hoặc bằng AtomicInteger cả 3 lần** |
| 2 thread × 10.000.000 lần (ít thread hơn nhưng vẫn vòng lặp sát nhau liên tục) — 4 lần chạy | 341ms / 338ms / 317ms / 369ms (ổn định) | 486ms / 411ms / 213ms / 393ms (dao động mạnh) | Không có bên nào thắng tuyệt đối; synchronized ổn định hơn |
| UnsafeCounter (buggy), 8 thread × 1.000.000 | 1.062-1.354ms (CHẬM HƠN cả 2 bên trên) | — | Vừa SAI (mất ~86-87% update) vừa CHẬM (do `Thread.yield()` cố ý ép race window, gây context-switch liên tục) |

Đây là phát hiện ngược với "kiến thức phổ biến" mà nhiều tài liệu hay nói ("lock-free luôn nhanh hơn lock"): trên máy này, ở mức tranh chấp cao, `synchronized` **không hề chậm hơn** `AtomicInteger`, thậm chí đôi khi nhanh hơn. Lý do kỹ thuật: JVM hiện đại tối ưu `synchronized` rất tốt (adaptive spinning, lightweight lock), trong khi CAS dưới tranh chấp cao phải retry liên tục (nhiều thread cùng "giành" 1 cache line, gây ra nhiều lần compare-and-swap thất bại rồi thử lại — chi phí này cũng không hề rẻ).

**Lưu ý về độ tin cậy của số liệu:** đây là benchmark đơn giản (không phải JMH), chạy trên 1 máy, không có nhiều fork/nhiều vòng đo lặp lại như benchmark chuẩn công nghiệp. Con số tuyệt đối có thể đổi giữa các lần chạy hoặc trên máy khác. Nhưng xu hướng ("không có bên nào luôn thắng tuyệt đối, phụ thuộc vào mức độ tranh chấp thật sự") là kết luận đáng tin và đáng nhớ hơn bất kỳ con số cụ thể nào.

## Trade-off (Những điều phải đánh đổi)
- **Không có công thức chung "cứ dùng X vì X luôn nhanh hơn"**. Số liệu đo thật ở trên cho thấy `synchronized` (lock) và `AtomicInteger` (lock-free) có thể hoán đổi vị trí thắng/thua tùy mức độ tranh chấp — kết luận đúng duy nhất là "phải đo trên chính workload của bạn", không suy luận từ lý thuyết suông.
- **`AtomicInteger` chỉ giải quyết được 1 biến, 1 thao tác atomic**. Nếu cần cập nhật đồng thời 2-3 field liên quan (ví dụ trừ tồn kho VÀ cộng doanh thu cùng lúc phải nhất quán), `AtomicInteger` không đủ — bắt buộc phải dùng `synchronized` hoặc `Lock` để bảo vệ cả nhóm thao tác đó như 1 khối.
- **`synchronized` đơn giản nhưng "cứng"**: không thể thử lấy lock rồi bỏ qua nếu không được (`tryLock`), không có timeout, không tách được luồng đọc/ghi. Đây là lý do Step 11-12 giới thiệu thêm `ReentrantLock`/`ReadWriteLock`/`StampedLock` — không phải vì `synchronized` "sai", mà vì nó THIẾU vài khả năng cụ thể cho 1 số bài toán riêng.
- **Đồng bộ hóa (dù loại nào) luôn đổi lấy 1 phần hiệu năng hoặc độ đơn giản để lấy correctness** — câu hỏi không phải "có đánh đổi hay không", mà là "đánh đổi loại nào, và có tương xứng với mức độ nghiêm trọng của bug nếu không sửa hay không".
- **CAS không phải "miễn phí" chỉ vì không block**. Dưới tranh chấp cao, retry loop có thể chạy đi chạy lại nhiều lần trước khi thành công (CPU vẫn bận, chỉ là bận theo kiểu khác thay vì ngủ chờ) — đây chính là lý do `AtomicInteger` thua `synchronized` trong bảng benchmark ở trên khi 8 thread cùng tranh 1 cache line. "Lock-free" không đồng nghĩa "rẻ hơn lock trong mọi tình huống".
- **CAS chỉ atomic cho ĐÚNG 1 ô nhớ ở tầng phần cứng, không tự động mở rộng an toàn cho logic phức tạp hơn**. Đây là lý do cần biết ABA problem: nếu code lock-free tự viết dựa trên việc "giá trị không đổi thì coi như an toàn", mà không có thêm cơ chế versioning, có thể xảy ra lỗi logic âm thầm khó phát hiện hơn cả race condition thông thường — Java giải quyết bằng `AtomicStampedReference` cho các trường hợp cần.