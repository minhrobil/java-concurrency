# Context Step 18 — ForkJoinPool / parallelStream / RecursiveTask: chia nhỏ CPU-bound workload đúng cách

> ⚠️ **Lưu ý về tính minh bạch của file này**: Step 18 hiện **CHƯA có code Java thật trong lab**. Mọi con số về throughput, pool size hay ngưỡng chia nhỏ trong file này chỉ là **minh họa** dựa trên đặc tính đã biết rộng rãi của workload CPU-bound và `ForkJoinPool`, **KHÔNG PHẢI số đo benchmark thật** trong `concurrency-lab`.

## 0. Khái niệm nền tảng cần biết trước

Step 18 mở ra một loại bài toán khác hẳn Step 1 và Step 16.

- **Step 1 / Step 16** chủ yếu thắng nhờ song song hóa **I/O-bound**: thread thường chờ DB, HTTP, disk.
- **Step 18** nói về **CPU-bound**: bottleneck nằm ở tính toán, không phải chờ I/O.

Phân biệt này cực kỳ quan trọng:

| Loại workload | Nghẽn ở đâu? | Cách nghĩ đúng |
| --- | --- | --- |
| I/O-bound | thread ngồi chờ mạng/DB/file | có thể có nhiều task hơn số core |
| CPU-bound | CPU phải thật sự tính toán liên tục | pool thường nên gần số core |

`parallelStream()` là cánh cửa dễ nhất để vào thế giới CPU parallelism:

```java
long total = orders.parallelStream()
        .mapToLong(Order::amount)
        .sum();
```

Nhưng đằng sau sự tiện lợi đó là một sự thật ít người mới để ý: mặc định nó dùng **`ForkJoinPool.commonPool()`**, tức **một pool toàn cục dùng chung cho cả JVM**. Nếu trong cùng ứng dụng còn chỗ khác cũng dùng `parallelStream()` hoặc submit CPU task vào common pool, các workload sẽ tranh nhau cùng một nhóm worker.

Khi cần kiểm soát rõ hơn, ta đi xuống mức thấp hơn:

- `ForkJoinPool`
- `RecursiveTask<V>` nếu có kết quả
- `RecursiveAction` nếu không trả kết quả

## Situation

Service cần tính tổng doanh thu từ một tập dữ liệu rất lớn, ví dụ hàng triệu order record đã nằm sẵn trong memory. Đây là bài toán **tính toán thuần**, không phải "gọi 3 API chờ nhau" như Step 16. Team muốn tận dụng nhiều CPU core để giảm thời gian xử lý batch.

Một lập trình viên thấy `parallelStream()` rất tiện nên muốn áp dụng ở mọi nơi. Người khác thận trọng hơn: nếu đây là code nằm ngay trong request thread của web server, và trong cùng JVM có nhiều đoạn khác cũng dùng common pool, việc "tiện quá mức" có thể tạo ra tranh chấp khó nhìn thấy.

## Task

Mục tiêu của Step 18 là:

1. nhận ra đâu là bài toán CPU-bound thật sự,
2. biết khi nào `parallelStream()` là đủ,
3. và khi nào nên viết `RecursiveTask` với `ForkJoinPool` riêng để có quyền kiểm soát sâu hơn.

## Action

### 1. `parallelStream()` — lối vào nhanh, ít ceremony

Ưu điểm của `parallelStream()` là gần như không phải tự quản lý gì:

```java
long total = orders.parallelStream()
        .mapToLong(Order::amount)
        .sum();
```

Rất phù hợp khi:

- phép tính thuần, không side effect,
- dữ liệu đã ở memory,
- team muốn code ngắn, dễ đọc,
- và chấp nhận dùng common pool.

### 2. `RecursiveTask` + `ForkJoinPool` — nhiều quyền kiểm soát hơn

Khi cần tự quyết định **ngưỡng chia nhỏ** (`THRESHOLD`), tự chọn **pool riêng**, hoặc muốn tránh common pool, ta đi xuống mức explicit hơn:

```java
class SumTask extends RecursiveTask<Long> {
    private static final int THRESHOLD = 1_000;
    private final long[] data;
    private final int start;
    private final int end;

    @Override
    protected Long compute() {
        int length = end - start;
        if (length <= THRESHOLD) {
            long sum = 0;
            for (int i = start; i < end; i++) {
                sum += data[i];
            }
            return sum;
        }
        int mid = start + length / 2;
        SumTask left = new SumTask(data, start, mid);
        SumTask right = new SumTask(data, mid, end);

        left.fork();
        long rightResult = right.compute();
        long leftResult = left.join();
        return leftResult + rightResult;
    }
}
```

