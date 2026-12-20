interface ModulePlaceholderProps {
  readonly title: string;
  readonly phase: string;
  readonly summary: string;
  readonly plannedCapabilities: readonly string[];
}

export function ModulePlaceholder({
  title,
  phase,
  summary,
  plannedCapabilities,
}: ModulePlaceholderProps) {
  return (
    <section className="panel placeholder-panel" aria-labelledby="module-heading">
      <div className="panel-header">
        <h2 id="module-heading">{title}</h2>
        <span className="badge badge-warn">Planned · {phase}</span>
      </div>
      <div className="placeholder-body">
        <div className="placeholder-notice" role="status">
          <strong>Not yet implemented.</strong> No synthetic or mock metrics are displayed here.
        </div>
        <p className="placeholder-summary">{summary}</p>
        <div className="placeholder-list-wrap">
          <span className="stat-label">Planned Scope</span>
          <ul className="placeholder-list">
            {plannedCapabilities.map((item) => (
              <li key={item}>{item}</li>
            ))}
          </ul>
        </div>
      </div>
    </section>
  );
}
