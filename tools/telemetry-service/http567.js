(function (root) {
  "use strict";
  const labels = {
    track: {audio: "音频", video: "视频", muxed: "音视频合流", unknown: "未识别轨道"},
    cdn: {mcdn: "MCDN", upos: "UPOS", bilivideo: "B站媒体域", other: "其他类别", unknown: "未识别类别"},
    phase: {initial: "首次线路", backup: "切备用", refresh: "刷新取址", downgrade: "降画质", retry: "手动重试", quality: "手动换画质", lifecycle: "后台返回", give_up: "自动恢复耗尽"},
    outcome: {progress_30s: "观察到连续播放进度30秒", gave_up: "恢复耗尽后未确认继续播放", user_exit: "用户离开播放，观察结束", background: "切至后台，观察结束", paused: "暂停期间观察结束", timeout: "120秒内未确认连续播放"},
    protocol: {h1: "HTTP/1", h2: "HTTP/2", other: "其他协议", unknown: "协议未知"},
    responseType: {json: "JSON", html: "HTML", binary: "二进制", video: "视频类型", audio: "音频类型", other: "其他类型", unknown: "类型未知"},
    responseSize: {empty: "空响应", small: "小于1KiB", medium: "1–64KiB", large: "至少64KiB", unknown: "长度未知"},
  };
  const label = (kind, value) => labels[kind]?.[value] || "未知";
  function requestLine(r) {
    return [`+${(r.atMs / 1000).toFixed(1)}秒`, label("track", r.track), label("cdn", r.cdn),
      `节点${r.node || "未知"}/地址${r.route || "未知"}`, label("phase", r.phase),
      r.range ? "有Range" : "无Range", label("protocol", r.protocol), r.status ? `HTTP ${r.status}` : "未收到HTTP响应",
      label("responseType", r.responseType), label("responseSize", r.responseSize)].join(" · ");
  }
  function timeline(d) {
    return [...(d.requests || []).map(r => ({atMs: r.atMs, text: requestLine(r)})),
      ...(d.actions || []).map(a => ({atMs: a.atMs, text: `+${(a.atMs / 1000).toFixed(1)}秒 · ${label("phase", a.kind)}`}))]
      .sort((a, b) => a.atMs - b.atMs).map(r => r.text).join("\n");
  }
  function csvRows(samples) {
    return [["发生时间（UTC）", "软件版本", "品牌", "型号", "诊断编号", "故障轨道", "线路类别", "恢复阶段", "Range", "协议", "观察结果", "观察毫秒", "连续推进毫秒", "画面推进已观察", "记录截断", "请求与恢复过程"],
      ...samples.map(s => {
        const d = s.diagnostic, r = d.failure;
        return [s.occurred_at, s.version, s.brand, s.model, d.trace, label("track", r.track), label("cdn", r.cdn),
          label("phase", r.phase), r.range ? "有" : "无", label("protocol", r.protocol), label("outcome", d.outcome),
          d.observedMs, d.stableMs, d.videoObserved ? "是" : "否", d.truncated ? "是" : "否", timeline(d)];
      })];
  }
  const api = Object.freeze({label, requestLine, timeline, csvRows});
  if (typeof module !== "undefined" && module.exports) module.exports = api;
  else root.BiliHttp567 = api;
})(typeof globalThis === "undefined" ? this : globalThis);
