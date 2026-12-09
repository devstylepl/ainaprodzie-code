import { Box, Flex, Grid, Link, Text, VisuallyHidden } from '@chakra-ui/react'
import { Link as RouterLink } from 'react-router'
import { useTranslation } from 'react-i18next'
import { activeLanguage } from '../../i18n/index.ts'
import { articlePath, formatDay, headingPath, plainExcerpt } from './knowledge-labels.ts'
import type { SourceGroup } from './source-groups.ts'
import type { KnowledgeOrigin } from './knowledge-origin.ts'
import { SourceLink } from './source-link.tsx'
import type { KnowledgeResult } from './use-knowledge.ts'
import { VisibilityBadge } from './visibility-badge.tsx'

// About 78 characters of 14px text (a `ch` is a digit, wider than the average letter); an
// excerpt read across the whole panel would run past 150.
const EXCERPT_MEASURE = '60ch'

/**
 * Room for who may read the source, the collection and the date in a column of
 * their own beside the excerpt, so the list's visibility reads down one edge.
 */
const META_BESIDE = '@container knowledge-result (min-width: 720px)'

/**
 * One source a search found, as a list item: its title linking to the article
 * at the section that matched, or to the ticket; the section, an excerpt (a
 * ticket's problem, then its resolution), the article's other sections that
 * matched, then who may read it, the collection and the update date, in a
 * column of their own where the row is wide enough. No score:
 * the order says which is nearest. `origin` goes with every link, for the back
 * links of the page it opens.
 */
export function KnowledgeResultRow(props: { group: SourceGroup; origin: KnowledgeOrigin }) {
  const { t, i18n } = useTranslation('knowledge')
  const { best, otherSections } = props.group
  const { origin } = props

  return (
    <Box
      as="li"
      listStyleType="none"
      py="14px"
      borderTopWidth="1px"
      borderTopStyle="dashed"
      borderColor="border"
      _first={{ borderTopWidth: '0', pt: '0' }}
      data-kind={best.kind}
      containerType="inline-size"
      containerName="knowledge-result"
    >
      <Grid
        templateColumns="minmax(0, 1fr)"
        // 14px, so the column's 60ch is the excerpt's measure.
        fontSize="14px"
        css={{
          [META_BESIDE]: {
            gridTemplateColumns: `minmax(0, ${EXCERPT_MEASURE}) 200px`,
            columnGap: '48px',
          },
        }}
      >
        <Box minW="0">
          <Text
            as="h3"
            fontSize="16px"
            fontWeight="semibold"
            lineHeight="1.35"
            overflowWrap="anywhere"
          >
            <SourceLink source={best} origin={origin} focusRingColor="accent.focusRing" />
          </Text>
          {best.headings.length > 0 && (
            <Text color="fg" fontSize="14px" fontWeight="medium" mt="2px" overflowWrap="anywhere">
              {headingPath(best.headings)}
            </Text>
          )}
          <Excerpt result={best} />
          {otherSections.length > 0 && (
            <Text as="div" fontSize="13px" color="fg.muted" mt="6px" maxW={EXCERPT_MEASURE}>
              {t('results.alsoMatched')}{' '}
              {/* Inline, each link followed by its dot, so a wrapped line ends on a dot rather than starting with one. */}
              <Box as="ul" display="inline" listStyleType="none">
                {otherSections.map((headings, index) => (
                  <Box as="li" key={JSON.stringify(headings)} display="inline">
                    <Link
                      asChild
                      color="accent.fg"
                      fontWeight="semibold"
                      textDecoration="underline"
                      textDecorationThickness="1.5px"
                      textUnderlineOffset="3px"
                      focusRingColor="accent.focusRing"
                    >
                      <RouterLink to={articlePath(best.sourceId, headings)} state={origin}>
                        {headingPath(headings)}
                        {/* Read out of the row, a section's name alone does not say which article it is in. */}
                        <VisuallyHidden>, {best.title}</VisuallyHidden>
                      </RouterLink>
                    </Link>
                    {index < otherSections.length - 1 && <span aria-hidden="true"> · </span>}
                  </Box>
                ))}
              </Box>
            </Text>
          )}
        </Box>
        <Flex
          align="center"
          wrap="wrap"
          columnGap="10px"
          rowGap="4px"
          mt="8px"
          fontSize="13px"
          color="fg.muted"
          css={{
            [META_BESIDE]: { flexDirection: 'column', alignItems: 'flex-start', mt: '2px' },
          }}
        >
          <VisibilityBadge visibility={best.visibility} organizationId={best.organizationId} />
          <Text as="span">{best.collection ?? t('kind.TICKET')}</Text>
          <Text as="span">
            {t('updated', { date: formatDay(activeLanguage(i18n), best.updatedOn) })}
          </Text>
        </Flex>
      </Grid>
    </Box>
  )
}

/**
 * The matched text as plain prose, three lines at most. A resolved ticket's
 * chunk holds the problem and, apart, how it was solved; the resolution is what
 * the reader came for, so it gets a label of its own and room for a whole one
 * (four lines, about 300 characters), while the problem keeps two.
 */
function Excerpt(props: { result: KnowledgeResult }) {
  const { t } = useTranslation('knowledge')
  const excerpt = {
    color: 'fg.muted',
    fontSize: '14px',
    lineHeight: '1.5',
    maxW: EXCERPT_MEASURE,
    textWrap: 'pretty',
  } as const
  const { text, resolution } = props.result
  if (resolution !== null) {
    return (
      <>
        <Text {...excerpt} mt="4px" lineClamp={2}>
          {plainExcerpt(text)}
        </Text>
        <Text {...excerpt} mt="2px" lineClamp={4}>
          <Text as="span" color="fg" fontWeight="semibold">
            {t('results.resolution')}
          </Text>{' '}
          {plainExcerpt(resolution)}
        </Text>
      </>
    )
  }
  return (
    <Text {...excerpt} mt="4px" lineClamp={3}>
      {plainExcerpt(text)}
    </Text>
  )
}
