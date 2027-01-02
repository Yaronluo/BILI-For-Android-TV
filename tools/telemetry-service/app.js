"use strict";
let signedIn = false,
  data = null,
  generation = 0,
  activeController = null,
  nextRefresh = 0;
let channel = "production",
  page = "overview",
  chartRows = [],
  hoverIndex = -1,
  appliedQuery = "";
let onlineController = null,
  onlineGeneration = 0,
  onlineBusy = false,
  nextOnlineRefresh = 0;
const $ = (id) => document.getElementById(id);
const fmt = (n) => Number(n || 0).toLocaleString("zh-CN");
const pct = (n, d) => (d ? ((100 * n) / d).toFixed(1) + "%" : "—");
const iso = (d) => d.toISOString().slice(0, 10);
const channelNames = {
  production: "正式版",
  beta: "Beta",
  debug: "Debug",
  unknown: "旧版未分类",
};
const environmentNames = {
  physical: "实体设备",
  emulator: "模拟器",
  unknown: "未知",
};
const pageNames = {
  overview: "使用概览",
  quality: "播放质量",
  audience: "版本与设备",
  receiving: "接收状态",
  diagnostics: "问题报告",
};
const kindNames = {
  active: "使用软件",
  playback: "播放统计",
  playback_error: "播放错误",
  crash: "软件崩溃",
};
const filters = ["version", "brand", "model", "android"];
const helpCopy = {
  "online": [
    "当前在线设备",
    "最近2分钟仍向服务器发送在线确认的设备。同一台重复发送，只算1台；离开软件或断网后，最多约2分钟才会减少。",
    "只显示上方筛选范围内的设备。例如选“模拟器”时，实体电视不会计入。这里不跟随历史日期，网页每10秒更新一次。"
  ],
  "overview": [
    "使用概览",
    "看这段时间有多少设备使用过软件、多少设备第一次传回统计，以及后来有没有继续使用。",
    "设备按软件的安装记录区分，重复打开不会重复算；重装或清除数据可能产生新记录。这里不是实际人数，也不是下载量。"
  ],
  "quality": [
    "播放质量",
    "看已统计的播放次数、其中多少次发生终态播放失败，以及平均要等多久才出现画面。",
    "新版仅把自动恢复放弃、真正弹出错误页的终态失败算作播放错误；旧版自动恢复成功的瞬态记录默认过滤，不计入有效错误与疑似复发。"
  ],
  "playbackErrors": [
    "播放错误记录",
    "每条记录是一次影响播放的终态失败（含旧版未确认恢复的记录），展开可看错误码、发生时间、设备和代码位置。",
    "已自动恢复的旧版瞬态记录默认隐藏，不计入有效错误总数，也不会把已解决的问题重新标为疑似复发；如需核对历史波动，可勾选“显示已自动恢复”。",
    "显示最近100条，左侧最多30类。分类和搜索只查这些记录；完整的前后操作日志仍需用户在软件中确认上传。"
  ],
  "audience": [
    "版本与设备",
    "看使用过软件的设备分别装了什么应用版本、系统，以及是什么品牌、型号。点名称可以筛选。",
    "同一设备升级后可能出现在多个版本里，所以各项不能直接相加。每张图显示前10项，导出最多50项。"
  ],
  "receiving": [
    "接收状态",
    "用来确认软件的数据有没有传到服务器，不是用来统计在线人数。",
    "“24小时收到数据”是服务器收到的记录条数，一台设备可以发送很多条。普通使用统计约15分钟发送一次，播放错误会优先发送；播放统计要等播放器结束后才进入队列。"
  ],
  "diagnostics": [
    "问题报告",
    "这里收录应用自动提交和用户手动提交的完整报告。选择一份即可查看设备信息、日志和错误现场。",
    "可以按报告编号查找或下载ZIP。报告保留14天，默认查看最新正式版，跟随顶部应用版本选择；报告渠道、日期和状态可单独筛选。"
  ],
  "channels": [
    "版本渠道",
    "正式版、Beta、Debug代表软件的构建版本；模拟器装了Beta，也仍然算Beta。实体或模拟器在“运行设备”里另选。",
    "名称旁的数字跟随版本及设备筛选，不受日期范围影响。选择最新版本时，各渠道分别统计自己的最新版本。"
  ],
  "environment": [
    "运行设备",
    "“全部设备”同时看实体电视和模拟器；选其中一种时，其他设备不会显示，也不会计入在线数。",
    "早期记录没有设备类型，会放在“未知（旧数据）”。同一设备以前未知、后来明确类型时，分项可能重复，全选仍按安装记录只计一次。"
  ],
  "active": [
    "使用设备数",
    "所选日期内用过软件、并成功传回统计的设备。一台电视用了很多次，整个时间段仍只算1台。",
    "例如选近7天，有3台设备传回过统计，就显示3台；不表示此刻有3台在线。下面的涨跌是与前一个同样长的时间段比较。"
  ],
  "dau": [
    "当天使用设备",
    "所选结束日期当天用过软件、并成功传回统计的设备。同一台当天只算一次。",
    "结束日期如果选昨天，这里就是昨天的数据。下面的近7天、近30天，也都算到这个结束日期。日期按UTC计算。"
  ],
  "new": [
    "首次记录设备",
    "第一次向服务器传回统计的日期，落在所选时间里的设备。",
    "老用户更新到支持统计的版本，第一次传回数据也会计入。因此这不是新增下载量，也不一定是刚安装的新用户。"
  ],
  "total": [
    "累计记录设备",
    "跟随当前版本及设备筛选的去重设备，不受上方日期范围影响。",
    "筛选具体版本或机型时按保留的90天明细计算；全部版本且未筛选机型时使用累计安装记录。重装或清除数据可能再次计数，不是精确电视台数或真实人数。",
    "渠道接近容量上限时，服务器会释放长期未上报的设备索引，好让新设备还能接入；被释放的设备再次上报后会重新计入，但不会计为新增。"
  ],
  "trend": [
    "使用趋势",
    "“使用设备”是那一天有数据的设备数；“首次记录”是那一天第一次传回统计的设备数。",
    "同一台电视每天使用，可能在多天出现，所以不能把每天的设备数相加当作总设备数。可移动鼠标或用左右键查看某一天。"
  ],
  "retention": [
    "后续是否继续使用",
    "看第一次传回统计的设备，有没有在第二天或第8天再次使用软件并传回统计。",
    "例如2台设备都已经过了第二天，其中1台第二天又用了，显示50%。没到第二天或第8天的设备暂时不参与计算；“还没到统计日期”不等于没人再用。"
  ],
  "attempts": [
    "已统计播放次数",
    "每启动一个播放器，结束后会记录一次。例如打开一段视频再退出，通常算1次；切换画质重建播放器时，也可能再算1次。",
    "这里只包含已经成功传到服务器的记录，不是不同视频的数量。强制关闭、断电等情况可能漏记。"
  ],
  "failures": [
    "播放出错比例",
    "已统计的播放中，最终播放失败并弹出错误提示的比例。自动恢复成功（如直播追帧、切换备用线路或降画质恢复）不再计入失败。",
    "历史旧版数据可能包含中途遇错但最终恢复的记录；同一播放即使失败多次也只算一次。"
  ],
  "firstFrame": [
    "平均等待画面时间",
    "从播放器启动到第一次出现画面，平均等了多久。只计算确实出现过画面的播放。",
    "例如3次播放分别等了1秒、2秒、3秒，平均就是2秒。不包括启动播放器之前获取播放地址的等待。"
  ],
  "buffer": [
    "播放中等待占比",
    "已经出画面之后，缓冲等待占播放和等待总时长的比例。暂停和第一次加载不算。",
    "例如正常播放9秒，缓冲等了1秒，占比就是10%。这里包含已传回统计的播放记录。"
  ],
  "crashes": [
    "应用崩溃次数",
    "软件因未处理的Java或Kotlin异常退出，并且成功传回记录的次数。下方按相同问题整理，能看次数和涉及设备数。",
    "这不是播放报错次数。它不能覆盖全部系统卡死、原生崩溃或断电；更完整的原因要结合用户上传的日志。"
  ],
  "received": [
    "24小时收到数据",
    "过去24小时，服务器在当前版本和设备筛选范围内收到的新统计记录条数。重复发送同一条，不重复计数。",
    "一台电视可以发送多条，所以这个数字既不是设备数，也不是人数；它不受历史日期范围影响。"
  ],
  "latest": [
    "最近收到数据",
    "当前筛选范围内，服务器上一次收到新统计记录是什么时候。它不表示这台设备现在仍在线。",
    "这个时间不跟随历史日期范围；早期记录可能没有接收时间。"
  ],
  "connection": [
    "控制台连接",
    "“正常”表示这次网页成功连上统计服务器，不代表所有用户的软件都联网或正在上传。"
  ],
  "backup": [
    "自动备份",
    "服务器最近一次备份统计数据库的时间。每小时更新当天备份，保留7天。备份和服务器放在同一台机器上。"
  ]
};
const metricHelp = {
  使用设备数: "active",
  当天使用设备: "dau",
  首次记录设备: "new",
  累计记录设备: "total",
  已统计播放次数: "attempts",
  播放出错比例: "failures",
  平均等待画面时间: "firstFrame",
  应用崩溃次数: "crashes",
  "24小时收到数据": "received",
  最近收到数据: "latest",
  控制台连接: "connection",
  自动备份: "backup",
};
function openHelp(key) {
  const [title, ...paragraphs] = helpCopy[key];
  $("help-title").textContent = title;
  $("help-content").replaceChildren(...paragraphs.map((text) => el("p", text)));
  $("help-dialog").showModal();
}
function helpIcon() {
  return svg("svg", {
    viewBox: "0 0 16 16",
    width: 11,
    height: 11,
    fill: "none",
    stroke: "currentColor",
    "stroke-width": 1.4,
    "stroke-linecap": "round",
    "aria-hidden": "true",
  });
}
function wrapHelpButton(button, key, title) {
  button.replaceChildren();
  const icon = helpIcon();
  icon.append(
    svg("circle", { cx: 8, cy: 8, r: 6.2 }),
    svg("path", { d: "M8 7.2v3.4 M8 4.8h.01" }),
  );
  button.append(icon);
  button.title = "";
  const wrap = el("span", undefined, "help-wrap");
  const tip = el("span", undefined, "help-tip");
  tip.textContent = (helpCopy[key]?.[1] || title || "");
  wrap.append(button, tip);
  const place = () => {
    wrap.classList.toggle("flip-down", button.getBoundingClientRect().top < 120);
  };
  wrap.addEventListener("mouseenter", place);
  wrap.addEventListener("focusin", place);
  return wrap;
}
function helpButton(key, title) {
  const button = el("button", undefined, "help-button");
  button.type = "button";
  button.setAttribute("aria-label", title + "说明");
  button.onclick = () => openHelp(key);
  return wrapHelpButton(button, key, title);
}
function el(tag, text, className) {
  const n = document.createElement(tag);
  if (text !== undefined) n.textContent = text;
  if (className) n.className = className;
  return n;
}
function message(text) {
  $("message").textContent = text;
  $("message").hidden = !text;
}
function toast(text) {
  $("toast").textContent = text;
  $("toast").hidden = false;
  setTimeout(() => ($("toast").hidden = true), 3500);
}
function timeLabel(value) {
  return value
    ? new Date(value).toLocaleString("zh-CN", { hour12: false })
    : "尚无新记录";
}
function ago(value) {
  if (!value) return "尚无新记录";
  const seconds = Math.max(
    0,
    Math.floor((Date.now() - Date.parse(value)) / 1000),
  );
  return seconds < 60
    ? "刚刚"
    : seconds < 3600
      ? Math.floor(seconds / 60) + " 分钟前"
      : seconds < 86400
        ? Math.floor(seconds / 3600) + " 小时前"
        : Math.floor(seconds / 86400) + " 天前";
}
function savedFilters() {
  try {
    const saved = JSON.parse(localStorage.getItem("bili-dashboard-filters") || "{}");
    return saved?.versionPolicy === 1 ? saved : {};
  } catch {
    return {};
  }
}
function remember() {
  try {
    localStorage.setItem(
      "bili-dashboard-filters",
      JSON.stringify({
        versionPolicy: 1,
        diagnosticChannel,
        channel,
        environment: $("environment").value,
        start: $("start").value,
        end: $("end").value,
        filters: Object.fromEntries(filters.map((k) => [k, $(k).value])),
      }),
    );
  } catch {}
}
function dates(days) {
  $("end").value = iso(new Date());
  $("start").value = iso(new Date(Date.now() - (days - 1) * 86400000));
  for (const b of $("ranges").querySelectorAll("button"))
    b.classList.toggle("selected", Number(b.dataset.days) === days);
}
function query() {
  const q = new URLSearchParams({
    channel,
    start: $("start").value,
    end: $("end").value,
  });
  for (const key of filters) if ($(key).value) q.set(key, $(key).value);
  if ($("environment").value) q.set("environment", $("environment").value);
  return q;
}
function isValidDates() {
  const start = $("start").value,
    end = $("end").value,
    today = iso(new Date()),
    earliest = iso(new Date(Date.now() - 89 * 86400000));
  if (!start || !end || start > end || start < earliest || end > today) {
    message("请选择最近 90 天内的日期，开始日期不能晚于结束日期。");
    return false;
  }
  return true;
}
async function request(path, signal, q = query()) {
  const controller = new AbortController();
  let timedOut = false;
  const abort = () => controller.abort();
  if (signal?.aborted) controller.abort();
  else signal?.addEventListener("abort", abort, { once: true });
  const timer = setTimeout(() => {
    timedOut = true;
    controller.abort();
  }, 12000);
  try {
    const response = await fetch(path + "?" + q, {
      credentials: "same-origin",
      cache: "no-store",
      signal: controller.signal,
    });
    if (!response.ok) {
      if (response.status === 401) {
        clearPreparedReport();
        signedIn = false;
        document.body.classList.remove("authenticated");
        $("workspace").hidden = true;
        $("login").hidden = false;
      }
      let body = {};
      try {
        body = await response.json();
      } catch {}
      throw new Error(
        body.error ||
          (response.status === 401
            ? "登录已失效，请重新登录。"
            : "请求失败，请检查私网连接。"),
      );
    }
    return response;
  } catch (e) {
    if (timedOut) throw new Error("连接超时，请检查 WireGuard 或服务器连接。");
    throw e;
  } finally {
    clearTimeout(timer);
    signal?.removeEventListener("abort", abort);
  }
}
function table(node, headers, rows, empty = "当前条件下还没有数据。") {
  node.replaceChildren();
  const head = el("thead"),
    tr = el("tr");
  for (const h of headers) tr.append(el("th", h));
  head.append(tr);
  node.append(head);
  const body = el("tbody");
  for (const row of rows) {
    const tr = el("tr");
    for (const value of row) {
      const td = el("td");
      if (value instanceof Node) td.append(value);
      else td.textContent = String(value);
      tr.append(td);
    }
    body.append(tr);
  }
  if (!rows.length) {
    const td = el("td", empty, "empty-cell");
    td.colSpan = headers.length;
    const tr = el("tr");
    tr.append(td);
    body.append(tr);
  }
  node.append(body);
}
function metricCards(node, items) {
  $("top-logout").hidden = false;
  node.replaceChildren();
  items.forEach(([title, value, note, icon, explanation]) => {
    const card = el("div", undefined, "card"),
      top = el("div", undefined, "card-top"),
      valueNode = el("div", undefined, "card-value");
    card.title = explanation || note || "";
    top.append(el("span", title));
    if (metricHelp[title]) top.append(helpButton(metricHelp[title], title));
    const match = String(value).match(/^(.*?)(\s*(?:台|次|秒|%))$/);
    if (match) {
      valueNode.append(
        document.createTextNode(match[1]),
        el("span", match[2].trim(), "unit"),
      );
    } else valueNode.textContent = value;
    card.append(top, valueNode);
    if (note) card.append(el("div", note, "card-description"));
    node.append(card);
  });
}
function meter(value, max) {
  const p = el("progress");
  p.max = Math.max(1, max);
  p.value = value;
  p.setAttribute("aria-label", `${value} / ${max}`);
  return p;
}
function bars(node, items, key) {
  node.replaceChildren();
  if (!items.length) {
    node.append(el("div", "暂无数据", "empty-cell"));
    return;
  }
  const max = Math.max(1, ...items.map((r) => r.count));
  for (const r of items.slice(0, 10)) {
    const row = el("div", undefined, "bar-row"),
      button = el("button", String(r.name), "bar-name");
    button.title = "筛选：" + r.name;
    button.onclick = () => selectFilter(key, String(r.name));
    row.append(
      button,
      meter(r.count, max),
      el("span", fmt(r.count) + " 台", "bar-count"),
    );
    node.append(row);
  }
}
function selectFilter(key, value) {
  if (!Array.from($(key).options).some((o) => o.value === value))
    $(key).append(new Option(value, value));
  $(key).value = value;
  if (!["version", "environment"].includes(key)) {
    $("advanced").hidden = false;
    $("toggle-filters").setAttribute("aria-expanded", "true");
  }
  renderFilterChips();
  refresh();
}
function renderOptions() {
  renderVersionOptions(data.options.version, data.meta.latestVersion, channel);
  for (const key of filters.filter(k => k !== "version")) {
    const current = $(key).value,
      select = $(key),
      placeholder = select.options[0].text;
    select.replaceChildren(new Option(placeholder, ""));
    for (const value of data.options[key])
      select.append(new Option(String(value), String(value)));
    if (current && !data.options[key].map(String).includes(current))
      select.append(new Option(current, current));
    select.value = current;
  }
  renderFilterChips();
}
function renderVersionOptions(options, latest, selectedChannel) {
  const select = $("version"), current = select.value;
  select.replaceChildren(new Option(latest ? `最新版本（${latest}）` : "最新版本（暂未取得版本信息）", "latest"),
    new Option("全部版本", ""));
  for (const version of options) select.append(new Option(version, version));
  if (current && current !== "latest" && !options.includes(current)) select.append(new Option(current, current));
  select.value = current;
  $("version-scope").textContent = `${channelNames[selectedChannel] || "全部渠道"} · ` +
    (current === "latest" ? (!selectedChannel && page === "diagnostics" ? "各渠道分别查看最新版本，暂无上报时不混入旧版数据" :
      latest ? `优先查看最新版本 ${latest}，暂无上报时不混入旧版数据` : "最新版本信息暂不可用，可手动选择历史版本") : current || "全部版本（含历史数据）");
}
function renderChannels() {
  for (const b of $("channels").querySelectorAll("button")) {
    b.setAttribute("aria-pressed", String(b.dataset.channel === channel));
    b.querySelector("span").textContent = fmt(
      data.meta.channelCounts[b.dataset.channel],
    );
    b.title = $("version").value === "latest" ? `最新版本 ${data.meta.latestVersions[b.dataset.channel] || "暂无版本"}，保留明细内记录的设备` : "累计记录设备，跟随版本和设备筛选";
    b.hidden =
      b.dataset.channel === "unknown" &&
      !data.meta.channelCounts.unknown &&
      channel !== "unknown";
  }
  const note = $("channel-notice");
  note.replaceChildren();
  note.hidden = false;
  if (!data.summary.periodActive) {
    note.append(
      el("span", `${channelNames[channel]}在所选区间内暂无上报数据。`),
    );
    const available = Object.keys(channelNames).find(
      (key) => key !== channel && data.meta.channelCounts[key],
    );
    if (available) {
      const b = el(
        "button",
        `查看${channelNames[available]}数据（${data.meta.channelCounts[available]}）`,
      );
      b.onclick = () => changeChannel(available);
      note.append(b);
    }
  } else note.hidden = true;
}
function renderSummary() {
  const s = data.summary,
    newCount = data.trend.reduce((n, r) => n + r.new, 0);
  let comparison = "较上期数据不足";
  if (s.hasComparison)
    comparison = s.previousActive
      ? `较上期 ${s.periodActive >= s.previousActive ? "↑" : "↓"} ${Math.abs((100 * (s.periodActive - s.previousActive)) / s.previousActive).toFixed(1)}%`
      : s.periodActive
        ? "较上期：上期无数据"
        : "与上期均无数据";
  metricCards($("cards"), [
    ["使用设备数", fmt(s.periodActive) + " 台", comparison, "◫", "所选日期内用过软件的去重设备"],
    [
      "当天使用设备",
      fmt(s.dau) + " 台",
      `近7天 ${fmt(s.wau)} 台 · 近30天 ${fmt(s.mau)} 台`,
      "↗",
      `${data.end.slice(5)} 当天用过软件的设备`,
    ],
    ["首次记录设备", fmt(newCount) + " 台", "含老用户首次回传统计", "＋", "所选日期内第一次传回统计的设备"],
    ["累计记录设备", fmt(s.total) + " 台", "不受日期范围影响", "▥", $("version").value ? "当前版本及设备条件下，保留明细内的去重设备；不受上方日期影响" : "全部版本累计，不受日期筛选影响"],
  ]);
  $("retention").replaceChildren();
  for (const r of data.retention) {
    const row = el("div", undefined, "retention-row"),
      title = el("div", undefined, "retention-title");
    const rate = el(
      "b",
      r.eligible ? pct(r.returned, r.eligible) : "还没到期",
    );
    if (!r.eligible) rate.className = "pending";
    title.append(
      el("span", r.days === 1 ? "第二天继续使用" : "第8天继续使用"),
      rate,
    );
    row.append(
      title,
      el(
        "div",
        r.eligible
          ? `已到这一天的 ${fmt(r.eligible)} 台设备中，${fmt(r.returned)} 台再次使用`
          : "等首次记录的设备过了这一天再统计",
        "retention-sample",
      ),
      meter(r.returned, r.eligible),
    );
    $("retention").append(row);
  }
  bars($("version-bars"), data.groups.version, "version");
  $("quality-preview").replaceChildren();
  for (const [name, value, note] of [
    [
      "播放出错比例",
      pct(s.failures, s.attempts),
      `${fmt(s.failures)} 次出过错 / ${fmt(s.attempts)} 次已统计播放`,
    ],
    [
      "平均等待画面时间",
      s.firstFrames
        ? (s.firstFrameMs / s.firstFrames / 1000).toFixed(2) + " 秒"
        : "—",
      `${fmt(s.firstFrames)} 次播放成功显示画面`,
    ],
    [
      "播放中等待占比",
      pct(s.bufferMs, s.playingMs + s.bufferMs),
      "画面出现后的缓冲等待，不计暂停",
    ],
  ]) {
    const div = el("div"),
      label = el("small", name);
    label.append(
      document.createTextNode(" "),
      helpButton(metricHelp[name] || "buffer", name),
    );
    div.append(label, el("strong", value), el("p", note));
    $("quality-preview").append(div);
  }
  metricCards($("quality-cards"), [
    ["已统计播放次数", fmt(s.attempts) + " 次", "切换画质也可能增加一次", "▷", "播放器结束后传回的播放记录"],
    [
      "播放出错比例",
      pct(s.failures, s.attempts),
      `${fmt(s.failures)} 次出过错 / ${fmt(s.attempts)} 次已统计播放`,
      "!",
      "已统计的播放中，有多少次出过错误",
    ],
    [
      "平均等待画面时间",
      s.firstFrames
        ? (s.firstFrameMs / s.firstFrames / 1000).toFixed(2) + " 秒"
        : "—",
      `${fmt(s.firstFrames)} 次播放成功显示画面`,
      "◷",
      "播放器启动后，平均多久出现画面",
    ],
    ["应用崩溃次数", fmt(s.crashCount) + " 次", "只计已传回服务器的记录", "◇", "软件因未处理的异常而退出"],
  ]);
  if ($("version-quality")) {
    table(
      $("version-quality"),
      ["软件版本", "使用设备", "已统计播放", "出错比例", "平均首帧", "有效错误", "影响设备", "已过滤恢复"],
      (data.versionQuality || []).map((r) => {
        const version = el("button", r.version);
        version.onclick = () => selectFilter("version", r.version);
        return [
          version,
          fmt(r.devices),
          fmt(r.attempts),
          pct(r.failures, r.attempts),
          r.firstFrames ? (r.firstFrameMs / r.firstFrames / 1000).toFixed(2) + " 秒" : "—",
          fmt(r.effectiveErrors),
          fmt(r.errorInstalls),
          fmt(r.resumedErrors),
        ];
      }),
      "暂无版本播放质量数据",
    );
  }
  $("groups").replaceChildren();
  for (const [key, label] of [
    ["version", "应用版本"],
    ["android", "Android API"],
    ["brand", "设备品牌"],
    ["model", "设备型号"],
  ]) {
    const panel = el("section", undefined, "panel"),
      head = el("div", undefined, "panel-heading"),
      title = el("div");
    title.append(el("h2", label), el("p", `${data.groups[key].length} 种 · 数字为设备数`));
    head.append(title);
    const content = el("div");
    bars(content, data.groups[key], key);
    panel.append(head, content);
    $("groups").append(panel);
  }
}
function svg(tag, attrs, text) {
  const n = document.createElementNS("http://www.w3.org/2000/svg", tag);
  for (const [k, v] of Object.entries(attrs)) n.setAttribute(k, String(v));
  if (text !== undefined) n.textContent = text;
  return n;
}
function drawChart() {
  if (!data || page !== "overview") return;
  const root = $("chart");
  root.replaceChildren();
  const w = Math.max(280, root.clientWidth),
    h = 272,
    left = 34,
    right = w - 18,
    top = 20,
    bottom = 232;
  root.setAttribute("viewBox", `0 0 ${w} ${h}`);
  root.setAttribute("tabindex", "0");
  const mapped = new Map(data.trend.map((r) => [r.day, r]));
  chartRows = [];
  for (
    let d = new Date(data.start + "T00:00:00Z");
    iso(d) <= data.end;
    d.setUTCDate(d.getUTCDate() + 1)
  )
    chartRows.push(
      mapped.get(iso(d)) || {
        day: iso(d),
        active: 0,
        new: 0,
        attempts: 0,
        failures: 0,
      },
    );
  const max = Math.max(
      2,
      ...chartRows.map((r) => r.active),
      ...chartRows.map((r) => r.new),
    ),
    tick = Math.max(1, Math.ceil(max / 4)),
    scale = Math.ceil(max / tick) * tick,
    x = (i) =>
      chartRows.length === 1
        ? (left + right) / 2
        : left + (i * (right - left)) / (chartRows.length - 1),
    y = (n) => bottom - (n * (bottom - top)) / scale;
  for (let v = 0; v <= scale; v += tick) {
    root.append(
      svg("line", {
        x1: left,
        x2: right,
        y1: y(v),
        y2: y(v),
        stroke: "#eceef2",
        "stroke-dasharray": "3 5",
      }),
      svg(
        "text",
        {
          x: left - 10,
          y: y(v) + 3,
          "text-anchor": "end",
          fill: "#98a0ad",
          "font-size": 11,
        },
        v,
      ),
    );
  }
  const barWidth = Math.min(
    14,
    ((right - left) / Math.max(1, chartRows.length)) * 0.45,
  );
  chartRows.forEach((r, i) => {
    if (r.new)
      root.append(
        svg("rect", {
          x: x(i) - barWidth / 2,
          y: y(r.new),
          width: barWidth,
          height: bottom - y(r.new),
          rx: 3,
          fill: "#fbcddc",
        }),
      );
  });
  const points = chartRows.map((r, i) => `${x(i)},${y(r.active)}`).join(" ");
  const areaFill = svg("linearGradient", {
    id: "chart-area",
    x1: 0,
    y1: 0,
    x2: 0,
    y2: 1,
  });
  const defs = svg("defs", {});
  areaFill.append(
    svg("stop", { offset: "0%", "stop-color": "#3b6ef6", "stop-opacity": 0.18 }),
    svg("stop", { offset: "100%", "stop-color": "#3b6ef6", "stop-opacity": 0 }),
  );
  defs.append(areaFill);
  root.append(
    defs,
    svg("polygon", {
      points: `${x(0)},${bottom} ${points} ${x(chartRows.length - 1)},${bottom}`,
      fill: "url(#chart-area)",
      stroke: "none",
    }),
    svg("polyline", {
      points,
      fill: "none",
      stroke: "#3b6ef6",
      "stroke-width": 2.4,
      "stroke-linejoin": "round",
      "stroke-linecap": "round",
    }),
  );
  chartRows.forEach((r, i) => {
    if (chartRows.length < 15)
      root.append(
        svg("circle", {
          cx: x(i),
          cy: y(r.active),
          r: 3,
          fill: "#fff",
          stroke: "#3b6ef6",
          "stroke-width": 1.7,
        }),
      );
  });
  const indices = [
    ...new Set([
      0,
      Math.floor((chartRows.length - 1) / 2),
      chartRows.length - 1,
    ]),
  ];
  for (const i of indices)
    root.append(
      svg(
        "text",
        {
          x: x(i),
          y: 256,
          "text-anchor":
            i === 0 ? "start" : i === chartRows.length - 1 ? "end" : "middle",
          fill: "#98a0ad",
          "font-size": 11,
        },
        chartRows[i].day.slice(5),
      ),
    );
  $("period-label").textContent = `${data.start} — ${data.end} · UTC`;
  $("chart-caption").textContent = "同一台设备一天只算一次";
  root.onpointermove = (e) => {
    const bounds = root.getBoundingClientRect(),
      px = ((e.clientX - bounds.left) * w) / bounds.width;
    showPoint(
      Math.round(
        ((px - left) / (right - left)) * Math.max(0, chartRows.length - 1),
      ),
    );
  };
  root.onpointerleave = () => {
    $("chart-tooltip").hidden = true;
  };
  root.onkeydown = (e) => {
    if (["ArrowLeft", "ArrowRight"].includes(e.key)) {
      e.preventDefault();
      showPoint(hoverIndex + (e.key === "ArrowRight" ? 1 : -1));
    }
  };
  table(
    $("trend"),
    ["日期（UTC）", "使用设备数", "首次记录设备", "已统计播放次数", "出过错的播放次数"],
    chartRows
      .slice()
      .reverse()
      .map((r) => [r.day, r.active, r.new, r.attempts, r.failures]),
  );
}
function showPoint(index) {
  hoverIndex = Math.max(0, Math.min(chartRows.length - 1, index));
  const r = chartRows[hoverIndex];
  $("chart-tooltip").textContent =
    `${r.day} · UTC\n使用设备 ${fmt(r.active)} 台　首次记录 ${fmt(r.new)} 台\n已统计播放 ${fmt(r.attempts)} 次`;
  $("chart-tooltip").hidden = false;
}
function renderCrashes() {
  const search = $("crash-search").value.toLowerCase(),
    rows = data.crashes.filter((r) =>
      (!$('issue-state-filter')?.value||r.issue?.status===$('issue-state-filter').value)&&[r.exception, r.fingerprint, r.version, r.brand, r.model]
        .join(" ")
        .toLowerCase()
        .includes(search),
    );
  table(
    $("crashes"),
    ["崩溃原因 / 相同问题编号", "版本", "设备", "崩溃次数", "涉及设备数"],
    rows.map((r) => {
      const name = el("div");
      name.append(
        el("div", r.exception),
        el("small", r.fingerprint.slice(0, 16)),
      );
      if(r.issue) name.append(errorWorkflow(r.issue));
      const version = el("button", r.version);
      version.onclick = () => selectFilter("version", r.version);
      return [
        name,
        version,
        r.brand + " " + r.model,
        fmt(r.count),
        fmt(r.installs),
      ];
    }),
    "没有匹配的崩溃记录",
  );
}
const errorCategories = {network: "网络 / 读取", source: "媒体解析", decoder: "解码", audio: "音频", drm: "DRM", other: "其他"};
let selectedErrorFingerprint = "";
function errorTitle(r) {
  if (r.http_status) return `HTTP ${r.http_status} · ${r.code}`;
  return `${errorCategories[r.category] || "其他"}错误 · ${r.code}`;
}
function errorHint(r) {
  if (r.code === 2005) return "本地或媒体资源不存在，可结合完整日志核对资源读取路径。";
  if (r.http_status === 403) return "服务器拒绝访问，可结合完整日志核对播放授权和资源有效期。";
  if (r.http_status === 404) return "资源不存在，可核对资源是否失效。";
  if (r.http_status >= 500) return "上游服务错误，可观察是否集中在同一时间。";
  return {
    network: "优先核对资源读取、连接、超时和 HTTP 状态；精简记录不包含请求地址。",
    source: "优先核对媒体格式、封装和解析兼容性。",
    decoder: "优先比较机型、系统和应用版本，核对解码兼容性。",
    audio: "优先核对设备音频输出和格式兼容性。",
    drm: "优先核对内容授权及设备 DRM 支持。",
    other: "结合调用位置排查；需要前后操作时请用户上传完整日志。",
  }[r.category] || "结合精简调用栈排查。";
}
function renderPlaybackErrors() {
  const rows = data.playbackErrors || [], category = $("error-category").value,
    search = $("error-search").value.trim().toLowerCase(),
    includeRecovered = Boolean($("error-include-recovered")?.checked),
    sortBy = $("error-sort")?.value || "installs";
  const visibleGroups = (data.playbackErrorGroups || []).filter(r => includeRecovered || r.count > 0)
    .slice()
    .sort((a, b) => sortBy === "count"
      ? (b.count - a.count) || (b.installs - a.installs) || ((b.resumedCount || 0) - (a.resumedCount || 0))
      : (b.installs - a.installs) || (b.count - a.count) || ((b.resumedCount || 0) - (a.resumedCount || 0)));
  if (!visibleGroups.some(r => r.fingerprint === selectedErrorFingerprint)) selectedErrorFingerprint = "";
  const state=$('issue-state-filter')?.value||'';
  const matches = r => (includeRecovered || r.evidence?.recovery !== "resumed") &&
    (!state||(data.playbackErrorGroups||[]).find(g=>g.fingerprint===r.fingerprint)?.issue?.status===state)&&(!category || r.category === category) && (!selectedErrorFingerprint || r.fingerprint === selectedErrorFingerprint) &&
    [r.code, r.http_status, r.exception, r.fingerprint, r.version, r.brand, r.model, r.evidence?.build, r.evidence?.recovery, ...(r.frames || [])].join(" ").toLowerCase().includes(search);
  const visible = rows.filter(matches).sort((a, b) => String(b.occurred_at || "").localeCompare(String(a.occurred_at || ""))),
    total = data.summary.playbackErrorCount || 0,
    recovered = data.summary.playbackRecoveredCount || 0,
    recoveredNote = recovered ? `（另有 ${fmt(recovered)} 条已自动恢复记录${includeRecovered ? "已显示" : "已过滤"}）` : "";
  $("playback-error-count").textContent = `有效错误 ${fmt(total)} 条，涉及 ${fmt(data.summary.playbackErrorInstalls)} 台设备${recoveredNote} · 最近 ${rows.length} 条中匹配 ${visible.length} 条`;
  const groups = $("playback-error-groups"); groups.replaceChildren();
  for (const r of visibleGroups.filter(r => (!state||r.issue?.status===state)&&(!category || r.category === category))) {
    const b = el("button", undefined, "error-group");
    const statusText = r.issue ? ` · ${stateLabels[r.issue.status] || '待处理'}` : "";
    const concentrated = r.installs > 0 && r.installs <= 2 && r.count >= r.installs * 50 ? " · 单设备集中" : "";
    const countText = r.count > 0
      ? `${fmt(r.installs)} 台 / ${fmt(r.count)} 次${r.resumedCount ? ` · 已恢复 ${fmt(r.resumedCount)}` : ""}${concentrated}${statusText}`
      : `仅自动恢复 ${fmt(r.resumedCount || 0)} 次${statusText}`;
    b.append(el("strong", `${errorCategories[r.category]} · ${r.code}${r.httpStatus ? ' · HTTP '+r.httpStatus : ''}`), el("span", countText), el("small", `${r.exception}${r.fingerprintVersion === 1 ? (r.code === 2004 ? ' · 旧归类，可能合并不同HTTP状态' : ' · 旧归类（旧指纹规则）') : ''}`));
    b.setAttribute("aria-pressed", String(selectedErrorFingerprint === r.fingerprint));
    b.title = selectedErrorFingerprint === r.fingerprint ? "再次点击清除此归类筛选" : "查看此类错误的最近记录";
    b.onclick = () => { selectedErrorFingerprint = selectedErrorFingerprint === r.fingerprint ? "" : r.fingerprint; renderPlaybackErrors(); };
    groups.append(b);
  }
  if (!groups.children.length) groups.append(el("p", "暂无有效错误归类", "muted"));
  const root = $("playback-errors"), opened = new Set([...root.querySelectorAll("details[open]")].map(n => n.dataset.event));
  root.replaceChildren();
  for (const r of visible) {
    const detail = el("details", undefined, "playback-error"), summary = el("summary"), title = el("div");
    detail.dataset.event = r.event; detail.open = opened.has(r.event);
    const recoveredTag = r.evidence?.recovery === "resumed" ? " · 已自动恢复" : "";
    title.append(el("strong", errorTitle(r) + recoveredTag), el("span", r.exception));
    const meta = el("div", undefined, "error-meta");
    meta.append(el("time", timeLabel(r.occurred_at)), el("span", `${r.version} · ${r.brand} ${r.model}`));
    summary.append(title, meta); detail.append(summary);
    const body = el("div", undefined, "error-body"), facts = el("dl", undefined, "error-facts");
    const hasEvidence = Boolean(r.evidence?.build);
    const timeoutLabel = !hasEvidence
      ? "旧版未提供"
      : ({ 0: "无（非超时）", 1: "释放播放器", 2: "设置前台模式", 3: "解绑表面" }[r.evidence.timeout] || "其他超时");
    const recoveryLabel = !hasEvidence
      ? "旧版未提供（无法区分是否自动恢复）"
      : r.evidence.recovery === "resumed"
        ? "已自动恢复（旧版瞬态记录，不计入有效错误与复发）"
        : "终态播放失败 / 未确认恢复";
    for (const [label, value] of [
      ["发生时间（UTC）", r.occurred_at], ["服务器接收", timeLabel(r.received_at)],
      ["运行环境", `${environmentNames[r.environment] || "未知"} · Android API ${r.android}`],
      ["发生阶段", `${r.first_frame ? "已经出画面" : "还没出画面"} · 播放器启动后 ${(r.elapsed_ms / 1000).toFixed(1)} 秒`],
      ["播放器状态", `${["未知", "空闲", "缓冲", "就绪", "结束"][r.state] || "未知"} · ${r.play_when_ready ? "请求播放" : "未请求播放"}`],
      ["播放记录编号", r.playback_id],
      ["构建标识", r.evidence?.build || "旧版未提供"],
      ["错误前状态", hasEvidence ? (["未知", "空闲", "缓冲", "就绪", "结束"][r.evidence.previousState] || "未知") : "旧版未提供"],
      ["轨道与格式", hasEvidence ? `${r.evidence.live ? '直播' : '点播'} · ${r.evidence.renderer} · 视频 ${r.evidence.video} / 音频 ${r.evidence.audio}` : "旧版未提供"],
      ["超时操作", timeoutLabel],
      ["恢复观察", recoveryLabel],
    ]) facts.append(el("dt", label), el("dd", value));
    body.append(el("p", errorHint(r), "error-hint"), facts, el("h3", "精简调用栈"),
      el("pre", r.frames.length ? r.frames.join("\n") : "未获得可用的技术调用栈"), el("p", "完整日志需在软件中确认上传；可用播放记录编号查找对应日志。", "muted"));
    const group=(data.playbackErrorGroups||[]).find(g=>g.fingerprint===r.fingerprint);
    if(group?.issue) body.append(errorWorkflow(group.issue));
    detail.append(body); root.append(detail);
  }
  if (!visible.length) root.append(el("div", rows.length ? "没有匹配的有效错误，可清空搜索、切换分类或勾选“显示已自动恢复”。" : "暂无播放错误记录。新版 App 仅在自动恢复失败并影响播放时上报。", "empty-cell"));
  if (typeof renderHttp567 === "function") renderHttp567();
}
function renderHttp567() {
  if (typeof BiliHttp567 === "undefined" || !$("http567-count") || !$("http567-samples")) return;
  const api = BiliHttp567, summary = data.http567Summary || {}, samples = data.http567Samples || [];
  $("http567-count").textContent = `${fmt(summary.samples || 0)} 份采样摘要 · ${fmt(summary.installs || 0)} 个安装记录 · 最近 ${samples.length} 份可展开`;
  $("http567-export").disabled = !samples.length;
  const groups = $("http567-groups"); groups.replaceChildren();
  if ((data.http567Groups || []).length) {
    const table = el("table"), head = el("thead"), row = el("tr"), body = el("tbody");
    for (const name of ["故障轨道 / 线路类别", "失败阶段 / 请求", "观察结果", "样本 / 安装数"]) row.append(el("th", name));
    head.append(row); table.append(head, body);
    for (const group of data.http567Groups) {
      const r = el("tr");
      for (const text of [`${api.label("track", group.track)} · ${api.label("cdn", group.cdn)}`,
        `${api.label("phase", group.phase)} · ${api.label("protocol", group.protocol)} · ${group.range_request ? "有Range" : "无Range"}`,
        api.label("outcome", group.outcome), `${fmt(group.samples)} / ${fmt(group.installs)}`]) r.append(el("td", text));
      body.append(r);
    }
    groups.append(table);
  }
  const root = $("http567-samples"), opened = new Set([...root.querySelectorAll("details[open]")].map(n => n.dataset.event));
  root.replaceChildren();
  for (const sample of samples) {
    const d = sample.diagnostic, detail = el("details", undefined, "playback-error"), title = el("summary");
    detail.dataset.event = sample.event; detail.open = opened.has(sample.event);
    title.append(el("strong", `${sample.brand} ${sample.model} · ${api.label("track", d.failure.track)} / ${api.label("cdn", d.failure.cdn)}`),
      el("span", `${timeLabel(sample.occurred_at)} · ${sample.version} · ${api.label("outcome", d.outcome)}`));
    const body = el("div", undefined, "error-body");
    body.append(el("p", `诊断编号 ${d.trace} · 观察 ${(d.observedMs / 1000).toFixed(1)} 秒 · 连续推进 ${(d.stableMs / 1000).toFixed(1)} 秒 · ${d.videoObserved ? "同时观察到画面帧推进" : "未确认画面帧推进"}`),
      el("pre", api.timeline(d) || "没有可用的请求记录"),
      el("p", `节点和地址编号只在本份诊断内有效，不能跨报告追踪。${d.truncated ? "记录已达到长度上限，后续步骤未包含。" : ""}连续推进30秒也不保证此后不再出错；用户退出、暂停或切后台不作为最终失败。`, "muted"));
    detail.append(title, body); root.append(detail);
  }
  if (!samples.length) root.append(el("p", "暂无 HTTP 567 自动诊断摘要。需要安装支持此功能的新版，并在确认更新后的须知后实际遇到该错误。", "empty-cell"));
}

