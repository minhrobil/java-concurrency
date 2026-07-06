# Context Step 7 — Java Memory Model & happens-before: vì sao Step 3, 4, 6 hoạt động đúng

> ⚠️ **Đặc điểm riêng của Step 7 so với mọi step khác**: đây là bước LÝ THUYẾT THUẦN TÚY, KHÔNG
> có code buggy/fixed để chạy thử so sánh — và điều này là CHỦ Ý, không phải thiếu sót. JMM
> (Java Memory Model) là một MÔ HÌNH LÝ THUYẾT giải thích TẠI SAO các giải pháp đã học ở Step 3
> (`synchronized`/`AtomicInteger`), Step 4 (`volatile`), và Step 6 (lock ordering) hoạt động đúng
> — nó không phải một API mới để bật/tắt hay benchmark. Vì vậy phần "Result" của step này sẽ
> không có số đo ms hay % CPU như các step khác, mà là một bài kiểm tra hiểu biết: bạn có thể tự
> giải thích ĐÚNG lý do các step trước hoạt động hay không.

## 0. Vì sao phải học JMM SAU Step 3/4/6, không phải TRƯỚC?

Đây là quyết định có chủ đích về THỨ TỰ học: Step 3, 4, 6 dạy các "công cụ" cụ thể
(`synchronized`, `volatile`, lock ordering) bằng ví dụ CỤ THỂ, DỄ HÌNH DUNG trước (đếm counter sai,
worker không dừng, 2 giao dịch treo nhau) — đúng tinh thần "học từ tình huống cụ thể trước, khái
niệm trừu tượng sau". Nếu học JMM trước khi có bất kỳ ví dụ thực tế nào, khái niệm này sẽ chỉ là
"lý thuyết suông" khó hình dung. Giờ đây, sau khi đã tự tay thấy 3 tình huống cụ thể, Step 7 quay
lại và trả lời câu hỏi mà đáng lẽ bạn nên tự đặt ra từ Step 3: "TẠI SAO thêm `synchronized` lại
sửa được bug đếm sai? TẠI SAO thêm `volatile` lại sửa được bug worker không dừng?" — câu trả lời
chung cho cả 2 câu hỏi này chính là khái niệm **happens-before**.

## Situation (Tình huống)

Một lập trình viên trong team đã tự học và áp dụng đúng `volatile`/`synchronized` ở các chỗ cần
thiết (theo đúng các pattern đã học ở Step 3, 4). Code chạy đúng. Nhưng khi một đồng nghiệp khác
hỏi: "Sao dòng này cần `volatile` mà dòng kia không cần?", lập trình viên đó chỉ có thể trả lời
"vì tôi thấy tutorial làm vậy" — không giải thích được NGUYÊN LÝ chung đằng sau. Vài tuần sau, khi
gặp một đoạn code MỚI (không giống bất kỳ pattern nào đã học thuộc), ví dụ:

```java
class Config {
    private boolean initialized = false; // field thường, KHÔNG volatile
    private String value;

    public void init() {
        value = "loaded";       // (1) ghi giá trị thật
        initialized = true;     // (2) ghi cờ báo hiệu "đã load xong"
    }

    public String read() {
        if (initialized) {      // (3) thread khác đọc cờ báo hiệu
            return value;       // (4) rồi đọc giá trị thật
        }
        return null;
    }
}
```

— nếu 1 thread gọi `init()` và 1 thread khác gọi `read()` gần như đồng thời, code này CÓ THỂ (không
chắc chắn, nhưng CÓ THỂ) khiến `read()` thấy `initialized == true` (dòng 2 đã "lộ" ra ngoài) NHƯNG
lại đọc được `value == null` (dòng 1 CHƯA "lộ" ra ngoài) — dù trong code nguồn, dòng (1) được viết
TRƯỚC dòng (2). Đây không phải lỗi gõ nhầm thứ tự — compiler và CPU được PHÉP đảo thứ tự thực thi
2 lệnh ghi độc lập này (vì trong ngữ cảnh single-thread, đảo thứ tự (1) và (2) không ảnh hưởng gì
tới kết quả cuối cùng — compiler chỉ tối ưu hóa dựa trên góc nhìn 1 thread duy nhất, không biết
có thread khác đang "nhìn trộm" trạng thái giữa chừng). Không có kiến thức về JMM, lập trình viên
này sẽ không tự nhận ra được rằng đoạn code trên có thể có bug — vì nó "trông giống hệt" các đoạn
code khác đã chạy ổn định.

