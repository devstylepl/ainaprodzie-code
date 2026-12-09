import { afterEach, describe, expect, it, vi } from 'vitest'
import { screen, within } from '@testing-library/react'
import { jsonResponse, renderElement, stubFetch } from '../../test/harness.tsx'
import { KnowledgeResultRow } from './knowledge-result.tsx'
import type { KnowledgeResult } from './use-knowledge.ts'

const CUSTOMER = {
  id: '00000000-0000-0000-0000-000000000001',
  email: 'una@example.com',
  displayName: 'Una User',
  roles: ['USER'],
  language: 'en',
}

const ARTICLE: KnowledgeResult = {
  chunkId: '3c35a2eb-4323-3f61-bc68-23a011f5eada',
  kind: 'ARTICLE',
  sourceId: 'billing-and-plans',
  title: 'Billing, plans and invoices',
  headings: ['Changing the plan or the number of seats'],
  collection: 'Product documentation',
  updatedOn: '2026-09-30',
  visibility: 'PUBLIC',
  organizationId: null,
  text: 'An owner changes the plan under **Settings > Billing > Plan**. An upgrade starts at once.',
  resolution: null,
  match: 'CLOSE',
}

const TICKET: KnowledgeResult = {
  chunkId: '0b8a8317-6bf3-33fa-a917-059b85f59e27',
  kind: 'TICKET',
  sourceId: 'RET-1024',
  title: 'Opening the CSV export in Excel',
  headings: [],
  collection: null,
  updatedOn: '2026-10-18',
  visibility: 'ORGANIZATION',
  organizationId: '00000000-0000-0000-0000-0000000b0001',
  text: 'The export opens as one column.',
  resolution: 'Use Export > CSV (Excel compatible).',
  match: 'CLOSE',
}

function renderRow(result: KnowledgeResult, otherSections: string[][] = []) {
  stubFetch([['/api/auth/session', () => jsonResponse(CUSTOMER)]])
  renderElement(
    <ul>
      <KnowledgeResultRow
        group={{ best: result, otherSections }}
        origin={{ knowledgeSearch: 'query=plan' }}
      />
    </ul>,
  )
  return screen.getAllByRole('listitem')[0]
}

describe('KnowledgeResultRow', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('shows an article section with its title, section, excerpt, collection and date, and links to the section', () => {
    const row = renderRow(ARTICLE)

    const link = within(row).getByRole('link', { name: 'Billing, plans and invoices' })
    expect(link.getAttribute('href')).toBe(
      '/knowledge/billing-and-plans#section-changing-the-plan-or-the-number-of-seats',
    )
    expect(within(row).getByText('Changing the plan or the number of seats')).toBeTruthy()
    // The excerpt is plain text: the Markdown emphasis is gone.
    expect(
      within(row).getByText(
        'An owner changes the plan under Settings > Billing > Plan. An upgrade starts at once.',
      ),
    ).toBeTruthy()
    expect(within(row).getByText('Product documentation')).toBeTruthy()
    expect(within(row).getByText('Updated Sep 30, 2026')).toBeTruthy()
    expect(within(row).getByText('Public').getAttribute('data-visibility')).toBe('PUBLIC')
  })

  it("links the article's other matched sections to their headings", () => {
    const row = renderRow(ARTICLE, [['Switching from monthly to annual billing']])

    expect(within(row).getByText(/Also matched:/)).toBeTruthy()
    expect(
      within(row)
        .getByRole('link', {
          name: 'Switching from monthly to annual billing, Billing, plans and invoices',
        })
        .getAttribute('href'),
    ).toBe('/knowledge/billing-and-plans#section-switching-from-monthly-to-annual-billing')
  })

  it('links a ticket source to its ticket, names it a ticket resolution and labels its resolution', () => {
    const row = renderRow(TICKET)

    const link = within(row).getByRole('link', { name: 'RET-1024 Opening the CSV export in Excel' })
    expect(link.getAttribute('href')).toBe('/tickets/RET-1024')
    expect(within(row).getByText('Ticket resolution')).toBeTruthy()
    expect(within(row).getByText('The export opens as one column.')).toBeTruthy()
    expect(within(row).getByText('Resolution:').parentElement?.textContent).toBe(
      'Resolution: Use Export > CSV (Excel compatible).',
    )
  })
})
