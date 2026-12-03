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

-- ===================================================
-- Results for Failed Transactions Grouped by Reason
-- ===================================================

2026-12-02,WITHDRAWAL,6,40012,6668.67,1,10000
2026-12-02,TRANSFER,7,6022,860.29,22,1000
2026-12-02,DEPOSIT,2,2000,1000,1000,1000
2026-12-01,TRANSFER,24073,61367219,2549.21,100,5000
2026-12-01,WITHDRAWAL,14380,36652729,2548.87,100,5000
2026-12-01,DEPOSIT,9633,24887430,2583.56,100,5000

