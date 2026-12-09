import { useEffect, useRef, useState, type MouseEvent } from 'react'
import { Box, Link, Text } from '@chakra-ui/react'
import { useTranslation } from 'react-i18next'

/** One of the article's top-level sections: its heading's id and text. */
export interface OutlineEntry {
  anchor: string
  text: string
}

const LABEL_ID = 'article-outline-label'

/** The id of an empty element after the article's last line, which the outline watches for the article's end. */
export const ARTICLE_END_ID = 'article-end'

/** A section whose heading has passed this share of the viewport's height, from the top, is being read. */
const READING_LINE = 0.3

/** The keys that scroll the page; any other key leaves a section picked in the outline marked. */
const SCROLL_KEYS = new Set(['ArrowUp', 'ArrowDown', 'PageUp', 'PageDown', 'Home', 'End', ' '])

/**
 * "On this page": the article's top-level sections as links, the one being
 * read marked. A link scrolls to its heading and moves the focus there without
 * touching the URL's hash, which a search uses to mark the section it matched.
 */
export function ArticleOutline(props: { entries: OutlineEntry[] }) {
  const { t } = useTranslation('knowledge')
  const { current, choose } = useCurrentSection(props.entries)

  const goTo = (event: MouseEvent, anchor: string) => {
    const heading = document.getElementById(anchor)
    if (heading === null) return
    event.preventDefault()
    choose(anchor)
    heading.scrollIntoView({ block: 'start' })
    heading.tabIndex = -1
    heading.focus({ preventScroll: true })
  }

  return (
    <Box as="nav" aria-labelledby={LABEL_ID}>
      <Text
        id={LABEL_ID}
        fontFamily="mono"
        fontSize="11px"
        lineHeight="16px"
        fontWeight="600"
        letterSpacing="0.06em"
        textTransform="uppercase"
        color="fg.muted"
        mb="8px"
      >
        {t('article.outline')}
      </Text>
      <Box as="ul" listStyleType="none" display="flex" flexDirection="column" gap="8px">
        {props.entries.map((entry) => {
          const isCurrent = entry.anchor === current
          return (
            <li key={entry.anchor}>
              <Link
                href={`#${entry.anchor}`}
                onClick={(event) => goTo(event, entry.anchor)}
                aria-current={isCurrent ? 'true' : undefined}
                data-label={entry.text}
                // Inline-flex with a hidden semibold copy below, so the marked entry is as wide as it
                // always is and marking it never rewraps the list.
                display="inline-flex"
                flexDirection="column"
                alignItems="flex-start"
                fontSize="14px"
                lineHeight="1.4"
                color={isCurrent ? 'fg' : 'fg.muted'}
                fontWeight={isCurrent ? 'semibold' : 'normal'}
                textDecoration="none"
                _hover={{ color: 'fg', textDecoration: 'underline' }}
                focusRingColor="accent.focusRing"
                _after={{
                  content: 'attr(data-label)',
                  fontWeight: 'semibold',
                  height: '0',
                  overflow: 'hidden',
                  visibility: 'hidden',
                }}
              >
                {entry.text}
              </Link>
            </li>
          )
        })}
      </Box>
    </Box>
  )
}

/**
 * The anchor of the last section whose heading has passed the reading line,
 * or `''` above the first. The shell scrolls its main column rather than the
 * document, so a heading crossing the line, seen against the viewport, is
 * what tells when to look again. Once the article's end is on screen, the last
 * section on screen is current, as the last ones may never reach the line. A
 * section picked in the outline stays current
 * until the reader scrolls on their own: near the article's end the page cannot
 * scroll its heading up to the line.
 */
function useCurrentSection(entries: OutlineEntry[]) {
  const [current, setCurrent] = useState('')
  const chosen = useRef('')

  useEffect(() => {
    // A pick belongs to the entries it was made in: another article starts at the reading line.
    chosen.current = ''
    const headings = entries
      .map((entry) => document.getElementById(entry.anchor))
      .filter((heading) => heading !== null)
    if (headings.length === 0) return
    const end = document.getElementById(ARTICLE_END_ID)
    const update = () => {
      if (chosen.current !== '') return
      const atEnd = end !== null && end.getBoundingClientRect().top <= window.innerHeight
      const line = window.innerHeight * (atEnd ? 1 : READING_LINE)
      let passed = ''
      for (const heading of headings) {
        if (heading.getBoundingClientRect().top <= line) passed = heading.id
      }
      setCurrent(passed)
    }
    const observer = new IntersectionObserver(update, {
      rootMargin: `0px 0px -${(1 - READING_LINE) * 100}% 0px`,
    })
    for (const heading of headings) observer.observe(heading)
    const endObserver = new IntersectionObserver(update)
    if (end !== null) endObserver.observe(end)
    // The reader's own scrolling, unlike the scroll a pick causes, hands the mark back to the reading line.
    // Only a key that scrolls does: Tab from the picked heading moves the focus, not the article.
    const release = (event: Event) => {
      if (chosen.current === '') return
      if (event instanceof KeyboardEvent && !SCROLL_KEYS.has(event.key)) return
      chosen.current = ''
      update()
    }
    const inputs = ['wheel', 'touchmove', 'keydown'] as const
    for (const input of inputs) window.addEventListener(input, release, { passive: true })
    return () => {
      observer.disconnect()
      endObserver.disconnect()
      for (const input of inputs) window.removeEventListener(input, release)
    }
  }, [entries])

  const choose = (anchor: string) => {
    chosen.current = anchor
    setCurrent(anchor)
  }
  return { current, choose }
}
