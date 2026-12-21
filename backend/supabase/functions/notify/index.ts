// Tells the other members' phones that a group changed. Called by a phone after it saved something
// in a group. The message carries only the group's ID: each phone syncs and writes the notification
// itself, from data that the server cannot read.
//
// Needs the secret FCM_SERVICE_ACCOUNT: the JSON key of a Google service account that may only send
// push messages. SUPABASE_URL, SUPABASE_ANON_KEY and SUPABASE_SERVICE_ROLE_KEY are provided by Supabase.

import { createClient } from "jsr:@supabase/supabase-js@2";

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;

interface ServiceAccount {
  project_id: string;
  client_email: string;
  private_key: string;
}

let cached: { token: string; until: number } | null = null;

Deno.serve(async (request) => {
  if (request.method !== "POST") return answer(405, "post only");
  const space = (await request.json().catch(() => ({})))?.space;
  if (typeof space !== "string" || !UUID.test(space)) return answer(400, "no group");

  // Who is asking: the signed-in user of the phone.
  const url = Deno.env.get("SUPABASE_URL")!;
  const jwt = (request.headers.get("Authorization") ?? "").replace(/^Bearer\s+/i, "");
  if (!jwt) return answer(401, "not signed in");
  const { data: { user } } = await createClient(url, Deno.env.get("SUPABASE_ANON_KEY")!).auth.getUser(jwt);
  if (!user) return answer(401, "not signed in");

  // Empty if they are not in the group, or if it was announced in the last 30 seconds.
  const server = createClient(url, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!);
  const { data: targets, error } = await server.rpc("push_targets", { p_space: space, p_user: user.id });
  if (error) return answer(500, "no targets");
  const tokens = (targets as { token: string }[]).map((row) => row.token);
  if (tokens.length === 0) return answer(200, "nobody to tell");

  const account: ServiceAccount = JSON.parse(Deno.env.get("FCM_SERVICE_ACCOUNT") ?? "{}");
  if (!account.private_key) return answer(500, "no sending key");
  const access = await accessToken(account);
  if (!access) return answer(502, "sending key refused");
  const gone: string[] = [];
  let told = 0;
  await Promise.all(tokens.map(async (token) => {
    const response = await fetch(`https://fcm.googleapis.com/v1/projects/${account.project_id}/messages:send`, {
      method: "POST",
      headers: { Authorization: `Bearer ${access}`, "Content-Type": "application/json" },
      body: JSON.stringify({
        message: { token, data: { space }, android: { priority: "HIGH", ttl: "3600s" } },
      }),
    });
    // The phone uninstalled the app or got a new address.
    if (response.status === 404) gone.push(token);
    else if (response.ok) told++;
    else console.error("push refused", response.status);
    await response.body?.cancel();
  }));
  if (gone.length > 0) await server.rpc("drop_push_tokens", { p_tokens: gone });
  return answer(200, `told ${told} of ${tokens.length}`);
});

function answer(status: number, text: string) {
  return new Response(JSON.stringify({ result: text }), { status, headers: { "Content-Type": "application/json" } });
}

/** A short-lived Google token for sending, made from the service account key. */
async function accessToken(account: ServiceAccount): Promise<string | null> {
  const now = Math.floor(Date.now() / 1000);
  if (cached && cached.until > now + 60) return cached.token;
  const header = { alg: "RS256", typ: "JWT" };
  const claims = {
    iss: account.client_email,
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: "https://oauth2.googleapis.com/token",
    iat: now,
    exp: now + 3600,
  };
  const unsigned = `${base64url(JSON.stringify(header))}.${base64url(JSON.stringify(claims))}`;
  const der = Uint8Array.from(
    atob(account.private_key.replace(/-----[^-]+-----/g, "").replace(/\s/g, "")),
    (c) => c.charCodeAt(0),
  );
  const key = await crypto.subtle.importKey("pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  const signature = new Uint8Array(await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(unsigned)));
  const response = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: `${unsigned}.${base64url(signature)}`,
    }),
  });
  if (!response.ok) {
    console.error("Google refused the sending key", response.status);
    return null;
  }
  const { access_token, expires_in } = await response.json();
  cached = { token: access_token, until: now + (expires_in ?? 3600) };
  return access_token;
}

function base64url(input: string | Uint8Array): string {
  const bytes = typeof input === "string" ? new TextEncoder().encode(input) : input;
  return btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}
