import React, { useEffect, useState } from "react";
import { apiRequest, formatINR, formatTime } from "../api";

const PAGE_SIZE = 20;

export default function AccountsView({ isAdmin, refreshTick }) {
  const [search, setSearch] = useState("");
  const [debouncedSearch, setDebouncedSearch] = useState("");
  const [statusFilter, setStatusFilter] = useState("");
  const [page, setPage] = useState(0);
  const [pageData, setPageData] = useState({
    content: [],
    page: 0,
    size: PAGE_SIZE,
    totalElements: 0,
    totalPages: 0
  });
  const [loading, setLoading] = useState(false);
  const [detail, setDetail] = useState(null);

  useEffect(() => {
    const timer = setTimeout(() => {
      setDebouncedSearch(search);
      setPage(0);
    }, 250);
    return () => clearTimeout(timer);
  }, [search]);

  useEffect(() => {
    let cancelled = false;
    async function fetchPage() {
      setLoading(true);
      try {
        const params = new URLSearchParams({
          page: String(page),
          size: String(PAGE_SIZE)
        });
        if (debouncedSearch.trim()) {
          params.set("q", debouncedSearch.trim());
        }
        if (statusFilter) {
          params.set("status", statusFilter);
        }
        const data = await apiRequest(`/api/accounts/search?${params.toString()}`);
        if (!cancelled) {
          setPageData(data);
        }
      } catch {
        // handled by apiRequest on 401
      } finally {
        if (!cancelled) {
          setLoading(false);
        }
      }
    }
    fetchPage();
    return () => {
      cancelled = true;
    };
  }, [debouncedSearch, statusFilter, page, refreshTick]);

  async function openDetail(accountId) {
    try {
      const data = await apiRequest(`/api/accounts/${encodeURIComponent(accountId)}`);
      setDetail(data);
    } catch (err) {
      setDetail({ error: err.message });
    }
  }

  function handleStatusChange(e) {
    setStatusFilter(e.target.value);
    setPage(0);
  }

  const rows = pageData.content || [];
  const totalPages = pageData.totalPages || 0;

  return (
    <div>
      <div className="card">
        <div className="card-header toolbar">
          <h2>{isAdmin ? "All Accounts" : "My Accounts"}</h2>
          {isAdmin && (
            <div className="toolbar-controls">
              <input
                type="search"
                placeholder="Search Account ID or Name..."
                value={search}
                onChange={(e) => setSearch(e.target.value)}
              />
              <select value={statusFilter} onChange={handleStatusChange}>
                <option value="">All Statuses</option>
                <option value="ACTIVE">ACTIVE</option>
                <option value="INACTIVE">INACTIVE</option>
                <option value="CLOSED">CLOSED</option>
              </select>
            </div>
          )}
        </div>

        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Account ID</th>
                <th>Customer</th>
                <th>Balance (INR)</th>
                <th>Status</th>
                <th>Updated</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((a) => (
                <tr key={a.accountId} className="clickable" onClick={() => openDetail(a.accountId)}>
                  <td className="mono">{a.accountId}</td>
                  <td>{a.customerName}</td>
                  <td>{formatINR(a.balance)}</td>
                  <td>
                    <span className={`badge badge-${a.status.toLowerCase()}`}>{a.status}</span>
                  </td>
                  <td>{formatTime(a.updatedAt)}</td>
                </tr>
              ))}
              {!loading && rows.length === 0 && (
                <tr>
                  <td colSpan="5" className="muted-text">
                    No matching accounts found.
                  </td>
                </tr>
              )}
              {loading && rows.length === 0 && (
                <tr>
                  <td colSpan="5" className="muted-text">
                    Loading accounts...
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>

        <div className="pagination">
          <span className="pagination-info">
            {pageData.totalElements} account{pageData.totalElements === 1 ? "" : "s"}
            {totalPages > 0 ? ` · Page ${pageData.page + 1} of ${totalPages}` : ""}
          </span>
          <div className="pagination-actions">
            <button
              type="button"
              className="btn btn-secondary"
              disabled={loading || pageData.page <= 0}
              onClick={() => setPage((p) => Math.max(0, p - 1))}
            >
              Previous
            </button>
            <button
              type="button"
              className="btn btn-secondary"
              disabled={loading || pageData.page + 1 >= totalPages}
              onClick={() => setPage((p) => p + 1)}
            >
              Next
            </button>
          </div>
        </div>
      </div>

      {detail && !detail.error && (
        <div className="card">
          <div className="card-header">
            <h2>
              {detail.account.accountId} — {detail.account.customerName}
            </h2>
            <button className="btn btn-secondary" onClick={() => setDetail(null)}>
              Close
            </button>
          </div>
          <div className="detail-meta">
            <span>
              Balance: <strong>{formatINR(detail.account.balance)}</strong>
            </span>
            <span>
              Status:{" "}
              <span className={`badge badge-${detail.account.status.toLowerCase()}`}>
                {detail.account.status}
              </span>
            </span>
            <span>
              Recent transactions: <strong>{detail.recentTransactions.length}</strong>
            </span>
          </div>
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Type</th>
                  <th>From</th>
                  <th>To</th>
                  <th>Amount</th>
                  <th>Status</th>
                  <th>Time</th>
                </tr>
              </thead>
              <tbody>
                {detail.recentTransactions.map((t) => (
                  <tr key={t.transactionId}>
                    <td>
                      <span className="badge badge-type">{t.type}</span>
                    </td>
                    <td className="mono">{t.sourceAccountId || "—"}</td>
                    <td className="mono">{t.destinationAccountId || "—"}</td>
                    <td>{formatINR(t.amount)}</td>
                    <td>
                      <span className={`badge badge-${t.status.toLowerCase()}`}>{t.status}</span>
                    </td>
                    <td>{formatTime(t.createdAt)}</td>
                  </tr>
                ))}
                {detail.recentTransactions.length === 0 && (
                  <tr>
                    <td colSpan="6" className="muted-text">
                      No transactions for this account yet.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );
}
