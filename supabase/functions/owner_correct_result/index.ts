import { jsonResponse, requireAuth } from "../_shared/chess_helpers.ts";

Deno.serve(async (req: Request) => {
  const auth = await requireAuth(req);
  if (auth instanceof Response) return auth;

  try {
    const { game_id, new_result, reason } = await req.json();
    const gameId = String(game_id ?? "").trim();
    const resultVal = String(new_result ?? "").trim();
    const cleanReason = String(reason ?? "").trim();

    if (!gameId || !["white", "black", "draw"].includes(resultVal) || cleanReason.length < 3) {
      return jsonResponse({ error: "game_id, new_result, and explicit reason are required" }, 400);
    }

    const { adminClient, userId } = auth;
    const { data, error } = await adminClient.rpc("chess_owner_correct_result", {
      p_game_id: gameId,
      p_new_result: resultVal,
      p_owner_id: userId,
      p_reason: cleanReason,
    });
    if (error) return jsonResponse({ error: error.message }, 403);

    return jsonResponse({ ok: true, correction: data });
  } catch (err) {
    return jsonResponse({ error: String(err) }, 500);
  }
});
