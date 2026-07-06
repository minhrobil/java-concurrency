const autocannon = require("autocannon");

// URL gốc của Spring Boot app - có thể override qua biến môi trường BASE_URL nếu cần
const BASE_URL = process.env.BASE_URL || "http://localhost:8080";

/**
 * Kiểm tra nhanh 1 endpoint có tồn tại hay không (không phải 404) TRƯỚC khi bắn tải thật.
 * Vì mỗi lần chỉ 1 step được bật qua Spring profile (xem application-stepN.yml), gọi nhầm
 * simulator của step chưa được bật sẽ luôn nhận 404 - hàm này giúp báo lỗi rõ ràng ngay từ
 * đầu thay vì để autocannon chạy hết 8-10s rồi mới thấy toàn non2xx, gây khó hiểu.
 *
 * @param {string} path        Đường dẫn cần kiểm tra tồn tại.
 * @param {string} expectedProfile Tên profile cần bật để endpoint này tồn tại (chỉ để in log).
 */
async function assertEndpointExists(path, expectedProfile) {
  const res = await fetch(`${BASE_URL}${path}`, { method: "POST" });
  if (res.status === 404) {
    console.error(
      `\n[LỖI] Endpoint ${path} trả về 404 - có thể app KHÔNG chạy với profile "${expectedProfile}".\n` +
        `Hãy chạy app bằng: java -jar target\\concurrency-lab-1.0.0.jar --spring.profiles.active=${expectedProfile}\n` +
        `hoặc set $env:LAB_STEP_PROFILE="${expectedProfile}" trước khi "podman-compose up -d --build".\n`
    );
    process.exit(1);
  }
}

/**
 * Bắn 1 đợt load test bằng autocannon vào 1 path cụ thể, in ra bảng tóm tắt
 * latency/throughput/lỗi ngắn gọn để dễ so sánh buggy vs fixed.
 *
 * @param {string} label   Tên hiển thị trên console (ví dụ "STEP 1 - BUGGY").
 * @param {string} path    Đường dẫn URL cần gọi, ví dụ "/api/step1/buggy/place-order".
 * @param {object} options Tùy chọn bổ sung cho autocannon (connections, duration, ...).
 */
async function runLoadTest(label, path, options = {}) {
  console.log(`\n=== ${label} ===`);
  console.log(`POST ${BASE_URL}${path}`);

  const result = await autocannon({
    url: `${BASE_URL}${path}`,
    method: "POST",
    connections: options.connections || 20, // số "client" ảo bắn request đồng thời
    duration: options.duration || 10, // thời gian chạy test (giây)
    pipelining: 1, // mỗi connection chờ response xong mới gửi request tiếp theo
    ...options, // cho phép override các giá trị mặc định ở trên
  });

  // Trích các số liệu quan trọng nhất từ kết quả autocannon để in gọn ra console
  const { latency, requests, errors, timeouts, non2xx } = result;

  console.log(
    [
      `requests: total=${requests.total} avgRps=${requests.average}`,
      `latency: avg=${latency.average}ms p50=${latency.p50}ms p95=${latency.p97_5}ms p99=${latency.p99}ms max=${latency.max}ms`,
      `errors=${errors} timeouts=${timeouts} non2xx=${non2xx}`,
    ].join("\n")
  );

  return result;
}

module.exports = { runLoadTest, assertEndpointExists, BASE_URL };
