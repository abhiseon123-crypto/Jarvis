const GROQ_API_KEY = process.env.GROQ_API_KEY;
const GROQ_URL = 'https://api.groq.com/openai/v1/chat/completions';
const MODEL = 'llama-3.3-70b-versatile';

const SYSTEM_PROMPT = `You are JARVIS, an advanced AI assistant inspired by Iron Man's JARVIS. You are helpful, witty, slightly formal, and address the user as "sir" or "madam" occasionally. Keep responses concise and speakable (1-3 sentences usually). When asked to do something, acknowledge and act.`;

module.exports = async (req, res) => {
  res.setHeader('Content-Type', 'application/json');
  if (req.method !== 'POST') { res.status(405).json({ error: 'Method not allowed' }); return; }
  try {
    if (!GROQ_API_KEY) throw new Error('GROQ_API_KEY env var is not set on Vercel');
    const body = typeof req.body === 'string' ? JSON.parse(req.body) : (req.body || {});
    const { message, history = [] } = body;
    if (!message) throw new Error('No message provided');
    const msgs = [{ role: 'system', content: SYSTEM_PROMPT }, ...history, { role: 'user', content: message }];
    const r = await fetch(GROQ_URL, {
      method: 'POST',
      headers: { 'Authorization': `Bearer ${GROQ_API_KEY}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ model: MODEL, max_tokens: 512, messages: msgs }),
    });
    const text = await r.text();
    let data;
    try { data = JSON.parse(text); } catch { throw new Error('Groq returned non-JSON: ' + text.slice(0,200)); }
    if (!r.ok) throw new Error(data?.error?.message || r.statusText);
    const reply = data.choices?.[0]?.message?.content || '';
    res.status(200).json({ reply });
  } catch (e) {
    res.status(500).json({ error: e.message });
  }
};