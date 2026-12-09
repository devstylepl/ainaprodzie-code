import { useId } from 'react'
import { Box, Flex, Text } from '@chakra-ui/react'
import { useTranslation } from 'react-i18next'
import { SuggestionButton } from '../../components/ui/suggestion-button.tsx'
import type { SessionUser } from '../auth/use-auth.ts'
import { useCustomerTicketCounts, useTicketCounts } from '../tickets/use-tickets.ts'
import { riseIn } from './chat-motion.ts'

type Role = SessionUser['roles'][number]

/** A question to ask in one tap, with the count its words carry. */
type Prompt = { key: string; count?: number }

/** One ticket question, then a knowledge question and a write. */
const PROMPT_KEYS: Record<Role, { ticket: string; examples: string[] }> = {
  USER: { ticket: 'prompts.USER.waiting', examples: ['prompts.USER.plan', 'prompts.USER.raise'] },
  SUPPORT: {
    ticket: 'prompts.SUPPORT.organization',
    examples: ['prompts.SUPPORT.twoFactor', 'prompts.SUPPORT.note'],
  },
}

/** Questions about the ticket open beside the chat, which the question is sent with. */
const TICKET_PROMPT_KEYS: Record<Role, string[]> = {
  USER: ['ticketPrompts.USER.status'],
  SUPPORT: [
    'ticketPrompts.SUPPORT.summary',
    'ticketPrompts.SUPPORT.waiting',
    'ticketPrompts.SUPPORT.similar',
    'ticketPrompts.SUPPORT.assign',
  ],
}

/** As often as the ticket list beside the chat refetches the same counts. */
const REFRESH_MS = 60_000

/**
 * The tickets waiting for the reader's answer, counted by the criteria the
 * chat's ticket search can repeat, so the answer lists as many as the question
 * names: support staff's live breaches (its `deadlineBefore` now) and a
 * customer's tickets waiting for customer (its status). The other desk counts
 * have no such criterion. `pending` holds the questions back until the counts
 * settle, so none is swapped for another under the reader's pointer.
 */
function useWaitingWork(roles: Role[], enabled: boolean) {
  const support = enabled && roles.includes('SUPPORT')
  const customer = enabled && roles.includes('USER')
  const desk = useTicketCounts({ enabled: support, refetchInterval: REFRESH_MS })
  const organization = useCustomerTicketCounts({ enabled: customer, refetchInterval: REFRESH_MS })
  const work: Partial<Record<Role, Prompt>> = {}
  if (support && desk.data?.pastDeadline) {
    work.SUPPORT = { key: 'waiting.SUPPORT', count: desk.data.pastDeadline }
  }
  if (customer && organization.data?.waitingForCustomer) {
    work.USER = { key: 'waiting.USER', count: organization.data.waitingForCustomer }
  }
  return { pending: (support && desk.isPending) || (customer && organization.isPending), work }
}

/**
 * The empty conversation: what the chat is for, and questions the reader's
 * role would ask, about the open ticket when there is one. Without one, the
 * tickets waiting for the reader's answer lead, in place of the role's ticket
 * question, and the examples follow under "Or ask".
 */
export function ChatPrompts(props: {
  roles: Role[]
  onTicket: boolean
  onAsk: (question: string) => void
}) {
  const { t } = useTranslation('chat')
  const groupId = useId()
  const { pending, work } = useWaitingWork(props.roles, !props.onTicket)

  // A role newer than this bundle has no prompts rather than another role's.
  const known = props.roles.flatMap((role) => {
    const prompts = (PROMPT_KEYS as Record<string, (typeof PROMPT_KEYS)[Role] | undefined>)[role]
    return prompts ? [{ role, ...prompts }] : []
  })
  const waiting = known.flatMap(({ role }) => work[role] ?? [])
  const toPrompt = (key: string): Prompt => ({ key })
  const groups: { label?: string; prompts: Prompt[] }[] = props.onTicket
    ? [
        {
          prompts: props.roles
            .flatMap(
              (role) => (TICKET_PROMPT_KEYS as Record<string, string[] | undefined>)[role] ?? [],
            )
            .map(toPrompt),
        },
      ]
    : waiting.length > 0
      ? [
          { label: t('waiting.label'), prompts: waiting },
          { label: t('waiting.orAsk'), prompts: known.flatMap((p) => p.examples).map(toPrompt) },
        ]
      : [{ prompts: known.flatMap((p) => [p.ticket, ...p.examples]).map(toPrompt) }]

  let index = 0
  return (
    <Box pt="4px">
      <Text as="h3" fontWeight="bold" color="fg">
        {t('empty.title')}
      </Text>
      <Text fontSize="14px" color="fg.muted" mt="2px" textWrap="pretty">
        {t('empty.hint')}
      </Text>
      {!pending &&
        groups.map((group, groupIndex) => {
          const labelId = `${groupId}-${groupIndex}`
          return (
            <Box key={labelId} mt="16px">
              {group.label && (
                <Text
                  id={labelId}
                  fontFamily="mono"
                  fontSize="11px"
                  lineHeight="16px"
                  fontWeight="600"
                  letterSpacing="0.06em"
                  textTransform="uppercase"
                  color="fg.muted"
                  mb="6px"
                >
                  {group.label}
                </Text>
              )}
              <Flex
                as="ul"
                aria-labelledby={group.label ? labelId : undefined}
                direction="column"
                // 10px apart, so each button's 3px shadow keeps clear of the next.
                gap="10px"
                listStyleType="none"
                m="0"
                p="0"
              >
                {group.prompts.map(({ key, count }) => {
                  const question = t(key, { count })
                  return (
                    <li key={key}>
                      <SuggestionButton
                        {...riseIn(120 + index++ * 60)}
                        onClick={() => props.onAsk(question)}
                      >
                        {question}
                      </SuggestionButton>
                    </li>
                  )
                })}
              </Flex>
            </Box>
          )
        })}
    </Box>
  )
}
