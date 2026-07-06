# Context Step 20 — Virtual Thread (Project Loom): scale blocking I/O mà không nổ số lượng platform thread

> ⚠️ **Lưu ý về tính minh bạch của file này**: Step 20 hiện **CHƯA có code Java thật trong lab**. Mọi con số như "vài nghìn", "hàng trăm nghìn", hay ví dụ về mức sử dụng tài nguyên trong file này chỉ là **minh họa** dựa trên đặc tính đã biết rộng rãi của platform thread và virtual thread trong Java 21, **KHÔNG PHẢI số đo benchmark thật** từ `concurrency-lab`.

## 0. Khái niệm nền tảng cần biết trước

Step 20 quay lại một câu hỏi gốc của **Step 2**: thread là tài nguyên hữu hạn. Nhưng lần này Java 21 đưa ra một công cụ mới thay đổi luật chơi cho workload I/O-bound.

### Platform thread là gì?

- là thread Java truyền thống,
- thường gắn 1-1 với **OS thread**,
- mỗi thread có stack và metadata riêng,
- tạo quá nhiều sẽ đụng giới hạn RAM, scheduler, context switch.

Trong thực tế, platform thread thường "chịu được" ở cỡ **vài nghìn** là đã phải bắt đầu tính toán rất kỹ, tùy máy và workload.

### Virtual thread là gì?

- là thread rất nhẹ,
- do JVM quản lý và schedule lên một số **carrier thread** thật,
- phù hợp với workload **blocking I/O nhiều** vì khi task chờ I/O, virtual thread có thể được unmount khỏi carrier để carrier phục vụ việc khác.

Ví dụ tạo executor kiểu mới:

```java
try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
    Future<String> result = executor.submit(() -> callExternalApi());
    System.out.println(result.get());
}
```

### Hiểu lầm phổ biến nhất phải sửa ngay

Virtual thread **giảm chi phí thread**, nhưng **không tự sinh thêm DB connection, không làm API downstream nhanh hơn, không phá vỡ rate limit**.

| Bottleneck | Virtual thread có giải quyết trực tiếp không? |
| --- | --- |
| thiếu OS thread | Có, đây là điểm mạnh chính |
| DB pool chỉ 20 connection | Không |
| external API rate limit 100 RPS | Không |
| CPU chỉ có 8 core | Không |

Đây là ví dụ điển hình của bài học production: **giải quyết bottleneck này sẽ làm bottleneck khác lộ ra rõ hơn**.

## Situation

Một service backend trong hệ thống thương mại điện tử cho mỗi request phải gọi DB, Redis, rồi thêm 1-2 HTTP API nội bộ. Phần lớn thời gian của request là **đợi I/O**, không phải tính toán CPU nặng. Nếu dùng platform thread truyền thống, team phải cân đối pool size rất căng: quá nhỏ thì thiếu throughput, quá lớn thì tốn thread thật và rủi ro giống Step 2.

Virtual thread hấp dẫn vì cho phép giữ cách viết blocking quen thuộc (`callDb(); callApi();`) nhưng scale số lượng request chờ I/O tốt hơn.

## Task

Mục tiêu của Step 20 không phải thần thánh hóa Loom, mà là hiểu đúng:

1. khi nào virtual thread rất đáng dùng,
2. khi nào vẫn phải giữ giới hạn ở tầng khác,
3. và khi nào pool/thread truyền thống vẫn còn chỗ đứng.

## Action

### 1. So sánh platform thread và virtual thread

| Tiêu chí | Platform thread | Virtual thread |
| --- | --- | --- |
| Bản chất | gắn với OS thread | được JVM multiplex lên carrier thread |
| Chi phí tạo nhiều thread | cao hơn | thấp hơn rất nhiều |
| Hợp với workload | vừa CPU-bound vừa I/O-bound, nhưng số lượng phải kiểm soát | đặc biệt hợp I/O-bound blocking nhiều |
| Cách viết code | blocking style quen thuộc | vẫn blocking style quen thuộc |
| Giới hạn downstream | vẫn bị ràng buộc | **vẫn bị ràng buộc y hệt** |

