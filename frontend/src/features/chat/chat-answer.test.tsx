import { describe, expect, it, vi } from 'vitest'
import { fireEvent, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { renderElement } from '../../test/harness.tsx'
import { ChatAnswer } from './chat-answer.tsx'
import type { CitationLinks } from './chat-citations.ts'

function links() {
  return screen
    .queryAllByRole('link')
    .map((link) => [link.textContent, link.getAttribute('href')] as const)
}

describe('ChatAnswer', () => {
  it('links every ticket reference to the ticket view', async () => {
    renderElement(<ChatAnswer text={'Breached: **RET-1046** and RET-1037.\n\n- RET-1040 waits'} />)

    expect(await screen.findByText('RET-1046')).toBeTruthy()
    expect(links()).toEqual([
      ['RET-1046', '/tickets/RET-1046'],
      ['RET-1037', '/tickets/RET-1037'],
      ['RET-1040', '/tickets/RET-1040'],
    ])
    expect(screen.getByText('RET-1046').closest('strong')).toBeTruthy()
  })

  it('leaves text that only resembles a reference as text', async () => {
    renderElement(<ChatAnswer text="Ask PRJ-8812 or XRET-12 about RET-" />)

    expect(await screen.findByText('Ask PRJ-8812 or XRET-12 about RET-')).toBeTruthy()
    expect(links()).toEqual([])
  })

  it('renders links written by the model as their text, and no images or HTML', async () => {
    const { container } = await renderAnswer(
      'See [the docs](https://evil.example) and [RET-1019](https://evil.example/x).\n\n' +
        '![tracker](https://evil.example/pixel.png)\n\n' +
        '<a href="https://evil.example">raw</a><img src="https://evil.example/raw.png"> <b>bold</b>',
    )

    expect(screen.getByText(/See the docs and/)).toBeTruthy()
    expect(links()).toEqual([['RET-1019', '/tickets/RET-1019']])
    expect(container.querySelector('img')).toBeNull()
    expect(container.querySelector('b')).toBeNull()
    expect(container.textContent).not.toContain('evil.example')
  })

  it('renders a table, scrolling inside the answer, with its references linked', async () => {
    await renderAnswer(
      '| Ticket | Status |\n| --- | --- |\n| RET-1019 | Waiting for customer |\n| RET-1030 | New |',
    )

    const table = screen.getByRole('table')
    expect(table.parentElement?.dataset.scroll).toBe('x')
    expect(screen.getAllByRole('columnheader').map((cell) => cell.textContent)).toEqual([
      'Ticket',
      'Status',
    ])
    expect(screen.getAllByRole('row')).toHaveLength(3)
    expect(links()).toEqual([
      ['RET-1019', '/tickets/RET-1019'],
      ['RET-1030', '/tickets/RET-1030'],
    ])
  })

  it('renders bare addresses and footnote references as text, not links', async () => {
    const { container } = await renderAnswer(
      'Docs at https://evil.example/docs or www.evil.example, mail help@evil.example.[^1]\n\n[^1]: RET-1046',
    )

    expect(container.textContent).toContain('https://evil.example/docs')
    expect(container.textContent).toContain('www.evil.example')
    expect(container.textContent).not.toContain('Footnotes')
    expect(container.textContent).not.toContain('↩')
    expect(links()).toEqual([['RET-1046', '/tickets/RET-1046']])
  })

  describe('citations', () => {
    it('links a marker that names a source to the source, named by its number and title', async () => {
      await renderAnswer('Members cannot reset it themselves [2]. See RET-1046.', citationLinks())

      expect(links()).toEqual([
        ['[2]', '#source-7-2'],
        ['RET-1046', '/tickets/RET-1046'],
      ])
      expect(screen.getByRole('link', { name: 'Source 2: Two-factor authentication' })).toBeTruthy()
    })

    it('links each marker of a run, and leaves one that names no source as text', async () => {
      const { container } = await renderAnswer('Both agree [1][2], one more [9].', citationLinks())

      expect(links().map(([text]) => text)).toEqual(['[1]', '[2]'])
      expect(container.textContent).toContain('Both agree [1][2], one more [9].')
    })

    it('keeps a run of markers together, on the line of the word before it', async () => {
      const { container } = await renderAnswer(
        'Confirmed in a ticket [1] [2]. Also [2] alone.',
        citationLinks(),
      )

      // The word goes into the span too: a no-break space before it does not hold in Chrome.
      const runs = [...container.querySelectorAll('[data-citations]')]
      expect(runs.map((run) => run.textContent)).toEqual(['ticket [1] [2]', 'Also [2]'])
      expect(container.textContent).toContain('Confirmed in a ticket [1] [2]. Also [2] alone.')
    })

    it('leaves every marker as text before the sources are known', async () => {
      const { container } = await renderAnswer('Cited [1] and [2].')

      expect(links()).toEqual([])
      expect(container.textContent).toContain('Cited [1] and [2].')
    })

    it('makes no citation of a number in a link the model wrote', async () => {
      await renderAnswer('See [2](https://evil.example).', citationLinks())

      expect(links()).toEqual([])
    })

    it('follows a citation inside the page, without a navigation, and tells which one', async () => {
      const citations = citationLinks()
      await renderAnswer('Cited [2].', citations)

      // fireEvent returns false when the click's default, a jump to the hash, was cancelled.
      expect(fireEvent.click(screen.getByRole('link', { name: /Source 2/ }))).toBe(false)

      expect(citations.onFollow).toHaveBeenCalledWith(2)
    })

    it('previews the source while the pointer or the focus is on its citation', async () => {
      const citations = citationLinks()
      await renderAnswer('Cited [2].', citations)
      const citation = screen.getByRole('link', { name: /Source 2/ })

      await userEvent.hover(citation)
      await userEvent.unhover(citation)
      await userEvent.tab()
      await userEvent.tab()

      expect(vi.mocked(citations.onPreview).mock.calls).toEqual([[2], [null], [2], [null]])
    })
  })
})

function citationLinks(): CitationLinks {
  return {
    targets: new Map([
      [1, { id: 'source-7-1', label: 'Source 1: Single sign-on and signing in' }],
      [2, { id: 'source-7-2', label: 'Source 2: Two-factor authentication' }],
    ]),
    onPreview: vi.fn(),
    onFollow: vi.fn(),
  }
}

async function renderAnswer(text: string, citations?: CitationLinks) {
  renderElement(
    <div data-testid="answer">
      <ChatAnswer text={text} citations={citations} />
    </div>,
  )
  return { container: await screen.findByTestId('answer') }
}
