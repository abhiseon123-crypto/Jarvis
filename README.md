# J.A.R.V.I.S. — Voice AI Assistant (Vercel)

## Deploy
1. Push this folder to GitHub.
2. Import into Vercel.
3. Add env var `GROQ_API_KEY` (free from https://console.groq.com).
4. Deploy. Visit your URL.

## Local dev
`npm start` (runs `index.js` with zero dependencies and automatically reads `.env.local` / `.env` if present). For Vercel-style local dev: `npx vercel dev`.

## Structure
- `index.html` — frontend (served at `/`)
- `api/chat.js` — Vercel serverless function (served at `/api/chat`, also reused by `index.js`)
- `index.js` — local dev server only
- `.env.example` — template env vars (never commit `.env` or `.env.txt`)

## Features
- **Male voice selection** (excludes female voices and fixes the `/male/` matching `"female"` bug), with a voice dropdown to override browser defaults.
- **Hindi, English & Hinglish**: Switch speech recognition between `en-IN` (default), `hi-IN`, and `en-US`; the backend replies in English for English input and natural Devanagari Hindi for Hindi/Hinglish input.
- **Wake word ("Jarvis" / "जार्विस")**: Toggle **Wake Word: ON** and say `"Jarvis"` (or `"Jarvis what time is it"` / `"जार्विस मौसम कैसा है"`). Works while the tab is open; pauses automatically while speaking.

## Native Android App (No Browser Needed)
Located in `android/` (package `com.jarvis.assistant`):
- Runs a persistent **background microphone foreground service** (`JarvisVoiceService`) so you can say `"Jarvis"` / `"जार्विस"` without keeping a browser open.
- Uses your live backend (`https://jarvis-eight-flax.vercel.app/api/chat`) — no API keys stored in the APK.
- Includes Hindi/English/Hinglish recognition, male TTS voice selection, notification controls (**Ask now** / **Stop**), reboot resume support, and a battery-optimization helper.
- Prebuilt APKs are uploaded via GitHub Releases / **Actions → Build Android APK**.
- On Android phones (especially Xiaomi/Redmi/Oppo/Vivo/OnePlus/Samsung), tap **Keep alive (Battery settings)** inside the app and set Battery to **Unrestricted** so Android doesn't kill the background listener.

## Notes
- Optional env var: `GROQ_MODEL` (defaults to `openai/gpt-oss-120b`; `openai/gpt-oss-20b` is a faster alternative).
- Ensure the Vercel project has the **latest commit** deployed and no stale `api/chat` file or `outputDirectory` override preventing `/api/chat.js` from building as a serverless function.