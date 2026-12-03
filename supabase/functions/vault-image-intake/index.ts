// EchoTalks Safety Vault — Image Intake Edge Function
// Reads IMAGE_VENDOR from secrets ("google_vision" | "sightengine").
// If missing, returns { message: "classifier not configured" } without guessing.
// CSAM Rule 7 overrides everything: stores NO copy anywhere (hash + case ID + timestamp only),
// blocks delivery immediately, and dispatches hash + case ID to LEGAL_REPORT_ENDPOINT.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";

interface IntakeRequestBody {
  bytes_base64?: string;
  mime_type?: string;
  source_kind?: "dm" | "room";
  conversation_id?: string | null;
  room_id?: string | null;
  message_id?: string | null;
  item_ref?: string | null;
}

type ClassificationOutcome = {
  kind: "csam" | "sexual" | "graphic" | "clean";
  reasonCode: string;
  severity: "low" | "medium" | "high";
};

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
};

function jsonResponse(body: Record<string, unknown>, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json" },
  });
}

function decodeBase64(b64: string): Uint8Array {
  const clean = b64.includes(",") ? b64.split(",")[1] : b64;
  const bin = atob(clean.trim());
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) {
    out[i] = bin.charCodeAt(i);
  }
  return out;
}

function toBase64(bytes: Uint8Array): string {
  let binary = "";
  const chunk = 0x8000;
  for (let i = 0; i < bytes.length; i += chunk) {
    binary += String.fromCharCode(...bytes.subarray(i, i + chunk));
  }
  return btoa(binary);
}

async function sha256Hex(bytes: Uint8Array): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

function extensionFromMime(mime: string): string {
  switch (mime.toLowerCase()) {
    case "image/png":
      return "png";
    case "image/webp":
      return "webp";
    default:
      return "jpg";
  }
}

async function classifyWithGoogleVision(
  base64Content: string,
): Promise<ClassificationOutcome> {
  const apiKey =
    Deno.env.get("GOOGLE_CLOUD_VISION_API_KEY")?.trim() ||
    Deno.env.get("IMAGE_CLASSIFIER_API_KEY")?.trim() ||
    "";
  if (!apiKey) {
    throw new Error("classifier credentials not configured");
  }

  const endpoint = `https://vision.googleapis.com/v1/images:annotate?key=${encodeURIComponent(apiKey)}`;
  const res = await fetch(endpoint, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      requests: [
        {
          image: { content: base64Content },
          features: [{ type: "SAFE_SEARCH_DETECTION" }],
        },
      ],
    }),
  });

  if (!res.ok) {
    throw new Error(`Google Vision classification failed (${res.status})`);
  }

  const data = await res.json();
  const safe = data?.responses?.[0]?.safeSearchAnnotation ?? {};
  const highLikelihood = new Set(["LIKELY", "VERY_LIKELY"]);

  if (highLikelihood.has(String(safe.violence ?? "").toUpperCase())) {
    return { kind: "graphic", reasonCode: "graphic_violence", severity: "high" };
  }
  if (
    highLikelihood.has(String(safe.adult ?? "").toUpperCase()) ||
    String(safe.racy ?? "").toUpperCase() === "VERY_LIKELY"
  ) {
    return { kind: "sexual", reasonCode: "sexual_explicit", severity: "high" };
  }
  return { kind: "clean", reasonCode: "no_violation", severity: "low" };
}

async function classifyWithSightengine(
  bytes: Uint8Array,
  mimeType: string,
): Promise<ClassificationOutcome> {
  const apiUser = Deno.env.get("SIGHTENGINE_API_USER")?.trim() || "";
  const apiSecret = Deno.env.get("SIGHTENGINE_API_SECRET")?.trim() || "";
  if (!apiUser || !apiSecret) {
    throw new Error("classifier credentials not configured");
  }

  const form = new FormData();
  form.append("models", "nudity-2.1,gore-2.0");
  form.append("api_user", apiUser);
  form.append("api_secret", apiSecret);
  form.append("media", new Blob([bytes], { type: mimeType }), `upload.${extensionFromMime(mimeType)}`);

  const res = await fetch("https://api.sightengine.com/1.0/check.json", {
    method: "POST",
    body: form,
  });

  if (!res.ok) {
    throw new Error(`Sightengine classification failed (${res.status})`);
  }

  const data = await res.json();
  const csamScore = Number(data?.minor?.csam ?? data?.nudity?.minor ?? 0);
  if (csamScore >= 0.5) {
    return { kind: "csam", reasonCode: "csam", severity: "high" };
  }

  const goreScore = Number(data?.gore?.prob ?? 0);
  if (goreScore >= 0.65) {
    return { kind: "graphic", reasonCode: "graphic_violence", severity: "high" };
  }

  const sexualActivity = Number(data?.nudity?.sexual_activity ?? 0);
  const sexualDisplay = Number(data?.nudity?.sexual_display ?? 0);
  const erotica = Number(data?.nudity?.erotica ?? 0);
  if (sexualActivity >= 0.5 || sexualDisplay >= 0.5 || erotica >= 0.75) {
    return { kind: "sexual", reasonCode: "sexual_explicit", severity: "high" };
  }

  return { kind: "clean", reasonCode: "no_violation", severity: "low" };
}

