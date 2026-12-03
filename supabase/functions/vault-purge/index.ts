// EchoTalks Safety Vault — Scheduled Daily Purge Edge Function
// Deletes decided cases 30 days after decided_at, pending cases after 90 days (unless legal_hold = true).
// Deletes matching objects in private bucket `review-vault` and trims `vault_access_log` older than 2 years.
// Writes one `vault_access_log` row per run with action "purge" and the count deleted.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type, x-purge-secret",
};

function jsonResponse(body: Record<string, unknown>, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json" },
  });
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  if (req.method !== "POST") {
    return jsonResponse({ error: "Method not allowed" }, 405);
  }

  try {
    const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
    const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
    const purgeSecret = (Deno.env.get("VAULT_PURGE_SECRET") ?? "").trim();

    if (!supabaseUrl || !serviceRoleKey) {
      return jsonResponse({ error: "Service configuration unavailable" }, 500);
    }

    const authHeader = (req.headers.get("Authorization") ?? "").trim();
    const secretHeader = (req.headers.get("x-purge-secret") ?? "").trim();
    const isServiceCaller = authHeader === `Bearer ${serviceRoleKey}`;
    const isSecretCaller = purgeSecret.length > 0 && secretHeader === purgeSecret;

    if (!isServiceCaller && !isSecretCaller) {
      return jsonResponse({ error: "Forbidden: scheduler or service role credentials required" }, 403);
    }

    const adminClient = createClient(supabaseUrl, serviceRoleKey, {
      auth: { persistSession: false, autoRefreshToken: false },
    });

    const nowMs = Date.now();
    const decidedCutoff = new Date(nowMs - 30 * 86400_000).toISOString();
    const pendingCutoff = new Date(nowMs - 90 * 86400_000).toISOString();
    const logCutoff = new Date(nowMs - 730 * 86400_000).toISOString();

    const [{ data: decidedExpired }, { data: pendingExpired }] = await Promise.all([
      adminClient
        .from("vault_cases")
        .select("id, vault_media_path")
        .eq("legal_hold", false)
        .not("decided_at", "is", null)
        .lte("decided_at", decidedCutoff)
        .limit(500),
      adminClient
        .from("vault_cases")
        .select("id, vault_media_path")
        .eq("legal_hold", false)
        .is("decided_at", null)
        .lte("created_at", pendingCutoff)
        .limit(500),
    ]);

    const doomedRows = [...(decidedExpired ?? []), ...(pendingExpired ?? [])];
    const doomedIds = Array.from(new Set(doomedRows.map((r) => String(r.id))));
    const vaultPaths = doomedRows
      .map((r) => (typeof r.vault_media_path === "string" ? r.vault_media_path.trim() : ""))
      .filter((p) => p.length > 0);

    let deletedObjects = 0;
    if (vaultPaths.length > 0) {
      const { error: rmErr } = await adminClient.storage.from("review-vault").remove(vaultPaths);
      if (!rmErr) {
        deletedObjects = vaultPaths.length;
      }
    }

    let deletedCases = 0;
    if (doomedIds.length > 0) {
      const { error: delErr } = await adminClient
        .from("vault_cases")
        .delete()
        .in("id", doomedIds)
        .eq("legal_hold", false);
      if (!delErr) {
        deletedCases = doomedIds.length;
      }
    }

    const { error: trimErr, count: deletedLogs } = await adminClient
      .from("vault_access_log")
      .delete({ count: "exact" })
      .lt("created_at", logCutoff);

    const logCount = trimErr ? 0 : (deletedLogs ?? 0);

    await adminClient.from("vault_access_log").insert({
      case_id: null,
      actor_id: null,
      action: "purge",
      detail: {
        deleted_cases: deletedCases,
        deleted_objects: deletedObjects,
        deleted_logs: logCount,
      },
      created_at: new Date().toISOString(),
    });

    return jsonResponse({
      deleted_cases: deletedCases,
      deleted_objects: deletedObjects,
      deleted_logs: logCount,
    });
  } catch (err) {
    return jsonResponse(
      { error: err instanceof Error ? err.message : "Vault purge failed" },
      500,
    );
  }
});
