import { useEffect, useState, type FormEvent } from 'react'
import { Box, Button, Flex, Link, Text, VisuallyHidden } from '@chakra-ui/react'
import { Link as RouterLink, useLocation, useSearchParams } from 'react-router'
import { useTranslation } from 'react-i18next'
import { fallbackErrorKey, ProblemError } from '../../api/errors.ts'
import { EmptyState } from '../../components/ui/empty-state.tsx'
import { FieldInput, FormField } from '../../components/ui/form-field.tsx'
import { PageHeader } from '../../components/ui/page-header.tsx'
import { Panel } from '../../components/ui/panel.tsx'
import { ProblemText } from '../../components/ui/problem-text.tsx'
import { SuggestionButton } from '../../components/ui/suggestion-button.tsx'
import { useSession } from '../auth/use-auth.ts'
import { BackToTicket } from './back-to-ticket.tsx'
import { originTicket, type KnowledgeOrigin } from './knowledge-origin.ts'
import { KnowledgeResultRow } from './knowledge-result.tsx'
import { groupBySource } from './source-groups.ts'
import { MAX_QUERY_LENGTH, useKnowledgeSearch } from './use-knowledge.ts'

const SEARCH_ID = 'knowledge-search'

const EXAMPLE_KEYS = {
  support: ['examples.support.escalation', 'examples.support.priority', 'examples.support.sla'],
  customer: ['examples.customer.plan', 'examples.customer.sso', 'examples.customer.export'],
}

/**
 * The query a URL holds, under the API's parameter name. One the API would
 * refuse, blank or too long, counts as none, so an edited link never turns
 * into a 422.
 */
function urlQuery(search: URLSearchParams): string {
  const query = search.get('query')?.trim() ?? ''
  return query.length > MAX_QUERY_LENGTH ? '' : query
}

/**
 * `/knowledge`: one search field kept in the URL and the sources nearest to it
 * that the signed-in user may read. The same query gives a customer of one
 * organization, a customer of another and support staff three different lists
 * (knowledge ADR 0002).
 */
export function KnowledgePage() {
  const { t } = useTranslation('knowledge')
  const { t: tCommon } = useTranslation('common')
  const session = useSession().data
  const userId = session?.id ?? ''
  const isSupport = session?.roles.includes('SUPPORT') === true
  const [searchParams, setSearchParams] = useSearchParams()
  const query = urlQuery(searchParams)
  const results = useKnowledgeSearch(userId, query)
  const ticket = originTicket(useLocation().state)

  // A search that changes nothing writes nothing; a new one is a new history entry, so back returns to the last.
  // The ticket the search started from stays with every search after it.
  const onSearch = (next: string) => {
    if (next === query) return
    const state: KnowledgeOrigin | undefined = ticket ? { knowledgeTicket: ticket } : undefined
    setSearchParams(next ? { query: next } : {}, { state })
  }

  const clearSearch = () => {
    onSearch('')
    document.getElementById(SEARCH_ID)?.focus()
  }

  // One live region that stays mounted, so a screen reader hears how a search
  // ended; the visible states below carry no role of their own.
  let announcement = ''
  let content
  if (query === '') {
    content = (
      <EmptyState title={t('start.title')} titleAs="h2">
        <Text>{t('start.body')}</Text>
        <Flex direction="column" gap="10px" mt="16px" w="full" maxW="480px">
          {EXAMPLE_KEYS[isSupport ? 'support' : 'customer'].map((key) => (
            <SuggestionButton key={key} onClick={() => onSearch(t(key))}>
              {t(key)}
            </SuggestionButton>
          ))}
        </Flex>
      </EmptyState>
    )
  } else if (results.isPending || (results.isPlaceholderData && results.data.length === 0)) {
    // The previous search's empty list is no answer to this one: it says nothing about the new query.
    announcement = tCommon('loading')
    content = (
      <Text color="fg.muted" textAlign="center" py="36px">
        {tCommon('loading')}
      </Text>
    )
  } else if (results.isLoadingError) {
    const unavailable = results.error instanceof ProblemError && results.error.status === 503
    content = (
      <ProblemText
        flush
        error={unavailable ? t('unavailable') : tCommon(fallbackErrorKey(results.error))}
        onRetry={() => void results.refetch()}
        retrying={results.isFetching}
      />
    )
  } else if (results.data.length === 0) {
    announcement = t('empty.title')
    content = (
      <EmptyState
        title={t('empty.title')}
        titleAs="h2"
        action={
          isSupport ? (
            <Button type="button" variant="outline" onClick={clearSearch}>
              {t('empty.clear')}
            </Button>
          ) : (
            <Button asChild variant="outline">
              <RouterLink to="/tickets/new">{t('empty.raiseTicket')}</RouterLink>
            </Button>
          )
        }
      >
        <Text maxW="60ch" textWrap="pretty">
          {t(isSupport ? 'empty.body.support' : 'empty.body.customer', { query })}
        </Text>
      </EmptyState>
    )
  } else {
    const groups = groupBySource(results.data)
    const stale = results.isPlaceholderData
    const count = t('results.count', { count: groups.length })
    // The results come nearest first, so a loose first source means every one is loose (knowledge ADR 0011).
    const loose = groups[0].best.match === 'LOOSE'
    // While a new search runs, the count and the note are the previous search's, so neither is announced.
    announcement = stale
      ? tCommon('loading')
      : loose
        ? `${count}. ${t('results.loose.title')}`
        : count
    content = (
      // The previous search's answer (its count, its note and its sources) stays until the new one answers,
      // faded as a whole so no part of it is read as the new one's.
      <Box
        aria-busy={stale}
        data-stale={stale || undefined}
        opacity={stale ? 0.55 : 1}
        transition="opacity 150ms ease-out"
      >
        <Text
          as="h2"
          fontFamily="mono"
          fontSize="11px"
          lineHeight="16px"
          fontWeight="600"
          letterSpacing="0.06em"
          textTransform="uppercase"
          color="fg.muted"
          mb={loose ? '4px' : '12px'}
        >
          {count}
        </Text>
        {loose && (
          <Text fontSize="14px" color="fg" maxW="60ch" textWrap="pretty" mb="16px">
            <Text as="span" fontWeight="semibold">
              {t('results.loose.title')}
            </Text>{' '}
            {t(isSupport ? 'results.loose.body.support' : 'results.loose.body.customer')}
            {!isSupport && (
              <>
                {' '}
                <Link
                  asChild
                  color="accent.fg"
                  fontWeight="semibold"
                  textDecoration="underline"
                  textDecorationThickness="1.5px"
                  textUnderlineOffset="3px"
                >
                  <RouterLink to="/tickets/new">{t('empty.raiseTicket')}</RouterLink>
                </Link>
              </>
            )}
          </Text>
        )}
        <Box as="ul">
          {groups.map((group) => (
            <KnowledgeResultRow
              key={`${group.best.kind}:${group.best.sourceId}`}
              group={group}
              origin={{
                knowledgeSearch: searchParams.toString(),
                knowledgeTicket: ticket || undefined,
              }}
            />
          ))}
        </Box>
      </Box>
    )
  }

  return (
    <>
      <PageHeader
        title={t('title')}
        subtitle={t(isSupport ? 'intro.support' : 'intro.customer')}
        actions={ticket ? <BackToTicket reference={ticket} /> : undefined}
      />
      <Panel>
        <KnowledgeSearchForm query={query} onSearch={onSearch} />
      </Panel>
      <Panel>
        <VisuallyHidden role="status">{announcement}</VisuallyHidden>
        {content}
      </Panel>
    </>
  )
}

