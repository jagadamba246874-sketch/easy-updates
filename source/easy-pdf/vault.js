'use strict';
// Saved PDF passwords behind a 4-digit code. The file is encrypted by Windows or macOS (safeStorage).
const crypto = require('crypto');
class Vault {
  constructor(box) {
    this.box = box; this.open = false; this.d = { salt: '', hash: '', list: [] };
    try { const s = box.load(); if (s) Object.assign(this.d, JSON.parse(s)); } catch { /* unreadable: start empty */ }
  }
  save() { this.box.save(JSON.stringify(this.d)); }
  mix(code, salt) { return crypto.pbkdf2Sync(code, Buffer.from(salt, 'hex'), 120000, 32, 'sha256'); }
  get hasCode() { return !!this.d.hash; }
  get size() { return this.d.list.length; }
  enter(code) { return this.open = /^\d{4}$/.test(code) && this.hasCode && crypto.timingSafeEqual(this.mix(code, this.d.salt), Buffer.from(this.d.hash, 'hex')); }
  setCode(code) {
    if (!/^\d{4}$/.test(code) || this.hasCode && !this.open) return false;
    const salt = crypto.randomBytes(16).toString('hex'); Object.assign(this.d, { salt, hash: this.mix(code, salt).toString('hex') }); this.save(); return this.open = true;
  }
  add(pw) { if (!this.hasCode || typeof pw !== 'string' || !pw || pw.length > 200) return false; if (this.d.list.includes(pw)) return true; if (this.size >= 50) return false; this.d.list.unshift(pw); this.save(); return true; }
  remove(i) { if (this.open && this.d.list[i] !== undefined) { this.d.list.splice(i, 1); this.save(); } }
  show(i) { return this.open ? this.d.list[i] || '' : ''; }
  all() { return this.open ? this.d.list.slice() : []; }
  worked(pw) { const i = this.d.list.indexOf(pw); if (i > 0) { this.d.list.splice(i, 1); this.d.list.unshift(pw); this.save(); } }
  wipe() { this.open = false; this.d = { salt: '', hash: '', list: [] }; this.save(); }
  lock() { this.open = false; }
}
module.exports = Vault;