### 2. Ví dụ tư duy đúng

Nếu service có:

- 10.000 request đồng thời,
- mỗi request 95% thời gian chỉ chờ DB/API,

thì virtual thread rất hấp dẫn vì ta không phải giữ 10.000 platform thread thật chỉ để ngồi chờ.

Nhưng nếu DB pool chỉ có **20 connection**, thì trong 10.000 request đó:

- chỉ khoảng **20 request** thật sự chạm DB cùng lúc,
- phần còn lại vẫn phải đợi connection.

Nghĩa là lợi ích của virtual thread ở đây là: **đợi rẻ hơn**, chứ **không phải** "DB mạnh hơn".

### 3. Khi nào vẫn nên nghĩ tới giới hạn khác

| Vấn đề thật trong hệ thống | Công cụ chính |
| --- | --- |
| nhiều blocking I/O, khó scale platform thread | virtual thread |
| CPU-bound batch nặng | ForkJoinPool / pool gần số core |
| cần giới hạn external API/DB | connection pool, semaphore, rate limit |
| job định kỳ/retry | ScheduledExecutorService |

### 4. Pinning: khi virtual thread bị "ghim" vào carrier thread và mất đi lợi ích unmount

Điểm plan.md bổ sung rất đáng giá là: virtual thread **không phải lúc nào cũng "nhẹ" như quảng cáo**
nếu code cũ giữ nó ở trong những vùng mà JVM không thể unmount ra khỏi carrier thread.

Nhắc lại từ đầu:

- virtual thread là đơn vị công việc rất nhẹ,
- carrier thread là platform thread thật chạy bên dưới,
- lúc virtual thread **block chờ I/O**, JVM thường unmount nó khỏi carrier thread để carrier tiếp tục
  phục vụ virtual thread khác.

Nhờ cơ chế unmount này mà 10.000 request chủ yếu chờ mạng có thể tồn tại cùng lúc mà không đòi 10.000
OS thread thật. Nhưng nếu virtual thread đang ở trong 1 tình huống bị **pin**, nó không thể unmount.
Carrier thread phải đứng đó chờ cùng nó, gần giống cách platform thread truyền thống bị giữ lại.

Hai nguồn pinning kinh điển mà Step 20 phải nhớ:

1. đang block bên trong vùng `synchronized`,
2. đang đi qua native call/JNI/foreign function mà JVM không thể tách ra.

Ví dụ điển hình:

```java
public synchronized void unsafeForVirtualThread() {
    // Nếu network call hoặc DB call ở đây chờ lâu,
    // virtual thread bị pin vào carrier thread suốt thời gian block.
    callSlowExternalApi();
}
```

Code trên **vẫn đúng về correctness**. Nó vẫn trả đúng dữ liệu. Chính vì vậy pinning là loại vấn đề
rất nguy hiểm: không gây crash, không làm test chức năng đỏ, chỉ âm thầm bào mòn khả năng scale.

| Câu hỏi | Hành vi bình thường của virtual thread | Khi bị pin |
| --- | --- | --- |
| Gặp I/O chậm | unmount khỏi carrier, carrier rảnh làm việc khác | carrier bị giữ lại cùng virtual thread |
| Kết quả business | vẫn đúng | vẫn đúng |
| Tác động chính | scale tốt cho I/O-bound | throughput giảm, dễ cạn carrier thread |
| Có dễ lộ qua unit test không? | không rõ | thường **rất khó lộ** |

### 5. Caveat rất quan trọng theo version JDK

Khuyến nghị "tránh `synchronized` quanh I/O khi dùng virtual thread" là đúng cho **JDK 21-23**, vì
đây là giai đoạn pinning do `synchronized` còn là rủi ro thực tế. Nhưng từ **JDK 24 trở đi**,
JEP 491 đã loại bỏ phần lớn tình huống pinning loại này.

