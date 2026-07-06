# Context Step 13 — Cache dùng chung phải đúng dưới tải: `ConcurrentHashMap`

> ⚠️ **Lưu ý về tính trung thực của file này**: Step 13 hiện CHƯA có code Java thật trong
> `concurrency-lab`. Mọi mô tả kiểu "50 thread cùng gọi", "throughput cao hơn", "giảm số lần load
> DB" trong file này chỉ là **minh họa** dựa trên hành vi đã được biết rộng rãi của `HashMap`,
> `Collections.synchronizedMap` và `ConcurrentHashMap`, **KHÔNG PHẢI số đo benchmark đã chạy trong
> lab**. Khi step có implementation thật, phần Result phải được thay bằng số liệu stress test thật.

## 0. Khái niệm nền tảng cần biết trước

- **Nhắc lại Step 3**: bug concurrency không nhất thiết phải crash. Có những bug dữ liệu sai âm thầm,
  ví dụ nhiều thread cùng `count++` làm mất update. Với collection cũng vậy: sai có thể là mất entry,
  đọc thấy trạng thái cũ, hoặc logic cache load lặp lại nhiều lần.
- **Vì sao `HashMap` thường là điểm nổ đầu tiên?** Vì cache nội bộ là thứ hầu như service nào cũng có:
  token, session, product, config, rate-limit bucket... Người mới thường viết `new HashMap<>()`
  theo phản xạ rồi dùng chung giữa nhiều thread.
- **`Collections.synchronizedMap` là gì?** Đây là cách "bọc nhanh" 1 `Map` hiện có bằng 1 lock
  chung. Mọi thao tác đọc/ghi đều đi qua cùng 1 cánh cửa `synchronized`.
- **`ConcurrentHashMap` khác ở đâu?** Nó được thiết kế riêng cho concurrent access: ý tưởng cốt lõi là
  tránh 1 lock chung cho toàn bộ map. Ở mức triển khai hiện đại, JDK dùng kết hợp **CAS** và lock ở
  mức bucket/bin thích hợp; nói theo trực giác, nhiều thread đụng vào các vùng dữ liệu khác nhau có
  thể tiến song song hơn rất nhiều so với `synchronizedMap`.
- **Một hiểu lầm rất phổ biến**: "đã dùng `ConcurrentHashMap` thì mọi đoạn code xung quanh đều tự
  động atomic". Không đúng. Atomicity chỉ được đảm bảo cho đúng operation mà API cung cấp
  (`putIfAbsent`, `computeIfAbsent`, `compute`, ...), không phải cho cả chuỗi 5 bước business bạn tự
  viết ngoài nó.

## Situation

Đội product detail muốn giữ cache product trong memory để giảm số lần gọi DB. Bản đầu tiên trông rất
tự nhiên:

```java
Map<String, Product> cache = new HashMap<>();
```

Ban đầu traffic thấp nên không ai thấy gì bất thường. Nhưng khi nhiều request cùng đọc/ghi cache:

- request A đang load `P1` từ DB rồi `put`,
- request B cũng đang load `P1`,
- request C đang refresh `P2`,
- request D đang iterate để xuất snapshot debug,

thì `HashMap` thường không còn là "1 cái hộp an toàn" nữa. Tệ hơn, bug ở đây thường không lộ ngay
bằng 1 stack trace đẹp; nó có thể là dữ liệu cache thiếu, load DB lặp lại quá nhiều, hoặc exception
chỉ thỉnh thoảng mới xuất hiện.

## Task

Mục tiêu của Step 13 là chọn đúng collection cho shared cache. Không chỉ có 1 đáp án:

1. **Giữ `HashMap` và bọc thêm đồng bộ hóa bên ngoài**.
2. **Dùng `Collections.synchronizedMap`** như cách vá nhanh cho code cũ.
3. **Dùng `ConcurrentHashMap`** với các operation atomic có sẵn.

Đây là bài học rất quan trọng: cùng 1 mục tiêu "map an toàn cho nhiều thread", nhưng **độ scale** và
**độ thanh lịch của API** khác nhau rõ rệt.

## Action

### 1. Bảng so sánh 3 cách cho cùng 1 mục tiêu "map dùng chung an toàn"

| Cách | Đúng về thread-safety? | Mức song song | Khi nào ổn | Khi nào bắt đầu đau |
| --- | --- | --- | --- | --- |
| `HashMap` thường | Không | Cao theo nghĩa "ai cũng chạy", nhưng sai dữ liệu | Chỉ khi map là local variable của 1 thread | Dùng chung giữa nhiều thread |
| `Collections.synchronizedMap(new HashMap<>())` | Có | Thấp vì 1 lock chung | Sửa nhanh code cũ, tranh chấp thấp | Nhiều thread đọc/ghi cùng lúc |
| `ConcurrentHashMap` | Có | Cao hơn vì tránh 1 lock chung | Cache dùng chung, read/write concurrent | Khi business cần atomicity vượt ra ngoài 1 operation map |

### 2. `synchronizedMap`: đúng nhưng thô

```java
Map<String, Product> cache = Collections.synchronizedMap(new HashMap<>());
```

Điểm mạnh của cách này là rất dễ áp dụng cho code cũ: gần như không phải đổi kiểu dữ liệu và logic
gọi `get/put`. Nhưng toàn bộ map dùng **1 lock duy nhất**, nên:

