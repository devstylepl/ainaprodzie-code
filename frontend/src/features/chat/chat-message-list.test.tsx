import { afterEach, describe, expect, it, vi } from 'vitest'
import { screen, within } from '@testing-library/react'
import { jsonResponse, renderElement, stubFetch } from '../../test/harness.tsx'
import type { KnowledgeResult } from '../knowledge/use-knowledge.ts'
import { ChatMessageList } from './chat-message-list.tsx'
import type { Turn } from './use-chat-stream.ts'

const CUSTOMER = {
  id: '00000000-0000-0000-0000-000000000002',
  email: 'user@example.com',
  displayName: 'Uma User',
  roles: ['USER'],
  language: 'en',
}

const article = (sourceId: string, title: string): KnowledgeResult => ({
  chunkId: `00000000-0000-0000-0000-0000000000${String(sourceId.length).padStart(2, '0')}`,
  kind: 'ARTICLE',
  sourceId,
  title,
  headings: [],
  collection: 'Product documentation',
  updatedOn: '2026-09-30',
  visibility: 'PUBLIC',
  organizationId: null,
  text: title,
  resolution: null,
  match: 'CLOSE',
})

function answeredTurn(answer: string): Turn {
  return {
    id: 1,
    question: 'How do I reset two-factor authentication?',
    tools: [],
    tickets: [],
    sources: [
      {
        type: 'sources',
        toolCall: 0,
        firstNumber: 1,
        sources: [
          article('sso', 'Single sign-on'),
          article('two-factor', 'Two-factor authentication'),
          article('security', 'Security overview'),
        ],
      },
    ],
    confirmations: [],
    answer,
    status: 'answered',
  }
}

/** The numbers the answer's citations link to, in the order the answer gives them. */
const linkedNumbers = () =>
  screen
    .queryAllByRole('link', { name: /^Source \d+:/ })
    .map((link) => Number(link.dataset.citation))

/** The numbers of the rows listed as the answer's sources. */
function citedRows() {
  const list = screen.queryByRole('list', { name: 'Sources of this answer' })
  return list === null
    ? []
    : within(list)
        .getAllByRole('listitem')
        .map((row) => Number(row.dataset.number))
}

describe('ChatMessageList', () => {
  afterEach(() => vi.unstubAllGlobals())

  it.each([
    ['a marker in the text', 'Members cannot reset it [2].', [2]],
    ['a number the model wrote as a link', 'See [2](https://evil.example).', []],
    ['a number that only a definition below names', 'See [2].\n\n[2]: https://evil.example', []],
    ['a definition no text uses', 'Members cannot reset it [1].\n\n[2]: https://evil.example', [1]],
    ['an escaped marker, which reads as one', 'Members cannot reset it \\[2\\].', [2]],
    ['a marker in code', 'Run `reset [2]` or\n\n```\nreset [3]\n```\n\nas [1] says.', [1]],
  ])('cites exactly the sources the answer links: %s', async (_case, answer, expected) => {
    stubFetch([['/api/auth/session', () => jsonResponse(CUSTOMER)]])
    renderElement(
      <ChatMessageList
        conversationId="c0ffee00-0000-0000-0000-000000000001"
        supportStaff={false}
        turns={[answeredTurn(answer)]}
        onRetry={() => {}}
      />,
    )

    await screen.findAllByRole('list', { name: /sources/i })
    expect(linkedNumbers()).toEqual(expected)
    expect(citedRows()).toEqual(expected)
  })
})
