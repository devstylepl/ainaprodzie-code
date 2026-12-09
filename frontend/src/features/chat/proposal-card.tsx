import { useEffect, useId, useLayoutEffect, useRef, type ReactNode } from 'react'
import {
  Box,
  Button,
  chakra,
  Flex,
  Link,
  Spinner,
  Stack,
  Text,
  type ButtonProps,
} from '@chakra-ui/react'
import { useTranslation } from 'react-i18next'
import { Link as RouterLink } from 'react-router'
import { fallbackErrorKey } from '../../api/errors.ts'
import type { components } from '../../api/types.gen.ts'
import { Chip } from '../../components/ui/chip.tsx'
import { CommentSurface } from '../../components/ui/comment-surface.tsx'
import { WindowPanel } from '../../components/ui/window-panel.tsx'
import { REFERENCE_LINK_STYLE } from '../tickets/reference-style.ts'
import { CATEGORY_KEYS, label, STATUS_KEYS } from '../tickets/ticket-labels.ts'
import { refusalMessage } from '../tickets/ticket-problems.ts'
import { riseIn } from './chat-motion.ts'
import { CHAT_INPUT_ID } from './chat-shortcut.ts'
import { DrawnCheck } from './drawn-check.tsx'
import { useProposedAction } from './proposals.ts'
import type { Confirmation } from './use-chat-stream.ts'

type ProposedAction = Confirmation['action']
type ProposalOutcome = components['schemas']['ProposalOutcome']

/** A public comment and an internal note reach different readers, so they are different cards. */
type Kind = 'raise' | 'close' | 'comment' | 'note'

/**
 * The copy of a kind for the reader. Support staff answer many organizations, so
 * their public comment names its readers; a customer's goes to support from their
 * own organization, so their card names no readers and sends to support.
 */
type Copy = Kind | 'customerComment'

const KINDS: Record<ProposedAction['operation'], (action: ProposedAction) => Kind> = {
  raise: () => 'raise',
  close: () => 'close',
  comment: (action) => (action.operation === 'comment' && action.internal ? 'note' : 'comment'),
}

/** The code of a confirmation refused while support staff have stopped the chat's actions. */
const ACTIONS_STOPPED = 'chat-actions-stopped'

const OUTCOME_KEYS: Record<Exclude<ProposalOutcome['type'], 'done' | 'refused'>, string> = {
  rejected: 'proposal.outcome.rejected',
  conflict: 'proposal.outcome.conflict',
  superseded: 'proposal.outcome.superseded',
  expired: 'proposal.outcome.expired',
}

/**
 * A proposed action drawn from its typed fields and never from the model's
 * text, so the user confirms what the server will run (chat ADR 0012). The
 * ticket's title and status, and a comment's organization, are the ticket as
 * the server read it for the proposal, so the card names the ticket, and to
 * support staff a public comment's readers, as the comment form does; a
 * customer's card sends to support and names no readers. `data-outcome` is
 * the state `useProposedAction` gives: `waiting`, `pending` or the outcome's
 * type. The outcome is announced in the card's status line, and focus stays on
 * the card once its buttons are gone. A decided card that wrote nothing
 * recedes (`data-receded`): its fields turn Ink 2, whole and in place, so
 * the chat reads as a log of decisions while a done card stays the full record
 * of what was written. It is the course's window, lifted on the hard shadow
 * while it waits for the reader and laid flat once decided.
 */
