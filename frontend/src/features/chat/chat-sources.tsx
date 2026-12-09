import { Box, Grid, Text, VisuallyHidden } from '@chakra-ui/react'
import { useTranslation } from 'react-i18next'
import { activeLanguage } from '../../i18n/index.ts'
import { formatDay, headingPath } from '../knowledge/knowledge-labels.ts'
import { SourceLink } from '../knowledge/source-link.tsx'
import type { KnowledgeResult } from '../knowledge/use-knowledge.ts'
import type { NumberedSource } from './chat-citations.ts'
import { markFade, riseIn } from './chat-motion.ts'

/**
 * The sources under an answer: the chunks the knowledge base searches found,
 * as the tool returned them, never as the model wrote them (knowledge ADR
 * 0005), each linking to its article or its ticket. The ones the answer cites
 * are its sources, under the numbers it cites them by; the rest follow,
 * quieter and unnumbered, as what the search also found, so a source the
 * answer never leaned on does not read as evidence for it, and its number does
 * not read as out of order after the cited ones.
 */
export function ChatSources(props: {
  rows: NumberedSource[]
  /** The number of the row a citation points at or has just led to. */
  marked: number | null
}) {
  const { t } = useTranslation('chat')
  const answered = props.rows.filter((row) => row.cited)
  const found = props.rows.filter((row) => !row.cited)
  if (props.rows.length === 0) return null

  return (
    <Box>
      {answered.length > 0 && (
        <SourceGroup
          label={t('sources.label')}
          listLabel={t('sources.listLabel')}
          rows={answered}
          marked={props.marked}
        />
      )}
      {found.length > 0 && (
        <SourceGroup
          label={t('sources.otherLabel')}
          listLabel={t('sources.otherListLabel')}
          quiet
          rows={found}
          marked={props.marked}
        />
      )}
    </Box>
  )
}

const ROW_INSET = '6px'

function SourceGroup(props: {
  label: string
  listLabel: string
  quiet?: boolean
  rows: NumberedSource[]
  marked: number | null
}) {
  return (
    <Box mt={props.quiet ? '12px' : undefined} _first={{ mt: '0' }}>
      <Text
        fontFamily="mono"
        fontSize="11px"
        lineHeight="16px"
        fontWeight={props.quiet ? 'normal' : '600'}
        letterSpacing="0.06em"
        textTransform="uppercase"
        color="fg.muted"
        mb="4px"
        ps={ROW_INSET}
      >
        {props.label}
      </Text>
      <Box
        as="ol"
        aria-label={props.listLabel}
        listStyleType="none"
        borderTopWidth="ink"
        borderColor="border.control"
        fontSize="13px"
      >
        {props.rows.map(({ number, source, id }, index) => (
          <SourceRow
            key={number}
            id={id}
            number={number}
            source={source}
            quiet={props.quiet}
            marked={props.marked === number}
            delay={index * 40}
          />
        ))}
      </Box>
    </Box>
  )
}

/** The number (a cited source's only), the title linking to the source, then the section and where it comes from. */
function SourceRow(props: {
  id: string
  number: number
  source: KnowledgeResult
  quiet?: boolean
  marked: boolean
  delay: number
}) {
  const { t, i18n } = useTranslation('knowledge')
  const { t: tChat } = useTranslation('chat')
  const { source } = props
  const origin = source.collection ?? t('kind.TICKET')
  return (
    <Grid
      as="li"
      // A citation moves the focus here, so the row is focusable by script only.
      id={props.id}
      tabIndex={-1}
      data-number={props.number}
      data-marked={props.marked ? '' : undefined}
      position="relative"
      templateColumns={props.quiet ? 'minmax(0, 1fr)' : '24px minmax(0, 1fr)'}
      columnGap="6px"
      py="6px"
      // The mark fills the row, so the text keeps off its edges; the group's label shares the inset.
      px={ROW_INSET}
      borderBottomWidth="1px"
      borderBottomStyle="dashed"
      borderColor="border"
      css={[{ '&[data-marked]': { bg: 'bg.muted' } }, markFade]}
      _focusVisible={{
        outline: '2px solid',
        outlineColor: 'accent.focusRing',
        outlineOffset: '-2px',
      }}
      {...riseIn(props.delay)}
    >
      {!props.quiet && (
        <Text as="span" color="fg.muted" fontFamily="mono" lineHeight="20px">
          <span aria-hidden="true">[{props.number}]</span>
          <VisuallyHidden>{tChat('sources.number', { number: props.number })}</VisuallyHidden>
        </Text>
      )}
      <Box minW="0">
        <SourceLink
          source={source}
          fontWeight={props.quiet ? 'medium' : 'semibold'}
          lineHeight="20px"
          overflowWrap="anywhere"
          // The row is one tap target: the link stretches over it.
          css={{ _before: { content: '""', position: 'absolute', inset: '0' } }}
        />
        {source.headings.length > 0 && (
          <Text color="fg" truncate>
            {headingPath(source.headings)}
          </Text>
        )}
        <Text color="fg.muted">
          {origin} · {t('updated', { date: formatDay(activeLanguage(i18n), source.updatedOn) })}
        </Text>
      </Box>
    </Grid>
  )
}
