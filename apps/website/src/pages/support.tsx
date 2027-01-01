import React from 'react';
import { useSite } from '../layout';
import { repository } from '../site';
import { To, WithEmail } from '../ui';

export function Support() {
  const {copy: {support, deletion}, language} = useSite();
  return <>
    <section className="intro plain"><div className="wrap"><h1>{support.h1}</h1><p className="lead">{support.lead}</p></div></section>
    <section className="wrap answers">{support.items.map(([title, text], index) => <div key={title}><h2>{title}</h2>
      <p><WithEmail text={text}/></p>
      {index === 2 && <To language={language} page="delete-profile">{deletion.nav}</To>}
      {index === 3 && <a href={`${repository}/issues`} rel="noopener">GitHub</a>}</div>)}</section>
  </>;
}
