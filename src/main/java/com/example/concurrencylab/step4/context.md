# Context Step 4 — Thread khác có thể không thấy tín hiệu dừng ngay lập tức

> Tiếp nối Step 3: Step 3 giải quyết vấn đề ATOMICITY (thao tác đọc-sửa-ghi không bị chen ngang).
> Step 4 nói về một vấn đề KHÁC, độc lập với atomicity: VISIBILITY (thread khác có nhìn thấy giá
> trị mới hay không). Đây là 2 khái niệm dễ bị nhầm là một, nhưng thực chất là 2 vấn đề riêng
> biệt, và một giải pháp chỉ giải quyết ĐÚNG 1 trong 2 (xem giải thích ở mục 0 và Trade-off).

## 0. Khái niệm nền tảng cần biết trước

- **Visibility là gì, và vì sao nó là vấn đề thật (không phải lý thuyết suông)?** Để tăng tốc độ
  thực thi, cả CPU lẫn JVM đều được phép "tối ưu hóa" việc đọc/ghi biến: CPU có nhiều lớp cache
  (L1/L2/L3) riêng cho từng core, một core có thể ghi giá trị mới vào cache riêng của nó mà CHƯA
  đẩy ngay ra bộ nhớ chính (main memory) để core khác thấy. JIT compiler của JVM cũng được phép
  "cache" giá trị 1 biến vào thanh ghi (register) trong 1 vòng lặp thay vì đọc lại từ bộ nhớ mỗi
  lần lặp, NẾU nó chứng minh được (theo quy tắc Java Memory Model) rằng không thread nào khác
  được đảm bảo phải thấy giá trị mới. Hệ quả: 1 thread ghi `running = false`, nhưng thread khác
  đang chạy vòng lặp `while (running)` trên 1 core khác có thể tiếp tục đọc giá trị `true` CŨ đã
  được cache trong thanh ghi/CPU cache của nó, dù giá trị "thật" trong bộ nhớ chính đã đổi từ lâu.
- **Đây có phải bug "chắc chắn xảy ra" không?** KHÔNG — đây là điểm quan trọng nhất cần hiểu về
  loại bug này. JMM chỉ nói "KHÔNG CÓ GÌ ĐẢM BẢO thread khác sẽ thấy giá trị mới nếu thiếu
  volatile/synchronized" — nó không nói "chắc chắn sẽ không thấy". Trên thực tế, tùy vào JIT có
  quyết định tối ưu hóa đoạn code đó hay không (phụ thuộc số lần vòng lặp chạy, cấu hình JVM, kiến
  trúc CPU, hệ điều hành), bug này có thể KHÔNG BAO GIỜ lộ ra trong hàng nghìn lần chạy thử,
  nhưng vẫn có khả năng xảy ra trong production dưới điều kiện khác (JVM version khác, CPU khác,
  tải cao hơn khiến JIT tối ưu mạnh hơn). Đây là lý do các bug loại "visibility" cực kỳ khó phát
  hiện qua test thông thường — chúng "flaky" theo đúng nghĩa đen.
- **`volatile` giải quyết gì?** Từ khóa `volatile` áp cho 1 field yêu cầu JVM: (1) mọi lần GHI
  vào field đó phải được đẩy ngay ra bộ nhớ chính (không được giữ lại trong cache riêng của core),
  và (2) mọi lần ĐỌC field đó phải đọc thẳng từ bộ nhớ chính (không được dùng giá trị cache cũ
  trong thanh ghi). Nó tạo ra một mối quan hệ "happens-before" giữa lần ghi và lần đọc sau đó
  (khái niệm này sẽ được giải thích đầy đủ và chính thức ở Step 7). Quan trọng: `volatile` CHỈ
  đảm bảo visibility, **KHÔNG đảm bảo atomicity** — đây là điểm sẽ được làm rõ trong Trade-off.

## Situation (Tình huống)

Trong hệ thống order, có một background worker chạy trên 1 thread riêng, liên tục xử lý các job
đang chờ trong hàng đợi nội bộ (mô phỏng đơn giản bằng 1 vòng lặp tăng biến đếm liên tục,
`completedIterations++`, thay cho việc gọi xử lý job thật). Khi service nhận tín hiệu shutdown
(ví dụ do deploy lại, hoặc scale-down), main thread cần báo cho worker này dừng lại, bằng cách gọi
`worker.stop()` — hàm này chỉ đơn giản gán `running = false`.

Ở bản đầu tiên (buggy), field `running` là 1 `boolean` bình thường:

