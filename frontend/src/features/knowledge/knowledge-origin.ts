/**
 * What a knowledge page reads from the link that opened it. Support staff who
 * search from a ticket bring its reference, which every page of the search
 * leads back to; an article opened from the results also brings the search
 * to return to.
 */
export interface KnowledgeOrigin {
  knowledgeSearch?: string
  knowledgeTicket?: string
}

function originField(state: unknown, field: keyof KnowledgeOrigin): string {
  const value = (state as KnowledgeOrigin | null)?.[field]
  return typeof value === 'string' ? value : ''
}

/** The search an article was opened from (its query string), or `''`. */
export function originSearch(state: unknown): string {
  return originField(state, 'knowledgeSearch')
}

/** The reference of the ticket the search was started from, or `''`. */
export function originTicket(state: unknown): string {
  return originField(state, 'knowledgeTicket')
}
