import React, { useEffect, useRef, useState, type ReactNode } from 'react';
import { useLoaderData } from 'react-router';
import { useSite } from '../layout';
import { fill, sectionName, sections, type Item, type Sample, type Section } from '../site';
import { Arrow, Phone, Rich, Screen, To } from '../ui';

export function SectionPage({section}: {section: Section}) {
  const {copy, exam, language} = useSite();
  const sample = useLoaderData() as Sample;
  const own = copy.sections[section], words = copy.section, parts = exam.parts.filter(part => part.section === section);
  const shared = section === 'lesen' ? 'Sprachbausteine' : section === 'sprachbausteine' ? 'Lesen' : null;
  const facts: [string, number, string?][] = section === 'schreiben'
    ? [[words.facts.words, sample.points.length], [words.facts.points, exam.writing], [words.facts.time, exam.minutes.schreiben]]
    : [[words.facts.parts, parts.length], [words.facts.items, parts.reduce((sum, part) => sum + part.items, 0)], [words.facts.points, parts.reduce((sum, part) => sum + part.points, 0)],
      [words.facts.time, shared ? exam.minutes.reading : exam.minutes.hoeren, shared ? fill(words.facts.shared, {other: shared}) : undefined]];
  const next = sections[(sections.indexOf(section) + 1) % sections.length];
  return <>
    <section className="intro with-phone"><div className="wrap">
      <div><h1>{own.h1}</h1><p className="lead">{own.lead}</p>
        <dl className="facts">{facts.map(([label, value, note]) => <div key={label}><dd>{value}</dd><dt>{label}{note && <small>{note}</small>}</dt></div>)}</dl></div>
      <Phone><Screen device="iphone" scene={section === 'schreiben' ? 'feedback' : section} language={language} alt={copy.alts[section === 'schreiben' ? 'feedback' : section]} eager/></Phone>
    </div></section>
    <Try section={section} sample={sample}/>
    <section className="wrap answers"><h2>{words.partsTitle}</h2>{own.parts.map(([title, text]) => <div key={title}><h3 lang={section === 'schreiben' ? undefined : 'de'}>{title}</h3><p><Rich>{text}</Rich></p></div>)}</section>
    <section className="wrap tips"><h2>{words.tipsTitle}</h2><ul>{own.tips.map(tip => <li key={tip}><Rich>{tip}</Rich></li>)}</ul></section>
    <section className="wrap onward"><To language={language} page={next}><small>{words.next}</small><span lang="de">{sectionName[next]}</span><Arrow/></To></section>
  </>;
}

function Try({section, sample}: {section: Section; sample: Sample}) {
  const {copy: {section: words}} = useSite();
  const [answers, setAnswers] = useState<Record<number, number>>({});
  const [checked, setChecked] = useState(false);
  const result = useRef<HTMLParagraphElement>(null);
  const {items} = sample, complete = Object.keys(answers).length === items.length;
  const right = items.filter((item, index) => answers[index] === item.answer).length;
  const choose = (index: number, option: number) => { if (!checked) setAnswers({...answers, [index]: option}); };
  return <section className="try"><div className="wrap"><header><h2>{words.tryTitle}</h2><p>{section === 'schreiben' ? words.tryLetter : words.tryText}</p></header>
    <div className={`paper ${section}`}>
      {section === 'schreiben' ? <Letter sample={sample}/> : <>
        {sample.audio && <Recording src={sample.audio}/>}
        {section === 'sprachbausteine' ? <Gaps sample={sample} answers={answers} checked={checked} choose={choose}/> : <>
          {sample.passage && <Column><div className="passage" lang="de">{sample.passage.split('\n\n').map((text, index) => index ? <p key={index}>{text}</p> : <h3 key={index}>{text}</h3>)}</div></Column>}
          <Column><ol className="items">{items.map((item, index) => <li key={index}><fieldset disabled={checked}><legend lang="de">{item.prompt}</legend>
            {item.options.map((option, at) => <label key={option} className={checked ? at === item.answer ? 'right' : at === answers[index] ? 'wrong' : '' : ''} lang="de">
              <input type="radio" name={`item-${index}`} checked={answers[index] === at} onChange={() => choose(index, at)}/><span>{option}</span></label>)}</fieldset>
            {checked && <p className="why">{item.explanation}</p>}</li>)}</ol></Column></>}
        <div className="verdict">
          <button type="button" className="button" disabled={!complete} onClick={() => { if (checked) setAnswers({}); setChecked(!checked); if (!checked) requestAnimationFrame(() => result.current?.focus()); }}>{checked ? words.again : words.check}</button>
          <p ref={result} tabIndex={-1} role="status">{checked ? fill(words.score, {right, total: items.length}) : complete ? '' : fill(words.left, {total: items.length})}</p>
        </div>
        {checked && section === 'sprachbausteine' && <Reasons items={items} answers={answers}/>}
      </>}
      <p className="credit">{words.source}{sample.credit && <><br/><span lang="de">{sample.credit}</span></>}</p>
    </div></div></section>;
}

