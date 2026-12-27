import React from 'react';
import { useSite } from '../layout';
import { repository, supportEmail } from '../site';

export function Support() {
  const {copy: {support}} = useSite();
  return <>
    <section className="intro plain"><div className="wrap"><h1>{support.h1}</h1><p className="lead">{support.lead}</p></div></section>
    <section className="wrap answers">{support.items.map(([title, text], index) => <div key={title}><h2>{title}</h2>
      <p>{text.split('{email}').map((piece, at) => <React.Fragment key={at}>{at > 0 && <a href={`mailto:${supportEmail}`}>{supportEmail}</a>}{piece}</React.Fragment>)}</p>
      {index === 3 && <a href={`${repository}/issues`} rel="noopener">GitHub</a>}</div>)}</section>
  </>;
}
