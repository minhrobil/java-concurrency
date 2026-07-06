# Context Step 6 — Tránh deadlock: khi 2 lock chờ nhau mãi mãi

> ⚠️ **Lưu ý về code**: Step 6 hiện CHƯA có implementation Java trong `concurrency-lab` — chỉ có
> file `context.md` lý thuyết này. Các con số thời gian nêu trong Result là ví dụ minh họa cho
> kịch bản (để dễ hình dung mức độ nghiêm trọng), KHÔNG PHẢI số đo thật từ benchmark. Khi lab có
> code demo deadlock thật (ví dụ 2 thread cố tình lock theo thứ tự ngược nhau rồi dùng
> `jstack`/`ThreadMXBean` để phát hiện), phần Result sẽ được thay bằng bằng chứng thật (ví dụ log
> `jstack` cho thấy "Found 1 deadlock" hoặc thời gian request bị treo thật đo bằng đồng hồ).

## 0. Nhắc lại Step 3 trước khi học khái niệm mới (bắt buộc đọc, không được nhảy cóc)

Step 6 KHÔNG THỂ hiểu được nếu chưa nắm khái niệm **lock** đã học ở Step 3 — đây là lý do file
này bắt đầu bằng việc ôn lại, chứ không giả định người đọc đã nhớ:

- Ở Step 3, ta đã học: **lock** là cơ chế đảm bảo tại 1 thời điểm chỉ có đúng 1 thread được chạy
  trong "critical section" (đoạn code đụng vào dữ liệu dùng chung); mọi thread khác muốn vào cùng
  đoạn đó đều phải **CHỜ** (bị block) cho tới khi thread đang giữ lock "trả" lock lại (unlock).
- `synchronized` là cách lấy 1 loại lock cụ thể (monitor lock/intrinsic lock) có sẵn trong Java.
- Điều CHƯA nói rõ ở Step 3 (vì lúc đó chỉ có 1 lock duy nhất trong bài toán đếm counter): **1
  đoạn code hoàn toàn có thể cần giữ NHIỀU HƠN 1 lock CÙNG LÚC**. Ví dụ: chuyển tiền giữa 2 tài
  khoản A và B cần khóa CẢ HAI tài khoản trong lúc thực hiện (khóa A để trừ tiền, khóa B để cộng
  tiền, và cần khóa CẢ HAI cùng lúc để đảm bảo không ai khác đọc được trạng thái "dở dang" giữa 2
  bước). Chính việc "cần giữ nhiều hơn 1 lock cùng lúc" này là điều kiện cần để deadlock có thể
  xảy ra — nếu mỗi thao tác chỉ bao giờ cần đúng 1 lock, deadlock (theo đúng nghĩa ở Step 6) không
  thể xảy ra.

## Situation (Tình huống)

Một hệ thống thương mại điện tử có tính năng chuyển tiền giữa 2 ví điện tử của khách hàng (ví dụ chuyển tiền hoàn
trả giữa các đơn hàng). Để đảm bảo số dư luôn nhất quán, method `transfer()` cần khóa CẢ HAI tài
khoản nguồn và đích trong suốt quá trình trừ/cộng tiền — nếu chỉ khóa 1 trong 2, có thể có thread
khác đọc được số dư "nửa vời" (đã trừ ở tài khoản A nhưng chưa kịp cộng vào B).

Lập trình viên đầu tiên viết code khá tự nhiên — khóa tài khoản nguồn trước, tài khoản đích sau,
theo đúng thứ tự tham số của method:

```java
class Account {
    private final Object lock = new Object();
    private int balance;

    public void transfer(Account to, int amount) {
        synchronized (this.lock) {       // Bước 1: khóa tài khoản NGUỒN (this)
            synchronized (to.lock) {     // Bước 2: khóa tài khoản ĐÍCH (to)
                this.balance -= amount;
                to.balance += amount;
            }
        }
    }
}
```