```java
public class BuggyVisibilityWorker {
    private boolean running = true; // KHÔNG volatile
    private long completedIterations = 0;

    public void runUntilStopped() {
        while (running) {           // worker thread đọc field này liên tục trong vòng lặp
            completedIterations++;
        }
    }

    public void stop() {
        running = false;            // main thread ghi field này TỪ THREAD KHÁC
    }
}
```

Về mặt "test nhanh bằng tay" (chạy app, gọi API stop, thấy worker dừng), mọi thứ trông có vẻ hoàn
toàn ổn — vì hầu hết các lần chạy thực tế trên máy phát triển, JIT chưa kịp tối ưu hóa mạnh tới
mức cache hẳn giá trị `running` vào thanh ghi (điều này thường chỉ rõ ràng khi vòng lặp chạy đủ
"nóng" — hàng chục nghìn tới hàng triệu lần lặp để trình biên dịch JIT (Just-In-Time) quyết định
biên dịch lại đoạn code đó thành native code tối ưu hơn). Nhưng về lý thuyết, JMM không hề đảm bảo
điều này sẽ luôn đúng — chỉ là "may mắn chưa gặp phải" chứ không phải "chắc chắn không có bug".

## Task (Nhiệm vụ)

Mục tiêu là làm cho worker LUÔN LUÔN dừng đúng lúc khi nhận tín hiệu stop, không phụ thuộc vào
"may rủi" của JIT compiler, kiến trúc CPU, hay lịch trình (scheduling) của hệ điều hành. Cụ thể:
cần một cơ chế đảm bảo bằng ĐẶC TẢ NGÔN NGỮ (language specification), không phải bằng quan sát
thực nghiệm ("tôi test 100 lần không thấy lỗi nên chắc là ổn").

## Action (Hành động)

**Phiên bản buggy** (`BuggyVisibilityWorker`): dùng `boolean running` thông thường như mô tả ở
Situation.

**Phiên bản fixed** (`VolatileVisibilityWorker`): chỉ thêm đúng 1 từ khóa `volatile`:

```java
public class VolatileVisibilityWorker {
    private volatile boolean running = true; // CHỈ khác biệt duy nhất so với bản buggy
    private long completedIterations = 0;

    public void runUntilStopped() {
        while (running) {
            completedIterations++;
            if ((completedIterations & 0x3FFF) == 0L) {
                Thread.onSpinWait(); // gợi ý cho CPU, tăng khả năng "lộ" race window nếu có
            }
        }
    }

    public void stop() {
        running = false;
    }
}
```

**Cách demo được thiết kế để đo lường được (không chỉ "chạy thử bằng mắt")**: `Step4Controller`
chạy kịch bản này lặp lại **12 round** cho mỗi phiên bản. Mỗi round: khởi động 1 worker thread mới,
đợi `WARM_UP_MILLIS = 120`ms để vòng lặp chạy đủ "nóng" (tăng khả năng JIT tối ưu hóa nếu có),
gọi `stop()`, rồi `join(STOP_DEADLINE_MILLIS = 80)` — chờ tối đa 80ms xem thread có tự kết thúc
không. Nếu sau 80ms mà thread `worker` vẫn còn sống (`workerThread.isAlive()` trả về `true`),
round đó được tính là **failure** (worker không dừng đúng hạn — nghi vấn do không thấy tín hiệu
stop kịp thời).

## Result (Kết quả) — số đo thật, kèm giải thích trung thực về tính flaky

Trong lần chạy local hiện tại (bằng `POST /api/step4/buggy/stop-and-wait` và
`POST /api/step4/fixed/stop-and-wait`), cả 2 phiên bản đều ghi nhận **0/12 round thất bại**:

```json
{"mode": "buggy", "rounds": 12, "failures": 0, "maxIterations": ..., "deadlineMillis": 80}
{"mode": "fixed", "rounds": 12, "failures": 0, "maxIterations": ..., "deadlineMillis": 80}
```

**Điều này KHÔNG có nghĩa là bug không tồn tại ở bản buggy** — đây là điểm quan trọng nhất cần
hiểu đúng, và là lý do phải nói rõ ràng thay vì che giấu kết quả "không như mong đợi":

- Bug visibility về bản chất là **flaky theo định nghĩa** (xem mục 0): nó phụ thuộc vào việc JIT
  compiler CÓ quyết định tối ưu hóa việc đọc field `running` trong vòng lặp hay không, điều này
  lại phụ thuộc vào JVM version, cờ cấu hình JIT, kiến trúc CPU, và mức độ "nóng" (số lần lặp) của
  vòng lặp tại thời điểm đo. Trên máy/JVM cụ thể được dùng để test, trong khung thời gian ngắn của
  demo (120ms warm-up), JIT có thể CHƯA kịp áp dụng tối ưu hóa gây ra bug này (tức là chưa kịp
  cache giá trị `running` vào thanh ghi thay vì đọc lại từ bộ nhớ chính mỗi vòng lặp).
