# AGENTS.md — concurrency-lab

> Repo học Java concurrency theo lộ trình `../plan.md` (8 phase, 22 step). Mỗi step mô phỏng
> 1 cặp endpoint buggy/fixed trong Spring Boot app + simulator Node.js để kiểm chứng.
> Đọc file này TRƯỚC KHI code bất kỳ step mới nào (Step 4 trở đi).

## Tài liệu liên quan (đọc theo thứ tự)

1. `../plan.md` — lộ trình học đầy đủ, có khối `>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG <<<` cho
   từng step (giải thích step đó học gì, thuộc loại nào, giúp ích gì).
2. `PROGRESS.md` — trạng thái implement hiện tại theo từng phase/step, số liệu verified thực tế.
3. `README.md` — hướng dẫn chạy app, monitoring stack (Podman + Prometheus + Grafana), simulator.
4. File này (`AGENTS.md`) — RULE bắt buộc khi implement step mới.

---

## QUY TẮC 0 (QUAN TRỌNG NHẤT): Phân loại step TRƯỚC KHI code

Không phải mọi step đều là "bug cần chứng minh bằng stress test". Trước khi viết bất kỳ dòng
code nào cho 1 step, phải xác định step đó thuộc loại nào (xem bảng phân loại đầu `../plan.md`
và khối mục tiêu của step đó):

| Loại | Ý nghĩa | Cách code minh chứng | KHÔNG được làm |
|---|---|---|---|
| 🔴 **BUG THẬT** | Code cũ cho kết quả SAI, CRASH, hoặc TREO vĩnh viễn | Viết buggy/fixed endpoint + simulator STRESS TEST (bắn tải đồng thời) để tái hiện lỗi thật, in ra `=== VERDICT ===` rõ ràng | Đừng chỉ nói suông "có thể sai" mà không có bằng chứng số liệu |
| 🟡 **HIỆU NĂNG / TRADE-OFF** | Cả 2 cách đều ĐÚNG, chỉ khác tốc độ/khả năng scale/độ phức tạp | Viết buggy/fixed endpoint + simulator BENCHMARK (đo thời gian/throughput) | Đừng gọi bản chậm hơn là "bug" hay "sai" trong log/comment/README |
| 🟢 **CHẤT LƯỢNG CODE / ENABLER** | Không có gì sai để chứng minh bằng runtime - giá trị là code ngắn hơn, ít rủi ro viết sai hơn | So sánh SỐ DÒNG CODE / độ phức tạp giữa "không dùng" và "có dùng" (code ví dụ + comment), KHÔNG BẮT BUỘC phải có simulator | Đừng cố ép "stress test tìm bug" cho thứ vốn dĩ luôn đúng (lãng phí công sức, dễ gây hiểu lầm) |

Step có thể thuộc nhiều loại cùng lúc (ví dụ Step 10, 14, 16) — khi đó code cả 2 phần minh
chứng tương ứng.

---

## QUY TẮC 1: Cách ly resource giữa các step (bắt buộc)

Mỗi lần chạy app CHỈ ĐƯỢC 1 step active - bean/thread pool của step khác KHÔNG được Spring tạo
ra, tránh chiếm tài nguyên hoặc gây nhiễu số liệu đo đạc giữa các step.

Cách làm (đã áp dụng cho Step 1-3, PHẢI lặp lại y hệt cho mọi step mới):

1. Tạo `src/main/resources/application-stepN.yml`:
   ```yaml
   # Profile "stepN" - CHỈ bật Step N.
   # Chạy: java -jar app.jar --spring.profiles.active=stepN
   lab:
     step1: { enabled: false }
     step2: { enabled: false }
     stepN: { enabled: true }   # chỉ dòng của step hiện tại là true
   ```
2. Gắn `@ConditionalOnProperty` lên MỌI `@RestController` và `@Configuration` của step đó:
   ```java
   @RestController
   @RequestMapping("/api/stepN")
   @ConditionalOnProperty(prefix = "lab.stepN", name = "enabled", havingValue = "true")
   public class StepNController { ... }
   ```
3. Thêm flag mặc định `lab.stepN.enabled: false` vào `application.yml` gốc (tránh lỗi property
   không tồn tại khi Spring so sánh giữa các profile).
4. `docker-compose.yml` chọn profile qua biến môi trường `LAB_STEP_PROFILE` (đã có sẵn cơ chế,
   không cần sửa file này khi thêm step mới - chỉ cần set
   `$env:LAB_STEP_PROFILE="stepN"` trước khi `podman-compose up -d --build`).

**Verify bắt buộc trước khi coi step hoàn thành**: chạy `java -jar target\concurrency-lab-1.0.0.jar --spring.profiles.active=stepN` local (không qua container), curl vào đúng endpoint của step đó (phải 200) VÀ curl vào endpoint của step khác (phải 404). Xem README.md phần "Chạy CHỈ 1 step tại 1 thời điểm" để có ví dụ đầy đủ.

---

## QUY TẮC 2: Ngôn ngữ — tiếng Việt cho mọi comment/giải thích

- Toàn bộ docstring class/method, comment giải thích logic PHẢI viết bằng tiếng Việt (Java lẫn
  JavaScript). Không để sót comment tiếng Anh trừ tên biến/method/từ khóa kỹ thuật.
- Mỗi dòng code có logic không hiển nhiên (không phải getter/setter đơn giản) nên có 1 comment
  ngắn giải thích NGAY TRÊN hoặc CUỐI dòng đó — không chỉ dừng ở docstring class/method.
