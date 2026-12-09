import { Button, type ButtonProps } from '@chakra-ui/react'
import { Link as RouterLink } from 'react-router'
import { useTranslation } from 'react-i18next'

/** Back to the ticket support staff searched from, named by its reference. */
export function BackToTicket(props: { reference: string; size?: ButtonProps['size'] }) {
  const { t } = useTranslation('knowledge')
  return (
    <Button asChild variant="outline" size={props.size}>
      <RouterLink to={`/tickets/${encodeURIComponent(props.reference)}`}>
        {t('backToTicket', { reference: props.reference })}
      </RouterLink>
    </Button>
  )
}