Điều đó dẫn tới một bài học production rất quan trọng: **không được áp dụng khuyến nghị theo kiểu
thuộc lòng mà không kiểm tra version JDK thật của hệ thống**.

- Nếu hệ thống đang ở JDK 21-23, cảnh giác với `synchronized` bao quanh I/O là hoàn toàn chính đáng.
- Nếu hệ thống đã lên JDK 24+, vẫn nên đo đạc và quan sát, nhưng không nên máy móc kết luận mọi
  `synchronized` đều là "mùi code virtual thread" như giai đoạn trước.

### 6. Phát hiện pinning bằng công cụ, không chỉ bằng cảm giác

Pinning hiếm khi bị phát hiện bằng cách "đọc log thấy sai". Bạn thường chỉ thấy triệu chứng gián tiếp:

- số request concurrent tăng nhưng throughput không tăng tương ứng,
- latency đuôi dài bất thường,
- carrier thread bận nhiều hơn dự kiến dù code tưởng như chỉ đang chờ I/O.

Hai công cụ plan.md yêu cầu phải biết:

1. **`-Djdk.tracePinnedThreads=full`** hoặc `short`: JVM in stack trace khi virtual thread bị pin đủ
   lâu, rất hữu ích khi debug local hoặc staging vì chỉ thẳng dòng code gây pin.
2. **JFR event `jdk.VirtualThreadPinned`**: phù hợp hơn cho production hoặc benchmark dài hơi, vì ghi
   event có cấu trúc và overhead thấp hơn việc in trace liên tục.

Nói cách khác, với virtual thread, quan sát runtime tốt quan trọng không kém việc chọn API đúng.

### 7. Cách giảm pinning thường gặp trên JDK 21-23: dùng `ReentrantLock` thay cho `synchronized` ở đoạn có I/O bên trong

Liên hệ ngược lại Step 11: `ReentrantLock` không chỉ mạnh hơn `synchronized` ở chỗ có `tryLock()` hay
timeout. Trong bối cảnh virtual thread trên JDK 21-23, nó còn tránh được kiểu pinning do monitor.

```java
private final ReentrantLock lock = new ReentrantLock();

public void safeForVirtualThread() {
    lock.lock();
    try {
        callSlowExternalApi();
    } finally {
        lock.unlock();
    }
}
```

Điểm cần hiểu cho đúng là lời khuyên này **không có nghĩa** "hễ thấy `synchronized` là đổi hết sang
`ReentrantLock`", và cũng không có nghĩa giữ lock quanh I/O chậm đã trở thành thiết kế tốt.
`ReentrantLock` chỉ tránh carrier-thread pinning; lock contention, thời gian chờ lock và khả năng
nghẽn tài nguyên vẫn còn nguyên. Lý do hợp lý nhất để đổi là: trong critical section đó có I/O hoặc
blocking call đủ lâu để pinning trở thành bottleneck thật. Nếu có thể thiết kế lại, lựa chọn tốt hơn
là không giữ bất kỳ lock nào trong lúc gọi I/O.

## Result

Vì lab chưa có code Step 20 thật, kết quả hiện tại là **kỳ vọng kiến trúc**, không phải benchmark:

1. code vẫn giữ được kiểu blocking dễ đọc,
2. số lượng concurrent task I/O có thể tăng mạnh mà không phải nuôi tương ứng số platform thread thật,
3. nhưng các giới hạn downstream trở nên lộ rõ hơn thay vì biến mất.

Một bảng minh họa phản biện:

| Nhận định | Đúng hay sai? | Vì sao |
| --- | --- | --- |
| "Có virtual thread thì DB cũng nhanh hơn" | Sai | DB vẫn giới hạn bởi connection pool, query time, lock trong DB |
| "Có thể bỏ mọi thread pool" | Sai | CPU-bound và resource-limiting vẫn cần giới hạn riêng |
| "Code blocking cũ dễ được tận dụng lại" | Đúng | đây là lợi thế rất lớn của Loom |
| "Mọi thư viện cũ đều hưởng lợi như nhau" | Không hẳn | còn phụ thuộc driver/thư viện có chặn ở tầng nào |

