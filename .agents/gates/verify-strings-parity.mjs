#!/usr/bin/env node
/** Gate: verify Android string resource keys match symmetrically between default (en) and zh-rCN. */
import { finish, isFile, readText } from './_shared.mjs'

const EN_PATH = 'app/src/main/res/values/strings.xml'
const ZH_PATH = 'app/src/main/res/values-zh-rCN/strings.xml'
const RESOURCE_TAG = /<(string|plurals|string-array)\b([^>]*)>/g
const NAME_ATTR = /\bname\s*=\s*(?:"([^"]+)"|'([^']+)')/
const NON_TRANSLATABLE_ATTR = /(?:^|\s)translatable\s*=\s*(?:"false"|'false')/

const failures = []

/** Strip XML comments while preserving newlines so reported line numbers stay exact. */
function stripXmlComments(text) {
  return text.replace(/<!--[\s\S]*?-->/g, (comment) =>
    comment.replace(/[^\n]/g, ' '),
  )
}

/** Extract translatable `<string>`, `<plurals>`, and `<string-array>` keys from an Android strings XML file. */
function extractKeys(relPath) {
  const keys = new Map()
  let skippedNonTranslatable = 0
  const cleaned = stripXmlComments(readText(relPath))
  for (const match of cleaned.matchAll(RESOURCE_TAG)) {
    const [, tag, attrs] = match
    const nameMatch = NAME_ATTR.exec(attrs)
    if (!nameMatch) continue
    if (NON_TRANSLATABLE_ATTR.test(attrs)) {
      skippedNonTranslatable += 1
      continue
    }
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
  return { keys, skippedNonTranslatable }
}

let enKeys = new Map()
let zhKeys = new Map()
let skippedNonTranslatable = 0

if (!isFile(EN_PATH)) failures.push(`${EN_PATH}: 默认语言资源文件不存在`)
if (!isFile(ZH_PATH)) failures.push(`${ZH_PATH}: 简体中文资源文件不存在`)

if (failures.length === 0) {
  const enResult = extractKeys(EN_PATH)
  const zhResult = extractKeys(ZH_PATH)
  enKeys = enResult.keys
  zhKeys = zhResult.keys
  skippedNonTranslatable =
    enResult.skippedNonTranslatable + zhResult.skippedNonTranslatable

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

const skippedSuffix =
  skippedNonTranslatable > 0
    ? `（已跳过 ${skippedNonTranslatable} 个 translatable="false" 资源键）`
    : ''

finish(
  'verify-strings-parity',
  failures,
  `en 与 zh-rCN 共 ${enKeys.size} 个可翻译资源键完全对等${skippedSuffix}`,
)
