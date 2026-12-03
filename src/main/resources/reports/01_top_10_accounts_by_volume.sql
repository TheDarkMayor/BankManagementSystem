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

-- ==========================================
-- Results for Top 10 Transactions by volume
-- ===========================================
BENCH-00071,Benchmark Customer 71,404,1100390
BENCH-00073,Benchmark Customer 73,401,1071193
BENCH-00082,Benchmark Customer 82,389,1048527
BENCH-00067,Benchmark Customer 67,401,1041933
BENCH-00181,Benchmark Customer 181,397,1031947
BENCH-00019,Benchmark Customer 19,421,1031135
BENCH-00001,Benchmark Customer 1,407,1030453
BENCH-00041,Benchmark Customer 41,406,1027685
BENCH-00180,Benchmark Customer 180,391,1019615
BENCH-00062,Benchmark Customer 62,387,1013014
