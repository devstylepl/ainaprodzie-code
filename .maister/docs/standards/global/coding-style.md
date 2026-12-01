## Coding Style

### Automatic Formatting
The lefthook pre-commit hook runs oxfmt (`frontend/.oxfmtrc.jsonc`) on staged files and `pnpm format:check` is a frontend check, so unformatted code fails before review.

### Names From the Domain
Use `GLOSSARY.md` terms and the surrounding code's names, never cryptic abbreviations.

### No Dead Code
Remove unused imports, commented-out blocks and orphaned functions.

### No Backward Compatibility Unless Required
Add a backward-compatibility path only when explicitly needed.

### DRY (Don't Repeat Yourself)
Extract logic repeated and bound to change together; one caller is no reason for an abstraction ([minimal-implementation.md](minimal-implementation.md)).

### Set Membership on a Nullable Value Guards the Null
`Set.of`, `List.of` and `Map.of` throw `NullPointerException` from `contains(null)`: check a nullable value (an optional role or context) for null first, in one place that says what null means (here: in no value set).

```java
return values == null || value != null && values.contains(value);
```