## Task (Nhiệm vụ)

Mục tiêu không phải là học thêm 1 API mới, mà là xây dựng khả năng TỰ SUY LUẬN: khi gặp 1 đoạn
code MỚI (chưa từng thấy pattern này trước đây) có nhiều thread cùng đọc/ghi dữ liệu chung, phải
tự trả lời được câu hỏi "chỗ này có được đảm bảo happens-before hay không?" — thay vì chỉ áp dụng
máy móc các pattern đã học thuộc lòng.

## Action (Hành động) — khái niệm happens-before

**Định nghĩa**: nếu hành động A "happens-before" hành động B (viết tắt A hb B), thì MỌI thay đổi
bộ nhớ mà A thực hiện được ĐẢM BẢO thread thực hiện B nhìn thấy được đầy đủ — không có ngoại lệ,
không phụ thuộc may rủi CPU/JIT. Ngược lại, nếu KHÔNG có quan hệ happens-before giữa A và B,
compiler/CPU được PHÉP (không bắt buộc, nhưng được phép) sắp xếp lại (reorder) hoặc trì hoãn việc
"công bố" (publish) thay đổi đó ra bộ nhớ chính — và thread B có thể thấy giá trị CŨ (stale) một
cách hợp lệ theo đặc tả ngôn ngữ.

Đây là bảng liệt kê các nguồn tạo ra quan hệ happens-before phổ biến nhất (không phải toàn bộ danh
sách đầy đủ trong JLS — Java Language Specification — nhưng đủ dùng cho hầu hết tình huống thực
tế):

| Hành động | Quan hệ happens-before tạo ra | Đã gặp ở step nào |
| --- | --- | --- |
| Unlock 1 monitor (thoát khối `synchronized`) | happens-before lần LOCK tiếp theo trên CÙNG monitor đó (dù ở thread khác) | Step 3 (`synchronized`), Step 6 (lock ordering) |
| Ghi vào 1 biến `volatile` | happens-before lần ĐỌC biến `volatile` đó sau này (ở bất kỳ thread nào) | Step 4 |
| `thread.start()` | happens-before MỌI hành động bên trong thread mới đó | Step 1 (tạo Thread), Step 2 |
| `thread.join()` thành công | MỌI hành động bên trong thread đó happens-before đoạn code ngay sau `join()` | Step 1, Step 2 |
| Đưa task vào `executor.submit()` | happens-before thời điểm task đó BẮT ĐẦU chạy | Step 2, Step 8 |
| Thao tác trên các lớp `java.util.concurrent.atomic.*` (VD: `AtomicInteger`) | Tương tự volatile — ghi happens-before đọc sau đó | Step 3 (`AtomicInteger`) |

**Giải thích lại chính xác Step 3 và Step 4 bằng ngôn ngữ happens-before** (đây là bài kiểm tra
hiểu biết quan trọng nhất của Step 7):

- **Step 3** (`synchronized` sửa bug đếm sai): khi Thread A thoát khỏi khối `synchronized` sau khi
  tăng `count`, và Thread B sau đó VÀO được khối `synchronized` CÙNG monitor đó — theo bảng trên,
  "unlock của A" happens-before "lock của B". Điều này đảm bảo Thread B chắc chắn thấy giá trị
  `count` MỚI NHẤT mà Thread A vừa ghi, không phải giá trị cũ. Đây chính xác là lý do kỹ thuật vì
  sao `synchronized` sửa được cả 2 vấn đề cùng lúc: ép các thread chạy TUẦN TỰ qua critical section
  (giải quyết atomicity) VÀ đảm bảo happens-before giữa các lượt (giải quyết visibility).
- **Step 4** (`volatile` sửa bug worker không dừng): khi main thread ghi `running = false` (biến
  `volatile`), và worker thread sau đó ĐỌC biến `running` này trong vòng lặp `while` — theo bảng
  trên, "ghi volatile" happens-before "đọc volatile sau đó". Điều này đảm bảo worker thread chắc
  chắn thấy giá trị `false` mới, không bị "kẹt" với giá trị `true` cũ trong cache/thanh ghi.