- 2 reader ở 2 key khác nhau vẫn chờ nhau,
- 1 writer ở key `P999` vẫn chặn reader đang đọc `P1`,
- throughput dưới tải cao thường không đẹp.

### 3. `ConcurrentHashMap`: collection được thiết kế cho concurrency

```java
ConcurrentHashMap<String, Product> cache = new ConcurrentHashMap<>();

public Product getProduct(String id) {
    return cache.computeIfAbsent(id, this::loadProductFromDb);
}
```

Điểm đáng học nhất không chỉ là "map an toàn", mà là **API atomic đúng bài toán cache**:

- `computeIfAbsent` tránh pattern lỗi thời `if (get == null) { put(...) }`,
- nhiều thread cùng hỏi `P1` không còn phải tự viết check-then-put thủ công,
- logic load chỉ gói lại trong đúng 1 API thay vì rải đồng bộ hóa khắp nơi.

### 4. Vì sao `ConcurrentHashMap` thường nhanh hơn?

Không phải vì nó "bỏ hết lock", mà vì nó tránh cách nghĩ "1 lock bảo vệ cả map". Trực giác đúng cần
giữ là:

- `synchronizedMap` = **1 hàng đợi chung** cho mọi key;
- `ConcurrentHashMap` = **nhiều điểm đồng bộ nhỏ hơn** + **CAS cho các cập nhật thích hợp**.

Do đó, thread ghi `P1` và thread ghi `P2` có nhiều cơ hội tiến song song hơn, thay vì chen nhau ở 1
cửa duy nhất.

## Result

Vì Step 13 chưa có stress test thật trong lab, Result ở đây chỉ nên hiểu là **kỳ vọng hành vi**:

| Kịch bản minh họa | `HashMap` thường | `synchronizedMap` | `ConcurrentHashMap` |
| --- | --- | --- | --- |
| 50 thread cùng đọc/ghi nhiều key | Có thể sai dữ liệu / exception | Đúng nhưng xếp hàng mạnh | Đúng và scale tốt hơn |
| 50 thread cùng gọi `getProduct("P1")` | Dễ load DB lặp lại và race | Vẫn có thể phải tự viết lock ngoài cho check-then-put | `computeIfAbsent` là API tự nhiên nhất |
| Code review | Nhìn đơn giản nhưng nguy hiểm nếu shared | Dễ hiểu, dễ vá nhanh | Cần hiểu đúng semantic của từng method atomic |

Một chi tiết phải nói thật cho chính xác: plan.md mô tả `ConcurrentHashMap` theo trực giác "chia
phân vùng". Cách hiểu này **đúng về ý tưởng sư phạm**: nó không dùng 1 lock chung như
`synchronizedMap`. Ở JDK hiện đại, hiện thực bên trong tinh vi hơn, kết hợp CAS và locking cục bộ ở
mức bucket/bin thay vì một mô hình "segment" đơn giản duy nhất. Điều người học cần nhớ là **độ song
song cao hơn nhờ không gom mọi thao tác về 1 lock chung**.

## Trade-off

1. **`ConcurrentHashMap` không thay thế mọi loại atomicity ở tầng business**. Ví dụ "nếu key A có
   thì cập nhật key B, rồi cộng thêm 1 counter ngoài map" vẫn là 1 giao dịch nhiều bước; map thread-
   safe không tự làm cả chuỗi đó thành atomic. Khi cần bất biến liên-key hoặc liên-object, bạn vẫn
   phải thiết kế đồng bộ hóa ở tầng cao hơn.
2. **Iterator của `ConcurrentHashMap` là weakly consistent, không phải snapshot bất biến tuyệt đối**.
   Nghĩa là đang iterate thì thread khác vẫn có thể update map; iterator không ném
   `ConcurrentModificationException` như nhiều collection thường, nhưng kết quả đọc ra là "ảnh đủ
   dùng để quan sát", không phải "ảnh chụp nguyên tử chính xác tới từng nanosecond". Đây là đánh đổi
   rất thực tế giữa scale và tính "đóng băng" dữ liệu.
3. **`ConcurrentHashMap` không cho `null` key/value**. Với `HashMap`, `null` đôi khi được dùng như 1
   tín hiệu "chưa có dữ liệu". Sang `ConcurrentHashMap`, team phải biểu đạt trạng thái này bằng cách
   khác (`Optional`, object sentinel, hoặc thiết kế API rõ hơn). Đây là giá phải trả để semantic
   concurrent của map bớt mơ hồ.
4. **Hot key vẫn có thể thành điểm nghẽn**. Dù map tổng thể scale tốt hơn, nếu 90% traffic đều đụng
   đúng 1 key `P1` thì mọi tối ưu "song song ở nhiều bucket khác nhau" gần như không còn ý nghĩa.
   Khi đó bottleneck không còn là "loại map" nữa mà là bản thân mô hình dữ liệu hoặc access pattern.
5. **`Collections.synchronizedMap` chưa hẳn vô dụng**. Nó vẫn đáng dùng khi cần bọc nhanh 1 map cũ ở
   khu vực tranh chấp thấp, hoặc khi code legacy phụ thuộc mạnh vào interface `Map` hiện tại và team
   muốn vá correctness trước rồi mới tối ưu sau. Bài học đúng không phải "mọi nơi phải đổi sang
   `ConcurrentHashMap`", mà là hiểu rõ vì sao `ConcurrentHashMap` là mặc định tốt hơn cho shared
   cache dưới tải concurrent.