## Trade-off

1. **Virtual thread giảm chi phí thread, không giảm chi phí downstream.** Đây là trade-off quan trọng nhất và phải nhớ bằng mọi giá. Nếu trước đây pool thread che mất việc DB pool quá nhỏ, sau khi chuyển sang virtual thread bạn có thể thấy DB queue lộ ra rõ hơn. Đó không phải virtual thread "tệ", mà là bottleneck thật nay mới hiện hình.
2. **Dễ scale hơn nên cũng dễ bắn quá nhiều tải xuống hệ dưới hơn.** Với platform thread, giới hạn thread đôi khi vô tình đóng vai trò van an toàn. Với virtual thread, nếu không có semaphore/rate limit/connection pool, downstream có thể bị dội tải mạnh hơn trước.
3. **Không phải workload nào cũng hưởng lợi như nhau.** Nếu bài toán là CPU-bound, virtual thread không tạo thêm core CPU. Khi đó Step 18 quan trọng hơn Step 20.
4. **Một số tình huống có thể bị pin carrier thread.** Những đoạn đồng bộ hóa đặc thù hoặc lời gọi native/blocking không thân thiện với Loom có thể làm carrier thread bị giữ lâu hơn kỳ vọng. Đây không phủ nhận giá trị của virtual thread, nhưng nhắc rằng vẫn phải quan sát thực tế.
5. **Thành công của Step 20 phụ thuộc vào tư duy hệ thống, không chỉ API mới.** Nếu team hiểu nhầm "virtual thread = hết cần pool sizing / hết cần backpressure", họ chỉ đơn giản đổi chỗ nghẽn từ thread layer sang DB/API layer mà thôi.
6. **Pinning là lỗi cực kỳ khó phát hiện bằng testing thông thường.** Code vẫn chạy đúng và vẫn trả kết quả đúng, nên unit test và integration test nhẹ thường không báo gì bất thường. Nó chỉ lộ ra dưới tải cao hoặc benchmark kéo dài, khi carrier thread bị giữ lại đủ nhiều để throughput tụt xuống rõ rệt; vì vậy tracePinnedThreads và JFR không phải "đồ chơi nâng cao", mà gần như là đèn pin bắt buộc cho ai muốn dùng Loom nghiêm túc.
7. **Khuyến nghị "dùng `ReentrantLock` thay `synchronized`" phải gắn với version JDK thật.** Trên JDK 21-23, đây là lời khuyên có trọng lượng vận hành mạnh. Nhưng từ JDK 24 trở đi, khi JEP 491 giảm mạnh pinning do `synchronized`, việc rewrite hàng loạt có thể thành tối ưu hóa máy móc không còn tương xứng với chi phí đổi code, review và rủi ro regression.
8. **Chuyển sang `ReentrantLock` cũng có chi phí tư duy riêng.** Bạn phải tự đảm bảo `unlock()` trong `finally`, cân nhắc fairness/timeout nếu bật thêm tính năng, và đối diện API dài hơn `synchronized`. Nghĩa là Step 20 không kết luận "ReentrantLock luôn tốt hơn", mà chỉ nói rõ bối cảnh nào virtual thread khiến trade-off nghiêng về phía nó.

**Kết luận của Step 20**: virtual thread mạnh nhất khi giúp bạn giữ kiểu code blocking dễ đọc nhưng
không còn bị bó buộc bởi số lượng platform thread thật. Tuy nhiên, lợi ích đó chỉ thành hiện thực nếu
bạn tiếp tục nhìn hệ thống như một chuỗi bottleneck: downstream pool, rate limit, và đặc biệt là
pinning trên JDK 21-23 đều có thể âm thầm lấy lại phần scale mà Loom đáng lẽ mang tới.