- **Step 6** (lock ordering tránh deadlock): đây là ví dụ về việc happens-before giải quyết đúng
  ordering giữa các lock, không phải chỉ visibility đơn lẻ — khi thread nhả lock A rồi mới cố lấy
  lock B theo đúng thứ tự thống nhất, chuỗi "unlock A của thread này happens-before lock A của
  thread khác" đảm bảo không có 2 thread nào cùng giữ 2 lock theo thứ tự ngược nhau tại cùng 1
  thời điểm.

### 1. Từ "thấy đúng 1 field" sang bài toán lớn hơn: publish cả 1 object cho thread khác dùng

Ví dụ `Config` ở phần Situation mới chỉ là bài toán nhỏ: 1 thread ghi 2 field, thread khác đọc 2
field đó. Nhưng production thường đụng 1 tình huống lớn hơn: **không phải publish từng field rời rạc,
mà publish CẢ 1 object** cho thread khác sử dụng. "Publish" ở đây nghĩa là làm cho tham chiếu tới
object đó trở nên nhìn thấy được từ thread khác — ví dụ:

- lưu object vào 1 registry dùng chung;
- đăng ký object làm listener/callback;
- nhét object vào 1 collection thread-safe để worker thread khác lấy ra;
- trả object từ 1 factory rồi thread khác cầm lấy và dùng ngay.

Một tình huống mang tính thực tế: service khởi tạo 1 object cấu hình payment gồm
endpoint, timeout, retry policy, thông tin tenant..., rồi publish object đó vào registry để thread
xử lý request dùng lại. Câu hỏi KHÔNG chỉ là "các field có gán đúng không", mà là: **tại thời điểm
thread khác cầm được tham chiếu, nó có chắc chắn thấy object ở trạng thái đã khởi tạo ĐẦY ĐỦ chưa?**

Nếu không có safe publication, thread khác có thể thấy một object "nửa vời": tham chiếu thì đã nhìn
thấy, nhưng một số field bên trong vẫn còn giá trị mặc định hoặc giá trị cũ. Đây chính là bug
visibility ở cấp độ object, khó phát hiện hơn hẳn bug kiểu `boolean running`.

### 2. `this`-escape — tham chiếu thoát ra khỏi constructor trước khi object khởi tạo xong

Một trong những cách phạm lỗi safe publication kinh điển nhất là để `this` thoát ra ngoài ngay trong
constructor. Ví dụ:

```java
public final class PaymentConfigListener {
    private final EventBus bus;
    private final String tenantCode;
    private Map<String, String> rules;

    public PaymentConfigListener(EventBus bus, String tenantCode) {
        this.bus = bus;
        this.tenantCode = tenantCode;
        bus.register(this);       // NGUY HIỂM: thread khác có thể nhìn thấy this từ đây
        this.rules = loadRules(); // object vẫn đang khởi tạo dở
    }
}
```

Đoạn code này rất dễ bị viết ra với suy nghĩ "đăng ký listener càng sớm càng tốt". Nhưng nếu
`EventBus` bên trong có thread riêng, hoặc có thể callback sang thread khác ngay sau `register()`,
thì thread đó có thể cầm được tham chiếu `this` trong khi constructor CHƯA chạy xong. Khi ấy:

- `tenantCode` là `final`, nên nếu thread khác chỉ đọc field này SAU KHI constructor hoàn tất và không
  có `this`-escape, nó đáng lẽ được đảm bảo an toàn hơn;
- nhưng vì `this` đã thoát ra quá sớm, bảo đảm đó bị phá hỏng;
- `rules` thậm chí còn có thể đang là `null`, vì lệnh `loadRules()` chưa chạy xong hoặc kết quả chưa
  được publish an toàn sang thread kia.

Điểm cần nhớ thật kỹ: **constructor chạy xong mới chỉ là điều kiện cần, chưa tự động tạo safe
publication nếu tham chiếu đã bị lộ ra trước đó**.

### 3. Bốn idiom safe publication phổ biến nhất

Step 7 là bước lý thuyết nên phần dưới đây tiếp tục là bảng quy tắc tư duy, KHÔNG PHẢI benchmark hay
runtime demo. Mục tiêu là khi review code, bạn phải tự hỏi: "object này được publish qua con đường
nào, và con đường đó có tạo happens-before không?"

