#!/usr/bin/env node
/** Gate: enforce the five-layer acyclic package graph, Layer 5 state/entry funnel, and :config/:hook module boundaries. */
import { finish, lines, readText, walk } from './_shared.mjs'

/**
 * Every variant source root is scanned, not just `main`: a debug-only screen is still project code
 * and must obey the same layer graph, or the debug source set becomes an ungoverned back door.
 */
const SOURCE_SETS = ['main', 'debug', 'release']
const SOURCE_ROOT = 'app/src/main/java/u9521/mioBox'

/** Line-anchored, so `// import ...` and ` * import ...` comment lines never match. */
const IMPORT = /^\s*import\s+([A-Za-z0-9_.*]+)/

/** `ui/BreezeApp.kt` / `ui/BreezeShell.kt` own the composition root; lower layers never import it. */
const UI_ROOT = /^dev\.breeze\.example\.ui\.[A-Za-z0-9_*]+$/
const MATERIAL3 = /^androidx\.compose\.material3(?:\.|$)/
const COMPOSE = /^androidx\.compose\./

/** `test` receives the imported FQN; `reason` is the Chinese violation cause. */
const banPackage = (pkg, reason) => ({
  test: (fqn) => fqn === pkg || fqn.startsWith(`${pkg}.`),
  reason,
})

const banPattern = (pattern, reason) => ({
  test: (fqn) => pattern.test(fqn),
  reason,
})

const UI_ROOT_BAN = banPattern(UI_ROOT, '下层禁止依赖 ui 根包组合根')

/** Layer 0 (`config/` + `foundation/`): model and system probes; may hold Compose state types
 * but never UI, routing or pages. */
const FOUNDATION_BANS = [
  banPackage('u9521.mioBox.ui.component', 'Layer 0 禁止依赖组件层'),
  banPackage('u9521.mioBox.ui.nav', 'Layer 0 禁止依赖导航层'),
  banPackage('u9521.mioBox.ui.animation', 'Layer 0 禁止依赖转场层'),
  banPackage('u9521.mioBox.ui.screen', 'Layer 0 禁止依赖页面层'),
  banPackage('u9521.mioBox.ui.theme', 'Layer 0 禁止依赖主题层'),
  banPackage('u9521.mioBox.ui.icons', 'Layer 0 禁止依赖图标层'),
  UI_ROOT_BAN,
]

/** Layer 1 (`data/`): appearance settings only, so no UI types and no Compose. */
const DATA_BANS = [
  banPackage('u9521.mioBox.ui', 'Layer 1 (data) 禁止依赖 UI 层'),
  banPackage('u9521.mioBox.config', 'Layer 1 (data) 禁止依赖模块配置层'),
  banPackage('u9521.mioBox.foundation', 'Layer 1 (data) 禁止依赖系统探测层'),
  banPattern(COMPOSE, 'Layer 1 (data) 禁止依赖 Compose'),
]

/** Layer 2 (`ui/theme|icons|util/`): may only reach Layer 1 and its own group. */
const SHARED_BANS = [
  banPackage('u9521.mioBox.ui.component', 'Layer 2 禁止依赖 Layer 3 组件层'),
  banPackage('u9521.mioBox.ui.nav', 'Layer 2 禁止依赖 Layer 4 导航层'),
  banPackage('u9521.mioBox.ui.animation', 'Layer 2 禁止依赖 Layer 4 转场层'),
  banPackage('u9521.mioBox.ui.screen', 'Layer 2 禁止依赖 Layer 5 页面层'),
  UI_ROOT_BAN,
]

/** Layer 3 (`ui/component/`): component library never reaches data, routing or pages. */
const COMPONENT_BANS = [
  banPackage('u9521.mioBox.data', 'Layer 3 组件层禁止依赖 Layer 1 数据层'),
  banPackage('u9521.mioBox.config', 'Layer 3 组件层禁止依赖模块配置层'),
  banPackage('u9521.mioBox.foundation', 'Layer 3 组件层禁止依赖系统探测层'),
  banPackage('u9521.mioBox.ui.config', 'Layer 3 组件层禁止依赖业务配置 UI'),
  banPackage('u9521.mioBox.ui.nav', 'Layer 3 禁止依赖 Layer 4 导航层'),
  banPackage('u9521.mioBox.ui.animation', 'Layer 3 禁止依赖 Layer 4 转场层'),
  banPackage('u9521.mioBox.ui.screen', 'Layer 3 禁止依赖 Layer 5 页面层'),
  UI_ROOT_BAN,
]

