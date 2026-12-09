import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { Box, Flex, Grid, Heading, Text, type ButtonProps } from '@chakra-ui/react'
import Markdown from 'react-markdown'
import { useLocation, useParams } from 'react-router'
import { useTranslation } from 'react-i18next'
import remarkGfm from 'remark-gfm'
import { fallbackErrorKey, ProblemError } from '../../api/errors.ts'
import { Chip } from '../../components/ui/chip.tsx'
import { EmptyState, NotFoundMark } from '../../components/ui/empty-state.tsx'
import { PageHeader } from '../../components/ui/page-header.tsx'
import { Prose } from '../../components/ui/prose.tsx'
import { Panel } from '../../components/ui/panel.tsx'
import { ProblemText } from '../../components/ui/problem-text.tsx'
import { useArrived } from '../../components/ui/use-arrived.ts'
import { activeLanguage } from '../../i18n/index.ts'
import { useSession } from '../auth/use-auth.ts'
import { formatDay, sameHeadings, sectionAnchor } from './knowledge-labels.ts'
import { ARTICLE_END_ID, ArticleOutline } from './article-outline.tsx'
import { BackToResults } from './back-to-results.tsx'
import { BackToTicket } from './back-to-ticket.tsx'
import { originSearch, originTicket } from './knowledge-origin.ts'
import { useKnowledgeArticle, type KnowledgeArticle } from './use-knowledge.ts'
import { VisibilityBadge } from './visibility-badge.tsx'

const REMARK_PLUGINS = [remarkGfm]

/** The fragment as plain text; a malformed escape in an edited link counts as no target. */
function hashTarget(hash: string): string {
  try {
    return decodeURIComponent(hash.slice(1))
  } catch {
    return ''
  }
}

/**
 * `/knowledge/:id`: one article the signed-in user may read. One they may not
 * read is the same "not found" as one that does not exist.
 */
export function ArticlePage() {
  const { t } = useTranslation('knowledge')
  const { t: tCommon } = useTranslation('common')
  const id = useParams().id ?? ''
  const session = useSession().data
  const article = useKnowledgeArticle(session?.id ?? '', id)
  const state = useLocation().state
  const search = originSearch(state)
  const ticket = originTicket(state)

  const back = (size?: ButtonProps['size']) => (
    <BackToResults search={search} ticket={ticket} size={size} />
  )
  const actions = (
    <>
      {back()}
      {ticket && <BackToTicket reference={ticket} />}
    </>
  )

  if (article.isPending) {
    return (
      <Text role="status" color="fg.muted" textAlign="center" py="36px">
        {tCommon('loading')}
      </Text>
    )
  }
  if (article.isLoadingError) {
    if (article.error instanceof ProblemError && article.error.status === 404) {
      return (
        <Panel>
          <EmptyState
            icon={<NotFoundMark />}
            title={t('article.notFoundTitle')}
            headline
            action={
              <Flex gap="3" wrap="wrap" justify="center">
                {actions}
              </Flex>
            }
          >
            {t('article.notFoundBody')}
          </EmptyState>
        </Panel>
      )
    }
    return (
      <>
        <PageHeader title={t('title')} actions={actions} />
        <ProblemText
          error={tCommon(fallbackErrorKey(article.error))}
          onRetry={() => void article.refetch()}
          retrying={article.isFetching}
        />
      </>
    )
  }
  // The bar pinned over a scrolled article has room for one way back: to the ticket, when the search came from one.
  const compactBack = ticket ? <BackToTicket reference={ticket} size="xs" /> : back('xs')
  return <ArticleView article={article.data} actions={actions} compactBack={compactBack} />
}

// Clear of the pinned bar (48px tall) when a heading is scrolled to.
const HEADING_SCROLL_MARGIN = '64px'

/** Room for "On this page" beside 60ch of prose; narrower, the article reads alone. */
const OUTLINE_BESIDE = '@container article (min-width: 720px)'

