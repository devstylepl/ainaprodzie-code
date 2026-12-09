import { createElement, type ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { act, renderHook, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { NetworkError } from '../../api/errors.ts'
import { jsonResponse, stubFetch } from '../../test/harness.tsx'
import { ticketKeys } from '../tickets/use-tickets.ts'
import { replacedProposals, useProposedAction, useWaitingProposals } from './proposals.ts'
import type { Confirmation, Turn } from './use-chat-stream.ts'

const CONVERSATION = '11111111-1111-4111-8111-111111111111'
const PROPOSAL = '22222222-2222-4222-8222-222222222222'
const REPLACEMENT = '33333333-3333-4333-8333-333333333333'
const DECISION_URL = `/api/chat/conversations/${CONVERSATION}/proposals/${PROPOSAL}`
const MINUTE = 60_000
const DAY = 24 * 60 * MINUTE

const inMinutes = (minutes: number) => new Date(Date.now() + minutes * MINUTE).toISOString()

function confirmation(
  overrides: Partial<Pick<Confirmation, 'proposalId' | 'expiresAt' | 'supersedes'>> = {},
): Confirmation {
  return {
    type: 'confirmation',
    proposalId: PROPOSAL,
    action: {
      operation: 'close',
      reference: 'RET-1046',
      title: 'Export does not work',
      status: 'RESOLVED',
      resolution: null,
    },
    expiresAt: inMinutes(15),
    supersedes: [],
    ...overrides,
  }
}

function turn(id: number, confirmations: Confirmation[]): Turn {
  return {
    id,
    question: '',
    tools: [],
    tickets: [],
    sources: [],
    confirmations,
    answer: '',
    status: 'answered',
  }
}

/**
 * Renders both readers of a proposed action, as the chat does: its card's state,
 * with `superseded` worked out by `replacedProposals` as the message list does,
 * and the panel's count of the conversation's waiting proposed actions.
 */
function renderProposal(event: Confirmation, later: Confirmation[] = []) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const turns = [turn(1, [event]), ...(later.length > 0 ? [turn(2, later)] : [])]
  const onDecided = vi.fn()
  const wrapper = ({ children }: { children: ReactNode }) =>
    createElement(QueryClientProvider, { client: queryClient }, children)
  const { result } = renderHook(
    () => ({
      proposal: useProposedAction(
        CONVERSATION,
        event,
        replacedProposals(turns).has(event.proposalId),
        { onDecided },
      ),
      waitingProposals: useWaitingProposals(turns),
    }),
    { wrapper },
  )
  return {
    queryClient,
    onDecided,
    state: () => result.current.proposal.state,
    decide: (choice: 'confirm' | 'reject') => act(() => result.current.proposal.decide(choice)),
    waiting: () => result.current.waitingProposals(),
  }
}

const unanswered = () =>
  vi.stubGlobal(
    'fetch',
    vi.fn(() => new Promise<Response>(() => {})),
  )

describe('a proposed action', () => {
  afterEach(() => {
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })

  it('waits for a decision until one is sent', () => {
    const proposal = renderProposal(confirmation())

    expect(proposal.state()).toEqual({ type: 'waiting', error: null })
    expect(proposal.waiting()).toBe(1)
  })

  it.each(['confirm', 'reject'] as const)(
    'is pending while its %s request runs',
    async (choice) => {
      unanswered()
      const proposal = renderProposal(confirmation())

      proposal.decide(choice)

      await waitFor(() => expect(proposal.state()).toEqual({ type: 'pending', sending: choice }))
      expect(proposal.waiting()).toBe(0)
    },
  )

  it('keeps waiting after a failed request, with its error, so the user can decide again', async () => {
    vi.stubGlobal(
      'fetch',
      vi
        .fn()
        .mockRejectedValueOnce(new TypeError('Failed to fetch'))
        .mockResolvedValueOnce(jsonResponse({ type: 'done', reference: 'RET-1046' })),
    )
    const proposal = renderProposal(confirmation())

    proposal.decide('confirm')

    await waitFor(() =>
      expect(proposal.state()).toEqual({ type: 'waiting', error: expect.any(NetworkError) }),
    )
    expect(proposal.waiting()).toBe(1)

    proposal.decide('confirm')

    await waitFor(() => expect(proposal.state()).toEqual({ type: 'done', reference: 'RET-1046' }))
    expect(proposal.waiting()).toBe(0)
  })

  it('is done once confirmed, and refreshes the ticket it wrote', async () => {
    const calls = stubFetch([
      ['/confirmation', () => jsonResponse({ type: 'done', reference: 'RET-1046' })],
    ])
    const proposal = renderProposal(confirmation())
    proposal.queryClient.setQueryData(ticketKeys.detail('RET-1046'), { reference: 'RET-1046' })

    proposal.decide('confirm')

    await waitFor(() => expect(proposal.state()).toEqual({ type: 'done', reference: 'RET-1046' }))
    expect(calls).toEqual([
      expect.objectContaining({ url: `${DECISION_URL}/confirmation`, method: 'POST' }),
    ])
    expect(proposal.queryClient.getQueryState(ticketKeys.detail('RET-1046'))?.isInvalidated).toBe(
      true,
    )
    expect(proposal.waiting()).toBe(0)
  })

  it('tells the caller its decision arrived before the state shows it', async () => {
    let answer!: (response: Response) => void
    vi.stubGlobal(
      'fetch',
      vi.fn(() => new Promise<Response>((resolve) => (answer = resolve))),
    )
    const proposal = renderProposal(confirmation())
    const seen: string[] = []
    proposal.onDecided.mockImplementation(() => seen.push(proposal.state().type))
    proposal.decide('confirm')
    await waitFor(() => expect(proposal.state().type).toBe('pending'))

    answer(jsonResponse({ type: 'done', reference: 'RET-1046' }))

    await waitFor(() => expect(proposal.state().type).toBe('done'))
    expect(seen).toEqual(['pending'])
  })

  it('is rejected once rejected', async () => {
    const calls = stubFetch([['/rejection', () => jsonResponse({ type: 'rejected' })]])
    const proposal = renderProposal(confirmation())

    proposal.decide('reject')

    await waitFor(() => expect(proposal.state()).toEqual({ type: 'rejected' }))
    expect(calls).toEqual([
      expect.objectContaining({ url: `${DECISION_URL}/rejection`, method: 'POST' }),
    ])
    expect(proposal.waiting()).toBe(0)
  })

  it('is done when a rejection answers the confirmation decided first', async () => {
    stubFetch([['/rejection', () => jsonResponse({ type: 'done', reference: 'RET-1046' })]])
    const proposal = renderProposal(confirmation())

    proposal.decide('reject')

    await waitFor(() => expect(proposal.state()).toEqual({ type: 'done', reference: 'RET-1046' }))
    expect(proposal.waiting()).toBe(0)
  })

  it.each([{ type: 'conflict' }, { type: 'refused', code: 'ticket/closed' }])(
    'takes the outcome %j a confirmation answers',
    async (answer) => {
      stubFetch([['/confirmation', () => jsonResponse(answer)]])
      const proposal = renderProposal(confirmation())

      proposal.decide('confirm')

      await waitFor(() => expect(proposal.state()).toEqual(answer))
      expect(proposal.waiting()).toBe(0)
    },
  )

  it('is superseded once a later proposed action replaces it, without a decision', () => {
    const proposal = renderProposal(confirmation(), [
      confirmation({ proposalId: REPLACEMENT, supersedes: [PROPOSAL] }),
    ])

    expect(proposal.state()).toEqual({ type: 'superseded' })
    // Only the replacement still waits.
    expect(proposal.waiting()).toBe(1)
  })

  it('expires once its expiry passes, without a decision', () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'Date'] })
    const proposal = renderProposal(confirmation({ expiresAt: inMinutes(15) }))
    act(() => vi.advanceTimersByTime(15 * MINUTE - 1))
    expect(proposal.state()).toEqual({ type: 'waiting', error: null })
    expect(proposal.waiting()).toBe(1)

    act(() => vi.advanceTimersByTime(1))

    expect(proposal.state()).toEqual({ type: 'expired' })
    expect(proposal.waiting()).toBe(0)
  })

  it('keeps waiting while its expiry is further off than one timer reaches', () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'Date'] })
    const proposal = renderProposal(confirmation({ expiresAt: inMinutes(40 * 24 * 60) }))

    act(() => vi.advanceTimersByTime(30 * DAY))
    expect(proposal.state()).toEqual({ type: 'waiting', error: null })
    expect(proposal.waiting()).toBe(1)

    // The timer set after the one at the limit reaches the expiry.
    act(() => vi.runOnlyPendingTimers())
    expect(proposal.state()).toEqual({ type: 'expired' })
    expect(proposal.waiting()).toBe(0)
  })

  it('reads an unreadable expiry as expired', () => {
    const proposal = renderProposal(confirmation({ expiresAt: 'soon' }))

    expect(proposal.state()).toEqual({ type: 'expired' })
    expect(proposal.waiting()).toBe(0)
  })

  it('keeps the answer to its decision once its expiry passes', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'Date'] })
    stubFetch([['/confirmation', () => jsonResponse({ type: 'done', reference: 'RET-1046' })]])
    const expiresAt = inMinutes(15)
    const proposal = renderProposal(confirmation({ expiresAt }))
    // The same proposed action left undecided, which shows when the expiry has fired.
    const undecided = renderProposal(confirmation({ expiresAt }))
    proposal.decide('confirm')
    await act(() => vi.advanceTimersByTimeAsync(MINUTE))
    expect(proposal.state()).toEqual({ type: 'done', reference: 'RET-1046' })

    act(() => vi.advanceTimersByTime(14 * MINUTE))

    expect(undecided.state()).toEqual({ type: 'expired' })
    expect(proposal.state()).toEqual({ type: 'done', reference: 'RET-1046' })
    expect(proposal.waiting()).toBe(0)
  })
})
