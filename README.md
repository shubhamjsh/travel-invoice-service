# Travel transactions and invoice snapshots

A Java 21 Spring Boot API for recording flights, hotel stays, rail journeys and Navan charges. PostgreSQL 16 persists the transactions and frozen invoice lines. See [architecture and concurrency](ARCHITECTURE.md).

## Run

With Docker running, generate a local database password once from the repository root. Skip this step if you already have a configured `.env` file.

```sh
(umask 077 && set -C && printf 'POSTGRES_PASSWORD=%s\n' "$(openssl rand -hex 32)" > .env)
```

Keep `.env` private. Git ignores it. Compose requires a nonempty `POSTGRES_PASSWORD`. If you already have a PostgreSQL volume, use its existing password or change the password for the `travel` role in PostgreSQL first. Editing `.env` alone does not change an existing database password.

Generate missing API credentials in the same private file. Both tokens must be distinct 64-character lowercase hex strings.

```sh
for key in API_READ_TOKEN API_WRITE_TOKEN; do
  grep -q "^$key=" .env || printf '%s=%s\n' "$key" "$(openssl rand -hex 32)" >> .env
done
```

Send `Authorization: Bearer <token>` on every transaction and invoice request. `API_READ_TOKEN` permits GET. `API_WRITE_TOKEN` permits GET, POST, PATCH and DELETE. Missing or invalid credentials return HTTP 401. A reader attempting a write receives HTTP 403. The public readiness endpoint is `GET /health`.

These shared credentials grant access across all records. Use HTTPS beyond localhost. To rotate a token, replace its value in `.env` and recreate the API container.

Start both services with the following command.

```sh
docker compose up --build
```

Check `curl -fsS http://localhost:8080/health` after startup. This readiness check returns HTTP 200 with `{"status":"UP"}` when PostgreSQL connectivity is verified and HTTP 503 with `{"status":"DOWN"}` otherwise.

The API binds to localhost. Set `API_PORT` to change the published port. The database is internal to Compose and uses a named volume. `docker compose down` stops the service and retains the data.

## Test

With JDK 21 and Docker running, execute the entire suite from the repository root.

```sh
./mvnw test
```

The Maven Wrapper downloads Maven. Testcontainers starts an isolated PostgreSQL database, Flyway applies the same migration as the application, and HTTP tests use a random port. The tests do not require the Compose stack. The first build and test run require network access for dependencies and Docker images.

## Test the APIs with Postman

