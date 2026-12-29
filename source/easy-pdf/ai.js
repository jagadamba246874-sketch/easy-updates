'use strict';
/* Talks to the Claude API. The key stays here, encrypted by Windows or macOS, and is never given to the page. */
const { net, app } = require('electron');
const URL_ = process.env.EASY_AI && !app.isPackaged ? process.env.EASY_AI : 'https://api.anthropic.com', MODELS = { haiku: 'claude-haiku-5-5', sonnet: 'claude-sonnet-5-6', opus: 'claude-opus-5-6' };
const wait = (ms, s) => new Promise((ok, no) => { const t = setTimeout(ok, ms); s.addEventListener('abort', () => { clearTimeout(t); no(new Error('stop')); }, { once: true }); });
class Ai {
  constructor(box) { this.box = box; this.k = null; this.job = null; }
  get key() { if (this.k === null) try { this.k = this.box.load() || ''; } catch { return ''; } return this.k; }
  set key(v) { this.k = v; }
  get has() { return !!this.key; }
  head(k) { return { 'x-api-key': k, 'anthropic-version': '2023-06-01', 'content-type': 'application/json' }; }
  async set(k) {
    k = String(k || '').trim(); if (!k) { this.box.drop(); this.key = ''; return 'ok'; } if (!/^[\x21-\x7e]{20,300}$/.test(k)) return 'key';
    let r; try { r = await net.fetch(URL_ + '/v1/models?limit=1', { headers: this.head(k), credentials: 'omit' }); } catch { return 'net'; } if (r.status == 401 || r.status == 403) return 'key'; if (!r.ok) return 'busy'; this.box.save(k); this.key = k; return 'ok';
  }
  stop() { if (this.job) this.job.abort(); }
  /** One turn. Text is passed on as it comes; the whole answer is returned. */
  async ask(body, model, say) {
    if (!this.key) return { error: 'key' }; this.stop(); const job = this.job = new AbortController; const s = job.signal;
    try {
      for (let n = 0; ; n++) {
        const r = await net.fetch(URL_ + '/v1/messages', { method: 'POST', headers: this.head(this.key), credentials: 'omit', signal: s, body: JSON.stringify({ model: MODELS[model] || MODELS.haiku, max_tokens: 16000, stream: true, ...body }) });
        if (r.ok) { const a = await this.read(r, say, s); if (a.error == 'busy' && n < 2 && !a.some) { await wait(2500 * (n + 1), s); continue; } return a; }
        if ([429, 500, 502, 503, 529].includes(r.status) && n < 2) { await wait(Math.min(20000, (+r.headers.get('retry-after') || 2.5 * (n + 1)) * 1000), s); continue; }
        let t = ''; try { t = (await r.json()).error.message || ''; } catch { /* no details */ } console.error('claude', r.status, t.slice(0, 300));
        return { error: r.status == 401 || r.status == 403 ? 'key' : /credit balance/i.test(t) || r.status == 402 ? 'credit' : r.status == 429 ? 'limit' : r.status == 413 ? 'big' : r.status == 404 ? 'model' : r.status >= 500 ? 'busy' : 'bad' };
      }
    } catch (e) { return { error: s.aborted ? 'stop' : 'net' }; } finally { if (this.job == job) this.job = null; }
  }
  async read(r, say, s) {
    const out = [], raw = [], dec = new TextDecoder; let buf = '', stop = '', use = {}, some = false;
    for await (const c of r.body) {
      if (s.aborted) return { error: 'stop' }; buf += dec.decode(c, { stream: true }); let i;
      while ((i = buf.search(/\r?\n\r?\n/)) >= 0) {
        const ev = buf.slice(0, i); buf = buf.slice(i).replace(/^\r?\n\r?\n/, ''); const d = ev.split(/\r?\n/).filter(l => l.startsWith('data:')).map(l => l.slice(5)).join(''); if (!d) continue; const e = JSON.parse(d);
        if (e.type == 'message_start') use = e.message.usage || {}; else if (e.type == 'content_block_start') { out[e.index] = { ...e.content_block }; raw[e.index] = ''; some = true; }
        else if (e.type == 'content_block_delta') { const b = out[e.index], x = e.delta; if (x.type == 'text_delta') { b.text = (b.text || '') + x.text; say(x.text); } else if (x.type == 'input_json_delta') raw[e.index] += x.partial_json; else if (x.type == 'thinking_delta') b.thinking = (b.thinking || '') + x.thinking; else if (x.type == 'signature_delta') b.signature = (b.signature || '') + x.signature; }
        else if (e.type == 'content_block_stop') { const b = out[e.index]; if (b.type == 'tool_use') { try { b.input = raw[e.index] ? JSON.parse(raw[e.index]) : {}; } catch { b.input = {}; b.broken = true; } } }
        else if (e.type == 'message_delta') { stop = e.delta.stop_reason || stop; Object.assign(use, e.usage); } else if (e.type == 'error') return { error: 'busy', some };
      }
    }
    if (!stop) return { error: 'net' }; const broken = out.filter(b => b && b.broken).map(b => { delete b.broken; return b.id; }); return { content: out.filter(b => b && !(b.type == 'text' && !b.text)), stop, broken, use };
  }
}
module.exports = Ai;
