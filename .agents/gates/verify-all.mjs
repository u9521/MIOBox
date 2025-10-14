#!/usr/bin/env node
/** Sequential runner for all `ENABLED_GATES` declared in `config.mjs`; stops on first failure. */
import { spawnSync } from 'node:child_process'
import { existsSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { ENABLED_GATES } from './config.mjs'

const here = dirname(fileURLToPath(import.meta.url))

if (ENABLED_GATES.length === 0) {
  console.error('✗ verify-all: ENABLED_GATES 为空，没有可运行的闸门')
  process.exit(1)
}

for (const gate of ENABLED_GATES) {
  const script = join(here, `${gate}.mjs`)
  if (!existsSync(script)) {
    console.error(`✗ verify-all: 启用了不存在的闸门 ${gate}`)
    process.exit(1)
  }
  const result = spawnSync(process.execPath, [script], { stdio: 'inherit' })
  if (result.status !== 0) process.exit(result.status ?? 1)
}

console.log(`✓ verify-all: ${ENABLED_GATES.length} 个闸门全部通过`)
