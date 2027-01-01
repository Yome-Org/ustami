import React, { useState } from 'react';
import { useSite } from '../layout';
import { fill } from '../site';
import { Arrow, Phone, Rich, Screen, To } from '../ui';

export function PhrasesPage() {
  const {copy, language} = useSite();
  const own = copy.phrases;
  return <>
    <section className="intro with-phone"><div className="wrap">
      <div><h1>{own.h1}</h1><p className="lead">{own.lead}</p></div>
      <Phone><Screen device="iphone" scene="phrases" language={language} alt={copy.alts.phrases} eager/></Phone>
    </div></section>
    <Card/>
    <section className="wrap answers"><h2>{own.partsTitle}</h2>{own.parts.map(([title, text]) => <div key={title}><h3>{title}</h3><p>{text}</p></div>)}</section>
    <section className="wrap answers"><h2>{own.howTitle}</h2>{own.how.map(([title, text]) => <div key={title}><h3>{title}</h3><p>{text}</p></div>)}</section>
    <section className="wrap onward"><To language={language} page="grammar"><small>{copy.footer.practice}</small><span>{copy.nav.grammar}</span><Arrow/></To></section>
  </>;
}

/** The card of the screenshots. Its German is the same in every language, the explanation is in the language of the card. */
const card = {before: 'Ich freue mich', after: 'das Gartenfest am Samstag.', options: ['an', 'auf', 'f\u00fcr'], answer: 'auf', phrase: 'sich freuen auf + Akk.', level: 'B1',
  wrong: 'Ich freue mich auf dem Besuch.', right: 'Ich freue mich auf den Besuch.'};
function Card() {
  const {copy: {phrases: own, section: words}} = useSite();
  const [answer, setAnswer] = useState<string>();
  const {language, meaning, usage, translation, why} = own.card;
  return <section className="try"><div className="wrap"><header><h2>{own.tryTitle}</h2><p>{own.tryText}</p></header>
    <div className="paper flash">
      <p className="passage" lang="de">{card.before} <b className={answer ? 'known' : ''}>{answer ? card.answer : '\u2026'}</b> {card.after}</p>
      <div className="choices" lang="de">{card.options.map(option => <button key={option} type="button" disabled={!!answer} onClick={() => setAnswer(option)}
        className={answer ? option === card.answer ? 'right' : option === answer ? 'wrong' : '' : ''}>{option}</button>)}</div>
      <div role="status">{answer && <div className="back">
        <p><b>{answer === card.answer ? words.right : fill(words.wrong, {answer: card.answer})}</b></p>
        <p lang={language}>{translation}</p>
        <h3 lang="de">{card.phrase} <small>{card.level}</small></h3>
        <p lang={language}>{meaning}</p>
        <p lang={language}>{usage}</p>
        <h3>{own.mistake}</h3>
        <p lang="de"><s>{card.wrong}</s> {card.right}</p>
        <p lang={language}><Rich>{why}</Rich></p></div>}</div>
      {answer && <button type="button" className="button" onClick={() => setAnswer(undefined)}>{words.again}</button>}
      <p className="credit">{own.credit}</p>
    </div></div></section>;
}
