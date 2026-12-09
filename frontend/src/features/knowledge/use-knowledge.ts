import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { api } from '../../api/client.ts'
import type { components, paths } from '../../api/types.gen.ts'

export type KnowledgeResult = components['schemas']['KnowledgeResult']
export type KnowledgeArticle = components['schemas']['KnowledgeArticle']
export type KnowledgeVisibility = KnowledgeResult['visibility']

const SEARCH_PATH = '/api/knowledge/search' satisfies keyof paths
const ARTICLE_PATH = '/api/knowledge/articles/{id}' satisfies keyof paths

/** The longest query the API accepts; a longer one would be a 422. */
export const MAX_QUERY_LENGTH = 1000

// Keyed by the session user: what a search returns depends on who asks
// (knowledge ADR 0001), so another account in the same tab never reads it.
const knowledgeKeys = {
  search: (userId: string, query: string) => ['knowledge', userId, 'search', query] as const,
  article: (userId: string, id: string) => ['knowledge', userId, 'article', id] as const,
}

/** The chunks nearest to `query`; nothing is asked for an empty query. */
export function useKnowledgeSearch(userId: string, query: string) {
  return useQuery({
    queryKey: knowledgeKeys.search(userId, query),
    queryFn: () =>
      api<KnowledgeResult[]>(`${SEARCH_PATH}?${new URLSearchParams({ query }).toString()}`),
    enabled: query !== '',
    // A new search keeps the previous results on screen until it answers.
    placeholderData: keepPreviousData,
  })
}

export function useKnowledgeArticle(userId: string, id: string) {
  return useQuery({
    queryKey: knowledgeKeys.article(userId, id),
    queryFn: () => api<KnowledgeArticle>(ARTICLE_PATH.replace('{id}', encodeURIComponent(id))),
  })
}
