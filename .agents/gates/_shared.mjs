/**
 * Zero-dependency helpers shared by `.agents/gates/*.mjs` (Node stdlib only).
 */
import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs'
import { dirname, join, relative, resolve, sep } from 'node:path'
import { fileURLToPath } from 'node:url'
import { HUMAN_MAP, IGNORE_DIRS, LOCAL_OVERLAY } from './config.mjs'

/** Repository root, resolved from `.agents/gates/`. */
export const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..')

const SKIP_DIRS = new Set(IGNORE_DIRS)

export function toRel(absPath) {
  return relative(ROOT, absPath).split(sep).join('/')
}

export function toAbs(relPath) {
  return join(ROOT, relPath)
}

/** Recursively list sorted repository-relative file paths under `relDir`. */
export function walk(relDir, filter) {
  const out = []
  const visit = (absDir) => {
    let entries
    try {
      entries = readdirSync(absDir, { withFileTypes: true })
    } catch {
      return
    }
    for (const entry of entries.sort((a, b) => a.name.localeCompare(b.name))) {
      const abs = join(absDir, entry.name)
      if (entry.isDirectory() && (SKIP_DIRS.has(entry.name) || SKIP_DIRS.has('/' + toRel(abs)))) continue
      if (entry.isDirectory()) visit(abs)
      else if (!filter || filter(toRel(abs))) out.push(toRel(abs))
    }
  }
  visit(toAbs(relDir))
  return out
}

export function readText(relPath) {
  return readFileSync(toAbs(relPath), 'utf8')
}

export function isFile(relPath) {
  return existsSync(toAbs(relPath)) && statSync(toAbs(relPath)).isFile()
}

export function isDir(relPath) {
  return existsSync(toAbs(relPath)) && statSync(toAbs(relPath)).isDirectory()
}

export function lines(relPath) {
  return readText(relPath).split('\n')
}

/** CJK letters only (Han, Hiragana, Katakana, Hangul); punctuation is excluded from budgets. */
const CJK_LETTER = /[\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}\p{Script=Hangul}]/gu

/** Broad CJK presence test (letters or punctuation) used to classify inline code spans. */
const HAS_CJK = /[\u2E80-\u9FFF\uF900-\uFAFF\u3000-\u303F\uFF00-\uFFEF]/

