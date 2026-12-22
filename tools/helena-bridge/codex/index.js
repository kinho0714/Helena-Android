'use strict';
const { createAdapter } = require('./adapter');
function createCodexAdapter(options) {
  const { profile, project } = options ?? {};
  return createAdapter({ profile, project });
}
module.exports = { createCodexAdapter };
