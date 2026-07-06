# Progress — Concurrency Lab Implementation

Theo dõi tiến độ implement simulator cho từng Phase/Step trong `../plan.md` (8 phase, 22 step).
Cập nhật file này mỗi khi có step mới được implement.

**Trước khi code step mới, đọc `AGENTS.md` (cùng thư mục) — chứa toàn bộ quy tắc bắt buộc về
phân loại step, cách ly resource, ngôn ngữ comment, cấu trúc code, và quy trình verify.**

Trạng thái: ✅ Done | 🚧 In progress | ⬜ Not started

## Hạ tầng chung

| Hạng mục | Trạng thái | Ghi chú |
|---|---|---|
| Scaffold Spring Boot project (Java 21, Maven) | ✅ Done | `pom.xml` dùng Maven Central mặc định; nếu môi trường mạng chặn Central thì cấu hình mirror/proxy ngoài repo |
| `common` package (OrderWork, OrderResponse) | ✅ Done | Giả lập việc tốn 1s (reserveInventory/chargePayment/sendEmail) |
| Build & smoke test qua `mvn` + `java -jar` | ✅ Done | Verified tất cả endpoint step1-3 phản hồi đúng |
| Dockerfile (containerize app) | ✅ Done | Cần để cùng network với Prometheus/Grafana qua Podman |
| docker-compose.yml (Podman) | ✅ Done | 3 service: app, prometheus, grafana |
| Prometheus scrape config | ✅ Done | Target `app:8080/actuator/prometheus`, verified `health: up` |
| Grafana datasource + dashboard provisioning | ✅ Done | Dashboard "Concurrency Lab Overview": JVM threads, heap, HTTP rate/latency, Tomcat busy threads, CPU |
| Simulator project (Node.js + autocannon) | ✅ Done | `simulator/package.json`, `common.js` |
| Cách ly bean/resource theo từng step (`@ConditionalOnProperty` + Spring profile) | ✅ Done | `application-step1/2/3.yml` bật đúng 1 flag `lab.stepN.enabled`; mỗi Controller/Config chỉ được Spring tạo khi flag tương ứng bật; verified qua curl: đúng profile → 200, sai profile → 404 |
| Toàn bộ code Java/JS dùng comment tiếng Việt | ✅ Done | Dịch lại docstring/comment tiếng Anh còn sót, thêm comment giải thích từng dòng logic quan trọng |
| README.md | ✅ Done | Hướng dẫn chạy app, monitoring, simulator, và cách chạy CHỈ 1 step tại 1 thời điểm |
| Phân loại mỗi step theo 🔴 Bug thật / 🟡 Hiệu năng / 🟢 Chất lượng code | ✅ Done | Thêm bảng phân loại tổng hợp + khối "MỤC TIÊU HỌC & LOẠI MINH CHỨNG" cho cả 22 step trong `../plan.md`, và đồng bộ vào docstring Step1-3 trong code. Không phải step nào cũng nên stress test - nhiều step chỉ là best practice/code ngắn gọn hơn, không phải đúng/sai |
| AGENTS.md (rule tổng hợp cho mọi step tiếp theo) | ✅ Done | Chốt 5 quy tắc bắt buộc (phân loại step, cách ly resource, ngôn ngữ, cấu trúc code, simulator) + quy trình 9 bước khi thêm step mới |
| PROGRESS.md (file này) | ✅ Done | |

## Phase 1 — Nền tảng thread và shared state

