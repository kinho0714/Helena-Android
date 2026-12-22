'use strict'
// Fixture R2: processo filho que disputa store.claim(id,hash) apos barreira.
// Uso: node retomada-concorrente.js <home> <projeto> <perfil> <tarefa> <hash> <arquivo-go>
const fs = require('node:fs')
const {store} = require('../helena-bridge/private')
const [home, project, profile, task, hash, go] = process.argv.slice(2)
const s = store(project, profile, home)
const timer = setInterval(() => {
  if (!fs.existsSync(go)) return
  clearInterval(timer)
  process.stdout.write(String(s.claim(task, hash)))
}, 1)
