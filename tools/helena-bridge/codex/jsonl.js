'use strict';
const { TextDecoder } = require('node:util');
const { failure, classify } = require('./errors');

function object(value) { return value !== null && typeof value === 'object' && !Array.isArray(value); }

// A streaming decoder: split UTF-8 codepoints and lines may arrive in arbitrary chunks.
class JsonLines {
  constructor(onRecord, { maxBytes = 4 * 1024 * 1024, maxLine = 512 * 1024, maxRecords = 12000 } = {}) {
    this.decoder = new TextDecoder('utf-8', { fatal: true });
    this.onRecord = onRecord;
    this.maxBytes = maxBytes;
    this.maxLine = maxLine;
    this.maxRecords = maxRecords;
    this.bytes = 0;
    this.records = 0;
    this.pending = '';
  }
  write(chunk) {
    const buf = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
    this.bytes += buf.length;
    if (this.bytes > this.maxBytes) throw failure('PROTOCOL');
    let decoded;
    try { decoded = this.decoder.decode(buf, { stream: true }); } catch { throw failure('PROTOCOL'); }
    this.consume(decoded);
  }
  consume(text) {
    this.pending += text;
    let pos;
    while ((pos = this.pending.indexOf('\n')) >= 0) {
      const line = this.pending.slice(0, pos);
      this.pending = this.pending.slice(pos + 1);
      this.line(line);
    }
    if (Buffer.byteLength(this.pending) > this.maxLine) throw failure('PROTOCOL');
  }
  line(line) {
    if (!line.trim()) return;
    if (Buffer.byteLength(line) > this.maxLine || ++this.records > this.maxRecords) throw failure('PROTOCOL');
    let parsed;
    try { parsed = JSON.parse(line); } catch { throw failure('PROTOCOL'); }
    if (!object(parsed)) throw failure('PROTOCOL');
    this.onRecord(parsed);
  }
  end() {
    let tail;
    try { tail = this.decoder.decode(); } catch { throw failure('PROTOCOL'); }
    this.consume(tail);
    if (this.pending.trim()) this.line(this.pending); // last line may be EOF-terminated
    this.pending = '';
  }
}

// Avoid obvious credential dumps. This is not a comprehensive DLP system.
function credentialLike(text) {
  return /-----BEGIN (?:[A-Z ]+ )?PRIVATE KEY-----|\b(?:sk-(?:proj-|svcacct-)?[A-Za-z0-9_-]{16,}|gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{8,})\b|\bBearer\s+[A-Za-z0-9._~+/-]{12,}|["']?(?:access_token|refresh_token|id_token|api_key|client_secret|OPENAI_API_KEY)["']?\s*[:=]\s*["']?[^\s"',;}]{8,}/i.test(text);
}
function diagnostic(event) {
  const e = event?.error ?? event;
  return [e?.code, e?.message, e?.type, e?.codex_error_info, e?.codexErrorInfo]
    .map(x => typeof x === 'string' ? x : object(x) ? JSON.stringify(x) : '').join(' ').slice(0, 65536);
}
function usageOf(usage) {
  if (!object(usage)) return undefined;
  const { input_tokens: inputTokens, output_tokens: outputTokens } = usage;
  if (Number.isSafeInteger(inputTokens) && inputTokens >= 0 &&
      Number.isSafeInteger(outputTokens) && outputTokens >= 0) return { inputTokens, outputTokens };
  return undefined;
}

class ExecEvents {
  constructor() {
    this.started = false;
    this.thread = false;
    this.completed = false;
    this.candidate = undefined;
    this.usage = undefined;
    this.reader = new JsonLines(e => this.record(e));
  }
  record(e) {
    // Fail even if a later event claims completion.
    if (e.type === 'turn.failed' || e.type === 'error') throw failure(classify(diagnostic(e)));
    if (this.completed) throw failure('PROTOCOL');
    // R4: only the exact pre-turn notice, once. No answer or completion inferred.
    if (this.thread && !this.started && !this.hostNotice && e.type === 'item.completed' &&
        e.item?.type === 'error' && e.item.message === "Code Mode is unavailable because code-mode host is disabled. Code mode will fail closed; enable `features.code_mode_host` and install `codex-code-mode-host`.") {
      this.hostNotice = true;
      return;
    }
    switch (e.type) {
      case 'thread.started':
        if (this.thread || this.started || typeof e.thread_id !== 'string' || !e.thread_id) throw failure('PROTOCOL');
        this.thread = true;
        return;
      case 'turn.started':
        if (!this.thread || this.started) throw failure('PROTOCOL');
        this.started = true;
        return;
      case 'item.started':
      case 'item.updated':
      case 'item.completed': {
        if (!this.started || !object(e.item) || typeof e.item.id !== 'string') throw failure('PROTOCOL');
        const item = e.item;
        // No tools of any type. Detection is a last-resort protocol guard, not a sandbox.
        if (!['agent_message', 'reasoning'].includes(item.type)) throw failure('UNSUPPORTED');
        if (item.type === 'reasoning' || e.type !== 'item.completed') return;
        if (item.phase === 'commentary' || item.phase === 'analysis') return;
        if (item.phase != null && !['final_answer', 'final'].includes(item.phase)) throw failure('PROTOCOL');
        if (typeof item.text !== 'string') throw failure('PROTOCOL');
        if (Buffer.byteLength(item.text) > 64 * 1024) throw failure('PROTOCOL');
        this.candidate = item.text;
        return;
      }
      case 'turn.completed':
        if (!this.started || typeof this.candidate !== 'string' || !this.candidate.trim()) throw failure('PROTOCOL');
        this.completed = true;
        this.usage = usageOf(e.usage);
        return;
      case 'warning':
        // Warnings are never an answer.
        return;
      default:
        throw failure('PROTOCOL');
    }
  }
  push(chunk) { this.reader.write(chunk); }
  finish() { this.reader.end(); }
  result() {
    if (!this.completed || !this.candidate?.trim() || credentialLike(this.candidate)) throw failure('PROTOCOL');
    return this.usage ? { text: this.candidate, usage: this.usage } : { text: this.candidate };
  }
}
module.exports = { JsonLines, ExecEvents, object, credentialLike };
