import type { ReactNode } from 'react'
import { useLocation } from 'react-router'
import { BackToResults } from './back-to-results.tsx'
import { BackToTicket } from './back-to-ticket.tsx'
import { originSearch, originTicket } from './knowledge-origin.ts'

/**
 * The ticket page's way back when a search's results opened it: Back to
 * results and, for a search begun on another ticket, back to that ticket, in
 * place of `fallback`, the page's own All tickets. Opened any other way, it is
 * `fallback`. The ticket page's second seam with the knowledge base
 * (knowledge ADR 0001).
 */
export function KnowledgeBack(props: { reference: string; fallback: ReactNode }) {
  const state = useLocation().state as unknown
  const search = originSearch(state)
  if (!search) return props.fallback
  const ticket = originTicket(state)
  return (
    <>
      <BackToResults search={search} ticket={ticket} />
      {ticket && ticket !== props.reference && <BackToTicket reference={ticket} />}
    </>
  )
}