- Mỗi Controller PHẢI có docstring theo mẫu:
  ```java
  /**
   * STEP N - plan.md: "<tên step>".
   *
   * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
   * Loại: <🔴/🟡/🟢 + tên loại>. <1-2 câu giải thích vì sao thuộc loại này>.
   * Học được gì: <1-2 câu>.
   * Giúp ích gì: <1-2 câu, liên hệ thực tế>.
   *
   * BUGGY: <mô tả ngắn>.
   * FIXED: <mô tả ngắn>.
   *
   * @ConditionalOnProperty: <giải thích cơ chế bật/tắt qua profile>.
   */
  ```

---

## QUY TẮC 3: Cấu trúc code mỗi step

```
src/main/java/com/example/concurrencylab/stepN/
├── StepNController.java      # 2 endpoint: /api/stepN/buggy/... và /api/stepN/fixed/...
├── StepNConfig.java           # (chỉ nếu cần bean riêng, ví dụ ExecutorService - xem Step2Config)
└── <DomainClass>.java         # (chỉ nếu cần, ví dụ UnsafeCounter/SafeCounter của Step3)
```

- Endpoint pattern cố định: `POST /api/stepN/buggy/<action>` và `POST /api/stepN/fixed/<action>`.
- Tái sử dụng `com.example.concurrencylab.common.OrderWork` (giả lập tác vụ tốn 1s) và `OrderResponse` khi
  hợp lý, tránh tạo lại logic giả lập trùng lặp.
- Method dùng cho benchmark nên trả về `OrderResponse` (có `elapsedMillis`, `handledByThread`)
  để simulator/Grafana có dữ liệu quan sát.

---

## QUY TẮC 4: Simulator (Node.js + autocannon)

- Mỗi step có 1 file `simulator/stepN.js` riêng, thêm script tương ứng vào `simulator/package.json`
  (`"stepN": "node stepN.js"`).
- BẮT BUỘC gọi `assertEndpointExists()` (từ `./common`) ngay đầu `main()` để báo lỗi rõ ràng nếu
  app đang chạy sai profile, thay vì để non2xx khó hiểu.
- Loại 🔴 (bug thật): dùng `autocannon` với `amount` (số request chính xác) hoặc `duration`
  (thời gian chạy), in bảng `=== VERDICT ===` ở cuối kết luận rõ "BUG CONFIRMED" / "FIX VERIFIED"
  kèm số liệu cụ thể.
- Loại 🟡 (hiệu năng): đo bằng benchmark (thời gian xử lý batch, throughput), verdict dùng từ
  ngữ trung lập ("nhanh hơn X lần"), KHÔNG dùng từ "bug"/"lỗi" cho bản chậm hơn.
- Loại 🟢 (chất lượng code): KHÔNG bắt buộc phải có simulator riêng. Nếu có, chỉ nên minh họa
  chênh lệch số dòng code hoặc độ phức tạp, không cần bắn tải.
- Luôn có timeout an toàn cho mọi `fetch()` trong simulator (`AbortSignal.timeout(...)`) để
  tránh script treo vô hạn nếu app đang quá tải hoặc không phản hồi.

---

## QUY TẮC 5: Môi trường & công cụ (đã chốt, không đổi trừ khi có lý do)

- **Java 21** bắt buộc (`C:\Users\minh.nguyenq3\.jdks\ms-21.0.6` nếu `java -version` mặc định
  không phải 21) — cần cho Virtual Thread/Structured Concurrency ở Phase 7.
- Dùng Maven Central mặc định. Nếu môi trường mạng chặn Maven Central, cấu hình mirror/proxy
  trong Maven `settings.xml`; không hard-code repository nội bộ vào lab.
- **Podman** (không phải Docker Desktop) để chạy Prometheus + Grafana + app qua
  `podman-compose` (`pip install podman-compose` nếu máy chưa có, thêm
  `C:\Users\minh.nguyenq3\AppData\Roaming\Python\Python312\Scripts` vào PATH).
- **App PHẢI chạy trong container** (không chạy `java -jar` trực tiếp trên host rồi để
  Prometheus scrape qua `host.containers.internal`) — rootless Podman machine trên Windows/WSL
  không route được ra Windows host qua network riêng của compose, đã verify và xác nhận bug môi
  trường này, containerize app là cách né triệt để.
- **Node.js + autocannon** (không phải k6) cho simulator — chọn vì máy đã có sẵn Node.js, chạy
  thuần JS không cần cài thêm binary ngoài.

---

## QUY TRÌNH BẮT BUỘC khi thêm 1 step mới

1. Đọc khối `>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG <<<` của step đó trong `../plan.md`, xác định
   phân loại 🔴/🟡/🟢.
2. Code `StepNController` (+ `StepNConfig`/domain class nếu cần) theo QUY TẮC 2, 3.
3. Tạo `application-stepN.yml` + cập nhật `application.yml` gốc theo QUY TẮC 1.
4. `mvn clean package -DskipTests` → chạy local với `--spring.profiles.active=stepN` → verify
   endpoint đúng (200) và endpoint step khác (404).
5. Viết `simulator/stepN.js` theo QUY TẮC 4, thêm script vào `package.json`.
6. Rebuild container: `mvn clean package -DskipTests` rồi
   `$env:LAB_STEP_PROFILE="stepN"; podman-compose -f docker-compose.yml up -d --build`.
7. Chạy simulator thật, xác nhận số liệu ĐÚNG NHƯ KỲ VỌNG của loại 🔴/🟡/🟢 (không ghi "done" nếu
   chưa chạy thật và thấy số liệu hợp lý — bài học từ Step 2: giả định lý thuyết có thể sai
   lệch so với thực tế đo được, luôn verify bằng số liệu thật).
8. Cập nhật `PROGRESS.md`: đổi trạng thái step thành ✅ Done kèm số liệu verified thực tế và cột
   phân loại.
9. Cập nhật `README.md` phần "Từng step chứng minh điều gì" nếu cần.
