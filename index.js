// JARVIS-like AI assistant backend (Node.js + Anthropic Claude)
const http = require('http');
const fs = require('fs');
const path = require('path');
require('dotenv').config();

const Anthropic = require('@anthropic-ai/sdk');
const client = new Anthropic({ apiKey: process.env.ANTHROPIC_API_KEY });

const PORT = process.env.PORT || 3000;

const SYSTEM_PROMPT = `You are JARVIS, an advanced AI assistant inspired by Iron Man's JARVIS. You are helpful, witty, slightly formal, and address the user as "sir" or "madam" occasionally. You can control the user's computer conceptually, answer questions, perform calculations, and assist with tasks. Keep responses concise and speakable (1-3 sentences usually). When asked to do something, acknowledge and act.`;

const server = http.createServer(async (req, res) => {
  if (req.url === '/' || req.url === '/index.html') {
    res.writeHead(200, { 'Content-Type': 'text/html' });
    res.end(fs.readFileSync(path.join(__dirname, 'index.html')));
    return;
  }
  if (req.url === '/api/chat' && req.method === 'POST') {
    let body = '';
    req.on('data', c => body += c);
    req.on('end', async () => {
      try {
        const { message, history = [] } = JSON.parse(body);
        const msgs = [...history, { role: 'user', content: message }];
        const resp = await client.messages.create({
          model: 'claude-sonnet-4-5',
          max_tokens: 512,
          system: SYSTEM_PROMPT,
          messages: msgs,
        });
        const reply = resp.content.map(b => b.text || '').join('');
        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({ reply }));
      } catch (e) {
        res.writeHead(500, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({ error: e.message }));
      }
    });
    return;
  }
  res.writeHead(404); res.end('Not found');
});

server.listen(PORT, () => {
  console.log(`JARVIS online at http://localhost:${PORT}`);
});