| Step | Nội dung | Phân loại | Code buggy/fixed | Simulator | Trạng thái |
|---|---|---|---|---|---|
| Step 1 | Sequential vs Thread+join | 🟡 Hiệu năng | `Step1Controller` | `simulator/step1.js` | ✅ Done — verified: xử lý batch 320 order, buggy 32.3s vs fixed 17.1s (~1.9x nhanh hơn) |
| Step 2 | Raw Thread vs ExecutorService | 🔴 Bug thật (resource-safety) | `Step2Controller` + `Step2Config` | `simulator/step2.js` | ✅ Done — verified: buggy MAX threads 212 (từ baseline 22, ~9.6x), fixed chỉ 112 (chặn ở pool size); container có `pids_limit=400` + demo `--advanced` để ép OOM crash thật (đã xác nhận log thật ít nhất 1 lần) |
| Step 3 | Race condition vs AtomicInteger | 🔴 Bug thật (correctness) | `UnsafeCounter` (có `Thread.yield()` khuếch đại race), `SafeCounter`, `Step3Controller` | `simulator/step3.js` | ✅ Done — verified: buggy lost=2966/5000 (59.3%), fixed lost=0/5000 |
| Step 4 | volatile / AtomicInteger cho visibility | 🔴 Bug thật nhưng KHÓ TÁI HIỆN ỔN ĐỊNH (flaky, phụ thuộc JIT) - đừng kỳ vọng stress test luôn ra lỗi | `BuggyVisibilityWorker` / `VolatileVisibilityWorker`, `Step4Controller` | `simulator/step4.js` | ✅ Done — verified: profile `step4` hoạt động, endpoint `/api/step4/...` trả 200, simulator chạy được; do tính flaky của visibility bug, môi trường này có thể không tái hiện failure trong mỗi lượt chạy, nhưng fixed vẫn dừng đúng hạn và script sẽ báo rõ khi bug lộ ra |
| Step 5 | wait/notify (MỚI) | 🟢 Chất lượng code/hiệu năng CPU - KHÔNG phải bug, nên đo CPU usage, không nên "stress test tìm lỗi" | `Step5Controller` | `simulator/step5.js` | 🚧 Local simulator verified — buggy spinCount 171,839,724 vs fixed waitCount=1 |
| Step 6 | Deadlock/Livelock/Starvation (MỚI) | 🔴 Bug thật (liveness, tái hiện ổn định được) | `Step6Controller` | `simulator/step6.js` | 🚧 Local simulator verified — BUG CONFIRMED deadlockDetected=true; FIX VERIFIED lock ordering |
| Step 7 | JMM & happens-before (MỚI) | 🟢 Lý thuyết nền tảng - KHÔNG có demo runtime, chỉ giải thích vì sao Step 3/4/6 hoạt động | `Step7Controller` | `simulator/step7.js` | 🚧 Local simulator verified — checklist JMM/safe publication chạy được |

