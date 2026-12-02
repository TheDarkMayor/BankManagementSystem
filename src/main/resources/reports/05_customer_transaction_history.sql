-- ============================================================
-- Report 5: Complete Transaction History for a Customer
-- Target: PostgreSQL 16+
-- Note: Replace 1 with the target customer_id.
-- Uses UNION ALL so PostgreSQL leverages idx_txn_source_account and idx_txn_dest_account.
-- ============================================================

WITH customer_accounts AS (
    SELECT account_id
    FROM account
    WHERE customer_id = 1 -- Replace 1 with target customer_id
)
SELECT
    bt.transaction_id,
    bt.created_at,
    bt.type,
    bt.source_account_id,
    bt.destination_account_id,
    bt.amount,
    bt.status,
    bt.channel,
    'DEBIT' AS direction
FROM bank_transaction bt
WHERE bt.source_account_id IN (SELECT account_id FROM customer_accounts)
UNION ALL
SELECT
    bt.transaction_id,
    bt.created_at,
    bt.type,
    bt.source_account_id,
    bt.destination_account_id,
    bt.amount,
    bt.status,
    bt.channel,
    'CREDIT' AS direction
FROM bank_transaction bt
WHERE bt.destination_account_id IN (SELECT account_id FROM customer_accounts)
ORDER BY created_at DESC;
