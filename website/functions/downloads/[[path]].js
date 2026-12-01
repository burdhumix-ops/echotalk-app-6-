/**
 * Cloudflare Pages Function for /downloads/*
 *
 * 1. If an APK <= 25 MiB is placed in /website/downloads/, Cloudflare Pages serves it statically first.
 * 2. For larger APKs (> 25 MiB), attach a Cloudflare R2 bucket bound as `APK_BUCKET`:
 *    this function streams the APK directly from your domain with strict Android APK MIME & security headers
 *    and full HTTP Range / resumable download support on mobile browsers and Android DownloadManager.
 * 3. Supports HEAD preflight requests used by mobile download managers.
 * 4. If R2 is not bound yet and `release.json` defines an explicit HTTPS `fallbackMirrorUrl`,
 *    it redirects cleanly (302) to that signed/verified release asset URL.
 */
function buildApkHeaders(fileName, size, etag) {
  const headers = new Headers();
  headers.set("Content-Type", "application/vnd.android.package-archive");
  headers.set("Content-Disposition", `attachment; filename="${fileName}"`);
  headers.set("X-Content-Type-Options", "nosniff");
  headers.set("Accept-Ranges", "bytes");
  headers.set("Cache-Control", "public, max-age=3600");
  if (typeof size === "number") headers.set("Content-Length", String(size));
  if (etag) headers.set("ETag", etag);
  return headers;
}

async function resolveFallbackMirror(request, env) {
  try {
    const manifestUrl = new URL("/data/release.json", request.url);
    const manifestRes = await env.ASSETS.fetch(manifestUrl);
    if (manifestRes.ok) {
      const manifest = await manifestRes.json();
      const latestMirror = manifest?.latest?.fallbackMirrorUrl;
      if (typeof latestMirror === "string" && latestMirror.startsWith("https://")) {
        return latestMirror;
      }
    }
  } catch {
    // Ignore manifest lookup fallback errors
  }
  return null;
}

async function handleRequest(context, isHead) {
  const { request, env, params } = context;
  const rawSegments = Array.isArray(params.path) ? params.path : [params.path].filter(Boolean);
  const fileName = rawSegments.join("/");

  // Allow only safe APK filenames (prevent path traversal or non-APK requests)
  if (!fileName || fileName.includes("..") || !/^[A-Za-z0-9._-]+\.apk$/i.test(fileName)) {
    return new Response("Invalid release artifact requested.", {
      status: 400,
      headers: { "Content-Type": "text/plain; charset=utf-8" }
    });
  }

  // First try Cloudflare R2 bucket if configured (supports up to 5 TB objects, zero egress cost)
  if (env && env.APK_BUCKET) {
    if (isHead) {
      const headObj = await env.APK_BUCKET.head(fileName);
      if (headObj) {
        return new Response(null, {
          status: 200,
          headers: buildApkHeaders(fileName, headObj.size, headObj.httpEtag)
        });
      }
    } else {
      const rangeHeader = request.headers.get("range");
      const object = rangeHeader
        ? await env.APK_BUCKET.get(fileName, { range: request.headers })
        : await env.APK_BUCKET.get(fileName);

      if (object) {
        const headers = buildApkHeaders(fileName, object.size, object.httpEtag);
        if (object.range && typeof object.range.offset === "number" && typeof object.range.length === "number") {
          const start = object.range.offset;
          const end = start + object.range.length - 1;
          headers.set("Content-Range", `bytes ${start}-${end}/${object.size}`);
          headers.set("Content-Length", String(object.range.length));
          return new Response(object.body, { status: 206, headers });
        }
        return new Response(object.body, { status: 200, headers });
      }
    }
  }

  // Fallback: check release.json for configured HTTPS mirror
  const mirrorUrl = await resolveFallbackMirror(request, env);
  if (mirrorUrl) {
    return Response.redirect(mirrorUrl, 302);
  }

  const accept = request.headers.get("accept") || "";
  if (!isHead && accept.includes("text/html")) {
    const safeName = fileName.replace(/[^A-Za-z0-9._-]/g, "");
    return new Response(
      `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>EchoTalks APK Setup Required</title><style>body{font-family:system-ui,sans-serif;background:#0A0F18;color:#F8FAFC;margin:0;display:grid;place-items:center;min-height:100vh;padding:24px}main{max-width:460px;background:#121B2B;border:1px solid rgba(56,189,248,.3);border-radius:20px;padding:24px}code{background:#0A0F18;padding:2px 6px;border-radius:6px;color:#38BDF8}a{display:inline-block;margin-top:16px;padding:10px 18px;border-radius:999px;background:#38BDF8;color:#050811;font-weight:700;text-decoration:none}</style></head><body><main><h1>APK Upload Pending</h1><p><code>${safeName}</code> is not uploaded to Cloudflare R2 (<code>APK_BUCKET</code>) yet, and no <code>fallbackMirrorUrl</code> is set in <code>release.json</code>.</p><a href="/">Back to EchoTalks Download Page</a></main></body></html>`,
      {
        status: 404,
        headers: {
          "Content-Type": "text/html; charset=utf-8",
          "Cache-Control": "no-store"
        }
      }
    );
  }

  return new Response(
    `Release package "${fileName}" is not uploaded to Cloudflare R2 (APK_BUCKET) or /downloads/ yet. Upload the APK to your R2 bucket or set fallbackMirrorUrl in release.json.`,
    {
      status: 404,
      headers: {
        "Content-Type": "text/plain; charset=utf-8",
        "Cache-Control": "no-store"
      }
    }
  );
}

export async function onRequestGet(context) {
  return handleRequest(context, false);
}

export async function onRequestHead(context) {
  return handleRequest(context, true);
}
