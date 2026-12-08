-- Debts become one record per person with a running ledger of signed movements.
-- A positive amount raises what the person owes the user; a negative one lowers it.
-- The balance is the sum and may change sign (then the user owes the person).
CREATE TABLE debt_contacts (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT       NOT NULL REFERENCES users (id),
    name       VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX uq_debt_contacts_user_name ON debt_contacts (user_id, lower(name));

CREATE TABLE debt_movements (
    id         BIGSERIAL PRIMARY KEY,
    contact_id BIGINT         NOT NULL REFERENCES debt_contacts (id) ON DELETE CASCADE,
    user_id    BIGINT         NOT NULL REFERENCES users (id),
    amount     NUMERIC(14, 2) NOT NULL CHECK (amount <> 0),
    date       DATE           NOT NULL,
    note       VARCHAR(255),
    created_at TIMESTAMPTZ    NOT NULL DEFAULT now()
);

CREATE INDEX idx_debt_movements_contact ON debt_movements (contact_id);
CREATE INDEX idx_debt_movements_user ON debt_movements (user_id);

-- One contact per person, grouping the old debts by name regardless of case.
-- The earliest spelling wins.
INSERT INTO debt_contacts (user_id, name, created_at)
SELECT DISTINCT ON (user_id, lower(trim(counterparty)))
       user_id, trim(counterparty), created_at
FROM debts
ORDER BY user_id, lower(trim(counterparty)), created_at, id;

-- The original amount of each debt, signed from the user's point of view.
INSERT INTO debt_movements (contact_id, user_id, amount, date, note, created_at)
SELECT c.id, d.user_id,
       CASE d.direction WHEN 'THEY_OWE_ME' THEN d.original_amount ELSE -d.original_amount END,
       d.date, d.concept, d.created_at
FROM debts d
JOIN debt_contacts c ON c.user_id = d.user_id AND lower(c.name) = lower(trim(d.counterparty));

-- Each payment moves the balance back towards zero.
INSERT INTO debt_movements (contact_id, user_id, amount, date, note, created_at)
SELECT c.id, p.user_id,
       CASE d.direction WHEN 'THEY_OWE_ME' THEN -p.amount ELSE p.amount END,
       p.date, coalesce(p.note, 'Pago · ' || d.concept), p.created_at
FROM debt_payments p
JOIN debts d ON d.id = p.debt_id
JOIN debt_contacts c ON c.user_id = d.user_id AND lower(c.name) = lower(trim(d.counterparty));

DROP TABLE debt_payments;
DROP TABLE debts;