Xem chi tiết lý do phân loại từng step trong `../plan.md` (khối ">>> MỤC TIÊU HỌC & LOẠI MINH
CHỨNG <<<" ngay sau mỗi tiêu đề STEP).

## Phase 2 — Quản lý task và lấy kết quả async

| Step | Nội dung | Trạng thái |
|---|---|---|
| Step 8 | Callable + Future | 🚧 Local simulator verified — Runnable holder vs Callable/Future |
| Step 9 | Executor pitfalls (unbounded queue, rejection policy) (MỚI) | 🚧 Local simulator verified — buggy queuedAfterBurst=118 unbounded; fixed queue 18/20 + rejection/caller-runs |
| Step 10 | BlockingQueue producer-consumer | 🚧 Local simulator verified — BlockingQueue fixed hoàn tất với backpressure; buggy note rõ ArrayList không có thread-safety contract |

## Phase 3 — Lock nâng cao và collection thread-safe

| Step | Nội dung | Trạng thái |
|---|---|---|
| Step 11 | ReentrantLock, ReadWriteLock | 🚧 Local simulator verified — synchronized baseline đúng; ReentrantLock tryLockAcquired=true |
| Step 12 | StampedLock (MỚI) | 🚧 Local simulator verified — synchronized vs optimistic read đều đúng, optimisticReadValid=true |
| Step 13 | ConcurrentHashMap | 🚧 Local simulator verified — BUGGY HashMap lost=16,375/20,000; FIXED ConcurrentHashMap lost=0 |
| Step 14 | ThreadLocal (MỚI) | 🚧 Local simulator verified — static context risk vs ThreadLocal + remove |

## Phase 4 — Coordination giữa nhiều thread

| Step | Nội dung | Trạng thái |
|---|---|---|
| Step 15 | CountDownLatch, Semaphore, CyclicBarrier | 🚧 Local simulator verified — completed=4, Semaphore maxConcurrent=2 |

## Phase 5 — Compose nhiều async flow

| Step | Nội dung | Trạng thái |
|---|---|---|
| Step 16 | CompletableFuture | 🚧 Local simulator verified — buggy 370ms vs fixed 130ms (~2.85x), executor tường minh + timeout APIs |
| Step 17 | ScheduledExecutorService (retry/schedule) | 🚧 Local simulator verified — sleep retry giữ request thread 226ms; scheduled retry chạy được |

## Phase 6 — CPU-heavy và dừng task an toàn

| Step | Nội dung | Trạng thái |
|---|---|---|
| Step 18 | ForkJoinPool / RecursiveTask | 🚧 Local simulator verified — sequential/ForkJoin cùng total=20,000,100,000; parallelism=12 |
| Step 19 | interrupt, timeout, cancellation, shutdown | 🚧 Local simulator verified — cancelRequested=true, executorTerminated=true |

## Phase 7 — Modern Java concurrency

| Step | Nội dung | Trạng thái |
|---|---|---|
| Step 20 | Virtual Thread | 🚧 Local simulator verified — platform fixed pool 854ms vs virtual thread 94ms (~9.09x) |
| Step 21 | Structured Concurrency (MỚI) | 🚧 Local simulator verified — buggy shipmentStillRunning=true; fixed cancelledTasks=2 |
| Step 22 | Spring Boot production (@Async, pool sizing, MDC) | 🚧 Local simulator verified — commonPool traceInAsync=null; fixed custom executor giữ traceId |

## Việc cần làm tiếp theo (gợi ý ưu tiên)

0. **QUY ƯỚC MỚI (bắt buộc cho mọi step tiếp theo)**: trước khi code, xác định rõ step đó thuộc
   loại 🔴 Bug thật / 🟡 Hiệu năng / 🟢 Chất lượng code (xem bảng phân loại đầu `../plan.md`).
   - 🔴 Bug thật → code buggy/fixed + simulator stress test để chứng minh (như Step 1-3).
   - 🟡 Hiệu năng → code buggy/fixed + simulator BENCHMARK (đo thời gian/throughput), nhưng
     KHÔNG gọi bản chậm hơn là "lỗi" trong log/comment.
   - 🟢 Chất lượng code → KHÔNG cần simulator stress test. Thay vào đó minh họa bằng SO SÁNH
     SỐ DÒNG CODE / độ phức tạp giữa 2 cách viết (có thể chỉ cần code ví dụ + comment giải
     thích, không cần bắn tải).
1. Step 4 (volatile/Atomic visibility, 🔴 flaky) — dễ làm tiếp theo, cùng pattern với Step 1-3.
   Nhớ thêm `application-step4.yml` + `@ConditionalOnProperty(prefix = "lab.step4", ...)` theo
   đúng quy ước cách ly resource đã áp dụng cho Step 1-3. LƯU Ý: đừng thiết kế simulator kỳ vọng
   luôn tái hiện được lỗi 100% các lần chạy - đây là bug có tính flaky theo bản chất.
2. Step 9 (Executor pitfalls: OOM do unbounded queue, 🔴) — quan trọng, nên làm sớm vì rất thực tế.
3. Step 10 (BlockingQueue, 🔴+🟢) — cần thêm 1 background worker thread trong Spring bean, không
   chỉ request/response đơn thuần như step 1-3.
4. Step 5 (wait/notify, 🟢) — nên đo % CPU usage (qua process_cpu_usage metric có sẵn trên
   Grafana) để so sánh busy-wait vs wait/notify, KHÔNG nên tìm "lỗi" vì cả 2 đều đúng.
5. Step 6 (deadlock, 🔴) và Step 7 (JMM, 🟢 lý thuyết) cần suy nghĩ thêm cách demo phù hợp qua
   HTTP API (deadlock có thể demo bằng 2 endpoint transfer tiền A→B / B→A gọi đồng thời rồi quan
   sát request bị treo/timeout qua Actuator thread dump; Step 7 có thể không cần simulator, chỉ
   cần tài liệu/code ví dụ giải thích).

## Lịch sử thay đổi

- 2026-07-04: Khởi tạo project, hoàn thành hạ tầng + Step 1, 2, 3 (Phase 1 một phần), verified
  end-to-end qua simulator thật (autocannon) và Grafana dashboard.
- 2026-07-04 (nâng cấp impact): khuếch đại chênh lệch buggy/fixed cho cả 3 step:
  - Step 1: thêm `fraudCheck`, đổi 3→4 tác vụ (buggy tuần tự 4s, fixed song song 2s), simulator
    đổi sang đo tổng wall-clock time xử lý batch 320 order (32.3s vs 17.1s, ~1.9x).
  - Step 2: thêm `pids_limit: 400` vào container, giảm `tomcat.threads.max` xuống 100 để chừa
    headroom; buggy tăng threads ~9.6x (22→212) so với fixed chặn ở 112; thêm demo `--advanced`
    tùy chọn ép OOM crash thật (có rủi ro wedge container, tự động restart qua podman-compose).
  - Step 3: thêm `Thread.yield()` giữa read-write trong `UnsafeCounter` để khuếch đại race
    window, tăng tải lên 5000 request/200 connections; lost updates tăng từ 6% → 59.3%.
  - Tất cả 3 simulator giờ đều in bảng "=== VERDICT ===" rõ ràng ở cuối để dễ đọc kết quả.
- 2026-07-04 (cách ly resource + dịch tiếng Việt):
  - Thêm `application-step1.yml` / `application-step2.yml` / `application-step3.yml` (Spring
    profile riêng cho từng step) + `@ConditionalOnProperty` trên mọi Controller/Config, đảm bảo
    mỗi lần chạy app CHỈ 1 step được đăng ký bean - step khác hoàn toàn không tồn tại trong
    context, tránh chiếm thread pool/resource lẫn nhau. Verified: đúng profile → 200, sai profile
    → 404 cho cả 3 profile.
  - `docker-compose.yml`: thêm biến môi trường `LAB_STEP_PROFILE` (mặc định `step1`) để chọn
    profile khi chạy qua Podman.
  - `simulator/common.js`: thêm `assertEndpointExists()` - kiểm tra nhanh endpoint tồn tại trước
    khi bắn tải thật, báo lỗi rõ ràng nếu app đang chạy sai profile thay vì để non2xx khó hiểu.
  - Dịch toàn bộ comment/docstring tiếng Anh còn sót sang tiếng Việt (Java + JS), thêm comment
    giải thích cho từng dòng logic quan trọng trong tất cả file.
- 2026-07-04 (phân loại step + AGENTS.md):
  - Thêm bảng phân loại tổng hợp (🔴 Bug thật / 🟡 Hiệu năng / 🟢 Chất lượng code) và khối
    ">>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG <<<" cho toàn bộ 22 step trong `../plan.md`, đồng bộ vào
    docstring Step1-3 trong code.
  - Tạo `AGENTS.md` chốt 5 quy tắc bắt buộc (phân loại step, cách ly resource, ngôn ngữ tiếng
    Việt, cấu trúc code, quy ước simulator) + môi trường/công cụ đã chốt + quy trình 9 bước khi
    thêm 1 step mới - làm tài liệu chuẩn cho agent/người tiếp theo khi implement Step 4 trở đi.
- 2026-07-05 (implement Step 5-22 bản chạy được):
  - Sửa nuance docs trong `../plan.md`, Step 20/21 context: safe publication không coi `final`
    như kênh publish tổng quát; `newCachedThreadPool` là unbounded-thread risk; CompletableFuture
    timeout không tự kill task bên dưới; pinning/ReentrantLock phải gắn với JDK version và vẫn
    tránh giữ lock quanh I/O; StructuredTaskScope/ScopedValue ghi rõ khác biệt version API.
  - Thêm `StepResponse` chung và controller cho Step 5-22, mỗi controller có endpoint
    `/api/stepN/buggy/...` và `/api/stepN/fixed/...`.
  - Thêm `application-step5.yml` tới `application-step22.yml` và flag mặc định trong
    `application.yml`.
  - Thêm simulator riêng `step5.js` tới `step22.js`, script tương ứng trong `simulator/package.json`.
    Các script dùng chung `step-utils.js` chỉ để gọi POST/format output; verdict nằm trong từng
    file step, không còn runner chung.
  - Verified `mvn clean package -DskipTests` PASS. Smoke test profile isolation Step 5-22 PASS:
    endpoint đúng profile buggy/fixed đều 200, endpoint step khác đều 404. Simulator smoke Step 5
    PASS. Chưa chạy full container/autocannon benchmark riêng cho từng step, nên trạng thái để
    `🚧` thay vì `✅ Done` cho tới khi từng simulator được chạy và lưu số liệu verified riêng.
- 2026-07-05 (nâng cấp simulator Step 5-22):
  - Xóa runner chung `step-runner.js`; thay bằng simulator riêng cho từng step (`step5.js` tới
    `step22.js`) với comment, mục tiêu đo, và `=== VERDICT ===` riêng theo phân loại step.
    `step-utils.js` chỉ còn là helper gọi POST/format output.
  - Verified local toàn bộ simulator Step 5-22 bằng cách start app lần lượt với profile tương ứng:
    tất cả `npm run step5` ... `npm run step22` PASS.
  - Sửa Step 13 để tái hiện bug thật ổn định hơn: 8 thread x 2.500 update, cố tình yield giữa
    read/write trên HashMap. Verified: BUGGY lost=16.375/20.000, FIXED ConcurrentHashMap lost=0.
  - Build/test: `mvn clean package -DskipTests` PASS, `mvn test` PASS (hiện không có test source).
  - Chưa chạy Podman/container verify cho Step 5-22, nên vẫn giữ trạng thái 🚧 thay vì ✅ Done theo
    AGENTS.md.
- 2026-07-05 (nâng cấp chi tiết Java Step 5-22):
  - Bổ sung docstring chuẩn theo AGENTS cho toàn bộ `Step5Controller` tới `Step22Controller`:
    có `>>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG <<<`, phân loại, học được gì, giúp ích gì, BUGGY/FIXED
    và giải thích `@ConditionalOnProperty`.
  - Bổ sung comment tiếng Việt tại các điểm concurrency dễ sai: wait trong while, deadline tránh
    request treo khi demo deadlock, queue unbounded vs bounded, ThreadLocal remove, CompletableFuture
    timeout caveat, ForkJoin threshold, interrupt/cancel/shutdown, virtual thread downstream limit,
    và context propagation trong Spring async.
  - Bổ sung evidence fields trong response cho nhiều step, ví dụ Step 5 trả thêm
    `spinsPerMillisecond`/`evidence`, Step 6 trả lock order/deadline, Step 9 trả pool metrics,
    Step 13 trả threads/iterations và mechanism.
  - Verified: `mvn test` PASS, `mvn package -DskipTests` PASS, `npm run step5` sau khi repackage
    PASS với evidence mới (`spinCount=69.153.402`, `spinsPerMillisecond=571.515`, `waitCount=1`).
  - Đã cập nhật `step5/context.md` để bỏ cảnh báo cũ "chưa có implementation Java". Các context
    Step 6-22 vẫn còn một số ghi chú lịch sử "chưa có code thật" và nên được refresh ở lượt docs
    riêng nếu muốn đồng bộ hoàn toàn.