/**
 * The article under its header. Once the header has scrolled away, as it has
 * when a search opened the article at a section, a slim bar pinned to the top
 * of the page keeps the title, who may read it and the way back in sight.
 */
function ArticleView(props: {
  article: KnowledgeArticle
  actions: ReactNode
  compactBack: ReactNode
}) {
  const { t, i18n } = useTranslation('knowledge')
  const { article } = props
  const arrived = useArrived()
  // A search result links to the section it matched (`#section-…`), which is opened and marked.
  const target = hashTarget(useLocation().hash)
  const headerEnd = useRef<HTMLDivElement>(null)
  const [pinned, setPinned] = useState(false)

  useEffect(() => {
    const element = headerEnd.current
    if (element === null) return
    const observer = new IntersectionObserver(([entry]) => setPinned(!entry.isIntersecting))
    observer.observe(element)
    return () => observer.disconnect()
  }, [])

  useEffect(() => {
    if (target === '') return
    const heading = document.getElementById(target)
    if (heading === null) return
    heading.scrollIntoView({ block: 'start' })
    // After the h1 took the arrival focus: the reader starts at the section they asked for.
    if (arrived) heading.focus({ preventScroll: true })
  }, [target, arrived])

  const blocks = useMemo(() => headedSections(article.sections), [article.sections])
  const outline = useMemo(
    () =>
      blocks.flatMap((block) =>
        block.headings
          .filter((heading) => heading.level === 'h2')
          .map((heading) => ({ anchor: heading.anchor, text: heading.text })),
      ),
    [blocks],
  )

  const visibility = (
    <VisibilityBadge visibility={article.visibility} organizationId={article.organizationId} />
  )

  return (
    <>
      <PageHeader
        title={article.title}
        subtitle={
          // Who may read it leads, as in the results row and the ticket's status line.
          <Flex as="span" align="center" wrap="wrap" columnGap="10px" rowGap="4px" fontSize="14px">
            {visibility}
            <span>{article.collection}</span>
            <span>
              {t('updated', { date: formatDay(activeLanguage(i18n), article.updatedOn) })}
            </span>
          </Flex>
        }
        actions={props.actions}
      />
      <Box ref={headerEnd} h="0" />
      {/* Takes no height of its own, so pinning it moves nothing; hidden, it is out of the tab order. */}
      <Box position="sticky" top="0" h="0" zIndex="1">
        <Flex
          data-pinned={pinned || undefined}
          aria-hidden={!pinned}
          visibility={pinned ? 'visible' : 'hidden'}
          opacity={pinned ? 1 : 0}
          transition="opacity 150ms ease-out, visibility 150ms"
          // Hung from the page's top edge, so nothing scrolls past above it.
          position="absolute"
          top="0"
          insetX="0"
          h="48px"
          align="center"
          gap="12px"
          px="16px"
          bg="bg.panel"
          borderWidth="ink"
          borderTopWidth="0"
          borderColor="border.control"
          borderBottomRadius="panel"
          boxShadow="raised"
        >
          <Text flex="1" minW="0" truncate fontSize="14px" fontWeight="semibold">
            {article.title}
          </Text>
          {visibility}
          {props.compactBack}
        </Flex>
      </Box>
      <Panel
        px={{ base: '20px', sm: '28px' }}
        py="24px"
        containerType="inline-size"
        containerName="article"
      >
        <Grid
          templateColumns="minmax(0, 1fr)"
          alignItems="start"
          css={{
            [OUTLINE_BESIDE]: {
              gridTemplateColumns: 'minmax(0, max-content) minmax(160px, 220px)',
              columnGap: '56px',
            },
          }}
        >
          <Prose
            // About 78 characters of 15px text: a `ch` is a digit, wider than the average letter.
            maxW="60ch"
            fontSize="15px"
            lineHeight="1.65"
            css={{
              '& p, & li': { textWrap: 'pretty' },
              '& p + p, & p + ul, & p + ol, & ul + p, & ol + p': { mt: '10px' },
              '& ul, & ol': { mt: '6px' },
              '& a': {
                color: 'accent.fg',
                textDecoration: 'underline',
                textDecorationThickness: '1.5px',
                textUnderlineOffset: '3px',
              },
            }}
          >
            {blocks.map((block, index) => {
              const matched = block.path.length > 0 && sectionAnchor(block.path) === target
              return (
                <Box
                  key={index}
                  data-matched={matched || undefined}
                  mt={index === 0 ? undefined : block.headings.length > 0 ? '22px' : '14px'}
                  {...(matched && {
                    bg: 'bg.muted',
                    borderRadius: 'control',
                    px: '14px',
                    mx: '-14px',
                    py: '12px',
                  })}
                >
                  {block.headings.map((heading, headingIndex) => {
                    const isTarget = heading.anchor === target
                    return (
                      <Flex
                        key={heading.anchor}
                        align="baseline"
                        wrap="wrap"
                        columnGap="8px"
                        mt={headingIndex === 0 ? undefined : '22px'}
                        mb="8px"
                      >
                        <Heading
                          id={heading.anchor}
                          as={heading.level}
                          tabIndex={isTarget ? -1 : undefined}
                          _focus={{ outline: 'none' }}
                          scrollMarginTop={HEADING_SCROLL_MARGIN}
                          fontSize={heading.level === 'h2' ? '18px' : '16px'}
                          fontWeight="bold"
                          lineHeight="1.3"
                          textWrap="balance"
                        >
                          {heading.text}
                        </Heading>
                        {matched && headingIndex === block.headings.length - 1 && (
                          <Chip>{t('article.matched')}</Chip>
                        )}
                      </Flex>
                    )
                  })}
                  {block.texts.map((text, textIndex) => (
                    <Box key={textIndex} mt={textIndex === 0 ? undefined : '10px'}>
                      <Markdown skipHtml remarkPlugins={REMARK_PLUGINS}>
                        {text}
                      </Markdown>
                    </Box>
                  ))}
                </Box>
              )
            })}
            <Box id={ARTICLE_END_ID} h="0" />
          </Prose>
          {outline.length > 1 && (
            // Kept in view below the pinned bar while the article scrolls past it.
            <Box
              display="none"
              position="sticky"
              top={HEADING_SCROLL_MARGIN}
              css={{ [OUTLINE_BESIDE]: { display: 'block' } }}
            >
              <ArticleOutline entries={outline} />
            </Box>
          )}
        </Grid>
      </Panel>
    </>
  )
}

