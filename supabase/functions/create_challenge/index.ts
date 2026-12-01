import {
  classifyCategory,
  generateChallengeCode,
  jsonResponse,
  requireAuth,
  triggerChessChallengePush,
} from "../_shared/chess_helpers.ts";

interface CreateChallengeBody {
  kind?: "friend" | "code" | "open_room";
  to_user?: string | null;
  room_id?: string | null;
  base_seconds?: number;
  inc_seconds?: number;
  color_pref?: "white" | "black" | "random";
  is_chess960?: boolean;
}

Deno.serve(async (req: Request) => {
  const auth = await requireAuth(req);
  if (auth instanceof Response) return auth;

  try {
    const body: CreateChallengeBody = await req.json();
    const kind = body.kind ?? "friend";
    if (!["friend", "code", "open_room"].includes(kind)) {
      return jsonResponse({ error: "Invalid challenge kind" }, 400);
    }
    const baseSec = Number(body.base_seconds ?? 300);
    const incSec = Number(body.inc_seconds ?? 0);
    const colorPref = ["white", "black", "random"].includes(body.color_pref ?? "random")
      ? (body.color_pref as "white" | "black" | "random")
      : "random";
    const category = classifyCategory(baseSec, incSec);

    const { adminClient, userId } = auth;
    if (kind === "friend") {
      if (!body.to_user || body.to_user === userId) {
        return jsonResponse({ error: "Valid recipient to_user is required for friend challenges" }, 400);
      }
    }
    if (kind === "open_room" && !body.room_id) {
      return jsonResponse({ error: "room_id is required for open room challenges" }, 400);
    }

    const expiryMinutes = kind === "friend" ? 5 : kind === "open_room" ? 10 : 15;
    const expiresAt = new Date(Date.now() + expiryMinutes * 60_000).toISOString();
    const code = kind === "code" ? generateChallengeCode() : null;

    const { data: challenge, error } = await adminClient
      .from("chess_challenges")
      .insert({
        kind,
        from_user: userId,
        to_user: kind === "friend" ? body.to_user : null,
        room_id: kind === "open_room" ? body.room_id : null,
        code,
        category,
        base_seconds: baseSec,
        inc_seconds: incSec,
        color_pref: colorPref,
        is_chess960: Boolean(body.is_chess960),
        status: "pending",
        expires_at: expiresAt,
      })
      .select("*")
      .single();

    if (error || !challenge) {
      return jsonResponse({ error: error?.message ?? "Failed to create challenge" }, 400);
    }

    if (kind === "friend" && body.to_user) {
      const tcLabel = `${Math.floor(baseSec / 60)}+${incSec}`;
      await triggerChessChallengePush(
        auth,
        body.to_user,
        `Challenged you to ${tcLabel} Chess! Tap to accept or decline.`,
        challenge.id,
        challenge.code,
        null,
      );
    }

    return jsonResponse({ ok: true, challenge });
  } catch (err) {
    return jsonResponse({ error: String(err) }, 500);
  }
});
