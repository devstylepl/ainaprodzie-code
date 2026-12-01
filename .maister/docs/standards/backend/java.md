## Java Language

### Modern Java 25
Use records for data carriers, sealed interfaces for closed variants, switch expressions and pattern matching (`instanceof`, record patterns) over `if`/`else` chains and casts, text blocks for SQL, `getFirst()`/`getLast()`, and `var` where the type is evident.

### Markdown Documentation Comments
Documentation comments are Markdown `///` (JEP 467), not `/** */`: backticks for code, `[Type]` and `[Type#member]` for links, an empty `///` line between paragraphs, `-` for lists. Text Markdown would read as markup (a glob `/api/**`, `{type, errors[]}`) goes in a code span. `-Xlint:dangling-doc-comments` flags a `///` block attached to no declaration.

```java
/// The read side of tickets. Visibility is enforced here and nowhere else.
///
/// See [TicketFilter] for the criteria a list accepts.
class TicketQueries {
```

### JSpecify Nullness
Every new package declares `@NullMarked` (`org.jspecify.annotations`) in `package-info.java`, so its types are non-null unless `@Nullable`; the file is no Spring Modulith module declaration. `auth` and `platform` get it at their nullness review.

`@Nullable` is type-use, beside the type: `private @Nullable String category`, `@Nullable UUID teamId` (record component), `static @Nullable Instant optionalInstant(...)` (return type).

A value absent only for some kinds of object is a sealed type, not a `@Nullable` field checked against a flag: a `Caller` is a `Customer(UUID id, UUID organizationId)` or a `Support(UUID id)`.