/** `common/` is the skin-agnostic base, so it must not reach the Breeze design system. */
const COMMON_BANS = [
  banPackage(
    'u9521.mioBox.ui.component.breeze',
    'ui/component/common 禁止依赖同层的 breeze 皮肤组件',
  ),
  ...COMPONENT_BANS,
]

/** Layer 4 (`ui/nav|animation/`): routing must not know page implementations. */
const NAV_BANS = [
  banPackage('u9521.mioBox.ui.screen', 'Layer 4 禁止依赖 Layer 5 页面层'),
  UI_ROOT_BAN,
]

/** Layer 5 state/entry files: business logic stays free of the component library and Material3. */
const STATE_ENTRY_BANS = [
  banPackage(
    'u9521.mioBox.ui.component',
    '*ViewModel/*UiState/*Entry 禁止依赖 Layer 3 组件层',
  ),
  banPattern(MATERIAL3, '*ViewModel/*UiState/*Entry 禁止依赖 Material3'),
]

/** A component file lives in exactly one of the two Layer 3 groups. */
const COMPONENT_GROUPED = /^ui\/component\/(?:common|breeze)\//

/** :config must remain a pure shared config and deobfuscation model without UI or :hook dependencies. */
const CONFIG_BANS = [
  banPackage('androidx.compose', ':config 禁止依赖 Compose'),
  banPackage('android.view', ':config 禁止依赖 android.view'),
  banPackage('android.widget', ':config 禁止依赖 android.widget'),
  banPackage('u9521.mioBox.ui', ':config 禁止依赖 :app UI 层'),
  banPackage('u9521.mioBox.hook', ':config 禁止依赖 :hook 模块'),
]

/** :hook may only use DexKit pure-JVM wrappers (org.luckypray.dexkit.wrap.*) and never UI/Compose. */
const HOOK_IMPORT_BANS = [
  banPackage('androidx.compose', ':hook 禁止依赖 Compose'),
  banPackage('u9521.mioBox.ui', ':hook 禁止依赖 :app UI 层'),
  banPattern(
    /^org\.luckypray\.dexkit\.(?!wrap(?:\.|$))/,
    ':hook 禁止引入原生 DexKit（仅允许 org.luckypray.dexkit.wrap.*）',
  ),
]

const LOAD_DEXKIT_NATIVE = /(?:\bSystem\s*\.\s*)?\bloadLibrary\s*\(\s*"dexkit"\s*\)/
const DEXKIT_BRIDGE_USE = /\bDexKitBridge\b/

/** Strip Kotlin line and block comments while preserving newlines for 1-based line reporting. */
function stripKotlinComments(text) {
  let out = ''
  let i = 0
  let inBlock = false
  let inString = false
  let inRawString = false
  while (i < text.length) {
    if (inBlock) {
      if (text[i] === '*' && text[i + 1] === '/') {
        inBlock = false
        out += '  '
        i += 2
      } else {
        out += text[i] === '\n' ? '\n' : ' '
        i += 1
      }
      continue
    }
    if (inRawString) {
      if (text.startsWith('"""', i)) {
        inRawString = false
        out += '"""'
        i += 3
      } else {
        out += text[i]
        i += 1
      }
      continue
    }
    if (inString) {
      if (text[i] === '\\' && i + 1 < text.length) {
        out += text[i] + text[i + 1]
        i += 2
        continue
      }
      if (text[i] === '"') inString = false
      out += text[i]
      i += 1
      continue
    }
    if (text.startsWith('"""', i)) {
      inRawString = true
      out += '"""'
      i += 3
      continue
    }
    if (text[i] === '"') {
      inString = true
      out += '"'
      i += 1
      continue
    }
    if (text[i] === '/' && text[i + 1] === '*') {
      inBlock = true
      out += '  '
      i += 2
      continue
    }
    if (text[i] === '/' && text[i + 1] === '/') {
      while (i < text.length && text[i] !== '\n') {
        out += ' '
        i += 1
      }
      continue
    }
    out += text[i]
    i += 1
  }
  return out
}

