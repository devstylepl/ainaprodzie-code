import type { TFunction } from 'i18next'
import type { components } from '../../api/types.gen.ts'
import {
  CATEGORY_KEYS,
  formatDateTime,
  label,
  PRIORITY_KEYS,
  STATUS_KEYS,
} from '../tickets/ticket-labels.ts'

export type ToolCall = components['schemas']['ChatToolCallEvent']

interface Labels {
  /** The `chat` namespace. */
  t: TFunction
  /** The `common` namespace, for the ticket labels. */
  tCommon: TFunction
  language: string
}

type Args = Record<string, unknown>

/** What the chat is doing, and the arguments the model chose for it, as the trace shows them. */
export interface ToolStep {
  action: string
  detail?: string
}

const strings = (value: unknown): string[] =>
  Array.isArray(value) ? value.filter((item): item is string => typeof item === 'string') : []

const text = (value: unknown): string | undefined =>
  typeof value === 'string' && value.trim() !== '' ? value : undefined

function instant(language: string, value: unknown): string | undefined {
  const iso = text(value)
  if (iso === undefined) return undefined
  return Number.isNaN(Date.parse(iso)) ? iso : formatDateTime(language, iso)
}

/**
 * The search's criteria in the order the panel names them. The model writes the
 * arguments, so each one is read for its shape and a value newer than this
 * bundle keeps its raw code. `limit` is left out: it says nothing about what
 * the search looks for.
 */
function criteria(args: Args, { t, tCommon, language }: Labels): string[] {
  const list = (values: string[], keys: Record<string, string>) =>
    new Intl.ListFormat(language, { type: 'disjunction' }).format(
      values.map((value) => label(tCommon, keys, value)),
    )
  const parts: Array<string | undefined> = []
  const named = (key: string, value: string | undefined) =>
    parts.push(value === undefined ? undefined : t(`criteria.${key}`, { value }))
  const enumerated = (key: string, keys: Record<string, string>) => {
    const values = strings(args[key])
    named(key, values.length > 0 ? list(values, keys) : undefined)
  }

  named('text', text(args.text))
  enumerated('statuses', STATUS_KEYS)
  enumerated('categories', CATEGORY_KEYS)
  enumerated('priorities', PRIORITY_KEYS)
  if (typeof args.slaBreached === 'boolean') {
    parts.push(t(args.slaBreached ? 'criteria.slaBreached' : 'criteria.withinSla'))
  }
  if (args.assignedToMe === true) parts.push(t('criteria.assignedToMe'))
  if (args.raisedByMe === true) parts.push(t('criteria.raisedByMe'))
  named('organization', text(args.organization))
  named('team', text(args.team))
  if (args.sort === 'LONGEST_WAITING') parts.push(t('criteria.longestWaiting'))
  named('createdFrom', instant(language, args.createdFrom))
  named('createdTo', instant(language, args.createdTo))
  named('deadlineBefore', instant(language, args.deadlineBefore))
  return parts.filter((part): part is string => part !== undefined)
}

/** The tools that propose or perform a write, named as the user reads them on the card. */
function writeStatus(call: ToolCall, { t }: Labels): ToolStep | undefined {
  const { arguments: args } = call
  const reference = text(args.reference)
  // A call the model is still writing has no reference yet, so the line says what the chat does and no more.
  const onTicket = (unnamed: string, key: string, extra: Record<string, string> = {}) => ({
    action: reference === undefined ? t(unnamed) : t(key, { reference, ...extra }),
  })
  switch (call.tool) {
    case 'raiseTicket':
      return { action: t('tools.raise'), detail: text(args.title) }
    case 'closeTicket':
      return onTicket('tools.closeUnnamed', 'tools.close')
    case 'addComment':
      return onTicket(
        'tools.commentUnnamed',
        args.internal === true ? 'tools.note' : 'tools.comment',
      )
    case 'assignTicket': {
      const assigning = (key: string, extra?: Record<string, string>) =>
        onTicket('tools.assignUnnamed', key, extra)
      const assignee = text(args.assignee)
      const team = text(args.team)
      const who = assignee?.trim().toLowerCase()
      if (who === 'nobody') return assigning('tools.unassign')
      if (who === 'me') return assigning('tools.assignToMe')
      if (assignee !== undefined && team !== undefined) {
        return assigning('tools.assignToIn', { assignee, team })
      }
      if (assignee !== undefined) return assigning('tools.assignTo', { assignee })
      if (team !== undefined) return assigning('tools.assignToTeam', { team })
      return assigning('tools.assign')
    }
    default:
      return undefined
  }
}

/** Which tool the model called, and with what, for one step of the trace. */
export function toolStatus(call: ToolCall, labels: Labels): ToolStep {
  const { t } = labels
  switch (call.tool) {
    case 'searchTickets': {
      const found = criteria(call.arguments, labels)
      return {
        action: t('tools.searchTickets'),
        detail: found.length > 0 ? found.join(', ') : undefined,
      }
    }
    case 'getTicket': {
      const reference = text(call.arguments.reference)
      return {
        action:
          reference === undefined
            ? t('tools.getTicketUnnamed')
            : t('tools.getTicket', { reference }),
      }
    }
    case 'searchKnowledge': {
      const query = text(call.arguments.query)
      return {
        action: t('tools.searchKnowledge'),
        detail: query === undefined ? undefined : t('tools.query', { query }),
      }
    }
    default:
      return writeStatus(call, labels) ?? { action: t('tools.unknown') }
  }
}
