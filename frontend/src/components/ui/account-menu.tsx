import { useState } from 'react'
import { Box, Button, Flex, Popover, Portal, Text, VisuallyHidden } from '@chakra-ui/react'
import { useTranslation } from 'react-i18next'
import { Link as RouterLink } from 'react-router'
import type { SessionUser } from '../../features/auth/use-auth.ts'
import { CallerAffiliation } from '../../features/organization/caller-affiliation.tsx'
import type { AppLanguage } from '../../i18n/index.ts'
import { Chip } from './chip.tsx'
import { LanguageSelector } from './language-selector.tsx'
import { ProblemText } from './problem-text.tsx'

type Role = SessionUser['roles'][number]

const ROLE_LABEL_KEYS: Record<Role, string> = {
  USER: 'shell.roles.USER',
  SUPPORT: 'shell.roles.SUPPORT',
}

/**
 * Who is signed in: the name with its role chips, the email and the
 * affiliation, one line each, read as one sentence ("Signed in as Sam Support,
 * Support staff …") rather than a run of words, aligned to the header's trailing edge or, in
 * the account menu, to the leading one. It keeps the affiliation's 240px slot,
 * and every line truncates inside it, so a long name never pushes the header.
 */
export function AccountSummary(props: { user: SessionUser; align: 'start' | 'end' }) {
  const { t } = useTranslation('common')
  const { user } = props
  return (
    <Flex direction="column" w="240px" maxW="100%" textAlign={props.align} fontSize="14px">
      <Flex justify={props.align === 'end' ? 'flex-end' : 'flex-start'} align="center" gap="6px">
        <Text as="span" minW="0" truncate>
          <VisuallyHidden>{t('shell.signedInAs')} </VisuallyHidden>
          {user.displayName}
        </Text>
        <VisuallyHidden>,</VisuallyHidden>
        {user.roles.map((role) => (
          <Box as="span" key={role} flexShrink="0">
            <Chip tone="ink">
              {/* A role newer than this bundle shows its raw code, not a wrong label. */}
              {ROLE_LABEL_KEYS[role] ? t(ROLE_LABEL_KEYS[role]) : role}
            </Chip>
          </Box>
        ))}
      </Flex>
      <Text as="small" display="block" color="fg.muted" fontSize="12px" truncate>
        {user.email}
      </Text>
      <CallerAffiliation id={user.id} roles={user.roles} />
    </Flex>
  )
}

/**
 * Below `xl` the header has no room for who is signed in, the language switch,
 * support staff's Settings link and Sign out, so one button named after the
 * user opens them in a popover. Escape and a click outside close it and return
 * the focus to the button; following the Settings link closes it too.
 */
export function AccountMenu(props: {
  user: SessionUser
  /** Support staff's link to the settings, `current` on that page. */
  settings: { current: boolean } | undefined
  onLanguageChange: (language: AppLanguage) => void
  onLogout: () => void
  logoutPending: boolean
  logoutError: string | undefined
}) {
  const { t } = useTranslation('common')
  const { t: tChat } = useTranslation('chat')
  const [open, setOpen] = useState(false)
  const name = t('shell.account', { name: props.user.displayName })
  return (
    <Popover.Root
      open={open}
      onOpenChange={(details) => setOpen(details.open)}
      positioning={{ placement: 'bottom-end' }}
      lazyMount
      unmountOnExit
    >
      <Popover.Trigger asChild>
        <Button
          type="button"
          variant="outline"
          // A size smaller on a phone, as the chat toggle beside it.
          size={{ base: 'xs', sm: 'sm' }}
          flexShrink="1"
          minW="0"
          maxW="240px"
          gap="8px"
          aria-label={name}
        >
          <Text as="span" minW="0" truncate>
            {props.user.displayName}
          </Text>
          <ChevronMark />
        </Button>
      </Popover.Trigger>
      <Portal>
        <Popover.Positioner>
          <Popover.Content
            bg="bg.panel"
            borderWidth="ink"
            borderColor="border.control"
            borderRadius="control"
            boxShadow="raised"
            w="auto"
            maxW="calc(100dvw - 32px)"
            aria-label={name}
          >
            <Popover.Body p="16px">
              <AccountSummary user={props.user} align="start" />
              <Flex
                align="center"
                justify="space-between"
                gap="16px"
                mt="12px"
                pt="12px"
                borderTopWidth="1px"
                borderColor="border"
                fontSize="14px"
              >
                <Text as="span" aria-hidden="true">
                  {t('language.label')}
                </Text>
                <LanguageSelector onLanguageChange={props.onLanguageChange} />
              </Flex>
              {props.settings && (
                <Box mt="12px" pt="12px" borderTopWidth="1px" borderColor="border">
                  <Button asChild variant="outline" size="sm" w="full">
                    <RouterLink
                      to="/settings"
                      aria-current={props.settings.current ? 'page' : undefined}
                      onClick={() => setOpen(false)}
                    >
                      {tChat('settings.link')}
                    </RouterLink>
                  </Button>
                </Box>
              )}
              <Box mt="12px" pt="12px" borderTopWidth="1px" borderColor="border">
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  w="full"
                  disabled={props.logoutPending}
                  onClick={props.onLogout}
                >
                  {t('shell.logout')}
                </Button>
                <ProblemText error={props.logoutError} />
              </Box>
            </Popover.Body>
          </Popover.Content>
        </Popover.Positioner>
      </Portal>
    </Popover.Root>
  )
}

/** The caret after the account button's name, saying it opens something. */
function ChevronMark() {
  return (
    <Box as="span" display="inline-flex" flexShrink="0" color="fg.muted" aria-hidden="true">
      <svg
        viewBox="0 0 12 12"
        width="12"
        height="12"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.5"
        strokeLinecap="round"
        strokeLinejoin="round"
      >
        <path d="M3 4.5l3 3 3-3" />
      </svg>
    </Box>
  )
}
