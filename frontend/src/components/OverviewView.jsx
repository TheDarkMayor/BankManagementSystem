import React from "react";
import { formatINR } from "../api";

export default function OverviewView({ summary, recent, onNavigate }) {
  if (!summary) {
    return <div className="card muted-text">Loading overview...</div>;
  }

  const totalAttempts = summary.successfulTransactions + summary.failedTransactions;
  const failureRate =
    totalAttempts > 0 ? ((summary.failedTransactions * 100) / totalAttempts).toFixed(2) : "0.00";
  const entries = Object.entries(summary.failuresByCategory || {});
  const maxFail = Math.max(...entries.map(([, c]) => c), 1);

  return (
    <div>
      <div className="kpi-grid">
        <div className="card">
          <div className="kpi-label">Total System Balance</div>
          <div className="kpi-value">{formatINR(summary.totalBalance)}</div>
          <div className="kpi-meta">{summary.totalAccounts} total accounts</div>
        </div>
        <div className="card">
          <div className="kpi-label">Active Accounts</div>
          <div className="kpi-value">{summary.activeAccounts}</div>
          <div className="kpi-meta">
            {summary.inactiveAccounts} inactive · {summary.closedAccounts} closed
          </div>
        </div>
        <div className="card">
          <div className="kpi-label">Successful Transactions</div>
          <div className="kpi-value accent-green">
            {summary.successfulTransactions.toLocaleString()}
          </div>
          <div className="kpi-meta">{summary.totalTransactions.toLocaleString()} ledger rows</div>
        </div>
        <div className="card">
          <div className="kpi-label">Failed Transactions</div>
          <div className="kpi-value accent-red">
            {summary.failedTransactions.toLocaleString()}
          </div>
          <div className="kpi-meta">{failureRate}% failure rate</div>
        </div>
      </div>

      <div className="two-col">
        <div className="card">
          <div className="card-header">
            <h2>Failure Breakdown by Category</h2>
          </div>
          {entries.length === 0 ? (
            <div className="muted-text">No failed transactions recorded.</div>
          ) : (
            <div className="breakdown-list">
              {entries.map(([cat, count]) => (
                <div className="breakdown-row" key={cat}>
                  <div className="breakdown-top">
                    <span>{cat}</span>
                    <strong>{count.toLocaleString()}</strong>
                  </div>
                  <div className="bar-bg">
                    <div className="bar-fill" style={{ width: `${(count * 100) / maxFail}%` }} />
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>

        <div className="card">
          <div className="card-header">
            <h2>Latest Transactions</h2>
            <button className="link-btn" onClick={() => onNavigate("ledger")}>
              View all →
            </button>
          </div>
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Type</th>
                  <th>From → To</th>
                  <th>Amount</th>
                  <th>Status</th>
                </tr>
              </thead>
              <tbody>
                {recent.slice(0, 8).map((t) => (
                  <tr key={t.transactionId}>
                    <td>
                      <span className="badge badge-type">{t.type}</span>
                    </td>
                    <td className="mono">
                      {t.sourceAccountId || "EXT"} → {t.destinationAccountId || "EXT"}
                    </td>
                    <td>{formatINR(t.amount)}</td>
                    <td>
                      <span className={`badge badge-${t.status.toLowerCase()}`}>{t.status}</span>
                    </td>
                  </tr>
                ))}
                {recent.length === 0 && (
                  <tr>
                    <td colSpan="4" className="muted-text">
                      No transactions yet.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </div>
      </div>
    </div>
  );
}
