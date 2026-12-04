import React, { useState } from "react";
import { apiRequest, saveAuth } from "../api";
import BankLogo from "./BankLogo";

export default function LoginPage({ onLogin }) {
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);

  async function handleSubmit(e) {
    e.preventDefault();
    setError("");
    setLoading(true);
    try {
      const res = await apiRequest("/api/auth/login", {
        method: "POST",
        body: JSON.stringify({ username, password })
      });
      saveAuth(res.token, res.user);
      onLogin(res.user);
    } catch (err) {
      setError(err.message || "Invalid credentials");
    } finally {
      setLoading(false);
    }
  }

  function fillAdmin() {
    setUsername("admin");
    setPassword("admin123");
    setError("");
  }

  function fillCustomer() {
    setUsername("customer");
    setPassword("customer123");
    setError("");
  }

  return (
    <div className="login-page">
      <div className="login-card">
        <div className="login-brand">
          <BankLogo size={40} />
          <div>
            <h1 className="login-title">Springwell Bank</h1>
            <p className="muted-text">Sign in as Admin or Customer</p>
          </div>
        </div>

        <form onSubmit={handleSubmit} className="form">
          <div className="form-group">
            <label htmlFor="username">Username / Customer ID / National ID</label>
            <input
              id="username"
              type="text"
              placeholder="e.g. admin, customer, or 1501"
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              required
            />
          </div>

          <div className="form-group">
            <label htmlFor="password">Password</label>
            <input
              id="password"
              type="password"
              placeholder="Enter password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              required
            />
          </div>

          {error && <div className="alert-err">{error}</div>}

          <button type="submit" className="btn btn-primary btn-full" disabled={loading}>
            {loading ? "Signing in..." : "Sign In"}
          </button>
        </form>

        <div className="demo-box">
          <div className="demo-title">Demo Credentials</div>
          <div className="demo-actions">
            <button type="button" className="btn btn-secondary" onClick={fillAdmin}>
              Admin (admin / admin123)
            </button>
            <button type="button" className="btn btn-secondary" onClick={fillCustomer}>
              Customer (customer / customer123)
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
