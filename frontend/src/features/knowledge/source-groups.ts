import { sameHeadings } from './knowledge-labels.ts'
import type { KnowledgeResult } from './use-knowledge.ts'

/**
 * One source a search found: an article or a resolved ticket, with every
 * chunk of it among the results. `best` is the nearest, whose section and text
 * the row leads with; `otherSections` are the other sections of the same
 * article that matched, nearest first, each named once by its headings.
 */
export interface SourceGroup {
  best: KnowledgeResult
  otherSections: string[][]
}

/**
 * The search returns chunks, nearest first, and a long article can bring
 * several of its sections. The reader looks for sources, so each one becomes a
 * single entry at the place of its nearest chunk.
 */
export function groupBySource(results: KnowledgeResult[]): SourceGroup[] {
  const groups = new Map<string, SourceGroup>()
  for (const result of results) {
    const key = `${result.kind}:${result.sourceId}`
    const group = groups.get(key)
    if (group === undefined) {
      groups.set(key, { best: result, otherSections: [] })
    } else if (
      result.headings.length > 0 &&
      !sameHeadings(result.headings, group.best.headings) &&
      !group.otherSections.some((headings) => sameHeadings(headings, result.headings))
    ) {
      group.otherSections.push(result.headings)
    }
  }
  return [...groups.values()]
}
