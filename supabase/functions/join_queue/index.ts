import { classifyCategory, jsonResponse, requireAuth } from "../_shared/chess_helpers.ts";

interface JoinQueueBody {
  base_seconds?: number;
  inc_seconds?: number;
  device_hash?: string;
}

Deno.serve(async (req: Request) => {
  const auth = await requireAuth(req);
  if (auth instanceof Response) return auth;

  try {
    const body: JoinQueueBody = await req.json();
    const baseSec = Number(body.base_seconds ?? 300);
    const incSec = Number(body.inc_seconds ?? 0);
    if (!Number.isFinite(baseSec) || baseSec < 60 || incSec < 0) {
      return jsonResponse({ error: "Invalid time control" }, 400);
    }

    const category = classifyCategory(baseSec, incSec);
    const { adminClient, userId } = auth;

    // Anti-spam cooldown check (Prompt 9)
    const { data: cd } = await adminClient
      .from("chess_queue_cooldowns")
      .select("cooldown_until")
      .eq("user_id", userId)
      .maybeSingle();

    if (cd?.cooldown_until && new Date(cd.cooldown_until).getTime() > Date.now()) {
      const waitSec = Math.ceil((new Date(cd.cooldown_until).getTime() - Date.now()) / 1000);
      return jsonResponse({
        error: `Please wait ${waitSec}s before rejoining matchmaking.`,
        cooldown_seconds: waitSec,
      }, 429);
    }

    // Check if user already has an active ranked game
    const { data: activeGame } = await adminClient
      .from("chess_games")
      .select("*")
      .eq("status", "active")
      .or(`white_id.eq.${userId},black_id.eq.${userId}`)
      .order("created_at", { ascending: false })
      .limit(1)
      .maybeSingle();

    if (activeGame) {
      return jsonResponse({ matched: true, game: activeGame });
    }

    // Ensure rating row exists and fetch rating
    await adminClient
      .from("chess_ratings")
      .upsert({ user_id: userId, category }, { onConflict: "user_id,category", ignoreDuplicates: true });

    const { data: ratingRow } = await adminClient
      .from("chess_ratings")
      .select("rating")
      .eq("user_id", userId)
      .eq("category", category)
      .maybeSingle();

    const rating = Number(ratingRow?.rating ?? 1200);
    const nowIso = new Date().toISOString();

    const { error: qErr } = await adminClient.from("chess_queue").upsert({
      user_id: userId,
      category,
      base_sec: baseSec,
      inc_sec: incSec,
      rating,
      device_hash: body.device_hash ? String(body.device_hash).slice(0, 128) : null,
      joined_at: nowIso,
    }, { onConflict: "user_id" });

    if (qErr) return jsonResponse({ error: qErr.message }, 400);

    // Flag multiple accounts sharing same device_hash for admin review (non-banning)
    if (body.device_hash) {
      const { data: sameDevice } = await adminClient
        .from("chess_queue")
        .select("user_id")
        .eq("device_hash", String(body.device_hash).slice(0, 128))
        .neq("user_id", userId)
        .limit(1);
      if (sameDevice && sameDevice.length > 0) {
        await adminClient.from("chess_fairplay_flags").insert({
          flag_type: "multi_account_device_hash",
          subject_user_id: userId,
          partner_user_id: sameDevice[0].user_id,
          severity: "high",
          details: { source: "queue_join" },
        });
      }
    }

    const { data: matchedGameId, error: matchErr } = await adminClient.rpc("chess_try_match", {
      p_user: userId,
    });
    if (matchErr) return jsonResponse({ error: matchErr.message }, 400);

    if (matchedGameId) {
      const { data: game } = await adminClient
        .from("chess_games")
        .select("*")
        .eq("id", matchedGameId)
        .single();
      return jsonResponse({ matched: true, game });
    }

    return jsonResponse({
      matched: false,
      queued: true,
      category,
      rating,
      joined_at: nowIso,
    });
  } catch (err) {
    return jsonResponse({ error: String(err) }, 500);
  }
});
