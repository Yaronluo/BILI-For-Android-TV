const { test } = require("node:test");
const assert = require("node:assert/strict");
const { parseSummary } = require("./report-format.js");
test("v2 report fields become readable values without confusing logical screen and physical panel", () => {
  const result = parseSummary(
    "device=Google AOSP TV on x86\r\napp=1.30.1-beta(152)\r\nandroid=14/34\r\ndisplay=1920x1080; density=320\r\nmemoryAvailable=425533440; memoryTotal=1014206464; lowMemory=false\r\nproblem=问题反馈",
  );
  assert.equal(result.device, "Google AOSP TV on x86");
  assert.equal(result.app, "1.30.1-beta(152)");
  assert.equal(result.android, "Android 14 · API 34");
  assert.equal(result.display, "1920 × 1080");
  assert.equal(result.memory, "406 MiB / 967 MiB");
});
test("legacy and incomplete summaries keep unknown fields unknown", () => {
  const result = parseSummary(
    "legacy diagnostic content\nandroid=unknown\nmemoryAvailable=not-a-number\ndisplay=unknown",
  );
  assert.equal(result.device, "设备信息未提供");
  assert.equal(result.app, "—");
  assert.equal(result.android, "unknown");
  assert.equal(result.memory, "—");
  assert.equal(result.display, "—");
  assert.equal(parseSummary(null).problem, "未填写问题描述");
});
test("untrusted report values remain text and do not pollute prototypes", () => {
  const result = parseSummary(
    "__proto__=polluted\ndevice=<img src=x onerror=alert(1)>\napp=before\napp=after\nmemoryAvailable=999999999999999999999; memoryTotal=1",
  );
  assert.equal(result.device, "<img src=x onerror=alert(1)>");
  assert.equal(result.app, "after");
  assert.equal(result.memory, "—");
  assert.equal({}.polluted, undefined);
});
