#!/usr/bin/env node
// Deploy euristic-server through the Muse Cloudflare connector OAuth.
// No raw Cloudflare token is read, printed, or stored by this script;
// /opt/hatch/bin/cloudflare owns the credentials.
//
// Steps: bundle src/worker.js with esbuild -> discover the account that
// owns zone xbibzsubdo.web.id + the update-server Worker -> multipart PUT
// the script (DO binding + SQLite migration + service binding) -> attach
// custom domain euristic.xbibzsubdo.web.id -> verify.

import { spawnSync } from "node:child_process";
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";
import path from "node:path";

const root = path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const CONNECTOR = "/opt/hatch/bin/cloudflare";
const WORKER_NAME = "euristic-server";
const HOSTNAME = "euristic.xbibzsubdo.web.id";
const ZONE_NAME = "xbibzsubdo.web.id";

function cfExecute(code, accountId) {
  const args = { code };
  if (accountId) args.account_id = accountId;
  const res = spawnSync(CONNECTOR, ["execute", "--arguments-json", JSON.stringify(args)], {
    encoding: "utf8",
    maxBuffer: 16 * 1024 * 1024,
  });
  if (res.status !== 0) {
    throw new Error(`cloudflare connector exited ${res.status}: ${res.stderr?.slice(0, 500)}`);
  }
  let parsed;
  try {
    parsed = JSON.parse(res.stdout);
  } catch {
    throw new Error(`unparseable connector output: ${res.stdout.slice(0, 500)}`);
  }
  const text = parsed.content?.[0]?.text ?? "";
  if (parsed.isError) throw new Error(text);
  try {
    return JSON.parse(text);
  } catch {
    return text;
  }
}

async function bundle() {
  const require = createRequire(import.meta.url);
  let esbuild;
  try {
    esbuild = require("esbuild");
  } catch {
    // Shared local toolchain (see ~/TOOLS.md / update-server setup).
    esbuild = require(
      path.join(process.env.HOME, "workspace/tools/wrangler/node_modules/esbuild"),
    );
  }
  const result = await esbuild.build({
    entryPoints: [path.join(root, "src/worker.js")],
    bundle: true,
    format: "esm",
    target: "es2022",
    write: false,
  });
  return result.outputFiles[0].text;
}

function discoverAccount() {
  // Without account_id the connector lists the session's accounts.
  let accountIds = [];
  try {
    const res = cfExecute(
      "async () => { const r = await cloudflare.request({method:'GET',path:'/accounts'}); return (r.result ?? []).map(a => a.id); }",
    );
    if (Array.isArray(res)) accountIds = res;
  } catch (err) {
    accountIds = [...String(err.message).matchAll(/\b[0-9a-f]{32}\b/g)].map((m) => m[0]);
  }
  if (!accountIds.length) throw new Error("could not discover Cloudflare accounts");
  for (const accountId of [...new Set(accountIds)]) {
    const probe = cfExecute(
      `async () => {
        const zones = await cloudflare.request({method:'GET',path:'/zones',query:{name:${JSON.stringify(ZONE_NAME)}}});
        let scripts = [];
        try {
          const s = await cloudflare.request({method:'GET',path:\`/accounts/\${accountId}/workers/scripts\`});
          scripts = (s.result ?? []).map(x => x.id);
        } catch {}
        return { zones: (zones.result ?? []).map(z => ({id: z.id, name: z.name})), scripts };
      }`,
      accountId,
    );
    const zone = probe.zones?.[0];
    if (zone && probe.scripts?.includes("update-server")) {
      return { accountId, zoneId: zone.id };
    }
  }
  throw new Error(`no account owns zone ${ZONE_NAME} with an update-server Worker`);
}

function uploadScript(accountId, code, withMigration) {
  const metadata = {
    main_module: "worker.js",
    compatibility_date: "2026-01-01",
    bindings: [
      { type: "durable_object_namespace", name: "ROOMS", class_name: "ListenRoom" },
      { type: "service", name: "UPDATE_SERVER", service: "update-server" },
    ],
    observability: { enabled: true },
  };
  if (withMigration) {
    metadata.migrations = { new_tag: "v1", new_sqlite_classes: ["ListenRoom"] };
  }
  return cfExecute(
    `async () => {
      const code = ${JSON.stringify(code)};
      const metadata = ${JSON.stringify(metadata)};
      const form = new FormData();
      form.append("metadata", new Blob([JSON.stringify(metadata)], { type: "application/json" }));
      form.append("worker.js", new Blob([code], { type: "application/javascript+module" }), "worker.js");
      const res = await cloudflare.request({
        method: "PUT",
        path: \`/accounts/\${accountId}/workers/scripts/${WORKER_NAME}\`,
        body: form,
      });
      return { success: res.success, id: res.result?.id, modified_on: res.result?.modified_on };
    }`,
    accountId,
  );
}

function attachDomain(accountId, zoneId) {
  return cfExecute(
    `async () => {
      const res = await cloudflare.request({
        method: "PUT",
        path: \`/accounts/\${accountId}/workers/domains\`,
        body: {
          environment: "production",
          hostname: ${JSON.stringify(HOSTNAME)},
          service: ${JSON.stringify(WORKER_NAME)},
          zone_id: ${JSON.stringify(zoneId)},
        },
      });
      return { success: res.success, hostname: res.result?.hostname, service: res.result?.service };
    }`,
    accountId,
  );
}

function verify(accountId) {
  return cfExecute(
    `async () => {
      const domains = await cloudflare.request({method:'GET',path:\`/accounts/\${accountId}/workers/domains\`});
      const mine = (domains.result ?? []).filter(d => d.hostname === ${JSON.stringify(HOSTNAME)});
      let settings = null;
      try {
        const s = await cloudflare.request({method:'GET',path:\`/accounts/\${accountId}/workers/scripts/${WORKER_NAME}/settings\`});
        settings = {
          bindings: (s.result?.bindings ?? []).map(b => ({type: b.type, name: b.name, class_name: b.class_name, service: b.service})),
          compatibility_date: s.result?.compatibility_date,
        };
      } catch (e) { settings = String(e).slice(0, 300); }
      return { domains: mine.map(d => ({hostname: d.hostname, service: d.service})), settings };
    }`,
    accountId,
  );
}

const code = await bundle();
console.log(`bundled worker: ${code.length} bytes`);
const { accountId, zoneId } = discoverAccount();
console.log(`account/zone discovered for ${ZONE_NAME}`);

let uploaded;
try {
  uploaded = uploadScript(accountId, code, true);
} catch (err) {
  // Redeploy after the v1 migration already landed: retry without it.
  if (/migration/i.test(String(err.message))) {
    console.log("migration already applied, retrying upload without migrations");
    uploaded = uploadScript(accountId, code, false);
  } else {
    throw err;
  }
}
console.log("script uploaded:", JSON.stringify(uploaded));
console.log("domain attached:", JSON.stringify(attachDomain(accountId, zoneId)));
console.log("verify:", JSON.stringify(verify(accountId), null, 2));
