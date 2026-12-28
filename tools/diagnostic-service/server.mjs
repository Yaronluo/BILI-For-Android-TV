import { readFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import path from "node:path";
import { createService } from "./receiver.mjs";
export { createService };
if (
  process.argv[1] &&
  path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)
) {
  const server = await createService({
    directory: process.env.DIAGNOSTIC_DATA_DIR || "./data",
    adminToken:
      process.env.DIAGNOSTIC_ADMIN_TOKEN ||
      (process.env.DIAGNOSTIC_ADMIN_TOKEN_FILE
        ? (
            await readFile(process.env.DIAGNOSTIC_ADMIN_TOKEN_FILE, "utf8")
          ).trim()
        : undefined),
    retentionDays: Number(process.env.DIAGNOSTIC_RETENTION_DAYS || 14),
    quotaBytes: Number(process.env.DIAGNOSTIC_QUOTA_BYTES || 1024 ** 3),
  });
  server.listen(
    Number(process.env.PORT || 8787),
    process.env.HOST || "127.0.0.1",
    () => console.log("BILI diagnostic service ready"),
  );
}
