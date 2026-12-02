-- ============================================================
-- Report 1: Top 10 Accounts by Transaction Volume
-- Target: PostgreSQL 16+
-- ============================================================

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
