# Concurrency Lab

Spring Boot playground để **mô phỏng trực tiếp** các bug/fix concurrency được mô tả trong
`../plan.md`. Mỗi step có 2 phiên bản endpoint:

- `/api/stepN/buggy/...` — implement đúng theo lỗi mà step đó mô tả.
- `/api/stepN/fixed/...` — implement đúng theo giải pháp mà step đó dạy.

Gọi từng endpoint 1 lần thì **không thấy lỗi gì** (đúng như quan sát thực tế: bug concurrency
chỉ lộ ra dưới tải đồng thời). Dùng **simulator** (Node.js + autocannon) để bắn nhiều request
đồng thời và quan sát sự khác biệt qua console + Grafana dashboard.

## Kiến trúc

```
concurrency-lab/
├── src/main/java/com/example/concurrencylab/
│   ├── common/            # OrderWork (giả lập việc tốn 1s), OrderResponse
│   ├── step1/              Step1Controller (sequential vs Thread+join)
│   ├── step2/              Step2Config + Step2Controller (raw Thread vs ExecutorService)
│   ├── step3/              UnsafeCounter, SafeCounter, Step3Controller (race condition)
│   ├── step4/              Step4Controller + VisibilityWorker (visibility vs volatile)
│   └── step5..step22/      Controller minh họa các step còn lại trong plan.md
├── src/main/resources/
│   ├── application.yml         # config chung + lab.step1/2/3/4.enabled=false (mặc định TẮT hết)
│   ├── application-step1.yml   # profile "step1": chỉ bật lab.step1.enabled=true
│   ├── application-step2.yml   # profile "step2": chỉ bật lab.step2.enabled=true
│   ├── application-step3.yml   # profile "step3": chỉ bật lab.step3.enabled=true
│   └── application-step5..22.yml # profile riêng cho từng step còn lại
├── monitoring/
│   ├── prometheus/prometheus.yml
│   └── grafana/provisioning/  (datasource + dashboard tự động load)
├── simulator/               # Node.js, dùng autocannon
│   ├── common.js
│   ├── step1.js / step2.js / step3.js / step4.js
│   ├── step-utils.js       # helper fetch/format chung, không chứa logic verdict của từng step
│   └── step5.js..step22.js # simulator riêng, verdict riêng theo từng step
│   └── package.json
├── Dockerfile                # đóng gói app để chạy cùng network Podman với Prometheus/Grafana
└── docker-compose.yml
```

## Chạy CHỈ 1 step tại 1 thời điểm (quan trọng)

Mỗi step chỉ nên chạy RIÊNG BIỆT, KHÔNG chạy cùng lúc 2-3 step. Mỗi `Controller`/`Config` được
gắn `@ConditionalOnProperty(prefix = "lab.stepN", name = "enabled", havingValue = "true")`, và
`application.yml` mặc định đặt `lab.step1` tới `lab.step22` đều `enabled = false`. Việc BẬT 1 step cụ thể được
thực hiện qua Spring profile (`application-step1.yml`, `application-step2.yml`,
`application-step3.yml`, ..., `application-step22.yml`) - mỗi profile chỉ bật đúng 1 flag.

Nhờ vậy: khi chạy app với profile `step2`, class `Step1Controller` và `Step3Controller` (và
bean `ExecutorService` 20-thread của `Step2Config` khi KHÔNG chạy profile step2) hoàn toàn
KHÔNG được Spring tạo ra trong context - tránh 1 step chiếm thread pool/resource của step khác,
và tránh nhầm lẫn khi đo đạc (ví dụ đo thread count Step 2 mà lại lẫn thread pool của step khác).

Chạy trực tiếp bằng `java -jar` (không qua container):

```powershell
java -jar target\concurrency-lab-1.0.0.jar --spring.profiles.active=step1
# hoặc đổi thành step2 ... step22
```

Gọi thử để xác nhận cách ly đúng (ví dụ với profile step1 đang chạy):