if ($('http567-export')) $('http567-export').onclick = () => {
  if (!data) return;
  const rows = BiliHttp567.csvRows(data.http567Samples || []);
  const url = URL.createObjectURL(new Blob(["\ufeff" + rows.map(r => r.map(csvCell).join(",")).join("\r\n")], {type: "text/csv;charset=utf-8"}));
  const link = el("a"); link.href = url; link.download = "bili-http567-samples.csv"; link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
};
function renderReceiving() {
  const m = data.meta,
    count = data.hourly.reduce((n, r) => n + r.count, 0);
  metricCards($("receiving-cards"), [
    ["24小时收到数据", fmt(count) + " 条", "不是设备数，一台设备可以传回多条", "⇄", "过去24小时收到的新统计记录"],
    [
      "最近收到数据",
      m.lastReceived ? ago(m.lastReceived) : "待接收",
      m.lastReceived ? timeLabel(m.lastReceived) : "",
      "◷",
    ],
    ["控制台连接", "正常", "不代表所有设备都在联网", "✓", "这次网页已连上统计服务器"],
    [
      "自动备份",
      m.lastBackup ? ago(m.lastBackup) : "待生成",
      m.lastBackup ? timeLabel(m.lastBackup) : "",
      "▥",
    ],
  ]);
  const search = $("receipt-search").value.toLowerCase(),
    rows = data.recent.filter((r) =>
      [
        kindNames[r.kind],
        r.version,
        r.brand,
        r.model,
        environmentNames[r.environment],
      ]
        .join(" ")
        .toLowerCase()
        .includes(search),
    );
  table(
    $("receipts"),
    ["服务器收到时间", "数据类型", "记录日期（UTC）", "软件版本", "运行设备", "设备型号"],
    rows.map((r) => [
      timeLabel(r.received_at),
      el("span", kindNames[r.kind] || r.kind, "pill"),
      r.day,
      r.version,
      environmentNames[r.environment] || "未知",
      r.brand + " " + r.model,
    ]),
    "暂无接收记录",
  );
}
function showPage() {
  const requested = location.hash.slice(1);
  page = pageNames[requested] ? requested : "overview";
  if (page !== "overview") {
    onlineGeneration++;
    onlineController?.abort();
    onlineBusy = false;
  }
  for (const key of Object.keys(pageNames))
    $("view-" + key).hidden = key !== page;
  for (const a of $("navigation").querySelectorAll("a")) {
    a.classList.toggle("selected", a.dataset.page === page);
    if (a.dataset.page === page) a.setAttribute("aria-current", "page");
    else a.removeAttribute("aria-current");
  }
  $("page-title").textContent = pageNames[page];
  $("breadcrumb").textContent = {
    overview: "使用概览",
    quality: "播放质量",
    audience: "版本与设备",
    receiving: "接收状态",
    diagnostics: "问题报告",
  }[page];
  const reportsPage = page === "diagnostics";
  document.body.classList.toggle("reports-page", reportsPage);
  const autoControl = document.querySelector(".auto-control"),
    versionControl = document.querySelector(".version-control"),
    headingActions = document.querySelector(".heading-actions"),
    channelStrip = document.querySelector(".channel-strip");
  if (reportsPage) {
    headingActions.prepend(versionControl);
    headingActions.append(autoControl);
  } else {
    channelStrip.append(autoControl);
    document.querySelector(".filter-top").insertBefore(versionControl, $("toggle-filters"));
  }
  document.querySelector(".controls").hidden = reportsPage;
  document
    .querySelector(".controls")
    .classList.toggle("reports-mode", reportsPage);
  $("export").textContent =
    {
      overview: "导出每日 CSV",
      quality: "导出错误 CSV",
      audience: "导出分布 CSV",
      receiving: "导出记录 CSV",
    }[page] || "导出";
  $("channels").hidden = reportsPage;
  document.querySelector(".channel-caption").hidden = reportsPage;
  document.querySelector(".filter-panel").hidden = reportsPage;
  $("channel-notice").hidden = reportsPage || channel === "production";
  $("export").hidden = reportsPage;
  if (data) drawChart();
  if (signedIn) refresh();
}
async function refresh() {
  if (page === "diagnostics") return refreshDiagnostics();
  if (page === "overview" && signedIn) refreshOnline();
  if (!signedIn || !isValidDates()) return;
  const current = ++generation;
  if (activeController) activeController.abort();
  activeController = new AbortController();
  const q = query();
  $("refresh").disabled = true;
  $("status").textContent = "正在同步最新统计…";
  try {
    const result = await (
      await request("/api/report", activeController.signal, q)
    ).json();
    if (current !== generation || !signedIn) return;
    data = result;
    appliedQuery = q.toString();
    message("");
    $("login").hidden = true;
    document.body.classList.add("authenticated");
    $("workspace").hidden = false;
    renderOptions();
    renderChannels();
    renderSummary();
    drawChart();
    renderCrashes();
    renderPlaybackErrors();
    renderReceiving();
    renderGovernance();
    $("status").textContent =
      "页面更新于 " + new Date().toLocaleTimeString("zh-CN", { hour12: false });
    $("last-received").textContent =
      "当前筛选最近收到数据：" +
      (data.meta.lastReceived ? ago(data.meta.lastReceived) : "暂无新记录");
    $("last-received").title = timeLabel(data.meta.lastReceived);
    $("connection").textContent = "统计服务已连接";
    $("connection").classList.remove("failed");
    nextRefresh = Date.now() + 30000;
    remember();
  } catch (e) {
    if (e.name === "AbortError" || current !== generation) return;
    message(e.message);
    $("status").textContent = "同步失败 · 保留上次结果";
    $("connection").textContent = "连接异常";
    $("connection").classList.add("failed");
    nextRefresh = Date.now() + 30000;
  } finally {
    if (current === generation) $("refresh").disabled = false;
  }
}
async function refreshOnline() {
  if (!signedIn || page !== "overview") return;
  const current = ++onlineGeneration;
  onlineController?.abort();
  const controller = new AbortController();
  onlineController = controller;
  onlineBusy = true;
  $("online-status").textContent = "正在更新…";
  try {
    const result = await (
      await request("/api/online", controller.signal)
    ).json();
    if (current !== onlineGeneration || page !== "overview" || !signedIn)
      return;
    if (
      !Number.isSafeInteger(result.online) ||
      result.online < 0 ||
      !Number.isFinite(Date.parse(result.asOf))
    )
      throw Error("在线数据无效");
    $("online-value").textContent = fmt(result.online);
    $("online-updated").dateTime = result.asOf;
    $("online-updated").textContent =
      "更新于 " +
      new Date(result.asOf).toLocaleTimeString("zh-CN", { hour12: false });
    $("online-status").textContent = $("auto").checked
      ? "每 10 秒更新"
      : "已暂停";
    $("online-panel").classList.remove("failed");
  } catch (e) {
    if (e.name === "AbortError" || current !== onlineGeneration) return;
    $("online-value").textContent = "—";
    $("online-status").textContent = "查询失败，等待重试";
    $("online-updated").textContent = "";
    $("online-panel").classList.add("failed");
  } finally {
    if (current === onlineGeneration) {
      onlineBusy = false;
      nextOnlineRefresh = Date.now() + 10000;
    }
  }
}
function changeChannel(value) {
  channel = value;
  for (const key of filters) $(key).value = "";
  $("version").value = "latest";
  refresh();
}
function csvCell(value) {
  let v = String(value ?? "");
  if (/^[=+\-@\t\r]/.test(v)) v = "'" + v;
  return '"' + v.replaceAll('"', '""') + '"';
}
async function exportData() {
  if (page === "diagnostics") return;
  if (!data) return;
  try {
    let blob;
    if (page === "overview")
      blob = new Blob(["\ufeff" + (await (
        await request(
          "/api/export.csv",
          undefined,
          new URLSearchParams(appliedQuery),
        )
      ).text()).replace(/^\uFEFF?day,active,new,attempts,failures/, "日期（UTC）,使用设备数,首次记录设备,已统计播放次数,出过错的播放次数")], {type:"text/csv;charset=utf-8"});
    else {
      let rows;
      if (page === "quality")
        rows = [
          ["类型", "发生时间", "错误码", "HTTP状态", "异常原因", "相同问题编号", "软件版本", "品牌", "型号", "记录次数", "涉及设备数", "播放记录编号", "精简调用栈", "构建标识", "恢复观察"],
          ...(data.playbackErrors || []).filter(r => $("error-include-recovered")?.checked || r.evidence?.recovery !== "resumed").map(r => ["播放错误", r.occurred_at, r.code, r.http_status || "", r.exception, r.fingerprint, r.version, r.brand, r.model, 1, "", r.playback_id, r.frames.join("\n"), r.evidence?.build || "", r.evidence?.build ? (r.evidence.recovery || "unconfirmed") : "legacy"]),
          ...data.crashes.map((r) => [
            "应用崩溃", "", "", "", r.exception,
            r.fingerprint,
            r.version,
            r.brand,
            r.model,
            r.count,
            r.installs,
            "", "", "", "",
          ]),
        ];
      else if (page === "receiving")
        rows = [
          ["收到时间", "数据类型", "日期（UTC）", "软件版本", "品牌", "型号", "运行设备"],
          ...data.recent.map((r) => [
            r.received_at,
            kindNames[r.kind] || r.kind,
            r.day,
            r.version,
            r.brand,
            r.model,
            environmentNames[r.environment] || "未知",
          ]),
        ];
      else
        rows = [
          ["分布类型", "名称", "使用设备数"],
          ...Object.entries(data.groups).flatMap(([key, items]) =>
            items.map((r) => [key, r.name, r.count]),
          ),
        ];
      blob = new Blob(
        ["\ufeff" + rows.map((r) => r.map(csvCell).join(",")).join("\r\n")],
        { type: "text/csv;charset=utf-8" },
      );
    }
    const url = URL.createObjectURL(blob),
      a = el("a");
    a.href = url;
    a.download = `bili-${page}-${channel}-${data.environment || "all"}-${data.start}.csv`;
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
    toast("CSV 已交给浏览器保存");
  } catch (e) {
    toast("导出失败：" + e.message);
  }
}
let diagnosticReports = [],
  selectedReport = "",
  reportGeneration = 0;
