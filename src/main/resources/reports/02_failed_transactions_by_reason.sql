-- ============================================================
-- Report 2: Failed Transactions Grouped by Reason
-- Target: PostgreSQL 16+
-- ============================================================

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
