import React from 'react';
import { useSite } from '../layout';
import { supportEmail } from '../site';
import { To, WithEmail } from '../ui';

/** Google Play links to this page, so its address stays and the request works without the app. */
export function DeleteProfile() {
  const {copy: {deletion, nav}, language} = useSite();
  return <>
    <section className="intro plain"><div className="wrap"><h1>{deletion.h1}</h1><p className="lead">{deletion.lead}</p>
      <a className="button" href={`mailto:${supportEmail}?subject=${encodeURIComponent(deletion.subject)}`}>{deletion.button}</a></div></section>
    <section className="wrap answers">{deletion.items.map(({title, text, list}) => <div key={title}><h2>{title}</h2>
      <div><p><WithEmail text={text}/></p>{list.length > 0 && <ul>{list.map(entry => <li key={entry}>{entry}</li>)}</ul>}</div></div>)}
      <To language={language} page="privacy">{nav.privacy}</To></section>
  </>;
}
