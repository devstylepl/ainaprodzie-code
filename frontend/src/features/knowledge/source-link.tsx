import { Link, Text, type LinkProps } from '@chakra-ui/react'
import { Link as RouterLink } from 'react-router'
import { articlePath } from './knowledge-labels.ts'
import type { KnowledgeOrigin } from './knowledge-origin.ts'
import type { KnowledgeResult } from './use-knowledge.ts'

/**
 * A source's title, linking to the source: an article to its page at the
 * section that matched, a ticket to its ticket page after its reference number
 * in monospace. `origin` goes with the link, for the back links of the page it
 * opens.
 */
export function SourceLink(
  props: Omit<LinkProps, 'children'> & {
    source: Pick<KnowledgeResult, 'kind' | 'sourceId' | 'title' | 'headings'>
    origin?: KnowledgeOrigin
  },
) {
  const { source, origin, ...link } = props
  const ticket = source.kind === 'TICKET'
  return (
    <Link
      asChild
      color="accent.fg"
      textDecoration="underline"
      textDecorationThickness="1.5px"
      textUnderlineOffset="3px"
      {...link}
    >
      <RouterLink
        to={ticket ? `/tickets/${source.sourceId}` : articlePath(source.sourceId, source.headings)}
        state={origin}
      >
        {ticket && (
          <>
            <Text
              as="span"
              fontFamily="mono"
              fontSize="0.875em"
              letterSpacing="0.02em"
              whiteSpace="nowrap"
            >
              {source.sourceId}
            </Text>{' '}
          </>
        )}
        {source.title}
      </RouterLink>
    </Link>
  )
}
