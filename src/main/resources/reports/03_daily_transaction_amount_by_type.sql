-- ============================================================
-- Report 3: Daily Transaction Amount by Transaction Type
-- Target: PostgreSQL 16+
-- ============================================================

SELECT
    DATE(bt.created_at)            AS transaction_date,
    bt.type                        AS transaction_type,
    COUNT(*)                       AS total_count,
    SUM(bt.amount)                 AS total_amount,
    ROUND(AVG(bt.amount), 2)       AS average_amount,
    MIN(bt.amount)                 AS min_amount,
    MAX(bt.amount)                 AS max_amount
FROM bank_transaction bt
WHERE bt.status = 'SUCCESS'
GROUP BY DATE(bt.created_at), bt.type
ORDER BY transaction_date DESC, total_amount DESC;
