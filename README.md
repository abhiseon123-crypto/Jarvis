# J.A.R.V.I.S. — Voice AI Assistant

A browser-based JARVIS/Ultron-style assistant: voice in (Web Speech API), Claude brain (Anthropic), voice out (Speech Synthesis).

## Setup
1. Get an Anthropic API key: https://console.anthropic.com
2. Copy `.env.example` to `.env` and fill in `ANTHROPIC_API_KEY`.
3. Install deps (already installed): `npm install`
4. Run: `npm start` (add script) or `node index.js`
5. Open http://localhost:3000 in Chrome/Edge, click the orb, speak.

## Features
- Wake-ish: click orb or press Space, speak command
- Continuous conversation memory (last 10 turns)
- JARVIS persona (formal, witty, "sir")
- Text-to-speech reply with a male voice

## Notes
- Web Speech API requires Chrome/Edge (not Firefox/Safari fully).
- For true "always listening" wake word, run in a native shell (Electron) — this web version is click-to-talk for privacy.