import React, { useCallback, useEffect, useState } from "react";
import { apiRequest, clearAuth, getSavedAuth } from "./api";
import LoginPage from "./components/LoginPage";
import OverviewView from "./components/OverviewView";
import TransactionForm from "./components/TransactionForm";
import AccountsView from "./components/AccountsView";
import LedgerView from "./components/LedgerView";
import StatsView from "./components/StatsView";
import BankLogo from "./components/BankLogo";

export default function App() {
  const [user, setUser] = useState(() => getSavedAuth()?.user || null);
  const [view, setView] = useState("overview");
  const [summary, setSummary] = useState(null);
  const [accounts, setAccounts] = useState([]);
  const [recent, setRecent] = useState([]);
  const [failures, setFailures] = useState([]);
  const [lastUpdated, setLastUpdated] = useState("");
  const [refreshTick, setRefreshTick] = useState(0);

  const isAdmin = user?.role === "ADMIN";

  const refreshData = useCallback(async () => {
    if (!user) return;
    try {
      if (user.role === "ADMIN") {
        const [sum, rec, fail] = await Promise.all([
          apiRequest("/api/dashboard/summary"),
          apiRequest("/api/transactions/recent?limit=50"),
          apiRequest("/api/transactions/failures?limit=50")
        ]);
        setSummary(sum);
        setRecent(rec);
        setFailures(fail);
      } else {
        const accountList = await apiRequest("/api/accounts");
        setAccounts(accountList);
      }
      setRefreshTick((t) => t + 1);
      setLastUpdated(new Date().toLocaleTimeString());
    } catch {
      // handled by apiRequest on 401
    }
  }, [user]);

  useEffect(() => {
    if (user) {
      setView(user.role === "ADMIN" ? "overview" : "accounts");
      refreshData();
    }
  }, [user, refreshData]);

  useEffect(() => {
    function handleUnauthorized() {
      setUser(null);
    }
    window.addEventListener("springwell:unauthorized", handleUnauthorized);
    return () => window.removeEventListener("springwell:unauthorized", handleUnauthorized);
  }, []);

  function handleLogout() {
    clearAuth();
    setUser(null);
    setSummary(null);
    setAccounts([]);
    setRecent([]);
    setFailures([]);
  }

  if (!user) {
    return <LoginPage onLogin={setUser} />;
  }

  const navItems = isAdmin
    ? [
        { id: "overview", label: "Overview" },
        { id: "transact", label: "Execute Transaction" },
        { id: "accounts", label: "All Accounts" },
        { id: "ledger", label: "Ledger & Failures" },
        { id: "stats", label: "Stats" }
      ]
    : [
        { id: "accounts", label: "My Accounts" },
        { id: "transact", label: "New Transaction" }
      ];

  const pageTitle = navItems.find((n) => n.id === view)?.label || "Dashboard";

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <BankLogo size={36} />
          <div>
            <div className="brand-title">Springwell Bank</div>
            <div className="brand-sub">{isAdmin ? "Admin Console" : "Customer Portal"}</div>
          </div>
        </div>

        <nav className="nav">
          {navItems.map((item) => (
            <button
              key={item.id}
              className={`nav-item ${view === item.id ? "active" : ""}`}
              onClick={() => {
                setView(item.id);
                refreshData();
              }}
            >
              {item.label}
            </button>
          ))}
        </nav>

        <div className="sidebar-footer">
          <div className="user-box">
            <div className="user-name">{user.fullName}</div>
            <span className={`badge ${isAdmin ? "badge-type" : "badge-active"}`}>{user.role}</span>
          </div>
          <button className="btn btn-secondary btn-full" onClick={refreshData}>
            Refresh Data
          </button>
          <button className="btn btn-secondary btn-full" onClick={handleLogout}>
            Sign Out
          </button>
          {lastUpdated && <div className="muted-small">Updated {lastUpdated}</div>}
        </div>
      </aside>

      <main className="main">
        <header className="topbar">
          <h1>{pageTitle}</h1>
          <div className="status-pill">
            <span className="dot" /> Signed in as {user.username} ({user.role})
          </div>
        </header>

        {view === "overview" && isAdmin && (
          <OverviewView summary={summary} recent={recent} onNavigate={setView} />
        )}
        {view === "transact" && (
          <TransactionForm accounts={accounts} user={user} onSuccess={refreshData} />
        )}
        {view === "accounts" && <AccountsView isAdmin={isAdmin} refreshTick={refreshTick} />}
        {view === "ledger" && isAdmin && <LedgerView recent={recent} failures={failures} />}
        {view === "stats" && isAdmin && <StatsView refreshTick={refreshTick} />}
      </main>
    </div>
  );
}
