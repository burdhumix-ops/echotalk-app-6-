// EchoTalks Username Login Edge Function
// Deploy with: supabase functions deploy login-with-username --no-verify-jwt
// Accepts { username, password }, looks up email via service role without ever returning it,
// performs equivalent dummy work on unknown usernames, enforces 10 attempts / 10 min per username & IP.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";

interface LoginWithUsernameBody {
  username?: string;
  password?: string;
}

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
};

const GENERIC_AUTH_ERROR = "Wrong username/email or password";
const USERNAME_REGEX = /^[a-z0-9._]{3,20}$/;
const MAX_ATTEMPTS_PER_WINDOW = 10;
const WINDOW_SECONDS = 600;

function jsonResponse(
  body: Record<string, unknown>,
  status = 200,
  extraHeaders: Record<string, string> = {},
): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...corsHeaders, ...extraHeaders, "Content-Type": "application/json" },
  });
}

async function sha256Hex(value: string): Promise<string> {
  const bytes = new TextEncoder().encode(value);
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

function extractClientIp(req: Request): string {
  const forwardedFor = req.headers.get("x-forwarded-for");
  if (forwardedFor) {
    const first = forwardedFor.split(",")[0]?.trim();
    if (first) return first;
  }
  return (
    req.headers.get("cf-connecting-ip")?.trim() ||
    req.headers.get("x-real-ip")?.trim() ||
    "unknown"
  );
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
      return jsonResponse({ error: "Authentication service unavailable" }, 500);
    }

    const body = (await req.json().catch(() => ({}))) as LoginWithUsernameBody;
    const normalizedUsername = (body.username ?? "").replace(/^@+/, "").trim().toLowerCase();
    const password = typeof body.password === "string" ? body.password : "";

    if (!normalizedUsername || !password) {
      return jsonResponse({ error: GENERIC_AUTH_ERROR }, 401);
    }

    const adminClient = createClient(supabaseUrl, serviceRoleKey, {
      auth: { persistSession: false, autoRefreshToken: false },
    });

    const ipKey = await sha256Hex(`ip:${extractClientIp(req)}`);
    const usernameKey = await sha256Hex(`username:${normalizedUsername}`);

    const [{ data: ipRetry }, { data: userRetry }] = await Promise.all([
      adminClient.rpc("consume_login_rate_limit", {
        p_key_type: "ip",
        p_key_hash: ipKey,
        p_max_attempts: MAX_ATTEMPTS_PER_WINDOW,
        p_window_seconds: WINDOW_SECONDS,
      }),
      adminClient.rpc("consume_login_rate_limit", {
        p_key_type: "username",
        p_key_hash: usernameKey,
        p_max_attempts: MAX_ATTEMPTS_PER_WINDOW,
        p_window_seconds: WINDOW_SECONDS,
      }),
    ]);

    const retrySeconds = Math.max(
      typeof ipRetry === "number" ? ipRetry : 0,
      typeof userRetry === "number" ? userRetry : 0,
    );
    if (retrySeconds > 0) {
      return jsonResponse(
        {
          error: `Too many sign-in attempts. Try again in ${retrySeconds} seconds.`,
          retry_after: retrySeconds,
        },
        429,
        { "Retry-After": String(retrySeconds) },
      );
    }

    const authClient = createClient(supabaseUrl, anonKey, {
      auth: { persistSession: false, autoRefreshToken: false },
    });

    let resolvedUid: string | null = null;
    if (USERNAME_REGEX.test(normalizedUsername)) {
      const { data: lookupUid } = await adminClient.rpc("admin_lookup_uid_by_username", {
        p_username: normalizedUsername,
      });
      if (typeof lookupUid === "string" && lookupUid.length > 0) {
        resolvedUid = lookupUid;
      }
    }

    let resolvedEmail: string | null = null;
    let resolvedDisplayName = "EchoTalker";
    let resolvedAccountState = "active";
    if (resolvedUid) {
      const [{ data: authUserData }, { data: profileRow }] = await Promise.all([
        adminClient.auth.admin.getUserById(resolvedUid),
        adminClient
          .from("profiles")
          .select("display_name, account_state")
          .eq("id", resolvedUid)
          .maybeSingle(),
      ]);
      resolvedEmail = authUserData?.user?.email ?? null;
      if (profileRow?.display_name) {
        resolvedDisplayName = profileRow.display_name;
      }
      if (typeof profileRow?.account_state === "string") {
        resolvedAccountState = profileRow.account_state;
      }
    }

    if (!resolvedEmail) {
      // Perform equivalent GoTrue signInWithPassword round-trip so unknown usernames
      // match real-account response timing without leaking existence.
      await authClient.auth.signInWithPassword({
        email: `nonexistent-${usernameKey.slice(0, 16)}@invalid.echotalk.local`,
        password,
      }).catch(() => null);

      return jsonResponse({ error: GENERIC_AUTH_ERROR }, 401);
    }

    const { data: signInData, error: signInError } = await authClient.auth.signInWithPassword({
      email: resolvedEmail,
      password,
    });

    if (signInError || !signInData?.session || !signInData?.user) {
      return jsonResponse({ error: GENERIC_AUTH_ERROR }, 401);
    }

    if (
      resolvedAccountState === "disabled_under_review" ||
      resolvedAccountState === "permanently_blocked"
    ) {
      return jsonResponse(
        {
          error: "This account is unavailable. Contact support.",
          code: "account_unavailable",
        },
        403,
      );
    }

    await adminClient
      .rpc("reset_login_rate_limit", {
        p_key_type: "username",
        p_key_hash: usernameKey,
      })
      .catch(() => null);

    // Explicitly strip email/contact fields from response
    return jsonResponse(
      {
        session: {
          access_token: signInData.session.access_token,
          refresh_token: signInData.session.refresh_token,
          expires_in: signInData.session.expires_in,
          expires_at: signInData.session.expires_at ?? null,
          token_type: signInData.session.token_type ?? "bearer",
        },
        user: {
          id: signInData.user.id,
          display_name: resolvedDisplayName,
        },
      },
      200,
    );
  } catch (_err) {
    return jsonResponse({ error: GENERIC_AUTH_ERROR }, 401);
  }
});
