import React from 'react';
import { Form, useLoaderData, useLocation } from 'react-router';
import { AdminHeader, ColumnChart, LimitCard, MetricCard } from './components';

type Day = { day: string; ai_spent_micros: number; ai_reserved_micros: number; ai_refusals: number; ai_calls: number; ai_failures: number;
  speech_characters: number; speech_recordings: number; speech_failures: number; speech_refusals: number };
type Counter = Exclude<keyof Day, 'day'>;
type Budget = { spent_micros: number; reserved_micros: number; refusals: number; paused: boolean };
export type Usage = { as_of: string; from: string; to: string;
  ai: { configured: boolean; model: string; daily_limit_micros: number; phrase_limit_micros: number; today: Budget; month: Budget; phrases_today_micros: number;
    operations: { operation: string; calls: number; failures: number; unknown: number; input_tokens: number; output_tokens: number; cost_micros: number; priced_calls: number; estimated_micros: number; p95_ms: number }[];
    errors: { operation: string; error: string; calls: number; last_day: string }[] };
  speech: { configured: boolean; monthly_limit: number; month_characters: number; counted_since: string | null };
  days: Day[];
  alerts: { configured: boolean; pending: number; recent: { kind: string; day: string; body: string; sent: boolean }[] } };

const count = (value: number) => value.toLocaleString('en-US');
/** One call costs a fraction of a cent, so small sums keep four digits. */
const usd = (micros: number) => {
  const value = micros / 1_000_000;
  return `$${value.toFixed(value !== 0 && value < 0.1 ? 4 : 2)}`;
};
const operationNames: Record<string, string> = { writing_feedback: 'Letter feedback', writing_ocr: 'Photo recognition', phrase_cards: 'Phrase cards', phrase_check: 'Check of phrase cards' };
const operationName = (id: string) => operationNames[id] ?? id;

const dayColumns: { key: Counter; label: string; format: (value: number) => string }[] = [
  { key: 'ai_spent_micros', label: 'OpenAI spent', format: usd },
  { key: 'ai_reserved_micros', label: 'OpenAI reserved', format: usd },
  { key: 'ai_calls', label: 'AI calls', format: count },
  { key: 'ai_failures', label: 'AI failures', format: count },
  { key: 'ai_refusals', label: 'AI refusals', format: count },
  { key: 'speech_characters', label: 'Speech characters', format: count },
  { key: 'speech_recordings', label: 'Recordings', format: count },
  { key: 'speech_failures', label: 'Speech failures', format: count },
  { key: 'speech_refusals', label: 'Speech refusals', format: count },
];

