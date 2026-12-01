import { jsonResponse, requireAuth } from "../_shared/chess_helpers.ts";

Deno.serve(async (req: Request) => {
  const auth = await requireAuth(req);
  if (auth instanceof Response) return auth;

  try {
    const { game_id } = await req.json();
    const gameId = String(game_id ?? "").trim();
    if (!gameId) return jsonResponse({ error: "game_id is required" }, 400);

    const { adminClient, userId } = auth;
    const { data: game } = await adminClient.from("chess_games").select("*").eq("id", gameId).maybeSingle();
    if (!game) return jsonResponse({ error: "Game not found" }, 404);
    if (userId !== game.white_id && userId !== game.black_id) {
      return jsonResponse({ error: "Forbidden" }, 403);
    }
    if (game.status !== "active") {
      return jsonResponse({ ok: true, already_finished: true, game });
    }
    if (Number(game.ply) >= 2) {
      return jsonResponse({ error: "Cannot abort after both players have moved; resign instead." }, 400);
    }

    await adminClient
      .from("chess_games")
      .update({
        status: "aborted",
        end_reason: "aborted",
        finished_at: new Date().toISOString(),
      })
      .eq("id", gameId)
      .eq("status", "active");

    await adminClient.from("chess_audit_log").insert({
      game_id: gameId,
      actor_id: userId,
      action: "game_aborted",
      reason: "player_abort",
      details: { ply: game.ply },
    });

    return jsonResponse({ ok: true, status: "aborted" });
  } catch (err) {
    return jsonResponse({ error: String(err) }, 500);
  }
});
