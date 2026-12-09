import { useTranslation } from 'react-i18next'
import { Chip } from '../../components/ui/chip.tsx'
import { useSession } from '../auth/use-auth.ts'
import { useOrganizations } from '../organization/use-organization.ts'
import type { KnowledgeVisibility } from './use-knowledge.ts'

const LABEL_KEYS: Record<KnowledgeVisibility, string> = {
  PUBLIC: 'visibility.PUBLIC',
  INTERNAL: 'visibility.INTERNAL',
  ORGANIZATION: 'visibility.ownOrganization',
}

/**
 * Who may read a source. A customer only ever sees their own organization's,
 * so it reads "Your organization"; support staff see every organization's and
 * get its name, or the bare word while the names load. The names are one
 * query, shared by every badge on the page. Internal text takes the internal
 * note's dashed edge, so it is not pasted into a public comment by mistake.
 */
export function VisibilityBadge(props: {
  visibility: KnowledgeVisibility
  organizationId: string | null
}) {
  const { t } = useTranslation('knowledge')
  const session = useSession().data
  const isSupport = session?.roles.includes('SUPPORT') === true
  const organizations = useOrganizations(session?.id ?? '', isSupport)
  const key = LABEL_KEYS[props.visibility] as string | undefined
  let label: string
  if (props.visibility === 'ORGANIZATION' && isSupport) {
    label =
      organizations.data?.find((organization) => organization.id === props.organizationId)?.name ??
      t('visibility.organization')
  } else {
    // A visibility newer than this bundle shows its raw code, not a wrong label.
    label = key ? t(key) : props.visibility
  }
  return (
    <Chip dashed={props.visibility === 'INTERNAL'}>
      <span data-visibility={props.visibility}>{label}</span>
    </Chip>
  )
}