type HeadingLevel = 'h2' | 'h3' | 'h4' | 'h5' | 'h6'

const LEVELS: HeadingLevel[] = ['h2', 'h3', 'h4', 'h5', 'h6']

/**
 * The article's sections under the headings that open them. A section split
 * for its length comes as consecutive sections under the same headings; they
 * are joined into one block under one heading. Each block opens only the
 * headings of its path not already open from the block before, so a
 * subsection opens its own. The article's title is the h1, so a path's first
 * heading is an h2. Each heading's id is the anchor of the path up to it,
 * which search results link to.
 */
function headedSections(sections: KnowledgeArticle['sections']) {
  const blocks: { path: string[]; headings: ArticleHeading[]; texts: string[] }[] = []
  let open: string[] = []
  for (const section of sections) {
    const path = section.headings
    const last = blocks.at(-1)
    if (last !== undefined && sameHeadings(last.path, path)) {
      last.texts.push(section.text)
      continue
    }
    let shared = 0
    while (shared < path.length && shared < open.length && path[shared] === open[shared]) shared++
    const headings = path.slice(shared).map((text, offset) => ({
      text,
      level: LEVELS[Math.min(shared + offset, LEVELS.length - 1)],
      anchor: sectionAnchor(path.slice(0, shared + offset + 1)),
    }))
    open = path
    blocks.push({ path, headings, texts: [section.text] })
  }
  return blocks
}

interface ArticleHeading {
  text: string
  level: HeadingLevel
  anchor: string
}
