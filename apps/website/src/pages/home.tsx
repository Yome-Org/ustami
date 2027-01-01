import React, { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { startGlyph } from '../glyph';
import { useSite } from '../layout';
import { still, useSeen } from '../motion';
import { fill, languages, number, sectionName, sections } from '../site';
import { Arrow, Laptop, Lines, Mark, Outside, Phone, Rich, Screen, Stores, Tablet, To } from '../ui';

export function Home() {
  return <><Hero/><Story/><Verb/><Phrases/><Points/><Devices/><Speaks/><Principles/><Questions/><End/></>;
}

function Hero() {
  const {copy, language} = useSite();
  const hero = useRef<HTMLElement>(null), canvas = useRef<HTMLCanvasElement>(null), centre = useRef<HTMLElement>(null), phone = useRef<HTMLDivElement>(null);
  const [lit, setLit] = useState(false);
  useEffect(() => {
    const surface = canvas.current!;
    // Reading the layout on every frame would make the browser calculate it again, so it is measured when it changes.
    let scene: ReturnType<Parameters<typeof startGlyph>[1]['layout']>;
    const measure = () => {
      const box = surface.getBoundingClientRect(), dot = centre.current!.getBoundingClientRect(), device = phone.current!.getBoundingClientRect();
      scene = {origin: [dot.left - box.left, dot.top - box.top], unit: dot.width,
        phone: {x: device.left - box.left, y: device.top - box.top, width: device.width, height: device.height, radius: device.width * .172}};
    };
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(hero.current!);
    observer.observe(phone.current!);
    const glyph = startGlyph(surface, {layout: () => scene, still: still(), onReady: () => setLit(true), onLost: () => setLit(false),
      progress: () => Math.min(1, Math.max(0, scrollY / (hero.current?.offsetHeight ?? innerHeight)))});
    return () => { observer.disconnect(); glyph?.destroy(); };
  }, []);
  return <section className={`hero ${lit ? 'lit' : ''}`} ref={hero}>
    <div className="stage">
      <Mark className="stand-in"/>
      <div className="held" ref={phone}><Phone><Screen device="iphone" scene="home" language={language} alt={copy.alts.home} eager/></Phone></div>
      <i className="centre" ref={centre}/>
    </div>
    <canvas ref={canvas} aria-hidden="true"/>
    <div className="wrap words">
      <h1>{copy.home.h1.map((line, index) => <span key={index}>{line} </span>)}</h1>
      <p className="lead">{copy.home.lead}</p>
      <Stores copy={copy}/>
      <p className="quiet">{copy.stores.note}</p>
    </div>
  </section>;
}

function Story() {
  const {copy, language} = useSite();
  const {story} = copy.home;
  const [active, setActive] = useState(0);
  const steps = useRef<HTMLOListElement>(null);
  useEffect(() => {
    // The step that crosses the middle of the window is the one the phone shows.
    const observer = new IntersectionObserver(entries => entries.forEach(entry => { if (entry.isIntersecting) setActive([...steps.current!.children].indexOf(entry.target)); }), {rootMargin: '-50% 0px -50% 0px'});
    [...steps.current!.children].forEach(step => observer.observe(step));
    return () => observer.disconnect();
  }, []);
  return <section className="story">
    <div className="wrap"><h2>{story.title}</h2><p className="lead">{story.text}</p></div>
    <div className="wrap columns">
      <ol ref={steps}>{sections.map((section, index) => <li key={section} className={index === active ? 'active' : ''}>
        <div className="step"><h3 lang="de">{sectionName[section]}</h3><p className="claim">{story[section][0]}</p><p>{story[section][1]}</p>
          <To language={language} page={section} className="more" aria-label={`${story.more}: ${sectionName[section]}`}>{story.more}<Arrow/></To></div>
        <div className="figure"><Phone><Screen device="iphone" scene={section} language={language} alt={copy.alts[section]}/></Phone></div>
      </li>)}</ol>
      <div className="follow" data-step={active} aria-hidden="true"><i className="sun"/><i className="moon"/>
        <Phone>{sections.map((section, index) => <div key={section} className={`frame ${index === active ? 'on' : index < active ? 'past' : ''}`}><Screen device="iphone" scene={section} language={language} alt=""/></div>)}</Phone></div>
    </div>
  </section>;
}

const before = ['weil', 'das', 'Gras', 'ist', 'dann', 'zu', 'nass'];
const after = ['weil', 'das', 'Gras', 'dann', 'zu', 'nass', 'ist'];
function Verb() {
  const {copy, language} = useSite();
  const {verb} = copy.home;
  const line = useRef<HTMLParagraphElement>(null), places = useRef(new Map<string, DOMRect>());
  const seen = useSeen(line, 1);
  const [fixed, setFixed] = useState(false);
  const words = () => [...line.current!.children] as HTMLElement[];
  const remember = () => { places.current = new Map(words().map(word => [word.textContent!, word.getBoundingClientRect()])); };
  useEffect(() => {
    if (!seen) return;
    const timer = setTimeout(() => { remember(); setFixed(true); }, 900);
    return () => clearTimeout(timer);
  }, [seen]);
  useLayoutEffect(() => {
    if (!places.current.size || still()) return;
    for (const word of words()) {
      const from = places.current.get(word.textContent!)!, to = word.getBoundingClientRect();
      const x = from.left - to.left, y = from.top - to.top;
      if (!x && !y) continue;
      // The verb flies over the words, the words close the gap behind it.
      const flight = word.dataset.verb ? [{transform: `translate(${x}px,${y}px)`}, {transform: `translate(${x * .82}px,${y - to.height * .95}px) rotate(-4deg)`, offset: .26},
        {transform: `translate(${x * .14}px,${-to.height * .95}px) rotate(5deg)`, offset: .74}, {transform: 'none'}] : [{transform: `translate(${x}px,${y}px)`}, {transform: 'none'}];
      word.animate(flight, {duration: word.dataset.verb ? 1300 : 800, delay: word.dataset.verb ? 0 : 260, easing: 'cubic-bezier(.45,.05,.2,1)', fill: 'backwards'});
    }
  }, [fixed]);
  return <section className="verb"><div className="wrap">
    <h2>{verb.title}</h2>
    <button type="button" className={`sentence ${fixed ? 'fixed' : ''}`} lang="de" aria-label={(fixed ? after : before).join(' ')} onClick={() => { remember(); setFixed(!fixed); }}>
      <span ref={line}>{(fixed ? after : before).map(word => <span key={word} data-verb={word === 'ist' ? true : undefined}>{word}</span>)}</span></button>
    <div className="loop">
      <div><p className="lead"><Rich>{verb.text}</Rich></p>
        <ol>{verb.steps.map(([title, text], index) => <li key={title}><i className={`state s${index}`}/><h3>{title}</h3><p>{text}</p></li>)}</ol>
        <To language={language} page="grammar" className="more">{verb.more}<Arrow/></To></div>
      <div className="pair"><Phone className="back"><Screen device="iphone" scene="training" language={language} alt={copy.alts.training}/></Phone>
        <Phone className="front"><Screen device="iphone" scene="feedback" language={language} alt={copy.alts.feedback}/></Phone></div>
    </div>
  </div></section>;
}

function Phrases() {
  const {copy, language} = useSite();
  const {phrases} = copy.home;
  return <section className="phrases"><div className="wrap">
    <div className="disc"><Phone><Screen device="iphone" scene="phrases" language={language} alt={copy.alts.phrases}/></Phone></div>
    <div><h2><Lines text={phrases.title}/></h2><p className="lead">{phrases.text}</p>
      <dl>{phrases.items.map(([title, text]) => <div key={title}><dt>{title}</dt><dd>{text}</dd></div>)}</dl>
      <To language={language} page="phrases" className="more">{phrases.more}<Arrow/></To></div>
  </div></section>;
}

/** The example of the screenshots: a mock with 46 right answers out of 60, before the letter. */
const example = {lesen: 55, sprachbausteine: 27, hoeren: 47.5};
function Points() {
  const {copy, exam, language} = useSite();
  const {points} = copy.home;
  const bar = useRef<HTMLDivElement>(null);
  const seen = useSeen(bar, .6);
  const show = (value: number) => number(value, language);
  const sum = Object.values(example).reduce((total, value) => total + value, 0);
  return <section className="points"><div className="wrap">
    <h2><Lines text={points.title}/></h2><p className="lead">{points.text}</p>
    <figure ref={bar} className={seen ? 'seen' : ''}>
      <figcaption>{fill(points.example, {points: show(sum)})}</figcaption>
      <div className="track" style={{'--pass': exam.pass / exam.total} as React.CSSProperties}>
        {Object.entries(example).map(([id, value]) => <div key={id} className={`share ${id}`} style={{width: `${value / exam.total * 100}%`}}><b>{show(value)}</b><span lang="de">{sectionName[id as keyof typeof sectionName]}</span></div>)}
        <div className="share needed" style={{width: `${(exam.pass - sum) / exam.total * 100}%`}}/>
        <p className="pass"><b>{fill(points.pass, {points: exam.pass})}</b><span>{fill(points.needed, {points: show(exam.pass - sum)})}</span></p>
      </div>
    </figure>
    <div className="bars"><div><h3>{points.progress[0]}</h3><p>{points.progress[1]}</p>
      <To language={language} page="exam" className="more">{copy.exam.h1}<Arrow/></To></div>
      <div className="view"><Phone><Screen device="iphone" scene="progress" language={language} alt={copy.alts.progress}/></Phone></div></div>
  </div></section>;
}

function Devices() {
  const {copy, language} = useSite();
  const {devices} = copy.home;
  return <section className="devices"><div className="wrap"><h2><Lines text={devices.title}/></h2><p className="lead">{devices.text}</p></div>
    <div className="table">
      <figure className="mac"><Laptop><Screen device="ipad" scene="result" language={language} alt={copy.alts.result}/></Laptop><figcaption><b>Mac</b>{devices.mac}</figcaption></figure>
      <figure className="pad"><Tablet><Screen device="ipad" scene="sprachbausteine" language={language} alt={copy.alts.sprachbausteine}/></Tablet><figcaption><b>iPad</b>{devices.ipad}</figcaption></figure>
      <figure className="hand"><Phone><Screen device="iphone" scene="home-dark" language={language} alt={copy.alts.home}/></Phone><figcaption><b>iPhone</b>{devices.iphone}</figcaption></figure>
      <figure className="droid"><Phone kind="android"><Screen device="android" scene="progress" language={language} alt={copy.alts.progress}/></Phone><figcaption><b>Android</b>{devices.android}</figcaption></figure>
    </div>
  </section>;
}

function Speaks() {
  const {copy, language} = useSite();
  const order = [language, ...languages.filter(code => code !== language)];
  return <section className="speaks"><div className="wrap"><h2><Lines text={copy.home.languages.title}/></h2><p className="lead">{copy.home.languages.text}</p></div>
    <ul className="fan">{order.map((code, index) => <li key={code} lang={code}><Phone kind="android"><Screen device="android" scene="feedback" language={code} alt={index ? '' : copy.alts.feedback}/></Phone></li>)}</ul>
  </section>;
}

function Principles() {
  const {copy: {home: {principles}}} = useSite();
  return <section className="principles"><div className="wrap"><h2>{principles.title}</h2>
    <dl>{principles.items.map(([title, text]) => <div key={title}><dt>{title}</dt><dd>{text}</dd></div>)}</dl>
    <p className="source"><Outside>{principles.code}<Arrow/></Outside></p></div></section>;
}

function Questions() {
  const {copy: {home: {faq}}} = useSite();
  return <section className="questions"><div className="wrap"><h2>{faq.title}</h2>
    <div>{faq.items.map(([question, answer]) => <details key={question} name="faq"><summary>{question}</summary><p>{answer}</p></details>)}</div></div></section>;
}

function End() {
  const {copy} = useSite();
  const mark = useRef<HTMLDivElement>(null);
  const seen = useSeen(mark, .5);
  return <section className="end"><div className={`wrap ${seen ? 'seen' : ''}`}><div ref={mark}><Mark/></div><h2><Lines text={copy.home.end}/></h2><Stores copy={copy}/></div></section>;
}