Trông có vẻ hoàn toàn hợp lý — cho tới khi 2 giao dịch xảy ra CÙNG LÚC theo 2 CHIỀU NGƯỢC NHAU:

- **Thread 1** gọi `accountA.transfer(accountB, 100)` — khóa A trước (`this` = A), rồi cố khóa B
  (`to` = B).
- **Thread 2**, gần như đồng thời, gọi `accountB.transfer(accountA, 50)` — khóa B trước (`this` =
  B, vì lần này B là tài khoản nguồn), rồi cố khóa A (`to` = A).

Nếu 2 thread này chạy tới bước "khóa lock đầu tiên" gần như CÙNG LÚC: Thread 1 giữ được khóa A,
Thread 2 giữ được khóa B — cả 2 đều thành công ở bước 1. Ngay sau đó, Thread 1 cố khóa B (nhưng
Thread 2 đang giữ B, nên Thread 1 phải CHỜ). Đồng thời, Thread 2 cố khóa A (nhưng Thread 1 đang
giữ A, nên Thread 2 cũng phải CHỜ). Kết quả: Thread 1 chờ Thread 2 nhả khóa B, Thread 2 chờ Thread
1 nhả khóa A — nhưng KHÔNG AI trong 2 thread này sẽ bao giờ nhả khóa đang giữ, vì họ đang đứng
CHỜ (bị block) ngay trong câu lệnh `synchronized` lồng nhau, chưa chạy tới được đoạn code có thể
thoát ra. Đây chính là **deadlock**: 2 (hoặc nhiều) thread cùng giữ 1 lock và chờ lock của nhau,
tạo thành 1 vòng chờ khép kín (circular wait) không bao giờ tự phá vỡ được.