| Cách publish | Vì sao an toàn |
| --- | --- |
| Static initializer (`static final Config CONFIG = new Config(...);`) | JVM đảm bảo quá trình khởi tạo class xảy ra một lần và happens-before mọi lần sử dụng class sau đó |
| Gán tham chiếu vào field `volatile`, hoặc object có thiết kế immutable với field `final` | Ghi vào `volatile` happens-before lần đọc sau; với object immutable, `final` giúp trạng thái được nhìn thấy đúng sau khi constructor hoàn tất và không có `this`-escape |
| Publish bên trong cùng 1 khối `synchronized` hoặc cùng 1 `Lock` bảo vệ | Thread publish unlock sau khi ghi xong; thread đọc lock lại cùng monitor/lock đó sẽ thấy đầy đủ trạng thái đã publish |
| Đưa object vào collection/thread-safe hand-off structure như `ConcurrentHashMap`, `BlockingQueue` | Bản thân các API này đã được thiết kế để tạo happens-before thích hợp giữa thao tác put/add và thao tác lấy/đọc ở thread khác |

### 4. Bảo đảm đặc biệt của `final` field — mạnh, nhưng không phải "miễn nhiễm mọi sai lầm"

`final` field có một vị trí rất đặc biệt trong JMM. Nếu một object được xây dựng đúng cách:

1. constructor gán xong các `final` field;
2. constructor KHÔNG làm lộ `this` ra ngoài trước khi hoàn tất;
3. thread khác chỉ nhận tham chiếu tới object SAU KHI constructor đã xong;

thì thread đó được JMM đảm bảo sẽ thấy đúng giá trị của các `final` field, kể cả không có `volatile`
hay `synchronized` bổ sung giữa 2 thread.

Đây là lý do vì sao thiết kế immutable object luôn được xem là đường đi "ít lỗi nhất" trong
concurrency:

- field `final` giúp trạng thái ban đầu ổn định;
- không có setter nên không phát sinh shared mutable state về sau;
- object càng ít thay đổi sau khi khởi tạo thì càng ít phải nghĩ tới happens-before ở nhiều chỗ khác.

Nhưng cũng phải nói rõ phạm vi bảo đảm này:

- nó KHÔNG cứu được lỗi `this`-escape;
- nó KHÔNG tự động làm an toàn cho các field mutable không phải `final`;
- nó KHÔNG thay thế safe publication nếu bạn còn sửa object sau khi publish.

## Result (Kết quả) — không phải số đo, mà là bài kiểm tra khả năng tự suy luận

Vì đây là bước lý thuyết, "kết quả" đúng nghĩa của Step 7 là khả năng tự trả lời được các câu hỏi
sau (không có "số liệu" để đo như các step khác):

1. Với đoạn code `Config` ở phần Situation, thêm `volatile` vào field nào là ĐỦ để sửa bug? (Đáp
   án: chỉ cần thêm `volatile` vào `initialized` — vì theo happens-before, "ghi `value` TRƯỚC khi
   ghi `initialized`" trong CÙNG 1 thread luôn giữ nguyên thứ tự chương trình (program order) đối
   với chính thread đó; cái thiếu chỉ là đảm bảo THREAD KHÁC thấy đúng thứ tự này — và
   `volatile` trên `initialized` cung cấp đúng happens-before cần thiết giữa lần ghi và lần đọc
   `initialized`, kéo theo `value` cũng được đảm bảo nhìn thấy đúng nhờ program order + happens-
   before bắc cầu — đây là ví dụ về "safe publication pattern" sẽ gặp lại ở nhiều nơi).
2. Tại sao `Thread.sleep()` giữa 2 thao tác của 2 thread khác nhau KHÔNG tạo ra happens-before?
   (Đáp án: `sleep()` chỉ tạm dừng thực thi 1 khoảng thời gian, không nằm trong danh sách các hành
   động tạo happens-before ở bảng trên — dù "thường thì" đợi đủ lâu sẽ thấy giá trị mới do các cơ
   chế phần cứng tự nhiên đồng bộ theo thời gian, JMM KHÔNG ĐẢM BẢO điều này, nên không được dùng
   `sleep()` thay cho cơ chế đồng bộ hóa thật sự).
3. Nếu 2 đoạn code không có bất kỳ quan hệ happens-before nào giữa chúng, điều gì được phép xảy
   ra? (Đáp án: compiler/CPU được phép sắp xếp lại thứ tự thực thi, và thread khác được phép nhìn
   thấy giá trị "cũ" (stale) — đây không phải "bug hiếm khi xảy ra", mà là hành vi HỢP LỆ theo đặc
   tả ngôn ngữ, có thể xảy ra bất kỳ lúc nào tùy JVM/CPU/tải hệ thống).

