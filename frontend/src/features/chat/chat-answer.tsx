import { useContext, useMemo } from 'react'
import { Box, Link } from '@chakra-ui/react'
import Markdown, { type Components } from 'react-markdown'
import { Link as RouterLink } from 'react-router'
import { Prose } from '../../components/ui/prose.tsx'
import { answerPlugins } from './answer-links.ts'
import { CitationContext, type CitationLinks } from './chat-citations.ts'
import { REFERENCE_LINK_STYLE } from '../tickets/reference-style.ts'
import { caretBlink } from './chat-motion.ts'

/**
 * A citation: `[2]` in the text, named "Source 2: …" for a screen reader. It
 * is an in-page link, so the history and the router stay out of it; following
 * it moves the focus to the source's row. Pointing at it or focusing it marks
 * the row. Its padding makes the target about 24px each way, past the 19px
 * of `[2]`, and keeps citations written side by side (`[1][2]`) apart; the
 * end margin takes the trailing half back, so punctuation still follows `]`.
 */
function CitationLink(props: { number: number; href: string; label: string }) {
  const links = useContext(CitationContext)
  const { number } = props
  return (
    <Link
      href={props.href}
      aria-label={props.label}
      data-citation={number}
      color="accent.fg"
      textDecoration="underline"
      textUnderlineOffset="2px"
      px="4px"
      py="2px"
      me="-4px"
      onClick={(event) => {
        event.preventDefault()
        links?.onFollow(number)
      }}
      onPointerEnter={() => links?.onPreview(number)}
      onPointerLeave={() => links?.onPreview(null)}
      onFocus={() => links?.onPreview(number)}
      onBlur={() => links?.onPreview(null)}
    >
      [{number}]
    </Link>
  )
}

const COMPONENTS: Components = {
  a: ({ node, href, children, ...rest }) => {
    const citation = node?.properties.dataCitation
    if (typeof citation === 'number' && href !== undefined) {
      return <CitationLink number={citation} href={href} label={String(rest['aria-label'] ?? '')} />
    }
    // Every other link is a ticket reference, so it reads as the queue's reference numbers do.
    return (
      <Link asChild {...REFERENCE_LINK_STYLE}>
        <RouterLink to={href ?? '/'}>{children}</RouterLink>
      </Link>
    )
  },
  // A wide table scrolls inside the answer instead of widening the panel.
  table: ({ children }) => (
    <Box data-scroll="x" overflowX="auto" maxW="full">
      <table>{children}</table>
    </Box>
  ),
}

// While the answer is being written, a caret follows its last word: at the end
// of the last block, or of the last item when the answer ends in a list.
const CARET = {
  content: '""',
  display: 'inline-block',
  w: '2px',
  h: '1em',
  ms: '2px',
  verticalAlign: '-0.15em',
  borderRadius: '1px',
  bg: 'accent.solid',
  ...caretBlink,
}

/**
 * One answer as the model wrote it, in Markdown, re-rendered as tokens arrive.
 * Raw HTML is dropped, never rendered. The model's reasoning goes through it
 * too, in the quieter `reasoning` tone; `compact` leaves no space between
 * blocks, for a window that must hold whole lines.
 */
export function ChatAnswer(props: {
  text: string
  writing?: boolean
  tone?: 'answer' | 'reasoning'
  compact?: boolean
  /** The sources the answer can cite, once their rows are on screen; until then `[n]` stays text. */
  citations?: CitationLinks
}) {
  const { citations } = props
  const reasoning = props.tone === 'reasoning'
  const plugins = useMemo(() => answerPlugins(citations?.targets), [citations?.targets])
  return (
    <Prose
      data-writing={props.writing ? '' : undefined}
      fontSize={reasoning ? '13px' : '14px'}
      lineHeight={reasoning ? '20px' : '1.55'}
      color={reasoning ? 'fg.muted' : undefined}
      css={{
        '&[data-writing] > :is(p, h1, h2, h3, h4, blockquote):last-child::after': CARET,
        '&[data-writing] > :is(ul, ol):last-child > li:last-child::after': CARET,
        '& > * + *': { mt: props.compact ? '0' : '8px' },
        ...(props.compact ? { '& li + li': { mt: '0' } } : {}),
        '& h1, & h2, & h3, & h4': { fontWeight: 'bold', fontSize: reasoning ? '13px' : '15px' },
      }}
    >
      <CitationContext.Provider value={citations ?? null}>
        <Markdown
          skipHtml
          remarkPlugins={plugins.remarkPlugins}
          rehypePlugins={plugins.rehypePlugins}
          components={COMPONENTS}
        >
          {props.text}
        </Markdown>
      </CitationContext.Provider>
    </Prose>
  )
}
