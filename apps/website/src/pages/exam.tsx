import React from 'react';
import { useSite } from '../layout';
import { fill, number, sectionName, sections } from '../site';
import { Arrow, To } from '../ui';

export function ExamPage() {
  const {copy, exam, language} = useSite();
  const {table, tasks, blocks} = copy.exam;
  const points = (value: number) => number(value, language);
  const rows = [...exam.parts, {id: 'schreiben', section: 'schreiben' as const, label: 'Schreiben', items: 1, points: exam.writing}];
  // Lesen and Sprachbausteine share their time, so one cell covers both.
  const spans: Record<string, [number, number]> = {
    'lesen-1': [exam.minutes.reading, rows.filter(row => row.section === 'lesen' || row.section === 'sprachbausteine').length],
    'hoeren-1': [exam.minutes.hoeren, rows.filter(row => row.section === 'hoeren').length], schreiben: [exam.minutes.schreiben, 1],
  };
  return <>
    <section className="intro"><div className="wrap"><h1>{copy.exam.h1}</h1><p className="lead">{copy.exam.lead}</p>
      <ul className="weights" aria-hidden="true">{sections.map(section => {
        const own = rows.filter(row => row.section === section).reduce((sum, row) => sum + row.points, 0);
        return <li key={section} style={{flexGrow: own}}><b>{own}</b><span lang="de">{sectionName[section]}</span></li>;
      })}</ul></div></section>
    <section className="wrap scheme"><div className="scroll" tabIndex={0} role="region" aria-label={copy.exam.nav}><table>
      <thead><tr><th scope="col">{table.part}</th><th scope="col">{table.items}</th><th scope="col">{table.points}</th><th scope="col">{table.time}</th></tr></thead>
      <tbody>{rows.map(row => <tr key={row.id} className={/-[1]$|^schreiben$/.test(row.id) ? 'first' : ''}>
        <th scope="row"><To language={language} page={row.section} lang="de">{row.label}</To><span>{tasks[row.id as keyof typeof tasks]}</span></th><td>{row.items}</td><td>{points(row.points)}</td>
        {spans[row.id] && <td className="time" rowSpan={spans[row.id][1]}>{fill(table.minutes, {n: spans[row.id][0]})}</td>}</tr>)}</tbody>
      <tfoot><tr><th scope="row">{table.total}</th><td>{rows.reduce((sum, row) => sum + row.items, 0)}</td><td>{exam.total}</td>
        <td>{fill(table.minutes, {n: exam.minutes.reading + exam.minutes.hoeren + exam.minutes.schreiben})}</td></tr></tfoot>
    </table></div></section>
    <section className="wrap answers">{blocks.map(([title, text]) => <div key={title}><h2>{title}</h2><p>{text}</p></div>)}</section>
    <section className="wrap ways"><h2>{copy.exam.cta}</h2><ul>{sections.map(section => <li key={section}><To language={language} page={section} lang="de">{sectionName[section]}<Arrow/></To></li>)}</ul><p className="quiet">{copy.exam.note}</p></section>
  </>;
}