let preparedReportUrl = "",
  reportDownloadController = null;
function clearPreparedReport() {
  reportDownloadController?.abort();
  reportDownloadController = null;
  if (preparedReportUrl) URL.revokeObjectURL(preparedReportUrl);
  preparedReportUrl = "";
  $("diagnostic-save").hidden = true;
  $("diagnostic-save").removeAttribute("href");
  $("diagnostic-save-status").hidden = true;
  $("diagnostic-download").disabled = false;
  $("diagnostic-download").hidden = !selectedReport;
  $("diagnostic-download").textContent = "下载完整 ZIP";
}
const reportSize = (n) =>
  n < 1024 ? n + " B" : n < 1024 * 1024
    ? (n / 1024).toFixed(0) + " KB"
    : (n / 1024 / 1024).toFixed(1) + " MB";
function renderDiagnosticList() {
  const search = $("diagnostic-search").value.trim().toLowerCase();
  // The server applies report filters before pagination.
  $("diagnostic-count").textContent = `${diagnosticReports.length} 份报告`;
  $("diagnostic-list").replaceChildren();
  for (const r of diagnosticReports) {
    const button = el(
      "button",
      undefined,
      "report-row" + (r.id === selectedReport ? " selected" : ""),
    );
    button.setAttribute("aria-pressed", String(r.id === selectedReport));
    const top = el("div", undefined, "report-row-top");
    top.append(
      el("strong", "报告 #" + r.id.slice(0, 8)),
      el("span", reportSize(r.bytes), "report-size"),
    );
    button.title = r.id;
    button.setAttribute(
      "aria-label",
      ["报告 " + r.id, r.submissionLabel, r.version, timeLabel(r.created)].filter(Boolean).join(" · "),
    );
    const submission = [r.submissionLabel, r.version].filter(Boolean).join(" · ");
    button.append(top, el("span", timeLabel(r.created), "report-date"),el('span',`${stateLabels[r.status]||'待处理'} · ${categoryLabels[r.category]||'其他'} · ${channelNames[r.channel]||'旧版未分类'}${r.available?'':' · 附件已移除'}`,'report-date'));
    if (submission) button.append(el("span", submission, "report-date"));
    button.onclick = () => openDiagnosticReport(r.id);
    const row=el('div',undefined,'report-select-row'),check=el('input');check.type='checkbox';check.setAttribute('aria-label','勾选报告 '+r.id);check.checked=reportSelection.has(r.id);check.onchange=()=>{if(check.checked)reportSelection.add(r.id);else reportSelection.delete(r.id);};row.append(check,button);
    $("diagnostic-list").append(row);
  }
  if (!diagnosticReports.length)
    $("diagnostic-list").append(
      el(
        "div",
        search ? "没有匹配的报告。" : "当前筛选条件下没有报告。",
        "empty-cell",
      ),
    );
}
async function refreshDiagnostics() {
  if (!signedIn) return;
  const current = ++generation;
  activeController?.abort();
  activeController = new AbortController();
  $("refresh").disabled = true;
  $("status").textContent = "正在读取问题报告…";
  try {
    const versions = await (await request('/api/versions', activeController.signal, new URLSearchParams())).json();
    if (current !== generation || !signedIn) return;
    renderVersionOptions(diagnosticChannel ? versions.options[diagnosticChannel] : [...new Set(Object.values(versions.options).flat())],
      versions.latest[diagnosticChannel || "production"], diagnosticChannel);
    availableIssues=await(await request('/api/issues',activeController.signal,new URLSearchParams())).json();
    const rows = await (
      await request(
        "/api/diagnostics/reports",
        activeController.signal,
        new URLSearchParams({offset:String(diagnosticOffset),limit:'100',channel:diagnosticChannel,status:diagnosticStatus,category:diagnosticCategory,priority:diagnosticPriority,date:diagnosticDate,search:$('diagnostic-search').value.trim(),version:$("version").value}),
      )
    ).json();
    if (current !== generation || !signedIn) return;
    diagnosticReports = rows;
    loadStorage();
    $("login").hidden = true;
    document.body.classList.add("authenticated");
    $("workspace").hidden = false;
    if (selectedReport && !rows.some((r) => r.id === selectedReport)) {
      clearPreparedReport();
      selectedReport = "";
      reportGeneration++;
      $("diagnostic-download").hidden = true;
      $("diagnostic-preview").replaceChildren(
        el("div", "该报告已过期或移除，请选择其他报告。", "empty-cell"),
      );
    }
    renderDiagnosticList();
    remember();
    message("");
    $("connection").textContent = "控制台已连接";
    $("connection").classList.remove("failed");
    $("status").textContent =
      "报告更新于 " + new Date().toLocaleTimeString("zh-CN", { hour12: false });
    $("last-received").textContent = rows.length
      ? "最近报告：" + timeLabel(rows[0].created)
      : "尚无手动报告";
    $("last-received").title = "报告时间以服务器接收时间为准";
  } catch (e) {
    if (e.name === "AbortError" || current !== generation) return;
    message(e.message);
    $("status").textContent = "读取失败 · 保留已有报告";
    $("connection").textContent = "报告连接异常";
    $("connection").classList.add("failed");
  } finally {
    if (current === generation) $("refresh").disabled = false;
    nextRefresh = Date.now() + 30000;
  }
}
async function openDiagnosticReport(id) {
  clearPreparedReport();
  selectedReport = id;
  const current = ++reportGeneration;
  renderDiagnosticList();
  $("diagnostic-download").hidden = true;
  $("diagnostic-detail-hint").textContent = id;
  $("diagnostic-title").textContent = "报告 #" + id.slice(0, 8);
  $("diagnostic-preview").replaceChildren(
    el("div", "正在读取报告…", "empty-cell"),
  );
  try {
    const report = await (
      await request(
        "/api/diagnostics/reports/" + id,
        undefined,
        new URLSearchParams(),
      )
    ).json();
    if (current !== reportGeneration || !signedIn) return;
    renderReportDetail(report);
    renderReportManagement(report);
    $("diagnostic-download").hidden = report.metadata?.available===false;
  } catch (e) {
    if (current === reportGeneration)
      $("diagnostic-preview").replaceChildren(
        el("div", e.message, "empty-cell"),
      );
  }
}
function renderReportDetail(report) {
  const root = $("diagnostic-preview"),
    info = BiliReport.parseSummary(report.summary),
    evidence = report.evidence || [],
    logs = report.logs || [],
    files = report.files || [];
  root.replaceChildren();
  const hero = el("div", undefined, "report-hero"),
    device = el("div", undefined, "report-device");
  device.append(
    el("span", "设备与环境", "section-kicker"),
    el("h3", info.device),
  );
  hero.append(
    device,
    el(
      "span",
      report.manifestVerified ? "✓ 校验通过" : "旧格式报告",
      "integrity-badge",
    ),
  );
  root.append(hero);
  const tabs = el("div", undefined, "report-tabs");
  tabs.setAttribute("role", "tablist");
  tabs.setAttribute("aria-label", "报告内容");
  const sections = [
    ["summary", "概览", null],
    ["evidence", "异常证据", evidence.length],
    ["logs", "运行日志", logs.length],
    ["files", "文件清单", files.length],
  ];
  const panels = new Map(),
    buttons = new Map();
  function activate(key, focus = false) {
    for (const [name, panel] of panels) {
      panel.hidden = name !== key;
      buttons.get(name).setAttribute("aria-selected", String(name === key));
      buttons.get(name).tabIndex = name === key ? 0 : -1;
    }
    if (focus) buttons.get(key).focus();
  }
  for (const [key, label, count] of sections) {
    const button = el("button", label),
      panel = el("section", undefined, "report-tab-panel");
    button.id = "report-tab-" + key;
    panel.id = "report-panel-" + key;
    button.setAttribute("role", "tab");
    button.setAttribute("aria-controls", panel.id);
    panel.setAttribute("role", "tabpanel");
    panel.setAttribute("aria-labelledby", button.id);
    if (count !== null) button.append(el("span", String(count), "tab-count"));
    button.onclick = () => activate(key);
    button.onkeydown = (event) => {
      const index = sections.findIndex(([name]) => name === key);
      let next;
      if (event.key === "ArrowRight") next = (index + 1) % sections.length;
      if (event.key === "ArrowLeft")
        next = (index + sections.length - 1) % sections.length;
      if (event.key === "Home") next = 0;
      if (event.key === "End") next = sections.length - 1;
      if (next !== undefined) {
        event.preventDefault();
        activate(sections[next][0], true);
      }
    };
    buttons.set(key, button);
    panels.set(key, panel);
    tabs.append(button);
  }
  root.append(tabs, ...panels.values());
  const summary = panels.get("summary"),
    facts = el("dl", undefined, "report-facts");
  for (const [label, value] of [
    ["应用版本", info.app],
    ["Android 系统", info.android],
    ["逻辑分辨率", info.display],
    ["可用 / 总内存", info.memory],
  ]) {
    const item = el("div");
    item.append(el("dt", label), el("dd", value));
    facts.append(item);
  }
  const problem = el("div", undefined, "report-problem");
  problem.append(
    el("span", "问题描述", "section-kicker"),
    el("p", info.problem),
  );
  summary.append(facts, problem);
  const raw = el("details", undefined, "report-section raw-summary");
  raw.append(
    el("summary", "原始设备信息"),
    el("pre", report.summary || "未提供原始摘要"),
  );
  summary.append(raw);
  for (const [key, entries, label] of [
    ["evidence", evidence, "异常证据"],
    ["logs", logs, "运行日志"],
  ]) {
    const panel = panels.get(key);
    panel.append(
      el("p", "网页仅预览部分内容，完整记录请下载 ZIP。", "preview-caption"),
    );
    for (const [index, entry] of entries.entries()) {
      const section = el("details", undefined, "report-section"),
        heading = el("summary");
      heading.append(
        el("span", label + " " + String(index + 1).padStart(2, "0")),
        el("small", entry.name),
      );
      section.append(heading, el("pre", entry.text));
      panel.append(section);
    }
    if (!entries.length)
      panel.append(el("div", "此报告没有" + label, "empty-cell"));
  }
  const fileTable = el("table");
  table(
    fileTable,
    ["文件", "大小"],
    files.map((file) => [file.name, reportSize(file.size)]),
  );
  const fileScroll = el("div", undefined, "scroll");
  fileScroll.append(fileTable);
  panels.get("files").append(fileScroll);
  activate("summary");
}
let reportSearchTimer;
$("diagnostic-search").oninput = () => {
  clearTimeout(reportSearchTimer);
  reportSearchTimer = setTimeout(() => {
    diagnosticOffset = 0;
    reportSelection.clear();
    refreshDiagnostics();
  }, 350);
};
$("diagnostic-download").onclick = async () => {
  if (!selectedReport || !signedIn) return;
  const id = selectedReport,
    button = $("diagnostic-download");
  button.disabled = true;
  button.textContent = "正在读取日志…";
  const controller = new AbortController(),
    timer = setTimeout(() => controller.abort(), 120000);
  reportDownloadController = controller;
  try {
    // Read with the current session. Saving is a separate, visible user action;
    // browser handoff is not proof that a file was saved.
    const response = await fetch(
      "/api/diagnostics/reports/" + id + "/content",
      {
        credentials: "same-origin",
        cache: "no-store",
        signal: controller.signal,
      },
    );
    if (!response.ok)
      throw Error(
        response.status === 401
          ? "登录已失效，请刷新后重新登录"
          : "读取失败（HTTP " + response.status + "）",
      );
    const total = Number(response.headers.get("Content-Length"));
    if (!Number.isSafeInteger(total) || total < 22 || total > 64 * 1024 * 1024)
      throw Error("诊断包大小无效");
    const chunks = [],
      reader = response.body.getReader();
    let received = 0;
    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      received += value.length;
      if (received > total) {
        await reader.cancel();
        throw Error("诊断包大小不一致");
      }
      chunks.push(value);
      button.textContent =
        "正在读取 " + Math.floor((received * 100) / total) + "%";
    }
    if (received !== total) throw Error("文件未接收完整，请重试");
    if (id !== selectedReport || controller.signal.aborted) return;
    preparedReportUrl = URL.createObjectURL(
      new Blob(chunks, { type: "application/zip" }),
    );
    $("diagnostic-save").href = preparedReportUrl;
    $("diagnostic-save").download = "bili-report-" + id + ".zip";
    $("diagnostic-save").hidden = false;
    button.hidden = true;
    $("diagnostic-save-status").textContent = "文件已就绪，点击“保存 ZIP”。";
    $("diagnostic-save-status").hidden = false;
  } catch (e) {
    if (reportDownloadController === controller)
      toast(e.name === "AbortError" ? "读取超时，请检查私网连接" : e.message);
  } finally {
    clearTimeout(timer);
    if (reportDownloadController === controller) {
      reportDownloadController = null;
      button.disabled = false;
      button.textContent = "下载完整 ZIP";
    }
  }
};
$("diagnostic-save").onclick = () => {
  $("diagnostic-save-status").textContent =
    "已请求浏览器保存。未出现文件时，可再次点击“保存 ZIP”。";
};
window.addEventListener("pagehide", clearPreparedReport);
const saved = savedFilters();
dates(7);
if (saved.channel in channelNames) channel = saved.channel;
if (["physical", "emulator", "unknown"].includes(saved.environment))
  $("environment").value = saved.environment;
