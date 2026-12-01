## Models

### Singular snake_case Tables
Tables and columns are singular snake_case (`ticket`, `ticket_comment`, `organization`), except `app_user` (`user` is reserved). A record mirrors its table (`Ticket`).

### Timestamps as timestamptz
A row that changes has `created_at` and `updated_at` as `timestamptz` ([queries.md](queries.md) covers reading and writing).

### Constraints in the Database Too
Rules the data must always hold are also constraints (`NOT NULL`, `UNIQUE`, `CHECK`, foreign keys), so no migration or script breaks them; the service validates first, for a field error.

### Index Foreign Keys
Index foreign keys and the columns a list filters or orders by.

### Role Lists Are Sets
A user's roles are a set even in an array column or a `List`, since order means nothing. Store them in canonical order (the role enum's declaration order) so equal sets store identically, and compare them as sets, never with `List` equality: the same roles in another order are no change and trigger no audit entry, reissued invitation or session refresh. Pick one role as the first in canonical order, never the first received.
