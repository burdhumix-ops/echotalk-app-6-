import { createClient, SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";

export const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
};

export function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json" },
  });
}

export interface AuthClients {
  userId: string;
  authHeader: string;
  adminClient: SupabaseClient;
  userClient: SupabaseClient;
  supabaseUrl: string;
  anonKey: string;
}

export async function requireAuth(req: Request): Promise<AuthClients | Response> {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  if (req.method !== "POST") {
    return jsonResponse({ error: "Method not allowed" }, 405);
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";

  if (!supabaseUrl || !anonKey || !serviceRoleKey) {
    return jsonResponse({ error: "Supabase environment is not configured" }, 500);
  }

  const authHeader = req.headers.get("Authorization") ?? "";
  if (!authHeader.startsWith("Bearer ")) {
    return jsonResponse({ error: "Missing Bearer authorization token" }, 401);
  }

  const userClient = createClient(supabaseUrl, anonKey, {
    global: { headers: { Authorization: authHeader } },
  });
  const { data: { user }, error } = await userClient.auth.getUser();
  if (error || !user) {
    return jsonResponse({ error: "Unauthorized caller" }, 401);
  }

  const adminClient = createClient(supabaseUrl, serviceRoleKey);
  return {
    userId: user.id,
    authHeader,
    adminClient,
    userClient,
    supabaseUrl,
    anonKey,
  };
}

export function classifyCategory(baseSec: number, incSec: number): "bullet" | "blitz" | "rapid" | "classical" {
  const total = baseSec + 40 * incSec;
  if (total < 180) return "bullet";
  if (total < 480) return "blitz";
  if (total < 1500) return "rapid";
  return "classical";
}

export function generateChallengeCode(): string {
  const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  let out = "";
  const bytes = new Uint8Array(6);
  crypto.getRandomValues(bytes);
  for (let i = 0; i < 6; i++) {
    out += alphabet[bytes[i] % alphabet.length];
  }
  return out;
}

export async function triggerChessChallengePush(
  clients: AuthClients,
  recipientId: string,
  previewText: string,
  challengeId: string,
  code?: string | null,
  chessGameId?: string | null,
) {
  try {
    await fetch(`${clients.supabaseUrl}/functions/v1/send-push-notification`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: clients.authHeader,
        apikey: clients.anonKey,
      },
      body: JSON.stringify({
        recipient_id: recipientId,
        notification_type: "chess_challenge",
        preview_text: previewText,
        challenge_id: challengeId,
        challenge_code: code ?? "",
        chess_game_id: chessGameId ?? "",
      }),
    });
  } catch {
    // Non-fatal: chat / challenge card remains authoritative
  }
}
