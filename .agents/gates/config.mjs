// Repository-specific configuration and budgets for the agent gates.

// Framework-owned paths; project files must not reference them (`verify-detachable`).
export const MANAGED_PATHS = ['AGENTS.md', '.agents/']

// Module architecture docs directory.
export const ARCHITECTURE_DIR = '.agents/architecture'

// Documentation language: 'zh' | 'en' | 'both'.
export const DOC_LANG = 'zh'

// Agent Note lifecycle: 'four-state' | 'two-state' | 'disabled'.
export const NOTE_MODE = 'two-state'

// Separation mode: 'stealth' | 'team'.
export const SEPARATION = 'team'

// Optional CI config (`{ platform, path }`) or `null` when run locally only.
export const CI = { platform: 'github', path: '.github/workflows/build.yml' }

// Project files allowed to reference managed paths (with existence guards).
export const FRAMEWORK_AWARE_FILES = []

// Packaging manifest check command, or `null` for non-tarball projects (APK).
export const PACK_CHECK = null

// Active gates executed by `verify-all.mjs`.
export const ENABLED_GATES = [
  'verify-agent-note-format',
  'verify-agent-skills',
  'verify-arch-layers',
  'verify-context-cost',
  'verify-detachable',
  'verify-doc-budgets',
  'verify-human-docs',
  'verify-md-links',
  'verify-scaffold',
  'verify-strings-parity',
]

// Directories skipped by repository walks (tracked device-extract/*.md remain checked by verify-detachable via git ls-files).
export const IGNORE_DIRS = [
  'node_modules',
  '.git',
  'build',
  '.gradle',
  '.kotlin',
  '.idea',
  '.cxx',
  'captures',
  'dist',
  '.pnpm-store',
  '.venv',
  '__pycache__',
  'target',
  'vendor',
  '.next',
  '/device-extract',
]

// Documentation budgets in prose units: CJK letters + Latin/digit words, with inline-code atoms,
// bare paths/globs and CJK punctuation handled by `measureProseUnits`. Upper bounds are unchanged.
export const FILE_BUDGETS = [
  { path: 'AGENTS.md', limit: 820 },
  { path: '.agents/README.md', limit: 460 },
  { path: '.agents/notes/README.md', limit: 1000 },
]

export const ARCHITECTURE_BUDGET = 840
export const NOTE_BUDGET = 1200
export const SKILL_BUDGET = 900
export const PRESET_SKILL_BUDGET = 1600
export const LOCAL_BUDGET = 250
export const WARN_RATIO = 0.9

// Always-loaded chain.
export const CONTEXT_CHAIN = [
  'AGENTS.md',
  '.agents/AGENTS.md',
  '.agents/notes/AGENTS.md',
  '.agents/notes/implemented/AGENTS.md',
  '.agents/skills/AGENTS.md',
  '.agents/architecture/AGENTS.md',
]

export const LOCAL_OVERLAY = 'AGENTS.local.md'
// Always-loaded chain baseline in context units: raw token pressure with no path folding.
export const CONTEXT_BASELINE = 820

// Root structure.
export const ROOT_SECTIONS = [
  '项目定位',
  '目录导航',
  '命令矩阵',
  '参考入口',
  '三条纪律',
]

export const NAV_SECTION = '目录导航'
export const HUMAN_MAP = null
