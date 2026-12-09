import { afterEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { jsonResponse, renderRoutes, stubFetch } from '../../test/harness.tsx'
import { KnowledgePage } from './knowledge-page.tsx'
import type { KnowledgeResult } from './use-knowledge.ts'

const CUSTOMER = {
  id: '00000000-0000-0000-0000-000000000001',
  email: 'una@example.com',
  displayName: 'Una User',
  roles: ['USER'],
  language: 'en',
}

const RESULT: KnowledgeResult = {
  chunkId: '3c35a2eb-4323-3f61-bc68-23a011f5eada',
  kind: 'ARTICLE',
  sourceId: 'billing-and-plans',
  title: 'Billing, plans and invoices',
  headings: ['Changing the plan or the number of seats'],
  collection: 'Product documentation',
  updatedOn: '2026-09-30',
  visibility: 'PUBLIC',
  organizationId: null,
  text: 'An owner changes the plan under Settings > Billing > Plan.',
  resolution: null,
  match: 'CLOSE',
}

const SUPPORT = {
  id: '00000000-0000-0000-0000-000000000002',
  email: 'sam@example.com',
  displayName: 'Sam Support',
  roles: ['SUPPORT'],
  language: 'en',
}

const TICKET_RESULT: KnowledgeResult = {
  chunkId: '0b8a8317-6bf3-33fa-a917-059b85f59e27',
  kind: 'TICKET',
  sourceId: 'RET-1004',
  title: 'Switching from monthly to annual billing',
  headings: [],
  collection: null,
  updatedOn: '2026-09-05',
  visibility: 'ORGANIZATION',
  organizationId: '00000000-0000-0000-0000-0000000b0001',
  text: 'Do we lose the days already paid?',
  resolution: 'The unused part is credited.',
  match: 'CLOSE',
}

function renderPage(path: string) {
  return renderRoutes([{ path: '/knowledge', element: <KnowledgePage /> }], path)
}

describe('KnowledgePage', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('asks nothing until there is a query', async () => {
    const calls = stubFetch([['/api/auth/session', () => jsonResponse(CUSTOMER)]])

    renderPage('/knowledge')

    expect(
      await screen.findByRole('heading', { level: 2, name: 'Describe what you need' }),
    ).toBeTruthy()
    expect(calls.some((call) => call.url.startsWith('/api/knowledge'))).toBe(false)
  })

  it('keeps a submitted query in the URL and lists what it found', async () => {
    const calls = stubFetch([
      ['/api/auth/session', () => jsonResponse(CUSTOMER)],
      ['/api/knowledge/search', () => jsonResponse([RESULT])],
    ])
    const router = renderPage('/knowledge')

    await userEvent.type(
      await screen.findByLabelText('Search the knowledge base'),
      '  change the plan ',
    )
    await userEvent.click(screen.getByRole('button', { name: 'Search' }))

    expect(await screen.findByRole('link', { name: 'Billing, plans and invoices' })).toBeTruthy()
    expect(screen.getByRole('status').textContent).toBe('1 source found')
    expect(router.state.location.search).toBe('?query=change+the+plan')
    expect(calls.map((call) => call.url)).toContain('/api/knowledge/search?query=change+the+plan')
  })

  it('searches for the query a link brings', async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(CUSTOMER)],
      ['/api/knowledge/search', () => jsonResponse([RESULT])],
    ])

    renderPage('/knowledge?query=change+the+plan')

    expect(await screen.findByRole('link', { name: 'Billing, plans and invoices' })).toBeTruthy()
    expect((screen.getByLabelText('Search the knowledge base') as HTMLInputElement).value).toBe(
      'change the plan',
    )
  })

  it('says when nothing relevant was found', async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(CUSTOMER)],
      ['/api/knowledge/search', () => jsonResponse([])],
    ])

    renderPage('/knowledge?query=offline+mode')

    expect(await screen.findByRole('heading', { name: 'Nothing relevant found' })).toBeTruthy()
    expect(screen.getByRole('status').textContent).toBe('Nothing relevant found')
    expect(screen.getByRole('link', { name: 'Raise a ticket' }).getAttribute('href')).toBe(
      '/tickets/new',
    )
  })

  it('says when even the nearest source is only a loose match', async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(CUSTOMER)],
      ['/api/knowledge/search', () => jsonResponse([{ ...RESULT, match: 'LOOSE' }])],
    ])

    renderPage('/knowledge?query=gantt+chart')

    expect(await screen.findByText('No close match.')).toBeTruthy()
    expect(screen.getByRole('status').textContent).toBe('1 source found. No close match.')
    expect(screen.getByRole('link', { name: 'Raise a ticket' }).getAttribute('href')).toBe(
      '/tickets/new',
    )
  })

  it('tells support staff to check loose matches rather than raise a ticket', async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(SUPPORT)],
      [
        '/api/knowledge/search',
        () =>
          jsonResponse([
            { ...TICKET_RESULT, match: 'LOOSE' },
            { ...RESULT, match: 'LOOSE' },
          ]),
      ],
    ])

    renderPage('/knowledge?query=gantt+chart')

    expect(await screen.findByText('No close match.')).toBeTruthy()
    expect(screen.getByRole('status').textContent).toBe('2 sources found. No close match.')
    expect(screen.queryByRole('link', { name: 'Raise a ticket' })).toBeNull()
  })

  it('offers support staff to clear a search that found nothing', async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(SUPPORT)],
      ['/api/knowledge/search', () => jsonResponse([])],
    ])
    const router = renderPage('/knowledge?query=offline+mode')

    await userEvent.click(await screen.findByRole('button', { name: 'Clear search' }))

    expect(router.state.location.search).toBe('')
    expect(document.activeElement).toBe(screen.getByLabelText('Search the knowledge base'))
    expect(screen.queryByRole('link', { name: 'Raise a ticket' })).toBeNull()
  })

  it('lists each source once, at the place of its nearest section', async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(CUSTOMER)],
      [
        '/api/knowledge/search',
        () =>
          jsonResponse([
            RESULT,
            { ...TICKET_RESULT },
            {
              ...RESULT,
              chunkId: '7f0c1f7e-58c4-3a4f-9d0f-1d1b2c3d4e5f',
              headings: ['Switching from monthly to annual billing'],
            },
          ]),
      ],
    ])

    renderPage('/knowledge?query=change+the+plan')

    expect(
      await screen.findAllByRole('link', { name: 'Billing, plans and invoices' }),
    ).toHaveLength(1)
    expect(screen.getByRole('status').textContent).toBe('2 sources found')
    // A source's other matched sections are a list of their own, inside its row.
    const sources = screen.getAllByRole('listitem').filter((item) => item.dataset.kind)
    expect(sources.map((item) => item.dataset.kind)).toEqual(['ARTICLE', 'TICKET'])
    expect(
      screen.getByRole('link', {
        name: 'Switching from monthly to annual billing, Billing, plans and invoices',
      }),
    ).toBeTruthy()
  })

  it('leads back to the ticket the search started from, after another search too', async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(SUPPORT)],
      ['/api/knowledge/search', () => jsonResponse([RESULT])],
    ])
    renderRoutes([{ path: '/knowledge', element: <KnowledgePage /> }], {
      pathname: '/knowledge',
      search: '?query=Export+does+not+work',
      state: { knowledgeTicket: 'RET-1031' },
    })
    const back = await screen.findByRole('link', { name: 'Back to RET-1031' })
    expect(back.getAttribute('href')).toBe('/tickets/RET-1031')

    const input = screen.getByLabelText('Search the knowledge base')
    await userEvent.clear(input)
    await userEvent.type(input, 'change the plan')
    await userEvent.click(screen.getByRole('button', { name: 'Search' }))

    await waitFor(() => expect(screen.getByRole('status').textContent).not.toBe('Loading…'))
    expect(screen.getByRole('link', { name: 'Back to RET-1031' })).toBeTruthy()
  })

  it('searches for an example query', async () => {
    const calls = stubFetch([
      ['/api/auth/session', () => jsonResponse(CUSTOMER)],
      ['/api/knowledge/search', () => jsonResponse([RESULT])],
    ])
    const router = renderPage('/knowledge')

    await userEvent.click(await screen.findByRole('button', { name: 'How do I change the plan?' }))

    expect(await screen.findByRole('link', { name: 'Billing, plans and invoices' })).toBeTruthy()
    expect(router.state.location.search).toBe('?query=How+do+I+change+the+plan%3F')
    expect(calls.map((call) => call.url)).toContain(
      '/api/knowledge/search?query=How+do+I+change+the+plan%3F',
    )
  })

  it('brings the focus to the search with a slash, which the field shows', async () => {
    stubFetch([['/api/auth/session', () => jsonResponse(CUSTOMER)]])
    renderPage('/knowledge')
    const input = await screen.findByLabelText('Search the knowledge base')
    input.blur()
    // For the eye only; `aria-keyshortcuts` says it to a screen reader.
    const hint = document.querySelector('kbd')
    expect(hint?.textContent).toBe('/')
    expect(hint?.getAttribute('aria-hidden')).toBe('true')
    expect(input.getAttribute('aria-keyshortcuts')).toBe('/')

    await userEvent.keyboard('/')

    expect(document.activeElement).toBe(input)
    expect((input as HTMLInputElement).value).toBe('')
  })

  it('does not say that a new search found nothing while it still runs', async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(CUSTOMER)],
      ['query=offline+mode', () => jsonResponse([])],
      // A body that never arrives: the second search is still running.
      ['/api/knowledge/search', () => new Response(new ReadableStream())],
    ])
    renderPage('/knowledge?query=offline+mode')
    await screen.findByRole('heading', { name: 'Nothing relevant found' })

    const input = screen.getByLabelText('Search the knowledge base')
    await userEvent.clear(input)
    await userEvent.type(input, 'change the plan')
    await userEvent.click(screen.getByRole('button', { name: 'Search' }))

    await waitFor(() => expect(screen.getByRole('status').textContent).toBe('Loading…'))
    expect(screen.queryByRole('heading', { name: 'Nothing relevant found' })).toBeNull()
  })

  it("fades the previous search's loose note with its sources while a new search runs", async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(CUSTOMER)],
      ['query=gantt+chart', () => jsonResponse([{ ...RESULT, match: 'LOOSE' }])],
      // A body that never arrives: the second search is still running.
      ['/api/knowledge/search', () => new Response(new ReadableStream())],
    ])
    renderPage('/knowledge?query=gantt+chart')
    await screen.findByText('No close match.')

    const input = screen.getByLabelText('Search the knowledge base')
    await userEvent.clear(input)
    await userEvent.type(input, 'change the plan')
    await userEvent.click(screen.getByRole('button', { name: 'Search' }))

    await waitFor(() => expect(screen.getByRole('status').textContent).toBe('Loading…'))
    const previous = screen.getByText('No close match.').closest('[data-stale]')
    expect(previous?.getAttribute('aria-busy')).toBe('true')
    expect(
      previous?.contains(screen.getByRole('link', { name: 'Billing, plans and invoices' })),
    ).toBe(true)
  })

  it('says when the knowledge base cannot be searched', async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(CUSTOMER)],
      [
        '/api/knowledge/search',
        () =>
          jsonResponse(
            { type: 'https://retrofit.app/problems/knowledge/unavailable', status: 503 },
            503,
          ),
      ],
    ])

    renderPage('/knowledge?query=change+the+plan')

    expect((await screen.findByRole('alert')).textContent).toBe(
      'The knowledge base cannot be searched right now. Try again in a moment.',
    )
  })
})