export function ProposalCard(props: {
  conversationId: string
  confirmation: Confirmation
  superseded: boolean
  supportStaff: boolean
}) {
  const { t } = useTranslation('chat')
  const { t: tCommon } = useTranslation('common')
  const cardRef = useRef<HTMLDivElement>(null)
  const titleId = useId()
  const referenceId = useId()
  const ticketTitleId = useId()
  const { action } = props.confirmation
  const { state, decide } = useProposedAction(
    props.conversationId,
    props.confirmation,
    props.superseded,
    {
      // Before the buttons go, so focus moves to the card rather than falling to the page.
      onDecided: () => cardRef.current?.focus(),
    },
  )
  const pending = state.type === 'pending'
  const outcome = state.type === 'waiting' || pending ? undefined : state
  // The choice being sent, so its button shows the spinner and the other one is only disabled.
  const sending = pending ? state.sending : undefined
  const receded = outcome !== undefined && outcome.type !== 'done'

  // A card that arrives while the reader waits for it, in the empty question box or with focus
  // nowhere, takes the focus, so Tab reaches the decision past the card's own ticket link rather
  // than through the conversation; a reader already typing the next question keeps the box. Ctrl+K
  // brings the focus back to it.
  const arrivedWaiting = useRef(outcome === undefined)
  useEffect(() => {
    const active = document.activeElement
    const waiting =
      active === null ||
      active === document.body ||
      (active instanceof HTMLTextAreaElement && active.id === CHAT_INPUT_ID && active.value === '')
    if (arrivedWaiting.current && waiting) cardRef.current?.focus({ preventScroll: true })
  }, [])

  // Whether focus is on one of the card's buttons: an outcome that arrives without a click
  // (replaced or expired) removes them, and focus then stays on the card rather than falling to the page.
  // A layout effect, so focus moves in the commit that removes them, not after it.
  const focusInside = useRef(false)
  const shown = outcome?.type
  useLayoutEffect(() => {
    const card = cardRef.current
    if (shown === undefined || !focusInside.current || card === null) return
    if (!card.contains(document.activeElement)) card.focus()
  }, [shown])
  // An operation newer than this bundle has no fields to show, so it can only be rejected.
  const kind = (KINDS as Record<string, ((action: ProposedAction) => Kind) | undefined>)[
    action.operation
  ]?.(action)
  const ticket = kind && action.operation !== 'raise' ? action : undefined
  const copy: Copy | undefined =
    kind === 'comment' && !props.supportStaff ? 'customerComment' : kind
  const audience = action.operation === 'comment' ? { organization: action.organization } : {}

  return (
    <Box
      ref={cardRef}
      role="group"
      aria-labelledby={ticket ? `${titleId} ${referenceId} ${ticketTitleId}` : titleId}
      aria-busy={pending}
      tabIndex={-1}
      onFocus={(event) => {
        focusInside.current = event.target !== event.currentTarget
      }}
      onBlur={(event) => {
        // A removed button may blur with no target; that focus is still the card's to keep.
        if (event.relatedTarget !== null) focusInside.current = false
      }}
      data-operation={kind ?? action.operation}
      data-outcome={state.type}
      data-receded={receded || undefined}
      borderRadius="panel"
      fontSize="14px"
      outline="none"
      _focusVisible={{
        outline: '2px solid',
        outlineColor: 'accent.focusRing',
        outlineOffset: '2px',
      }}
      {...riseIn()}
    >
      <WindowPanel
        name={<span id={titleId}>{kind ? t(`proposal.kind.${kind}`) : action.operation}</span>}
        // Only while the card waits: a decided card is no longer a proposal.
        meta={outcome === undefined ? t('proposal.label') : undefined}
        raised={outcome === undefined}
        mb="0"
      >
        <Box px="16px" pt="12px" pb="14px">
          {ticket && (
            <Text data-testid="proposal-ticket" overflowWrap="anywhere">
              <Link asChild id={referenceId} {...REFERENCE_LINK_STYLE}>
                <RouterLink to={`/tickets/${ticket.reference}`}>{ticket.reference}</RouterLink>
              </Link>
              <span aria-hidden="true"> · </span>
              <span id={ticketTitleId}>{ticket.title}</span>{' '}
              <Chip>{label(tCommon, STATUS_KEYS, ticket.status)}</Chip>
            </Text>
          )}
          {(copy === 'comment' || copy === 'note') && (
            <Text fontSize="12px" color="fg.muted" mt="2px">
              {t(`proposal.audience.${copy}`, audience)}
            </Text>
          )}
          <ProposedFields action={action} receded={receded} supportStaff={props.supportStaff} />
          {/* Under a dashed Hairline, so the decision and its outcome never read as one more field. */}
          <Box
            mt="14px"
            pt="12px"
            borderTopWidth="1px"
            borderTopStyle="dashed"
            borderColor="border"
          >
            {outcome === undefined && (
              <>
                <Text fontSize="12px" color="fg.muted">
                  {/* A close cannot be undone, so its card says what the close dialog says. */}
                  {kind === 'close' ? tCommon('tickets.close.body') : t('proposal.waiting')}
                </Text>
                <Flex gap="8px" wrap="wrap" mt="8px">
                  {copy && (
                    <DecisionButton
                      colorPalette="accent"
                      disabled={pending}
                      sending={sending === 'confirm'}
                      onClick={() => decide('confirm')}
                    >
                      {t(`proposal.confirm.${copy}`, audience)}
                    </DecisionButton>
                  )}
                  <DecisionButton
                    variant="outline"
                    disabled={pending}
                    sending={sending === 'reject'}
                    onClick={() => decide('reject')}
                  >
                    {t('proposal.reject')}
                  </DecisionButton>
                </Flex>
                {state.type === 'waiting' && state.error && (
                  <Text role="alert" color="red.fg" fontSize="13px" mt="10px">
                    {tCommon(fallbackErrorKey(state.error))}
                  </Text>
                )}
              </>
            )}
            {/* Rendered from the start, so the outcome is announced when it arrives. */}
            <Box role="status">{outcome && <OutcomeLine outcome={outcome} kind={kind} />}</Box>
          </Box>
        </Box>
      </WindowPanel>
    </Box>
  )
}

/**
 * A decision's button, led by a spinner while that decision is sent. Both
 * faces of the label share one grid cell, so the button is as wide in each
 * state and nothing beside it moves; Chakra's `loading` would either hide the
 * label (without `loadingText`) or widen the button (with it). The reserved
 * spinner slot takes the place of part of the padding, so a button at rest
 * keeps the desk's 16px sides. The label the reader hears is the plain face,
 * faded out rather than hidden while sending. The button being sent stays in
 * full colour, as it is busy rather than unavailable; the other one is only
 * disabled.
 */
