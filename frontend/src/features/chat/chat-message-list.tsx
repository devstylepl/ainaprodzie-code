import { useLayoutEffect, useState } from 'react'
import { Box, Flex, Link, Text, VisuallyHidden } from '@chakra-ui/react'
import { useTranslation } from 'react-i18next'
import { Link as RouterLink } from 'react-router'
import { ProblemText } from '../../components/ui/problem-text.tsx'
import { ChatAnswer } from './chat-answer.tsx'
import { useTurnCitations } from './chat-citations.ts'
import { fadeIn, riseIn } from './chat-motion.ts'
import { ChatReasoning } from './chat-reasoning.tsx'
import { ChatSources } from './chat-sources.tsx'
import { ChatTicketRows } from './chat-ticket-rows.tsx'
import { ChatTrace } from './chat-trace.tsx'
import { ProposalCard } from './proposal-card.tsx'
import { replacedProposals } from './proposals.ts'
import { namedTickets } from './ticket-references.ts'
import type { Turn, TurnError } from './use-chat-stream.ts'
import { useSmoothText } from './use-smooth-text.ts'

const ERROR_KEYS: Record<TurnError, string> = {
  'rate-limited': 'errors.rate-limited',
  unavailable: 'errors.unavailable',
  timeout: 'errors.timeout',
  'guardrails-blocked': 'errors.guardrails-blocked',
  'turn-budget-exceeded': 'errors.turn-budget-exceeded',
  failed: 'errors.failed',
  request: 'errors.request',
}

/**
 * The conversation so far. It is a polite live region, busy while an answer
 * streams and until it is fully on screen, so a screen reader reads the answer
 * once it is complete rather than word by word.
 */
export function ChatMessageList(props: {
  conversationId: string
  /** Whether the signed-in user is support staff, which a proposed comment's copy follows. */
  supportStaff: boolean
  turns: Turn[]
  onRetry: () => void
}) {
  const [revealing, setRevealing] = useState(false)
  const busy = props.turns.at(-1)?.status === 'streaming' || revealing
  const superseded = replacedProposals(props.turns)
  return (
    <Flex role="log" aria-live="polite" aria-busy={busy} direction="column" gap="16px">
      {props.turns.map((turn, index) => {
        const last = index === props.turns.length - 1
        return (
          <ChatTurn
            key={turn.id}
            conversationId={props.conversationId}
            supportStaff={props.supportStaff}
            superseded={superseded}
            turn={turn}
            onRetry={last ? props.onRetry : undefined}
            onRevealing={last ? setRevealing : undefined}
          />
        )
      })}
    </Flex>
  )
}

function ChatTurn(props: {
  conversationId: string
  supportStaff: boolean
  superseded: Set<string>
  turn: Turn
  onRetry?: () => void
  onRevealing?: (revealing: boolean) => void
}) {
  const { t } = useTranslation('chat')
  const { t: tCommon } = useTranslation('common')
  const { turn, onRevealing } = props
  const streaming = turn.status === 'streaming'
  const answer = useSmoothText(turn.answer, streaming || turn.status === 'answered')
  const writing = streaming || answer.revealing

  // Before paint, so the log never shows as settled between the stream's end and the reveal's start.
  useLayoutEffect(() => {
    onRevealing?.(answer.revealing)
    return () => onRevealing?.(false)
  }, [onRevealing, answer.revealing])

  // A ticket a card of this turn shows is not drawn a second time as a row.
  const onCards = new Set(
    turn.confirmations.flatMap(({ action }) =>
      action.operation === 'raise' ? [] : [action.reference],
    ),
  )

  const settled = !writing && (turn.status === 'answered' || turn.status === 'stopped')
  const citations = useTurnCitations(turn, settled)

  // An error code newer than this bundle reads as the generic failure, not as another code's message.
  const errorKey =
    turn.status === 'error'
      ? (ERROR_KEYS as Record<string, string | undefined>)[turn.error]
      : undefined
  // The guardrail would refuse the same question again and the same work would spend the turn budget again, so
  // only a changed question is worth asking.
  const retryable =
    turn.status === 'error' &&
    turn.error !== 'guardrails-blocked' &&
    turn.error !== 'turn-budget-exceeded'

  return (
    <Flex direction="column" gap="8px">
      <Flex direction="column" align="flex-end" gap="4px">
        <Box
          maxW="85%"
          bg="bg.subtle"
          borderWidth="ink"
          borderColor="border.control"
          borderRadius="control"
          px="12px"
          py="8px"
          fontSize="14px"
          whiteSpace="pre-wrap"
          overflowWrap="anywhere"
          transformOrigin="bottom right"
          {...riseIn()}
        >
          <VisuallyHidden>{t('speaker.you')}: </VisuallyHidden>
          {turn.question}
        </Box>
        {/* The page moves on while the conversation stays, so each question keeps the ticket "this" meant. */}
        {turn.openTicket !== undefined && (
          <Link
            asChild
            color="fg.muted"
            fontFamily="mono"
            fontSize="11px"
            fontWeight="600"
            letterSpacing="0.06em"
            textTransform="uppercase"
            textDecoration="underline"
            textUnderlineOffset="3px"
            {...riseIn()}
          >
            <RouterLink to={`/tickets/${turn.openTicket}`}>
              {t('askedOn', { reference: turn.openTicket })}
            </RouterLink>
          </Link>
        )}
      </Flex>
      <ChatTrace turn={turn} />
      <ChatReasoning turn={turn} />
      {answer.text !== '' && (
        <Box {...fadeIn}>
          <VisuallyHidden>{t('speaker.chat')}: </VisuallyHidden>
          <ChatAnswer text={answer.text} writing={writing} citations={citations.links} />
        </Box>
      )}
      {/* Once the answer is all on screen, so nothing below the text moves while it is written. A stopped
          answer keeps both, as its text may already name a ticket or cite a source. */}
      {settled && (
        <>
          <ChatTicketRows
            tickets={namedTickets(turn.answer, turn.tickets).filter(
              (ticket) => !onCards.has(ticket.reference),
            )}
          />
          <ChatSources rows={citations.rows} marked={citations.marked} />
        </>
      )}
      {/* After the answer, which tells the user what the cards wait for. */}
      {!writing &&
        turn.confirmations.map((confirmation) => (
          <ProposalCard
            key={confirmation.proposalId}
            conversationId={props.conversationId}
            confirmation={confirmation}
            superseded={props.superseded.has(confirmation.proposalId)}
            supportStaff={props.supportStaff}
          />
        ))}
      {turn.status === 'stopped' && (
        <Text fontSize="13px" color="fg.muted" {...riseIn()}>
          {t('stopped')}
        </Text>
      )}
      {turn.status === 'error' && (
        <Box {...riseIn()}>
          <ProblemText
            error={errorKey ? t(errorKey) : tCommon('errors.generic')}
            onRetry={retryable ? props.onRetry : undefined}
          />
        </Box>
      )}
    </Flex>
  )
}
