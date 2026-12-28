/* Display only known summary fields. Raw content is always kept separately. */
(function (root) {
  "use strict";
  function parseSummary(raw) {
    const fields = Object.create(null);
    for (const line of String(raw || "").split(/\r?\n/)) {
      const match = /^([A-Za-z]\w*)=(.*)$/.exec(line);
      if (match) fields[match[1]] = match[2].trim();
    }
    const system = /^(\d+)\/(\d+)$/.exec(fields.android || "");
    const display = /^(\d+)x(\d+)(?:;\s*density=(\d+))?/.exec(
      fields.display || "",
    );
    const memory = /^(\d+);\s*memoryTotal=(\d+)/.exec(
      fields.memoryAvailable || "",
    );
    const mib = (value) =>
      Math.round(Number(value) / 1048576).toLocaleString("zh-CN") + " MiB";
    const validMemory =
      memory &&
      Number.isSafeInteger(Number(memory[1])) &&
      Number.isSafeInteger(Number(memory[2]));
    return {
      device: fields.device || "设备信息未提供",
      app: fields.app || "—",
      android: system
        ? `Android ${system[1]} · API ${system[2]}`
        : fields.android || "—",
      display: display ? `${display[1]} × ${display[2]}` : "—",
      memory: validMemory ? `${mib(memory[1])} / ${mib(memory[2])}` : "—",
      created: fields.created || "—",
      problem: fields.problem || "未填写问题描述",
    };
  }
  const api = Object.freeze({ parseSummary });
  if (typeof module !== "undefined" && module.exports) module.exports = api;
  else root.BiliReport = api;
})(typeof globalThis === "undefined" ? this : globalThis);