```powershell
curl -X POST http://localhost:8080/api/step1/buggy/place-order   # 200 OK
curl -X POST http://localhost:8080/api/step2/fixed/place-order   # 404 - controller không tồn tại
curl -X POST http://localhost:8080/api/step3/buggy/increment     # 404 - controller không tồn tại
```

## Chạy toàn bộ stack (app + Prometheus + Grafana) bằng Podman

App được containerize để nằm CÙNG network với Prometheus/Grafana (tránh vấn đề rootless
Podman machine trên Windows/WSL không route được `host.containers.internal` ra ngoài
Windows host qua custom bridge network).

```powershell
# 1. Build jar (JDK 21 bắt buộc, ví dụ dùng ms-21.0.6 nếu java -version mặc định không phải 21)
$env:JAVA_HOME = "C:\Users\minh.nguyenq3\.jdks\ms-21.0.6"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
mvn clean package -DskipTests

# 2. Cài podman-compose nếu máy chưa có (chỉ cần 1 lần)
pip install podman-compose
$env:Path += ";C:\Users\minh.nguyenq3\AppData\Roaming\Python\Python312\Scripts"

# 3. Đảm bảo Podman machine/socket đang chạy
podman machine start
podman system connection list

# 4. Chọn step muốn chạy qua biến môi trường LAB_STEP_PROFILE, rồi build + start
$env:LAB_STEP_PROFILE = "step1"   # đổi thành "step2" hoặc "step3" khi cần test step khác
podman-compose -f docker-compose.yml up -d --build
```

Không dùng `docker-compose up -d --build` trừ khi Docker Desktop/ Docker Engine đang chạy thật.
Trên Windows, `docker-compose.exe` có thể là command shim trỏ tới Docker Engine qua
`//./pipe/docker_engine`; nếu engine chưa chạy sẽ gặp lỗi kiểu:

```text
unable to get image 'concurrency-lab-app': error during connect: ... //./pipe/docker_engine ... EOF
```

Với lab này, đường chuẩn là `podman-compose`. Trong WSL, compose đang dùng `network_mode: host`
để tránh lỗi container DNS của một số bản Podman/CNI; Prometheus scrape app qua
`127.0.0.1:8080`, Grafana datasource trỏ `127.0.0.1:9090`.

Nếu chuyển sang máy dùng Docker Desktop / Docker Engine, dùng runtime Docker:

```bash
export LAB_RUNTIME=docker
bash scripts/switch-step.sh step5 --build
```

Script sẽ tự dùng:

```bash
docker-compose -f docker-compose.docker.yml ...
```

Compose Docker dùng bridge network chuẩn, nên Prometheus scrape `app:8080` và Grafana datasource
trỏ `prometheus:9090`. Không dùng `docker-compose.yml` cho Docker nếu muốn cấu hình portable
chuẩn Docker; file đó giữ riêng cho WSL Podman host-network. Máy dùng Docker runtime cần có
binary `docker-compose` trong PATH.

Nếu `podman machine start` báo máy đã chạy nhưng `podman version` vẫn lỗi connection refused, restart
Podman machine để refresh socket:

```powershell
podman machine stop
podman machine start
podman version
```

Nếu chạy Podman trực tiếp trong WSL và gặp lỗi:

```text
short-name "eclipse-temurin:21-jre" did not resolve to an alias
```

thì Dockerfile phải dùng image đầy đủ registry, ví dụ
`docker.io/library/eclipse-temurin:21-jdk`. Repo này đã cấu hình sẵn như vậy để không phụ thuộc
`/etc/containers/registries.conf`.

Sau khi sửa code Java, luôn chạy lại bước 1 (`mvn clean package`) rồi bước 4
(`podman-compose ... up -d --build`) để rebuild image và áp dụng thay đổi.

Để đổi step nhanh trong WSL mà không rebuild lại image/container stack mỗi lần:

```bash
# Lần đầu hoặc sau khi sửa code Java:
bash scripts/switch-step.sh step5 --build

# Các lần sau chỉ đổi Spring profile của app container; nếu stack đang down thì script tự bật lại.
bash scripts/switch-step.sh step6
bash scripts/switch-step.sh step7 --run   # đổi step và chạy simulator tương ứng
```

Với Docker runtime, export một lần trong shell:

```bash
export LAB_RUNTIME=docker
bash scripts/switch-step.sh step5 --build
bash scripts/switch-step.sh step6
bash scripts/run-step-test.sh step6
bash scripts/down.sh
```

Sau khi đã đổi step xong, chạy nhanh JS simulator mà không đổi profile:

```bash
bash scripts/run-step-test.sh step5
bash scripts/run-step-test.sh step5 buggy
bash scripts/run-step-test.sh step5 fixed
bash scripts/run-step-test.sh 10

# hoặc dùng LAB_STEP_PROFILE hiện tại trong shell
export LAB_STEP_PROFILE=step6
bash scripts/run-step-test.sh
```

Nếu không truyền `buggy|fixed`, script chạy simulator gốc và thường chạy cả hai mode trong cùng
một lượt. Nếu truyền rõ `buggy` hoặc `fixed`, script chỉ gọi endpoint tương ứng; cách này hữu ích
khi muốn restart app giữa hai mode để số liệu Grafana sạch hơn.

Script này recreate riêng service `app` với `LAB_STEP_PROFILE=stepN`, còn Prometheus/Grafana
giữ nguyên. Vì Spring profile chỉ đọc lúc app khởi động, vẫn cần recreate app container, nhưng
không cần rebuild image nếu code không đổi.

Trong WSL, option `--build` cần JDK 21 + Maven nếu muốn compile lại jar. Nếu WSL chưa cấu hình
`JAVA_HOME` nhưng đã có sẵn `target/concurrency-lab-1.0.0.jar` từ lần build trên Windows, script
sẽ reuse jar đó để build image và in warning. Khi cần compile Java trực tiếp trong WSL, cài/cấu
hình JDK 21 rồi export:

```bash
export JAVA_HOME=/path/to/jdk-21
export PATH="$JAVA_HOME/bin:$PATH"
```

**Đổi sang step khác thủ công**: nếu không dùng script, chạy:

```bash
export LAB_STEP_PROFILE=step6
podman-compose -f docker-compose.yml up -d --no-build --force-recreate app
```

Không nên chỉ đổi `LAB_STEP_PROFILE` trong shell mà không recreate app container, vì Spring
profile chỉ được đọc 1 lần lúc khởi động.

Truy cập:
- App: http://localhost:8080
- Prometheus: http://localhost:9090 (Status > Targets để xem scrape health)
- Grafana: http://localhost:3000 (đăng nhập `admin` / `admin`, hoặc anonymous đã bật sẵn) →
  dashboard **"Concurrency Lab Overview"** đã được provision tự động. Các panel chính:
  request active vs Tomcat queue, Tomcat worker capacity, connection count, JVM thread live/peak/state,
  thread creation rate, HTTP throughput/latency/outcome, ExecutorService pool/queue, heap, GC, CPU.

Dừng stack:

```bash
bash scripts/down.sh
```

Lệnh tương đương nếu muốn chạy thủ công:

```bash
podman-compose -f docker-compose.yml down
```

## Heap dump

Image app dùng JDK 21 để có sẵn `jcmd`. Sau khi app đang chạy, tạo heap dump:

```bash
bash scripts/heap-dump.sh
```

Script sẽ chạy `jcmd <pid> GC.heap_dump` trong container `concurrency-lab-app`, copy file `.hprof`
ra thư mục `target/`, rồi xóa file tạm trong container. Tên file có kèm Spring profile đang chạy,
ví dụ `target/concurrency-lab-step5-20260706-165428.hprof`.

Nếu muốn đặt tên step thủ công:

```bash
bash scripts/heap-dump.sh concurrency-lab-app step10
```

Nếu script báo thiếu `jcmd`, rebuild image:

```bash
bash scripts/switch-step.sh step5 --build
```

Heap dump có thể rất lớn và chứa dữ liệu trong memory, không commit file `.hprof` vào repo.

## Thread dump

Khi cần xem thread nào đang chạy, đang chờ lock, hoặc cần bằng chứng cho deadlock/starvation:

```bash
bash scripts/thread-dump.sh
```

Script sẽ chạy `jcmd <pid> Thread.print -l` trong container `concurrency-lab-app` và ghi file
`.threads.txt` vào thư mục `target/`. Tên file có kèm Spring profile đang chạy, ví dụ
`target/concurrency-lab-step6-20260706-170015.threads.txt`.

Nếu muốn đặt tên step thủ công:

```bash
bash scripts/thread-dump.sh concurrency-lab-app step6
```

## Chạy simulator (Node.js + autocannon)

```powershell
cd simulator
npm install     # chỉ cần 1 lần

npm run step1   # so sánh latency sequential (buggy) vs Thread+join (fixed)
npm run step2   # so sánh JVM live thread count: raw Thread (buggy) vs ExecutorService (fixed)
npm run step3   # so sánh độ chính xác counter: race condition (buggy) vs AtomicInteger (fixed)
npm run step4   # so sánh visibility của stop flag: boolean không volatile (buggy) vs volatile boolean (fixed)
npm run step5   # wait/notify vs busy-wait, verdict theo spinCount/waitCount
# ...
npm run step22
```

Mỗi script tự in ra kết quả phân tích (latency percentiles, số thread JVM, số lượng update bị
mất) ngay trên console. Trong lúc script đang chạy, mở thêm Grafana để xem biểu đồ real-time.

Lưu ý trạng thái hiện tại: Step 1-4 đã có simulator/load test riêng và số liệu verified chi tiết.
Step 5-22 đã có simulator riêng theo từng chủ đề, nhưng không phải step nào cũng dùng autocannon:
step 🟢 ưu tiên minh họa code quality/trade-off, step 🔴/🟡 in verdict theo số liệu endpoint trả về.
Xem `PROGRESS.md` để biết step nào đã được chạy verified thật trong phiên gần nhất.

## Từng step chứng minh điều gì

### Step 1 — Sequential vs Thread+join (plan.md STEP 1)
- BUGGY: 4 tác vụ tuần tự (`reserveInventory → chargePayment → fraudCheck → sendEmail`), ~4s/request.
- FIXED: 3 tác vụ đầu chạy song song bằng `Thread`+`join()` (~1s) rồi `sendEmail` (~1s) = ~2s/request.
- Simulator bắn TRỌN 1 batch 320 order qua 40 connections (autocannon amount mode) và đo
  **tổng thời gian xử lý hết batch** — con số tuyệt đối, dễ hiểu, gây ấn tượng mạnh.
- **Kết quả verified**: BUGGY mất 32.3s, FIXED chỉ mất 17.1s cho cùng 320 order (~1.9x nhanh hơn).

### Step 2 — Raw Thread vs ExecutorService (plan.md STEP 2)
- BUGGY: mỗi request tự `new Thread().start()` 2 thread nghiệp vụ mới, không giới hạn.
- FIXED: dùng chung 1 `ExecutorService` (fixed pool = 20) cho mọi request.
- Container app chạy với `pids_limit: 400` (giới hạn tổng process/thread trong container) để
  minh chứng đây không chỉ là "số liệu tăng suông" mà là rủi ro thật.
- **Demo mặc định** (`npm run step2`, ổn định 100%, luôn lặp lại được): so sánh MAX JVM live
  threads quan sát được. **Kết quả verified**: BUGGY tăng từ baseline 22 lên tối đa 212 (~9.6x),
  FIXED chỉ tăng lên 112 (bị chặn ở pool size) — cả 2 đều 0 lỗi ở mức tải này.