async function checkCsamHashEndpoint(sha256: string): Promise<boolean> {
  const hashCheckUrl = Deno.env.get("CSAM_HASH_CHECK_ENDPOINT")?.trim() || "";
  if (!hashCheckUrl) return false;
  try {
    const res = await fetch(hashCheckUrl, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ sha256 }),
    });
    if (!res.ok) return false;
    const data = await res.json();
    return Boolean(data?.match || data?.is_csam);
  } catch {
    return false;
  }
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
    const anonKey = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
    const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
    if (!supabaseUrl || !anonKey || !serviceRoleKey) {
      return jsonResponse({ error: "Service configuration unavailable" }, 500);
    }

    const authHeader = req.headers.get("Authorization") ?? "";
    if (!authHeader.startsWith("Bearer ")) {
      return jsonResponse({ error: "Authentication required" }, 401);
    }

    const userClient = createClient(supabaseUrl, anonKey, {
      global: { headers: { Authorization: authHeader } },
      auth: { persistSession: false, autoRefreshToken: false },
    });
    const {
      data: { user },
      error: userErr,
    } = await userClient.auth.getUser();
    if (userErr || !user) {
      return jsonResponse({ error: "Invalid session" }, 401);
    }

    const imageVendor = (Deno.env.get("IMAGE_VENDOR") ?? "").trim().toLowerCase();
    if (!imageVendor) {
      // Exact required behavior: do nothing and report "classifier not configured"
      return jsonResponse({
        message: "classifier not configured",
        decision: "unconfigured",
        blurred: false,
        blocked: false,
      });
    }

    const body = (await req.json().catch(() => ({}))) as IntakeRequestBody;
    const mimeType = body.mime_type?.trim() || "image/jpeg";
    const adminClient = createClient(supabaseUrl, serviceRoleKey, {
      auth: { persistSession: false, autoRefreshToken: false },
    });

    let imageBytes: Uint8Array | null = null;
    if (typeof body.bytes_base64 === "string" && body.bytes_base64.trim().length > 0) {
      imageBytes = decodeBase64(body.bytes_base64);
    } else if (typeof body.item_ref === "string" && body.item_ref.trim().length > 0) {
      const { data: downloaded } = await adminClient.storage
        .from("profile-images")
        .download(body.item_ref.trim());
      if (downloaded) {
        imageBytes = new Uint8Array(await downloaded.arrayBuffer());
      }
    }

    if (!imageBytes || imageBytes.byteLength === 0) {
      return jsonResponse({ error: "Image payload missing" }, 400);
    }

    const sha256 = await sha256Hex(imageBytes);
    const nowUtc = new Date().toISOString();

    let outcome: ClassificationOutcome;
    if (await checkCsamHashEndpoint(sha256)) {
      outcome = { kind: "csam", reasonCode: "csam", severity: "high" };
    } else if (imageVendor === "google_vision" || imageVendor === "google_cloud_vision") {
      outcome = await classifyWithGoogleVision(toBase64(imageBytes));
    } else if (imageVendor === "sightengine") {
      outcome = await classifyWithSightengine(imageBytes, mimeType);
    } else {
      return jsonResponse({
        message: "classifier not configured",
        decision: "unconfigured",
        blurred: false,
        blocked: false,
      });
    }

    // RULE 7: CHILD SEXUAL ABUSE MATERIAL OVERRIDES EVERYTHING ELSE
    // Store NO copy anywhere (no vault, no backup, no bucket, no temp file).
    if (outcome.kind === "csam") {
      // Delete if caller passed an already-uploaded temporary path
      if (typeof body.item_ref === "string" && body.item_ref.trim().length > 0) {
        await adminClient.storage.from("profile-images").remove([body.item_ref.trim()]).catch(() => null);
      }

      const legalEndpoint = (Deno.env.get("LEGAL_REPORT_ENDPOINT") ?? "").trim();
      const { data: insertedCsam, error: insertErr } = await adminClient
        .from("vault_cases")
        .insert({
          source: "image_classifier",
          category: "csam",
          reason_code: "csam",
          status: "legal_report_pending",
          severity: "high",
          subject_user_id: user.id,
          reporter_user_id: null,
          item_kind: "image",
          item_ref: "blocked_csam",
          item_sha256: sha256,
          context: [],
          context_kind: body.source_kind ?? "dm",
          message_id: body.message_id ?? null,
          conversation_id: body.conversation_id ?? null,
          room_id: body.room_id ?? null,
          is_csam: true,
          vault_media_path: null,
          legal_hold: true,
          created_at: nowUtc,
          purge_after: new Date(Date.now() + 90 * 86400_000).toISOString(),
        })
        .select("id")
        .single();

      if (insertErr) {
        return jsonResponse({ error: "Failed to record blocked safety event" }, 500);
      }

      const caseId = insertedCsam.id as string;
      let reportedOk = false;

      if (legalEndpoint) {
        const legalRes = await fetch(legalEndpoint, {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            case_id: caseId,
            sha256,
            timestamp: nowUtc,
          }),
        }).catch(() => null);

        if (legalRes && legalRes.ok) {
          reportedOk = true;
          await adminClient
            .from("vault_cases")
            .update({ status: "pending" })
            .eq("id", caseId);
        }
      }

      await adminClient.from("vault_access_log").insert({
        case_id: caseId,
        actor_id: user.id,
        action: reportedOk ? "csam_blocked_reported" : "csam_blocked_legal_report_pending",
        detail: { sha256, legal_report_sent: reportedOk },
        created_at: nowUtc,
      });

      // Keep subject disabled under review immediately on CSAM detection
      await adminClient
        .from("profiles")
        .update({ account_state: "disabled_under_review", is_online: false })
        .eq("id", user.id);

      return jsonResponse({
        decision: "block_csam",
        blocked: true,
        blurred: false,
        case_id: caseId,
        sha256,
        status: reportedOk ? "reported" : "legal_report_pending",
      });
    }

    // Deliver image to chat media path for both clean and sexual/graphic (never CSAM)
    const ext = extensionFromMime(mimeType);
    const deliverablePath =
      typeof body.item_ref === "string" && body.item_ref.trim().length > 0
        ? body.item_ref.trim()
        : `${user.id}/chat_${Date.now()}_${sha256.slice(0, 10)}.${ext}`;

    if (!body.item_ref) {
      const { error: uploadErr } = await adminClient.storage
        .from("profile-images")
        .upload(deliverablePath, imageBytes, {
          contentType: mimeType,
          upsert: true,
        });
      if (uploadErr) {
        return jsonResponse({ error: `Media upload failed: ${uploadErr.message}` }, 500);
      }
    }

    const { data: pubUrlData } = adminClient.storage
      .from("profile-images")
      .getPublicUrl(deliverablePath);
    const mediaUrl = pubUrlData?.publicUrl ?? "";

    // Mild / non-sensitive: deliver unblurred, create no case
    if (outcome.kind === "clean") {
      return jsonResponse({
        decision: "deliver_unblurred",
        blurred: false,
        blocked: false,
        sha256,
        media_url: mediaUrl,
        storage_path: deliverablePath,
      });
    }

    // Sexual or graphic: DELIVER, but BLUR for recipient. Notify nobody.
    const backupEnabled =
      (Deno.env.get("VAULT_BACKUP_ENABLED") ?? "false").trim().toLowerCase() === "true";
    let vaultMediaPath: string | null = null;
    if (backupEnabled) {
      const backupKey = `${user.id}/${Date.now()}_${sha256.slice(0, 12)}.${ext}`;
      const { error: backupErr } = await adminClient.storage
        .from("review-vault")
        .upload(backupKey, imageBytes, {
          contentType: mimeType,
          upsert: false,
        });
      if (!backupErr) {
        vaultMediaPath = backupKey;
      }
    }

    const { data: createdCase, error: caseErr } = await adminClient
      .from("vault_cases")
      .insert({
        source: "image_classifier",
        category: outcome.kind,
        reason_code: outcome.reasonCode,
        status: "pending",
        severity: outcome.severity,
        subject_user_id: user.id,
        reporter_user_id: null,
        item_kind: "image",
        item_ref: deliverablePath,
        item_sha256: sha256,
        context: [],
        context_kind: body.source_kind ?? "dm",
        message_id: body.message_id ?? null,
        conversation_id: body.conversation_id ?? null,
        room_id: body.room_id ?? null,
        is_csam: false,
        vault_media_path: vaultMediaPath,
        legal_hold: false,
        created_at: nowUtc,
        purge_after: new Date(Date.now() + 90 * 86400_000).toISOString(),
      })
      .select("id")
      .single();

    if (caseErr) {
      return jsonResponse({ error: "Failed to record safety intake case" }, 500);
    }

    if (body.message_id) {
      const msgTable = body.source_kind === "room" ? "room_messages" : "direct_messages";
      await adminClient
        .from(msgTable)
        .update({
          safety_case_id: createdCase.id,
          safety_blurred: true,
        })
        .eq("id", body.message_id);
    }

    await adminClient.from("vault_access_log").insert({
      case_id: createdCase.id,
      actor_id: user.id,
      action: "intake_flagged_blurred",
      detail: { category: outcome.kind, backup_stored: vaultMediaPath !== null },
      created_at: nowUtc,
    });

    return jsonResponse({
      decision: "deliver_blurred",
      blurred: true,
      blocked: false,
      case_id: createdCase.id,
      sha256,
      media_url: mediaUrl,
      storage_path: deliverablePath,
    });
  } catch (err) {
    return jsonResponse(
      { error: err instanceof Error ? err.message : "Safety intake failure" },
      500,
    );
  }
});
