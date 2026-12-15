// Axion token broker: one-tap OAuth for the Android app.
// Flow: app opens /oauth/:provider/start?s=<session> in the browser -> provider authorize page ->
// /oauth/:provider/callback -> token is held in KV for 5 minutes under the session id -> the app
// polls /oauth/session/:s once and the entry is deleted.
//
// GitHub credentials, two routes (env wins):
//  1. OAuth App: worker secrets GITHUB_CLIENT_ID + GITHUB_CLIENT_SECRET (registered by hand on
//     github.com; GitHub has no API to create an OAuth App). Authorize asks repo+workflow+read:user.
//  2. GitHub App via the manifest flow (no copy-pasting secrets): the owner opens
//     /github-app/setup once, taps through to GitHub and clicks "Create GitHub App". GitHub
//     redirects to /github-app/created with a one-time code; this worker exchanges it at
//     POST api.github.com/app-manifests/{code}/conversions and stores id/slug/client_id/
//     client_secret in KV (key ghapp:config). The private key (pem) and webhook secret from the
//     conversion are deliberately NOT stored: nothing here uses them, and the owner can generate
//     new ones in the app settings if that ever changes. Setup is locked once a config exists,
//     and a config is only stored when the created app's owner is GITHUB_APP_OWNER, so a stranger
//     running the setup page cannot hijack the broker with their own app. To redo setup, delete
//     the ghapp:config key from the SESSIONS KV namespace (Cloudflare dashboard) and open setup again.
//     A GitHub App user token only reaches repositories the app is installed on, so after Connect
//     the app checks /user/installations and offers the install page when needed.
// Google: worker secrets GOOGLE_CLIENT_ID + GOOGLE_CLIENT_SECRET. KV binding: SESSIONS.
// Slack/Figma/Asana/HubSpot/Discord: worker secrets <PROVIDER>_CLIENT_ID + <PROVIDER>_CLIENT_SECRET
// (SLACK_, FIGMA_, ASANA_, HUBSPOT_, DISCORD_). Until both secrets of a provider are set, GET /
// reports it configured:false and /oauth/<provider>/start says so plainly — the app shows
// "not set up on broker yet" instead of a Connect button that cannot work. Each provider's OAuth
// app must allow the redirect URI https://<this-worker>/oauth/<provider>/callback.
//
// Expiring tokens: new GitHub Apps/OAuth apps issue user tokens that expire after 8 hours, with a
// refresh token valid 6 months. The phone never sees the client secret or the refresh token: when a
// callback returns a refresh token, it is kept in KV under rf:<sha256(access_token)> and the app
// later POSTs its (possibly expired) access token to /oauth/:provider/refresh to get a fresh one.

const PROVIDERS = {
  github: {
    authorize: "https://github.com/login/oauth/authorize",
    token: "https://github.com/login/oauth/access_token",
    scope: "repo workflow read:user",
    id: (env) => env.GITHUB_CLIENT_ID, secret: (env) => env.GITHUB_CLIENT_SECRET,
  },
  google: {
    authorize: "https://accounts.google.com/o/oauth2/v2/auth",
    token: "https://oauth2.googleapis.com/token",
    // Write scopes (2026-12-15): the agent must be able to send mail, create Drive files and
    // add calendar events, not only read. drive.file = files the app creates/opens, not all Drive.
    scope: "openid email profile https://www.googleapis.com/auth/drive.file https://www.googleapis.com/auth/gmail.modify https://www.googleapis.com/auth/gmail.send https://www.googleapis.com/auth/calendar.events",
    id: (env) => env.GOOGLE_CLIENT_ID, secret: (env) => env.GOOGLE_CLIENT_SECRET,
    extra: { access_type: "offline", prompt: "consent" },
  },
  slack: {
    authorize: "https://slack.com/oauth/v2/authorize",
    token: "https://slack.com/api/oauth.v2.access",
    // Bot scopes: the stored access_token is the workspace bot token the REST tools call with.
    scope: "channels:read,channels:history,groups:read,groups:history,im:read,mpim:read,chat:write,users:read,files:read,files:write",
    id: (env) => env.SLACK_CLIENT_ID, secret: (env) => env.SLACK_CLIENT_SECRET,
  },
  figma: {
    authorize: "https://www.figma.com/oauth",
    token: "https://api.figma.com/v1/oauth/token",
    scope: "current_user:read file_content:read file_metadata:read file_comments:read file_comments:write projects:read",
    id: (env) => env.FIGMA_CLIENT_ID, secret: (env) => env.FIGMA_CLIENT_SECRET,
    basicAuth: true,
  },
  asana: {
    authorize: "https://app.asana.com/-/oauth_authorize",
    token: "https://app.asana.com/-/oauth_token",
    scope: "openid email profile default",
    id: (env) => env.ASANA_CLIENT_ID, secret: (env) => env.ASANA_CLIENT_SECRET,
  },
  hubspot: {
    authorize: "https://app.hubspot.com/oauth/authorize",
    token: "https://api.hubapi.com/oauth/v1/token",
    scope: "oauth crm.objects.contacts.read crm.objects.contacts.write crm.objects.companies.read crm.objects.companies.write crm.objects.deals.read crm.objects.deals.write",
    id: (env) => env.HUBSPOT_CLIENT_ID, secret: (env) => env.HUBSPOT_CLIENT_SECRET,
  },
  discord: {
    authorize: "https://discord.com/oauth2/authorize",
    token: "https://discord.com/api/oauth2/token",
    // User sign-in only: identify + the servers the user is in. Reading/sending channel
    // messages needs a bot token, which Discord does not issue through user OAuth.
    scope: "identify guilds",
    id: (env) => env.DISCORD_CLIENT_ID, secret: (env) => env.DISCORD_CLIENT_SECRET,
    basicAuth: true,
  },
};

