import React from 'react';
import { Form, useLoaderData, useLocation, type RouteObject } from 'react-router';
import './style.css';
import { AdminHeader, EmailPreview, LinkTabs, MetricCard } from './components';
import { Profiles } from './profiles';
import { UsagePage, type Usage } from './usage';

type Summary = { started: number; submitted: number; viewed: number; practiced: number; retested: number; sections: number;
  eligible_7d: number; completed_7d: number;
  feedback_calls: number; feedback_failures: number; feedback_p95_ms: number };
type Preview = { language: string; subject: string; html: string; text: string };
type Emails = { from: string | null; configured: boolean; daily_limit: number; sent_today: number; failed_today: number;
  templates: { id: string; title: string; trigger: string; previews: Preview[] }[] };
export type Load = { summary: (search: string) => Promise<Summary>; emails: () => Promise<Emails>; usage: (search: string) => Promise<Usage> };

const steps = [
  ['started', 'Started the mock'],
  ['submitted', 'Submitted the mock'],
  ['viewed', 'Viewed the result'],
  ['practiced', 'Moved on to practice'],
  ['retested', 'Submitted a new letter'],
] as const;

function Dashboard() {
  const values = useLoaderData() as Summary;
  const {search} = useLocation();
  const params = new URLSearchParams(search);
  return <main>
    <AdminHeader/>
    <h1>telc B1 preparation</h1>
    <Form method="get" className="period" key={search}>
      <label>From <input type="date" name="from" defaultValue={params.get('from') ?? ''}/></label>
      <label>To (exclusive) <input type="date" name="to" defaultValue={params.get('to') ?? ''}/></label>
      <button>Apply</button>
    </Form>
    <section className="cards" aria-label="Overview">
      <MetricCard label="Started the mock" value={values.started}/>
      <MetricCard label="Submitted the mock" value={values.submitted}/>
      <MetricCard label="Submitted section practice" value={values.sections}/>
      <MetricCard label="Completed the cycle in 7 days" value={values.eligible_7d ? `${Math.round(values.completed_7d / values.eligible_7d * 100)}%` : '—'}/>
    </section>
    <section className="panel"><div className="section-title"><h2>Learner journey</h2><a href={`/export.csv${search}`}>CSV</a></div>
      <table><thead><tr><th>Step</th><th>Learners</th><th>Share of first starts</th></tr></thead><tbody>
        {steps.map(([key,label]) => {
          const share = values.started ? values[key] / values.started : null;
          return <tr key={key}><th scope="row">{label}</th><td>{values[key]}</td><td><span className="bar" aria-hidden="true"><i style={{width: `${(share ?? 0) * 100}%`}} /></span>{share === null ? '—' : `${Math.round(share * 100)}%`}</td></tr>;
        })}
      </tbody></table>
    </section>
    <h2>Letter feedback</h2>
    <section className="cards" aria-label="Letter feedback">
      <MetricCard label="Calls" value={values.feedback_calls}/>
      <MetricCard label="Failures" value={values.feedback_failures}/>
      <MetricCard label="p95" value={values.feedback_calls ? `${values.feedback_p95_ms} ms` : '—'}/>
    </section>
  </main>;
}

const languageName = (code: string) => new Intl.DisplayNames(['en'], {type: 'language'}).of(code) ?? code;

function EmailTemplates() {
  const {templates, from, configured, daily_limit, sent_today, failed_today} = useLoaderData() as Emails;
  const params = new URLSearchParams(useLocation().search);
  const template = templates.find(({id}) => id === params.get('template')) ?? templates[0];
  const preview = template.previews.find(({language}) => language === params.get('language')) ?? template.previews[0];
  const address = (id: string, language: string) => `/admin/emails?${new URLSearchParams({template: id, language})}`;
  return <main>
    <AdminHeader/>
    <h1>Emails</h1>
    <p className="muted">The server builds these previews in the same way as the emails it sends, with sample values.</p>
    {!configured && <p className="notice" role="status">Sending is switched off. Set RESEND_API_KEY and USTAMI_MAIL_FROM for the API.</p>}
    <section className="cards" aria-label="Delivery today">
      <MetricCard label="Sent today, UTC" value={sent_today}/>
      <MetricCard label="Failed today, UTC" value={failed_today}/>
      <MetricCard label="Daily limit" value={daily_limit}/>
    </section>
    <section className="panel" aria-label="Template">
      {templates.length > 1 && <LinkTabs label="Templates" items={templates.map(({id, title}) => ({to: address(id, preview.language), name: title, current: id === template.id}))}/>}
      <div className="section-title"><h2>{template.title}</h2>
        <LinkTabs label="Language" items={template.previews.map(({language}) => ({to: address(template.id, language), name: languageName(language), current: language === preview.language}))}/></div>
      <p className="muted">{template.trigger}</p>
      <EmailPreview {...preview} from={from ?? 'Not set'}/>
    </section>
  </main>;
}

function Login() {
  return <main className="login"><span className="brand">Ustami</span><h1>Admin sign-in</h1>
    <form action="/login" method="post"><label htmlFor="token">Owner key</label><input id="token" name="token" type="password" autoComplete="current-password" required/><button>Sign in</button></form>
  </main>;
}

export function routes(load: Load): RouteObject[] {
  return [
    { path: '/login', element: <Login/> },
    { path: '/admin/analytics', loader: ({ request }) => load.summary(new URL(request.url).search), element: <Dashboard/>, errorElement: <main>Analytics is temporarily unavailable. Check the period.</main> },
    { path: '/admin/usage', loader: ({ request }) => load.usage(new URL(request.url).search), element: <UsagePage/>, errorElement: <main>Usage is temporarily unavailable. Check the period, it can be up to 366 days.</main> },
    { path: '/admin/emails', loader: () => load.emails(), element: <EmailTemplates/>, errorElement: <main>Emails are temporarily unavailable.</main> },
    { path: '/admin/profiles', element: <Profiles/> },
    { path: '*', loader: () => { throw new Response('Page not found', { status: 404 }); }, errorElement: <main>Page not found.</main> },
  ];
}
