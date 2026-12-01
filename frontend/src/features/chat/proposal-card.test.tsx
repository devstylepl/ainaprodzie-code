import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import i18n from '../../i18n/index.ts'
import { jsonResponse, renderElement } from '../../test/harness.tsx'
import { ProposalCard } from './proposal-card.tsx'
import type { Confirmation } from './use-chat-stream.ts'

const CONVERSATION = '11111111-1111-4111-8111-111111111111'
const PROPOSAL = '22222222-2222-4222-8222-222222222222'
const DECISION_URL = `/api/chat/conversations/${CONVERSATION}/proposals/${PROPOSAL}`

type Action = Confirmation['action']

const inMinutes = (minutes: number) => new Date(Date.now() + minutes * 60_000).toISOString()

function confirmation(action: Action, expiresAt = inMinutes(15)): Confirmation {
  return { type: 'confirmation', proposalId: PROPOSAL, action, expiresAt, supersedes: [] }
}

const RAISE_ACTION: Extract<Action, { operation: 'raise' }> = {
  operation: 'raise',
  title: 'Invoice PDF is blank',
  description: 'Since Monday every invoice\ndownloads as an empty page.',
  category: 'BUG',
}
const CLOSE_ACTION: Extract<Action, { operation: 'close' }> = {
  operation: 'close',
  reference: 'RET-1046',
  title: 'Export does not work',
  status: 'RESOLVED',
  resolution: 'Fixed in release 2.4.1.',
}
const RAISE = confirmation(RAISE_ACTION)
const CLOSE = confirmation(CLOSE_ACTION)
const COMMENT_ACTION: Extract<Action, { operation: 'comment' }> = {
  operation: 'comment',
  reference: 'RET-1046',
  title: 'Export does not work',
  status: 'IN_PROGRESS',
  organization: 'Acme Corp',
  body: 'We are looking into it.',
  internal: false,
}
const COMMENT = confirmation(COMMENT_ACTION)
const NOTE = confirmation({
  ...COMMENT_ACTION,
  body: 'Customer is on the old plan.',
  internal: true,
})

interface Decision {
  url: string
  method: string
  headers: Headers
}

/** Answers each decision request with the next of `answers`; a function answers once it resolves. */
function stubDecisions(answers: Array<Response | (() => Promise<Response>)>) {
  const calls: Decision[] = []
  vi.stubGlobal(
    'fetch',
    vi.fn((input: RequestInfo | URL, init?: RequestInit) => {
      calls.push({
        url: String(input),
        method: init?.method ?? 'GET',
        headers: new Headers(init?.headers),
      })
      const answer = answers.shift()
      if (!answer) throw new Error('no answer scripted')
      return answer instanceof Response ? Promise.resolve(answer) : answer()
    }),
  )
  return calls
}

function renderCard(event: Confirmation, superseded = false, supportStaff = true) {
  renderElement(
    <ProposalCard
      conversationId={CONVERSATION}
      confirmation={event}
      superseded={superseded}
      supportStaff={supportStaff}
    />,
  )
  return screen.getByRole('group')
}

const outcomeOf = (card: HTMLElement) => card.dataset.outcome
const status = (card: HTMLElement) => within(card).getByRole('status')