/** Limits, spending and failures of the paid providers. The limits are about today and this month, the rest follows the period. */
export function UsagePage() {
  const { ai, speech, days, alerts, from, to, as_of } = useLoaderData() as Usage;
  const { search } = useLocation();
  const today = ai.today.spent_micros + ai.today.reserved_micros;
  const sum = (key: Counter) => days.reduce((total, day) => total + day[key], 0);
  return <main>
    <AdminHeader/>
    <h1>Usage and limits</h1>
    <p className="muted">Counted by this server in UTC days, as of {as_of.slice(0, 16).replace('T', ' ')}. Other uses of the same provider accounts are not included.</p>
    {!alerts.configured && <p className="notice" role="status">Alerts are not delivered. Set USTAMI_TELEGRAM_TOKEN and USTAMI_TELEGRAM_CHAT for the API.</p>}
    {ai.today.paused && <p className="notice" role="status">AI calls are paused until tomorrow: the provider reported a cost above the reserve.</p>}
    {!ai.configured && <p className="notice" role="status">AI is switched off. Set OPENAI_API_KEY for the API.</p>}
    {!speech.configured && <p className="notice" role="status">Speech is switched off. Set USTAMI_SPEECH_CREDENTIALS for the API.</p>}
    <h2>OpenAI</h2>
    <section className="cards" aria-label="OpenAI limits">
      <LimitCard label="Used today" used={today} limit={ai.daily_limit_micros} format={usd}/>
      <LimitCard label="Phrase cards today" used={ai.phrases_today_micros} limit={ai.phrase_limit_micros} format={usd}/>
      <MetricCard label="Spent this month" value={usd(ai.month.spent_micros)}/>
      <MetricCard label="Budget refusals this month" value={count(ai.month.refusals)}/>
    </section>
    <h2>Google Text-to-Speech</h2>
    <section className="cards" aria-label="Speech limits">
      <LimitCard label="Characters this month" used={speech.month_characters} limit={speech.monthly_limit} format={count}/>
      <MetricCard label="Recordings in the period" value={count(sum('speech_recordings'))}/>
      <MetricCard label="Failures in the period" value={count(sum('speech_failures'))}/>
      <MetricCard label="Refusals in the period" value={count(sum('speech_refusals'))}/>
    </section>
    <div className="section-title"><h2>By day</h2><a href={`/usage.csv${search}`}>CSV</a></div>
    <Form method="get" className="period" key={search}>
      <label>From <input type="date" name="from" defaultValue={from}/></label>
      <label>To (exclusive) <input type="date" name="to" defaultValue={to}/></label>
      <button>Apply</button>
    </Form>
    <div className="charts">
      <ColumnChart title="OpenAI spending" note={`${usd(sum('ai_spent_micros'))} in the period`} format={usd}
        points={days.map(({ day, ai_spent_micros }) => ({ day, value: ai_spent_micros }))}/>
      <ColumnChart title="Synthesised characters" format={count}
        note={speech.counted_since ? `${count(sum('speech_characters'))} in the period, counted by day since ${speech.counted_since}` : 'Nothing counted by day yet'}
        points={days.map(({ day, speech_characters }) => ({ day, value: speech_characters }))}/>
    </div>
    <details className="panel"><summary>Table by day</summary><div className="scroll">
      <table><thead><tr><th>Day</th>{dayColumns.map(({ key, label }) => <th key={key}>{label}</th>)}</tr></thead>
        <tbody>{[...days].reverse().map((day) => <tr key={day.day}><th scope="row">{day.day}</th>{dayColumns.map(({ key, format }) => <td key={key}>{format(day[key])}</td>)}</tr>)}</tbody></table>
    </div></details>
    <section className="panel"><h2>AI operations in the period</h2><div className="scroll">
      <table><thead><tr><th>Operation</th><th>Calls</th><th>Failed</th><th>Unknown</th><th>Input tokens</th><th>Output tokens</th><th>Cost</th><th>Estimated</th><th>Priced calls</th><th>Per priced call</th><th>p95</th></tr></thead>
        <tbody>{ai.operations.map((row) => <tr key={row.operation}><th scope="row">{operationName(row.operation)}</th><td>{count(row.calls)}</td><td>{count(row.failures)}</td><td>{count(row.unknown)}</td>
          <td>{count(row.input_tokens)}</td><td>{count(row.output_tokens)}</td><td>{usd(row.cost_micros)}</td><td>{usd(row.estimated_micros)}</td><td>{count(row.priced_calls)}</td><td>{row.priced_calls ? usd((row.cost_micros - row.estimated_micros) / row.priced_calls) : 'Unknown'}</td><td>{count(row.p95_ms)} ms</td></tr>)}
          {!ai.operations.length && <tr><td colSpan={11}>No calls in the period.</td></tr>}</tbody></table>
      <p className="muted">Model: {ai.model}. Unknown calls have no clear outcome, for example after a timeout. A call is priced when the provider has reported its usage. An answer without it is charged with its whole reserve, the estimated part of the cost.</p>
    </div></section>
    <section className="panel"><h2>AI errors in the period</h2><div className="scroll">
      <table><thead><tr><th>Error</th><th>Operation</th><th>Calls</th><th>Last day</th></tr></thead>
        <tbody>{ai.errors.map((row) => <tr key={`${row.operation} ${row.error}`}><th scope="row">{row.error}</th><td>{operationName(row.operation)}</td><td>{count(row.calls)}</td><td>{row.last_day}</td></tr>)}
          {!ai.errors.length && <tr><td colSpan={4}>No errors in the period.</td></tr>}</tbody></table>
    </div></section>
    <section className="panel"><h2>Latest alerts</h2><div className="scroll">
      <table><thead><tr><th>Day</th><th>Message</th><th>Telegram</th></tr></thead>
        <tbody>{alerts.recent.map((row) => <tr key={`${row.kind} ${row.day}`}><th scope="row">{row.day}</th><td>{row.body}</td><td>{row.sent ? 'Delivered' : 'Not delivered'}</td></tr>)}
          {!alerts.recent.length && <tr><td colSpan={3}>No alerts.</td></tr>}</tbody></table>
    </div></section>
  </main>;
}
