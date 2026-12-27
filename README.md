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

## Notes
- Optional env var: `GROQ_MODEL` (defaults to `openai/gpt-oss-120b`; `openai/gpt-oss-20b` is a faster alternative).
- Ensure the Vercel project has the **latest commit** deployed and no stale `api/chat` file or `outputDirectory` override preventing `/api/chat.js` from building as a serverless function.