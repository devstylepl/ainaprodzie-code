## API Design

### Resources and Commands
Paths sit under `/api` and name resources by plural kebab-case nouns (`/api/tickets`, `/api/tickets/customer-counts`), nested at most two resource levels deep, with a command's noun after them (`/api/tickets/{reference}/links/{linkedReference}`). Filters, sorting and paging are query parameters. A single-purpose ticket write is a command of its own (`POST /api/tickets/{reference}/close`, `/comments`). The fields a form saves together are one merge patch (`PATCH /api/tickets/{reference}`), whose body tells an absent field from `null` through a sealed type (ADR 0002).

### No Version in the Path
The SPA ships in the same jar as the API, and the committed contract with its drift check keeps the two in step ([architecture.md](architecture.md)).

### Status Codes Say What the Caller Can Do
`201` for a created resource, `401` without a session, `403` for a forbidden action, `404` for what does not exist or is not visible to the caller, `409` for a conflict with the current state, `412` and `428` for a stale or missing `If-Match` (ADR 0003), `422` for invalid fields ([validation.md](../global/validation.md)). Every refusal is problem+json ([error-handling.md](../global/error-handling.md)).

### Honest OpenAPI Schemas for Generated Clients
The committed OpenAPI contract generates the TypeScript types, so a misstated shape reaches every consumer. Mark response record components `@Schema(requiredMode = REQUIRED)` so clients carry no dead null-fallbacks; a field always present but sometimes null is required **and** nullable. A nullable object reference needs `anyOf: [{$ref}, {"type": "null"}]`: `@Schema(nullable = true)` on a `$ref` renders with an ignored sibling, so the generated type claims the field is always present. The first nullable reference brings a central `OpenApiCustomizer` that rewrites such properties for later ones.

```yaml
# Broken: sibling nullable is ignored, type claims non-null
lastComment:
  $ref: '#/components/schemas/CommentSummary'
  nullable: true

# Correct
lastComment:
  anyOf:
    - $ref: '#/components/schemas/CommentSummary'
    - type: 'null'
```

### Optional Request Fields Must Be Boxed Types
The request-side twin: **optional in the schema means boxed in Java** (a primitive is right on a `requiredMode = REQUIRED` field). Jackson 3 (Spring Boot 4) refuses to construct a record when a primitive creator property is absent, so the server rejects payloads its own schema allows, with a 400 "The request body could not be read." Box the type and read it with `Boolean.TRUE.equals(...)`; the contract regenerates byte-identical. Only a real browser shows it: backend tests build the record in Java (never absent), frontend tests mock `fetch` (never parsed).

```java
// Broken: schema says optional, the SPA omits it, Jackson 3 rejects the body
public record CloseTicketRequest(String resolution, boolean notifyCustomer) {}

// Correct: optional in the schema, boxed in Java
public record CloseTicketRequest(String resolution, @Schema(description = "...") Boolean notifyCustomer) {
	public boolean notifyRequested() {
		return Boolean.TRUE.equals(notifyCustomer);
	}
}
```

### Never Set an Explicit `type` on a `@Schema` Annotating an Enum
`@Schema(type = "string", ...)` on a Java enum makes springdoc inline it as a plain string and **discard the derived `enum` values**: every generated client widens the field to a bare `string`, and nothing fails: the server still accepts only valid constants and the degraded type still type-checks.

**Remove** the explicit `type` and let springdoc derive the constants (`allowableValues` writes the vocabulary a second time and recreates the drift). Pin the outcome with a contract test in `OpenApiExportTests`.

```java
// Broken: the explicit type suppresses the derived enum; clients get `string`
@Schema(type = "string", description = "Account role.")
public enum Role { USER, SUPPORT }

// Correct: springdoc derives the constants; one source of truth
@Schema(description = "Account role.")
public enum Role { USER, SUPPORT }
```

Each of these is a contract defect no ordinary test layer sees, so a contract test over the generated `openapi.json` guards it.
