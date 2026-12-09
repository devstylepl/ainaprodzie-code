/**
 * A date without a time (`2026-09-30`), as the reader's language writes it.
 * The date names a day, not an instant, so it is formatted in UTC and never
 * shifts to the day before west of Greenwich.
 */
export function formatDay(language: string, isoDate: string): string {
  return new Intl.DateTimeFormat(language, {
    year: 'numeric',
    month: 'short',
    day: 'numeric',
    timeZone: 'UTC',
  }).format(new Date(`${isoDate}T00:00:00Z`))
}

/**
 * A chunk's Markdown as one line of plain text for an excerpt: emphasis,
 * code marks, headings, quotes and list markers go, the words stay.
 */
export function plainExcerpt(markdown: string): string {
  return markdown
    .split('\n')
    .map((line) => line.replace(/^\s*(#{1,6}\s+|>\s?|[-*+]\s+|\d+\.\s+)/, ''))
    .join(' ')
    .replace(/(\*\*|__|`)/g, '')
    .replace(/\s+/g, ' ')
    .trim()
}

/** A section's headings as one line, outermost first: "Changing the plan > Downgrading". */
export function headingPath(headings: string[]): string {
  return headings.join(' > ')
}

/**
 * The id of an article heading, from the headings down to it, so a search
 * result can link to the section it matched.
 */
export function sectionAnchor(headings: string[]): string {
  const slug = headingPath(headings)
    .normalize('NFKD')
    .replace(/\p{M}/gu, '')
    .toLowerCase()
    .replace(/[^\p{L}\p{N}]+/gu, '-')
    .replace(/^-|-$/g, '')
  return `section-${slug}`
}

/** An article's page, opened at the section under `headings` when there are any. */
export function articlePath(id: string, headings: string[]): string {
  return headings.length === 0 ? `/knowledge/${id}` : `/knowledge/${id}#${sectionAnchor(headings)}`
}

/** Whether two sections sit under the same headings. */
export function sameHeadings(a: string[], b: string[]): boolean {
  return a.length === b.length && a.every((heading, index) => heading === b[index])
}