if (
  saved.start &&
  saved.end &&
  saved.start >= iso(new Date(Date.now() - 89 * 86400000)) &&
  saved.end <= iso(new Date()) &&
  saved.start <= saved.end
) {
  $("start").value = saved.start;
  $("end").value = saved.end;
  for (const b of $("ranges").querySelectorAll("button"))
    b.classList.toggle(
      "selected",
      Number(b.dataset.days) ===
        Math.round(
          (Date.parse(saved.end) - Date.parse(saved.start)) / 86400000,
        ) +
          1 && saved.end === iso(new Date()),
    );
}
for (const key of filters) {
  if (saved.filters?.[key] || key === "version" && saved.filters?.version === "") {
    if (!Array.from($(key).options).some(o => o.value === saved.filters[key]))
      $(key).append(new Option(saved.filters[key], saved.filters[key]));
    $(key).value = saved.filters[key];
  }
}
async function restoreSession() {
  try {
    const response = await fetch("/auth/session", {
      credentials: "same-origin",
      cache: "no-store",
    });
    if (response.ok) {
      const user = await response.json();
      signedIn = true;
      document.body.classList.add("authenticated");
      $("username").value = user.username;
      await refresh();
    }
  } catch {
    message("无法连接服务器，请检查 WireGuard 连接。");
  }
}
$("connect").onclick = async () => {
  const username = $("username").value.trim(),
    password = $("password").value;
  if (!username || !password) {
    message("请输入账号和密码。");
    return;
  }
  $("connect").disabled = true;
  try {
    const response = await fetch("/auth/login", {
      method: "POST",
      credentials: "same-origin",
      cache: "no-store",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ username, password }),
    });
    const result = await response.json();
    if (!response.ok) throw Error(result.error || "登录失败，请重试。");
    $("password").value = "";
    signedIn = true;
    document.body.classList.add("authenticated");
    message("");
    await refresh();
  } catch (e) {
    message(e.message);
  } finally {
    $("connect").disabled = false;
  }
};
for (const id of ["username", "password"])
  $(id).onkeydown = (e) => {
    if (e.key === "Enter") $("connect").click();
  };
