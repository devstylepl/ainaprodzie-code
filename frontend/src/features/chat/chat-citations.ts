import { createContext, useCallback, useEffect, useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { KnowledgeResult } from '../knowledge/use-knowledge.ts'
import { citedNumbers, type Citation } from './answer-links.ts'
import type { Turn } from './use-chat-stream.ts'

/** A source under an answer, with the number the model cites it by and the id of its row. */
export interface NumberedSource {
  number: number
  source: KnowledgeResult
  id: string
  /** Whether the answer links to it. */
  cited: boolean
}

export interface CitationLinks {
  /** The sources the answer can cite, by number; a marker without one stays text. */
  targets: ReadonlyMap<number, Citation>
  /** The pointer or the focus is on a citation, or has left it. */
  onPreview: (number: number | null) => void
  /** The reader followed a citation. */
  onFollow: (number: number) => void
}

/** Provided by the answer to the citation links it renders. */
export const CitationContext = createContext<CitationLinks | null>(null)

// The turn is part of a row's id, as every turn numbers its sources from 1.
const sourceRowId = (turnId: number, number: number) => `source-${turnId}-${number}`

// A source's name as the answer's reader knows it: a ticket by its reference number first.
const sourceName = (source: Pick<KnowledgeResult, 'kind' | 'sourceId' | 'title'>) =>
  source.kind === 'TICKET' ? `${source.sourceId} ${source.title}` : source.title

const NOT_CITED: ReadonlySet<number> = new Set()

// How long the row a citation led to stays marked.
const FOLLOWED_MS = 1600

const reducedMotion = () => window.matchMedia('(prefers-reduced-motion: reduce)').matches

/**
 * Which source row a turn marks: the one a citation is pointed at or focused
 * on, else the one the reader just followed. `follow` moves the focus to the
 * row and scrolls it into view, within the conversation that scrolls.
 */
function useCitationMarks(turnId: number) {
  const [previewed, setPreviewed] = useState<number | null>(null)
  const [followed, setFollowed] = useState<number | null>(null)

  useEffect(() => {
    if (followed === null) return
    const timer = setTimeout(() => setFollowed(null), FOLLOWED_MS)
    return () => clearTimeout(timer)
  }, [followed])

  const follow = useCallback(
    (number: number) => {
      const row = document.getElementById(sourceRowId(turnId, number))
      if (row === null) return
      row.focus({ preventScroll: true })
      row.scrollIntoView({ block: 'nearest', behavior: reducedMotion() ? 'auto' : 'smooth' })
      setFollowed(number)
    },
    [turnId],
  )

  return { marked: previewed ?? followed, preview: setPreviewed, follow }
}

/**
 * A turn's citations: the links its answer gets and the rows of its sources,
 * each source under the number the search gave it. The answer cites exactly
 * the rows it links to, as both come from one rendering of its Markdown. The
 * links wait for the answer to settle, as the rows they point at do, so the
 * text never changes shape while it is written.
 */
export function useTurnCitations(turn: Pick<Turn, 'id' | 'sources' | 'answer'>, settled: boolean) {
  const { t } = useTranslation('chat')
  const marks = useCitationMarks(turn.id)
  const sources = useMemo(
    () =>
      turn.sources.flatMap((event) =>
        event.sources.map((source, index) => ({ number: event.firstNumber + index, source })),
      ),
    [turn.sources],
  )
  const targets = useMemo(
    () =>
      new Map(
        sources.map(({ number, source }) => [
          number,
          {
            id: sourceRowId(turn.id, number),
            label: t('sources.cite', { number, title: sourceName(source) }),
          },
        ]),
      ),
    [sources, turn.id, t],
  )
  const cited = useMemo(
    () => (settled ? citedNumbers(turn.answer, targets) : NOT_CITED),
    [settled, turn.answer, targets],
  )
  const rows: NumberedSource[] = useMemo(
    () =>
      sources.map(({ number, source }) => ({
        number,
        source,
        id: sourceRowId(turn.id, number),
        cited: cited.has(number),
      })),
    [sources, turn.id, cited],
  )
  const links: CitationLinks = useMemo(
    () => ({ targets, onPreview: marks.preview, onFollow: marks.follow }),
    [targets, marks.preview, marks.follow],
  )
  return { links: settled ? links : undefined, rows, marked: marks.marked }
}
