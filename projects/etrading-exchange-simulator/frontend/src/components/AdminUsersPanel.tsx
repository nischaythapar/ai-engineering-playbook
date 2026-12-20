import { useCallback, useEffect, useState, type FormEvent } from "react";
import {
  ApiError,
  createAdminUser,
  disableAdminUser,
  enableAdminUser,
  listAdminUsers,
  resetAdminUserPassword,
} from "../lib/api.ts";
import type { AdminUserDto, UserRole } from "../types/api.ts";

interface AdminUsersPanelProps {
  readonly currentUserId: string;
}

export function AdminUsersPanel({ currentUserId }: AdminUsersPanelProps) {
  const [users, setUsers] = useState<readonly AdminUserDto[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [role, setRole] = useState<UserRole>("TRADER");
  const [traderId, setTraderId] = useState("");
  const [resetTargetId, setResetTargetId] = useState<string | null>(null);
  const [resetPassword, setResetPassword] = useState("");

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      setUsers(await listAdminUsers());
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Failed to load users.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  async function handleCreate(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setError(null);
    setNotice(null);
    try {
      await createAdminUser({
        username: username.trim(),
        password,
        role,
        ...(role === "TRADER" ? { traderId: traderId.trim() } : {}),
      });
      setUsername("");
      setPassword("");
      setTraderId("");
      setNotice("Account created.");
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Failed to create account.");
    }
  }

  async function handleToggle(user: AdminUserDto) {
    setError(null);
    setNotice(null);
    try {
      if (user.enabled) {
        await disableAdminUser(user.userId);
        setNotice(`Disabled ${user.username} and revoked active sessions.`);
      } else {
        await enableAdminUser(user.userId);
        setNotice(`Enabled ${user.username}.`);
      }
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Failed to update account.");
    }
  }

  async function handleResetSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!resetTargetId) return;
    setError(null);
    setNotice(null);
    try {
      await resetAdminUserPassword(resetTargetId, resetPassword);
      setResetTargetId(null);
      setResetPassword("");
      setNotice("Password reset and active sessions revoked.");
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Failed to reset password.");
    }
  }

  return (
    <section className="panel" aria-labelledby="admin-users-heading">
      <div className="panel-header">
        <h2 id="admin-users-heading">Demo User Administration</h2>
        <button type="button" className="btn-ghost" disabled={loading} onClick={() => void load()}>
          Refresh
        </button>
      </div>

      <p className="hint-box">
        <code>ADMIN</code> accounts manage demo users and cannot place or cancel orders. Note: assigning an
        existing historical <code>trader_id</code> grants access to that trader&apos;s orders.
      </p>

      {error && <div className="alert alert-error" role="alert">{error}</div>}
      {notice && <div className="alert" role="status">{notice}</div>}

      <form onSubmit={handleCreate} className="inline-row" style={{ flexWrap: "wrap", gap: "0.5rem", marginBottom: "1rem" }}>
        <input type="text" placeholder="username" value={username} onChange={(e) => setUsername(e.target.value)} maxLength={64} required />
        <input type="password" placeholder="password (12–72 chars)" value={password} onChange={(e) => setPassword(e.target.value)} minLength={12} maxLength={72} required />
        <select value={role} onChange={(e) => setRole(e.target.value as UserRole)} aria-label="Role">
          <option value="TRADER">TRADER</option>
          <option value="VIEWER">VIEWER</option>
          <option value="ADMIN">ADMIN</option>
        </select>
        {role === "TRADER" && (
          <input type="text" placeholder="traderId (e.g. demo-trader-1)" value={traderId} onChange={(e) => setTraderId(e.target.value)} maxLength={64} required />
        )}
        <button type="submit" className="btn-primary">Create Account</button>
      </form>

      {resetTargetId && (
        <form onSubmit={handleResetSubmit} className="inline-row" style={{ gap: "0.5rem", marginBottom: "1rem" }}>
          <input type="password" placeholder="New password (12–72 chars)" value={resetPassword} onChange={(e) => setResetPassword(e.target.value)} minLength={12} maxLength={72} required />
          <button type="submit" className="btn-primary">Save Password</button>
          <button type="button" className="btn-ghost" onClick={() => { setResetTargetId(null); setResetPassword(""); }}>Cancel</button>
        </form>
      )}

      <div className="table-scroll">
        <table className="data-table">
          <thead>
            <tr>
              <th scope="col">Username</th>
              <th scope="col">Role</th>
              <th scope="col">Trader ID</th>
              <th scope="col">Status</th>
              <th scope="col" className="num-right">Actions</th>
            </tr>
          </thead>
          <tbody>
            {users.map((u) => (
              <tr key={u.userId}>
                <td className="mono">{u.username}</td>
                <td>{u.role}</td>
                <td className="mono">{u.traderId ?? "—"}</td>
                <td>
                  <span className={`badge ${u.enabled ? "badge-ok" : "badge-danger"}`}>
                    {u.enabled ? "ENABLED" : "DISABLED"}
                  </span>
                </td>
                <td className="num-right actions-cell">
                  <button type="button" className="btn-link" onClick={() => setResetTargetId(u.userId)}>
                    Reset PW
                  </button>
                  {u.userId !== currentUserId && (
                    <button type="button" className="btn-link btn-link-danger" onClick={() => void handleToggle(u)}>
                      {u.enabled ? "Disable" : "Enable"}
                    </button>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
}