function DecisionButton(props: ButtonProps & { sending: boolean; children: string }) {
  const { sending, children, ...button } = props
  return (
    <Button
      type="button"
      size="sm"
      px="8px"
      aria-busy={sending || undefined}
      _disabled={sending ? { opacity: 1, cursor: 'progress' } : undefined}
      {...button}
    >
      <chakra.span display="inline-grid" placeItems="center">
        <chakra.span gridArea="1 / 1" opacity={sending ? 0 : 1}>
          {children}
        </chakra.span>
        <chakra.span
          aria-hidden="true"
          gridArea="1 / 1"
          display="inline-flex"
          alignItems="center"
          gap="6px"
          visibility={sending ? 'visible' : 'hidden'}
        >
          {/* An empty box of its size at rest, so an idle button runs no animation. */}
          {sending ? (
            <Spinner size="xs" color="currentColor" borderWidth="1.5px" />
          ) : (
            <chakra.span boxSize="12px" />
          )}
          {children}
        </chakra.span>
      </chakra.span>
    </Button>
  )
}

function OutcomeLine(props: { outcome: ProposalOutcome; kind: Kind | undefined }) {
  const { t } = useTranslation('chat')
  const { t: tCommon } = useTranslation('common')
  const { outcome } = props
  if (outcome.type === 'done') {
    return (
      <Text fontWeight="semibold">
        {/* The one outcome that wrote something carries the trace's check. */}
        <Box as="span" display="inline-block" verticalAlign="-1px" me="6px">
          <DrawnCheck />
        </Box>
        {props.kind ? t(`proposal.outcome.done.${props.kind}`) : ''}{' '}
        <Link asChild {...REFERENCE_LINK_STYLE}>
          <RouterLink to={`/tickets/${outcome.reference}`}>{outcome.reference}</RouterLink>
        </Link>
      </Text>
    )
  }
  if (outcome.type === 'refused') {
    // The chat refuses on its own while support staff have stopped its actions (chat ADR 0022).
    const reason =
      outcome.code === ACTIONS_STOPPED
        ? t('proposal.outcome.actionsStopped')
        : (refusalMessage(tCommon, outcome.code) ?? t('proposal.outcome.refusedReason'))
    return <Text color="fg.muted">{t('proposal.outcome.refused', { reason })}</Text>
  }
  // An outcome newer than this bundle reads as the generic failure, not as another outcome.
  const key = (OUTCOME_KEYS as Record<string, string | undefined>)[outcome.type]
  return <Text color="fg.muted">{key ? t(key) : tCommon('errors.generic')}</Text>
}

/**
 * The fields of the proposed action, or nothing (a close without a resolution),
 * so a card without fields keeps no gap for them. Receded fields are muted, not
 * clamped: the text stays whole, so what was not written can still be read and
 * asked again.
 */
function ProposedFields(props: {
  action: ProposedAction
  receded: boolean
  /** The reader writes the proposed comment, so it is drawn as their own would be. */
  supportStaff: boolean
}) {
  const { t } = useTranslation('chat')
  const { t: tCommon } = useTranslation('common')
  const { action } = props
  let fields: ReactNode = null
  switch (action.operation) {
    case 'raise':
      fields = (
        <FieldList
          fields={[
            [t('proposal.fields.title'), action.title],
            [t('proposal.fields.description'), action.description],
            [
              t('proposal.fields.category'),
              action.category
                ? label(tCommon, CATEGORY_KEYS, action.category)
                : t('proposal.fields.noCategory'),
            ],
          ]}
        />
      )
      break
    case 'close':
      if (action.resolution !== null) {
        fields = <FieldList fields={[[t('proposal.fields.resolution'), action.resolution]]} />
      }
      break
    case 'comment':
      fields = (
        <CommentSurface internal={action.internal} fromSupport={props.supportStaff}>
          <Text whiteSpace="pre-wrap" overflowWrap="anywhere">
            {action.body}
          </Text>
        </CommentSurface>
      )
      break
  }
  return (
    fields && (
      <Box mt="10px" color={props.receded ? 'fg.muted' : undefined}>
        {fields}
      </Box>
    )
  )
}

/** Each term over its value, as the panel is too narrow for a column of terms. */
function FieldList(props: { fields: Array<[string, ReactNode]> }) {
  return (
    <Stack as="dl" gap="8px">
      {props.fields.map(([name, value]) => (
        <Box key={name}>
          {/* A definition term as the facts list draws one: the mono label in Ink 2. */}
          <chakra.dt
            fontFamily="mono"
            fontSize="11px"
            fontWeight="600"
            lineHeight="16px"
            letterSpacing="0.06em"
            textTransform="uppercase"
            color="fg.muted"
            mb="2px"
          >
            {name}
          </chakra.dt>
          <chakra.dd whiteSpace="pre-wrap" overflowWrap="anywhere">
            {value}
          </chakra.dd>
        </Box>
      ))}
    </Stack>
  )
}
