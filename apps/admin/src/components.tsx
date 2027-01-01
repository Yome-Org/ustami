import React from 'react';
import { Link, NavLink } from 'react-router';

export function MetricCard({label, value}: {label: string; value: string | number}) {
  return <article className="metric-card"><span>{label}</span><strong>{value}</strong></article>;
}

/** What is used of a limit and what is left. The bar repeats the numbers, so it is hidden from screen readers. */
export function LimitCard({label, used, limit, format}: {label: string; used: number; limit: number; format: (value: number) => string}) {
  const share = limit ? used / limit : 1;
  const state = share >= 1 ? 'full' : share >= 0.8 ? 'high' : undefined;
  return <article className="metric-card"><span>{label}</span><strong>{format(used)}</strong>
    <span className="meter" data-state={state} aria-hidden="true"><i style={{width: `${Math.min(share, 1) * 100}%`}}/></span>
    <span className="muted">{state === 'full' ? 'Used up. ' : state === 'high' ? 'Almost used up. ' : ''}{format(Math.max(limit - used, 0))} left of {format(limit)}</span>
  </article>;
}

/** One value a day. A column shows its number on hover and on focus, the table on the page has all of them. */
export function ColumnChart({title, note, points, format}: {title: string; note: string; points: {day: string; value: number}[]; format: (value: number) => string}) {
  const top = Math.max(...points.map(({value}) => value));
  return <figure className="panel column-chart">
    <figcaption><strong>{title}</strong><span className="muted">{note}</span></figcaption>
    <div className="plot"><span className="axis" aria-hidden="true">{top ? format(top) : ''}</span>
      <ol>{points.map(({day, value}, index) => <li key={day} tabIndex={0} aria-label={`${day}: ${format(value)}`} data-side={index * 2 < points.length ? 'start' : 'end'}>
        <i style={{height: top ? `${value / top * 100}%` : 0}}/><span className="tip" aria-hidden="true"><strong>{format(value)}</strong> {day}</span></li>)}</ol>
    </div>
    <div className="range muted" aria-hidden="true"><span>{points[0]?.day}</span><span>{points.at(-1)?.day}</span></div>
  </figure>;
}

/** The top of every page: the brand, the sections of the admin panel and the way out. */
export function AdminHeader() {
  return <header>
    <span className="brand">Ustami</span>
    <nav className="sections" aria-label="Sections"><NavLink to="/admin/analytics">Analytics</NavLink><NavLink to="/admin/usage">Usage</NavLink><NavLink to="/admin/emails">Emails</NavLink><NavLink to="/admin/profiles">Profiles</NavLink></nav>
    <form action="/logout" method="post"><button>Sign out</button></form>
  </header>;
}

/** A choice between views of the same content. The choice is in the address, so it works without JavaScript. */
export function LinkTabs({label, items}: {label: string; items: {to: string; name: string; current: boolean}[]}) {
  return <nav className="link-tabs" aria-label={label}>
    {items.map(({to, name, current}) => <Link key={to} to={to} preventScrollReset aria-current={current ? 'true' : undefined}>{name}</Link>)}
  </nav>;
}

/** An email as the recipient sees it. The sandbox keeps its scripts, forms and links away from the admin panel. */
export function EmailPreview({subject, from, html, text}: {subject: string; from: string; html: string; text: string}) {
  return <article className="email-preview" aria-label="Email preview">
    <dl><dt>Subject</dt><dd>{subject}</dd><dt>From</dt><dd>{from}</dd></dl>
    <iframe title={subject} srcDoc={html} sandbox=""/>
    <details><summary>Plain text version</summary><pre>{text}</pre></details>
  </article>;
}
