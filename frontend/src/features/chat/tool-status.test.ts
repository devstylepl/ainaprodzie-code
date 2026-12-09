import { describe, expect, it } from 'vitest'
import i18n from '../../i18n/index.ts'
import { toolStatus } from './tool-status.ts'

function statusIn(language: 'en' | 'pl', tool: string, args: Record<string, unknown>) {
  return toolStatus(
    { type: 'tool', tool, arguments: args },
    {
      t: i18n.getFixedT(language, 'chat'),
      tCommon: i18n.getFixedT(language, 'common'),
      language,
    },
  )
}

describe('toolStatus', () => {
  it('names each search criterion with the ticket labels', () => {
    expect(
      statusIn('en', 'searchTickets', {
        statuses: ['WAITING_FOR_CUSTOMER'],
        organization: 'Acme Corp',
      }),
    ).toEqual({
      action: 'Searching tickets',
      detail: 'status Waiting for customer, organization Acme Corp',
    })
    expect(
      statusIn('en', 'searchTickets', {
        statuses: ['NEW', 'IN_PROGRESS'],
        priorities: ['HIGH'],
        slaBreached: true,
        assignedToMe: true,
        sort: 'LONGEST_WAITING',
        limit: 5,
      }),
    ).toEqual({
      action: 'Searching tickets',
      detail:
        'status New or In progress, priority High, SLA breached, assigned to me, longest waiting first',
    })
  })

  it('reads in Polish too', () => {
    expect(statusIn('pl', 'searchTickets', { statuses: ['NEW'], slaBreached: true })).toEqual({
      action: 'Szukam zgłoszeń',
      detail: 'status Nowe, SLA przekroczone',
    })
    expect(statusIn('pl', 'getTicket', { reference: 'RET-1015' })).toEqual({
      action: 'Czytam zgłoszenie RET-1015',
    })
  })

  it('shows a search with no criteria, a ticket read and an unknown tool', () => {
    expect(statusIn('en', 'searchTickets', {})).toEqual({ action: 'Searching tickets' })
    expect(statusIn('en', 'getTicket', { reference: 'RET-1015' })).toEqual({
      action: 'Reading ticket RET-1015',
    })
    expect(statusIn('en', 'getTicket', {})).toEqual({ action: 'Reading a ticket' })
    expect(statusIn('en', 'someFutureTool', { title: 'x' })).toEqual({
      action: 'Working on the request',
    })
    expect(statusIn('pl', 'someFutureTool', {})).toEqual({ action: 'Pracuję nad prośbą' })
  })

  it('names each write tool in words, never by its identifier', () => {
    const line = (tool: string, args: Record<string, unknown>) => statusIn('en', tool, args)
    expect(line('raiseTicket', { title: 'Cannot log in', description: 'x' })).toEqual({
      action: 'Preparing a new ticket',
      detail: 'Cannot log in',
    })
    expect(line('raiseTicket', {})).toEqual({ action: 'Preparing a new ticket' })
    expect(line('closeTicket', { reference: 'RET-1031' })).toEqual({
      action: 'Preparing to close RET-1031',
    })
    expect(line('addComment', { reference: 'RET-1031', body: 'x', internal: true })).toEqual({
      action: 'Preparing an internal note on RET-1031',
    })
    expect(line('addComment', { reference: 'RET-1031', body: 'x', internal: false })).toEqual({
      action: 'Preparing a public comment on RET-1031',
    })
    expect(line('addComment', { reference: 'RET-1031', body: 'x' })).toEqual({
      action: 'Preparing a public comment on RET-1031',
    })
    expect(line('assignTicket', { reference: 'RET-1031', assignee: 'Ann Smith' })).toEqual({
      action: 'Assigning RET-1031 to Ann Smith',
    })
    expect(line('assignTicket', { reference: 'RET-1031', assignee: 'me' })).toEqual({
      action: 'Assigning RET-1031 to you',
    })
    expect(line('assignTicket', { reference: 'RET-1031', assignee: 'nobody' })).toEqual({
      action: 'Removing the assignee of RET-1031',
    })
    expect(line('assignTicket', { reference: 'RET-1031', team: 'Billing' })).toEqual({
      action: 'Assigning RET-1031 to team Billing',
    })
    expect(
      line('assignTicket', { reference: 'RET-1031', team: 'Billing', assignee: 'Ann Smith' }),
    ).toEqual({ action: 'Assigning RET-1031 to Ann Smith in team Billing' })
    expect(line('assignTicket', { reference: 'RET-1031' })).toEqual({
      action: 'Assigning RET-1031',
    })
  })

  it('reads the write tools in Polish', () => {
    expect(statusIn('pl', 'addComment', { reference: 'RET-1031', internal: true })).toEqual({
      action: 'Przygotowuję notatkę wewnętrzną do RET-1031',
    })
    expect(statusIn('pl', 'assignTicket', { reference: 'RET-1031', assignee: 'me' })).toEqual({
      action: 'Przypisuję RET-1031 do Ciebie',
    })
    expect(statusIn('pl', 'closeTicket', { reference: 'RET-1031' })).toEqual({
      action: 'Przygotowuję zamknięcie RET-1031',
    })
  })

  it('names a write without its ticket while the model is still writing the call', () => {
    expect(statusIn('en', 'closeTicket', {})).toEqual({ action: 'Preparing to close a ticket' })
    expect(statusIn('en', 'addComment', {})).toEqual({ action: 'Preparing a comment' })
    expect(statusIn('en', 'assignTicket', {})).toEqual({ action: 'Assigning a ticket' })
    expect(statusIn('pl', 'closeTicket', {})).toEqual({
      action: 'Przygotowuję zamknięcie zgłoszenia',
    })
    expect(statusIn('pl', 'addComment', {})).toEqual({ action: 'Przygotowuję komentarz' })
    expect(statusIn('pl', 'assignTicket', {})).toEqual({ action: 'Przypisuję zgłoszenie' })
  })

  it('shows the query of a knowledge base search, in both languages', () => {
    expect(statusIn('en', 'searchKnowledge', { query: 'change the plan' })).toEqual({
      action: 'Searching the knowledge base',
      detail: '“change the plan”',
    })
    expect(statusIn('pl', 'searchKnowledge', { query: 'change the plan' })).toEqual({
      action: 'Przeszukuję bazę wiedzy',
      detail: '„change the plan”',
    })
    expect(statusIn('en', 'searchKnowledge', {})).toEqual({
      action: 'Searching the knowledge base',
    })
  })

  it('shows values newer than the bundle raw and skips arguments of the wrong shape', () => {
    expect(
      statusIn('en', 'searchTickets', {
        statuses: ['ON_HOLD', 7],
        organization: 42,
        createdFrom: 'yesterday',
      }),
    ).toEqual({ action: 'Searching tickets', detail: 'status ON_HOLD, created from yesterday' })
  })
})
