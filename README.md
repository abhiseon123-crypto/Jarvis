# J.A.R.V.I.S. — Voice AI Assistant (Vercel)

## Deploy
1. Push this folder to GitHub.
2. Import into Vercel.
3. Add env var `GROQ_API_KEY` (free from https://console.groq.com).
4. Deploy. Visit your URL.

## Local dev
`npm install` then `npm start` (uses index.js server). For Vercel-style local: `npx vercel dev`.

## Structure
- `index.html` — frontend (served at /)
- `api/chat.js` — serverless function (served at /api/chat)
- `index.js` — local dev server only