$("refresh").onclick = () => refresh();
$("apply").onclick = () => refresh();
$("export").onclick = exportData;
$("logout").onclick = async () => {
  onlineGeneration++;
  onlineController?.abort();
  clearPreparedReport();
  try {
    await fetch("/auth/logout", { method: "POST", credentials: "same-origin" });
  } finally {
    signedIn = false;
    activeController?.abort();
    location.reload();
  }
};
for (const b of $("channels").querySelectorAll("button"))
  b.onclick = () => changeChannel(b.dataset.channel);
for (const b of $("ranges").querySelectorAll("button"))
  b.onclick = () => {
    dates(Number(b.dataset.days));
    refresh();
  };
for (const key of filters) $(key).onchange = () => {
  if (key === "version") { diagnosticOffset = 0; reportSelection.clear(); }
  refresh();
};
$("environment").onchange = () => {
  for (const key of filters.filter(k => k !== "version")) $(key).value = "";
  renderFilterChips();
  refresh();
};
function renderFilterChips() {
  const host = $("filter-chips");
  if (!host) return;
  const items = [["environment", "运行设备"]]
    .concat(filters.filter((k) => k !== "version").map((k) => [k, $(k).closest("label")?.childNodes[0]?.textContent?.trim() || k]));
  const active = items.filter(([key]) => $(key).value && $(key).value !== "latest");
  host.replaceChildren();
  host.hidden = active.length === 0;
  $("filter-count").textContent = active.length ? String(active.length) : "";
  for (const [key, label] of active) {
    const select = $(key),
      value = select.value,
      text = select.options[select.selectedIndex]?.text || value;
    const chip = el("span", undefined, "filter-chip");
    chip.append(document.createTextNode(`${label}：${text}`));
    const close = el("button", "×");
    close.type = "button";
    close.setAttribute("aria-label", `移除筛选 ${text}`);
    close.onclick = () => {
      select.value = "";
      if (key === "environment")
        for (const sub of filters.filter((k) => k !== "version")) $(sub).value = "";
      renderFilterChips();
      refresh();
    };
    chip.append(close);
    host.append(chip);
  }
  if (active.length > 1) {
    const clear = el("button", "清除筛选", "clear-chips");
    clear.type = "button";
    clear.onclick = () => {
      for (const [key] of active) {
        $(key).value = "";
        if (key === "environment")
          for (const sub of filters.filter((k) => k !== "version")) $(sub).value = "";
      }
      renderFilterChips();
      refresh();
    };
    host.append(clear);
  }
}
for (const key of ["start", "end"])
  $(key).onchange = () => {
    for (const b of $("ranges").querySelectorAll("button"))
      b.classList.remove("selected");
  };
