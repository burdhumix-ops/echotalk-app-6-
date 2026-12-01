import { jsonResponse, requireAuth } from "../_shared/chess_helpers.ts";

Deno.serve(async (req: Request) => {
  const auth = await requireAuth(req);
  if (auth instanceof Response) return auth;

  try {
    const { game_id, reason } = await req.json();
    const gameId = String(game_id ?? "").trim();
    const cleanReason = String(reason ?? "").trim();
    if (!gameId || cleanReason.length < 3) {
      return jsonResponse({ error: "game_id and descriptive reason are required" }, 400);
    }

    const { adminClient, userId } = auth;
    const { data: game } = await adminClient.from("chess_games").select("*").eq("id", gameId).maybeSingle();
    if (!game) return jsonResponse({ error: "Game not found" }, 404);
    if (userId !== game.white_id && userId !== game.black_id) {
      return jsonResponse({ error: "Only game participants may submit a report" }, 403);
    }

    const reportedId = userId === game.white_id ? game.black_id : game.white_id;
    const { error: repErr } = await adminClient.from("chess_reports").insert({
      game_id: gameId,
      reporter_id: userId,
      reported_id: reportedId,
      reason: cleanReason.slice(0, 400),
    });

    if (repErr) {
      return jsonResponse({ error: "You have already submitted a report for this game" }, 409);
    }

    await adminClient.from("chess_fairplay_flags").insert({
      flag_type: "user_report",
      subject_user_id: reportedId,
      partner_user_id: userId,
      game_id: gameId,
      severity: "medium",
      details: { reason: cleanReason.slice(0, 400) },
    });

    return jsonResponse({ ok: true, reported: true });
  } catch (err) {
    return jsonResponse({ error: String(err) }, 500);
  }
});
