import { jsonResponse, requireAuth } from "../_shared/chess_helpers.ts";

Deno.serve(async (req: Request) => {
  const auth = await requireAuth(req);
  if (auth instanceof Response) return auth;

  try {
    const { adminClient, userId } = auth;
    const { data: removed } = await adminClient
      .from("chess_queue")
      .delete()
      .eq("user_id", userId)
      .select("joined_at")
      .maybeSingle();

    // Anti-spam cooldown if a user rapidly joins and cancels >= 4 times in 60s
    if (removed?.joined_at) {
      const heldMs = Date.now() - new Date(removed.joined_at).getTime();
      if (heldMs < 8000) {
        const { data: cd } = await adminClient
          .from("chess_queue_cooldowns")
          .select("*")
          .eq("user_id", userId)
          .maybeSingle();

        const withinWindow = cd && (Date.now() - new Date(cd.window_started).getTime()) < 60_000;
        const nextCount = withinWindow ? Number(cd.cancel_count) + 1 : 1;
        const windowStarted = withinWindow ? cd.window_started : new Date().toISOString();
        const cooldownUntil = nextCount >= 4 ? new Date(Date.now() + 20_000).toISOString() : null;

        await adminClient.from("chess_queue_cooldowns").upsert({
          user_id: userId,
          cancel_count: nextCount,
          window_started: windowStarted,
          cooldown_until: cooldownUntil,
        }, { onConflict: "user_id" });
      }
    }

    return jsonResponse({ ok: true, left_queue: true });
  } catch (err) {
    return jsonResponse({ error: String(err) }, 500);
  }
});
