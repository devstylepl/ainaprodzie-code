import { Button, type ButtonProps } from '@chakra-ui/react'
import { Link as RouterLink } from 'react-router'
import { useTranslation } from 'react-i18next'
import type { KnowledgeOrigin } from './knowledge-origin.ts'

/**
 * Back to the results a source was opened from (`search`, their query string),
 * keeping the ticket they were searched for; to the knowledge base's start,
 * named so, when there are none.
 */
export function BackToResults(props: {
  search: string
  ticket: string
  size?: ButtonProps['size']
}) {
  const { t } = useTranslation('knowledge')
  return (
    <Button asChild variant="outline" size={props.size}>
      <RouterLink
        to={props.search ? `/knowledge?${props.search}` : '/knowledge'}
        state={
          props.ticket ? ({ knowledgeTicket: props.ticket } satisfies KnowledgeOrigin) : undefined
        }
      >
        {t(props.search ? 'article.backToResults' : 'article.back')}
      </RouterLink>
    </Button>
  )
}
