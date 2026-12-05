import React, { useCallback, useEffect, useRef, useState } from "react";
import { apiRequest, formatINR, formatTime } from "../api";

const REPORTS = [
  { id: "top-accounts", label: "Top 10 Accounts" },
  { id: "failures-by-reason", label: "Failures by Reason" },
  { id: "daily-by-type", label: "Daily by Type" },
  { id: "accounts-above-n", label: "Accounts > N Txns" },
  { id: "customer-history", label: "Customer History" }
];

export default function StatsView({ refreshTick }) {
  const [activeReport, setActiveReport] = useState("top-accounts");
  const [minTransactions, setMinTransactions] = useState("400");
  const [appliedMinTransactions, setAppliedMinTransactions] = useState("400");
  const [customerId, setCustomerId] = useState("1");
  const [appliedCustomerId, setAppliedCustomerId] = useState("1");
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(10);
  const [pageMeta, setPageMeta] = useState({ page: 0, size: 10, totalElements: 0, totalPages: 0 });
  const [rows, setRows] = useState([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const requestSeqRef = useRef(0);

  const isPaginated = activeReport === "accounts-above-n" || activeReport === "customer-history";

  const loadReport = useCallback(async (reportId, minTx, custId, pageNum, sizeNum) => {
    const seq = ++requestSeqRef.current;
    setLoading(true);
    setError("");
    try {
      let path = `/api/reports/${reportId}`;
      if (reportId === "accounts-above-n") {
        const safeMin = Math.max(0, Number.parseInt(minTx, 10) || 0);
        path += `?minTransactions=${safeMin}&page=${pageNum}&size=${sizeNum}`;
      } else if (reportId === "customer-history") {
        const safeCust = Math.max(1, Number.parseInt(custId, 10) || 1);
        path += `?customerId=${safeCust}&page=${pageNum}&size=${sizeNum}`;
      }
      const data = await apiRequest(path);
      if (seq !== requestSeqRef.current) return;

      if (Array.isArray(data)) {
        if (reportId === "accounts-above-n" || reportId === "customer-history") {
          const totalElements = data.length;
          const totalPages = totalElements === 0 ? 0 : Math.ceil(totalElements / sizeNum);
          const safePage = totalPages === 0 ? 0 : Math.min(pageNum, totalPages - 1);
          const start = safePage * sizeNum;
          setRows(data.slice(start, start + sizeNum));
          setPageMeta({
            page: safePage,
            size: sizeNum,
            totalElements,
            totalPages
          });
        } else {
          setRows(data);
        }
      } else {
        setRows(Array.isArray(data?.content) ? data.content : []);
        setPageMeta({
          page: data?.page ?? pageNum,
          size: data?.size ?? sizeNum,
          totalElements: data?.totalElements ?? 0,
          totalPages: data?.totalPages ?? 0
        });
      }
    } catch (err) {
      if (seq !== requestSeqRef.current) return;
      setError(err.message || "Failed to load report");
      setRows([]);
    } finally {
      if (seq === requestSeqRef.current) {
        setLoading(false);
      }
    }
  }, []);

  useEffect(() => {
    loadReport(activeReport, appliedMinTransactions, appliedCustomerId, page, pageSize);
  }, [activeReport, appliedMinTransactions, appliedCustomerId, page, pageSize, refreshTick, loadReport]);

  function handleSelectReport(reportId) {
    if (reportId === activeReport) return;
    setRows([]);
    setError("");
    setPage(0);
    setPageMeta({ page: 0, size: pageSize, totalElements: 0, totalPages: 0 });
    setLoading(true);
    setActiveReport(reportId);
  }

  function handleFilterSubmit(e) {
    e.preventDefault();
    setPage(0);
    if (activeReport === "accounts-above-n") {
      if (appliedMinTransactions === minTransactions && page === 0) {
        loadReport(activeReport, minTransactions, appliedCustomerId, 0, pageSize);
      } else {
        setAppliedMinTransactions(minTransactions);
      }
    } else if (activeReport === "customer-history") {
      if (appliedCustomerId === customerId && page === 0) {
        loadReport(activeReport, appliedMinTransactions, customerId, 0, pageSize);
      } else {
        setAppliedCustomerId(customerId);
      }
    }
  }

  return (
    <div className="card">
      <div className="card-header toolbar">
        <div className="tab-group">
          {REPORTS.map((r) => (
            <button
              key={r.id}
              className={`tab-btn ${activeReport === r.id ? "active" : ""}`}
              onClick={() => handleSelectReport(r.id)}
            >
              {r.label}
            </button>
          ))}
        </div>

        {(activeReport === "accounts-above-n" || activeReport === "customer-history") && (
          <form onSubmit={handleFilterSubmit} className="toolbar-controls">
            {activeReport === "accounts-above-n" ? (
              <input
                type="number"
                min="0"
                value={minTransactions}
                onChange={(e) => setMinTransactions(e.target.value)}
                placeholder="Min transactions (N)"
                aria-label="Minimum transactions"
              />
            ) : (
              <input
                type="number"
                min="1"
                value={customerId}
                onChange={(e) => setCustomerId(e.target.value)}
                placeholder="Customer ID"
                aria-label="Customer ID"
              />
            )}
            <button type="submit" className="btn btn-primary" disabled={loading}>
              Run Report
            </button>
          </form>
        )}
      </div>

      {error && <div className="alert-err">{error}</div>}

      {loading && rows.length === 0 ? (
        <div className="muted-text">Loading report...</div>
      ) : activeReport === "top-accounts" ? (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>#</th>
                <th>Account ID</th>
                <th>Customer</th>
                <th>Transactions</th>
                <th>Total Volume</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((r, idx) => (
                <tr key={r.accountId}>
                  <td>{idx + 1}</td>
                  <td className="mono">{r.accountId}</td>
                  <td>{r.customerName}</td>
                  <td>{Number(r.transactionCount).toLocaleString()}</td>
                  <td>{formatINR(r.totalVolume)}</td>
                </tr>
              ))}
              {rows.length === 0 && (
                <tr>
                  <td colSpan="5" className="muted-text">No data available.</td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      ) : activeReport === "failures-by-reason" ? (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Error Category</th>
                <th>Count</th>
                <th>Percentage</th>
                <th>First Occurrence</th>
                <th>Latest Occurrence</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((r) => (
                <tr key={r.errorCategory}>
                  <td><span className="badge badge-failed">{r.errorCategory}</span></td>
                  <td>{Number(r.failureCount).toLocaleString()}</td>
                  <td>{r.percentage}%</td>
                  <td>{formatTime(r.firstOccurrence)}</td>
                  <td>{formatTime(r.latestOccurrence)}</td>
                </tr>
              ))}
              {rows.length === 0 && (
                <tr>
                  <td colSpan="5" className="muted-text">No failed transactions recorded.</td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      ) : activeReport === "daily-by-type" ? (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Date</th>
                <th>Type</th>
                <th>Count</th>
                <th>Total Amount</th>
                <th>Average</th>
                <th>Min</th>
                <th>Max</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((r) => (
                <tr key={`${r.transactionDate}-${r.transactionType}`}>
                  <td className="mono">{r.transactionDate}</td>
                  <td><span className="badge badge-type">{r.transactionType}</span></td>
                  <td>{Number(r.totalCount).toLocaleString()}</td>
                  <td>{formatINR(r.totalAmount)}</td>
                  <td>{formatINR(r.averageAmount)}</td>
                  <td>{formatINR(r.minAmount)}</td>
                  <td>{formatINR(r.maxAmount)}</td>
                </tr>
              ))}
              {rows.length === 0 && (
                <tr>
                  <td colSpan="7" className="muted-text">No successful transactions recorded.</td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      ) : activeReport === "accounts-above-n" ? (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Account ID</th>
                <th>Customer</th>
                <th>Balance</th>
                <th>Status</th>
                <th>Transactions</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((r) => (
                <tr key={r.accountId}>
                  <td className="mono">{r.accountId}</td>
                  <td>{r.customerName}</td>
                  <td>{formatINR(r.currentBalance)}</td>
                  <td>
                    <span className={`badge badge-${(r.accountStatus || "").toLowerCase()}`}>
                      {r.accountStatus || "—"}
                    </span>
                  </td>
                  <td>{Number(r.transactionCount).toLocaleString()}</td>
                </tr>
              ))}
              {rows.length === 0 && (
                <tr>
                  <td colSpan="5" className="muted-text">
                    No accounts exceed {minTransactions || 0} transactions.
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      ) : (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Direction</th>
                <th>Type</th>
                <th>Source</th>
                <th>Destination</th>
                <th>Amount</th>
                <th>Status</th>
                <th>Channel</th>
                <th>Timestamp</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((r, idx) => (
                <tr key={`${r.transactionId}-${r.direction}-${idx}`}>
                  <td>
                    <span className={`badge ${r.direction === "CREDIT" ? "badge-active" : "badge-inactive"}`}>
                      {r.direction}
                    </span>
                  </td>
                  <td><span className="badge badge-type">{r.type}</span></td>
                  <td className="mono">{r.sourceAccountId || "—"}</td>
                  <td className="mono">{r.destinationAccountId || "—"}</td>
                  <td>{formatINR(r.amount)}</td>
                  <td>
                    <span className={`badge badge-${(r.status || "").toLowerCase()}`}>{r.status || "—"}</span>
                  </td>
                  <td>{r.channel || "—"}</td>
                  <td>{formatTime(r.createdAt)}</td>
                </tr>
              ))}
              {rows.length === 0 && (
                <tr>
                  <td colSpan="8" className="muted-text">
                    No transactions found for customer #{customerId}.
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      )}

      {isPaginated && (
        <div className="pagination">
          <span className="pagination-info">
            {pageMeta.totalElements} record{pageMeta.totalElements === 1 ? "" : "s"}
            {pageMeta.totalPages > 0 ? ` · Page ${pageMeta.page + 1} of ${pageMeta.totalPages}` : ""}
          </span>
          <div className="pagination-actions">
            <select
              value={pageSize}
              onChange={(e) => {
                setPageSize(Number(e.target.value));
                setPage(0);
              }}
              aria-label="Rows per page"
            >
              <option value={10}>10 / page</option>
              <option value={20}>20 / page</option>
              <option value={50}>50 / page</option>
              <option value={100}>100 / page</option>
            </select>
            <button
              type="button"
              className="btn btn-secondary"
              disabled={loading || pageMeta.page <= 0}
              onClick={() => setPage((p) => Math.max(0, p - 1))}
            >
              Previous
            </button>
            <button
              type="button"
              className="btn btn-secondary"
              disabled={loading || pageMeta.page + 1 >= pageMeta.totalPages}
              onClick={() => setPage((p) => p + 1)}
            >
              Next
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
