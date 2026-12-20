import { useState, type FormEvent } from "react";
import { ApiError, login } from "../lib/api.ts";
import type { AuthUserDto } from "../types/api.ts";

interface LoginScreenProps {
  readonly sessionExpired: boolean;
  readonly onAuthenticated: (user: AuthUserDto) => void;
}

export function LoginScreen({ sessionExpired, onAuthenticated }: LoginScreenProps) {
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!username.trim() || !password) {
      setError("Please enter both username and password.");
      return;
    }
    setSubmitting(true);
    setError(null);
    try {
      const user = await login(username.trim(), password);
      setPassword("");
      onAuthenticated(user);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Unable to sign in.");
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <main className="login-shell">
      <section className="login-card" aria-labelledby="login-heading">
        <div>
          <h1 id="login-heading">MERIDIAN</h1>
          <p className="brand-subtitle" style={{ marginTop: "4px" }}>
            INSTITUTIONAL eTRADING LAB · EDUCATIONAL SIMULATOR
          </p>
        </div>

        <p className="hint-box">
          Sign in with your demo account (<code>ADMIN</code>, <code>TRADER</code>, or <code>VIEWER</code>).
          Synthetic instruments only. No real market data or broker connections.
        </p>

        {sessionExpired && (
          <div className="alert alert-error" role="status">
            Your session has expired. Please sign in again.
          </div>
        )}

        {error && (
          <div className="alert alert-error" role="alert">
            {error}
          </div>
        )}

        <form onSubmit={handleSubmit} className="order-form">
          <label className="field">
            <span>Username</span>
            <input
              type="text"
              autoComplete="username"
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              maxLength={64}
              required
            />
          </label>

          <label className="field">
            <span>Password</span>
            <input
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              maxLength={72}
              required
            />
          </label>

          <button type="submit" className="btn-primary" disabled={submitting}>
            {submitting ? "Signing in…" : "Sign In"}
          </button>
        </form>
      </section>
    </main>
  );
}
