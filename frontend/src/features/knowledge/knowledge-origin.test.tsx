import { afterEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { jsonResponse, renderRoutes, stubFetch } from '../../test/harness.tsx'
import { useParams } from 'react-router'
import { ArticlePage } from './article-page.tsx'
import { KnowledgeBack } from './knowledge-back.tsx'
import { KnowledgePage } from './knowledge-page.tsx'
import { KnowledgeSearchLink } from './knowledge-search-link.tsx'
import type { KnowledgeArticle, KnowledgeResult } from './use-knowledge.ts'

const SUPPORT = {
  id: '00000000-0000-0000-0000-000000000002',
  email: 'sam@example.com',
  displayName: 'Sam Support',
  roles: ['SUPPORT'],
  language: 'en',
}

const RESULT: KnowledgeResult = {
  chunkId: '3c35a2eb-4323-3f61-bc68-23a011f5eada',
  kind: 'ARTICLE',
  sourceId: 'billing-and-plans',
  title: 'Billing, plans and invoices',
  headings: ['Changing the plan'],
  collection: 'Product documentation',
  updatedOn: '2026-09-30',
  visibility: 'PUBLIC',
  organizationId: null,
  text: 'An owner changes the plan.',
  resolution: null,
  match: 'CLOSE',
}

const TICKET_RESULT: KnowledgeResult = {
  chunkId: '0b8a8317-6bf3-33fa-a917-059b85f59e27',
  kind: 'TICKET',
  sourceId: 'RET-1008',
  title: 'Import tasks from Jira',
  headings: [],
  collection: null,
  updatedOn: '2026-09-05',
  visibility: 'ORGANIZATION',
  organizationId: '00000000-0000-0000-0000-0000000b0001',
  text: 'Can we import our Jira tasks?',
  resolution: 'Use Import > Jira Cloud.',
  match: 'CLOSE',
}

const ARTICLE: KnowledgeArticle = {
  id: 'billing-and-plans',
  title: 'Billing, plans and invoices',
  collection: 'Product documentation',
  updatedOn: '2026-09-30',
  visibility: 'PUBLIC',
  organizationId: null,
  sections: [{ headings: ['Changing the plan'], text: 'An owner changes the plan.' }],
}

/** The ticket page reduced to its two seams with the knowledge base: the way back in its header and the search. */
function TicketStub() {
  const reference = useParams().reference ?? ''
  return (
    <>
      <KnowledgeBack reference={reference} fallback={<a href="/">All tickets</a>} />
      <KnowledgeSearchLink reference={reference} title="Export does not work" />
    </>
  )
}

/** The ticket page's seams, and the knowledge pages they lead to. */
const ROUTES = [
  { path: '/tickets/:reference', element: <TicketStub /> },
  { path: '/knowledge', element: <KnowledgePage /> },
  { path: '/knowledge/:id', element: <ArticlePage /> },
]

const backToTicket = () => screen.findByRole('link', { name: 'Back to RET-1031' })

describe('the ticket a knowledge search began from', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('is carried from the ticket through the results and an article back to the ticket', async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(SUPPORT)],
      ['/api/knowledge/search', () => jsonResponse([RESULT])],
      ['/api/knowledge/articles/billing-and-plans', () => jsonResponse(ARTICLE)],
    ])
    const router = renderRoutes(ROUTES, '/tickets/RET-1031')

    await userEvent.click(
      await screen.findByRole('link', { name: 'Find similar in the knowledge base' }),
    )
    await backToTicket()

    await userEvent.click(await screen.findByRole('link', { name: 'Billing, plans and invoices' }))
    await screen.findByRole('heading', { level: 1, name: 'Billing, plans and invoices' })
    await backToTicket()

    await userEvent.click(screen.getByRole('link', { name: 'Back to results' }))
    expect(router.state.location.pathname + router.state.location.search).toBe(
      '/knowledge?query=Export+does+not+work',
    )

    await userEvent.click(await backToTicket())
    expect(router.state.location.pathname).toBe('/tickets/RET-1031')
  })

  it('is carried from the results through a resolved ticket back to the results and the ticket', async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(SUPPORT)],
      ['/api/knowledge/search', () => jsonResponse([TICKET_RESULT])],
    ])
    const router = renderRoutes(ROUTES, '/tickets/RET-1031')
    expect(await screen.findByRole('link', { name: 'All tickets' })).toBeTruthy()

    await userEvent.click(
      await screen.findByRole('link', { name: 'Find similar in the knowledge base' }),
    )
    await userEvent.click(
      await screen.findByRole('link', { name: 'RET-1008 Import tasks from Jira' }),
    )

    expect(router.state.location.pathname).toBe('/tickets/RET-1008')
    expect(await backToTicket()).toBeTruthy()
    expect(screen.queryByRole('link', { name: 'All tickets' })).toBeNull()

    await userEvent.click(screen.getByRole('link', { name: 'Back to results' }))
    expect(router.state.location.pathname + router.state.location.search).toBe(
      '/knowledge?query=Export+does+not+work',
    )
    await userEvent.click(await backToTicket())
    expect(await screen.findByRole('link', { name: 'All tickets' })).toBeTruthy()
  })

  it('does not lead from a ticket back to itself', async () => {
    stubFetch([['/api/auth/session', () => jsonResponse(SUPPORT)]])

    renderRoutes(ROUTES, {
      pathname: '/tickets/RET-1031',
      state: { knowledgeSearch: 'query=export', knowledgeTicket: 'RET-1031' },
    })

    expect(await screen.findByRole('link', { name: 'Back to results' })).toBeTruthy()
    expect(screen.queryByRole('link', { name: 'Back to RET-1031' })).toBeNull()
  })
})
