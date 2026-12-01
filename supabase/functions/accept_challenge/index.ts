import { jsonResponse, requireAuth } from "../_shared/chess_helpers.ts";

interface AcceptChallengeBody {
  challenge_id?: string;
  code?: string;
  action?: "accept" | "decline";
}

Deno.serve(async (req: Request) => {
  const auth = await requireAuth(req);
  if (auth instanceof Response) return auth;

  try {
    const body: AcceptChallengeBody = await req.json();
    const action = body.action === "decline" ? "decline" : "accept";
    const challengeId = body.challenge_id?.trim();
    const code = body.code?.trim()?.toUpperCase();

    if (!challengeId && !code) {
      return jsonResponse({ error: "challenge_id or code is required" }, 400);
    }

    const { adminClient, userId } = auth;
    let query = adminClient.from("chess_challenges").select("*");
    if (challengeId) {
      query = query.eq("id", challengeId);
    } else if (code) {
      query = query.eq("code", code);
    }
    const { data: challenge } = await query.maybeSingle();

    if (!challenge) {
      return jsonResponse({ error: "Challenge not found" }, 404);
    }
    if (challenge.from_user === userId) {
      return jsonResponse({ error: "You cannot accept or decline your own challenge" }, 400);
    }
    if (challenge.status !== "pending") {
      return jsonResponse({
        error: `Challenge already ${challenge.status}`,
        challenge,
      }, 409);
    }
    if (new Date(challenge.expires_at).getTime() <= Date.now()) {
      await adminClient.from("chess_challenges").update({ status: "expired" }).eq("id", challenge.id);
      return jsonResponse({ error: "Challenge expired" }, 410);
    }
    if (challenge.kind === "friend" && challenge.to_user && challenge.to_user !== userId) {
      return jsonResponse({ error: "This friend challenge is addressed to another player" }, 403);
    }

    if (action === "decline") {
      if (challenge.kind !== "friend") {
        return jsonResponse({ error: "Only targeted friend challenges can be declined" }, 400);
      }
      const { data: declined } = await adminClient
        .from("chess_challenges")
        .update({ status: "declined" })
        .eq("id", challenge.id)
        .eq("status", "pending")
        .select("*")
        .maybeSingle();
      return jsonResponse({ ok: true, declined: true, challenge: declined });
    }

    // Atomic claim: ensure first accepter wins on open_room / code
    let whiteId: string;
    let blackId: string;
    if (challenge.color_pref === "white") {
      whiteId = challenge.from_user;
      blackId = userId;
    } else if (challenge.color_pref === "black") {
      whiteId = userId;
      blackId = challenge.from_user;
    } else {
      if (Math.random() < 0.5) {
        whiteId = challenge.from_user;
        blackId = userId;
      } else {
        whiteId = userId;
        blackId = challenge.from_user;
      }
    }

    const baseMs = Number(challenge.base_seconds) * 1000;
    const { data: game, error: gameErr } = await adminClient
      .from("chess_games")
      .insert({
        white_id: whiteId,
        black_id: blackId,
        category: challenge.category,
        base_seconds: challenge.base_seconds,
        increment_seconds: challenge.inc_seconds,
        rated: false, // Challenges with friends / links / rooms are ALWAYS casual (Prompt 8)
        is_chess960: Boolean(challenge.is_chess960),
        white_ms: baseMs,
        black_ms: baseMs,
      })
      .select("*")
      .single();

    if (gameErr || !game) {
      return jsonResponse({ error: gameErr?.message ?? "Failed to create game" }, 500);
    }

    const { data: claimed, error: claimErr } = await adminClient
      .from("chess_challenges")
      .update({
        status: "accepted",
        to_user: challenge.to_user ?? userId,
        game_id: game.id,
      })
      .eq("id", challenge.id)
      .eq("status", "pending")
      .select("*")
      .maybeSingle();

    if (claimErr || !claimed) {
      // Another player claimed first: remove orphan game cleanly
      await adminClient.from("chess_games").delete().eq("id", game.id);
      return jsonResponse({ error: "Challenge was just accepted by another player" }, 409);
    }

    await adminClient.from("chess_audit_log").insert({
      game_id: game.id,
      actor_id: userId,
      action: "challenge_accepted",
      reason: `challenge_${challenge.kind}`,
      details: { challenge_id: challenge.id, rated: false },
    });

    return jsonResponse({ ok: true, challenge: claimed, game });
  } catch (err) {
    return jsonResponse({ error: String(err) }, 500);
  }
});
