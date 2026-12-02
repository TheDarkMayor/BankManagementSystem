-- ============================================================
-- Report 4: Accounts with More Than N Transactions
-- Target: PostgreSQL 16+
-- Note: Replace 10 in the HAVING clause with your desired threshold N.
-- ============================================================

WITH account_transactions AS (
    SELECT source_account_id AS account_id, transaction_id
    FROM bank_transaction
    WHERE status = 'SUCCESS' AND source_account_id IS NOT NULL
    UNION ALL
    SELECT destination_account_id AS account_id, transaction_id
    FROM bank_transaction
    WHERE status = 'SUCCESS' AND destination_account_id IS NOT NULL
)
SELECT
    a.account_id,
    c.full_name              AS customer_name,
    a.balance                AS current_balance,
    a.status                 AS account_status,
    COUNT(*)                 AS transaction_count
FROM account a
JOIN customer c            ON a.customer_id = c.customer_id
JOIN account_transactions at ON a.account_id = at.account_id
GROUP BY a.account_id, c.full_name, a.balance, a.status
HAVING COUNT(*) > 10 -- Replace 10 with N
ORDER BY transaction_count DESC;
