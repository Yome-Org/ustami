import React from 'react';
import { Form, useLoaderData, useLocation, type RouteObject } from 'react-router';
import './style.css';

type Summary = { started: number; submitted: number; viewed: number; practiced: number; retested: number; sections: number;
  eligible_7d: number; completed_7d: number;
  feedback_calls: number; feedback_failures: number; feedback_p95_ms: number };
export type Load = (search: string) => Promise<Summary>;

const steps = [
  ['started', 'Начали пробник'],
  ['submitted', 'Сдали пробник'],
  ['viewed', 'Открыли результат'],
  ['practiced', 'Перешли к практике'],
  ['retested', 'Сдали новое письмо'],
] as const;

function Dashboard() {
  const values = useLoaderData() as Summary;
  const {search} = useLocation();
  const params = new URLSearchParams(search);
  return <main>
    <header><span className="brand">Ustami</span><form action="/logout" method="post"><button>Выйти</button></form></header>
    <h1>Подготовка к telc B1</h1>
    <Form method="get" className="period" key={search}>
      <label>С <input type="date" name="from" defaultValue={params.get('from') ?? ''}/></label>
      <label>До (исключая дату) <input type="date" name="to" defaultValue={params.get('to') ?? ''}/></label>
      <button>Применить</button>
    </Form>
    <section className="cards" aria-label="Обзор">
      <article><span>Начали пробник</span><strong>{values.started}</strong></article>
      <article><span>Сдали пробник</span><strong>{values.submitted}</strong></article>
      <article><span>Сдали тренировку раздела</span><strong>{values.sections}</strong></article>
      <article><span>Завершили цикл за 7 дней</span><strong>{values.eligible_7d ? `${Math.round(values.completed_7d / values.eligible_7d * 100)}%` : '—'}</strong></article>
    </section>
    <section className="panel"><div className="section-title"><h2>Путь ученика</h2><a href={`/export.csv${search}`}>CSV</a></div>
      <table><thead><tr><th>Этап</th><th>Ученики</th><th>Доля от первого старта</th></tr></thead><tbody>
        {steps.map(([key,label]) => {
          const share = values.started ? values[key] / values.started : null;
          return <tr key={key}><th scope="row">{label}</th><td>{values[key]}</td><td><span className="bar" aria-hidden="true"><i style={{width: `${(share ?? 0) * 100}%`}} /></span>{share === null ? '—' : `${Math.round(share * 100)}%`}</td></tr>;
        })}
      </tbody></table>
    </section>
    <h2>Разбор писем</h2>
    <section className="cards" aria-label="Разбор писем">
      <article><span>Вызовы</span><strong>{values.feedback_calls}</strong></article>
      <article><span>Сбои</span><strong>{values.feedback_failures}</strong></article>
      <article><span>p95</span><strong>{values.feedback_calls ? `${values.feedback_p95_ms} мс` : '—'}</strong></article>
    </section>
  </main>;
}

function Login() {
  return <main className="login"><span className="brand">Ustami</span><h1>Вход в админку</h1>
    <form action="/login" method="post"><label htmlFor="token">Ключ владельца</label><input id="token" name="token" type="password" autoComplete="current-password" required/><button>Войти</button></form>
  </main>;
}

export function routes(load: Load): RouteObject[] {
  return [
    { path: '/login', element: <Login/> },
    { path: '/admin/analytics', loader: ({ request }) => load(new URL(request.url).search), element: <Dashboard/>, errorElement: <main>Аналитика временно недоступна. Проверьте период.</main> },
    { path: '*', loader: () => { throw new Response('Страница не найдена', { status: 404 }); }, errorElement: <main>Страница не найдена.</main> },
  ];
}
