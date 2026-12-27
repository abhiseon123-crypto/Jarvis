const GROQ_URL = 'https://api.groq.com/openai/v1/chat/completions';
const DEFAULT_MODEL = 'openai/gpt-oss-120b';

const SYSTEM_PROMPT = `You are JARVIS, an advanced AI assistant inspired by Iron Man's JARVIS. You are helpful, witty, slightly formal, and address the user as "sir" or "madam" occasionally (or "सर" / "मैडम" in Hindi). You fluently understand English, Hindi (Devanagari), and Hinglish (Hindi written in Roman/Latin script). If the user speaks or writes in English, reply in English. If the user speaks or writes in Hindi or Hinglish, reply in natural, concise Hindi using Devanagari script (keeping common English/tech terms naturally). Keep replies short and speakable (1-3 sentences usually), with plain text only (no markdown, asterisks, bullet points, or emojis).`;

module.exports = async (req, res) => {
  res.setHeader('Content-Type', 'application/json');
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Methods', 'POST, OPTIONS');
  res.setHeader('Access-Control-Allow-Headers', 'Content-Type');

  if (req.method === 'OPTIONS') {
    res.status(204).end();
    return;
  }
  if (req.method !== 'POST') {
    res.status(405).json({ error: 'Method not allowed' });
    return;
  }

  let body;
  try {
    body = typeof req.body === 'string' ? JSON.parse(req.body) : (req.body || {});
  } catch {
    res.status(400).json({ error: 'Invalid JSON request body' });
    return;
  }

  const message = typeof body.message === 'string' ? body.message.trim() : '';
  if (!message) {
    res.status(400).json({ error: 'No message provided' });
    return;
  }

  const GROQ_API_KEY = process.env.GROQ_API_KEY;
  if (!GROQ_API_KEY) {
    res.status(500).json({ error: 'GROQ_API_KEY env var is not set on Vercel' });
    return;
  }

  const rawHistory = Array.isArray(body.history) ? body.history : [];
  const safeHistory = rawHistory
    .filter((m) => m && (m.role === 'user' || m.role === 'assistant') && typeof m.content === 'string')
    .slice(-20)
    .map(({ role, content }) => ({ role, content }));

  try {
    const model = process.env.GROQ_MODEL || DEFAULT_MODEL;
    const msgs = [{ role: 'system', content: SYSTEM_PROMPT }, ...safeHistory, { role: 'user', content: message }];
    const payload = {
      model,
      max_completion_tokens: 1024,
      messages: msgs,
    };
    if (model.startsWith('openai/gpt-oss-')) {
      payload.reasoning_effort = 'low';
      payload.include_reasoning = false;
    }
    const r = await fetch(GROQ_URL, {
      method: 'POST',
      headers: { 'Authorization': `Bearer ${GROQ_API_KEY}`, 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    });
    const text = await r.text();
    let data;
    try {
      data = JSON.parse(text);
    } catch {
      res.status(502).json({ error: 'Groq returned non-JSON: ' + text.slice(0, 200) });
      return;
    }
    if (!r.ok) {
      res.status(r.status).json({ error: data?.error?.message || r.statusText || 'Groq API error' });
      return;
    }
    const reply = data.choices?.[0]?.message?.content || '';
    res.status(200).json({ reply });
  } catch (e) {
    res.status(500).json({ error: e.message || 'Internal server error' });
  }
};