- Khi bug THỰC SỰ lộ ra, cách đo lường trong code (`failures`, `maxIterations`) đã được viết sẵn
  để phát hiện: `failures` sẽ > 0 (worker không dừng trong 80ms), và `maxIterations` sẽ tăng vọt
  bất thường so với các round dừng đúng hạn (vì worker vẫn chạy thêm rất nhiều vòng lặp thừa sau
  khi lẽ ra phải dừng).
- **Bài học sư phạm quan trọng hơn con số 0/12**: một kết quả benchmark "không thấy khác biệt"
  KHÔNG đồng nghĩa với "code buggy thực ra vẫn an toàn". Phải phân biệt rõ "chưa quan sát được bug
  trong N lần thử" với "đã chứng minh được không có bug" — đây là 2 phát biểu hoàn toàn khác nhau
  về mặt logic, và là một cạm bẫy tư duy phổ biến khi làm việc với concurrency bug nói chung.

## Trade-off (Những điều phải đánh đổi)

1. **`volatile` chỉ giải quyết VISIBILITY, hoàn toàn không giải quyết ATOMICITY — đây là giới hạn
   quan trọng nhất cần nhớ.** Ví dụ dễ gây nhầm lẫn: nếu đổi bài toán từ "1 cờ boolean bật/tắt"
   sang "1 biến đếm cần tăng dần" (`count++`), thêm `volatile` vào biến đó KHÔNG đủ để đúng:

   ```java
   private volatile int count = 0;
   public void increment() {
       count++; // VẪN LÀ đọc -> cộng -> ghi, 3 bước riêng biệt — volatile không gộp chúng thành 1 thao tác atomic
   }
   ```

   `volatile` đảm bảo mọi thread đều ĐỌC ĐÚNG giá trị mới nhất trước khi thực hiện `count++`,
   nhưng không ngăn được việc 2 thread cùng đọc giá trị `5`, cùng cộng thành `6`, rồi cùng ghi `6`
   — mất đi 1 lần tăng, y hệt bug ở Step 3. Đây là lý do Step 3 phải dùng `synchronized` hoặc
   `AtomicInteger` (đảm bảo CẢ visibility LẪN atomicity trong 1 API) chứ không thể chỉ thêm
   `volatile` cho bài toán đếm.
2. **`volatile` chỉ phù hợp cho pattern "1 field, đọc/ghi độc lập, không phụ thuộc giá trị cũ"** —
   ví dụ điển hình: cờ bật/tắt (`running`, `shutdownRequested`), hoặc "publish 1 tham chiếu object
   đã khởi tạo xong 1 lần rồi không đổi nữa" (safe publication pattern). Nếu logic cần "đọc giá
   trị cũ để quyết định giá trị mới" (read-modify-write), `volatile` không đủ.
3. **Cảm giác an toàn giả (false sense of security).** Vì cú pháp thêm `volatile` rất đơn giản
   (chỉ 1 từ khóa), người mới dễ nghĩ "cứ thêm volatile vào là hết lo về concurrency" và áp dụng
   tràn lan cho mọi biến shared — kể cả những trường hợp cần atomicity thực sự. Hiểu đúng phạm vi
   áp dụng của `volatile` quan trọng hơn việc chỉ biết cú pháp.
4. **Chi phí hiệu năng nhỏ nhưng không phải 0.** Mỗi lần đọc/ghi field `volatile` đều bắt buộc
   đồng bộ với bộ nhớ chính (không được tối ưu hóa bằng cache CPU/thanh ghi như field thường) —
   chi phí này thường không đáng kể cho 1 cờ boolean ít khi đổi, nhưng nếu lạm dụng `volatile`
   cho những field được đọc/ghi trong vòng lặp cực nóng (hàng triệu lần/giây), chi phí đồng bộ bộ
   nhớ có thể cộng dồn thành đáng kể — cần cân nhắc so với lợi ích correctness mang lại.
5. **Kết luận của Step 4**: đây là ví dụ điển hình của một giải pháp "nhỏ, đơn giản, rẻ" nhưng chỉ
   đúng trong ĐÚNG phạm vi nó được thiết kế cho. Bài học không phải là "volatile tốt" hay
   "volatile không đủ tốt", mà là phải hiểu chính xác NÓ GIẢI QUYẾT VẤN ĐỀ GÌ (visibility) và
   KHÔNG giải quyết vấn đề gì (atomicity) trước khi áp dụng.