1. Follow the [startup instructions](#run) and verify that `http://localhost:8080/health` returns `{"status":"UP"}`.
2. In Postman Desktop, click **Import** and select [Travel-Invoice-Demo.postman_collection.json](./Travel-Invoice-Demo.postman_collection.json) from the project root.
3. Set the local Postman environment variable `travelWriteToken` to the value of `API_WRITE_TOKEN` from `.env`. Activate that environment and click **Run** on **Travel Invoice Demo**. Keep the value private.
4. Run all 10 requests once in the listed order so later requests can reuse the IDs saved by earlier ones.
5. Check that all 10 status tests pass. The last two requests delete the demo invoice and flight.

## Walk through the fixtures

Run the following blocks in order in the same Bash or Zsh shell with `curl` and `jq` installed. Start with the five fixture external IDs unused. The last block removes this demo's records. JSON is the request and response format.

### POST /transactions

```sh
travel_curl() {
  curl -H @<(sed -n 's/^API_WRITE_TOKEN=/Authorization: Bearer /p' .env) "$@"
}
base=http://localhost:8080
seeds=fixtures/task-b/seed-payloads.json

create_tx() {
  local response

  response=$(jq -c ".$1" "$seeds" | travel_curl -sS --fail-with-body \
    -X POST "$base/transactions" \
    -H 'Content-Type: application/json' \
    -d @-) || {
      echo "$response" | jq >&2
      return 1
    }

  echo "✅ $1 transaction created successfully (201 Created)" >&2
  echo "$response" | jq >&2
  echo "$response" | jq -er .id
}

flight=$(create_tx flight)
hotel=$(create_tx hotel)
rail=$(create_tx rail)
trip=$(create_tx trip_fee)
agent=$(create_tx agent_call_fee)
```

### GET /transactions/{id}

Fetch the flight with its metadata, taxes and fees.

```sh
travel_curl -fsS -X GET "$base/transactions/$flight" | jq
```

### GET /transactions

List two summaries per page. Use the first response’s `next_cursor` to fetch the next page.

```sh
page=$(travel_curl -fsS -X GET "$base/transactions?limit=2")
printf '%s\n' "$page" | jq
cursor=$(printf '%s\n' "$page" | jq -er .next_cursor)
travel_curl -fsS -X GET "$base/transactions?limit=2&cursor=$cursor" | jq
```

#### Check duplicate transaction handling

Post the flight again. Expect HTTP 409 with the original `id`. The count below should be 1 on this five-record dataset.

```sh
jq -c .flight "$seeds" | travel_curl -sS -i -w '\n' "$base/transactions" \
  -H 'Content-Type: application/json' -d @-
travel_curl -fsS "$base/transactions" | jq '[.items[] | select(.external_id == "flight-TXL-LHR-2026-03-11")] | length'
```

### POST /invoices

```sh
ids=$(jq -nc --args '{transaction_ids: $ARGS.positional}' "$flight" "$hotel" "$rail" "$trip" "$agent")
bill=$(travel_curl -fsS "$base/invoices" -H 'Content-Type: application/json' -d "$ids" | jq -er .id)
```

### GET /invoices/{id}

Fetch the saved snapshot. Expect five lines, EUR 685.70, two tax groups and two fee groups.

```sh
travel_curl -fsS -X GET "$base/invoices/$bill" | jq
```

### GET /invoices

List up to ten invoice summaries, newest first.

```sh
travel_curl -fsS -X GET "$base/invoices?limit=10" | jq
```

### Check billed transaction protection

Both requests return HTTP 409 while the invoice includes the flight.

```sh
travel_curl -sS -i -w '\n' -X PATCH "$base/transactions/$flight" \
  -H 'Content-Type: application/json' -d '{"total":225}'
travel_curl -sS -i -w '\n' -X DELETE "$base/transactions/$flight"
```

### PATCH /invoices/{id}

Replace the entire snapshot with just the hotel. This releases the flight for editing.

```sh
single=$(jq -nc --arg id "$hotel" '{transaction_id: $id}')
travel_curl -fsS -X PATCH "$base/invoices/$bill" \
  -H 'Content-Type: application/json' -d "$single" | jq
```

### PATCH /transactions/{id}

Update the flight total and clear its fees. Omitted fields stay unchanged.

```sh
travel_curl -fsS -X PATCH "$base/transactions/$flight" \
  -H 'Content-Type: application/json' -d '{"total":225,"fee_lines":[]}' | jq
```

### DELETE /invoices/{id}

Expect HTTP 204 with an empty body. Fetch the hotel to confirm its transaction still exists.

```sh
travel_curl -fsS -i -X DELETE "$base/invoices/$bill"
travel_curl -fsS -X GET "$base/transactions/$hotel" | jq
```

The single-ID payload also works on POST. Remove this second invoice before cleanup.

```sh
one=$(travel_curl -fsS "$base/invoices" -H 'Content-Type: application/json' -d "$single" | jq -er .id)
travel_curl -fsS -i -X DELETE "$base/invoices/$one"
```

### DELETE /transactions/{id}

Delete the unbilled flight. Expect HTTP 204 with an empty body.

```sh
travel_curl -fsS -i -X DELETE "$base/transactions/$flight"
```

Remove the remaining demo transactions.

```sh
for id in "$hotel" "$rail" "$trip" "$agent"; do
  travel_curl -fsS -i -X DELETE "$base/transactions/$id"
done
```

## API decisions

- Unknown top-level fields on transaction and invoice POST requests return HTTP 400. Transaction `metadata` preserves extension fields.
- POST returns 201 with a UUID, GET and PATCH return 200, and DELETE returns 204. Missing records return 404. Invalid input returns 400. A duplicate `external_id` returns 409 and the original `id`. Identity is case-sensitive, with no surrounding whitespace, and can be reused after deletion. Persistent concurrent deletion during duplicate lookup returns a retryable 503.
- Supply `occurred_at` as an ISO-8601 instant and `currency` as three uppercase letters. Times are stored at microsecond precision. Monetary values use `BigDecimal` and `NUMERIC(19,2)` across currencies. Fractional tax rates use `NUMERIC(9,6)`. Values that require rounding or overflow are rejected. Signed amounts are allowed.
- PATCH on a transaction accepts `total`, `occurred_at`, `metadata`, `tax_lines` and `fee_lines`. Omitted fields stay unchanged. Supplied objects and lists replace the entire field. Use `[]` to clear a list. Nulls, unsupported fields and empty patches are rejected. A billed transaction cannot be changed or deleted (409).
- Invoice POST and PATCH accept `transaction_id` or a nonempty `transaction_ids` list. The default maximum is 100, configurable with `travel.max-invoice-items`. Repeated IDs within one invoice and mixed currencies return 409. Multiple invoices can include the same transaction. PATCH replaces the snapshot atomically. Gross totals are summed once. Tax groups use exact name and normalized rate, with absent rate distinct from zero. Fees group by exact name.
- Both lists return summaries in descending `(created_at, id)` order. Use `limit` (default 50, range 1–100) and the previous `next_cursor` until `has_more` is false. SQL fetches at most `limit + 1`. Composite indexes support this ordering. Primary keys index detail lookups and ordered children. A unique index enforces `external_id` and `invoice_lines(transaction_id)` indexes membership checks.
