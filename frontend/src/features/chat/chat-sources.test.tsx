import { describe, expect, it } from 'vitest'
import { screen, within } from '@testing-library/react'
import { renderElement } from '../../test/harness.tsx'
import type { KnowledgeResult } from '../knowledge/use-knowledge.ts'
import { ChatSources } from './chat-sources.tsx'

const ARTICLE: KnowledgeResult = {
  chunkId: '3c35a2eb-4323-3f61-bc68-23a011f5eada',
  kind: 'ARTICLE',
  sourceId: 'billing-and-plans',
  title: 'Billing, plans and invoices',
  headings: ['Changing the plan'],
  collection: 'Product documentation',
  updatedOn: '2026-09-30',
  visibility: 'PUBLIC',
  organizationId: null,
  text: 'An owner changes the plan under **Settings > Billing > Plan**.',
  resolution: null,
  match: 'CLOSE',
}

const INTRODUCTION: KnowledgeResult = {
  ...ARTICLE,
  chunkId: 'a7d0b3f5-5bbf-3c47-9b4b-8f1e64f0e9b1',
  sourceId: 'faq',
  title: 'Frequently asked questions',
  headings: [],
  collection: 'FAQ',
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

function items(name = 'Sources of this answer') {
  const list = screen.getByRole('list', { name })
  return within(list).getAllByRole('listitem')
}

const OTHER = 'Other sources the search found, not cited in this answer'

function renderSources(cited: number[], marked: number | null = null) {
  renderElement(
    <ChatSources
      rows={[ARTICLE, INTRODUCTION, TICKET].map((source, index) => ({
        number: index + 1,
        source,
        id: `source-7-${index + 1}`,
        cited: cited.includes(index + 1),
      }))}
      marked={marked}
    />,
  )
}

describe('ChatSources', () => {
  it('numbers the sources of every search as the answer cites them, and links each to its page', async () => {
    renderSources([1, 2, 3])

    await screen.findByRole('list', { name: 'Sources of this answer' })
    expect(items().map((item) => item.dataset.number)).toEqual(['1', '2', '3'])
    expect(
      screen.getAllByRole('link').map((link) => [link.textContent, link.getAttribute('href')]),
    ).toEqual([
      ['Billing, plans and invoices', '/knowledge/billing-and-plans#section-changing-the-plan'],
      ['Frequently asked questions', '/knowledge/faq'],
      ['RET-1024 Opening the CSV export in Excel', '/tickets/RET-1024'],
    ])
    expect(items()[0].textContent).toContain('Changing the plan')
    expect(items()[0].textContent).toContain('Product documentation')
    expect(items()[0].textContent).toContain('Sep 30, 2026')
    expect(items()[2].textContent).toContain('Ticket resolution')
  })

  it('gives each row its number in words and the id a citation points at', async () => {
    renderSources([1, 2, 3])

    await screen.findByRole('list', { name: 'Sources of this answer' })
    expect(items().map((item) => item.id)).toEqual(['source-7-1', 'source-7-2', 'source-7-3'])
    expect(items().map((item) => item.getAttribute('tabindex'))).toEqual(['-1', '-1', '-1'])
    expect(screen.getByText('Source 2:')).toBeTruthy()
    // The bracketed number is drawn for the eye only; its words replace it for a screen reader.
    expect(screen.getByText('[2]').getAttribute('aria-hidden')).toBe('true')
  })

  it('keeps the sources the answer cites apart from the ones it never used, which carry no number', async () => {
    renderSources([2])

    await screen.findByRole('list', { name: 'Sources of this answer' })
    expect(items().map((item) => item.dataset.number)).toEqual(['2'])
    expect(items()[0].textContent).toMatch(/^\[2\]Source 2:/)
    expect(items(OTHER).map((item) => item.dataset.number)).toEqual(['1', '3'])
    // Nothing cites them, so a number would only read as out of order after the cited ones.
    expect(items(OTHER).map((item) => item.textContent)).not.toContainEqual(
      expect.stringMatching(/\[\d\]|Source \d:/),
    )
    expect(screen.getByText('Also found')).toBeTruthy()
  })

  it('titles every source as found, not as a source, when the answer cites none', async () => {
    renderSources([])

    await screen.findByRole('list', { name: OTHER })
    expect(screen.queryByRole('list', { name: 'Sources of this answer' })).toBeNull()
    expect(screen.queryByText('Sources')).toBeNull()
    expect(items(OTHER)).toHaveLength(3)
  })

  it('marks the row a citation points at', async () => {
    renderSources([1, 2, 3], 2)

    await screen.findByRole('list', { name: 'Sources of this answer' })
    expect(items().map((item) => item.hasAttribute('data-marked'))).toEqual([false, true, false])
  })

  it('draws nothing when no search found a source', () => {
    renderElement(<ChatSources rows={[]} marked={null} />)

    expect(screen.queryByRole('list')).toBeNull()
  })
})