// Repository permissions the GitHub App asks for, matched to what the app's GitHub tools do:
// contents = commit/read files, workflows = add .github/workflows files, actions = run/read
// Actions builds and download artifacts, administration = create (and delete) repositories,
// issues/pull_requests = the issue/PR tools, metadata = required by GitHub for every app.
const GH_APP_PERMISSIONS = {
  metadata: "read", contents: "write", workflows: "write", actions: "write",
  administration: "write", issues: "write", pull_requests: "write",
};
const GH_CONFIG_KEY = "ghapp:config";
const REFRESH_TTL = 15552000; // 180 days, the refresh token's own lifetime

const json = (o, status = 200) => new Response(JSON.stringify(o), { status, headers: { "content-type": "application/json", "cache-control": "no-store" } });
const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const page = (title, body, extra = "") => new Response('<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><title>' + esc(title) + '</title><body style="font-family:system-ui;background:#0b0b0f;color:#eee;display:grid;place-items:center;min-height:100vh;margin:0;padding:20px;box-sizing:border-box"><div style="text-align:center;max-width:340px"><div style="width:44px;height:44px;border-radius:50%;background:#6366F1;margin:0 auto 16px"></div><h2 style="font-weight:600">' + esc(title) + '</h2><p style="color:#aaa;line-height:1.55">' + esc(body) + '</p>' + extra + '</div>', { headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-store" } });
const okSession = (s) => typeof s === "string" && /^[A-Za-z0-9_-]{16,64}$/.test(s);
const sha256 = async (s) => [...new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s)))].map((b) => b.toString(16).padStart(2, "0")).join("");

// GitHub credentials from env secrets (OAuth App) or from the manifest-created GitHub App in KV.
async function githubCreds(env) {
  if (env.GITHUB_CLIENT_ID && env.GITHUB_CLIENT_SECRET)
    return { mode: "oauth", id: env.GITHUB_CLIENT_ID, secret: env.GITHUB_CLIENT_SECRET, slug: null };
  const raw = await env.SESSIONS.get(GH_CONFIG_KEY);
  if (!raw) return null;
  const cfg = JSON.parse(raw);
  return { mode: "app", id: cfg.client_id, secret: cfg.client_secret, slug: cfg.slug || null };
}
async function credsFor(env, provider) {
  if (provider === "github") return githubCreds(env);
  const p = PROVIDERS[provider];
  return p.id(env) && p.secret(env) ? { mode: "oauth", id: p.id(env), secret: p.secret(env), slug: null } : null;
}
// Token exchange / refresh POST. Most providers accept client_id+client_secret in the form body;
// Figma and Discord require HTTP Basic client authentication instead (basicAuth providers).
async function tokenPost(prov, creds, fields) {
  const headers = { accept: "application/json", "content-type": "application/x-www-form-urlencoded" };
  const body = new URLSearchParams(fields);
  if (prov.basicAuth) headers.authorization = "Basic " + btoa(creds.id + ":" + creds.secret);
  else { body.set("client_id", creds.id); body.set("client_secret", creds.secret); }
  const r = await fetch(prov.token, { method: "POST", headers, body });
  return r.json().catch(() => ({}));
}
const installUrl = (slug) => slug ? "https://github.com/apps/" + slug + "/installations/new" : null;

