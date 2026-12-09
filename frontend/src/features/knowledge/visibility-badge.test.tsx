import { afterEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import { jsonResponse, renderElement, stubFetch } from '../../test/harness.tsx'
import { VisibilityBadge } from './visibility-badge.tsx'

const CUSTOMER = {
  id: '00000000-0000-0000-0000-000000000001',
  email: 'una@example.com',
  displayName: 'Una User',
  roles: ['USER'],
  language: 'en',
}

const SUPPORT = { ...CUSTOMER, id: '00000000-0000-0000-0000-000000000002', roles: ['SUPPORT'] }

const ACME = {
  id: '00000000-0000-0000-0000-0000000b0001',
  name: 'Acme Corp',
  firstResponseSlaMinutes: 240,
}

describe('VisibilityBadge', () => {
  afterEach(() => vi.unstubAllGlobals())

  it.each([
    ['PUBLIC', 'Public'],
    ['INTERNAL', 'Internal'],
  ] as const)('badges a %s source as %s', async (visibility, label) => {
    stubFetch([['/api/auth/session', () => jsonResponse(CUSTOMER)]])

    renderElement(<VisibilityBadge visibility={visibility} organizationId={null} />)

    expect((await screen.findByText(label)).getAttribute('data-visibility')).toBe(visibility)
  })

  it("badges an organization's source as the customer's own organization, without asking for names", async () => {
    const calls = stubFetch([
      ['/api/auth/session', () => jsonResponse(CUSTOMER)],
      ['/api/organizations', () => jsonResponse([ACME])],
    ])

    renderElement(<VisibilityBadge visibility="ORGANIZATION" organizationId={ACME.id} />)

    expect((await screen.findByText('Your organization')).getAttribute('data-visibility')).toBe(
      'ORGANIZATION',
    )
    expect(calls.some((call) => call.url.includes('/api/organizations'))).toBe(false)
  })

  it("names the organization of an organization's source for support staff", async () => {
    stubFetch([
      ['/api/auth/session', () => jsonResponse(SUPPORT)],
      ['/api/organizations', () => jsonResponse([ACME])],
    ])

    renderElement(<VisibilityBadge visibility="ORGANIZATION" organizationId={ACME.id} />)

    expect((await screen.findByText('Acme Corp')).getAttribute('data-visibility')).toBe(
      'ORGANIZATION',
    )
    expect(screen.queryByText('Your organization')).toBeNull()
  })
})
