Structural conventions for the React SPA in `frontend/`, served from the API's jar.

# SPA Architecture Standards

### Vite SPA, No SSR
React + Vite SPA, no server-side rendering (Next.js rejected): an authenticated shell has no SEO use case, and the jar serves the built bundle as static files.

### Internationalization-Ready, English Default
All user-facing copy goes through i18n keys: English is default, Polish shipped, and `frontend/src/i18n/i18n-keys.test.ts` fails on a key missing from either. Codes (contract role names, language codes) stay untranslated in data; only their display labels are translated.

### English URL Paths, Translated UI Copy
Route paths, segments and query-parameter names are English (`/login`, `/tickets/:id`, `?next=`), so a Polish label sits on an English path: the URL is a technical contract shared with the backend, deep links and tests.

### Plurals via i18next Plural Keys
A string carrying a count uses i18next plural keys (`_one` / `_few` / `_many` / `_other`), never plain interpolation: Polish has three plural forms (1 and 5 share one, 2 to 4 differ). The rule is grammatical agreement, so a number with no inflecting word (a label-colon-number) stays plain interpolation. `i18n-keys.test.ts` accepts the un-suffixed base of a plural key.

### A Link Inside a Sentence Goes Through `Trans`, Under a Tag Name That Is No HTML Element
A translated sentence holding a link or emphasis stays one key with the markup a named tag in it, rendered by `<Trans components={{ … }}>` (the closed-ticket notice's `<newTicket>create a new ticket</newTicket>`), so each language orders its words around the link. Name the tag after its role: i18next parses the string as HTML, and a void element's name (`link`, `br`, `img`, `input`, `hr`, `meta`) closes the tag at once, so the component renders empty. Nothing fails to compile or lint and a text query still finds the sentence; only a query of the link by role and name catches it.

### i18n Bundles Registered Centrally, Never by the Feature
Every translation namespace is registered in `frontend/src/i18n/index.ts`, in the `resources` map passed to `init()`, never by a feature (`addResourceBundle`, a side-effect import, a lazy import in the page). A component reaching a namespace whose module it did not import renders **raw keys**, with no exception or console error for `tsc`, lint or an unrendered unit test to see. Side-effect imports are the trap: a bare `import './x.ts'` looks like the dead import an "unused imports" cleanup deletes, and a type-only import never emits. Bundles are small; splitting buys no load time.

### TypeScript Strict Mode with Generated API Types
TypeScript strict; the OpenAPI-generated types (`frontend/src/api/types.gen.ts`, from `docs/api/openapi.json`) are the single wire contract, never hand-written request/response types. Lint with oxlint, format with oxfmt.

### Enum-Keyed Maps Are Exhaustive Over the Type, and the Lookup Is Still Guarded
*Compile side*: derive the vocabulary type from the OpenAPI contract and key every style/variant/label map as `Record<Enum, ...>`, so a value the contract gains is a **compile error** (a `?? MAP.SOME_MEMBER` fallback silently picks the wrong branch).

*Runtime side*: `Record<Enum, ...>` guarantees the **map**, not the **payload**. After a deploy a tab can run a bundle older than the server that answered it, so an unguarded `MAP[value].prop` throws and unmounts the page. The guard is **visibly not one of the enum members** (render the raw value neutrally so the drift reports itself), never a default impersonating one.

```ts
type Role = components['schemas']['SessionUser']['roles'][number]

const CHIP_STYLES: Record<Role, ChipStyle> = { /* ... */ }

const UNKNOWN_ROLE_STYLE = { bg: 'bg.subtle', color: 'fg.subtle' }
const style = CHIP_STYLES[role] ?? UNKNOWN_ROLE_STYLE
```

### State Management Split
TanStack Query owns server state (the session, meta and every API read; mutations invalidate or set the affected queries). A list's filters and paging live in the URL's query string under the API's parameter names, so reload, back and shared links restore it; other client state is local (`useState`, `useReducer`) in the component that owns it. A draft that must survive leaving the page goes to `sessionStorage`, keyed by user and the thing drafted (`use-comment-draft.ts`). No global client store until a feature needs one.

Ticket writes on the ticket page go through `useTicketWrites`: an editor never calls a ticket mutation or keeps a refusal message of its own, so the refusal rules (a conflict per place until its Reload, one refusal message on the page) live in one place.

A URL outlives its data (a link shared days later, a hand edit), so a list reads its URL defensively and writes it only on a real change:
- **Drop what the API would refuse** before the request (an unknown enum value, a malformed id, a negative or non-numeric page), so an edited URL never becomes a 400.
- **A page past the end moves to the last page** (replacing the history entry), so the empty state never sits beside an impossible range such as "21–20 of 20".
- **Any filter change returns to the first page, but a pick that changes nothing writes nothing**, so re-picking a value or re-submitting a search keeps the reader's page.

### A Failed Refetch Keeps What Is on Screen
A background refetch (returning to the tab, after a write, Try again) can fail while earlier data is cached; TanStack Query then sets `error` *and* keeps `data`, so a view branching on `query.error` discards a loaded page, and the reader's typing, over a network blip. Branch on `query.isLoadingError`: only a query that never loaded replaces its content with the failure. A refetch failure, if shown, sits beside the data (`ProblemText` with `onRetry`).

```tsx
if (ticket.isLoadingError) return <LoadFailure error={ticket.error} onRetry={ticket.refetch} />
```

### Flat State, Derived Values in Render
Keep component state minimal and primitive; derive display values and handlers during render (useMemo/useCallback as needed).
