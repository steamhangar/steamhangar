import type { EngineInterface, PluginOptions, Register, ToolCallResult } from 'claude-code'
import {
  DEFAULTS,
  asksForSmallRange,
  byteLength,
  failureFooter,
  fileName,
  footer,
  fullOutputFile,
  isLong,
  trimAny,
  trimText,
  type TrimSettings,
} from './trim.ts'

const positive = (value: unknown, fallback: number): number =>
  typeof value === 'number' && Number.isFinite(value) && value > 0 ? Math.floor(value) : fallback

const settingsFrom = (options: PluginOptions): TrimSettings => ({
  ...DEFAULTS,
  maxLines: positive(options.maxLines, DEFAULTS.maxLines),
  maxBytes: positive(options.maxBytes, DEFAULTS.maxBytes),
  headLines: positive(options.headLines, DEFAULTS.headLines),
  tailLines: positive(options.tailLines, DEFAULTS.tailLines),
  maxMatches: positive(options.maxMatches, DEFAULTS.maxMatches),
})

/** The option, else the plugin data dir Claude Code sets, else its usual place. */
async function outputDir($: EngineInterface, configured: string): Promise<string | undefined> {
  if (configured !== '') return configured.replace(/\/+$/, '')
  const data = await $.env.get('CLAUDE_PLUGIN_DATA')
  if (data !== undefined && data !== '') return `${data.replace(/\/+$/, '')}/output-trim`
  const home = await $.env.get('HOME')
  if (home !== undefined && home !== '') return `${home}/.claude/plugins/data/output-trim`
  return undefined
}

type BashRecord = { stdout: string; stderr: string } & Record<string, unknown>

const isBashRecord = (value: unknown): value is BashRecord =>
  typeof value === 'object' && value !== null &&
  typeof (value as BashRecord).stdout === 'string' &&
  typeof (value as BashRecord).stderr === 'string'

/** Where the text of one call is kept, or undefined without a directory. */
async function keptPath($: EngineInterface, configuredDir: string, toolUseId: string): Promise<string | undefined> {
  const dir = await outputDir($, configuredDir)
  return dir === undefined ? undefined : `${dir}/${fileName(Date.now(), toolUseId)}`
}

/** Writes the text; false when it cannot be written. */
async function keep($: EngineInterface, path: string, text: string): Promise<boolean> {
  try {
    await $.fs.write(path, text)
    return true
  } catch {
    return false
  }
}

/** The text of a file, or undefined when it cannot be read (missing, over 4 MiB). */
async function readText($: EngineInterface, path: string): Promise<string | undefined> {
  try {
    const text = await $.fs.read(path)
    return typeof text === 'string' ? text : undefined
  } catch {
    return undefined
  }
}

// Fields with which the Bash record says that the harness kept the output in
// its own file and that `stdout` is only the start of it.
const PERSISTED_FIELDS = ['persistedOutputPath', 'persistedOutputSize', 'stdoutHoldsOutputEnd'] as const

/**
 * The Bash record with long output trimmed, or undefined to leave it as it
 * came.
 *
 * Output above about 30 KB reaches the hook already cut by the harness,
 * which keeps the whole output in its own file (`persistedOutputPath`) and
 * shows the model a 2 KB preview of `stdout`. The whole text is then read
 * back from that file and trimmed (`trimAny`: TAP and spec test output by
 * their structure), and the record is answered without the persisted
 * fields, so the trimmed text and the file line are shown inline. Core's
 * record stays as it came (persisted fields and preview included) when the
 * file cannot be read, when the whole text does not get shorter, or when
 * the trimmed text is still above `maxBytes` (inline it would be larger
 * than the preview core guards against).
 */
