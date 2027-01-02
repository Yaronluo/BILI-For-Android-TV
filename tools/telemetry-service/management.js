"use strict";
const stateLabels = {
  pending: "待处理",
  investigating: "处理中",
  verifying: "待验证",
  resolved: "已解决",
  closed: "已关闭",
};
const categoryLabels = {
  crash: "崩溃",
  playback: "播放",
  login: "登录",
  network: "网络",
  focus: "界面与焦点",
  performance: "性能",
  other: "其他",
};
const priorityLabels = {
  low: "低",
  normal: "普通",
  high: "高",
  urgent: "紧急",
};
const reasonLabels = {
  accepted: "接收成功",
  duplicate: "重复忽略",
  device_rate: "设备频率限制",
  source_rate: "网络来源频率限制",
  device_daily_quota: "设备每日配额",
  dimension_quota: "设备信息异常",
  channel_capacity: "渠道容量不足",
  invalid: "格式拒绝",
  capacity: "存储不足",
};
let diagnosticOffset = 0,
  diagnosticChannel = saved.diagnosticChannel === "" || saved.diagnosticChannel in channelNames ? saved.diagnosticChannel : "production",
  diagnosticStatus = "",
  diagnosticCategory = "",
  diagnosticPriority = "",
  diagnosticDate = "";
