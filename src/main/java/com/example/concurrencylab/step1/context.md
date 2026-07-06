# Context Step 1 — Chạy song song để giảm latency

> File này giải thích Step 1 theo mô hình STAR (Situation - Task - Action - Result), viết chi
> tiết và không cắt xén, để người mới học có thể hiểu trọn vẹn mà không cần đọc thêm tài liệu nào
> khác trước. Code thật nằm ở `Step1Controller.java` trong cùng thư mục.

## 0. Khái niệm nền tảng cần biết trước (đọc trước khi vào Situation)

Trước khi đọc câu chuyện, cần thống nhất vài khái niệm cơ bản, vì Step 1 là bước đầu tiên của cả
chuỗi 22 step và không nên giả định người đọc đã biết sẵn:

- **Thread là gì?** Một chương trình Java khi chạy sẽ có ít nhất 1 "luồng thực thi" (thread) —
  đó là 1 dòng lệnh được CPU thực thi tuần tự từng câu một. Một chương trình có thể tạo thêm
  nhiều thread khác để nhiều đoạn code chạy ĐỒNG THỜI (không phải lần lượt). Mỗi thread có
  "ngăn xếp" (stack) riêng để lưu các biến cục bộ, nhưng TẤT CẢ các thread trong cùng 1 JVM đều
  dùng chung 1 vùng nhớ heap — đây là lý do "shared mutable state" (dữ liệu chia sẻ có thể bị
  sửa) trở thành vấn đề trong các step sau (Step 3, 4, 6...).
- **`Thread` (class) và `Runnable` (interface) khác nhau thế nào?** `Runnable` chỉ là một "hợp
  đồng" mô tả "đây là công việc cần làm" (có đúng 1 phương thức `run()`, không nhận tham số,
  không trả về giá trị). Tự bản thân 1 `Runnable` KHÔNG chạy trên thread riêng — nó chỉ là dữ
  liệu mô tả công việc. `Thread` mới là đối tượng đại diện cho 1 luồng thực thi thật sự của hệ
  điều hành (OS thread). Khi gọi `new Thread(runnable).start()`, JVM yêu cầu hệ điều hành cấp
  một OS thread mới, rồi thread đó sẽ chạy đoạn code trong `run()` của `Runnable`.
- **`start()` khác `run()` thế nào?** Đây là lỗi rất phổ biến với người mới: gọi trực tiếp
  `thread.run()` KHÔNG tạo thread mới — nó chỉ gọi phương thức `run()` như một method bình
  thường, chạy ngay trên thread hiện tại (tuần tự, không có gì thay đổi). Chỉ có `thread.start()`
  mới thực sự yêu cầu hệ điều hành tạo 1 OS thread mới và chạy `run()` trên thread đó.
- **`join()` là gì?** Khi thread A gọi `threadB.join()`, thread A sẽ DỪNG LẠI (block) và chờ cho
  đến khi threadB chạy xong hoàn toàn thì mới được tiếp tục chạy tiếp câu lệnh phía sau
  `join()`. Đây là cách đơn giản nhất để "đồng bộ hóa" theo kiểu chờ đợi: "tôi cần kết quả của
  anh xong rồi tôi mới làm tiếp".