/** Whether a key typed into `target` belongs to the text there rather than to a page shortcut. */
function typesText(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) return false
  return target.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName)
}

/**
 * The search box holds a draft until it is submitted. A query the URL brings
 * (back, a pasted link, an example) replaces the draft; the box stays mounted,
 * so a search keeps the keyboard focus where it was. `/` anywhere on the page
 * outside a text field brings the focus back to it, as in most search tools.
 */
function KnowledgeSearchForm(props: { query: string; onSearch: (query: string) => void }) {
  const { t } = useTranslation('knowledge')
  const [draft, setDraft] = useState(props.query)
  const [urlQuery, setUrlQuery] = useState(props.query)
  if (props.query !== urlQuery) {
    setUrlQuery(props.query)
    setDraft(props.query)
  }

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key !== '/' || event.ctrlKey || event.metaKey || event.altKey) return
      if (typesText(event.target)) return
      const input = document.getElementById(SEARCH_ID)
      if (!(input instanceof HTMLInputElement)) return
      event.preventDefault()
      input.focus()
      input.select()
    }
    document.addEventListener('keydown', onKeyDown)
    return () => document.removeEventListener('keydown', onKeyDown)
  }, [])

  const onSubmit = (event: FormEvent) => {
    event.preventDefault()
    props.onSearch(draft.trim())
  }

  return (
    <Flex as="form" role="search" onSubmit={onSubmit} gap="12px" align="flex-end">
      <Box flex="1" minW="0">
        <FormField id={SEARCH_ID} label={t('search.label')}>
          {(aria) => (
            // The key that brings the focus here, shown as a key cap at the field's end while the field is
            // empty and unfocused (from `lg`, where a keyboard is likely); `aria-keyshortcuts` says it to a
            // screen reader. Laid over the field, so showing and hiding it moves nothing.
            <Box
              position="relative"
              css={{
                '&:has(input:focus) kbd, &:has(input:not(:placeholder-shown)) kbd': {
                  visibility: 'hidden',
                },
              }}
            >
              <FieldInput
                {...aria}
                type="search"
                name="query"
                value={draft}
                maxLength={MAX_QUERY_LENGTH}
                placeholder={t('search.placeholder')}
                aria-keyshortcuts="/"
                pe={{ lg: '40px' }}
                onChange={(event) => setDraft(event.target.value)}
              />
              <Text
                as="kbd"
                aria-hidden="true"
                display={{ base: 'none', lg: 'block' }}
                position="absolute"
                top="50%"
                insetEnd="11px"
                transform="translateY(-50%)"
                pointerEvents="none"
                minW="20px"
                textAlign="center"
                px="5px"
                borderWidth="1px"
                borderColor="border"
                borderRadius="stamp"
                fontFamily="mono"
                fontSize="12px"
                lineHeight="18px"
                color="fg.muted"
              >
                /
              </Text>
            </Box>
          )}
        </FormField>
      </Box>
      <Button type="submit" colorPalette="accent">
        {t('search.submit')}
      </Button>
    </Flex>
  )
}
