import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, within } from '@testing-library/react'
import { jsonResponse, renderRoutes, stubFetch } from '../../test/harness.tsx'
import { ArticlePage } from './article-page.tsx'
import type { KnowledgeArticle } from './use-knowledge.ts'

const CUSTOMER = {
  id: '00000000-0000-0000-0000-000000000001',
  email: 'una@example.com',
  displayName: 'Una User',
  roles: ['USER'],
  language: 'en',
}

const ARTICLE: KnowledgeArticle = {
  id: 'billing-and-plans',
  title: 'Billing, plans and invoices',
  collection: 'Product documentation',
  updatedOn: '2026-09-30',
  visibility: 'PUBLIC',
  organizationId: null,
  sections: [
    { headings: [], text: 'Taskline is billed per seat.' },
    { headings: ['Changing the plan'], text: 'An owner changes the plan.' },
    { headings: ['Changing the plan', 'Downgrading'], text: 'A downgrade starts at renewal.' },
    { headings: ['Changing the plan', 'Downgrading'], text: '- Seats go first.' },
  ],
}

function renderArticle(id: string) {
  return renderRoutes([{ path: '/knowledge/:id', element: <ArticlePage /> }], `/knowledge/${id}`)
}

describe('ArticlePage', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('renders the article under its headings, a split section under one heading', async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(CUSTOMER)],
      ['/api/knowledge/articles/billing-and-plans', () => jsonResponse(ARTICLE)],
    ])

    renderArticle('billing-and-plans')

    expect(
      await screen.findByRole('heading', { level: 1, name: 'Billing, plans and invoices' }),
    ).toBeTruthy()
    expect(screen.getByRole('heading', { level: 2, name: 'Changing the plan' })).toBeTruthy()
    expect(screen.getAllByRole('heading', { level: 3, name: 'Downgrading' })).toHaveLength(1)
    expect(screen.getByText('Taskline is billed per seat.')).toBeTruthy()
    expect(screen.getByRole('listitem').textContent).toBe('Seats go first.')
    // The header's chip; the bar pinned once the header scrolls away repeats it.
    expect(screen.getAllByText('Public')[0].getAttribute('data-visibility')).toBe('PUBLIC')
  })

  it('lists its sections on the page and moves to one without marking it as matched', async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(CUSTOMER)],
      [
        '/api/knowledge/articles/billing-and-plans',
        () =>
          jsonResponse({
            ...ARTICLE,
            sections: [...ARTICLE.sections, { headings: ['Invoices'], text: 'PDF invoices.' }],
          } satisfies KnowledgeArticle),
      ],
    ])
    const router = renderArticle('billing-and-plans')

    await screen.findByRole('heading', { level: 1, name: 'Billing, plans and invoices' })
    // Beside the article only where the panel has room, which jsdom cannot measure.
    const outline = screen.getByRole('navigation', { name: 'On this page', hidden: true })
    const links = within(outline).getAllByRole('link', { hidden: true })
    expect(links.map((link) => [link.textContent, link.getAttribute('href')])).toEqual([
      ['Changing the plan', '#section-changing-the-plan'],
      ['Invoices', '#section-invoices'],
    ])

    fireEvent.click(links[1])

    expect(document.activeElement).toBe(screen.getByRole('heading', { level: 2, name: 'Invoices' }))
    expect(links[1].getAttribute('aria-current')).toBe('true')
    expect(router.state.location.hash).toBe('')
    expect(document.querySelector('[data-matched]')).toBeNull()
  })

  it('keeps a section picked in the outline marked until a key scrolls the page', async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(CUSTOMER)],
      [
        '/api/knowledge/articles/billing-and-plans',
        () =>
          jsonResponse({
            ...ARTICLE,
            sections: [...ARTICLE.sections, { headings: ['Invoices'], text: 'PDF invoices.' }],
          } satisfies KnowledgeArticle),
      ],
    ])
    renderArticle('billing-and-plans')

    await screen.findByRole('heading', { level: 1, name: 'Billing, plans and invoices' })
    const outline = screen.getByRole('navigation', { name: 'On this page', hidden: true })
    const [first, last] = within(outline).getAllByRole('link', { hidden: true })
    fireEvent.click(first)

    // Tab moves the focus on from the heading; the article stays where the pick put it.
    fireEvent.keyDown(document.activeElement ?? document.body, { key: 'Tab' })
    expect(first.getAttribute('aria-current')).toBe('true')

    // jsdom puts every heading at the top of the view, so the reading line marks the last.
    fireEvent.keyDown(document.activeElement ?? document.body, { key: 'PageDown' })
    expect(last.getAttribute('aria-current')).toBe('true')
    expect(first.getAttribute('aria-current')).toBeNull()
  })

  it('keeps a heading that names a menu path as one heading', async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(CUSTOMER)],
      [
        '/api/knowledge/articles/billing-and-plans',
        () =>
          jsonResponse({
            ...ARTICLE,
            sections: [
              { headings: ['Settings > Billing'], text: 'An owner changes the plan here.' },
              { headings: ['Settings > Users'], text: 'An owner invites users here.' },
            ],
          } satisfies KnowledgeArticle),
      ],
    ])

    renderArticle('billing-and-plans')

    const headings = await screen.findAllByRole('heading', { level: 2 })
    expect(headings.map((heading) => heading.textContent)).toEqual([
      'Settings > Billing',
      'Settings > Users',
    ])
    expect(screen.queryByRole('heading', { level: 3 })).toBeNull()
  })

  it('shows an article the reader may not read as not found', async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(CUSTOMER)],
      [
        '/api/knowledge/articles/escalation-rules',
        () =>
          jsonResponse(
            { type: 'https://retrofit.app/problems/knowledge/article-not-found', status: 404 },
            404,
          ),
      ],
    ])

    renderArticle('escalation-rules')

    expect(await screen.findByRole('heading', { level: 1, name: 'Article not found' })).toBeTruthy()
    expect(screen.getByRole('link', { name: 'Knowledge base' }).getAttribute('href')).toBe(
      '/knowledge',
    )
  })

  it('opens at the section a search matched and marks it', async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(CUSTOMER)],
      ['/api/knowledge/articles/billing-and-plans', () => jsonResponse(ARTICLE)],
    ])
    const scrolled = vi.spyOn(Element.prototype, 'scrollIntoView')

    renderRoutes([{ path: '/knowledge/:id', element: <ArticlePage /> }], {
      pathname: '/knowledge/billing-and-plans',
      hash: '#section-changing-the-plan-downgrading',
      state: { knowledgeSearch: 'query=downgrade', knowledgeTicket: 'RET-1031' },
    })

    const heading = await screen.findByRole('heading', { level: 3, name: 'Downgrading' })
    expect(heading.id).toBe('section-changing-the-plan-downgrading')
    expect(scrolled.mock.contexts).toContain(heading)
    const matched = heading.closest('[data-matched]')
    expect(matched?.textContent).toContain('Matches your search')
    expect(matched?.textContent).toContain('A downgrade starts at renewal.')
    expect(matched?.textContent).not.toContain('An owner changes the plan.')
    expect(screen.getByRole('link', { name: 'Back to results' }).getAttribute('href')).toBe(
      '/knowledge?query=downgrade',
    )
    expect(screen.getByRole('link', { name: 'Back to RET-1031' }).getAttribute('href')).toBe(
      '/tickets/RET-1031',
    )
  })
})