$("reset").onclick = () => {
  for (const key of filters) $(key).value = "";
  $("version").value = "latest";
  refresh();
};
for (const [button, target] of [
  ["toggle-filters", "advanced"],
  ["toggle-trend", "trend-details"],
  ["toggle-notes", "notes"],
])
  $(button).onclick = () => {
    $(target).hidden = !$(target).hidden;
    $(button).setAttribute("aria-expanded", String(!$(target).hidden));
  };
$("crash-search").oninput = () => {
  if (data) renderCrashes();
};
$("error-search").oninput = () => { if (data) renderPlaybackErrors(); };
$("error-category").onchange = () => { selectedErrorFingerprint = ""; if (data) renderPlaybackErrors(); };
$("error-sort").onchange = () => { if (data) renderPlaybackErrors(); };
$("error-include-recovered").onchange = () => { selectedErrorFingerprint = ""; if (data) renderPlaybackErrors(); };
$("error-reset").onclick = () => { selectedErrorFingerprint = ""; $("error-search").value = ""; $("error-category").value = ""; $("error-sort").value = "installs"; $("error-include-recovered").checked = false; if (data) renderPlaybackErrors(); };
$("receipt-search").oninput = () => {
  if (data) renderReceiving();
};
window.addEventListener("hashchange", showPage);
let resizeTimer;
window.addEventListener("resize", () => {
  clearTimeout(resizeTimer);
  resizeTimer = setTimeout(drawChart, 150);
});
$("top-logout").onclick = () => $("logout").click();
$("auto").onchange = () => {
  if (!$("auto").checked) {
    onlineGeneration++;
    onlineController?.abort();
    onlineBusy = false;
    $("online-status").textContent = "已暂停";
  } else if (signedIn && page === "overview") refreshOnline();
};