Hậu quả thực tế: cả 2 request chuyển tiền này sẽ TREO VĨNH VIỄN — không timeout, không exception,
không log lỗi nào cả (đây là điểm gây hoang mang nhất khi debug lần đầu: ứng dụng "trông như vẫn
đang chạy" — CPU không tăng, không crash — nhưng 2 request cụ thể đó không bao giờ trả về response).
Nếu dùng 1 pool thread có giới hạn (nhắc lại Step 2) để xử lý các request này, mỗi cặp giao dịch
deadlock sẽ VĨNH VIỄN chiếm dụng 2 thread trong pool đó — theo thời gian, nếu deadlock lặp lại đủ
nhiều lần, pool có thể cạn kiệt hoàn toàn thread khả dụng, khiến TOÀN BỘ các giao dịch khác (dù
không liên quan gì tới 2 tài khoản bị deadlock) cũng không được xử lý.

## Task (Nhiệm vụ)

Mục tiêu là đảm bảo hệ thống KHÔNG BAO GIỜ rơi vào trạng thái deadlock như trên, hoặc nếu có nguy
cơ deadlock, phải có cách để MỘT TRONG 2 bên tự động rút lui sau 1 khoảng thời gian hợp lý, thay
vì chờ vĩnh viễn.

## Action (Hành động) — 2 cách tiếp cận khác nhau cho CÙNG 1 mục tiêu

**Cách 1: Lock ordering (thống nhất thứ tự lock cố định).** Nguyên tắc: TẤT CẢ các thread, bất kể
gọi `transfer()` theo chiều nào, đều phải khóa các tài khoản theo CÙNG 1 thứ tự cố định (ví dụ:
luôn khóa tài khoản có `id` nhỏ hơn trước, bất kể tài khoản đó là nguồn hay đích):

```java
public void transfer(Account to, int amount) {
    Account first = this.id < to.id ? this : to;  // luôn xác định ai khóa trước dựa trên id
    Account second = this.id < to.id ? to : this;

    synchronized (first.lock) {
        synchronized (second.lock) {
            this.balance -= amount;
            to.balance += amount;
        }
    }
}
```

Với quy tắc này, ví dụ ở Situation: dù Thread 1 gọi `A.transfer(B,...)` hay Thread 2 gọi
`B.transfer(A,...)`, CẢ HAI đều sẽ cố khóa A trước (giả sử A.id < B.id), rồi mới tới B. Không còn
tình huống "người này giữ A đợi B, người kia giữ B đợi A" nữa — vì không ai được phép giữ B trước
khi có A cả. Vòng chờ khép kín (circular wait) bị phá vỡ ngay từ đầu.

**Cách 2: `tryLock()` kèm timeout (dùng `ReentrantLock`, forward-reference Step 11).** Thay vì
lock kiểu "chờ vô hạn" như `synchronized`, dùng `ReentrantLock.tryLock(timeout, unit)` — thử lấy
lock trong 1 khoảng thời gian giới hạn, nếu không lấy được thì CHỦ ĐỘNG BỎ CUỘC (nhả lock đã giữ
trước đó, nếu có) và thử lại sau, thay vì đứng chờ vĩnh viễn:

```java
public boolean transfer(Account to, int amount, long timeoutMs) throws InterruptedException {
    if (this.lock.tryLock(timeoutMs, TimeUnit.MILLISECONDS)) {
        try {
            if (to.lock.tryLock(timeoutMs, TimeUnit.MILLISECONDS)) {
                try {
                    this.balance -= amount;
                    to.balance += amount;
                    return true; // giao dịch thành công
                } finally {
                    to.lock.unlock();
                }
            }
            // Không lấy được lock thứ 2 trong thời gian cho phép -> BỎ CUỘC, không chờ vô hạn
            return false;
        } finally {
            this.lock.unlock(); // luôn nhả lock đầu tiên đã giữ, dù thành công hay thất bại
        }
    }
    return false; // Không lấy được lock đầu tiên trong thời gian cho phép
}
```

Với cách này, nếu Thread 1 và Thread 2 vẫn vô tình giẫm chân nhau (không áp dụng lock ordering),
tình huống deadlock VẪN có thể hình thành trong khoảnh khắc đầu — nhưng thay vì chờ MÃI MÃI, sau
`timeoutMs`, 1 trong 2 (hoặc cả 2) sẽ tự động bỏ cuộc, nhả lock đang giữ, và trả về `false` (giao
dịch thất bại, có thể lập trình để tự động retry sau).

## Result (Kết quả) — minh họa mức độ nghiêm trọng (chưa phải số đo thật)

| Kịch bản | Không có fix | Lock ordering | tryLock + timeout |
| --- | --- | --- | --- |
| 2 giao dịch ngược chiều, chạm race window | Treo VĨNH VIỄN, không log lỗi, không timeout | Không bao giờ deadlock — 1 trong 2 giao dịch tự nhiên phải chờ (nhưng chờ CÓ GIỚI HẠN vì rốt cuộc giao dịch đi trước sẽ nhả lock sau khi xong) | Không treo vĩnh viễn — thất bại có kiểm soát sau `timeoutMs`, có thể retry |
| Ảnh hưởng tới thread pool | Thread bị chiếm dụng vĩnh viễn, có nguy cơ cạn kiệt pool nếu lặp lại | Không có thread nào bị chiếm dụng bất thường | Thread được giải phóng sau tối đa `timeoutMs`, không bao giờ bị giữ vô hạn |

**Việc cần làm để có số liệu thật (còn thiếu, ghi nhận trung thực)**: khi lab bổ sung code cho
Step 6, nên viết demo có thể TÁI HIỆN deadlock thật (2 thread cố tình đồng bộ hóa bằng
`CountDownLatch` để đảm bảo cả 2 cùng chạm race window cùng lúc), rồi dùng
`jstack <pid>` để xem JVM tự phát hiện và báo cáo "Found 1 deadlock" trong thread dump — đây là
cách chứng minh deadlock thuyết phục nhất, hơn hẳn việc chỉ mô tả bằng lời.

## Trade-off (Những điều phải đánh đổi — cả 2 cách đều có cái giá riêng)

1. **Lock ordering đòi hỏi kỷ luật thiết kế trên toàn bộ codebase, không chỉ 1 chỗ.** Giải pháp
   này chỉ hiệu quả nếu TẤT CẢ các nơi trong code có khóa nhiều hơn 1 lock đều tuân thủ ĐÚNG 1
   thứ tự thống nhất. Nếu chỉ 1 đoạn code ở đâu đó (có thể do 1 lập trình viên khác không biết quy
   ước này) vô tình khóa theo thứ tự ngược lại, deadlock vẫn có thể xảy ra — quy tắc này KHÔNG được
   compiler hay runtime tự động kiểm tra giúp, hoàn toàn dựa vào việc review code và tài liệu hóa
   quy ước cho cả team.
2. **Lock ordering có thể giảm concurrency nếu áp dụng quá cứng nhắc.** Nếu hệ thống có rất nhiều
   cặp resource cần khóa cùng lúc và thứ tự khóa bị ép theo 1 quy tắc cố định (ví dụ luôn theo
   `id`), có thể xảy ra tình huống nhiều thread không liên quan tới nhau về nghiệp vụ vẫn phải xếp
   hàng chờ nhau chỉ vì tình cờ cùng cần khóa 1 tài khoản có `id` nhỏ trước — tăng tranh chấp lock
   (lock contention) không cần thiết so với thiết kế khóa "tự do" hơn (nhưng "tự do" chính là thứ
   gây ra deadlock, nên đây là đánh đổi buộc phải chấp nhận).
3. **`tryLock` + timeout không "phòng ngừa" deadlock — nó chỉ giới hạn THIỆT HẠI khi deadlock gần
   xảy ra.** Khác với lock ordering (loại bỏ hoàn toàn khả năng deadlock từ gốc), `tryLock` vẫn để
   tình huống race xảy ra, chỉ là không để nó treo vô hạn. Hệ quả: giao dịch có thể thất bại
   (trả về `false`) dù về logic nghiệp vụ là hợp lệ — cần thêm cơ chế RETRY ở tầng gọi, làm code
   phức tạp hơn (phải xử lý "giao dịch thất bại do tranh chấp lock" khác với "giao dịch thất bại
   do nghiệp vụ sai", và quyết định retry bao nhiêu lần, giãn cách retry ra sao).
4. **Chọn `timeoutMs` bao nhiêu cũng là một đánh đổi.** Timeout quá ngắn → giao dịch dễ thất bại
   "oan" dù chỉ tranh chấp lock trong thời gian rất ngắn (không phải deadlock thật, chỉ là 2 giao
   dịch tình cờ chạm nhau); timeout quá dài → gần như quay lại vấn đề "chờ lâu" ban đầu, chỉ khác
   là có giới hạn trên thay vì vô hạn.
5. **Cả 2 cách đều không giải quyết được cùng lúc "mọi chi phí bằng 0".** Không có phương án nào
   ở đây là miễn phí: lock ordering đổi lấy kỷ luật thiết kế + có thể giảm concurrency; tryLock
   đổi lấy khả năng giao dịch thất bại cần retry + phải chọn timeout hợp lý. Trong thực tế,
   nhiều hệ thống dùng CẢ HAI: lock ordering làm phòng tuyến chính (loại bỏ deadlock từ thiết kế),
   tryLock+timeout làm lớp bảo vệ thứ 2 (phòng trường hợp có chỗ nào đó lỡ vi phạm quy tắc ordering
   mà chưa bị phát hiện qua code review).
6. **Kết luận của Step 6**: deadlock không phải là 1 loại bug "ngẫu nhiên xảy ra" — nó luôn xuất
   phát từ việc giữ NHIỀU HƠN 1 lock cùng lúc theo THỨ TỰ KHÔNG NHẤT QUÁN giữa các thread. Hiểu
   đúng gốc rễ này quan trọng hơn việc chỉ học thuộc 2 kỹ thuật fix — vì cùng gốc rễ đó còn áp
   dụng cho các loại lock khác sẽ học sau (`ReentrantLock`, `ReadWriteLock` ở Step 11), không chỉ
   riêng `synchronized`.

## Mở rộng: Livelock và Starvation — 2 người anh em của deadlock

Phần này được đặt SAU Trade-off để giữ đúng tinh thần trung thực của file: Step 6 hiện vẫn CHƯA có
implementation Java thật trong lab, nên mọi ví dụ dưới đây tiếp tục là **minh họa pattern** để giúp
người học phân biệt cơ chế lỗi, KHÔNG PHẢI số đo benchmark hay thread dump thật đã được capture từ
ứng dụng chạy runtime. Tuy nhiên, đây vẫn là kiến thức rất quan trọng, vì cả deadlock, livelock và
starvation đều thuộc cùng 1 họ bug lớn hơn: **liveness bug** — nghĩa là thread không tạo ra TIẾN
TRIỂN HỮU ÍCH nữa. Khác nhau chỉ nằm ở CÁCH nó "kẹt":

- deadlock: thread giữ lock của nhau và chờ bất động;
- livelock: thread liên tục nhường nhau, CPU vẫn chạy nhưng công việc không tiến lên;
- starvation: một thread cụ thể bị đói tài nguyên quá lâu vì thread khác luôn giành trước.

### 1. Livelock — tưởng là "lịch sự nhường nhau", hóa ra không ai làm xong việc

Một đội kỹ sư sau khi học deadlock thường nghĩ ngay tới `tryLock()` như một "thuốc chữa vạn năng":
"nếu không lấy được lock thứ 2 thì thôi, nhả lock đầu tiên ra để tránh chờ vô hạn". Ý tưởng này ĐÚNG
ở chỗ nó tránh được deadlock kiểu đứng chờ mãi mãi. Nhưng nếu làm quá ngây thơ — nhả xong rồi THỬ
LẠI NGAY LẬP TỨC, không có cơ chế phá nhịp — hai thread có thể lặp đi lặp lại đúng cùng 1 điệu nhảy
thất bại.

Ví dụ minh họa:

```java
class TransferService {
    private final ReentrantLock lockA = new ReentrantLock();
    private final ReentrantLock lockB = new ReentrantLock();

    public void transferBothWays() {
        while (true) {
            if (lockA.tryLock()) {
                try {
                    if (lockB.tryLock()) {
                        try {
                            doTransfer();
                            return;
                        } finally {
                            lockB.unlock();
                        }
                    }
                } finally {
                    lockA.unlock();
                }
            }
        }
    }
}
```

Thoạt nhìn, đoạn code này có vẻ "an toàn hơn `synchronized`" vì không có chỗ nào block vô hạn. Nhưng
hình dung 2 thread cùng chạy logic tương tự theo 2 chiều ngược nhau:

1. Thread 1 lấy được `lockA`, rồi thử lấy `lockB` nhưng thất bại vì Thread 2 đang giữ.
2. Thread 2 lấy được `lockB`, rồi thử lấy `lockA` nhưng thất bại vì Thread 1 đang giữ.
3. Cả 2 đều "rất lịch sự": thấy thất bại thì nhả lock đang giữ ra NGAY.
4. Ngay sau đó, vì không có delay hay random nào cả, cả 2 lại cùng thử lại gần như đúng cùng 1 nhịp.
5. Kịch bản cũ lặp lại vô hạn: lấy 1 lock, hụt lock còn lại, nhả ra, thử lại.

Điểm nguy hiểm là: nếu chỉ nhìn bằng mắt thường, thread dường như vẫn "sống khỏe" — không treo, không
BLOCKED, không timeout ngay. Nhưng thực tế thì **không transaction nào hoàn tất**, trong khi CPU có
thể tăng đáng kể vì vòng lặp retry chạy liên tục.

### 2. Cách phá livelock: random backoff để làm lệch nhịp giữa các thread

Mục tiêu ở đây không phải "làm cho 2 thread thông minh hơn", mà là phá vỡ sự đồng bộ ngoài ý muốn
giữa chúng. Cách đơn giản nhất là sau mỗi lần thất bại, đừng retry ngay, mà ngủ 1 khoảng thời gian
NGẪU NHIÊN rất ngắn:

```java
while (true) {
    if (lockA.tryLock()) {
        try {
            if (lockB.tryLock()) {
                try {
                    doTransfer();
                    return;
                } finally {
                    lockB.unlock();
                }
            }
        } finally {
            lockA.unlock();
        }
    }

    Thread.sleep(ThreadLocalRandom.current().nextInt(5, 20));
}
```

Vì mỗi thread ngủ lệch nhau một chút, xác suất "cùng thức dậy, cùng lấy lock đầu tiên, cùng thất bại
lần nữa" giảm mạnh. Đây là cùng một trực giác như exponential backoff trong network/distributed
system: khi các bên cùng tranh chấp 1 tài nguyên, thêm độ trễ ngẫu nhiên thường giúp phá nhịp cộng
hưởng xấu.

Tuy nhiên cần nói thật cho đúng bản chất: **random backoff không tạo ra một chứng minh toán học rằng
livelock bị loại bỏ tuyệt đối**. Về mặt lý thuyết, vẫn có xác suất rất nhỏ 2 thread tiếp tục "ngẫu
nhiên" trùng nhịp nhiều lần. Điều random backoff làm là GIẢM XÁC SUẤT tới mức thực tế chấp nhận được,
không phải biến xác suất đó thành đúng 0 như lock ordering làm với deadlock.

### 3. Starvation — hệ thống vẫn chạy, nhưng một thread cụ thể bị "đói" mãi

Starvation khó hiểu hơn deadlock ở chỗ: không có vòng chờ khép kín rõ ràng. Hệ thống tổng thể vẫn có
thể xử lý công việc, nhưng một thread hoặc một nhóm thread cụ thể gần như KHÔNG BAO GIỜ lấy được tài
nguyên vì thread khác luôn chen lên trước.

Ví dụ minh họa gần gũi nhất là dùng `synchronized` cho 1 critical section có mức tranh chấp rất cao:

```java
class WalletService {
    private final Object sharedLock = new Object();

    public void updateBalance() {
        synchronized (sharedLock) {
            doSmallCriticalWork();
        }
    }
}
```

Giả sử có 20 thread liên tục gọi `updateBalance()` trong vòng lặp rất nhanh. Java KHÔNG hứa rằng
monitor của `synchronized` sẽ trao quyền theo FIFO. JVM được phép chọn bất kỳ thread chờ nào để cấp
lock tiếp theo. Điều đó có nghĩa:

- 19 thread "may mắn" có thể liên tục giành được lock vì cứ đúng lúc lock vừa rảnh là chúng lại đua
  vào trước;
- 1 thread "xui xẻo" có thể luôn tới sau một nhịp rất nhỏ, và bị chờ rất lâu;
- về mặt lý thuyết, thời gian chờ đó có thể kéo dài vô hạn nếu scheduler/JVM cứ tiếp tục ưu ái các
  thread khác.

Đây chính là starvation: **không phải mọi thread đều kẹt**, mà là một nạn nhân cụ thể bị bỏ đói.

### 4. Cách giảm starvation: fair lock, nhưng phải chấp nhận trả giá throughput

Khi bài toán thực sự cần công bằng giữa các thread đang chờ, có thể dùng `ReentrantLock(true)`:

```java
Lock fairLock = new ReentrantLock(true);
```

Tham số `true` bật **fair mode**: thread đã đứng chờ lâu hơn sẽ được ưu tiên lấy lock trước, gần với
tinh thần FIFO hơn nhiều so với `synchronized` hay `ReentrantLock` mặc định (unfair). Đây là cách
giảm mạnh nguy cơ một thread bị bỏ đói mãi mãi.

Nhưng cái giá của nó là rất thật:

- runtime phải duy trì hàng đợi chờ công bằng hơn;
- thread mới tới không còn được "chen ngang" khi lock vừa nhả, dù đôi khi điều đó giúp tận dụng CPU
  tốt hơn;
- throughput tổng thể thường thấp hơn unfair lock trong tải cao.

Đây là lý do Javadoc của `ReentrantLock` khuyến cáo chỉ bật fair mode khi bài toán THỰC SỰ cần công
bằng chờ đợi, chứ không nên biến nó thành mặc định cho mọi nơi. Đa số hệ thống production quan tâm
trước hết tới throughput và latency chung, không phải FIFO tuyệt đối cho từng thread.

### 5. Bảng so sánh nhanh 3 loại liveness bug

| Khía cạnh | Deadlock | Livelock | Starvation |
| --- | --- | --- | --- |
| Trạng thái thread điển hình | `BLOCKED` hoặc `WAITING` rất lâu, gần như đứng yên | `RUNNABLE` liên tục, vẫn đổi trạng thái nhưng không hoàn tất việc | Thường vẫn `RUNNABLE` hoặc xen kẽ chờ ngắn; riêng thread "bị đói" rất lâu mới tới lượt |
| Mức sử dụng CPU | Thường thấp hơn, vì thread đang ngủ chờ lock | Thường cao hơn rõ rệt, vì retry liên tục không nghỉ | Có thể nhìn khá "bình thường" ở mức toàn hệ thống, vì chỉ một số thread bị ảnh hưởng |
| Ví dụ điển hình | Thread 1 giữ A chờ B, Thread 2 giữ B chờ A | Hai thread dùng `tryLock()` rồi buông-ra-thử-lại ngay, va nhau mãi | `synchronized` tranh chấp cao, JVM không đảm bảo FIFO nên 1 thread luôn thua |
| Kỹ thuật phòng tránh chính | Lock ordering; `tryLock()` + timeout để không treo vô hạn | Random backoff hoặc chiến lược retry có giãn cách | `ReentrantLock(true)` khi thật sự cần fairness; thiết kế giảm tranh chấp |

### 6. Những đánh đổi bổ sung khi xử lý livelock và starvation

1. **Random backoff chỉ giảm xác suất livelock, không xóa bỏ hoàn toàn về mặt lý thuyết.** Đây là
   khác biệt rất quan trọng với lock ordering của deadlock. Lock ordering, nếu được tuân thủ tuyệt
   đối trên toàn codebase, cho phép nói khá mạnh rằng "deadlock do thứ tự lock ngược nhau sẽ không
   còn". Random backoff thì không cho phép nói mạnh như vậy; nó chỉ làm hệ thống THỰC TẾ ÍT bị kẹt
   lặp lại hơn nhiều.
2. **Fair lock giải quyết công bằng tốt hơn, nhưng thường làm throughput giảm đáng kể.** Khi bật
   `ReentrantLock(true)`, bạn đang ưu tiên tính công bằng cho thread chờ hơn là hiệu suất cực đại.
   Với các critical section rất ngắn và tranh chấp cao, unfair lock thường có throughput tốt hơn vì
   cho phép barging. Bật fair mode ở mọi nơi sẽ khiến hệ thống phải trả giá mà đôi khi không mang lại
   lợi ích nghiệp vụ tương xứng.
3. **Starvation thường khó phát hiện hơn deadlock và livelock nếu chỉ nhìn thread dump tĩnh tại một
   thời điểm.** Deadlock hay để lại dấu hiệu khá rõ: thread bị BLOCKED vòng tròn, thậm chí JVM còn có
   thể tự báo "Found deadlock". Livelock thường kéo CPU lên cao. Còn starvation thì tổng thể hệ thống
   vẫn có thể xử lý request, chỉ là một thread hoặc một luồng công việc cụ thể chờ quá lâu. Muốn phát
   hiện loại này, thường phải đo latency/thời gian chờ theo từng thread hoặc từng request class trong
   khoảng thời gian dài, thay vì chụp một thread dump rồi mong thấy tín hiệu rõ ràng ngay.
