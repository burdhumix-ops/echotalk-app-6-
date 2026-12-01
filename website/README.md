# EchoTalks Official Android Download Website (Cloudflare Pages)

A completely standalone static website for downloading the official **EchoTalks** Android APK via **Cloudflare Pages**. It has zero dependencies on EchoTalks' Supabase or Firebase app backend.

## Directory Layout

- `index.html` & `privacy.html` — Responsive Midnight Slate glassmorphism landing page & Privacy Policy
- `styles.css` & `app.js` — Styling & dynamic release hydration from `data/release.json`
- `data/release.json` — Single configuration file controlling version, download link, SHA-256, highlights, and update history
- `downloads/` — Direct static APK folder (for APKs up to 25 MiB)
- `functions/downloads/[[path]].js` — Cloudflare Pages Function streaming APKs (>25 MiB supported!) securely from Cloudflare R2 (`APK_BUCKET`) with HTTP Range / resume support and `application/vnd.android.package-archive` MIME headers
- `_headers` — Security headers (`CSP`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`) and APK attachment headers
- `scripts/publish-release.sh` — One-command updater for future releases

## Deploying on Cloudflare Pages

1. In Cloudflare Dashboard, open **Workers & Pages** &rarr; **Create** &rarr; **Pages** &rarr; **Connect to Git**.
2. Select this repository and configure:
   - **Framework preset**: `None`
   - **Build command**: *(leave blank)*
   - **Build output directory**: `website`
3. **Hosting the APK**:
   - **Option A — Signed release APK <= 25 MiB**: Place `EchoTalks-vX.Y.Z.apk` directly in `website/downloads/`. Cloudflare Pages serves `/downloads/EchoTalks-vX.Y.Z.apk` directly over HTTPS.
   - **Option B — APKs > 25 MiB (recommended for larger builds)**: Create a Cloudflare R2 bucket named `echotalks-releases`, bind it in **Pages Settings &rarr; Functions &rarr; R2 bucket bindings** with variable name `APK_BUCKET`, and upload your APK:
     ```bash
     npx wrangler r2 object put echotalks-releases/EchoTalks-v1.0.0.apk --file .build-outputs/app-debug.apk
     ```
     The included Pages Function (`/website/functions/downloads/[[path]].js`) automatically serves `https://your-site.pages.dev/downloads/EchoTalks-v1.0.0.apk` directly from your domain!

## Updating APK & Version Info in Future Releases (Zero Redesign)

Run:

```bash
./website/scripts/publish-release.sh path/to/EchoTalks-v1.1.0.apk 1.1.0 2 "Faster voice rooms; Improved Living Companion; Bug fixes"
```

Or manually update `website/data/release.json` (`latest` and `history`). The entire website automatically updates every download button, version pill, SHA-256 badge, release notes, and changelog history without editing HTML or CSS.
