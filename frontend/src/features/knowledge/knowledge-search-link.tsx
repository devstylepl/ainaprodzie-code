import { Button } from '@chakra-ui/react'
import { Link as RouterLink } from 'react-router'
import { useTranslation } from 'react-i18next'
import type { KnowledgeOrigin } from './knowledge-origin.ts'
import { MAX_QUERY_LENGTH } from './use-knowledge.ts'

/**
 * Support staff's way from a ticket to the knowledge base: the search, already
 * asked with the ticket's title, for a known fix before answering; the
 * results and the articles opened from them lead back to the ticket. The one
 * place the ticket page knows about the knowledge base (knowledge ADR 0001).
 */
export function KnowledgeSearchLink(props: { reference: string; title: string }) {
  const { t } = useTranslation('knowledge')
  const query = props.title.trim().slice(0, MAX_QUERY_LENGTH)
  return (
    <Button asChild variant="outline" size="xs">
      <RouterLink
        to={`/knowledge?${new URLSearchParams({ query }).toString()}`}
        state={{ knowledgeTicket: props.reference } satisfies KnowledgeOrigin}
      >
        {t('ticketLink')}
      </RouterLink>
    </Button>
  )
}