Điểm hay ở mô hình này là work-stealing: worker nào xong việc sớm có thể "ăn cắp" nhánh từ worker khác để giữ CPU bận đều hơn.

### 3. Bảng so sánh bắt buộc: `parallelStream()` vs `RecursiveTask`

| Tiêu chí | `parallelStream()` | `RecursiveTask` + `ForkJoinPool` |
| --- | --- | --- |
| Độ dễ dùng | rất cao | thấp hơn, phải viết nhiều code |
| Kiểm soát pool | ít, thường dùng common pool | cao, có thể tạo pool riêng |
| Kiểm soát ngưỡng chia nhỏ | hầu như không rõ ràng | rõ ràng qua `THRESHOLD` |
| Phù hợp demo/học nhanh | rất hợp | hợp khi cần hiểu sâu |
| Rủi ro lạm dụng | cao vì "dễ quá nên dùng khắp nơi" | thấp hơn vì viết đã thấy tốn công |

### 4. Cạm bẫy nổi tiếng phải nhớ

**Không submit task có blocking I/O vào common `ForkJoinPool`** rồi kỳ vọng mọi CPU task khác vẫn ổn. Lý do:

- `parallelStream()` mặc định dùng chung common pool toàn cục,
- blocking I/O giữ worker lâu nhưng không tạo ra giá trị CPU,
- nếu nhiều chỗ cùng làm vậy, CPU task thật sự có thể bị đói worker.

Đây là lý do plan.md nhấn mạnh: **dùng nhầm loại pool cho sai workload sẽ phản tác dụng**.

## Result

Vì lab chưa có code Step 18 thật, kết quả ở đây là **khung kỳ vọng minh họa**, không phải benchmark:

| Kịch bản | Cách tiếp cận hợp lý hơn | Lý do |
| --- | --- | --- |
| Tính tổng/mapping trên mảng lớn trong memory | `parallelStream()` hoặc `ForkJoinPool` | dữ liệu thuần CPU, chia nhỏ được |
| Tính toán đặc thù, cần kiểm soát ngưỡng chia | `RecursiveTask` | cần quyền kiểm soát chia/ghép |
| Gọi DB/API chậm | **không nên** dùng common `ForkJoinPool` | đó là I/O-bound, không phải CPU-bound |
| Request web có thể gặp task blocking lâu | pool riêng hoặc virtual thread | tránh làm common pool bị kẹt |

Nếu sau này có code benchmark thật, nên đo ít nhất 3 trục:

1. sequential stream vs parallel stream,
2. parallel stream vs `ForkJoinPool` riêng,
3. common pool bị nhiễu khi có blocking task chen vào.

## Trade-off

1. **`parallelStream()` thắng lớn ở sự tiện lợi, nhưng ít kiểm soát.** Đây là API rất hấp dẫn vì gần như "thêm 1 chữ là xong", nhưng chính sự dễ dùng đó khiến người ta quên mất pool thật sự nằm ở đâu và ai khác đang dùng nó.
2. **`RecursiveTask` kiểm soát tốt hơn nhưng chi phí tư duy cao hơn nhiều.** Bạn phải tự chọn `THRESHOLD`, tự suy nghĩ cách chia nhánh, ghép kết quả, thậm chí tự benchmark để tránh chia quá vụn. Nếu bài toán chỉ là `sum()`/`map()` cơ bản, độ phức tạp thêm vào có thể không đáng.
3. **Chia nhỏ quá nhiều có thể còn chậm hơn chạy tuần tự.** Nếu mỗi mảnh việc quá bé, overhead fork/join, enqueue/dequeue và combine có thể lớn hơn phần CPU tiết kiệm được. Đây là lý do ngưỡng `THRESHOLD` không bao giờ là con số "đúng cho mọi nơi".
4. **Common pool là tài nguyên chung, không phải sandbox riêng của request hiện tại.** Một endpoint dùng `parallelStream()` "cho nhanh" có thể vô tình làm chậm job analytics, cache warmup, hoặc đoạn code khác cũng đang ăn common pool. Đây là rủi ro kiến trúc, không phải bug cú pháp.
5. **ForkJoinPool rất hợp cho CPU-bound, nhưng là lựa chọn tệ cho blocking I/O.** Khi worker bị giữ bởi network/file/DB, mô hình work-stealing không phát huy thế mạnh; ngược lại còn làm pool CPU trở nên thiếu worker. Với I/O-bound, tư duy của Step 16, Step 17 hoặc Step 20 phù hợp hơn nhiều.
