#!/usr/bin/env node
/**
 * CLI: print unit counts for files/dirs. Default prose units; `--detail` adds a breakdown,
 * and `--context` switches to the always-loaded context measure.
 */
import {
  countContextUnits,
  countProseUnits,
  isFile,
  measureProseUnits,
  readText,
  walk,
} from './_shared.mjs'

const argv = process.argv.slice(2)
let detail = false
let context = false
const targets = []
for (const arg of argv) {
  if (arg === '--detail' || arg === '-d') detail = true
  else if (arg === '--context' || arg === '-c') context = true
  else targets.push(arg)
}

if (targets.length === 0) {
  console.error('用法: node .agents/gates/measure.mjs [--detail] [--context] <path> [<path>...]')
  process.exit(2)
}

const measure = (relPath) => {
  const text = readText(relPath)
  if (context) return String(countContextUnits(text)).padStart(5)
  if (detail) {
    const { total, cjk, latin, code, path } = measureProseUnits(text)
    return `${String(total).padStart(5)}  (cjk=${cjk} latin=${latin} code=${code} path=${path})`
  }
  return String(countProseUnits(text)).padStart(5)
}

for (const target of targets) {
  if (isFile(target)) {
    console.log(`${measure(target)}  ${target}`)
    continue
  }
  for (const relPath of walk(target, (p) => p.endsWith('.md'))) {
    console.log(`${measure(relPath)}  ${relPath}`)
  }
}