async function storeRefresh(env, provider, accessToken, refreshToken, scope) {
  if (!refreshToken || !accessToken) return;
  await env.SESSIONS.put("rf:" + await sha256(accessToken),
    JSON.stringify({ provider, refresh_token: refreshToken, scope: scope || null }),
    { expirationTtl: REFRESH_TTL });
}

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    const parts = url.pathname.split("/").filter(Boolean);

    if (parts.length === 0) {
      const gh = await githubCreds(env);
      return json({
        name: "lumi-broker",
        providers: [
          { id: "github", configured: !!gh, mode: gh ? gh.mode : null, slug: gh ? gh.slug : null,
            client_id: gh ? gh.id : null, install_url: gh ? installUrl(gh.slug) : null,
            setup_url: gh ? null : url.origin + "/github-app/setup" },
          ...["google", "slack", "figma", "asana", "hubspot", "discord"].map((id) => (
            { id, configured: !!(PROVIDERS[id].id(env) && PROVIDERS[id].secret(env)) })),
        ],
      });
    }

    // --- GitHub App manifest setup (owner, once) ---
    if (parts[0] === "github-app" && parts[1] === "webhook") return new Response(null, { status: 204 });

    if (parts[0] === "github-app" && parts[1] === "setup") {
      if (await githubCreds(env)) return page("Already set up", "GitHub sign-in is already configured on this broker. Return to the app and tap Connect GitHub.");
      const state = crypto.randomUUID();
      await env.SESSIONS.put("ghapp:state:" + state, "1", { expirationTtl: 3600 });
      const manifest = {
        name: env.GITHUB_APP_NAME || "Axion by Mazhar",
        url: url.origin,
        description: "Axion Android agent: pushes code and builds APKs on GitHub Actions for its users.",
        redirect_url: url.origin + "/github-app/created",
        callback_urls: [url.origin + "/oauth/github/callback"],
        public: true,
        request_oauth_on_install: true,
        hook_attributes: { url: url.origin + "/github-app/webhook", active: false },
        default_permissions: GH_APP_PERMISSIONS,
        default_events: [],
      };
      const form = '<form method="post" action="https://github.com/settings/apps/new?state=' + state + '">'
        + '<input type="hidden" name="manifest" id="manifest">'
        + '<button type="submit" style="background:#6366F1;color:#fff;border:0;border-radius:12px;padding:14px 22px;font-size:16px;width:100%">Create the GitHub App</button></form>'
        + '<script>document.getElementById("manifest").value = ' + JSON.stringify(JSON.stringify(manifest)).replace(/</g, "\\u003c") + ';</script>';
      return page("One-time GitHub setup",
        "Sign in to GitHub as the app owner, tap below, then tap \"Create GitHub App\" on GitHub. "
        + "If GitHub says the name is taken, change the name slightly on that page. "
        + "There is no client ID or secret to copy: GitHub sends them straight to this broker, which stores them privately. "
        + "The app asks for repository contents, workflows, actions, administration, issues and pull requests, so Axion can create repos and run APK builds.",
        form);
    }

    if (parts[0] === "github-app" && parts[1] === "created") {
      const code = url.searchParams.get("code"), state = url.searchParams.get("state");
      if (!code || !state || !(await env.SESSIONS.get("ghapp:state:" + state)))
        return page("Setup link expired", "Open the setup page again from the app and finish within one hour.");
      await env.SESSIONS.delete("ghapp:state:" + state);
      if (await githubCreds(env)) return page("Already set up", "GitHub sign-in was already configured, so nothing was changed. Return to the app and tap Connect GitHub.");
      const r = await fetch("https://api.github.com/app-manifests/" + encodeURIComponent(code) + "/conversions", {
        method: "POST",
        headers: { accept: "application/vnd.github+json", "x-github-api-version": "2022-11-28", "user-agent": "lumi-broker" },
      });
      const app = await r.json().catch(() => ({}));
      if (!r.ok || !app.client_id || !app.client_secret)
        return page("Setup failed", "GitHub did not return the app credentials (" + (app.message || ("HTTP " + r.status)) + "). Open the setup page again and retry.");
      const owner = (app.owner && app.owner.login) || "";
      const expected = env.GITHUB_APP_OWNER || "mazharmnzoor4227-beep";
      if (owner.toLowerCase() !== expected.toLowerCase())
        return page("Wrong GitHub account",
          "The app was created under \"" + owner + "\", not the broker owner's account, so its credentials were not stored. "
          + "Delete that app in GitHub Settings > Developer settings > GitHub Apps, sign in as the owner, and open the setup page again.");
      // Only what the broker needs. app.pem and app.webhook_secret are intentionally dropped.
      await env.SESSIONS.put(GH_CONFIG_KEY, JSON.stringify({
        id: app.id, slug: app.slug, client_id: app.client_id, client_secret: app.client_secret,
        owner, created_at: new Date().toISOString(),
      }));
      return page("GitHub App created",
        "\"" + (app.name || app.slug) + "\" is registered and its credentials are stored on this broker. "
        + "Return to the app and tap Connect GitHub. After authorizing, the app will ask you to install it on your repositories (choose All repositories).");
    }

    if (parts[0] !== "oauth") return json({ error: "not_found" }, 404);

    if (parts[1] === "session" && parts[2]) {
      if (!okSession(parts[2])) return json({ error: "bad_session" }, 400);
      const v = await env.SESSIONS.get("s:" + parts[2]);
      if (!v) return json({ status: "pending" });
      await env.SESSIONS.delete("s:" + parts[2]);
      return json({ status: "done", ...JSON.parse(v) });
    }

    const prov = PROVIDERS[parts[1]];
    if (!prov) return json({ error: "unknown_provider" }, 404);
    const redirect = url.origin + "/oauth/" + parts[1] + "/callback";

    // Fresh access token from the refresh token kept here; the app proves itself with its old token.
    if (parts[2] === "refresh" && req.method === "POST") {
      const body = await req.json().catch(() => ({}));
      const old = typeof body.access_token === "string" && body.access_token.length <= 512 ? body.access_token : "";
      if (!old) return json({ error: "bad_request" }, 400);
      const key = "rf:" + await sha256(old);
      const saved = await env.SESSIONS.get(key);
      if (!saved) return json({ error: "no_refresh" }, 404);
      const entry = JSON.parse(saved);
      if (entry.provider !== parts[1]) return json({ error: "no_refresh" }, 404);
      const creds = await credsFor(env, parts[1]);
      if (!creds) return json({ error: "not_configured" }, 503);
      const t = await tokenPost(prov, creds, { grant_type: "refresh_token", refresh_token: entry.refresh_token });
      if (!t.access_token) {
        if (t.error === "invalid_grant") await env.SESSIONS.delete(key);
        return json({ error: t.error || "refresh_failed" }, 401);
      }
      await storeRefresh(env, parts[1], t.access_token, t.refresh_token, t.scope || entry.scope);
      // Grace entry: if this response is lost, the old token can still refresh once more.
      if (t.refresh_token) await env.SESSIONS.put(key,
        JSON.stringify({ provider: parts[1], refresh_token: t.refresh_token, scope: t.scope || entry.scope }),
        { expirationTtl: 86400 });
      return json({ access_token: t.access_token, expires_in: t.expires_in || null, scope: t.scope || entry.scope });
    }

    if (parts[2] === "start") {
      const s = url.searchParams.get("s");
      if (!okSession(s)) return page("Invalid link", "Open Connect again from the app.");
      const creds = await credsFor(env, parts[1]);
      if (!creds) return page("Not set up yet", parts[1] === "github"
        ? "GitHub sign-in is not configured yet. The owner sets it up once at " + url.origin + "/github-app/setup"
        : "This connector's OAuth app is not configured on the broker yet.");
      const state = crypto.randomUUID();
      await env.SESSIONS.put("st:" + state, s, { expirationTtl: 600 });
      // GitHub App tokens take the app's permissions, not OAuth scopes; offline_access only forces
      // an expiring token + refresh token. OAuth App mode asks for the real scopes.
      const scope = parts[1] === "github" && creds.mode === "app" ? "offline_access" : prov.scope;
      const q = new URLSearchParams({ client_id: creds.id, redirect_uri: redirect, scope, state, response_type: "code", ...(prov.extra || {}) });
      return Response.redirect(prov.authorize + "?" + q.toString(), 302);
    }

    if (parts[2] === "callback") {
      const state = url.searchParams.get("state"), code = url.searchParams.get("code");
      const s = state && (await env.SESSIONS.get("st:" + state));
      // Direct install lands here with no app state (with a code when
      // request_oauth_on_install is on, without one when it is off): the install
      // itself succeeded, there is just no app session to hand a token to. Say so
      // plainly instead of scaring the user with "Connection failed". A real
      // cancel still carries an error param and falls through to the failure page.
      if (!s && parts[1] === "github" && !url.searchParams.get("error"))
        return page("Installed", "GitHub App install ho gaya hai. Ab app mein wapas jao aur Connect GitHub dabao — ek tap mein connect ho jayega, dobara install nahi karna padega.");
      if (!s || !code) return page("Connection failed", url.searchParams.get("error_description") || "The authorization was cancelled or expired.");
      await env.SESSIONS.delete("st:" + state);
      const creds = await credsFor(env, parts[1]);
      if (!creds) return page("Not set up yet", "This connector's OAuth app is not configured on the broker yet.");
      const t = await tokenPost(prov, creds, { code, redirect_uri: redirect, grant_type: "authorization_code" });
      if (!t.access_token) return page("Connection failed", t.error_description || t.error || "No token returned.");
      await storeRefresh(env, parts[1], t.access_token, t.refresh_token, t.scope);
      await env.SESSIONS.put("s:" + s, JSON.stringify({ provider: parts[1], access_token: t.access_token, expires_in: t.expires_in || null, scope: t.scope || prov.scope, mode: creds.mode, install_url: installUrl(creds.slug) }), { expirationTtl: 300 });
      return page("Connected", "You can return to the app now.");
    }
    return json({ error: "not_found" }, 404);
  },
};
