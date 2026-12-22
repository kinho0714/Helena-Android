'use strict';

const messages = Object.freeze({
  LOGIN_REQUIRED: 'O perfil escolhido precisa de login ChatGPT próprio no Termux.',
  NOT_INSTALLED: 'Codex CLI confiável não encontrado no Termux.',
  UNSUPPORTED: 'Não foi possível confirmar as restrições ou a compatibilidade do Codex.',
  LIMIT: 'O Codex informou limite de uso.',
  TIMEOUT: 'O prazo do Codex expirou.',
  CANCELLED: 'Operação Codex cancelada.',
  PROTOCOL: 'Resposta ou entrada Codex inválida ou incompleta.',
  BUSY: 'Já há uma operação Codex em andamento.',
  INTERNAL: 'Não foi possível concluir a operação Codex.'
});

function failure(code, uncertain = false) {
  const valid = Object.hasOwn(messages, code) ? code : 'INTERNAL';
  const error = new Error(messages[valid]);
  error.code = valid;
  error.uncertain = Boolean(uncertain);
  return error;
}

function sanitize(error, uncertain = false) {
  return failure(error?.code, uncertain || error?.uncertain === true);
}

// Classify only bounded process/structured-error diagnostics, never an agent's answer.
function classify(value, fallback = 'PROTOCOL') {
  const s = typeof value === 'string' ? value.slice(0, 65536) : '';
  if (/\b(?:429|usage_limit_reached|rate_limit_exceeded|insufficient_quota|rate_limit_reached)\b|(?:usage|rate|quota|credit)[ -]?(?:limit|exhausted)|limit (?:reached|exceeded)|out of credits/i.test(s)) return 'LIMIT';
  if (/\b(?:401|invalid_grant|unauthorized|authentication_required|token_expired)\b|not logged in|login required|authentication (?:failed|required)|refresh token (?:expired|invalid)|please (?:log|sign) in/i.test(s)) return 'LOGIN_REQUIRED';
  if (/unexpected argument|unknown (?:option|flag|feature)|unrecognized (?:option|flag|feature)|unsupported (?:argument|feature|sandbox)|sandbox (?:unavailable|not supported)|method not found/i.test(s)) return 'UNSUPPORTED';
  return fallback;
}

module.exports = { failure, sanitize, classify };
