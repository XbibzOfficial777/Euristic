// xbibz update server — read-only public auto-update host.
// Storage: Workers Static Assets (no KV, no R2). APK per ABI (<=25 MiB
// per asset) + manifest JSON are static assets attached to this Worker;
// static asset requests are free and unlimited. The universal APK is not
// hosted (65 MB > 25 MiB asset limit); the updater picks per-ABI.

const SERVICE = "xbibz-update-server";
// Registry app yang dilayani server ini. Tambah app baru di sini setelah
// manifest-nya ada di public/<app>/latest.json. Tiap app punya subdomain
// sendiri (euristic.* khusus Euristic; update.* indeks + MB Account);
// path tetap /<app>/... di semua host karena satu Worker + satu tree aset.
const APPS = [
  { id: "euristic", name: "Euristic", packageName: "com.app.euristic", available: true, origin: "https://euristic.xbibzsubdo.web.id" },
  { id: "mb-account", name: "MB Account", packageName: "app.mb.account", available: false, origin: "https://update.xbibzsubdo.web.id" },
];

function json(body, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(body, null, 2) + "\n", {
    status,
    headers: { "content-type": "application/json; charset=utf-8", ...extraHeaders },
  });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname;

    if (request.method !== "GET" && request.method !== "HEAD") {
      return json({ ok: false, error: "method_not_allowed" }, 405, { allow: "GET, HEAD" });
    }

    if (path === "/health") {
      return json(
        { ok: true, service: SERVICE, version: env.SERVICE_VERSION || "2.0.0", storage: "static-assets", time: new Date().toISOString() },
        200,
        { "cache-control": "no-store" }
      );
    }

    // Website resmi Euristic di host euristic.* (update.* tetap indeks).
    if (path === "/index.html" || path.startsWith("/web/") ||
        ["/favicon.ico","/robots.txt","/sitemap.xml","/llms.txt","/site.webmanifest"].includes(path) ||
        (url.hostname.startsWith("euristic.") && path === "/")) {
      const assetPath = path === "/" ? "/index.html" : path;
      const asset = await env.ASSETS.fetch(new Request(new URL(assetPath, url)));
      if (asset.ok) {
        const headers = new Headers(asset.headers);
        // Static Assets uploaded via API may carry octet-stream; browsers
        // then download the page as a file named "download". Force the
        // real type by extension and never send a disposition here.
        const types = { html: "text/html; charset=utf-8", webp: "image/webp", png: "image/png", jpg: "image/jpeg", svg: "image/svg+xml", css: "text/css; charset=utf-8", js: "text/javascript; charset=utf-8", ico: "image/x-icon", txt: "text/plain; charset=utf-8", xml: "application/xml; charset=utf-8", webmanifest: "application/manifest+json; charset=utf-8" };
        const ext = assetPath.split(".").pop().toLowerCase();
        if (types[ext]) headers.set("content-type", types[ext]);
        headers.delete("content-disposition");
        headers.set("cache-control", path === "/"
          ? "public, max-age=300, must-revalidate"
          : "public, max-age=86400");
        return new Response(request.method === "HEAD" ? null : asset.body, { status: 200, headers });
      }
    }

    if (path === "/latest.json" || path === "/") {
      const apps = [];
      for (const app of APPS) {
        const entry = {
          id: app.id,
          name: app.name,
          packageName: app.packageName,
          available: app.available,
          manifest: `${app.origin}/${app.id}/latest.json`,
        };
        if (app.available) {
          try {
            const mf = await env.ASSETS.fetch(new Request(new URL(`/${app.id}/latest.json`, url)));
            if (mf.ok) {
              const m = await mf.json();
              entry.versionName = m.versionName;
              entry.versionCode = m.versionCode;
              entry.publishedAt = m.publishedAt;
            }
          } catch {}
        }
        apps.push(entry);
      }
      if (path === "/latest.json") {
        return json(
          { ok: true, service: SERVICE, apps },
          200,
          { "cache-control": "public, max-age=60, must-revalidate" }
        );
      }
      const rows = apps.map((a) => `
        <li>
          <strong>${a.name}</strong>
          ${a.available
            ? `<span class="ver">v${a.versionName} (${a.versionCode})</span>
               <a href="${a.manifest}">latest.json</a>`
            : `<span class="soon">coming soon</span>`}
        </li>`).join("");
      const html = `<!doctype html>
<html lang="id"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>xbibz update server</title>
<style>
  body{font-family:system-ui,sans-serif;background:#0d1114;color:#f5f5f5;
       margin:0;padding:48px 20px;display:flex;justify-content:center}
  main{width:100%;max-width:520px}
  h1{font-size:24px;margin:0 0 4px}
  p{color:#9aa0a6;margin:0 0 24px}
  ul{list-style:none;margin:0;padding:0;display:grid;gap:12px}
  li{background:#171b1e;border-radius:16px;padding:16px 20px;
     display:flex;align-items:center;gap:12px;flex-wrap:wrap}
  .ver{color:#9aa0a6}
  .soon{color:#9aa0a6;font-style:italic}
  a{color:#7dd3fc;margin-left:auto;text-decoration:none}
  a:hover{text-decoration:underline}
  footer{color:#9aa0a6;margin-top:24px;font-size:14px}
  footer a{margin:0}
</style></head><body><main>
  <h1>xbibz update server</h1>
  <p>Server auto-update aplikasi Xbibz Official.</p>
  <ul>${rows}</ul>
  <footer>Indeks JSON: <a href="/latest.json">/latest.json</a></footer>
</main></body></html>\n`;
      return new Response(request.method === "HEAD" ? null : html, {
        status: 200,
        headers: {
          "content-type": "text/html; charset=utf-8",
          "cache-control": "public, max-age=60, must-revalidate",
        },
      });
    }

    const isManifest = /^\/[a-z0-9-]+\/latest\.json$/.test(path);
    const isApk = /^\/[a-z0-9-]+\/[0-9][A-Za-z0-9._-]*\/[A-Za-z0-9._-]+\.apk$/.test(path);
    if (!isManifest && !isApk) {
      return json({ ok: false, error: "not_found", path }, 404);
    }

    const asset = await env.ASSETS.fetch(request);
    if (asset.status === 404) {
      return json({ ok: false, error: "not_found", path }, 404);
    }

    const headers = new Headers(asset.headers);
    // Static Assets ignores Range; slice the stream here for resume.
    let status = asset.status;
    let body = asset.body;
    const rangeHeader = request.headers.get("range");
    let size = Number(headers.get("content-length") || 0);
    if (isApk && rangeHeader && !size) {
      // Asset responses inside the Worker may omit content-length;
      // take the authoritative size from the manifest asset.
      try {
        const app = path.split("/")[1];
        const name = path.split("/").pop();
        const mf = await env.ASSETS.fetch(new Request(new URL(`/${app}/latest.json`, url)));
        const manifest = await mf.json();
        for (const a of Object.values(manifest.assets || {})) {
          if (a.fileName === name) { size = a.size; break; }
        }
      } catch {}
    }
    if (isApk && rangeHeader && size > 0 && request.method === "GET") {
      const m = /^bytes=(\d*)-(\d*)$/.exec(rangeHeader.trim());
      if (m) {
        let start, end;
        if (m[1] === "") { start = Math.max(0, size - Number(m[2])); end = size - 1; }
        else { start = Number(m[1]); end = m[2] === "" ? size - 1 : Math.min(Number(m[2]), size - 1); }
        if (start > end || start >= size) {
          return new Response(null, { status: 416, headers: { "content-range": `bytes */${size}` } });
        }
        status = 206;
        headers.set("content-range", `bytes ${start}-${end}/${size}`);
        headers.set("content-length", String(end - start + 1));
        let seen = 0;
        body = asset.body.pipeThrough(new TransformStream({
          transform(chunk, controller) {
            const chunkStart = seen; seen += chunk.byteLength;
            const from = Math.max(start, chunkStart) - chunkStart;
            const to = Math.min(end, chunkStart + chunk.byteLength - 1) - chunkStart + 1;
            if (to > from) controller.enqueue(chunk.subarray(from, to));
          },
        }));
      }
    }
    if (isManifest) {
      headers.set("content-type", "application/json; charset=utf-8");
      headers.set("cache-control", "public, max-age=60, must-revalidate");
    } else {
      const name = path.split("/").pop();
      headers.set("content-type", "application/vnd.android.package-archive");
      headers.set("content-disposition", `attachment; filename="${name}"`);
      headers.set("cache-control", "public, max-age=31536000, immutable");
      headers.set("accept-ranges", "bytes");
    }
    return new Response(request.method === "HEAD" ? null : body, {
      status,
      headers,
    });
  },
};
