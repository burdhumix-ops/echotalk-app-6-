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
      return jsonResponse({ error: "Game is not active" }, 409);
    }

    // If opponent already offered draw, offering back can immediately accept or keep offer open cleanly
    if (game.draw_offered_by && game.draw_offered_by !== userId) {
      const { data: finish, error } = await adminClient.rpc("chess_finish_game", {
        p_game_id: gameId,
        p_result: "draw",
        p_reason: "agreement",
        p_actor: userId,
      });
      if (error) return jsonResponse({ error: error.message }, 400);
      return jsonResponse({ ok: true, accepted: true, finish });
    }

    const { error } = await adminClient
      .from("chess_games")
      .update({ draw_offered_by: userId })
      .eq("id", gameId)
      .eq("status", "active");
    if (error) return jsonResponse({ error: error.message }, 400);

    return jsonResponse({ ok: true, draw_offered_by: userId });
  } catch (err) {
    return jsonResponse({ error: String(err) }, 500);
  }
});
