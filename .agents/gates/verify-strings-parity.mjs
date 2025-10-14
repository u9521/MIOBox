#!/usr/bin/env node
/** Gate: verify Android string resource keys match symmetrically between default (en) and zh-rCN. */
import { finish, isFile, readText } from './_shared.mjs'

const EN_PATH = 'app/src/main/res/values/strings.xml'
const ZH_PATH = 'app/src/main/res/values-zh-rCN/strings.xml'
const RESOURCE_TAG = /<(string|plurals|string-array)\b([^>]*)>/g
const NAME_ATTR = /\bname\s*=\s*(?:"([^"]+)"|'([^']+)')/

const failures = []

/** Strip XML comments while preserving newlines so reported line numbers stay exact. */
function stripXmlComments(text) {
  return text.replace(/<!--[\s\S]*?-->/g, (comment) =>
    comment.replace(/[^\n]/g, ' '),
  )
}

/** Extract `<string>`, `<plurals>`, and `<string-array>` keys from an Android strings XML file. */
function extractKeys(relPath) {
  const keys = new Map()
  const cleaned = stripXmlComments(readText(relPath))
  for (const match of cleaned.matchAll(RESOURCE_TAG)) {
    const [, tag, attrs] = match
    const nameMatch = NAME_ATTR.exec(attrs)
    if (!nameMatch) continue
    const name = nameMatch[1] ?? nameMatch[2]
    const line = cleaned.slice(0, match.index).split('\n').length
    const compositeKey = `${tag}:${name}`
    const existing = keys.get(compositeKey)
    if (existing !== undefined) {
      failures.push(
        `${relPath}:${line} — 重复资源键 <${tag} name="${name}">（首次出现于第 ${existing.line} 行）`,
      )
    } else {
      keys.set(compositeKey, { tag, name, line })
    }
  }
  return keys
}

let enKeys = new Map()
let zhKeys = new Map()

if (!isFile(EN_PATH)) failures.push(`${EN_PATH}: 默认语言资源文件不存在`)
if (!isFile(ZH_PATH)) failures.push(`${ZH_PATH}: 简体中文资源文件不存在`)

if (failures.length === 0) {
  enKeys = extractKeys(EN_PATH)
  zhKeys = extractKeys(ZH_PATH)

  for (const [key, { tag, name }] of enKeys) {
    if (!zhKeys.has(key)) {
      failures.push(
        `${ZH_PATH}: 缺少 ${EN_PATH} 中存在的资源键 <${tag} name="${name}">`,
      )
    }
  }

  for (const [key, { tag, name }] of zhKeys) {
    if (!enKeys.has(key)) {
      failures.push(
        `${EN_PATH}: 缺少 ${ZH_PATH} 中存在的资源键 <${tag} name="${name}">`,
      )
    }
  }
}

finish(
  'verify-strings-parity',
  failures,
  `en 与 zh-rCN 共 ${enKeys.size} 个资源键完全对等`,
)
