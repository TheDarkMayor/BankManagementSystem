import React, { useEffect, useState } from "react";
import { apiRequest, formatINR } from "../api";

export default function TransactionForm({ accounts, user, onSuccess }) {
  const isCustomer = user.role === "CUSTOMER";
  const [type, setType] = useState("TRANSFER");
  const [txId, setTxId] = useState(() => crypto.randomUUID());
  const [sourceAccountId, setSourceAccountId] = useState("");
  const [destinationAccountId, setDestinationAccountId] = useState("");
  const [amount, setAmount] = useState("1000.00");
  const [result, setResult] = useState(null);
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    if (accounts.length === 0) return;

    const ownsSource = accounts.some((a) => a.accountId === sourceAccountId);
    if (!ownsSource) {
      setSourceAccountId(accounts[0].accountId);
    }

    const ownsDest = accounts.some((a) => a.accountId === destinationAccountId);
    if (!isCustomer && accounts.length > 1 && !destinationAccountId) {
      setDestinationAccountId(accounts[1].accountId);
    } else if (isCustomer && type === "DEPOSIT" && !ownsDest) {
      setDestinationAccountId(accounts[0].accountId);
    } else if (isCustomer && type === "TRANSFER" && destinationAccountId === sourceAccountId) {
      setDestinationAccountId("");
    }
  }, [accounts, isCustomer, type, sourceAccountId, destinationAccountId]);

  async function handleSubmit(e) {
    e.preventDefault();
    setSubmitting(true);

    const payload = {
      transactionId: txId,
      type,
      sourceAccountId: type === "DEPOSIT" ? null : sourceAccountId.trim(),
      destinationAccountId: type === "WITHDRAWAL" ? null : destinationAccountId.trim(),
      amount: parseFloat(amount),
      channel: "WEB_UI"
    };

    try {
      const data = await apiRequest("/api/transactions", {
        method: "POST",
        body: JSON.stringify(payload)
      });
      setResult({ ok: true, status: 200, data, submitted: payload });
      await onSuccess();
    } catch (err) {
      setResult({
        ok: false,
        status: err.status || 500,
        error: err.error || "ERROR",
        message: err.message,
        submitted: payload
      });
      await onSuccess();
    } finally {
      setTxId(crypto.randomUUID());
      setSubmitting(false);
    }
  }

  return (
    <div className="two-col">
      <div className="card">
        <div className="card-header">
          <h2>{isCustomer ? "New Transaction (My Accounts)" : "Submit Transaction"}</h2>
        </div>

        <form onSubmit={handleSubmit} className="form">
          <div className="form-group">
            <label htmlFor="txType">Transaction Type</label>
            <select id="txType" value={type} onChange={(e) => setType(e.target.value)}>
              <option value="TRANSFER">TRANSFER</option>
              <option value="DEPOSIT">DEPOSIT</option>
              <option value="WITHDRAWAL">WITHDRAWAL</option>
            </select>
          </div>

          {type !== "DEPOSIT" && (
            <div className="form-group">
              <label htmlFor="sourceAcc">Source Account</label>
              {isCustomer ? (
                <select
                  id="sourceAcc"
                  value={sourceAccountId}
                  onChange={(e) => setSourceAccountId(e.target.value)}
                  required
                >
                  {accounts.map((a) => (
                    <option key={a.accountId} value={a.accountId}>
                      {a.accountId} — {a.customerName} ({formatINR(a.balance)}, {a.status})
                    </option>
                  ))}
                </select>
              ) : (
                <input
                  id="sourceAcc"
                  type="text"
                  placeholder="Enter source Account ID (e.g. BENCH-00001)"
                  value={sourceAccountId}
                  onChange={(e) => setSourceAccountId(e.target.value)}
                  required
                />
              )}
            </div>
          )}

          {type !== "WITHDRAWAL" && (
            <div className="form-group">
              <label htmlFor="destAcc">Destination Account</label>
              {!isCustomer || type === "TRANSFER" ? (
                <input
                  id="destAcc"
                  type="text"
                  placeholder="Enter recipient Account ID (e.g. BENCH-00002)"
                  value={destinationAccountId}
                  onChange={(e) => setDestinationAccountId(e.target.value)}
                  required
                />
              ) : (
                <select
                  id="destAcc"
                  value={destinationAccountId}
                  onChange={(e) => setDestinationAccountId(e.target.value)}
                  required
                >
                  {accounts.map((a) => (
                    <option key={a.accountId} value={a.accountId}>
                      {a.accountId} — {a.customerName} ({formatINR(a.balance)}, {a.status})
                    </option>
                  ))}
                </select>
              )}
            </div>
          )}

          <div className="form-group">
            <label htmlFor="amount">Amount (INR)</label>
            <input
              id="amount"
              type="number"
              step="0.01"
              min="0.01"
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
              required
            />
          </div>

          <button type="submit" className="btn btn-primary btn-full" disabled={submitting}>
            {submitting ? "Processing..." : "Process Transaction"}
          </button>
        </form>
      </div>

      <div className="card">
        <div className="card-header">
          <h2>Execution Result</h2>
        </div>
        {!result ? (
          <div className="muted-text">
            Submit a transaction to view the server response, HTTP status, and duration.
          </div>
        ) : result.ok ? (
          <div className="result-box result-ok">
            <strong>
              HTTP {result.status} — {result.data.status}
            </strong>
            <div className="result-rows">
              {result.submitted.type === "TRANSFER" && (
                <div className="result-row">
                  <span className="result-label">Summary</span>
                  <span>
                    Sent <strong>{formatINR(result.submitted.amount)}</strong> from{" "}
                    <span className="mono">{result.submitted.sourceAccountId}</span> to{" "}
                    <span className="mono">{result.submitted.destinationAccountId}</span>
                  </span>
                </div>
              )}
              {result.submitted.type === "DEPOSIT" && (
                <div className="result-row">
                  <span className="result-label">Summary</span>
                  <span>
                    Deposited <strong>{formatINR(result.submitted.amount)}</strong> into{" "}
                    <span className="mono">{result.submitted.destinationAccountId}</span>
                  </span>
                </div>
              )}
              {result.submitted.type === "WITHDRAWAL" && (
                <div className="result-row">
                  <span className="result-label">Summary</span>
                  <span>
                    Withdrew <strong>{formatINR(result.submitted.amount)}</strong> from{" "}
                    <span className="mono">{result.submitted.sourceAccountId}</span>
                  </span>
                </div>
              )}
              <div className="result-row">
                <span className="result-label">Message</span>
                <span>{result.data.message}</span>
              </div>
              <div className="result-row">
                <span className="result-label">Duration</span>
                <span>{result.data.durationMs} ms</span>
              </div>
            </div>
          </div>
        ) : (
          <div className="result-box result-err">
            <strong>
              HTTP {result.status} — {result.error}
            </strong>
            <div className="result-rows">
              <div className="result-row">
                <span className="result-label">Attempted</span>
                <span>
                  {result.submitted.type} of <strong>{formatINR(result.submitted.amount)}</strong>
                  {result.submitted.sourceAccountId && (
                    <>
                      {" "}
                      from <span className="mono">{result.submitted.sourceAccountId}</span>
                    </>
                  )}
                  {result.submitted.destinationAccountId && (
                    <>
                      {" "}
                      to <span className="mono">{result.submitted.destinationAccountId}</span>
                    </>
                  )}
                </span>
              </div>
              <div className="result-row">
                <span className="result-label">Message</span>
                <span>{result.message}</span>
              </div>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
