CREATE TABLE transactions (
    id UUID PRIMARY KEY,
    external_id VARCHAR(255) NOT NULL UNIQUE,
    type VARCHAR(20) NOT NULL CHECK
        (type IN ('flight','hotel','rail','navan_fee')),
    currency VARCHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    occurred_at TIMESTAMPTZ NOT NULL,
    total NUMERIC(19,2) NOT NULL,
    metadata JSONB NOT NULL CHECK (jsonb_typeof(metadata) = 'object'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE transaction_tax_lines (
    transaction_id UUID NOT NULL REFERENCES transactions(id) ON DELETE CASCADE,
    position INTEGER NOT NULL CHECK (position >= 0),
    name TEXT NOT NULL,
    rate NUMERIC(9,6),
    amount NUMERIC(19,2) NOT NULL,
    PRIMARY KEY (transaction_id, position)
);

CREATE TABLE transaction_fee_lines (
    transaction_id UUID NOT NULL REFERENCES transactions(id) ON DELETE CASCADE,
    position INTEGER NOT NULL CHECK (position >= 0),
    name TEXT NOT NULL,
    amount NUMERIC(19,2) NOT NULL,
    PRIMARY KEY (transaction_id, position)
);

CREATE TABLE invoices (
    id UUID PRIMARY KEY,
    currency VARCHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    grand_total NUMERIC(19,2) NOT NULL,
    tax_rollup JSONB NOT NULL CHECK (jsonb_typeof(tax_rollup) = 'array'),
    fee_rollup JSONB NOT NULL CHECK (jsonb_typeof(fee_rollup) = 'array'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE invoice_lines (
    invoice_id UUID NOT NULL REFERENCES invoices(id) ON DELETE CASCADE,
    position INTEGER NOT NULL CHECK (position >= 0),
    transaction_id UUID NOT NULL REFERENCES transactions(id) ON DELETE RESTRICT,
    type VARCHAR(20) NOT NULL CHECK
        (type IN ('flight','hotel','rail','navan_fee')),
    external_id VARCHAR(255) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    total NUMERIC(19,2) NOT NULL,
    metadata JSONB NOT NULL CHECK (jsonb_typeof(metadata) = 'object'),
    tax_lines JSONB NOT NULL CHECK (jsonb_typeof(tax_lines) = 'array'),
    fee_lines JSONB NOT NULL CHECK (jsonb_typeof(fee_lines) = 'array'),
    PRIMARY KEY (invoice_id, position),
    UNIQUE (invoice_id, transaction_id)
);

CREATE INDEX idx_invoice_lines_transaction_id ON invoice_lines(transaction_id);
CREATE INDEX idx_transactions_page ON transactions(created_at DESC, id DESC);
CREATE INDEX idx_invoices_page ON invoices(created_at DESC, id DESC);