for (const button of Array.from(document.querySelectorAll(".help-button"))) {
  const key = button.id === "page-help" ? page : button.dataset.help;
  if (!key || !helpCopy[key]) continue;
  button.onclick = () => openHelp(button.id === "page-help" ? page : button.dataset.help);
  const parent = button.parentNode,
    next = button.nextSibling,
    wrap = wrapHelpButton(button, key, button.getAttribute("aria-label"));
  parent.insertBefore(wrap, next);
}
$("help-close").onclick = () => $("help-dialog").close();
$("help-dialog").onclick = (e) => {
  if (e.target === $("help-dialog")) {
    const bounds = $("help-dialog").getBoundingClientRect();
    if (
      e.clientX < bounds.left ||
      e.clientX > bounds.right ||
      e.clientY < bounds.top ||
      e.clientY > bounds.bottom
    )
      $("help-dialog").close();
  }
};
const navPaths = {
  overview: "M4 4h6v6H4z M14 4h6v6h-6z M4 14h6v6H4z M14 14h6v6h-6z",
  quality: "M3 12h4l2.5-6 5 12 2.5-6H21",
  audience: "M4 19v-6 M12 19V5 M20 19v-9",
  receiving: "M4 7h15 M15 3l4 4-4 4 M20 17H5 M9 13l-4 4 4 4",
  diagnostics: "M6 3h8l4 4v14H6z M14 3v4h4 M9 12h6 M9 16h4",
};
for (const link of $("navigation").querySelectorAll("a")) {
  const icon = svg("svg", {
    viewBox: "0 0 24 24",
    fill: "none",
    stroke: "currentColor",
    "stroke-width": 1.7,
    "stroke-linecap": "round",
    "stroke-linejoin": "round",
    "aria-hidden": "true",
  });
  icon.append(svg("path", { d: navPaths[link.dataset.page] }));
  link.querySelector("span").replaceChildren(icon);
}
setInterval(() => {
  if (!signedIn || (!data && page !== "diagnostics")) return;
  const canRefresh =
    $("auto").checked &&
    !document.hidden &&
    !document.activeElement?.matches("input:not([type=checkbox]),select,textarea") &&
    !document.querySelector('.view:not([hidden]) .workflow-editor[open]') &&
    !$("help-dialog").open;
  if (
    canRefresh &&
    page === "overview" &&
    !onlineBusy &&
    Date.now() >= nextOnlineRefresh
  )
    refreshOnline();
  const remaining = Math.max(0, Math.ceil((nextRefresh - Date.now()) / 1000));
  $("countdown").textContent = $("auto").checked ? remaining + "s" : "已暂停";
  if (
    $("auto").checked &&
    !document.hidden &&
    !document.activeElement?.matches("input:not([type=checkbox]),select,textarea") &&
    !document.querySelector('.view:not([hidden]) .workflow-editor[open]') &&
    !$("help-dialog").open &&
    remaining === 0 &&
    !$("refresh").disabled
  ) {
    if (
      page !== "diagnostics" &&
      data &&
      $("end").value === data.meta.serverTime.slice(0, 10)
    ) {
      const now = iso(new Date());
      if (now !== $("end").value) {
        const span =
          Math.round(
            (Date.parse($("end").value) - Date.parse($("start").value)) /
              86400000,
          ) + 1;
        dates(span);
      }
    }
    refresh();
  }
}, 1000);
showPage();

restoreSession();
