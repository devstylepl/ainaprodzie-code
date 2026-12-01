## Validation

### Server-Side Always, Client-Side for Feedback
The server validates every request; the SPA validates only for feedback before a round trip and yields to the server's verdict.

### Every Problem at Once, by Field
Field checks collect `FieldError`s via `platform.Validations` and throw once, so one 422 reports every invalid field. A `FieldError`'s `code` (`language.unknown`, `field.required`) is the contract the SPA translates; its `message` is developer text.

### Allowlists Over Blocklists
Check a fixed-vocabulary value against the allowed values (`requireAllowed`), not forbidden ones.

### Business Rules in the Domain
Who may do what and which state allows it live where ADR 0002 and ADR 0005 put them, never in a controller: `TicketCommands` (who may act), the `Ticket` record's transitions (what the state allows).

### Store Text as Written
Text people write (titles, descriptions, comments) is stored and returned exactly as written, never escaped on input. Injection is prevented where the text is used: bound as a SQL parameter ([queries.md](../backend/queries.md)) and rendered as text by React.
