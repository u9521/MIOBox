#!/usr/bin/env node
/** Gate: ensure always-loaded `AGENTS.md` files stay within `CONTEXT_BASELINE` and allowed paths. */
import {
  CONTEXT_BASELINE,
  CONTEXT_CHAIN,
  LOCAL_OVERLAY,
} from './config.mjs'
import { countContextUnits, finish, isFile, readText, walk } from './_shared.mjs'

const rows = []
for (const relPath of CONTEXT_CHAIN) {
  if (!isFile(relPath)) continue
  rows.push({ relPath, units: countContextUnits(readText(relPath)) })
}

const total = rows.reduce((sum, row) => sum + row.units, 0)

for (const row of rows) {
  console.log(`  ${String(row.units).padStart(5)}  ${row.relPath}`)
}

// Personal overlay is printed for visibility but excluded from the team baseline.
const overlay = isFile(LOCAL_OVERLAY)
  ? countContextUnits(readText(LOCAL_OVERLAY))
  : null
if (overlay !== null) {
  console.log(`  ${String(overlay).padStart(5)}  ${LOCAL_OVERLAY}（个人覆写层，不计入团队基线）`)
}

const failures = []

// Disallow nested AGENTS.md files outside CONTEXT_CHAIN.
const allowed = new Set(CONTEXT_CHAIN)
for (const relPath of walk('.', (p) => p.split('/').at(-1) === 'AGENTS.md')) {
  if (!allowed.has(relPath)) {
    failures.push(
      `${relPath}: 不允许新增嵌套 AGENTS.md；局部规范放进 .agents/architecture/ 或 .agents/skills/`,
    )
  }
}

if (total > CONTEXT_BASELINE) {
  failures.push(
    `常驻链 ${total} units 超出基线 ${CONTEXT_BASELINE}（需削减 ${total - CONTEXT_BASELINE}）`,
  )
}

finish(
  'verify-context-cost',
  failures,
  `常驻链 ${rows.length} 个文件合计 ${total}/${CONTEXT_BASELINE} units`,
)