- **Demo nâng cao** (`node step2.js --advanced`, có yếu tố ngẫu nhiên, không mặc định): đẩy tải
  cao hơn nữa để cố tình chạm `pids_limit`, ép JVM ném **OutOfMemoryError: unable to create
  native thread THẬT** (đã xác minh qua log thật ít nhất 1 lần khi thiết kế). Cảnh báo: ở mức
  tải cực cao có xác suất làm Tomcat "wedge" toàn bộ (Acceptor/Poller thread có thể bị OOM giết
  chết), script tự động thử `podman-compose restart app` để phục hồi sau đó.
- **Trade-off cần hiểu**: FIXED có thể có latency cao hơn dưới tải vượt pool size vì request
  thừa phải chờ trong queue (backpressure có chủ đích) — đây chính là lý do Phase 7 (Virtual
  Thread) ra đời để giải quyết đồng thời cả 2 vấn đề (resource ổn định + latency thấp) cho
  workload I/O-bound.

### Step 3 — Race condition vs AtomicInteger (plan.md STEP 3)
- BUGGY: `UnsafeCounter` tách rõ read → `Thread.yield()` → write (thay vì `count++` một dòng)
  để CHỦ ĐÍCH nới rộng race window, khiến gần như chắc chắn xảy ra va chạm dưới tải thay vì
  thỉnh thoảng mới xảy ra.
- FIXED: `SafeCounter` dùng `AtomicInteger.incrementAndGet()`.
- Simulator reset counter về 0, bắn CHÍNH XÁC 5000 request `increment` đồng thời qua 200
  connections, rồi so sánh counter thực tế với 5000.
- **Kết quả verified**: BUGGY mất **2966/5000 update (59.3%)** — gần 6 trên 10 lần tăng bị mất,
  cực kỳ rõ ràng. FIXED luôn đếm đúng chính xác 5000/5000 (0% lost).

### Step 4 — Visibility vs volatile (plan.md STEP 4)
- BUGGY: worker dùng `boolean` thông thường trong vòng lặp điều khiển `running`; tín hiệu stop
  từ thread khác có thể không được nhìn thấy đúng lúc vì thiếu visibility guarantee.
- FIXED: worker dùng `volatile boolean`; giá trị stop được truyền giữa các thread đúng cách.
- Simulator chạy nhiều vòng thử ngắn, gửi tín hiệu stop rồi kiểm tra xem worker có dừng đúng hạn
  hay không. Đây là bug có tính flaky nên không kỳ vọng 100% mỗi lần đều lộ ra.
- **Kết quả verified**: ứng dụng chạy đúng profile `step4`, endpoint trả 200 và endpoint Step 3/Step 1
  vẫn trả 404 như mong đợi; simulator chạy được và sẽ báo rõ khi buggy lộ ra failure, nhưng do
  bản chất flaky của visibility bug nên trên môi trường này có thể không thấy failure ở mỗi lượt chạy.

### Step 5-22 — Controller + simulator riêng
- Mỗi step có `StepNController` với endpoint `/api/stepN/buggy/...` và `/api/stepN/fixed/...`.
- Mỗi step có profile riêng `application-stepN.yml`; smoke test đã xác nhận đúng profile trả 200
  và step khác trả 404 cho Step 5-22.
- Simulator `step5.js` tới `step22.js` có logic/verdict riêng, bám theo phân loại step trong
  `plan.md`. Các helper chung chỉ làm việc fetch/format, không quyết định kết luận thay từng step.

## Yêu cầu môi trường

- JDK 21 (Virtual Thread / Structured Concurrency ở các step sau cần Java 21+).
- Maven. Nếu môi trường mạng chặn Maven Central, cấu hình mirror/proxy trong settings.xml.
- Podman + podman-compose (thay thế Docker Desktop).
- Node.js 18+ (dùng global `fetch`, đã có sẵn từ Node 18).

## Xem thêm

- `PROGRESS.md` — trạng thái implement theo từng phase/step của plan.md.
- `../plan.md` — lộ trình học đầy đủ 8 phase / 22 step mà project này mô phỏng.