async function trimRecord(
  $: EngineInterface,
  configuredDir: string,
  toolUseId: string,
  record: BashRecord,
  settings: TrimSettings,
): Promise<BashRecord | undefined> {
  const persisted = typeof record.persistedOutputPath === 'string' && record.persistedOutputPath !== ''
    ? record.persistedOutputPath
    : undefined
  const stdout = persisted === undefined ? record.stdout : await readText($, persisted)
  // Unreadable: the cut is not the full output, so nothing is kept or claimed.
  if (stdout === undefined) return undefined
  const { stderr } = record
  const full = fullOutputFile(stdout, stderr)
  if (!isLong(full, settings)) return undefined

  const newStdout = trimAny(stdout, settings)
  const newStderr = isLong(stderr, settings) ? trimText(stderr, settings) : undefined
  if (newStdout === undefined && newStderr === undefined) return undefined
  // Read back: never put more than `maxBytes` inline, whether the whole
  // output did not get shorter or its trimmed text is still large.
  if (persisted !== undefined &&
    byteLength(newStdout ?? stdout) + byteLength(newStderr ?? stderr) > settings.maxBytes) return undefined

  const path = await keptPath($, configuredDir, toolUseId)
  if (path === undefined || !await keep($, path, full)) return undefined
  const line = footer(path, full)

  const result: BashRecord = { ...record, stdout: `${newStdout ?? stdout}\n${line}`, stderr: newStderr ?? stderr }
  if (persisted !== undefined) {
    for (const field of PERSISTED_FIELDS) delete result[field]
  }
  return result
}

/**
 * The text of a failing command trimmed, or undefined to leave it as it
 * came: short, not shorter with the file line, or the file cannot be
 * written. Its first line ("Exit code N") always stays.
 */
async function trimFailure(
  $: EngineInterface,
  configuredDir: string,
  toolUseId: string,
  text: string,
  settings: TrimSettings,
): Promise<string | undefined> {
  if (!isLong(text, settings)) return undefined
  const trimmed = trimAny(text, settings)
  if (trimmed === undefined) return undefined
  const path = await keptPath($, configuredDir, toolUseId)
  if (path === undefined) return undefined
  const result = `${trimmed}\n${failureFooter(path, text)}`
  if (byteLength(result) >= byteLength(text)) return undefined
  return await keep($, path, text) ? result : undefined
}

export const register: Register = (on, options) => {
  const settings = settingsFrom(options)
  const configuredDir = typeof options.outputDir === 'string' ? options.outputDir.trim() : ''

  // Failing Bash calls whose result row may be trimmed, by tool_use_id.
  const failed = new Set<string>()

  on('tool.call', { tool: 'Bash' }, async ($, e, next) => {
    const ran = await next(e)
    if (ran.deny !== undefined) return ran

    const command = typeof e.command === 'string' ? e.command : ''
    if (asksForSmallRange(command)) return ran
    // Reading back a file this mod wrote is never trimmed again.
    if (command.includes('bash-') && command.includes('output-trim')) return ran
    if (configuredDir !== '' && command.includes(configuredDir)) return ran

    const toolUseId = typeof e.tool_use_id === 'string' ? e.tool_use_id : 'call'

    // A failing command (non-zero exit) is answered as core gave it: Claude
    // Code 2.1.319 refuses a hook's rewritten errored result here
    // (`{ isError, result: <text> }` fails the Bash output shape and the
    // model got no output at all). Its text is trimmed when the row is
    // appended to the conversation, below.
    if (ran.isError === true) {
      if (typeof e.tool_use_id === 'string') failed.add(e.tool_use_id)
      return ran
    }

    if (!isBashRecord(ran.result)) return ran
    const result = await trimRecord($, configuredDir, toolUseId, ran.result, settings)
    if (result === undefined) return ran
    return { result, context: ran.context } as ToolCallResult
  }).catch(($, e, next) => next(e))

  // The documented place to change what the model reads of an errored call:
  // `session.append` may rewrite a tool_result's `content` before the row is
  // stored and sent. `is_error` is not touched, so the call stays a failure.
  // A hook that fails here is skipped and core's row stands.
  on('session.append', { door: 'tool-result' }, async ($, e, next) => {
    let isChanged = false
    const content: typeof e.message.content = []
    for (const block of e.message.content) {
      const id = block.tool_use_id
      if (block.type !== 'tool_result' || block.is_error !== true ||
        typeof block.content !== 'string' || typeof id !== 'string' || !failed.delete(id)) {
        content.push(block)
        continue
      }
      const text = await trimFailure($, configuredDir, id, block.content, settings)
      if (text !== undefined) isChanged = true
      content.push(text === undefined ? block : { ...block, content: text })
    }
    return next(isChanged ? { ...e, message: { ...e.message, content } } : e)
  })
}
