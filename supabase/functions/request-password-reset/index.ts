// EchoTalks Username/Email Password Reset Edge Function
// Deploy with: supabase functions deploy request-password-reset --no-verify-jwt
// Accepts { identifier } (username or email), triggers password reset email without
// ever confirming account existence or exposing the user's email address.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";

interface ResetRequestBody {
  identifier?: string;
}

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
};

const GENERIC_RESET_MESSAGE = "If an account exists, we sent an email";
const USERNAME_REGEX = /^[a-z0-9._]{3,20}$/;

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
    const anonKey = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
    const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";

    if (!supabaseUrl || !anonKey || !serviceRoleKey) {
      return jsonResponse({ message: GENERIC_RESET_MESSAGE }, 200);
    }

    const body = (await req.json().catch(() => ({}))) as ResetRequestBody;
    const rawIdentifier = (body.identifier ?? "").trim();
    if (!rawIdentifier) {
      return jsonResponse({ message: GENERIC_RESET_MESSAGE }, 200);
    }

    const adminClient = createClient(supabaseUrl, serviceRoleKey, {
      auth: { persistSession: false, autoRefreshToken: false },
    });
    const authClient = createClient(supabaseUrl, anonKey, {
      auth: { persistSession: false, autoRefreshToken: false },
    });

    const isEmail = rawIdentifier.includes("@") && !rawIdentifier.startsWith("@");
    let targetEmail: string | null = isEmail ? rawIdentifier : null;

    if (!isEmail) {
      const cleanUsername = rawIdentifier.replace(/^@+/, "").trim().toLowerCase();
      if (USERNAME_REGEX.test(cleanUsername)) {
        const { data: lookupUid } = await adminClient.rpc("admin_lookup_uid_by_username", {
          p_username: cleanUsername,
        });
        if (typeof lookupUid === "string" && lookupUid.length > 0) {
          const { data: authUserData } = await adminClient.auth.admin.getUserById(lookupUid);
          targetEmail = authUserData?.user?.email ?? null;
        }
      }
    }

    if (targetEmail) {
      await authClient.auth.resetPasswordForEmail(targetEmail).catch(() => null);
    }

    return jsonResponse({ message: GENERIC_RESET_MESSAGE }, 200);
  } catch (_err) {
    return jsonResponse({ message: GENERIC_RESET_MESSAGE }, 200);
  }
});
