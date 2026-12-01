import React, { useEffect, useState } from "react";
import { apiRequest, formatINR } from "../api";

export default function TransactionForm({ accounts, user, onSuccess }) {
  const isCustomer = user.role === "CUSTOMER";
  const [type, setType] = useState("TRANSFER");
  const [txId, setTxId] = useState(() => crypto.randomUUID());
  const [lastTxId, setLastTxId] = useState(null);
  const [sourceAccountId, setSourceAccountId] = useState("");
  const [destinationAccountId, setDestinationAccountId] = useState("");
  const [amount, setAmount] = useState("1000.00");
  const [channel, setChannel] = useState("WEB_UI");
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
    }
  }, [accounts, isCustomer, type, sourceAccountId, destinationAccountId]);

  async function handleSubmit(e) {
    e.preventDefault();
    setSubmitting(true);
    setLastTxId(txId);

    const payload = {
      transactionId: txId.trim(),
      type,
      sourceAccountId: type === "DEPOSIT" ? null : sourceAccountId.trim(),
      destinationAccountId: type === "WITHDRAWAL" ? null : destinationAccountId.trim(),
      amount: parseFloat(amount),
      channel: channel.trim() || "WEB_UI"
    };

    try {
      const data = await apiRequest("/api/transactions", {
        method: "POST",
        body: JSON.stringify(payload)
      });
      setResult({ ok: true, status: 200, data });
      setTxId(crypto.randomUUID());
      await onSuccess();
    } catch (err) {
      setResult({
        ok: false,
        status: err.status || 500,
        error: err.error || "ERROR",
        message: err.message
      });
    } finally {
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

          <div className="form-group">
            <label htmlFor="txId">Transaction ID (Idempotency Key)</label>
            <div className="input-row">
              <input
                id="txId"
                type="text"
                value={txId}
                onChange={(e) => setTxId(e.target.value)}
                required
              />
              <button
                type="button"
                className="btn btn-secondary"
                onClick={() => setTxId(crypto.randomUUID())}
              >
                New UUID
              </button>
              <button
                type="button"
                className="btn btn-secondary"
                disabled={!lastTxId}
                onClick={() => lastTxId && setTxId(lastTxId)}
              >
                Reuse Last
              </button>
            </div>
          </div>

          {type !== "DEPOSIT" && (
            <div className="form-group">
              <label htmlFor="sourceAcc">Source Account</label>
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
            </div>
          )}

          {type !== "WITHDRAWAL" && (
            <div className="form-group">
              <label htmlFor="destAcc">Destination Account</label>
              {isCustomer && type === "TRANSFER" ? (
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

          <div className="form-group">
            <label htmlFor="channel">Channel</label>
            <input
              id="channel"
              type="text"
              maxLength={10}
              value={channel}
              onChange={(e) => setChannel(e.target.value)}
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
            <br />
            Transaction ID: <span className="mono">{result.data.transactionId}</span>
            <br />
            Message: {result.data.message}
            <br />
            Duration: {result.data.durationMs} ms
          </div>
        ) : (
          <div className="result-box result-err">
            <strong>
              HTTP {result.status} — {result.error}
            </strong>
            <br />
            Message: {result.message}
          </div>
        )}
      </div>
    </div>
  );
}
