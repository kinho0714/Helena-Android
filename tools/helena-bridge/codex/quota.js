'use strict';
const { object, JsonLines } = require('./jsonl');
const { failure, classify } = require('./errors');

function unknown() { return { cota: 'desconhecida' }; }
function windowOf(value) {
  if (!object(value) || typeof value.usedPercent !== 'number' || !Number.isFinite(value.usedPercent) ||
      value.usedPercent < 0 || value.usedPercent > 100) return null;
  let reset;
  if (value.resetsAt != null) {
    if (!Number.isSafeInteger(value.resetsAt) || value.resetsAt <= 0 || value.resetsAt > 253402300799) return null;
    reset = new Date(value.resetsAt * 1000).toISOString();
  }
  if (value.windowDurationMins != null && (!Number.isFinite(value.windowDurationMins) || value.windowDurationMins <= 0)) return null;
  return { used: value.usedPercent, reset };
}

function quotaOf(result) {
  if (!object(result)) return unknown();
  let bucket = result.rateLimits;
  if (result.rateLimitsByLimitId != null) {
    const buckets = result.rateLimitsByLimitId;
    if (!object(buckets)) return unknown();
    const ids = Object.keys(buckets);
    // We do not know which additional metered model bucket will be used by a future run.
    if (ids.length !== 1 || ids[0] !== 'codex' || !object(buckets.codex)) return unknown();
    bucket = buckets.codex;
    if (result.rateLimits != null) {
      // The legacy and mapped snapshots describe the same bucket. Reject
      // contradictory public results rather than claiming a limit or availability.
      if (JSON.stringify(quotaBucket(result.rateLimits)) !== JSON.stringify(quotaBucket(bucket))) return unknown();
    }
  }
  return quotaBucket(bucket);
}

function quotaBucket(bucket) {
  if (!object(bucket) || (bucket.limitId != null && bucket.limitId !== 'codex')) return unknown();
  // An explicitly server-classified reached limit is authoritative, but a generic
  // window percentage is not necessarily the corresponding quota (credits etc.).
  const reached = bucket.rateLimitReachedType;
  if (typeof reached === 'string' && reached.trim()) return { cota: 'limite' };
  if (reached != null) return unknown();
  if (bucket.credits != null) {
    const credits = bucket.credits;
    // Paid/remaining credits or unlimited usage can change what a full window means.
    if (!object(credits) || credits.hasCredits !== false || credits.unlimited !== false) return unknown();
  }
  const windows = [];
  for (const item of [bucket.primary, bucket.secondary]) {
    if (item == null) continue;
    const w = windowOf(item);
    if (!w) return unknown();
    windows.push(w);
  }
  if (!windows.length) return unknown();
  const used = Math.max(...windows.map(w => w.used));
  const highest = windows.filter(w => w.used === used);
  const resultFields = { cota: used >= 100 ? 'limite' : 'disponivel', usadoPercentual: used };
  // An exact tie with different reset times has no unique single window to expose.
  if (highest.every(w => w.reset === highest[0].reset) && highest[0].reset) resultFields.reinicioEm = highest[0].reset;
  return resultFields;
}

function verifiedConfig(config, disables) {
  if (!object(config) ||
      config.cli_auth_credentials_store !== 'file' ||
      config.model_provider !== 'openai' ||
      config.approval_policy !== 'never' ||
      config.sandbox_mode !== 'read-only' ||
      config.web_search !== 'disabled' ||
      !object(config.features) || !disables.every(name => config.features[name] === false)) return false;
  if (!object(config.mcp_servers) || Object.keys(config.mcp_servers).length !== 0) return false;
  if (config.plugins != null && (!object(config.plugins) || Object.keys(config.plugins).length !== 0)) return false;
  return true;
}

class AccountRpc {
  constructor(disables) {
    this.disables = disables;
    this.expected = 1;
    this.done = false;
    this.value = undefined;
    this.api = null;
    this.reader = new JsonLines(record => this.record(record), {
      maxBytes: 1024 * 1024, maxLine: 384 * 1024, maxRecords: 1000
    });
  }
  send(id, method, params) {
    const msg = { id, method };
    if (params !== undefined) msg.params = params;
    this.api.send(JSON.stringify(msg) + '\n');
  }
  begin(api) {
    this.api = api;
    this.send(1, 'initialize', { clientInfo: { name: 'lacreme_helena_bridge', title: 'laCreme Helena Bridge', version: '0.8.3' } });
  }
  record(msg) {
    if (msg.method !== undefined) {
      // Only notifications are tolerated. Do not respond to approval, token or tool requests.
      if (typeof msg.method !== 'string' || Object.hasOwn(msg, 'id')) throw failure('UNSUPPORTED');
      return;
    }
    if (this.done || msg.id !== this.expected || (msg.jsonrpc !== undefined && msg.jsonrpc !== '2.0')) throw failure('PROTOCOL');
    if (Object.hasOwn(msg, 'error')) {
      if (msg.error?.code === -32601 || msg.error?.code === -32602) throw failure('UNSUPPORTED');
      throw failure(classify(String(msg.error?.message ?? ''), 'PROTOCOL'));
    }
    if (!object(msg.result)) throw failure('PROTOCOL');
    switch (this.expected) {
      case 1:
        if (typeof msg.result.userAgent !== 'string' || !msg.result.userAgent) throw failure('UNSUPPORTED');
        this.api.send(JSON.stringify({ method: 'initialized' }) + '\n');
        this.expected = 2;
        this.send(2, 'config/read', { includeLayers: false });
        return;
      case 2:
        if (!verifiedConfig(msg.result.config, this.disables)) throw failure('UNSUPPORTED');
        this.expected = 3;
        this.send(3, 'account/read', { refreshToken: false });
        return;
      case 3:
        if (msg.result.account?.type !== 'chatgpt') throw failure('LOGIN_REQUIRED');
        this.expected = 4;
        this.send(4, 'account/rateLimits/read');
        return;
      case 4:
        this.value = quotaOf(msg.result);
        this.done = true;
        this.api.finish();
        return;
      default: throw failure('PROTOCOL');
    }
  }
  push(chunk) { this.reader.write(chunk); }
  finish() { this.reader.end(); if (!this.done) throw failure('PROTOCOL'); }
}
module.exports = { quotaOf, AccountRpc };