## Trade-off (Những điều phải đánh đổi)

1. **Hiểu JMM đòi hỏi tư duy trừu tượng hơn hẳn so với chỉ "làm theo mẫu".** Đây là đánh đổi rõ
   ràng nhất: học thuộc "cứ thêm `volatile` cho cờ boolean, thêm `synchronized` cho counter" nhanh
   hơn nhiều so với hiểu đúng bản chất happens-before. Nhưng cách học thuộc chỉ hoạt động cho ĐÚNG
   những pattern đã học — gặp tình huống mới (như ví dụ `Config` ở trên, hoặc các pattern phức tạp
   hơn ở Step 11-21), người chỉ học thuộc sẽ không tự suy luận ra được cách sửa đúng.
2. **Không phải lúc nào "thêm đồng bộ hóa cho chắc" cũng là lựa chọn tốt.** Một hệ quả thực tế của
   việc HIỂU đúng JMM: bạn sẽ nhận ra nhiều chỗ có thể AN TOÀN mà KHÔNG cần thêm `synchronized`
   (ví dụ nếu 1 object được tạo xong hoàn toàn TRƯỚC KHI `thread.start()` được gọi, và không object
   nào bị sửa sau đó, thread mới luôn thấy đúng trạng thái ban đầu nhờ happens-before của
   `start()` — không cần thêm gì nữa). Nếu chỉ "sợ sai nên thêm `synchronized` khắp nơi cho chắc",
   code sẽ chậm hơn không cần thiết và khó đọc hơn — hiểu đúng JMM giúp áp dụng đồng bộ hóa ĐÚNG
   CHỖ CẦN, không thừa không thiếu.
3. **JMM là kiến thức "đầu tư 1 lần, dùng lại mãi mãi" — nhưng chi phí học ban đầu không nhỏ.**
   So với các step khác (mỗi step có 1 API cụ thể để nhớ), Step 7 không có "API" nào để nhớ, chỉ
   có 1 MÔ HÌNH TƯ DUY cần nội hóa. Chi phí học ban đầu cao hơn (khó hình dung hơn vì không "chạy
   thử thấy ngay kết quả" như benchmark của Step 3), nhưng lợi ích áp dụng được cho MỌI tình huống
   concurrency trong tương lai — kể cả những API chưa học tới (Step 12-21), vì tất cả chúng đều
   phải tuân thủ và tận dụng đúng những quy tắc happens-before nền tảng này.
4. **Immutable object + `final` field là idiom safe publication đơn giản nhất, nhưng có thể đòi hỏi
   redesign đáng kể với code legacy.** Nhiều codebase cũ quen với kiểu "tạo object rỗng trước, set
   field dần sau" hoặc phụ thuộc mạnh vào framework binder/proxy. Chuyển sang object bất biến thường
   làm constructor dài hơn, phải gom dữ liệu sớm hơn, và có thể kéo theo thay đổi ở nhiều lớp gọi.
5. **Safe publication rất dễ bị vi phạm một cách vô tình trong framework callback hoặc dependency
   injection.** Chỉ cần một constructor start thread, đăng ký listener, lưu `this` vào registry, hoặc
   phát event quá sớm là đã tạo `this`-escape. Đây là loại lỗi cực khó bắt nếu reviewer không chủ
   động soi khái niệm "object này được publish khi nào" — nhìn bề ngoài, code vẫn có thể rất sạch và
   không hề có dòng `volatile` hay `synchronized` nào "đáng nghi".
6. **Bảo đảm của `final` field rất mạnh nhưng phạm vi của nó hẹp hơn nhiều người tưởng.** Nó chỉ nói
   về trạng thái được gán trong constructor và chỉ đúng khi không có `this`-escape. Nếu object còn
   chứa field mutable, collection mutable, hoặc tiếp tục bị chỉnh sửa sau khi publish, bạn lại quay
   về bài toán shared mutable state quen thuộc — nghĩa là vẫn phải suy luận happens-before như thường.
7. **Kết luận của Step 7**: đây là kiến thức nền không có "số liệu đo được" như các step khác, và
   điều đó hoàn toàn bình thường — không phải mọi kiến thức quan trọng đều phải chứng minh bằng
   benchmark. Giá trị của Step 7 nằm ở khả năng tự suy luận đúng khi gặp tình huống concurrency
   MỚI, chưa từng có sẵn pattern để học thuộc.