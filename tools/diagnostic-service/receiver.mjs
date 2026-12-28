import http from "node:http";
import { randomUUID, timingSafeEqual } from "node:crypto";
import {
  mkdir,
  readdir,
  readFile,
  rename,
  unlink,
  stat,
  statfs,
} from "node:fs/promises";
import { createReadStream, createWriteStream } from "node:fs";
import path from "node:path";
import { Transform } from "node:stream";
import { pipeline } from "node:stream/promises";
import { preview } from "./zip.mjs";
import { reportStore, fail } from "./store.mjs";
import { backup } from "node:sqlite";

export async function createService({
  directory,
  adminToken,
  retentionDays = 14,
  quotaBytes = 1024 ** 3,
  uploadLimit = 64 * 1024 ** 2,
}) {
  if (!adminToken || adminToken.length < 32)
    throw Error("DIAGNOSTIC_ADMIN_TOKEN must have at least 32 characters");
  if (
    !Number.isFinite(retentionDays) ||
    retentionDays <= 0 ||
    !Number.isSafeInteger(quotaBytes) ||
    quotaBytes <= 0
  )
    throw Error("Invalid retention or quota");
  await mkdir(directory, { recursive: true });
  const root = path.resolve(directory),
    store = await reportStore(root, adminToken, quotaBytes, retentionDays);
  const rates = new Map(),
    identities = new Set(),
    reservedChannels = { production: 0, beta: 0, debug: 0, unknown: 0 };
  let uploading = 0,
    reserved = 0;
  const equal = (a, b) => {
    const x = Buffer.from(a || ""),
      y = Buffer.from(b);
    return x.length === y.length && timingSafeEqual(x, y);
  };
  async function remove(id) {
    await unlink(path.join(root, id + ".zip")).catch((e) => {
      if (e.code !== "ENOENT") throw e;
    });
    store.db.prepare("UPDATE reports SET available=0 WHERE id=?").run(id);
  }
  async function clean() {
    for (const row of store.rows()) {
      const meta = JSON.parse(row.metadata);
      if (
        row.available &&
        !meta.retained &&
        !["investigating", "verifying"].includes(meta.status) &&
        Date.parse(row.expires) < Date.now()
      )
        await remove(row.id);
    }
  }
  await clean();
  const backups = path.join(root, "backups");
  await mkdir(backups, { recursive: true, mode: 0o700 });
  async function snapshot() {
    const day = new Date().toISOString().slice(0, 10);
    await backup(store.db, path.join(backups, day + ".sqlite3"));
    const cutoff = new Date(Date.now() - 6 * 86400000)
      .toISOString()
      .slice(0, 10);
    for (const name of await readdir(backups))
      if (
        /^\d{4}-\d{2}-\d{2}\.sqlite3$/.test(name) &&
        name.slice(0, 10) < cutoff
      )
        await unlink(path.join(backups, name));
  }
  await snapshot();
  for (const name of await readdir(root))
    if (/^[a-f0-9-]{36}\.partial$/.test(name))
      await unlink(path.join(root, name));
  let snapshotTask = null;
  const timer = setInterval(() => {
    if (!snapshotTask)
      snapshotTask = clean()
        .then(snapshot)
        .catch(() => {})
        .finally(() => {
          snapshotTask = null;
        });
  }, 3600000).unref();
  const server = http.createServer(async (req, res) => {
    res.setHeader("Cache-Control", "no-store");
    res.setHeader("X-Content-Type-Options", "nosniff");
    res.setHeader("Referrer-Policy", "no-referrer");
    res.setHeader(
      "Content-Security-Policy",
      "default-src 'none'; script-src 'self'; style-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'",
    );
    const json = (status, value) => {
      if (status === 429 || status === 507 || status === 201)
        res.setHeader("Retry-After", String(value.retryAfter || 60));
      res.writeHead(status, {
        "Content-Type": "application/json; charset=utf-8",
      });
      res.end(JSON.stringify(value));
    };
    let temporary;
    try {
      const url = new URL(req.url, "http://localhost");
      if (req.method === "GET" && url.pathname === "/") {
        res.writeHead(200, { "Content-Type": "text/html; charset=utf-8" });
        res.end(await readFile(new URL("./admin.html", import.meta.url)));
        return;
      }
      if (req.method === "GET" && url.pathname === "/admin.js") {
        res.writeHead(200, {
          "Content-Type": "text/javascript; charset=utf-8",
        });
        res.end(await readFile(new URL("./admin.js", import.meta.url)));
        return;
      }
      if (req.method === "POST" && url.pathname === "/api/reports") {
        const relay = equal(req.headers["x-bili-relay"], adminToken);
        const source =
          relay && /^[a-f0-9]{64}$/.test(req.headers["x-bili-source"] || "")
            ? req.headers["x-bili-source"]
            : store.hash(req.socket.remoteAddress || "unknown");
        const now = Date.now();
        for (const [k, v] of rates) if (now - v.start >= 60000) rates.delete(k);
        if (rates.size >= 10000 && !rates.has(source))
          throw fail(429, "接收繁忙");
        const rate = rates.get(source) || { start: now, count: 0 };
        rates.set(source, rate);
        if (++rate.count > 30 || uploading >= 2)
          throw fail(429, "提交繁忙，请稍后再试");
        if (
          req.headers["content-type"] !== "application/zip" ||
          req.headers["transfer-encoding"]
        )
          throw fail(415, "ZIP required");
        const bytes = Number(req.headers["content-length"]);
        if (!Number.isSafeInteger(bytes) || bytes < 22 || bytes > uploadLimit)
          throw fail(413, "Report too large or length missing");
        const supplied =
          relay &&
          /^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/.test(
            req.headers["x-bili-install"] || "",
          )
            ? req.headers["x-bili-install"]
            : source;
        const channel =
          relay &&
          ["production", "beta", "debug"].includes(
            req.headers["x-bili-channel"],
          )
            ? req.headers["x-bili-channel"]
            : "unknown";
        const identity = store.hash(channel + ":" + supplied);
        if (identities.has(identity)) throw fail(429, "该设备已有上传任务");
        await clean();
        const disk = await statfs(root);
        if (disk.bavail * disk.bsize - bytes - reserved < 128 * 1024 ** 2)
          throw fail(507, "服务器预留空间不足", 3600);
        if (store.usage().used + reserved + bytes > quotaBytes * 0.95)
          throw fail(507, "日志空间不足", 3600);
        if (
          store.usage().channels[channel] + reservedChannels[channel] + bytes >
          quotaBytes *
            { production: 0.55, beta: 0.25, debug: 0.1, unknown: 0.1 }[channel]
        )
          throw fail(507, "当前渠道的日志配额不足", 3600);
        // No await between admission and reservation.
        const cooldown = store.admit(identity, channel, bytes);
        uploading++;
        reserved += bytes;
        reservedChannels[channel] += bytes;
        identities.add(identity);
        try {
          const id = randomUUID();
          temporary = path.join(root, id + ".partial");
          let received = 0;
          const limiter = new Transform({
            transform(chunk, _encoding, callback) {
              received += chunk.length;
              callback(
                received > bytes || received > uploadLimit
                  ? Error("Upload exceeds limit")
                  : null,
                chunk,
              );
            },
          });
          req.setTimeout(120000, () => req.destroy());
          await pipeline(
            req,
            limiter,
            createWriteStream(temporary, { flags: "wx", mode: 0o600 }),
          );
          if (received !== bytes) throw Error("Incomplete upload");
          const report = preview(await readFile(temporary));
          await rename(temporary, path.join(root, id + ".zip"));
          temporary = undefined;
          try {
            store.add(
              id,
              identity,
              channel,
              bytes,
              report.summary,
              supplied !== source,
            );
          } catch (e) {
            await unlink(path.join(root, id + ".zip"));
            throw e;
          }
          json(201, { id, retryAfter: cooldown });
        } finally {
          uploading--;
          reserved -= bytes;
          reservedChannels[channel] -= bytes;
          identities.delete(identity);
        }
        return;
      }
      if (!equal(req.headers.authorization, `Bearer ${adminToken}`))
        throw fail(401, "Authentication required");
      if (req.method === "GET" && url.pathname === "/api/storage") {
        await clean();
        json(200, store.usage());
        return;
      }
      if (req.method === "GET" && url.pathname === "/api/reports") {
        await clean();
        const offset = Number(url.searchParams.get("offset") || 0),
          limit = Number(url.searchParams.get("limit") || 100),
          channel = url.searchParams.get("channel") || "";
        if (
          !Number.isSafeInteger(offset) ||
          offset < 0 ||
          !Number.isSafeInteger(limit) ||
          limit < 1 ||
          limit > 100 ||
          (channel &&
            !["production", "beta", "debug", "unknown"].includes(channel))
        )
          throw fail(400, "Invalid page");
        const filters = Object.fromEntries(
          ["status", "category", "priority", "date", "search"].map((k) => [
            k,
            (url.searchParams.get(k) || "").slice(0, 200),
          ]),
        );
        json(200, store.list(channel, offset, limit, filters));
        return;
      }
      if (
        req.method === "POST" &&
        (url.pathname === "/api/reports/batch" ||
          /^\/api\/reports\/[a-f0-9-]{36}\/manage$/.test(url.pathname))
      ) {
        const length = Number(req.headers["content-length"]);
        if (
          req.headers["content-type"] !== "application/json" ||
          req.headers["transfer-encoding"] ||
          !Number.isSafeInteger(length) ||
          length < 1 ||
          length > 32768
        )
          throw fail(400, "Invalid body");
        let raw = "";
        for await (const chunk of req) {
          raw += chunk;
          if (Buffer.byteLength(raw) > 32768) throw fail(413, "Too large");
        }
        const body = JSON.parse(raw),
          ids = url.pathname.endsWith("/batch")
            ? body.ids
            : [url.pathname.split("/")[3]],
          patch = url.pathname.endsWith("/batch") ? body.patch : body;
        const results = store.manage(
          ids,
          patch,
          req.headers["x-bili-actor"] || "admin",
        );
        if (patch.deleteAttachment) for (const id of ids) await remove(id);
        json(
          200,
          results.map((r) => ({
            ...r,
            available: patch.deleteAttachment ? false : r.available,
          })),
        );
        return;
      }
      const match = /^\/api\/reports\/([a-f0-9-]{36})(\/file)?$/.exec(
        url.pathname,
      );
      if (!match || req.method !== "GET") throw fail(404, "Not found");
      await clean();
      const metadata = store.get(match[1]);
      if (!metadata) throw fail(404, "Report not found");
      if (!metadata.available) {
        if (match[2]) throw fail(404, "附件已到期或移除");
        json(200, {
          metadata,
          history: store.history(match[1]),
          summary: "",
          logs: [],
          evidence: [],
          files: [],
        });
        return;
      }
      const file = path.join(root, match[1] + ".zip");
      if (match[2]) {
        const info = await stat(file);
        res.writeHead(200, {
          "Content-Type": "application/zip",
          "Content-Length": info.size,
          "Content-Disposition": `attachment; filename="bili-report-${match[1]}.zip"`,
        });
        await pipeline(createReadStream(file), res);
      } else
        json(200, {
          ...preview(await readFile(file)),
          metadata,
          history: store.history(match[1]),
        });
    } catch (error) {
      if (temporary) {
        await unlink(temporary).catch(() => {});
        temporary = undefined;
      }
      const databaseFailure = String(error.code || "").startsWith("ERR_SQLITE");
      req.resume();
      if (!res.headersSent && !res.destroyed)
        json(
          error.status ||
            (databaseFailure ? 503 : error.code === "ENOENT" ? 404 : 400),
          {
            error: error.status
              ? error.message
              : databaseFailure
                ? "报告数据库暂不可用，请稍后重试"
                : "Invalid or unavailable report",
            retryAfter: error.retryAfter || 60,
          },
        );
    } finally {
      if (temporary) await unlink(temporary).catch(() => {});
    }
  });
  server.requestTimeout = 120000;
  server.headersTimeout = 10000;
  server.on("close", () => {
    clearInterval(timer);
    if (snapshotTask) snapshotTask.finally(() => store.close());
    else store.close();
  });
  return server;
}
