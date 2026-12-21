import React from 'react';
import { Form, useLoaderData, useLocation, type RouteObject } from 'react-router';
import './style.css';
import { MetricCard } from './components';

type Summary = { started: number; submitted: number; viewed: number; practiced: number; retested: number; sections: number;
  eligible_7d: number; completed_7d: number;
  feedback_calls: number; feedback_failures: number; feedback_p95_ms: number };
export type Load = (search: string) => Promise<Summary>;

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
    <header><span className="brand">Ustami</span><form action="/logout" method="post"><button>Sign out</button></form></header>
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

function Login() {
  return <main className="login"><span className="brand">Ustami</span><h1>Admin sign-in</h1>
    <form action="/login" method="post"><label htmlFor="token">Owner key</label><input id="token" name="token" type="password" autoComplete="current-password" required/><button>Sign in</button></form>
  </main>;
}

export function routes(load: Load): RouteObject[] {
  return [
    { path: '/login', element: <Login/> },
    { path: '/admin/analytics', loader: ({ request }) => load(new URL(request.url).search), element: <Dashboard/>, errorElement: <main>Analytics is temporarily unavailable. Check the period.</main> },
    { path: '*', loader: () => { throw new Response('Page not found', { status: 404 }); }, errorElement: <main>Page not found.</main> },
  ];
}