const failures = []
let appScanned = 0
let configScanned = 0
let hookScanned = 0

const sources = SOURCE_SETS.flatMap((set) =>
  walk(`app/src/${set}/java/u9521/mioBox`, (p) => p.endsWith('.kt')),
)

for (const relPath of sources) {
  appScanned += 1
  const underSource = relPath.slice(SOURCE_ROOT.length + 1)
  const basename = underSource.split('/').at(-1)

  let bans = []
  if (/^(?:config|foundation)\//.test(underSource)) {
    bans = FOUNDATION_BANS
  } else if (underSource.startsWith('data/')) {
    bans = DATA_BANS
  } else if (/^ui\/(?:theme|icons|util)\//.test(underSource)) {
    bans = SHARED_BANS
  } else if (underSource.startsWith('ui/component/')) {
    if (!COMPONENT_GROUPED.test(underSource)) {
      failures.push(
        `${relPath}: 组件文件必须落在 ui/component/common/ 或 ui/component/breeze/ 下`,
      )
    }
    bans = underSource.startsWith('ui/component/common/')
      ? COMMON_BANS
      : COMPONENT_BANS
  } else if (/^ui\/(?:nav|animation)\//.test(underSource)) {
    bans = NAV_BANS
  } else if (
    underSource.startsWith('ui/screen/') &&
    /(?:ViewModel|UiState|Entry)\.kt$/.test(basename)
  ) {
    bans = STATE_ENTRY_BANS
  }

  if (bans.length === 0) continue

  lines(relPath).forEach((line, index) => {
    const match = IMPORT.exec(line)
    if (!match) return
    const ban = bans.find((candidate) => candidate.test(match[1]))
    if (ban) failures.push(`${relPath}:${index + 1} — ${ban.reason}: ${match[1]}`)
  })
}

for (const relPath of walk('config/src', (p) => p.endsWith('.kt'))) {
  configScanned += 1
  stripKotlinComments(readText(relPath))
    .split('\n')
    .forEach((line, index) => {
      const match = IMPORT.exec(line)
      if (!match) return
      const ban = CONFIG_BANS.find((candidate) => candidate.test(match[1]))
      if (ban) failures.push(`${relPath}:${index + 1} — ${ban.reason}: ${match[1]}`)
    })
}

for (const relPath of walk('hook/src', (p) => p.endsWith('.kt'))) {
  hookScanned += 1
  stripKotlinComments(readText(relPath))
    .split('\n')
    .forEach((line, index) => {
      const match = IMPORT.exec(line)
      let importBanned = false
      if (match) {
        const ban = HOOK_IMPORT_BANS.find((candidate) => candidate.test(match[1]))
        if (ban) {
          failures.push(`${relPath}:${index + 1} — ${ban.reason}: ${match[1]}`)
          importBanned = true
        }
      }
      if (LOAD_DEXKIT_NATIVE.test(line)) {
        failures.push(
          `${relPath}:${index + 1} — :hook 禁止加载原生库 System.loadLibrary("dexkit")`,
        )
      }
      if (!importBanned && DEXKIT_BRIDGE_USE.test(line)) {
        failures.push(
          `${relPath}:${index + 1} — :hook 禁止使用 DexKitBridge（仅允许 org.luckypray.dexkit.wrap.DexClass/DexMethod/DexField）`,
        )
      }
    })
}

const totalScanned = appScanned + configScanned + hookScanned
finish(
  'verify-arch-layers',
  failures,
  `${totalScanned} 个 Kotlin 文件（:app ${appScanned} / :config ${configScanned} / :hook ${hookScanned}）的五层单向依赖与跨模块边界合规`,
)