- **Thread có những trạng thái (state) nào trong suốt vòng đời của nó?** Đây là khái niệm nền
  tảng rất dễ bị bỏ sót nếu chỉ đọc code mà không hiểu bên dưới JVM đang thực sự làm gì. Java biểu
  diễn vòng đời của 1 thread bằng đúng 6 giá trị trong enum `Thread.State` — không hơn không kém:

  | Trạng thái | Ý nghĩa |
  | --- | --- |
  | `NEW` | Đã `new Thread(...)` nhưng CHƯA gọi `.start()` — object tồn tại trong bộ nhớ nhưng chưa thực sự chạy dòng code nào |
  | `RUNNABLE` | Đã `.start()`; đang thực thi HOẶC đang xếp hàng chờ được cấp CPU (JVM gộp chung 2 trường hợp này thành 1 trạng thái — "ai chạy trước" là việc của OS scheduler) |
  | `BLOCKED` | Đang chờ giành 1 monitor lock (`synchronized`) mà thread khác đang giữ — CHƯA xuất hiện ở Step 1 này (không có `synchronized` nào cả), sẽ thấy thật từ Step 3 |
  | `WAITING` | Chờ VÔ THỜI HẠN vì gọi `wait()`/`join()` không tham số/`LockSupport.park()` — phải có thread khác đánh thức mới tỉnh lại |
  | `TIMED_WAITING` | Giống `WAITING` nhưng có giới hạn thời gian: `sleep(ms)`, `wait(ms)`, `join(ms)` — tự tỉnh khi hết giờ dù không ai đánh thức |
  | `TERMINATED` | `run()` đã chạy xong (bình thường hoặc vì exception), vĩnh viễn — gọi lại `.start()` sẽ ném `IllegalThreadStateException` |

  Chiếu đúng vào code thật ở mục Action bên dưới: `inventoryThread` bắt đầu ở trạng thái `NEW`
  (ngay tại dòng `new Thread(OrderWork::reserveInventory, "inventory-worker")`), rồi chuyển sang
  `RUNNABLE` ngay khi gọi `inventoryThread.start()`. Điểm dễ hiểu NHẦM nhất khi mới học: dòng
  `inventoryThread.join()` KHÔNG đổi trạng thái của `inventoryThread` — nó đổi trạng thái của
  thread ĐANG GỌI `join()` (ở đây là Tomcat worker thread đang xử lý request `POST /orders`),
  đưa chính thread đó vào `WAITING`, chờ tới khi `inventoryThread` chạy xong `reserveInventory()`
  và tự chuyển sang `TERMINATED` thì Tomcat worker thread mới thoát `WAITING` và chạy tiếp dòng kế
  tiếp (`paymentThread.join()`).

  Muốn tự mắt thấy vòng đời này thay vì chỉ đọc lý thuyết, có thể tạm thêm
  `System.out.println(inventoryThread.getState())` ngay trước và ngay sau mỗi dòng
  `new Thread(...)` / `.start()` / `.join()` ở mục Action để in ra console. Ở quy mô production,
  thay vì gọi `getState()` thủ công cho từng thread, người ta lấy TOÀN BỘ thread dump 1 lần
  (`jstack <pid>`, hoặc `Thread.getAllStackTraces()` trong code) để xem trạng thái của MỌI thread
  trong JVM cùng lúc — mỗi thread trong thread dump in kèm đúng tên trạng thái này, ví dụ dòng
  `java.lang.Thread.State: BLOCKED (on object monitor)`. Công cụ này sẽ hữu ích nhất khi chẩn đoán
  deadlock ở Step 6.

  Lưu ý quan trọng: đừng biến `getState()` thành công cụ điều khiển logic (ví dụ đừng thay
  `join()` bằng vòng lặp kiểm tra `while (getState() != Thread.State.TERMINATED) {}`) — trạng thái
  đọc được chỉ là 1 ảnh chụp tức thời (snapshot), có thể đã đổi ngay sau khi đọc xong, và cách làm
  đó còn tốn CPU vô ích kiểu busy-wait (xem Step 5). `getState()` chỉ nên dùng để QUAN SÁT/DEBUG,
  không nên dùng để thay thế API đồng bộ hóa có sẵn như `join()`.

- **Vì sao có thể chạy song song mà không sợ sai?** Điều kiện BẮT BUỘC để chạy song song an toàn
  là các tác vụ phải ĐỘC LẬP VỀ DỮ LIỆU — không có tác vụ nào đọc/ghi vào cùng 1 biến/field mà
  tác vụ khác cũng đang đọc/ghi. Nếu vi phạm điều này, chạy song song sẽ gây ra "race condition"
  (Step 3 sẽ đi sâu vào vấn đề này). Ở Step 1, đây chưa phải vấn đề vì 3 tác vụ đầu hoàn toàn
  không đụng chạm dữ liệu của nhau.

## Situation (Tình huống)

Hãy tưởng tượng bạn đang là backend developer của một hệ thống thương mại điện tử, phụ trách API `POST /orders` để xử lý
đơn hàng. Nghiệp vụ yêu cầu mỗi đơn hàng khi được đặt phải trải qua đúng 4 bước, theo thứ tự viết
trong code hiện tại:

