-- ============================================================
-- PHASE 5: ANALYTICAL QUERIES & EXPLAIN ANALYZE SCRIPT
-- Target: PostgreSQL 16+
-- ============================================================

-- Query 1: Top 10 Accounts by Transaction Volume
-- Uses UNION ALL to avoid OR-join index bypass
EXPLAIN ANALYZE
WITH account_transactions AS (
    SELECT source_account_id AS account_id, amount
    FROM bank_transaction
    WHERE status = 'SUCCESS' AND source_account_id IS NOT NULL
    UNION ALL
    SELECT destination_account_id AS account_id, amount
    FROM bank_transaction
    WHERE status = 'SUCCESS' AND destination_account_id IS NOT NULL
)
SELECT
    at.account_id,
    c.full_name           AS customer_name,
    COUNT(*)              AS transaction_count,
    SUM(at.amount)        AS total_volume
FROM account_transactions at
JOIN account a  ON at.account_id = a.account_id
JOIN customer c ON a.customer_id = c.customer_id
GROUP BY at.account_id, c.full_name
ORDER BY total_volume DESC
LIMIT 10;

-- Query 2: Failed Transactions Grouped by Reason
EXPLAIN ANALYZE
SELECT
    ft.error_category,
    COUNT(*)                           AS failure_count,
    ROUND(COUNT(*) * 100.0 /
          SUM(COUNT(*)) OVER (), 2)    AS percentage,
    MIN(ft.failed_at)                  AS first_occurrence,
    MAX(ft.failed_at)                  AS latest_occurrence
FROM failed_transaction ft
GROUP BY ft.error_category
ORDER BY failure_count DESC;

-- Query 3: Daily Transaction Volume by Type
EXPLAIN ANALYZE
SELECT
    DATE(bt.created_at)    AS transaction_date,
    bt.type                AS transaction_type,
    COUNT(*)               AS total_count,
    SUM(bt.amount)         AS total_amount,
    AVG(bt.amount)         AS average_amount,
    MIN(bt.amount)         AS min_amount,
    MAX(bt.amount)         AS max_amount
FROM bank_transaction bt
WHERE bt.status = 'SUCCESS'
GROUP BY DATE(bt.created_at), bt.type
ORDER BY transaction_date DESC, total_amount DESC;

-- Query 4: Accounts with More Than N Transactions (e.g., N = 10)
EXPLAIN ANALYZE
SELECT
    a.account_id,
    c.full_name            AS customer_name,
    a.balance              AS current_balance,
    a.status               AS account_status,
    COUNT(bt.transaction_id) AS transaction_count
FROM account a
JOIN customer c            ON a.customer_id = c.customer_id
JOIN bank_transaction bt   ON a.account_id  = bt.source_account_id
WHERE bt.status = 'SUCCESS'
GROUP BY a.account_id, c.full_name, a.balance, a.status
HAVING COUNT(bt.transaction_id) > 10
ORDER BY transaction_count DESC;

-- Query 5: Complete Transaction History for a Customer (e.g., customer_id = 1501)
-- Uses UNION ALL instead of OR so PostgreSQL uses idx_txn_source_account and idx_txn_dest_account
EXPLAIN ANALYZE
WITH customer_accounts AS (
    SELECT account_id FROM account WHERE customer_id = 1501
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
