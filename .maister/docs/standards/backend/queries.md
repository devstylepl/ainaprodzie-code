## Database Queries

### Named Parameters, Never Concatenation
Bind every value, even a server-produced one, as a named parameter on `JdbcClient` (`:id`): SQL text holds no value. Data access is hand-written SQL, no ORM (ADR 0005).

### Avoid N+1
A list loads what its rows need with a join or one query per relation for all rows (`WHERE id IN (:ids)`), not a query per row.

### Select Only Needed Columns
Select the columns you need, not `SELECT *`.

### Reading and Writing timestamptz Columns
Read `timestamptz` with `rs.getTimestamp(col).toInstant()`, not `rs.getObject(col, Instant.class)`, which the PostgreSQL JDBC driver rejects ("conversion to class java.time.Instant from timestamptz not supported"). Bind an `Instant` parameter as `Timestamp.from(instant)`: binding the `Instant` throws `Can't infer the SQL type to use for an instance of java.time.Instant`. Both compile clean, pass any test that skips the read or write, and 500 on the first real call. Nullable columns need a null-safe helper.

```java
private static Instant instantOrNull(ResultSet rs, String col) throws SQLException {
	Timestamp ts = rs.getTimestamp(col);
	return ts == null ? null : ts.toInstant();
}

private static void setInstantOrNull(PreparedStatement ps, int idx, Instant value) throws SQLException {
	ps.setTimestamp(idx, value == null ? null : Timestamp.from(value));
}
```

Bind a caller-supplied instant (a filter parameter) as `instant.atOffset(ZoneOffset.UTC)`, since `Timestamp` shifts dates before 1582-10-15; `Timestamp.from` serves server-made instants such as `now`.

### Transactions
A command that writes more than one row, or reads before it writes, runs in one transaction (`@Transactional` on the service method).

### No Query Cache
No query cache: data that changes per request (the session user, editable settings) is read per call, once per operation.
