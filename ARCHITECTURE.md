# Travel transactions and invoices

One Java 21 Spring Boot process serves both resources. Spring JDBC makes lock order, statement boundaries and batch writes explicit. Flyway owns the [PostgreSQL schema](src/main/resources/db/migration/V1__initial_schema.sql). The only persistent state is in PostgreSQL.

```mermaid
flowchart LR
    TC[TransactionController] --> TS[TransactionService]
    IC[InvoiceController] --> IS[InvoiceService]
    TS --> MV[MetadataValidator]
    TS --> TR[TransactionRepository]
    TS --> IR[InvoiceRepository]
    IS --> TR
    IS --> IR
    IS --> SB[InvoiceSnapshotBuilder]
    TR --> DB[(PostgreSQL)]
    IR --> DB
```

## Tables and models

```mermaid
erDiagram
    TRANSACTIONS ||--o{ TRANSACTION_TAX_LINES : owns
    TRANSACTIONS ||--o{ TRANSACTION_FEE_LINES : owns
    TRANSACTIONS ||--o{ INVOICE_LINES : membership
    INVOICES ||--|{ INVOICE_LINES : owns
```

Transaction headers store identity, type, time, currency and gross amount. Separate child tables preserve tax and fee order with `(transaction_id, position)`. Only tax lines carry an optional fractional rate. Deleting an unbilled transaction cascades to both lists.

The API binds metadata by transaction type to a sealed set of records. Flight records validate origin, destination, fare and coupons with flight numbers. Hotels include a property name, structured address, dates, nights, room rate and optional extras. Rail preserves every leg, including optional train number and `class`. Navan's `trip_fee` and `agent_call_fee` are independent transactions. Validated JSONB preserves extensions without joins or nullable columns for unrelated types. Nested validation lives in Java. No endpoint searches metadata, so there is no JSON index.

## Concurrent writes

Service methods own database transactions. At `READ COMMITTED`, `INSERT ... ON CONFLICT (external_id) DO NOTHING RETURNING id` lets the unique index choose the winning POST. A losing request reads the committed ID in a fresh statement and returns 409. If a delete removes the winner before lookup, retry the insert up to twice. Validate the envelope first, then check nested details for the winning insert so the duplicate fixture's empty coupon list cannot mask the conflict. Validation or child-write failures roll back the whole insert.

Transaction PATCH and DELETE lock the header `FOR UPDATE`, then check invoice membership in a **separate statement**. This sees invoices committed while waiting. Invoice POST and PATCH lock requested sources `FOR SHARE` in UUID order before reading taxes and fees. An overlapping source edit either commits before the snapshot or observes membership and returns 409. Shared locks allow other invoices to read the same sources. Every child write goes through its parent lock.

## Frozen invoices

A pure builder restores request order, copies all line details, sums gross amounts and groups taxes by name and normalized rate and fees by name. Exact decimal calculations reject rounding and overflow. PostgreSQL stores rollups and totals on the invoice and copies transaction fields, metadata and separate tax and fee arrays onto each invoice line. The source FK restricts deletion and tracks membership. Invoice GET reads only invoice tables. Multi-query detail reads use read-only `REPEATABLE READ` to keep headers and children consistent.

Invoice PATCH and DELETE lock the invoice header first. PATCH builds the new snapshot before replacing lines in one commit, preserving the invoice ID and creation time. DELETE cascades only to snapshot lines. Until removal commits, a source edit can still observe the old membership and return 409. A source becomes editable once its final membership is gone. No revision history is retained.

## High volume

- **Hot writes.** Duplicate POSTs wait on a unique key. Concurrent edits to a single booking wait on its row lock. Long waits consume connection-pool slots. Source loading uses three queries per invoice, followed by a header write and batched line inserts. The 100-source default limits lock duration and memory use. Large JSON payloads still increase snapshot storage and write cost.
- **Reads.** Primary keys serve lookups and ordered children. `invoice_lines(transaction_id)` supports membership checks. Both lists select summary columns with a `(created_at DESC, id DESC)` index and `LIMIT limit+1`, avoiding deep offsets and full counts. Each page reflects its own database snapshot. There is no guarantee of a single point-in-time view across pages.
- **Verification.** A local `EXPLAIN ANALYZE` with 20,000 temporary transaction rows and a cursor after row 15,000 used `idx_transactions_page` and returned 51 index rows. The equivalent offset plan scanned 20,000 rows. This checks the access path for one dataset. Production throughput depends on payload size, contention and database capacity.
