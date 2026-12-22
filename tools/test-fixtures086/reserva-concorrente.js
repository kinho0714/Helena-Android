'use strict'
// Fixture 0.8.6-pre: processo filho que disputa store.reserve(id) apos barreira.
// Uso: node reserva-concorrente.js <home> <projeto> <perfil> <tarefa> <arquivo-go>
const fs = require('node:fs')
const {store} = require('../helena-bridge/private')
const [home, project, profile, task, go] = process.argv.slice(2)
const s = store(project, profile, home)
const timer = setInterval(() => {
  if (!fs.existsSync(go)) return
  clearInterval(timer)
  process.stdout.write(String(s.reserve(task)))
}, 1)
