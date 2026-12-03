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

-- ===================================================
-- Results for Failed Transactions Grouped by Reason
-- ===================================================
DUPLICATE_TRANSACTION,938,99.89,2026-12-01 17:03:46.810023,2026-12-02 13:23:57.503850
INSUFFICIENT_FUNDS,1,0.11,2026-12-01 17:26:25.378158,2026-12-01 17:26:25.378158