/** Keeps its content in view beside a longer column, but only while the window shows all of it: the browser cannot scroll to a focused answer in a pinned list that is cut off. */
function Column({children}: {children: ReactNode}) {
  const column = useRef<HTMLDivElement>(null);
  const [fits, setFits] = useState(false);
  useEffect(() => {
    const content = column.current!.firstElementChild as HTMLElement;
    const measure = () => setFits(parseFloat(getComputedStyle(content).top) + content.offsetHeight <= window.innerHeight);
    const observer = new ResizeObserver(measure);
    observer.observe(content);
    window.addEventListener('resize', measure);
    return () => { observer.disconnect(); window.removeEventListener('resize', measure); };
  }, []);
  return <div ref={column} className={fits ? 'column fits' : 'column'}>{children}</div>;
}

/** A recording that fails leaves the questions and the answers in place and can be loaded again from the same second. */
function Recording({src}: {src: string}) {
  const {copy: {section: words}} = useSite();
  const [failed, setFailed] = useState(false);
  const audio = useRef<HTMLAudioElement>(null), second = useRef(0), timer = useRef(0), loading = useRef(false);
  const calm = () => clearTimeout(timer.current);
  const fail = () => { calm(); loading.current = false; second.current = audio.current!.currentTime || second.current; setFailed(true); };
  // When the connection breaks while playing, browsers report no error and wait for more data, some without any event.
  // The player is paused while it loads again, and that request may hang too.
  const watch = () => { calm(); if (loading.current || !audio.current!.paused) timer.current = window.setTimeout(fail, 8000); };
  const moves = () => { watch(); setFailed(false); };
  const loaded = () => { loading.current = false; watch(); };
  // The recording in the first HTML may fail before React listens to it.
  useEffect(() => { if (audio.current!.error) fail(); return calm; }, []);
  const again = () => { setFailed(false); loading.current = true; audio.current!.load(); watch(); audio.current!.focus(); };
  return <div className="recording">
    <audio ref={audio} controls preload="metadata" src={src} onError={fail} onPlay={watch} onPause={watch} onSuspend={loaded} onTimeUpdate={moves}
      onLoadedMetadata={() => { loaded(); setFailed(false); if (second.current) audio.current!.currentTime = second.current; second.current = 0; }}/>
    <div role="alert">{failed && <><p>{words.silent}</p><button type="button" className="button" onClick={again}>{words.reload}</button></>}</div>
  </div>;
}

/** The letter itself is the form: every gap opens its three words. */
function Gaps({sample, answers, checked, choose}: {sample: Sample; answers: Record<number, number>; checked: boolean; choose: (index: number, option: number) => void}) {
  return <div className="passage letter" lang="de">{sample.passage!.split('\n\n').map((paragraph, at) => <p key={at}>{paragraph.split(/(\{\{\d+\}\}|\n)/).map((piece, index) => {
    if (piece === '\n') return <br key={index}/>;
    const gap = Number(piece.match(/^\{\{(\d+)\}\}$/)?.[1]) - 1;
    if (Number.isNaN(gap)) return piece;
    const item = sample.items[gap];
    return <span key={index} className={`gap ${checked ? answers[gap] === item.answer ? 'right' : 'wrong' : gap in answers ? 'filled' : ''}`}>
      <select aria-label={`${gap + 1}`} disabled={checked} value={answers[gap] ?? ''} onChange={event => choose(gap, Number(event.target.value))}>
        <option value="" disabled>{gap + 1}</option>{item.options.map((option, at) => <option key={option} value={at}>{option}</option>)}</select></span>;
  })}</p>)}</div>;
}
function Reasons({items, answers}: {items: Item[]; answers: Record<number, number>}) {
  const {copy: {section: words}} = useSite();
  return <ol className="reasons">{items.map((item, index) => <li key={index} className={answers[index] === item.answer ? 'right' : 'wrong'}>
    <b lang="de">{item.options[item.answer]}</b><span className="hidden">{answers[index] === item.answer ? words.right : fill(words.wrong, {answer: item.options[item.answer]})}</span><p>{item.explanation}</p></li>)}</ol>;
}
function Letter({sample}: {sample: Sample}) {
  const {copy: {section: words}} = useSite();
  const [text, setText] = useState('');
  return <div className="desk"><div className="passage" lang="de">{sample.prompt!.split('\n\n').map(piece => <p key={piece}>{piece}</p>)}<ul>{sample.points.map(point => <li key={point}>{point}</li>)}</ul></div>
    <div><label htmlFor="letter">{words.letterLabel}</label><textarea id="letter" lang="de" rows={13} value={text} onChange={event => setText(event.target.value)} aria-describedby="letter-note"/>
      <p id="letter-note"><span>{words.write}</span><b>{fill(words.words, {n: text.trim() ? text.trim().split(/\s+/).length : 0})}</b></p></div></div>;
}
