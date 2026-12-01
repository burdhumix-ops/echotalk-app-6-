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

    const isWhiteTurn = (Number(game.ply) % 2) === 0;
    const elapsedMs = Math.max(0, Date.now() - new Date(game.turn_started_at).getTime());
    const activeRemainingMs = isWhiteTurn
      ? Number(game.white_ms) - elapsedMs
      : Number(game.black_ms) - elapsedMs;

    if (activeRemainingMs > 0) {
      return jsonResponse({
        error: "Clock has not expired yet",
        remaining_ms: activeRemainingMs,
        server_time_ms: Date.now(),
      }, 409);
    }

    // Standard FIDE rule: if opponent has <= 1 move played, treat as abort rather than rated timeout
    if (Number(game.ply) <= 1) {
      await adminClient
        .from("chess_games")
        .update({ status: "aborted", end_reason: "timeout_no_play", finished_at: new Date().toISOString() })
        .eq("id", gameId)
        .eq("status", "active");
      await adminClient.from("chess_audit_log").insert({
        game_id: gameId,
        actor_id: userId,
        action: "game_aborted",
        reason: "timeout_no_play",
        details: { ply: game.ply },
      });
      return jsonResponse({ ok: true, aborted: true });
    }

    const winner = isWhiteTurn ? "black" : "white";
    const { data: finish, error } = await adminClient.rpc("chess_finish_game", {
      p_game_id: gameId,
      p_result: winner,
      p_reason: "timeout",
      p_actor: userId,
    });
    if (error) return jsonResponse({ error: error.message }, 400);

    return jsonResponse({ ok: true, finish });
  } catch (err) {
    return jsonResponse({ error: String(err) }, 500);
  }
});
