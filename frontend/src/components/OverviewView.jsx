import React, { useMemo, useState } from "react";
import { formatINR, formatTime } from "../api";

export default function OverviewView({ summary, recent, onNavigate }) {
  const [typeMetric, setTypeMetric] = useState("amount"); // "amount" | "count"
  const [hoveredTxIdx, setHoveredTxIdx] = useState(null);

  const typeStats = useMemo(() => {
    const map = {
      TRANSFER: { type: "TRANSFER", count: 0, amount: 0, color: "#2563eb" },
      WITHDRAWAL: { type: "WITHDRAWAL", count: 0, amount: 0, color: "#f59e0b" },
      DEPOSIT: { type: "DEPOSIT", count: 0, amount: 0, color: "#16a34a" }
    };
    for (const tx of recent || []) {
      const key = tx.type && map[tx.type] ? tx.type : "TRANSFER";
      map[key].count += 1;
      map[key].amount += Number(tx.amount || 0);
    }
    return Object.values(map);
  }, [recent]);

  const trendPoints = useMemo(() => {
    const list = [...(recent || [])].slice(0, 20).reverse();
    return list;
  }, [recent]);

  if (!summary) {
    return <div className="card muted-text">Loading overview...</div>;
  }

  const totalAttempts = summary.successfulTransactions + summary.failedTransactions;
  const successRate =
    totalAttempts > 0 ? ((summary.successfulTransactions * 100) / totalAttempts).toFixed(1) : "0.0";
  const failureRate =
    totalAttempts > 0 ? ((summary.failedTransactions * 100) / totalAttempts).toFixed(2) : "0.00";
  const entries = Object.entries(summary.failuresByCategory || {});
  const maxFail = Math.max(...entries.map(([, c]) => c), 1);

  return (
    <div className="dashboard-stack">
      {/* KPI Cards */}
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

      {/* Row 1 Charts: Donut Distributions */}
      <div className="two-col">
        <div className="card">
          <div className="card-header">
            <h2>Transaction Outcomes</h2>
            <span className="muted-text">{totalAttempts.toLocaleString()} total</span>
          </div>
          <DonutChart
            centerValue={`${successRate}%`}
            centerLabel="Success"
            segments={[
              { label: "Successful", value: summary.successfulTransactions, color: "#16a34a" },
              { label: "Failed", value: summary.failedTransactions, color: "#dc2626" }
            ]}
          />
        </div>

        <div className="card">
          <div className="card-header">
            <h2>Account Status Distribution</h2>
            <span className="muted-text">{summary.totalAccounts.toLocaleString()} accounts</span>
          </div>
          <DonutChart
            centerValue={summary.totalAccounts.toLocaleString()}
            centerLabel="Accounts"
            segments={[
              { label: "Active", value: summary.activeAccounts, color: "#2563eb" },
              { label: "Inactive", value: summary.inactiveAccounts, color: "#f59e0b" },
              { label: "Closed", value: summary.closedAccounts, color: "#94a3b8" }
            ]}
          />
        </div>
      </div>

      {/* Row 2 Charts: Recent Activity by Type & Volume Trend */}
      <div className="two-col">
        <div className="card">
          <div className="card-header toolbar">
            <h2>Recent Activity by Type</h2>
            <div className="tab-group">
              <button
                type="button"
                className={`tab-btn ${typeMetric === "amount" ? "active" : ""}`}
                onClick={() => setTypeMetric("amount")}
              >
                Volume (INR)
              </button>
              <button
                type="button"
                className={`tab-btn ${typeMetric === "count" ? "active" : ""}`}
                onClick={() => setTypeMetric("count")}
              >
                Count
              </button>
            </div>
          </div>
          <TypeBarChart data={typeStats} metric={typeMetric} />
        </div>

        <div className="card">
          <div className="card-header">
            <h2>Recent Transaction Amounts</h2>
            <span className="muted-text">Last {trendPoints.length} transactions</span>
          </div>
          <TrendAreaChart
            points={trendPoints}
            hoveredIdx={hoveredTxIdx}
            onHover={setHoveredTxIdx}
          />
        </div>
      </div>

      {/* Row 3: Failure Breakdown & Latest Transactions Table */}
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

function DonutChart({ centerValue, centerLabel, segments }) {
  const total = segments.reduce((sum, s) => sum + (s.value || 0), 0);
  const radius = 50;
  const circumference = 2 * Math.PI * radius;
  let offset = 0;

  return (
    <div className="donut-layout">
      <svg viewBox="0 0 132 132" className="donut-svg" role="img" aria-label={centerLabel}>
        <circle cx="66" cy="66" r={radius} fill="none" stroke="#f1f5f9" strokeWidth="16" />
        {total > 0 &&
          segments.map((seg) => {
            const len = (seg.value / total) * circumference;
            const dashArray = `${len} ${circumference - len}`;
            const dashOffset = -offset;
            offset += len;
            return (
              <circle
                key={seg.label}
                cx="66"
                cy="66"
                r={radius}
                fill="none"
                stroke={seg.color}
                strokeWidth="16"
                strokeDasharray={dashArray}
                strokeDashoffset={dashOffset}
                transform="rotate(-90 66 66)"
              />
            );
          })}
        <text x="66" y="63" textAnchor="middle" className="donut-center-val">
          {centerValue}
        </text>
        <text x="66" y="79" textAnchor="middle" className="donut-center-sub">
          {centerLabel}
        </text>
      </svg>

      <div className="outcome-legend">
        {segments.map((seg) => {
          const pct = total > 0 ? ((seg.value * 100) / total).toFixed(1) : "0.0";
          return (
            <div className="outcome-row" key={seg.label}>
              <div className="outcome-label-wrap">
                <span className="legend-dot" style={{ backgroundColor: seg.color }} />
                <div>
                  <div className="outcome-name">{seg.label}</div>
                  <div className="muted-small-left">{pct}%</div>
                </div>
              </div>
              <strong className="mono">{Number(seg.value || 0).toLocaleString()}</strong>
            </div>
          );
        })}
      </div>
    </div>
  );
}

function TypeBarChart({ data, metric }) {
  const maxVal = Math.max(...data.map((d) => d[metric]), 1);
  const chartW = 440;
  const chartH = 200;
  const padL = 58;
  const padR = 16;
  const padT = 22;
  const padB = 30;
  const plotW = chartW - padL - padR;
  const plotH = chartH - padT - padB;

  const formatTick = (val) => {
    if (metric === "count") return Math.round(val).toString();
    if (val >= 10000000) return `₹${(val / 10000000).toFixed(1)}Cr`;
    if (val >= 100000) return `₹${(val / 100000).toFixed(1)}L`;
    if (val >= 1000) return `₹${(val / 1000).toFixed(0)}k`;
    return `₹${Math.round(val)}`;
  };

  return (
    <svg viewBox={`0 0 ${chartW} ${chartH}`} className="chart-svg" role="img" aria-label="Transaction activity by type">
      {[0, 0.25, 0.5, 0.75, 1].map((ratio) => {
        const tickVal = maxVal * ratio;
        const y = padT + plotH - ratio * plotH;
        return (
          <g key={ratio}>
            <line x1={padL} y1={y} x2={chartW - padR} y2={y} stroke="#e2e8f0" strokeDasharray="3 3" />
            <text x={padL - 8} y={y + 4} textAnchor="end" className="chart-axis-text">
              {formatTick(tickVal)}
            </text>
          </g>
        );
      })}

      {data.map((d, idx) => {
        const slotW = plotW / data.length;
        const barW = 48;
        const x = padL + idx * slotW + (slotW - barW) / 2;
        const val = d[metric];
        const barH = maxVal > 0 ? (val / maxVal) * plotH : 0;
        const y = padT + plotH - barH;
        return (
          <g key={d.type}>
            <rect x={x} y={y} width={barW} height={barH} rx="6" fill={d.color} />
            <text x={x + barW / 2} y={y - 6} textAnchor="middle" className="chart-val-text">
              {metric === "count" ? val.toLocaleString() : formatTick(val)}
            </text>
            <text x={x + barW / 2} y={chartH - 10} textAnchor="middle" className="chart-axis-text">
              {d.type}
            </text>
          </g>
        );
      })}
    </svg>
  );
}

function TrendAreaChart({ points, hoveredIdx, onHover }) {
  if (!points || points.length === 0) {
    return <div className="muted-text">No recent transactions to plot.</div>;
  }

  const chartW = 440;
  const chartH = 200;
  const padL = 56;
  const padR = 16;
  const padT = 20;
  const padB = 30;
  const plotW = chartW - padL - padR;
  const plotH = chartH - padT - padB;

  const maxAmt = Math.max(...points.map((p) => Number(p.amount || 0)), 1);
  const stepX = points.length > 1 ? plotW / (points.length - 1) : 0;

  const coords = points.map((p, idx) => {
    const x = points.length === 1 ? padL + plotW / 2 : padL + idx * stepX;
    const y = padT + plotH - (Number(p.amount || 0) / maxAmt) * plotH;
    return { x, y, tx: p };
  });

  const linePath = coords.map((c, idx) => `${idx === 0 ? "M" : "L"} ${c.x} ${c.y}`).join(" ");
  const areaPath =
    coords.length > 1
      ? `${linePath} L ${coords[coords.length - 1].x} ${padT + plotH} L ${coords[0].x} ${padT + plotH} Z`
      : "";

  const activePoint = hoveredIdx !== null ? coords[hoveredIdx] : null;

  const formatY = (val) => {
    if (val >= 100000) return `₹${(val / 100000).toFixed(1)}L`;
    if (val >= 1000) return `₹${(val / 1000).toFixed(0)}k`;
    return `₹${Math.round(val)}`;
  };

  return (
    <div>
      <svg viewBox={`0 0 ${chartW} ${chartH}`} className="chart-svg" role="img" aria-label="Recent transaction amount trend">
        <defs>
          <linearGradient id="trendAreaGrad" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stopColor="#2563eb" stopOpacity="0.25" />
            <stop offset="100%" stopColor="#2563eb" stopOpacity="0.02" />
          </linearGradient>
        </defs>

        {[0, 0.5, 1].map((ratio) => {
          const y = padT + plotH - ratio * plotH;
          return (
            <g key={ratio}>
              <line x1={padL} y1={y} x2={chartW - padR} y2={y} stroke="#e2e8f0" strokeDasharray="3 3" />
              <text x={padL - 8} y={y + 4} textAnchor="end" className="chart-axis-text">
                {formatY(maxAmt * ratio)}
              </text>
            </g>
          );
        })}

        {areaPath && <path d={areaPath} fill="url(#trendAreaGrad)" />}
        {coords.length > 1 && (
          <path d={linePath} fill="none" stroke="#2563eb" strokeWidth="2.5" strokeLinejoin="round" />
        )}

        {coords.map((c, idx) => (
          <circle
            key={c.tx.transactionId || idx}
            cx={c.x}
            cy={c.y}
            r={hoveredIdx === idx ? 5.5 : 3.5}
            fill={c.tx.status === "SUCCESS" ? "#2563eb" : "#dc2626"}
            stroke="#ffffff"
            strokeWidth="1.5"
            className="clickable"
            onMouseEnter={() => onHover(idx)}
            onMouseLeave={() => onHover(null)}
          />
        ))}

        <text x={padL} y={chartH - 10} textAnchor="start" className="chart-axis-text">
          Oldest
        </text>
        <text x={chartW - padR} y={chartH - 10} textAnchor="end" className="chart-axis-text">
          Latest
        </text>
      </svg>

      <div className="trend-caption">
        {activePoint ? (
          <span>
            <strong>{activePoint.tx.type}</strong> · {formatINR(activePoint.tx.amount)} ·{" "}
            <span className={activePoint.tx.status === "SUCCESS" ? "accent-green" : "accent-red"}>
              {activePoint.tx.status}
            </span>{" "}
            ({formatTime(activePoint.tx.createdAt)})
          </span>
        ) : (
          <span className="muted-text">Hover over a point to inspect transaction details.</span>
        )}
      </div>
    </div>
  );
}
