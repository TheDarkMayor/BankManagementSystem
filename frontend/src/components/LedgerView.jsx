import React, { useState } from "react";
import { formatINR, formatTime } from "../api";

export default function LedgerView({ recent, failures }) {
  const [tab, setTab] = useState("recent");

  return (
    <div className="card">
      <div className="card-header toolbar">
        <div className="tab-group">
          <button
            className={`tab-btn ${tab === "recent" ? "active" : ""}`}
            onClick={() => setTab("recent")}
          >
            Recent Ledger ({recent.length})
          </button>
          <button
            className={`tab-btn ${tab === "failures" ? "active" : ""}`}
            onClick={() => setTab("failures")}
          >
            Failed Transactions ({failures.length})
          </button>
        </div>
      </div>

      {tab === "recent" ? (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Transaction ID</th>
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
              {recent.map((t) => (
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
                  <td>{t.channel || "—"}</td>
                  <td>{formatTime(t.createdAt)}</td>
                </tr>
              ))}
              {recent.length === 0 && (
                <tr>
                  <td colSpan="8" className="muted-text">
                    No transactions found.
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
                <th>Failure ID</th>
                <th>Transaction ID</th>
                <th>Category</th>
                <th>Reason</th>
                <th>Failed At</th>
              </tr>
            </thead>
            <tbody>
              {failures.map((f) => (
                <tr key={f.failureId}>
                  <td className="mono">{f.failureId}</td>
                  <td className="mono">{f.transactionId}</td>
                  <td>
                    <span className="badge badge-failed">{f.errorCategory}</span>
                  </td>
                  <td>{f.failureReason || "—"}</td>
                  <td>{formatTime(f.failedAt)}</td>
                </tr>
              ))}
              {failures.length === 0 && (
                <tr>
                  <td colSpan="5" className="muted-text">
                    No failed transactions found.
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
