const { BASE_URL } = require("./common");

/**
 * Gọi POST và parse JSON với timeout rõ ràng để simulator không treo vô hạn.
 */
async function postJson(path, timeoutMs = 15000) {
  const res = await fetch(`${BASE_URL}${path}`, {
    method: "POST",
    signal: AbortSignal.timeout(timeoutMs),
  });
  if (!res.ok) {
    throw new Error(`${path} trả HTTP ${res.status}`);
  }
  return res.json();
}

/**
 * In response Spring Boot theo format dễ đọc nhưng vẫn giữ toàn bộ chi tiết đo đạc.
 */
function printResponse(label, json) {
  console.log(`\n=== ${label} ===`);
  console.log(`mode=${json.mode} elapsed=${json.elapsedMillis}ms handledBy=${json.handledByThread}`);
  console.log(JSON.stringify(json.details, null, 2));
}

module.exports = { postJson, printResponse };
