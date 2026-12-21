# Travel transactions and invoice snapshots

A Java 21 Spring Boot API for recording flights, hotel stays, rail journeys and Navan charges. PostgreSQL 16 persists the transactions and frozen invoice lines. See [architecture and concurrency](ARCHITECTURE.md).

## Run

With Docker running, generate a local database password once from the repository root. Skip this step if you already have a configured `.env` file.

```sh
(umask 077 && set -C && printf 'POSTGRES_PASSWORD=%s\n' "$(openssl rand -hex 32)" > .env)
```

Keep `.env` private. Git ignores it. Compose requires a nonempty `POSTGRES_PASSWORD`. If you already have a PostgreSQL volume, use its existing password or change the password for the `travel` role in PostgreSQL first. Editing `.env` alone does not change an existing database password.

Start both services with the following command.

```sh
docker compose up --build
```

Check `curl -fsS http://localhost:8080/health` after startup. The API binds to localhost. Set `API_PORT` to change the published port. The database is internal to Compose and uses a named volume. `docker compose down` stops the service and retains the data.

## Test

With JDK 21 and Docker running, execute the entire suite from the repository root.

```sh
./mvnw test
```

The Maven Wrapper downloads Maven. Testcontainers starts an isolated PostgreSQL database, Flyway applies the same migration as the application, and HTTP tests use a random port. The tests do not require the Compose stack. The first build and test run require network access for dependencies and Docker images.

## Walk through the fixtures

Run the following blocks in order in the same Bash or Zsh shell with `curl` and `jq` installed. Start with the five fixture external IDs unused. The last block removes this demo's records. JSON is the request and response format.

### Create and read

```sh
base=http://localhost:8080
seeds=fixtures/task-b/seed-payloads.json
create_tx() {
  jq -c ".$1" "$seeds" | curl -fsS "$base/transactions" \
    -H 'Content-Type: application/json' -d @- | jq -er .id
}
flight=$(create_tx flight)
hotel=$(create_tx hotel)
rail=$(create_tx rail)
trip=$(create_tx trip_fee)
agent=$(create_tx agent_call_fee)

curl -fsS "$base/transactions/$flight" | jq
curl -fsS "$base/transactions?limit=2" | jq
cursor=$(curl -fsS "$base/transactions?limit=2" | jq -r .next_cursor)
curl -fsS "$base/transactions?limit=2&cursor=$cursor" | jq
```

Post the flight again. Expect HTTP 409 with the original `id`. The count below should be 1 on this five-record dataset.

```sh
jq -c .flight "$seeds" | curl -sS -i -w '\n' "$base/transactions" \
  -H 'Content-Type: application/json' -d @-
curl -fsS "$base/transactions" | jq '[.items[] | select(.external_id == "flight-TXL-LHR-2026-03-11")] | length'
```

### Invoice the trip

```sh
ids=$(jq -nc --args '{transaction_ids: $ARGS.positional}' "$flight" "$hotel" "$rail" "$trip" "$agent")
bill=$(curl -fsS "$base/invoices" -H 'Content-Type: application/json' -d "$ids" | jq -er .id)
curl -fsS "$base/invoices/$bill" | jq
curl -fsS "$base/invoices?limit=10" | jq
```

Expect five lines, EUR 685.70, two tax groups and two fee groups. The next two requests both return 409 while the flight is billed.

```sh
curl -sS -i -w '\n' -X PATCH "$base/transactions/$flight" -H 'Content-Type: application/json' -d '{"total":225}'
curl -sS -i -w '\n' -X DELETE "$base/transactions/$flight"
```

### Replace and delete

Replace the entire invoice with just the hotel. The flight is now editable. Delete the invoice and confirm the hotel still exists. The single-ID request also works on POST.

```sh
single=$(jq -nc --arg id "$hotel" '{transaction_id: $id}')
curl -fsS -X PATCH "$base/invoices/$bill" -H 'Content-Type: application/json' -d "$single" | jq
curl -fsS -X PATCH "$base/transactions/$flight" -H 'Content-Type: application/json' -d '{"total":225,"fee_lines":[]}' | jq
curl -fsS -i -X DELETE "$base/invoices/$bill"
curl -fsS "$base/transactions/$hotel" | jq

one=$(curl -fsS "$base/invoices" -H 'Content-Type: application/json' -d "$single" | jq -er .id)
curl -fsS -i -X DELETE "$base/invoices/$one"
for id in "$flight" "$hotel" "$rail" "$trip" "$agent"; do
  curl -fsS -i -X DELETE "$base/transactions/$id"
done
```

## API decisions

- POST returns 201 with a UUID, GET and PATCH return 200, and DELETE returns 204. Missing records return 404. Invalid input returns 400. A duplicate `external_id` returns 409 and the original `id`. Identity is case-sensitive, with no surrounding whitespace, and can be reused after deletion. Persistent concurrent deletion during duplicate lookup returns a retryable 503.
- Supply `occurred_at` as an ISO-8601 instant and `currency` as three uppercase letters. Times are stored at microsecond precision. Monetary values use `BigDecimal` and `NUMERIC(19,2)` across currencies. Fractional tax rates use `NUMERIC(9,6)`. Values that require rounding or overflow are rejected. Signed amounts are allowed.
- PATCH on a transaction accepts `total`, `occurred_at`, `metadata`, `tax_lines` and `fee_lines`. Omitted fields stay unchanged. Supplied objects and lists replace the entire field. Use `[]` to clear a list. Nulls, unsupported fields and empty patches are rejected. A billed transaction cannot be changed or deleted (409).
- Invoice POST and PATCH accept `transaction_id` or a nonempty `transaction_ids` list. The default maximum is 100, configurable with `travel.max-invoice-items`. Repeated IDs within one invoice and mixed currencies return 409. Multiple invoices can include the same transaction. PATCH replaces the snapshot atomically. Gross totals are summed once. Tax groups use exact name and normalized rate, with absent rate distinct from zero. Fees group by exact name.
- Both lists return summaries in descending `(created_at, id)` order. Use `limit` (default 50, range 1–100) and the previous `next_cursor` until `has_more` is false. SQL fetches at most `limit + 1`. Composite indexes support this ordering. Primary keys index detail lookups and ordered children. A unique index enforces `external_id` and `invoice_lines(transaction_id)` indexes membership checks.
