// EchoTalks Permanent Account Deletion Edge Function
// Deploy with: supabase functions deploy delete-account
// Verifies caller JWT, deletes user storage assets and database records via service role,
// deletes auth user, and confirms removal before returning success.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
};

const PROFILE_IMAGES_BUCKET = "profile-images";

function jsonResponse(body: Record<string, unknown>, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json" },
  });
}

async function deleteUserStorageFolder(
  adminClient: ReturnType<typeof createClient>,
  uid: string,
): Promise<void> {
  const bucket = adminClient.storage.from(PROFILE_IMAGES_BUCKET);
  const pathsToDelete: string[] = [];

  async function collectPrefix(prefix: string) {
    let offset = 0;
    while (true) {
      const { data: items, error } = await bucket.list(prefix, { limit: 100, offset });
      if (error || !items || items.length === 0) break;
      for (const item of items) {
        const fullPath = `${prefix}/${item.name}`;
        if (item.id === null) {
          await collectPrefix(fullPath);
        } else {
          pathsToDelete.push(fullPath);
        }
      }
      if (items.length < 100) break;
      offset += items.length;
    }
  }

  await collectPrefix(uid);
  for (let i = 0; i < pathsToDelete.length; i += 100) {
    const batch = pathsToDelete.slice(i, i + 100);
    if (batch.length > 0) {
      await bucket.remove(batch);
    }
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
      return jsonResponse({ error: "Server environment not initialized" }, 500);
    }

    const authHeader = req.headers.get("Authorization") ?? "";
    if (!authHeader.startsWith("Bearer ")) {
      return jsonResponse({ error: "Unauthorized caller" }, 401);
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
      return jsonResponse({ error: "Invalid or expired session" }, 401);
    }

    const uid = user.id;
    const adminClient = createClient(supabaseUrl, serviceRoleKey, {
      auth: { persistSession: false, autoRefreshToken: false },
    });

    const { data: ownerProfile } = await adminClient
      .from("profiles")
      .select("role, is_official_owner")
      .eq("id", uid)
      .maybeSingle();

    if (ownerProfile?.is_official_owner === true || ownerProfile?.role === "owner") {
      return jsonResponse(
        {
          error: "official_owner_protected",
          message: "Transfer ownership before deleting the Official Owner account.",
        },
        403,
      );
    }

    // 1. Delete uploaded profile/storage objects under profile-images/{uid}/
    await deleteUserStorageFolder(adminClient, uid).catch(() => null);

    // 2. Purge all user rows & foreign-key references atomically on the server
    const { error: purgeError } = await adminClient.rpc("admin_purge_user_account_data", {
      target_uid: uid,
    });
    if (purgeError) {
      return jsonResponse(
        { error: "account_data_purge_failed", message: purgeError.message },
        500,
      );
    }

    // 3. Delete Supabase Auth identity (idempotent if already removed)
    const { error: deleteAuthErr } = await adminClient.auth.admin.deleteUser(uid);
    if (deleteAuthErr) {
      const msg = deleteAuthErr.message?.toLowerCase() ?? "";
      if (!msg.includes("not found") && !msg.includes("user not found")) {
        return jsonResponse(
          { error: "auth_delete_failed", message: deleteAuthErr.message },
          500,
        );
      }
    }

    // 4. Confirm the auth user no longer exists before reporting success
    const { data: verifyData } = await adminClient.auth.admin.getUserById(uid).catch(() => ({
      data: { user: null },
    }));
    if (verifyData?.user) {
      return jsonResponse(
        { error: "account_delete_unconfirmed", message: "Account deletion could not be confirmed." },
        500,
      );
    }

    return jsonResponse({ deleted: true, user_id: uid }, 200);
  } catch (err) {
    return jsonResponse(
      { error: "delete_account_failed", message: String(err) },
      500,
    );
  }
});
