import type { ReactNode } from 'react'
import { Text } from '@chakra-ui/react'

/**
 * `neutral`: an ink outline on a sheet (status, role, internal note). `ink`: filled
 * ink, for the one priority that cannot wait. `danger`: filled red, for a live SLA breach only.
 */
export type ChipTone = 'neutral' | 'ink' | 'danger'

const TONES: Record<ChipTone, { bg: string; color: string; borderColor: string }> = {
  neutral: { bg: 'bg.panel', color: 'fg', borderColor: 'border.control' },
  ink: { bg: 'fg', color: 'bg.panel', borderColor: 'fg' },
  danger: { bg: 'red.solid', color: 'red.contrast', borderColor: 'red.solid' },
}

/** What only support staff may read: the internal note's amber paper under its dashed amber edge. */
const DASHED = { bg: 'amber.subtle', color: 'amber.fg', borderColor: 'amber.border' }

/**
 * A stamp beside a name or in a table cell: a role, a status, an internal-note marker.
 * Mono capitals on an ink line, so it carries its own fill onto any surface. A
 * `dashed` stamp marks what only support staff may read, drawn as an internal note is.
 * It never wraps unless `wrap` allows it, for a stamp that must fit a lane narrower than its words.
 */
export function Chip(props: {
  tone?: ChipTone
  dashed?: boolean
  children: ReactNode
  wrap?: boolean
}) {
  const tone = props.tone ?? 'neutral'
  const dashed = props.dashed === true
  return (
    <Text
      as="span"
      data-tone={tone}
      data-dashed={dashed || undefined}
      display="inline-block"
      {...(dashed ? DASHED : TONES[tone])}
      borderWidth="ink"
      borderStyle={dashed ? 'dashed' : 'solid'}
      borderRadius="stamp"
      px="6px"
      fontFamily="mono"
      fontSize="11px"
      // Its own line height, not the surrounding text's: 19px tall in all, so a chip on a
      // line of 14px text sits inside that line and a row with one is as tall as one without.
      lineHeight="16px"
      fontWeight="600"
      letterSpacing="0.06em"
      textTransform="uppercase"
      whiteSpace={props.wrap ? 'normal' : 'nowrap'}
      textAlign={props.wrap ? 'center' : undefined}
    >
      {props.children}
    </Text>
  )
}
