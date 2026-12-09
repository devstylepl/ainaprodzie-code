import type { Element, ElementContent, Root, RootContent } from 'hast'
import remarkGfm from 'remark-gfm'
import remarkParse from 'remark-parse'
import remarkRehype from 'remark-rehype'
import { unified, type PluggableList } from 'unified'
import { REFERENCE } from './ticket-references.ts'

/** A citation marker in an answer's text, such as [2]. */
export const CITATION = /\[(\d+)\]/g

/** What a citation in the answer needs to point at its source's row. */
export interface Citation {
  /** The row's id, which the link's `href` names. */
  id: string
  /** The link's accessible name, such as "Source 2: Single sign-on". */
  label: string
}

const NO_TARGETS: ReadonlyMap<number, Citation> = new Map()

function ticketLink(reference: string): Element {
  return {
    type: 'element',
    tagName: 'a',
    properties: { href: `/tickets/${reference}` },
    children: [{ type: 'text', value: reference }],
  }
}

function citationLink(number: number, target: Citation): Element {
  return {
    type: 'element',
    tagName: 'a',
    properties: { href: `#${target.id}`, dataCitation: number, ariaLabel: target.label },
    children: [{ type: 'text', value: `[${number}]` }],
  }
}

const REFERENCE_OR_CITATION = new RegExp(`${REFERENCE.source}|${CITATION.source}`, 'g')

const isCitation = (node: ElementContent) =>
  node.type === 'element' && node.properties.dataCitation !== undefined

/**
 * A run of citations (`[1][2]`, `[1] [2]`) goes into one span that does not
 * break, with the word before it, so no line starts with a citation cut off
 * from what it cites. The word goes inside because Chrome breaks at the edge
 * of a `nowrap` span even after a no-break space.
 */
function keepCitationsTogether(nodes: ElementContent[]): ElementContent[] {
  const kept: ElementContent[] = []
  let run: ElementContent[] = []
  let gap: ElementContent[] = []
  const endRun = () => {
    if (run.length > 0) {
      kept.push({
        type: 'element',
        tagName: 'span',
        properties: { dataCitations: '', style: 'white-space: nowrap' },
        children: run,
      })
    }
    kept.push(...gap)
    run = []
    gap = []
  }
  for (const node of nodes) {
    if (isCitation(node)) {
      const before = kept.at(-1)
      if (run.length === 0 && before?.type === 'text') {
        const word = /\S+\s*$/.exec(before.value)
        if (word) {
          before.value = before.value.slice(0, word.index)
          run.push({ type: 'text', value: word[0] })
          if (before.value === '') kept.pop()
        }
      }
      run.push(...gap, node)
      gap = []
    } else if (run.length > 0 && node.type === 'text' && node.value.trim() === '') {
      gap.push(node)
    } else {
      endRun()
      kept.push(node)
    }
  }
  endRun()
  return kept
}

/** Ticket references and the citations of a known source become links; any other text stays text. */
function linkify(value: string, targets: ReadonlyMap<number, Citation>): ElementContent[] {
  const nodes: ElementContent[] = []
  let start = 0
  for (const match of value.matchAll(REFERENCE_OR_CITATION)) {
    const number = match[1] === undefined ? undefined : Number(match[1])
    const target = number === undefined ? undefined : targets.get(number)
    if (number !== undefined && target === undefined) continue
    if (match.index > start) nodes.push({ type: 'text', value: value.slice(start, match.index) })
    nodes.push(
      number !== undefined && target !== undefined
        ? citationLink(number, target)
        : ticketLink(match[0]),
    )
    start = match.index + match[0].length
  }
  if (start < value.length) nodes.push({ type: 'text', value: value.slice(start) })
  return keepCitationsTogether(nodes)
}

// GFM's footnote section brings an English "Footnotes" heading (styled by a
// class this app does not define) and "↩" back-references, both links once
// unwrapped would leave as stray text.
const isFootnoteChrome = (node: Element) =>
  node.properties.dataFootnoteBackref !== undefined || node.properties.id === 'footnote-label'

/**
 * The model's links and images go (a link keeps its text), GFM's autolinked
 * addresses included, and every ticket reference left in the text becomes a
 * link to the ticket view. A `[n]` that names a source of the turn becomes a
 * link to that source's row, unless it is code; any other stays text. So each
 * link in the answer is one the SPA made, and none points off the app. The
 * ticket view checks visibility, so a link to a ticket the reader may not see
 * is a 404.
 */
function rewrite<T extends RootContent>(nodes: T[], targets: ReadonlyMap<number, Citation>): T[] {
  return nodes.flatMap((node): T[] => {
    if (node.type === 'text') return linkify(node.value, targets) as T[]
    if (node.type !== 'element') return [node]
    if (node.tagName === 'img' || isFootnoteChrome(node)) return []
    const children = rewrite(node.children, node.tagName === 'code' ? NO_TARGETS : targets)
    return node.tagName === 'a' ? (children as T[]) : [{ ...node, children }]
  })
}

function rehypeAnswerLinks(targets: ReadonlyMap<number, Citation>) {
  return (tree: Root) => {
    tree.children = rewrite(tree.children, targets)
  }
}

/**
 * The plugins an answer's Markdown goes through, `targets` being the sources
 * it can cite by number: one list for its rendering and for its citations
 * alike, so the two cannot parse or link it differently.
 */
export function answerPlugins(targets: ReadonlyMap<number, Citation> = NO_TARGETS): {
  remarkPlugins: PluggableList
  rehypePlugins: PluggableList
} {
  return { remarkPlugins: [remarkGfm], rehypePlugins: [[rehypeAnswerLinks, targets]] }
}

function linkedNumbers(nodes: RootContent[], numbers: Set<number>): Set<number> {
  for (const node of nodes) {
    if (node.type !== 'element') continue
    const citation = node.properties.dataCitation
    if (typeof citation === 'number') numbers.add(citation)
    linkedNumbers(node.children, numbers)
  }
  return numbers
}

/**
 * The numbers an answer cites: those its rendering links to a source, found
 * by the same parse and the same links, so a source listed as cited is always
 * one the answer points at.
 */
export function citedNumbers(answer: string, targets: ReadonlyMap<number, Citation>): Set<number> {
  const { remarkPlugins, rehypePlugins } = answerPlugins(targets)
  const processor = unified()
    .use(remarkParse)
    .use(remarkPlugins)
    // As `react-markdown` parses: raw HTML stays in the tree, and the answer's rendering skips it.
    .use(remarkRehype, { allowDangerousHtml: true })
    .use(rehypePlugins)
  const tree = processor.runSync(processor.parse(answer))
  return linkedNumbers(tree.children, new Set())
}
