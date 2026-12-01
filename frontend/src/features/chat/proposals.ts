import { useEffect, useState } from 'react'
import {
  useMutation,
  useMutationState,
  useQueryClient,
  type MutationState,
} from '@tanstack/react-query'
import { api } from '../../api/client.ts'
import type { components, paths } from '../../api/types.gen.ts'
import { refreshTicket } from '../tickets/use-tickets.ts'
import type { Confirmation, Turn } from './use-chat-stream.ts'

type ProposalOutcome = components['schemas']['ProposalOutcome']
type Choice = 'confirm' | 'reject'

/**
 * Where a proposed action stands on the SPA (chat ADR 0012). It waits until a
 * decision is sent, and keeps waiting after a request that failed, with that
 * request's `error`, so the user can decide again. While a decision is sent it
 * is `pending`, `sending` the choice. Then it is the outcome the server
 * answered, or, without a decision, `superseded` once a later proposed action
 * replaces it and `expired` once its expiry passes.
 */
export type ProposedActionState =
  | { type: 'waiting'; error: Error | null }
  | { type: 'pending'; sending: Choice }
  | ProposalOutcome

/** The key of a decision on a proposed action, followed by its id. */
const DECISION_KEY = ['chat', 'proposal-decision']

const CONFIRM_PATH =
  '/api/chat/conversations/{conversationId}/proposals/{proposalId}/confirmation' satisfies keyof paths
const REJECT_PATH =
  '/api/chat/conversations/{conversationId}/proposals/{proposalId}/rejection' satisfies keyof paths

function decisionPath(template: string, conversationId: string, proposalId: string): string {
  return template.replace('{conversationId}', conversationId).replace('{proposalId}', proposalId)
}

type Decision = Pick<
  MutationState<ProposalOutcome, Error, Choice>,
  'status' | 'data' | 'error' | 'variables'
>

/**
 * The one rule both readers follow. The answer to a decision wins over what
 * the conversation and the clock say, as it is the outcome the server holds.
 */
function stateOf(
  decision: Decision | undefined,
  superseded: boolean,
  expired: boolean,
): ProposedActionState {
  if (decision?.data) return decision.data
  if (decision?.status === 'pending' && decision.variables) {
    return { type: 'pending', sending: decision.variables }
  }
  if (superseded) return { type: 'superseded' }
  if (expired) return { type: 'expired' }
  return { type: 'waiting', error: decision?.error ?? null }
}

/** An unreadable time counts as passed: the server answers expired for it anyway. */
function hasExpired(expiresAt: string, now: number): boolean {
  return !(Date.parse(expiresAt) > now)
}

// setTimeout's 32-bit limit: a longer delay would fire at once.
const MAX_DELAY = 2 ** 31 - 1

/** Whether `expiresAt` has passed, turning true when it does. */
function useExpired(expiresAt: string): boolean {
  const deadline = Date.parse(expiresAt)
  const [now, setNow] = useState(() => Date.now())
  const expired = hasExpired(expiresAt, now)
  useEffect(() => {
    if (expired) return
    // A timer that fires early, at the limit or a little before the deadline, only looks again.
    const timer = setTimeout(() => setNow(Date.now()), Math.min(deadline - now, MAX_DELAY))
    return () => clearTimeout(timer)
  }, [deadline, now, expired])
  return expired
}

/**
 * The state of the proposed action `confirmation` on its card, and `decide`,
 * which sends the user's decision. Nothing is written until a confirmation;
 * a repeated request answers the same outcome, so a decision only waits while
 * its request runs. `onDecided` runs when the answer arrives, before the state
 * shows it, and a `done` answer refreshes the ticket that was written.
 */
export function useProposedAction(
  conversationId: string,
  confirmation: Confirmation,
  superseded: boolean,
  options: { onDecided: () => void },
): { state: ProposedActionState; decide: (choice: Choice) => void } {
  const queryClient = useQueryClient()
  const { proposalId, expiresAt } = confirmation
  const expired = useExpired(expiresAt)
  const decision = useMutation({
    mutationKey: [...DECISION_KEY, proposalId],
    // A rejection answers the outcome decided first too: done after a lost confirmation response.
    mutationFn: (choice: Choice): Promise<ProposalOutcome> =>
      api<ProposalOutcome>(
        decisionPath(choice === 'confirm' ? CONFIRM_PATH : REJECT_PATH, conversationId, proposalId),
        { method: 'POST' },
      ),
    onSuccess: (outcome) => {
      options.onDecided()
      if (outcome.type === 'done') refreshTicket(queryClient, outcome.reference)
    },
  })
  return { state: stateOf(decision, superseded, expired), decide: decision.mutate }
}

/** The proposed actions a later one replaced, whichever turn proposed them. */
export function replacedProposals(turns: Turn[]): Set<string> {
  return new Set(turns.flatMap((turn) => turn.confirmations.flatMap((event) => event.supersedes)))
}

/**
 * Counts, when called, the proposed actions in `turns` whose state is
 * `waiting`, read from each one's latest decision as its card reads it.
 */
export function useWaitingProposals(turns: Turn[]): () => number {
  const decisions = useMutationState({
    filters: { mutationKey: DECISION_KEY },
    select: (mutation) => ({
      proposalId: mutation.options.mutationKey?.at(-1),
      sent: mutation.mutationId,
      // Every mutation under the key is a decision of `useProposedAction`.
      decision: mutation.state as Decision,
    }),
  })
  return () => {
    // A proposal's newest decision, the one its card shows; mutation ids grow with each one sent.
    const latest = new Map<unknown, { sent: number; decision: Decision }>()
    for (const { proposalId, sent, decision } of decisions) {
      if (sent > (latest.get(proposalId)?.sent ?? -1)) latest.set(proposalId, { sent, decision })
    }
    const replaced = replacedProposals(turns)
    const now = Date.now()
    return turns
      .flatMap((turn) => turn.confirmations)
      .filter(
        ({ proposalId, expiresAt }) =>
          stateOf(
            latest.get(proposalId)?.decision,
            replaced.has(proposalId),
            hasExpired(expiresAt, now),
          ).type === 'waiting',
      ).length
  }
}
