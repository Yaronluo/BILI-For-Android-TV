import { DatabaseSync } from "node:sqlite";
import { createHmac } from "node:crypto";
import { readFile, stat, readdir } from "node:fs/promises";
import path from "node:path";
import { entries, readEntry } from "./zip.mjs";

export const statuses = [
  "pending",
  "investigating",
  "verifying",
  "resolved",
  "closed",
];
export const categories = [
  "crash",
  "playback",
  "login",
  "network",
  "focus",
  "performance",
  "other",
];
export const priorities = ["low", "normal", "high", "urgent"];
export const defaults = {
  status: "pending",
  category: "other",
  priority: "normal",
  note: "",
  fix_version: "",
  issue: "",
  retained: false,
};

const autoReasonLabels = new Map(Object.entries({
  stall: "缓冲无进展",
  dns: "域名解析失败",
  certificate: "证书过期",
  "activity-not-found": "系统界面不可用",
  "behind-live-window": "落后于直播窗口",
  "hls-stuck": "HLS 播放列表停滞",
  "hls-reset": "HLS 播放列表重置",
  parser: "媒体解析失败",
  "stream-reset": "媒体连接被重置",
  eof: "媒体流提前结束",
  protocol: "媒体协议错误",
  errno: "网络连接错误",
  "socket-timeout": "网络连接超时",
  "exo-timeout": "播放器超时",
  "decoder-no-compatible": "无兼容解码格式",
  "decoder-illegal-state": "解码器状态异常",
  "illegal-argument": "播放器参数异常",
}));

function autoReason(summary) {
  const problem = /^problem=(.*)$/m.exec(summary)?.[1].trim();
  if (!problem) return null;
  return /^自动提交 ([a-z0-9-]{1,40})$/.exec(problem)?.[1] || "";
}

function submissionLabel(reason) {
  if (reason == null) return "来源未知";
  if (!reason) return "手动上传";
  const label = autoReasonLabels.get(reason)
    || (/^http-\d{3}$/.test(reason) ? "HTTP " + reason.slice(5) : null)
    || (/^decoder(?:-\d+)?$/.test(reason) ? "解码失败" : reason);
  return "自动上传 · " + label;
}

export function fail(status, error, retryAfter = 60) {
  return Object.assign(Error(error), { status, retryAfter });
}