const reportSelection = new Set();
Object.assign(reasonLabels, {
  global_rate: "全局频率限制",
  report_accepted: "完整报告已接收",
  report_rate: "报告频率或次数限制",
  report_capacity: "报告容量不足",
  report_invalid: "报告格式或内容拒绝",
});
let availableIssues = [];
function selectControl(labels, value, allLabel) {
  const select = el("select");
  if (allLabel) {
    const option = el("option", allLabel);
    option.value = "";
    select.append(option);
  }
  for (const [key, label] of Object.entries(labels)) {
    const option = el("option", label);
    option.value = key;
    select.append(option);
  }
  select.value = value || "";
  return select;
}
function field(label, control) {
  const root = el("label", label);
  control.setAttribute("aria-label", label);
  root.append(control);
  return root;
}
function askReason(title) {
  return new Promise((resolve) => {
    const dialog = el("dialog", undefined, "management-dialog"),
      form = el("form"),
      heading = el("h2", title),
      input = el("textarea"),
      actions = el("div", undefined, "workflow-actions");
    heading.id = "management-dialog-title";
    dialog.setAttribute("aria-labelledby", heading.id);
    input.required = true;
    input.maxLength = 500;
    input.rows = 4;
    input.setAttribute("aria-label", "操作原因");
    const cancel = el("button", "取消", "text-button"),
      save = el("button", "确认", "primary");
    cancel.type = "button";
    save.type = "submit";
    const finish = (value) => {
      dialog.close();
      dialog.remove();
      resolve(value);
    };
    cancel.onclick = () => finish(null);
    dialog.oncancel = (e) => {
      e.preventDefault();
      finish(null);
    };
    form.onsubmit = (e) => {
      e.preventDefault();
      if (input.value.trim()) finish(input.value.trim());
    };
    actions.append(cancel, save);
    form.append(heading, field("操作原因", input), actions);
    dialog.append(form);
    document.body.append(dialog);
    dialog.showModal();
    input.focus();
  });
}
async function mutate(path, body) {
  const response = await fetch(path, {
    method: "POST",
    credentials: "same-origin",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
  const result = await response.json();
  if (!response.ok) throw Error(result.error || "保存失败");
  return result;
}
function workflowEditor(record, save, { report = false, history = [] } = {}) {
  const root = el("details", undefined, "workflow-editor"),
    summary = el(
      "summary",
      `${stateLabels[record.status] || "待处理"} · ${categoryLabels[record.category] || "其他"} · ${priorityLabels[record.priority] || "普通"}`,
    );
  root.append(summary);
  const form = el("form", undefined, "workflow-form");
  const state = selectControl(stateLabels, record.status),
    category = selectControl(categoryLabels, record.category),
    priority = selectControl(priorityLabels, record.priority);
  const note = el("textarea");
  note.value = record.note || "";
  note.maxLength = 2000;
  note.rows = 3;
  note.placeholder = "处理进展；关闭时填写原因";
  const fix = el("input");
  fix.value = record.fix_version || "";
  fix.maxLength = 80;
  fix.placeholder = "例如 1.30.2";
  form.append(
    field("状态", state),
    field("分类", category),
    field("优先级", priority),
    field("修复版本", fix),
    field("内部备注", note),
  );
  let retained, link;
  if (report) {
    retained = el("input");
    retained.type = "checkbox";
    retained.checked = !!record.retained;
    link = el("select");
    const empty = el("option", "不关联自动错误");
    empty.value = "";
    link.append(empty);
    const cases = availableIssues.filter(
      (r) => record.channel === "unknown" || r.channel === record.channel,
    );
    if (record.issue && !cases.some((r) => r.key === record.issue))
      cases.unshift({
        key: record.issue,
        category: "other",
        status: "pending",
      });
    for (const c of new Map(cases.map((c) => [c.key, c])).values()) {
      const option = el(
        "option",
        `${categoryLabels[c.category]} · ${c.key.slice(-12)}`,
      );
      option.value = c.key;
      link.append(option);
    }
    link.value = record.issue || "";
    form.append(field("关联问题", link), field("手动保留附件", retained));
    form.append(
      el(
        "p",
        record.available
          ? `附件到期：${timeLabel(record.expires)}${record.retained || ["investigating", "verifying"].includes(record.status) ? "（当前暂停清理）" : ""}`
          : "附件已移除，问题和处理记录仍保留",
        "muted",
      ),
    );
  }
  const actions = el("div", undefined, "workflow-actions"),
    button = el("button", "保存处理记录", "primary");
  button.type = "submit";
  actions.append(button);
  for (const [s, label] of [
    ["investigating", "开始处理"],
    ["verifying", "待验证"],
    ["resolved", "已解决"],
  ]) {
    const shortcut = el("button", label, "text-button");
    shortcut.type = "button";
    shortcut.onclick = () => {
      state.value = s;
      form.requestSubmit();
    };
    actions.append(shortcut);
  }
  if (report && record.available) {
    const remove = el("button", "删除附件", "text-button");
    remove.type = "button";
    remove.onclick = async () => {
      if (!confirm("删除这份报告的日志附件？问题摘要和处理记录会保留。"))
        return;
      remove.disabled = true;
      try {
        await save({ deleteAttachment: true, revision: record.revision });
      } catch (e) {
        toast(e.message);
      } finally {
        remove.disabled = false;
      }
    };
    actions.append(remove);
  }
  if (report && record.identified) {
    const raised = Date.parse(record.quotaUntil || "") > Date.now(),
      quota = el(
        "button",
        raised ? "取消临时提额" : "临时提额24小时",
        "text-button",
      );
    quota.type = "button";
    quota.onclick = async () => {
      quota.disabled = true;
      try {
        await save({ quotaOverride: !raised, revision: record.revision });
      } catch (e) {
        toast(e.message);
      } finally {
        quota.disabled = false;
      }
    };
    actions.append(quota);
    form.append(
      el(
        "p",
        raised
          ? `临时额度到 ${timeLabel(record.quotaUntil)}：每分钟一次、每天20次，最多20份附件；渠道和全局容量仍受限制。`
          : "排查测试设备时可临时提额24小时，仍保留容量限制。",
        "muted",
      ),
    );
  }
  const feedback = el("p", undefined, "muted");
  feedback.setAttribute("role", "status");
  form.onsubmit = async (e) => {
    e.preventDefault();
    button.disabled = true;
    feedback.textContent = "正在保存…";
    try {
      await save({
        status: state.value,
        category: category.value,
        priority: priority.value,
        note: note.value,
        fix_version: fix.value,
        revision: record.revision,
        ...(report
          ? { retained: retained.checked, issue: link.value }
          : { key: record.key }),
      });
      feedback.textContent = "已保存";
    } catch (error) {
      feedback.textContent = error.message;
    } finally {
      button.disabled = false;
    }
  };
  form.append(actions, feedback);
  root.append(form);
  const records = history.length ? history : record.history || [];
  if (records.length) {
    const log = el("details"),
      title = el("summary", "最近处理记录");
    log.append(title);
    for (const h of records) {
      let text = h.change;
      try {
        const changes = JSON.parse(h.change);
        text = Object.entries(changes)
          .map(
            ([key, v]) =>
              `${{ status: "状态", category: "分类", priority: "优先级", note: "备注", fix_version: "修复版本", retained: "保留", issue: "关联问题", deleteAttachment: "删除附件" }[key] || key}：${typeof v === "object" ? [stateLabels, categoryLabels, priorityLabels].map((m) => m[v.to]).find(Boolean) || String(v.to) : String(v)}`,
          )
          .join("；");
      } catch {}
      log.append(el("p", `${timeLabel(h.at)} · ${h.actor} · ${text}`));
    }
    root.append(log);
  }
  return root;
}
function errorWorkflow(record) {
  return workflowEditor(record, async (body) => {
    await mutate("/api/issues", body);
    await refresh();
    if (page === "diagnostics" && selectedReport)
      await openDiagnosticReport(selectedReport);
  });
}
function renderReportManagement(report) {
  const host = $("diagnostic-management");
  host.replaceChildren();
  const record = report.metadata;
  if (!record) return;
  const linked = availableIssues.find((r) => r.key === record.issue);
  if (linked) {
    host.append(
      el("p", "关联问题的统一处理记录（此报告作为排查证据）", "muted"),
      errorWorkflow(linked),
      el("p", "本报告的整理状态与附件管理", "muted"),
    );
  }
  host.append(
    workflowEditor(
      record,
      async (body) => {
        await mutate("/api/diagnostics/reports/" + record.id + "/manage", body);
        await refreshDiagnostics();
        await openDiagnosticReport(record.id);
      },
      { report: true, history: report.history || [] },
    ),
  );
}
function governancePanel(target, id, title) {
  let host = $(id);
  if (!host) {
    host = el("section", undefined, "panel governance-panel");
    host.id = id;
    $(target).prepend(host);
  }
  host.replaceChildren(el("h2", title));
  return host;
}
function renderGovernance() {
  if (!data?.governance) return;
  const health = governancePanel("view-overview", "data-health", "数据质量");
  health.append(
    el(
      "p",
      `当前渠道全部版本共有 ${data.governance.exclusions.length} 台设备被排除。受限数据不代表完整使用情况；Beta、Debug 与正式版分别统计。`,
      "muted",
    ),
  );
  const receiving = governancePanel(
    "view-receiving",
    "admission-summary",
    "近24小时接收保护（渠道全部版本）",
  );
  const grid = el("div", undefined, "governance-counters");
  for (const r of data.governance.reception)
    grid.append(
      el(
        "span",
        `${r.channel === "unknown" ? "未分渠道 · " : ""}${reasonLabels[r.reason] || r.reason}：${fmt(r.count)}`,
        "pill",
      ),
    );
  if (!grid.children.length) grid.append(el("p", "暂无接收处理记录", "muted"));
  receiving.append(
    grid,
    el(
      "p",
      "统计成功和重复按事件计数，完整报告和拒绝按请求计数。显示当前渠道及无法识别渠道的拒绝记录；普通接收明细保留7天，去重键保留90天。",
      "muted",
    ),
  );
  const host = governancePanel(
    "view-audience",
    "excluded-devices",
    "异常数据管理",
  );
  host.append(
    el(
      "p",
      "按安装记录排除当前渠道的数据，可恢复。不会删除原始统计；重装产生的新安装记录需另行判断。",
      "muted",
    ),
  );
  const devices = data.recent
    .filter(
      (r, i, all) =>
        all.findIndex((other) => other.device_key === r.device_key) === i,
    )
    .slice(0, 20);
  for (const row of devices) {
    const line = el("div", undefined, "governance-line"),
      button = el("button", "排除此设备", "text-button");
    line.append(
      el(
        "span",
        `${row.version} · ${row.brand} ${row.model} · ${timeLabel(row.received_at)}`,
      ),
      button,
    );
    button.onclick = async () => {
      const reason = await askReason("填写排除原因（仅当前渠道）");
      if (!reason?.trim()) return;
      button.disabled = true;
      try {
        await mutate("/api/exclusions", {
          event: row.event,
          excluded: true,
          reason,
        });
        await refresh();
      } catch (e) {
        toast(e.message);
        button.disabled = false;
      }
    };
    host.append(line);
  }
  for (const row of data.governance.exclusions) {
    const line = el("div", undefined, "governance-line"),
      button = el("button", "恢复统计", "text-button");
    line.append(el("span", `已排除：${row.reason}`), button);
    button.onclick = async () => {
      try {
        await mutate("/api/exclusions", {
          event: row.event,
          excluded: false,
          reason: "管理员恢复统计",
        });
        await refresh();
      } catch (e) {
        toast(e.message);
      }
    };
    host.append(line);
  }
}
async function loadStorage() {
  try {
    const u = await (
      await request(
        "/api/diagnostics/storage",
        undefined,
        new URLSearchParams(),
      )
    ).json();
    const host = $("diagnostic-storage");
    host.textContent = `服务器全部版本日志附件 ${reportSize(u.used)} / ${reportSize(u.quota)} · ${{ normal: "正常接收", warning: "容量预警", limited: "限制大附件", paused: "暂停附件接收" }[u.state]} · 手动保留及处理中 ${reportSize(u.retained)} · 正式版 ${reportSize(u.channels.production)} / Beta ${reportSize(u.channels.beta)} / Debug ${reportSize(u.channels.debug)} / 旧版 ${reportSize(u.channels.unknown)}`;
  } catch (e) {
    $("diagnostic-storage").textContent = "存储状态读取失败：" + e.message;
  }
}
function setupManagement() {
  const issueState = selectControl(stateLabels, "", "全部处理状态");
  issueState.id = "issue-state-filter";
  issueState.setAttribute("aria-label", "自动问题处理状态");
  issueState.onchange = () => {
    if (data) {
      renderPlaybackErrors();
      renderCrashes();
    }
  };
  document.querySelector(".error-filters").prepend(issueState);
  const list = document.querySelector(".diagnostic-list"),
    bar = el("div", undefined, "management-filters");
  for (const [labels, key, label] of [
    [channelNames, "channel", "全部渠道"],
    [stateLabels, "status", "全部状态"],
    [categoryLabels, "category", "全部分类"],
    [priorityLabels, "priority", "全部优先级"],
  ]) {
    const s = selectControl(labels, key === "channel" ? diagnosticChannel : "", label);
    s.setAttribute("aria-label", label);
    s.onchange = () => {
      if (key === "channel") {
        diagnosticChannel = s.value;
        $("version").value = "latest";
        diagnosticOffset = 0;
        reportSelection.clear();
        refreshDiagnostics();
      } else {
        if (key === "status") diagnosticStatus = s.value;
        if (key === "category") diagnosticCategory = s.value;
        if (key === "priority") diagnosticPriority = s.value;
        diagnosticOffset = 0;
        reportSelection.clear();
        refreshDiagnostics();
      }
    };
    bar.append(s);
  }
  const date = el("input");
  date.type = "date";
  date.setAttribute("aria-label", "报告接收日期（UTC）");
  date.onchange = () => {
    diagnosticDate = date.value;
    diagnosticOffset = 0;
    refreshDiagnostics();
  };
  bar.append(date);
  list.insertBefore(bar, $("diagnostic-list"));
  const bulk = el("div", undefined, "management-filters management-bulk"),
    select = selectControl(stateLabels, "pending"),
    category = selectControl(categoryLabels, "", "不修改分类"),
    priority = selectControl(priorityLabels, "", "不修改优先级"),
    button = el("button", "应用到勾选报告");
  select.setAttribute("aria-label", "批量处理状态");
  category.setAttribute("aria-label", "批量分类");
  priority.setAttribute("aria-label", "批量优先级");
  button.onclick = async () => {
    if (!reportSelection.size) return toast("请先勾选报告");
    let note;
    if (select.value === "closed") {
      note = await askReason("填写批量关闭原因");
      if (!note?.trim()) return;
    }
    button.disabled = true;
    try {
      await mutate("/api/diagnostics/reports/batch", {
        ids: [...reportSelection],
        patch: {
          status: select.value,
          ...(category.value ? { category: category.value } : {}),
          ...(priority.value ? { priority: priority.value } : {}),
          ...(note ? { note } : {}),
        },
      });
      reportSelection.clear();
      await refreshDiagnostics();
      if (selectedReport) await openDiagnosticReport(selectedReport);
    } catch (e) {
      toast(e.message);
    } finally {
      button.disabled = false;
    }
  };
  bulk.append(select, category, priority, button);
  list.insertBefore(bulk, $("diagnostic-list"));
  const pages = el("div", undefined, "management-filters management-pages");
  for (const [title, delta] of [
    ["上一页", -100],
    ["下一页", 100],
  ]) {
    const b = el("button", title, "text-button");
    b.onclick = () => {
      if (
        (delta > 0 && diagnosticReports.length < 100) ||
        (delta < 0 && diagnosticOffset === 0)
      )
        return;
      diagnosticOffset = Math.max(0, diagnosticOffset + delta);
      reportSelection.clear();
      refreshDiagnostics();
    };
    pages.append(b);
  }
  list.append(pages);
}
setupManagement();