1. `reserveInventory()` — trừ tồn kho (giả lập gọi tới 1 service/DB khác, mất ~1 giây).
2. `chargePayment()` — trừ tiền qua cổng thanh toán (gọi API bên ngoài, mất ~1 giây).
3. `fraudCheck()` — kiểm tra gian lận (gọi 1 service chấm điểm rủi ro, mất ~1 giây).
4. `sendEmail()` — gửi email xác nhận đơn hàng (gọi SMTP server, mất ~1 giây).

Code ban đầu (bản BUGGY — chữ "buggy" ở đây không có nghĩa là crash hay sai dữ liệu, mà là "chưa
tối ưu", xem phần phân loại bên dưới) viết 4 bước này tuần tự, y hệt như đọc 1 tờ checklist từ
trên xuống dưới:

```java
OrderWork.reserveInventory(); // chờ ~1s
OrderWork.chargePayment();    // chờ ~1s
OrderWork.fraudCheck();       // chờ ~1s
OrderWork.sendEmail();        // chờ ~1s
// Tổng: ~4 giây cho MỖI đơn hàng
```

Khi hệ thống có ít traffic (vài đơn hàng/phút), không ai nhận ra vấn đề gì — mỗi request chỉ mất
4 giây, người dùng đợi hơi lâu nhưng vẫn dùng được. Vấn đề chỉ lộ rõ khi có một đợt cao điểm: giả
sử một chiến dịch khuyến mãi làm 320 đơn hàng đổ về gần như cùng lúc, qua 40 kết nối HTTP đồng
thời (tương ứng mỗi kết nối phải xử lý tuần tự 320/40 = 8 đơn hàng). Vì mỗi đơn hàng tốn 4 giây,
và mỗi kết nối phải xử lý 8 đơn hàng nối tiếp nhau, tổng thời gian để xử lý HẾT batch 320 đơn
hàng này rơi vào khoảng 8 × 4s = 32 giây — đo thực tế được **32,3 giây** (xem mục Result). Trong
khi đó, 3 trong 4 bước xử lý (trừ kho, thanh toán, kiểm tra gian lận) hoàn toàn KHÔNG đọc/ghi
chung dữ liệu với nhau — chúng chỉ đang xếp hàng chờ nhau một cách không cần thiết.

## Task (Nhiệm vụ)

Mục tiêu: giảm tổng thời gian xử lý batch order, mà KHÔNG được đổi logic nghiệp vụ (vẫn phải
trừ kho, thu tiền, check gian lận, gửi email — đủ cả 4 bước, đúng thứ tự phụ thuộc nếu có).

Việc đầu tiên cần làm không phải là "viết code song song ngay", mà là XÁC ĐỊNH xem bước nào thực
sự độc lập với bước nào. Nhìn vào 4 bước:

- `reserveInventory()`, `chargePayment()`, `fraudCheck()`: cả 3 đều chỉ cần `orderId`/thông tin
  đơn hàng đầu vào, không đọc kết quả của nhau, không ghi vào cùng 1 biến chung nào. Ba bước này
  ĐỘC LẬP — có thể chạy song song an toàn.
- `sendEmail()`: về mặt nghiệp vụ, nên gửi email SAU KHI đã biết chắc đơn hàng được xử lý xong (dù
  demo ở đây đơn giản hóa, không thực sự kiểm tra kết quả 3 bước trước) — nên bước này vẫn chạy
  sau cùng, tuần tự.

Nói cách khác: nhiệm vụ ở đây là bài tập nhận diện "data independence" (tính độc lập dữ liệu),
không phải chỉ đơn thuần là "thêm thread cho nhanh".

## Action (Hành động)

**Phiên bản buggy** (giữ nguyên, dùng làm baseline so sánh): như mô tả ở Situation, 4 bước chạy
tuần tự trong 1 request, tổng ~4 giây/request, toàn bộ thời gian này giữ 1 Tomcat worker thread.

**Phiên bản fixed**: tạo 3 đối tượng `Thread` riêng biệt, mỗi đối tượng bọc 1 trong 3 tác vụ đầu,
`start()` cả 3 gần như cùng lúc, rồi `join()` cả 3 để chờ chúng chạy xong trước khi gọi
`sendEmail()`:

```java
Thread inventoryThread = new Thread(OrderWork::reserveInventory, "inventory-worker");
Thread paymentThread = new Thread(OrderWork::chargePayment, "payment-worker");
Thread fraudCheckThread = new Thread(OrderWork::fraudCheck, "fraud-check-worker");

inventoryThread.start();   // yêu cầu OS tạo 1 thread mới, bắt đầu chạy reserveInventory() NGAY
paymentThread.start();     // yêu cầu OS tạo 1 thread khác, chạy chargePayment() NGAY, không chờ inventoryThread
fraudCheckThread.start();  // tương tự, chạy fraudCheck() NGAY

// join(): Tomcat worker thread hiện tại DỪNG LẠI ở đây, chờ từng thread con chạy xong
inventoryThread.join();
paymentThread.join();
fraudCheckThread.join();
// Tới đây, CẢ 3 thread con chắc chắn đã chạy xong (join trả về nghĩa là thread đó đã kết thúc)

OrderWork.sendEmail(); // chạy tuần tự, SAU KHI cả 3 bước trên đã xong
```

Vì cả 3 thread `start()` gần như cùng lúc và mỗi tác vụ tốn ~1 giây, thời gian chờ thực tế cho cả
3 xong không phải là 1+1+1=3 giây, mà chỉ ~1 giây (thời gian của tác vụ CHẬM NHẤT trong 3 tác vụ,
vì chúng chạy song song chứ không xếp hàng). Tổng thời gian mỗi request giờ còn: ~1 giây (3 tác
vụ song song) + ~1 giây (`sendEmail` tuần tự) = ~2 giây/request — giảm một nửa so với ~4
giây/request ban đầu.

**Cách đo lường (methodology)**: script `simulator/step1.js` dùng thư viện `autocannon` ở "amount
mode" (không phải "duration mode") — nghĩa là thay vì bắn tải trong N giây rồi đo throughput,
script yêu cầu autocannon gửi CHÍNH XÁC 320 request qua 40 connection, rồi đo TOÀN BỘ thời gian
(wall-clock) để hoàn thành hết 320 request đó. Cách đo này cho ra 1 con số tuyệt đối, dễ hiểu và
dễ so sánh trực tiếp ("xử lý xong 320 đơn hàng, buggy mất bao lâu, fixed mất bao lâu") hơn là chỉ
so sánh % chênh lệch latency trung bình.

## Result (Kết quả) — số đo thật, đã verify

- **Trước khi fix (buggy)**: xử lý 320 order qua 40 connection đồng thời mất tổng cộng khoảng
  **32,3 giây** (mỗi connection xử lý tuần tự 8 order × ~4s/order ≈ 32s, khớp với lý thuyết).
- **Sau khi fix**: cùng 320 order, cùng 40 connection, tổng thời gian giảm còn khoảng **17,1
  giây** (mỗi connection xử lý 8 order × ~2s/order ≈ 16s, số đo thực tế 17,1s vì có thêm overhead
  của việc tạo/join thread và network/Tomcat).
- **Tốc độ cải thiện**: 32,3 / 17,1 ≈ **1,9 lần** — rất gần với kỳ vọng lý thuyết là 2 lần (vì
  4 giây/request giảm còn 2 giây/request). Chênh lệch nhỏ (1,9x thay vì đúng 2,0x) đến từ chi phí
  tạo 3 thread mới + join + overhead HTTP/Tomcat cho mỗi request, không phải sai số đo.
- Số liệu phụ (ghi trong response của mỗi request qua field `peakInFlight`): cho biết số request
  đang xử lý đồng thời tại một thời điểm — dùng để xác nhận rằng nhiều request THẬT SỰ đang chạy
  song song với nhau ở tầng Tomcat, chứ không chỉ nội bộ 1 request có 3 thread con.

## Trade-off (Những điều phải đánh đổi — không có giải pháp nào "miễn phí")

Đây là phần quan trọng nhất để hiểu đúng bản chất concurrency: giải pháp Step 1 KHÔNG PHẢI là
"nâng cấp hoàn hảo không đánh đổi gì". Nó giải quyết được vấn đề latency, nhưng đổi lại phát sinh
những vấn đề khác — và các vấn đề này chính là động lực cho Step 2 trở đi:

1. **Tăng số lượng OS thread cần tạo, không kiểm soát được trần (giới hạn) — đây là hạt giống
   của bug ở Step 2.** Mỗi request tới endpoint fixed sẽ tạo THÊM 3 thread mới (`new Thread(...)`
   3 lần). Nếu 1 request tạo 3 thread thì bình thường, nhưng nếu có 100 request đồng thời, JVM
   phải tạo NGAY LẬP TỨC 300 OS thread mới — không có giới hạn (trần) nào cả. Mỗi OS thread tốn
   khoảng 1MB bộ nhớ stack mặc định (tùy JVM/OS) và có chi phí thật cho hệ điều hành để tạo/hủy.
   Ở Step 1, với tải benchmark 40 connection, con số này chưa đủ lớn để gây sự cố — nhưng đây
   chính xác là vấn đề được phơi bày rõ ràng và đo đạc kỹ ở Step 2 (thread tăng từ baseline ~22
   lên tới hơn 200 khi tải cao, có nguy cơ `OutOfMemoryError: unable to create native thread`).
2. **Chi phí tạo thread và context-switch không phải bằng 0.** Tạo 1 `Thread` mới trong Java tốn
   thời gian (yêu cầu OS cấp phát tài nguyên) và khi có nhiều thread cùng chạy, CPU phải liên tục
   chuyển đổi ngữ cảnh (context switch) giữa các thread — việc này cũng tốn thời gian CPU thật.
   Với tác vụ CHỈ tốn vài mili-giây (ví dụ 1 phép tính nhỏ), tạo hẳn 1 thread mới cho nó có thể
   khiến tổng thời gian THỰC RA CHẬM HƠN so với chạy tuần tự luôn — vì overhead tạo thread lớn
   hơn cả thời gian tiết kiệm được. Step 1 "thắng" vì mỗi tác vụ tốn tới ~1 giây (I/O-bound thật
   sự) — lợi ích chạy song song lớn hơn rất nhiều so với overhead tạo thread (thường chỉ vài phần
   nghìn giây). Bài học: chỉ nên cân nhắc chạy song song khi tác vụ đủ "nặng" để bù lại chi phí
   tạo thread.
3. **Song song hóa chỉ an toàn khi dữ liệu thực sự độc lập — nếu vi phạm, kết quả sẽ SAI chứ
   không chỉ chậm.** Nếu sau này có ai đó "tiện tay" sửa `reserveInventory()` và `chargePayment()`
   để cùng ghi vào 1 biến đếm chung (ví dụ đếm tổng số item đã xử lý), việc chạy song song sẽ biến
   thành race condition — đúng chủ đề của Step 3. Nghĩa là: quyết định "cái gì chạy song song
   được" không phải là quyết định một lần rồi thôi, mà phải xét lại mỗi khi logic nghiệp vụ bên
   trong các tác vụ đó thay đổi.
4. **Code phức tạp hơn và khó đọc hơn một chút.** Bản tuần tự chỉ có 4 dòng gọi hàm liên tiếp,
   rất dễ đọc và debug (biết chắc thứ tự thực thi). Bản song song cần thêm code tạo Thread, đặt
   tên thread, gọi `start()`/`join()` đúng thứ tự, và xử lý `InterruptedException` từ `join()`.
   Nếu ai đó quên gọi `join()` cho 1 trong 3 thread, `sendEmail()` có thể chạy trước khi
   `chargePayment()` xong — một lớp bug mới hoàn toàn không tồn tại ở bản tuần tự.
5. **Không tái sử dụng được thread.** Mỗi request tạo thread MỚI rồi sau khi tác vụ xong, thread
   đó bị hủy luôn (không dùng lại được cho request tiếp theo). Đây chính là lý do Step 2 giới
   thiệu `ExecutorService` — một cách quản lý pool thread có thể TÁI SỬ DỤNG, thay vì tạo mới/hủy
   liên tục.

**Kết luận của Step 1**: "chạy song song" không phải lúc nào cũng là quyết định đúng mặc định.
Nó chỉ đáng làm khi (a) các tác vụ độc lập về dữ liệu, và (b) mỗi tác vụ đủ "nặng" (thường là
I/O-bound, chờ mạng/DB) để lợi ích song song lớn hơn chi phí tạo thread. Vấn đề "vậy nếu có 1000
request cùng lúc, tạo tới 3000 thread thì sao?" chính là câu hỏi mở ra Step 2.