/** Prose units for doc budgets: folds code atoms, bare paths and URLs; excludes CJK punctuation. */
export function measureProseUnits(text) {
  let prose = text.replace(/\r\n?/g, '\n')

  // 1. Strip machine metadata and non-prose blocks.
  prose = prose.replace(/^---\n[\s\S]*?\n---(?:\n|$)/, '\n')
  prose = prose.replace(/^[ \t]*(`{3,}|~{3,})[^\n]*\n[\s\S]*?^[ \t]*\1[ \t]*$/gm, '\n')
  prose = prose.replace(/<!--[\s\S]*?-->/g, '\n')
  // Drop structured metadata lines that precede the first level-2 heading.
  {
    const rows = prose.split('\n')
    let end = rows.findIndex((line) => /^##\s/.test(line))
    if (end === -1) end = rows.length
    const meta =
      /^(?:Status|Date|Scope|Covers|Supersedes|Superseded by|Tags|Related|Updated|Author|Owner)\s*:/
    for (let i = 0; i < end; i += 1) if (meta.test(rows[i])) rows[i] = ''
    prose = rows.join('\n')
  }

  // 2. Atomize inline code before links and HTML tags are touched.
  let code = 0
  prose = prose.replace(/(`+)([^\n]+?)\1/g, (_match, _ticks, content) => {
    if (!HAS_CJK.test(content)) {
      // Pure-ASCII technical atom: path, glob, signature, command or obfuscated name.
      code += Math.max(1, Math.ceil(content.length / 120))
      return ' '
    }
    // CJK path template (no whitespace, contains a slash): still a single technical atom.
    if (!/\s/.test(content) && content.includes('/')) {
      code += Math.max(1, Math.ceil(content.length / 120))
      return ' '
    }
    // Any other CJK backtick content is real prose: drop backticks and bill it normally.
    return content
  })

  // 3. Strip link URLs while keeping the visible label.
  prose = prose.replace(/\[([^\]]*)\]\([^)]*\)/g, '$1')

  // 4. Strip only real HTML tags (never placeholder/generic tokens or text between comparators).
  prose = prose.replace(/<\/?[a-zA-Z][a-zA-Z0-9-]*(?:\s+[^<>]*)?\/?>/g, ' ')

  // 5. Bare URLs are free; bare paths/globs fold to a single `path` unit.
  prose = prose.replace(/https?:\/\/\S+/g, ' ')
  let path = 0
  prose = prose.replace(
    /(?:[A-Za-z0-9_.@{}$*~,-]+\/)+[A-Za-z0-9_.@{}$*~,-]*/g,
    (match) => {
      const slashes = (match.match(/\//g) || []).length
      const hasExtension = /\.[A-Za-z0-9]+$/.test(match)
      if (slashes >= 2 || hasExtension) {
        path += 1
        return ' '
      }
      return match
    },
  )

  // 6. Drop ordered-list numbers; count CJK letters and Latin/digit words only.
  prose = prose.replace(/^[ \t]*\d+\.\s+/gm, '')
  const cjk = (prose.match(CJK_LETTER) || []).length
  const latin = (prose.replace(CJK_LETTER, ' ').match(/[A-Za-z0-9][A-Za-z0-9'’._/-]*/g) || [])
    .length

  return { total: cjk + latin + code + path, cjk, latin, code, path }
}

/** Prose unit total used by the documentation budget gate. */
export function countProseUnits(text) {
  return measureProseUnits(text).total
}

/** Always-loaded context units: raw token pressure without path folding (matches legacy `countUnits`). */
export function countContextUnits(text) {
  const prose = text
    .replace(/```[\s\S]*?```/g, ' ')
    .replace(/\[([^\]]*)\]\([^)]*\)/g, '$1')
    .replace(/<[^>]+>/g, ' ')
    .replace(/https?:\/\/\S+/g, ' ')
    .replace(/[`*_>#|]/g, ' ')
  const cjk = prose.match(
    /[\u2E80-\u9FFF\uF900-\uFAFF\uFF00-\uFFEF\u3000-\u303F]/g,
  )
  const latin = prose
    .replace(/[\u2E80-\u9FFF\uF900-\uFAFF\uFF00-\uFFEF\u3000-\u303F]/g, ' ')
    .match(/[A-Za-z0-9][A-Za-z0-9'’._/-]*/g)
  return (cjk?.length ?? 0) + (latin?.length ?? 0)
}

/** Legacy alias kept for compatibility; identical to `countContextUnits`. */
export const countUnits = countContextUnits

/** Candidate GitHub-style heading anchors (strict and loose CJK/punctuation variants). */
export function headingAnchors(heading) {
  const plain = heading
    .replace(/`([^`]*)`/g, '$1')
    .replace(/\*\*([^*]*)\*\*/g, '$1')
    .replace(/\*([^*]*)\*/g, '$1')
    .replace(/\[([^\]]*)\]\([^)]*\)/g, '$1')
    .trim()
    .toLowerCase()
  const strict = plain.replace(/[^\p{L}\p{N} -]/gu, '').replace(/ /g, '-')
  const loose = plain.replace(/\s+/g, '-')
  return [
    ...new Set([
      strict,
      loose,
      encodeURIComponent(strict),
      encodeURIComponent(loose),
    ]),
  ]
}

/** Expand a repository-relative `Covers:` path or glob pattern to matching paths. */
export function globMatches(pattern) {
  const normalized = pattern.replace(/\/+$/, '').replace(/\/\*\*$/, '')
  const segments = normalized.split('/').filter(Boolean)
  const hasWildcard = segments.some((segment) => segment.includes('*'))

  if (!hasWildcard) {
    return isFile(normalized) || isDir(normalized) ? [normalized] : []
  }

  const matcher = new RegExp(
    `^${segments
      .map((segment) =>
        segment === '**'
          ? '.*'
          : segment.replace(/[.+^${}()|[\]\\]/g, '\\$&').replace(/\*/g, '[^/]*'),
      )
      .join('/')}(?:/.*)?$`,
  )

  const hits = []
  // Walk from the first literal segment to keep the scan bounded.
  const root = segments.findIndex((segment) => segment.includes('*'))
  const scanRoot = segments.slice(0, root).join('/') || '.'
  const candidates = walk(scanRoot, () => true)
  for (const candidate of candidates) {
    if (matcher.test(candidate)) hits.push(candidate)
  }
  // A pattern may name a directory rather than a file.
  if (!hits.length && isDir(normalized)) hits.push(normalized)
  return hits
}

/** Markdown headings of a document, in order, with their line numbers. */
export function headings(relPath) {
  const found = []
  const content = readText(relPath)
  content.split('\n').forEach((line, index) => {
    const match = /^(#{1,6})\s+(.*?)\s*$/.exec(line)
    if (match)
      found.push({ level: match[1].length, text: match[2], line: index + 1 })
  })
  return found
}

export const PRESET_TEMPLATE_DIR = '.agents/preset/templates/'

/** Markdown files governed by link and symbol gates (excluding templates and untracked local overlay). */
export function governedMarkdown() {
  const fixed = ['AGENTS.md', 'README.md', 'README.zh.md'].filter(isFile)
  const notes = walk('.agents', (p) => p.endsWith('.md'))
  const docs = HUMAN_MAP !== null && isFile(HUMAN_MAP) ? [HUMAN_MAP] : []
  return [...new Set([...fixed, ...notes, ...docs])]
    .filter((relPath) => !relPath.startsWith(PRESET_TEMPLATE_DIR))
    .filter((relPath) => relPath !== LOCAL_OVERLAY)
    .sort()
}

/** Print the gate outcome and set a non-zero exit code on failure. */
export function finish(gate, failures, summary) {
  if (failures.length === 0) {
    console.log(`✓ ${gate}: ${summary}`)
    return
  }
  console.error(`✗ ${gate}: ${failures.length} 处违规`)
  for (const failure of failures) console.error(`  - ${failure}`)
  process.exitCode = 1
}
