import React, { useState } from "react";
import { apiRequest, formatINR, formatTime } from "../api";

export default function AccountsView({ accounts, isAdmin }) {
  const [search, setSearch] = useState("");
  const [statusFilter, setStatusFilter] = useState("");
  const [detail, setDetail] = useState(null);

  const filtered = accounts.filter((a) => {
    const matchesStatus = !statusFilter || a.status === statusFilter;
    const q = search.trim().toLowerCase();
    const matchesQuery =
      !q || a.accountId.toLowerCase().includes(q) || a.customerName.toLowerCase().includes(q);
    return matchesStatus && matchesQuery;
  });

  async function openDetail(accountId) {
    try {
      const data = await apiRequest(`/api/accounts/${encodeURIComponent(accountId)}`);
      setDetail(data);
    } catch (err) {
      setDetail({ error: err.message });
    }
  }

  return (
    <div>
      <div className="card">
        <div className="card-header toolbar">
          <h2>{isAdmin ? "All Accounts" : "My Accounts"}</h2>
          <div className="toolbar-controls">
            <input
              type="search"
              placeholder="Search Account ID or Name..."
              value={search}
              onChange={(e) => setSearch(e.target.value)}
            />
            <select value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)}>
              <option value="">All Statuses</option>
              <option value="ACTIVE">ACTIVE</option>
              <option value="INACTIVE">INACTIVE</option>
              <option value="CLOSED">CLOSED</option>
            </select>
          </div>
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
              {filtered.slice(0, 200).map((a) => (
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
              {filtered.length === 0 && (
                <tr>
                  <td colSpan="5" className="muted-text">
                    No matching accounts found.
                  </td>
                </tr>
              )}
            </tbody>
          </table>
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
                  <th>Transaction ID</th>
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
                    <td className="mono">{t.transactionId}</td>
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
                    <td colSpan="7" className="muted-text">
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
