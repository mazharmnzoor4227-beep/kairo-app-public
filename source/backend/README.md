# lumi-broker

Cloudflare Worker token broker for the Kairo Android app (one-tap OAuth for GitHub and Google).
The phone never sees a client secret or a refresh token; every exchange happens here.

- `GET /` lists providers, whether each is configured, and for GitHub the mode (`app`/`oauth`),
  app slug, public client ID, install URL, or the one-time setup URL while unconfigured.
- `GET /oauth/:provider/start?s=<session>` redirects to the provider's authorize page.
- `GET /oauth/:provider/callback` exchanges the code and parks the access token in KV for
  5 minutes; the app polls `GET /oauth/session/:s` once and the entry is deleted.
- `POST /oauth/:provider/refresh` with `{access_token}` returns a fresh access token. New GitHub
  apps issue user tokens that expire after 8 hours (refresh token: 6 months); the refresh token
  stays in KV under `rf:<sha256(access_token)>`, never on the phone.

## GitHub: one-time owner setup, no secret copying (manifest flow)

GitHub has no API to create an OAuth App, and a device-flow client ID also comes from a
hand-registered app. The programmatic route is the GitHub App manifest flow, wired up here:

1. Deploy this worker.
2. The owner opens `https://<worker>/github-app/setup` (the app's GitHub card shows this as
   "Set up GitHub App" until configured), taps **Create the GitHub App**, signs in to GitHub,
   and clicks **Create GitHub App** on GitHub's page. If the name is taken, edit it there.
3. GitHub redirects back with a one-time code; the worker exchanges it
   (`POST api.github.com/app-manifests/{code}/conversions`, finish within 1 hour) and stores
   `id`, `slug`, `client_id`, `client_secret` in KV key `ghapp:config`. The conversion's private
   key (`pem`) and webhook secret are deliberately not stored; the owner can generate new ones
   in the app settings if ever needed.

Guards: setup locks once a config exists, and a config is only stored when the created app's
owner equals `GITHUB_APP_OWNER` (wrangler.toml `[vars]`, default in code), so nobody else can
point the broker at their own app. To redo setup (e.g. the app was deleted on GitHub), delete
the `ghapp:config` key from the SESSIONS KV namespace in the Cloudflare dashboard, then open
the setup page again. `GITHUB_APP_NAME` in `[vars]` changes the pre-filled app name.

After that, every user just taps **Connect GitHub** in the app and authorizes on GitHub. A
GitHub App user token only reaches repositories the app is installed on, so the card then
checks `GET /user/installations` and, if needed, offers **Install on my repos**
(`https://github.com/apps/<slug>/installations/new`; choose **All repositories** so repos
Kairo creates are covered). Permissions requested, matched to the app's GitHub tools:
`contents:write` (commit/read), `workflows:write` (`.github/workflows` files),
`actions:write` (run/read builds, artifacts), `administration:write` (create/delete repos),
`issues:write`, `pull_requests:write`, `metadata:read` (required by GitHub).

## GitHub: OAuth App fallback (manual)

If worker secrets `GITHUB_CLIENT_ID` + `GITHUB_CLIENT_SECRET` are set
(`wrangler secret put ...`), they win over the manifest config. Register that OAuth App by hand
(Settings > Developer settings > OAuth apps) with callback
`https://<worker>/oauth/github/callback`, and enable Device Flow on it if the app's device-code
sign-in should work with its client ID. Authorize then asks scopes `repo workflow read:user`
(the `workflow` scope is what lets it write workflow files and run Actions builds).

Google secrets: `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`; callback
`https://<worker>/oauth/google/callback`.