export async function reportStore(root, secret, quotaBytes, retentionDays) {
  const db = new DatabaseSync(path.join(root, "reports.sqlite3"));
  db.exec(`PRAGMA journal_mode=WAL; PRAGMA max_page_count=8192;
    CREATE TABLE IF NOT EXISTS reports(id TEXT PRIMARY KEY,created TEXT,bytes INTEGER,identity TEXT,channel TEXT,metadata TEXT,revision INTEGER DEFAULT 0,available INTEGER DEFAULT 1,expires TEXT);
    CREATE TABLE IF NOT EXISTS history(report TEXT,at TEXT,actor TEXT,change TEXT);
    CREATE INDEX IF NOT EXISTS history_report ON history(report,at);
    CREATE TABLE IF NOT EXISTS attempts(identity TEXT,day TEXT,count INTEGER,last REAL,PRIMARY KEY(identity,day));
    CREATE TABLE IF NOT EXISTS allowances(identity TEXT PRIMARY KEY,expires REAL);`);
  const hash = (value) =>
    createHmac("sha256", secret).update(value).digest("hex");
  const rows = () =>
    db.prepare("SELECT * FROM reports ORDER BY created DESC,id DESC").all();
  const parse = (row) => {
    const metadata = JSON.parse(row.metadata);
    return {
      ...row,
      ...metadata,
      submissionLabel: submissionLabel(metadata.autoReason),
      available: !!row.available,
      identity: undefined,
      metadata: undefined,
    };
  };
  const needsSubmission = db.prepare(
    "SELECT 1 FROM reports WHERE id=? AND available=1 AND json_type(metadata,'$.autoReason') IS NULL",
  );
  const saveSubmission = db.prepare(
    "UPDATE reports SET metadata=json_set(metadata,'$.autoReason',?) WHERE id=?",
  );
  for (const name of await readdir(root))
    if (/^[a-f0-9-]{36}\.zip$/.test(name)) {
      const entryPath = path.join(root, name),
        file = await stat(entryPath),
        id = name.slice(0, -4),
        created = new Date(file.mtimeMs).toISOString();
      db.prepare("INSERT OR IGNORE INTO reports VALUES(?,?,?,?,?,?,0,1,?)").run(
        id,
        created,
        file.size,
        "legacy",
        "unknown",
        JSON.stringify(defaults),
        new Date(file.mtimeMs + retentionDays * 86400000).toISOString(),
      );
      if (needsSubmission.get(id)) {
        let reason = null;
        if (file.size <= 64 * 1024 ** 2) {
          try {
            const archive = await readFile(entryPath);
            const summary = readEntry(archive, entries(archive).find(e => e.name === "summary.txt"), 65536);
            reason = autoReason(summary);
          } catch {
            // A legacy archive with no readable summary keeps an unknown submission source.
          }
        }
        saveSubmission.run(reason, id);
      }
    }
  return {
    db,
    hash,
    rows,
    list(channel = "", offset = 0, limit = 100, filters = {}) {
      return rows()
        .map(parse)
        .filter(
          (r) =>
            (!channel || r.channel === channel) &&
            ["status", "category", "priority"].every(
              (k) => !filters[k] || r[k] === filters[k],
            ) &&
            (!filters.date || r.created.startsWith(filters.date)) &&
            (!filters.search ||
              [r.id, r.device, r.version, r.note, r.autoReason, r.submissionLabel]
                .join(" ")
                .toLowerCase()
                .includes(filters.search.toLowerCase())),
        )
        .slice(offset, offset + limit);
    },
    get(id) {
      const row = db.prepare("SELECT * FROM reports WHERE id=?").get(id);
      return row ? parse(row) : null;
    },
    usage() {
      const all = rows(),
        used = all.filter((r) => r.available).reduce((n, r) => n + r.bytes, 0);
      const channels = Object.fromEntries(
        ["production", "beta", "debug", "unknown"].map((c) => [
          c,
          all
            .filter((r) => r.available && r.channel === c)
            .reduce((n, r) => n + r.bytes, 0),
        ]),
      );
      return {
        used,
        quota: quotaBytes,
        channels,
        state:
          used >= quotaBytes * 0.95
            ? "paused"
            : used >= quotaBytes * 0.9
              ? "limited"
              : used >= quotaBytes * 0.8
                ? "warning"
                : "normal",
        total: all.length,
        retained: all
          .filter(
            (r) =>
              r.available &&
              (JSON.parse(r.metadata).retained ||
                ["investigating", "verifying"].includes(
                  JSON.parse(r.metadata).status,
                )),
          )
          .reduce((n, r) => n + r.bytes, 0),
      };
    },
    admit(identity, channel, bytes) {
      const day = new Date().toISOString().slice(0, 10),
        now = Date.now(),
        old = db
          .prepare("SELECT * FROM attempts WHERE identity=? AND day=?")
          .get(identity, day);
      const raised =
        (db
          .prepare("SELECT expires FROM allowances WHERE identity=?")
          .get(identity)?.expires || 0) > now;
      const cooldown = raised ? 60000 : 600000,
        daily = raised ? 20 : 5;
      if (old && now - old.last < cooldown)
        throw fail(
          429,
          "提交过于频繁，请稍后再试",
          Math.ceil((cooldown - now + old.last) / 1000),
        );
      if (old?.count >= daily)
        throw fail(
          429,
          "今天的提交次数已用完，请明天再试",
          Math.ceil((Date.parse(day) + 86400000 - now) / 1000),
        );
      if (
        db
          .prepare(
            "SELECT count(*) n FROM reports WHERE identity=? AND available=1",
          )
          .get(identity).n >= (raised ? 20 : 5)
      )
        throw fail(
          429,
          "该设备已保留的日志达到上限，请等待处理或附件到期",
          3600,
        );
      const u = this.usage(),
        share = { production: 0.55, beta: 0.25, debug: 0.1, unknown: 0.1 }[
          channel
        ];
      if (
        u.used + bytes > quotaBytes * 0.95 ||
        u.channels[channel] + bytes > quotaBytes * share
      )
        throw fail(507, "日志存储配额不足，请稍后再试", 3600);
      if (u.used >= quotaBytes * 0.9 && bytes > 2 * 1024 ** 2)
        throw fail(507, "当前仅接收不超过2MB的报告", 3600);
      if (db.prepare("SELECT count(*) n FROM reports").get().n >= 10000)
        throw fail(507, "报告记录已达上限，请管理员归档", 3600);
      db.prepare(
        "INSERT INTO attempts VALUES(?,?,1,?) ON CONFLICT DO UPDATE SET count=count+1,last=excluded.last",
      ).run(identity, day, now);
      db.prepare("DELETE FROM attempts WHERE day<?").run(
        new Date(now - 2 * 86400000).toISOString().slice(0, 10),
      );
      db.prepare("DELETE FROM allowances WHERE expires<=?").run(now);
      return cooldown / 1000;
    },
    add(id, identity, channel, bytes, summary, identified = false) {
      const created = new Date().toISOString(),
        metadata = {
          ...defaults,
          identified,
          autoReason: autoReason(summary),
          device:
            /^device=(.*)$/m.exec(summary)?.[1]?.slice(0, 160) || "未知设备",
          version:
            /^app=(.*)$/m.exec(summary)?.[1]?.slice(0, 100) || "未知版本",
        };
      db.prepare("INSERT INTO reports VALUES(?,?,?,?,?,?,0,1,?)").run(
        id,
        created,
        bytes,
        identity,
        channel,
        JSON.stringify(metadata),
        new Date(Date.now() + retentionDays * 86400000).toISOString(),
      );
    },
    manage(ids, patch, actor = "admin") {
      if (
        !Array.isArray(ids) ||
        !ids.length ||
        ids.length > 100 ||
        new Set(ids).size !== ids.length
      )
        throw fail(400, "请选择1至100份报告");
      if (
        !patch ||
        typeof patch !== "object" ||
        Array.isArray(patch) ||
        Object.keys(patch).some(
          (k) =>
            ![
              ...Object.keys(defaults),
              "revision",
              "deleteAttachment",
              "quotaOverride",
            ].includes(k),
        )
      )
        throw fail(400, "无效字段");
      for (const [field, allowed] of [
        ["status", statuses],
        ["category", categories],
        ["priority", priorities],
      ])
        if (field in patch && !allowed.includes(patch[field]))
          throw fail(400, "无效状态或分类");
      for (const [field, max] of [
        ["note", 2000],
        ["fix_version", 80],
        ["issue", 100],
      ])
        if (
          field in patch &&
          (typeof patch[field] !== "string" || patch[field].length > max)
        )
          throw fail(400, "文本过长或格式无效");
      for (const key of ["retained", "deleteAttachment", "quotaOverride"])
        if (key in patch && typeof patch[key] !== "boolean")
          throw fail(400, "无效选项");
      db.exec("BEGIN IMMEDIATE");
      try {
        const results = [];
        for (const id of ids) {
          const old = this.get(id);
          if (!old) throw fail(404, "报告不存在");
          if ("revision" in patch && patch.revision !== old.revision)
            throw fail(409, "报告已被修改，请刷新后重试");
          const next = {
            ...Object.fromEntries(
              [
                ...Object.keys(defaults),
                "device",
                "version",
                "autoReason",
                "identified",
                "quotaUntil",
              ]
                .filter((k) => old[k] !== undefined)
                .map((k) => [k, old[k]]),
            ),
            ...patch,
          };
          delete next.revision;
          delete next.deleteAttachment;
          delete next.quotaOverride;
          if ("quotaOverride" in patch) {
            if (!old.identified)
              throw fail(
                400,
                "旧报告没有独立设备标识，请先更新Beta并提交一份报告",
              );
            const identity = db
              .prepare("SELECT identity FROM reports WHERE id=?")
              .get(id).identity;
            const expires = patch.quotaOverride ? Date.now() + 86400000 : 0;
            db.prepare("INSERT OR REPLACE INTO allowances VALUES (?,?)").run(
              identity,
              expires,
            );
            next.quotaUntil = expires ? new Date(expires).toISOString() : "";
          }
          if (next.status === "closed" && !next.note.trim())
            throw fail(400, "关闭报告时请填写原因");
          if (
            patch.deleteAttachment &&
            (next.retained ||
              ["investigating", "verifying"].includes(next.status))
          )
            throw fail(409, "请先取消保留或结束处理，再删除附件");
          const oldProtected =
              old.retained ||
              ["investigating", "verifying"].includes(old.status),
            newProtected =
              next.retained ||
              ["investigating", "verifying"].includes(next.status);
          if (
            old.available &&
            !oldProtected &&
            newProtected &&
            this.usage().retained + old.bytes > quotaBytes * 0.3
          )
            throw fail(507, "保留及处理中附件预算已满");
          const expires =
            ["resolved", "closed"].includes(next.status) &&
            old.status !== next.status
              ? new Date(Date.now() + 7 * 86400000).toISOString()
              : old.expires;
          db.prepare(
            "UPDATE reports SET metadata=?,revision=revision+1,expires=? WHERE id=?",
          ).run(JSON.stringify(next), expires, id);
          const changes = Object.fromEntries(
            Object.keys(next)
              .filter((k) => next[k] !== old[k])
              .map((k) => [k, { from: old[k], to: next[k] }]),
          );
          if (patch.deleteAttachment) changes.deleteAttachment = true;
          db.prepare("INSERT INTO history VALUES(?,?,?,?)").run(
            id,
            new Date().toISOString(),
            actor.slice(0, 64),
            JSON.stringify(changes),
          );
          results.push(this.get(id));
          db.prepare(
            "DELETE FROM history WHERE report=? AND rowid NOT IN (SELECT rowid FROM history WHERE report=? ORDER BY rowid DESC LIMIT 30)",
          ).run(id, id);
        }
        db.exec("COMMIT");
        return results;
      } catch (e) {
        db.exec("ROLLBACK");
        throw e;
      }
    },
    history(id) {
      return db
        .prepare(
          "SELECT at,actor,change FROM history WHERE report=? ORDER BY rowid DESC LIMIT 30",
        )
        .all(id);
    },
    close() {
      db.close();
    },
  };
}