describe('ProposalCard', () => {
  beforeEach(() => {
    document.cookie = 'XSRF-TOKEN=csrf-card'
  })

  afterEach(async () => {
    document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT'
    vi.unstubAllGlobals()
    await i18n.changeLanguage('en')
  })

  it('shows a new ticket with its title, description and category, waiting for a decision', () => {
    const card = renderCard(RAISE)

    expect(card.dataset.operation).toBe('raise')
    expect(outcomeOf(card)).toBe('waiting')
    expect(card.getAttribute('aria-labelledby')).toBeTruthy()
    expect(within(card).getByText('New ticket')).toBeTruthy()
    expect(within(card).getByText('Proposed action')).toBeTruthy()
    const terms = within(card)
      .getAllByRole('term')
      .map((term) => term.textContent)
    const values = within(card)
      .getAllByRole('definition')
      .map((value) => value.textContent)
    expect(terms).toEqual(['Title', 'Description', 'Category'])
    expect(values).toEqual([
      'Invoice PDF is blank',
      'Since Monday every invoice\ndownloads as an empty page.',
      'Bug',
    ])
    expect(within(card).getByText('Nothing is written until you confirm.')).toBeTruthy()
    expect(within(card).getByRole('button', { name: 'Raise ticket' })).toBeTruthy()
    expect(within(card).getByRole('button', { name: 'Reject' })).toBeTruthy()
    expect(status(card).textContent).toBe('')
  })

  it('says a new ticket without a category has none', () => {
    const card = renderCard(confirmation({ ...RAISE_ACTION, category: null }))

    expect(within(card).getAllByRole('definition').at(-1)?.textContent).toBe('No category')
  })

  it('shows a close with the ticket link and the resolution, confirmed by Close ticket', () => {
    const card = renderCard(CLOSE)

    expect(card.dataset.operation).toBe('close')
    expect(within(card).getByRole('link', { name: 'RET-1046' }).getAttribute('href')).toBe(
      '/tickets/RET-1046',
    )
    expect(
      screen.getByRole('group', { name: 'Ticket closure RET-1046 Export does not work' }),
    ).toBe(card)
    expect(within(card).getByRole('definition').textContent).toBe('Fixed in release 2.4.1.')
    expect(within(card).getByRole('button', { name: 'Close ticket' })).toBeTruthy()
  })

  it('says a close is final in the words of the close dialog', () => {
    const card = renderCard(CLOSE)

    expect(
      within(card).getByText(
        'Closing is final. After that, only support staff can add comments to the ticket.',
      ),
    ).toBeTruthy()
    expect(within(card).queryByText('Nothing is written until you confirm.')).toBeNull()
  })

  it('names the ticket by its reference, title and status, as the server read them', () => {
    const card = renderCard(CLOSE)

    expect(within(card).getByTestId('proposal-ticket').textContent).toBe(
      'RET-1046 · Export does not work Resolved',
    )
  })

  it('shows a close without a resolution as the ticket and its status', () => {
    const card = renderCard(confirmation({ ...CLOSE_ACTION, resolution: null }))

    expect(within(card).queryByRole('term')).toBeNull()
    expect(within(card).getByText('Export does not work')).toBeTruthy()
    expect(within(card).getByText('Resolved')).toBeTruthy()
  })

  it('sets an internal note apart from a public comment, naming who reads each', () => {
    const comment = renderCard(COMMENT)
    expect(comment.dataset.operation).toBe('comment')
    expect(within(comment).getByText('Public comment')).toBeTruthy()
    expect(within(comment).getByText('Visible to Acme Corp')).toBeTruthy()
    expect(
      within(comment).getByText('We are looking into it.').closest('[data-internal]'),
    ).toHaveProperty('dataset.internal', 'false')
    expect(within(comment).getByRole('button', { name: 'Send to Acme Corp' })).toBeTruthy()
  })

  it("sends a customer's public comment to support without naming its readers", () => {
    const card = renderCard(COMMENT, false, false)

    expect(within(card).queryByText(/^Visible to/)).toBeNull()
    expect(within(card).queryByText(/Acme Corp/)).toBeNull()
    expect(within(card).getByRole('button', { name: 'Send to support' })).toBeTruthy()
  })

  it('draws an internal note dashed and says only support staff read it', () => {
    const note = renderCard(NOTE)

    expect(note.dataset.operation).toBe('note')
    expect(screen.getByRole('group', { name: 'Internal note RET-1046 Export does not work' })).toBe(
      note,
    )
    expect(within(note).getByText('Visible to support staff only')).toBeTruthy()
    expect(
      within(note).getByText('Customer is on the old plan.').closest('[data-internal]'),
    ).toHaveProperty('dataset.internal', 'true')
    expect(within(note).getByRole('button', { name: 'Add internal note' })).toBeTruthy()
  })

  it('confirms with the CSRF header, then shows the outcome with a link and keeps focus on the card', async () => {
    const calls = stubDecisions([jsonResponse({ type: 'done', reference: 'RET-1051' })])
    const card = renderCard(RAISE)

    await userEvent.click(within(card).getByRole('button', { name: 'Raise ticket' }))

    await waitFor(() => expect(outcomeOf(card)).toBe('done'))
    expect(calls).toEqual([
      expect.objectContaining({ url: `${DECISION_URL}/confirmation`, method: 'POST' }),
    ])
    expect(calls[0].headers.get('X-XSRF-TOKEN')).toBe('csrf-card')
    expect(status(card).textContent).toBe('Ticket raised: RET-1051')
    expect(within(status(card)).getByRole('link').getAttribute('href')).toBe('/tickets/RET-1051')
    expect(within(card).queryByRole('button')).toBeNull()
    expect(document.activeElement).toBe(card)
  })

  it.each([
    [COMMENT, 'Send to Acme Corp', 'Comment sent: RET-1046'],
    [NOTE, 'Add internal note', 'Internal note added: RET-1046'],
    [CLOSE, 'Close ticket', 'Ticket closed: RET-1046'],
  ])('tells what was done once confirmed', async (event, button, done) => {
    stubDecisions([jsonResponse({ type: 'done', reference: 'RET-1046' })])
    const card = renderCard(event)

    await userEvent.click(within(card).getByRole('button', { name: button }))

    await waitFor(() => expect(status(card).textContent).toBe(done))
    // The record of what was written stays full.
    expect(card.dataset.receded).toBeUndefined()
  })

  it('shows the confirmation being sent on its button, keeping its label, and only disables the other', async () => {
    let answer!: (response: Response) => void
    stubDecisions([() => new Promise<Response>((resolve) => (answer = resolve))])
    const card = renderCard(COMMENT)

    await userEvent.click(within(card).getByRole('button', { name: 'Send to Acme Corp' }))

    await waitFor(() => expect(outcomeOf(card)).toBe('pending'))
    expect(card.getAttribute('aria-busy')).toBe('true')
    const confirm = within(card).getByRole('button', { name: 'Send to Acme Corp' })
    const reject = within(card).getByRole('button', { name: 'Reject' })
    expect(confirm).toHaveProperty('disabled', true)
    expect(confirm.getAttribute('aria-busy')).toBe('true')
    expect(reject).toHaveProperty('disabled', true)
    expect(reject.hasAttribute('aria-busy')).toBe(false)

    answer(jsonResponse({ type: 'done', reference: 'RET-1046' }))
    await waitFor(() => expect(outcomeOf(card)).toBe('done'))
    expect(card.getAttribute('aria-busy')).toBe('false')
  })

  it('shows a rejection being sent on the Reject button', async () => {
    stubDecisions([() => new Promise<Response>(() => {})])
    const card = renderCard(RAISE)

    await userEvent.click(within(card).getByRole('button', { name: 'Reject' }))

    await waitFor(() => expect(outcomeOf(card)).toBe('pending'))
    expect(within(card).getByRole('button', { name: 'Reject' }).getAttribute('aria-busy')).toBe(
      'true',
    )
    expect(
      within(card).getByRole('button', { name: 'Raise ticket' }).hasAttribute('aria-busy'),
    ).toBe(false)
  })

  it('shows no button as busy while the card waits for a decision', () => {
    const card = renderCard(CLOSE)

    for (const button of within(card).getAllByRole('button')) {
      expect(button.hasAttribute('aria-busy')).toBe(false)
      expect(button).toHaveProperty('disabled', false)
    }
  })

  it('rejects, which writes nothing, and says so', async () => {
    const calls = stubDecisions([jsonResponse({ type: 'rejected' })])
    const card = renderCard(CLOSE)

    await userEvent.click(within(card).getByRole('button', { name: 'Reject' }))

    await waitFor(() => expect(outcomeOf(card)).toBe('rejected'))
    expect(calls).toEqual([
      expect.objectContaining({ url: `${DECISION_URL}/rejection`, method: 'POST' }),
    ])
    expect(status(card).textContent).toBe('Rejected. Nothing was written.')
    expect(document.activeElement).toBe(card)
  })

  it('shows the write a rejection answers when the proposal was confirmed before', async () => {
    stubDecisions([jsonResponse({ type: 'done', reference: 'RET-1046' })])
    const card = renderCard(CLOSE)

    await userEvent.click(within(card).getByRole('button', { name: 'Reject' }))

    await waitFor(() => expect(outcomeOf(card)).toBe('done'))
    expect(status(card).textContent).toBe('Ticket closed: RET-1046')
    expect(within(status(card)).getByRole('link').getAttribute('href')).toBe('/tickets/RET-1046')
    expect(within(card).queryByRole('button')).toBeNull()
  })

  it.each([
    [
      { type: 'conflict' },
      'conflict',
      'The ticket changed since this was proposed, so nothing was written. Ask the chat again.',
    ],
    [
      { type: 'refused', code: 'ticket/closed' },
      'refused',
      'Refused, so nothing was written. This ticket is closed and can no longer be changed.',
    ],
    [
      { type: 'refused', code: 'ticket/something-new' },
      'refused',
      'Refused, so nothing was written. This is not allowed now.',
    ],
    [
      { type: 'refused', code: 'chat-actions-stopped' },
      'refused',
      "Refused, so nothing was written. The chat's actions are stopped.",
    ],
    [
      { type: 'superseded' },
      'superseded',
      'Replaced by the proposed action below. Nothing was written.',
    ],
    [{ type: 'expired' }, 'expired', 'Expired before a decision. Nothing was written.'],
    [{ type: 'rejected' }, 'rejected', 'Rejected. Nothing was written.'],
  ])('shows the outcome %j a confirmation answers', async (answer, outcome, sentence) => {
    stubDecisions([jsonResponse(answer)])
    const card = renderCard(CLOSE)

    await userEvent.click(within(card).getByRole('button', { name: 'Close ticket' }))

    await waitFor(() => expect(outcomeOf(card)).toBe(outcome))
    expect(status(card).textContent).toBe(sentence)
    expect(within(card).queryByRole('button')).toBeNull()
    expect(within(card).queryByText('Proposed action')).toBeNull()
    // Nothing was written, so the card recedes, its fields still whole for every reader.
    expect(card.dataset.receded).toBe('true')
    expect(within(card).getByRole('definition').textContent).toBe('Fixed in release 2.4.1.')
  })

  it('reads an outcome newer than this bundle as the generic failure', async () => {
    stubDecisions([jsonResponse({ type: 'escalated' })])
    const card = renderCard(CLOSE)

    await userEvent.click(within(card).getByRole('button', { name: 'Close ticket' }))

    await waitFor(() =>
      expect(status(card).textContent).toBe('Something went wrong. Please try again.'),
    )
  })

  it('keeps the card waiting after a failed request, so the user can decide again', async () => {
    stubDecisions([
      () => Promise.reject(new TypeError('Failed to fetch')),
      jsonResponse({ type: 'done', reference: 'RET-1046' }),
    ])
    const card = renderCard(COMMENT)

    await userEvent.click(within(card).getByRole('button', { name: 'Send to Acme Corp' }))

    expect((await within(card).findByRole('alert')).textContent).toBe(
      'Retrofit cannot be reached. Check your connection and try again.',
    )
    expect(outcomeOf(card)).toBe('waiting')
    await userEvent.click(within(card).getByRole('button', { name: 'Send to Acme Corp' }))
    await waitFor(() => expect(outcomeOf(card)).toBe('done'))
    expect(within(card).queryByRole('alert')).toBeNull()
  })

  it('shows a superseded card as replaced, without a click', () => {
    const card = renderCard(COMMENT, true)

    expect(outcomeOf(card)).toBe('superseded')
    expect(card.dataset.receded).toBe('true')
    expect(within(card).getByText('We are looking into it.')).toBeTruthy()
    expect(status(card).textContent).toBe(
      'Replaced by the proposed action below. Nothing was written.',
    )
    expect(within(card).queryByRole('button')).toBeNull()
  })

  it('shows a card as expired once its expiry passes, without a click', async () => {
    const card = renderCard(confirmation(COMMENT.action, new Date(Date.now() + 50).toISOString()))
    expect(outcomeOf(card)).toBe('waiting')

    await waitFor(() => expect(outcomeOf(card)).toBe('expired'))
    expect(status(card).textContent).toBe('Expired before a decision. Nothing was written.')
    expect(within(card).queryByRole('button')).toBeNull()
  })

  it('keeps a waiting card full', () => {
    const card = renderCard(COMMENT)

    expect(card.dataset.receded).toBeUndefined()
  })

  it('says in Polish that the chat refused because its actions are stopped', async () => {
    await i18n.changeLanguage('pl')
    stubDecisions([jsonResponse({ type: 'refused', code: 'chat-actions-stopped' })])
    const card = renderCard(CLOSE)

    await userEvent.click(within(card).getByRole('button', { name: 'Zamknij zgłoszenie' }))

    await waitFor(() => expect(outcomeOf(card)).toBe('refused'))
    expect(status(card).textContent).toBe(
      'Odmowa, więc nic nie zostało zapisane. Działania czatu są zatrzymane.',
    )
  })

  it('points a superseded card to its replacement in Polish', async () => {
    await i18n.changeLanguage('pl')
    const card = renderCard(COMMENT, true)

    expect(status(card).textContent).toBe(
      'Zastąpiona proponowaną akcją poniżej. Nic nie zostało zapisane.',
    )
  })

  it('keeps focus on a card whose buttons go when it expires', async () => {
    const card = renderCard(confirmation(COMMENT.action, new Date(Date.now() + 50).toISOString()))
    within(card).getByRole('button', { name: 'Send to Acme Corp' }).focus()

    await waitFor(() => expect(outcomeOf(card)).toBe('expired'))
    expect(document.activeElement).toBe(card)
  })

  it('has focus on the card the moment its buttons go when it expires', async () => {
    const card = renderCard(confirmation(COMMENT.action, new Date(Date.now() + 50).toISOString()))
    within(card).getByRole('button', { name: 'Send to Acme Corp' }).focus()
    // An observer runs right after the commit that shows the outcome, before any later effect.
    const focusAtExpiry = new Promise<Element | null>((resolve) => {
      new MutationObserver((_records, observer) => {
        if (outcomeOf(card) !== 'expired') return
        observer.disconnect()
        resolve(document.activeElement)
      }).observe(card, { attributeFilter: ['data-outcome'] })
    })

    expect(await focusAtExpiry).toBe(card)
  })

  it('speaks Polish', async () => {
    await i18n.changeLanguage('pl')
    const card = renderCard(NOTE)

    expect(within(card).getByText('Notatka wewnętrzna')).toBeTruthy()
    expect(within(card).getByText('Widoczna tylko dla zespołu wsparcia')).toBeTruthy()
    expect(within(card).getByRole('button', { name: 'Dodaj notatkę wewnętrzną' })).toBeTruthy()
    expect(within(card).getByRole('button', { name: 'Odrzuć' })).toBeTruthy()
  })

  it('names the readers of a public comment in Polish', async () => {
    await i18n.changeLanguage('pl')
    const card = renderCard(COMMENT)

    expect(within(card).getByText('Widoczny dla Acme Corp')).toBeTruthy()
    expect(within(card).getByText('W toku')).toBeTruthy()
    expect(within(card).getByRole('button', { name: 'Wyślij do Acme Corp' })).toBeTruthy()
  })

  it("sends a customer's public comment to support in Polish", async () => {
    await i18n.changeLanguage('pl')
    const card = renderCard(COMMENT, false, false)

    expect(within(card).queryByText(/^Widoczny dla/)).toBeNull()
    expect(within(card).getByRole('button', { name: 'Wyślij do zespołu wsparcia' })).toBeTruthy()
  })

  it('says a close is final in Polish', async () => {
    await i18n.changeLanguage('pl')
    const card = renderCard(CLOSE)

    expect(
      screen.getByRole('group', { name: 'Zamknięcie zgłoszenia RET-1046 Export does not work' }),
    ).toBe(card)
    expect(
      within(card).getByText(
        'Zamknięcia nie można cofnąć. Potem komentarze do zgłoszenia może dodawać już tylko zespół wsparcia.',
      ),
    ).toBeTruthy()
    expect(within(card).getByRole('button', { name: 'Zamknij zgłoszenie' })).toBeTruthy()
  })
})
