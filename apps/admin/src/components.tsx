import React from 'react';
import { Link, NavLink } from 'react-router';

export function MetricCard({label, value}: {label: string; value: string | number}) {
  return <article className="metric-card"><span>{label}</span><strong>{value}</strong></article>;
}

/** The top of every page: the brand, the sections of the admin panel and the way out. */
export function AdminHeader() {
  return <header>
    <span className="brand">Ustami</span>
    <nav className="sections" aria-label="Sections"><NavLink to="/admin/analytics">Analytics</NavLink><NavLink to="/admin/emails">Emails</NavLink><NavLink to="/admin/profiles">Profiles</NavLink></nav>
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
