import { Chess } from "https://esm.sh/chess.js@1.0.0-beta.8";
import { jsonResponse, requireAuth } from "../_shared/chess_helpers.ts";

interface SubmitMoveBody {
  game_id?: string;
  uci?: string;
  move_id?: string;
}

Deno.serve(async (req: Request) => {
  const auth = await requireAuth(req);
  if (auth instanceof Response) return auth;

  try {
    const body: SubmitMoveBody = await req.json();
    const gameId = (body.game_id ?? "").trim();
    const uci = (body.uci ?? "").trim().toLowerCase();
    const moveId = (body.move_id ?? "").trim();

    if (!gameId || !moveId || uci.length < 4 || uci.length > 5) {
      return jsonResponse({ error: "game_id, move_id, and uci are required" }, 400);
    }

    const { adminClient, userId } = auth;

    // 1. Check idempotent retry on move_id first
    const { data: existingMove } = await adminClient
      .from("chess_moves")
      .select("*")
      .eq("game_id", gameId)
      .eq("move_id", moveId)
      .maybeSingle();

    if (existingMove) {
      const { data: currentGame } = await adminClient
        .from("chess_games")
        .select("*")
        .eq("id", gameId)
        .maybeSingle();
      return jsonResponse({ idempotent: true, move: existingMove, game: currentGame });
    }

    // 2. Load authoritative game row
    const { data: game, error: gameErr } = await adminClient
      .from("chess_games")
      .select("*")
      .eq("id", gameId)
      .maybeSingle();

    if (gameErr || !game) {
      return jsonResponse({ error: "Game not found" }, 404);
    }
    if (game.status !== "active") {
      return jsonResponse({ error: `Game is already ${game.status}`, game }, 409);
    }

    const isWhiteTurn = (game.ply % 2) === 0;
    const expectedPlayer = isWhiteTurn ? game.white_id : game.black_id;
    if (userId !== expectedPlayer) {
      return jsonResponse({ error: "Not your turn" }, 403);
    }

    // 3. Server-time clock deduction
    const nowMs = Date.now();
    const turnStartedMs = new Date(game.turn_started_at).getTime();
    const elapsedMs = Math.max(0, nowMs - turnStartedMs);
    let whiteMs = Number(game.white_ms);
    let blackMs = Number(game.black_ms);
    const incMs = Number(game.increment_seconds) * 1000;

    if (isWhiteTurn) {
      whiteMs = Math.max(0, whiteMs - elapsedMs);
      if (whiteMs === 0) {
        const { data: fin } = await adminClient.rpc("chess_finish_game", {
          p_game_id: gameId,
          p_result: "black",
          p_reason: "timeout",
          p_actor: userId,
        });
        return jsonResponse({ error: "Flagged on time", timeout: true, finish: fin }, 409);
      }
      whiteMs += incMs;
    } else {
      blackMs = Math.max(0, blackMs - elapsedMs);
      if (blackMs === 0) {
        const { data: fin } = await adminClient.rpc("chess_finish_game", {
          p_game_id: gameId,
          p_result: "white",
          p_reason: "timeout",
          p_actor: userId,
        });
        return jsonResponse({ error: "Flagged on time", timeout: true, finish: fin }, 409);
      }
      blackMs += incMs;
    }

    // 4. Server-side FIDE legality validation with chess.js
    const chess = new Chess(game.fen);
    const from = uci.slice(0, 2);
    const to = uci.slice(2, 4);
    const promotion = uci.length === 5 ? (uci[4] as "q" | "r" | "b" | "n") : undefined;

    let played;
    try {
      played = chess.move({ from, to, promotion });
    } catch {
      played = null;
    }
    if (!played) {
      return jsonResponse({ error: "Illegal chess move", uci }, 400);
    }

    const nextPly = Number(game.ply) + 1;
    const fenAfter = chess.fen();

    // 5. Persist move with optimistic concurrency check on ply
    const { error: moveErr } = await adminClient.from("chess_moves").insert({
      game_id: gameId,
      ply: nextPly,
      move_id: moveId,
      player_id: userId,
      uci,
      san: played.san,
      fen_after: fenAfter,
      white_ms: whiteMs,
      black_ms: blackMs,
    });
    if (moveErr) {
      return jsonResponse({ error: moveErr.message }, 409);
    }

    // 6. Update board state and clear pending draw offer on new move
    const nowIso = new Date(nowMs).toISOString();
    const { data: updatedGame, error: updErr } = await adminClient
      .from("chess_games")
      .update({
        fen: fenAfter,
        ply: nextPly,
        white_ms: whiteMs,
        black_ms: blackMs,
        turn_started_at: nowIso,
        draw_offered_by: null,
      })
      .eq("id", gameId)
      .eq("ply", game.ply)
      .select("*")
      .single();

    if (updErr) {
      return jsonResponse({ error: updErr.message }, 409);
    }

    // 7. Terminal state resolution in single atomic transaction
    let finishData: unknown = null;
    if (chess.isCheckmate()) {
      const winner = isWhiteTurn ? "white" : "black";
      const { data } = await adminClient.rpc("chess_finish_game", {
        p_game_id: gameId,
        p_result: winner,
        p_reason: "checkmate",
        p_actor: userId,
      });
      finishData = data;
    } else if (chess.isStalemate()) {
      const { data } = await adminClient.rpc("chess_finish_game", {
        p_game_id: gameId,
        p_result: "draw",
        p_reason: "stalemate",
        p_actor: userId,
      });
      finishData = data;
    } else if (chess.isThreefoldRepetition()) {
      const { data } = await adminClient.rpc("chess_finish_game", {
        p_game_id: gameId,
        p_result: "draw",
        p_reason: "threefold_repetition",
        p_actor: userId,
      });
      finishData = data;
    } else if (chess.isInsufficientMaterial()) {
      const { data } = await adminClient.rpc("chess_finish_game", {
        p_game_id: gameId,
        p_result: "draw",
        p_reason: "insufficient_material",
        p_actor: userId,
      });
      finishData = data;
    } else if (chess.isDraw()) {
      const { data } = await adminClient.rpc("chess_finish_game", {
        p_game_id: gameId,
        p_result: "draw",
        p_reason: "fifty_move_rule",
        p_actor: userId,
      });
      finishData = data;
    }

    return jsonResponse({
      ok: true,
      server_time_ms: nowMs,
      san: played.san,
      fen: fenAfter,
      ply: nextPly,
      white_ms: whiteMs,
      black_ms: blackMs,
      game: updatedGame,
      finish: finishData,
    });
  } catch (err) {
    return jsonResponse({ error: String(err) }, 500);
  }
});
