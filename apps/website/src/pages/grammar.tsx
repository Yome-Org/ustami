import React, { useState } from 'react';
import { useLoaderData } from 'react-router';
import { useSite } from '../layout';
import { fill, number, type Exercise, type Practice } from '../site';
import { Arrow, Phone, Rich, Screen, To } from '../ui';

export function GrammarPage() {
  const {copy, language} = useSite();
  const practice = useLoaderData() as Practice;
  const own = copy.grammar;
  const facts: [string, number][] = [[own.facts.skills, practice.skills.length], [own.facts.levels, practice.levels.length], [own.facts.exercises, practice.amount]];
  return <>
    <section className="intro with-phone"><div className="wrap">
      <div><h1>{own.h1}</h1><p className="lead">{own.lead}</p>
        <dl className="facts">{facts.map(([label, value]) => <div key={label}><dd>{number(value, language)}</dd><dt>{label}</dt></div>)}</dl></div>
      <Phone><Screen device="iphone" scene="training" language={language} alt={copy.alts.training} eager/></Phone>
    </div></section>
    <Round practice={practice}/>
    <section className="wrap answers"><h2>{own.skillsTitle}</h2>{practice.skills.map(({id, label}) => <div key={id}><h3>{label}</h3><p><Rich>{own.skills[id as keyof typeof own.skills] ?? ''}</Rich></p></div>)}</section>
    <section className="wrap answers"><h2>{own.howTitle}</h2>{own.how.map(([title, text]) => <div key={title}><h3>{title}</h3><p>{text}</p></div>)}</section>
    <section className="wrap onward"><To language={language} page="phrases"><small>{copy.footer.practice}</small><span>{copy.nav.phrases}</span><Arrow/></To></section>
  </>;
}

/** One question for every skill on the chosen level. The first answer counts and is explained at once, as in the app. */
function Round({practice}: {practice: Practice}) {
  const {copy: {grammar: own, section: words}} = useSite();
  const [level, setLevel] = useState(practice.levels.some(entry => entry.level === 'B1') ? 'B1' : practice.levels[0].level);
  const [answers, setAnswers] = useState<Record<string, number>>({});
  const {exercises} = practice.levels.find(entry => entry.level === level)!;
  const key = (exercise: Exercise) => `${level}-${exercise.skill}`;
  const answered = exercises.filter(exercise => key(exercise) in answers);
  const right = answered.filter(exercise => answers[key(exercise)] === exercise.answer).length;
  return <section className="try"><div className="wrap"><header><h2>{own.tryTitle}</h2><p>{own.tryText}</p></header>
    <div className="paper practice">
      <fieldset className="levels"><legend className="hidden">{own.level}</legend>{practice.levels.map(entry => <label key={entry.level}>
        <input type="radio" name="level" checked={entry.level === level} onChange={() => setLevel(entry.level)}/><span>{entry.level}</span></label>)}</fieldset>
      <ol className="items">{exercises.map(exercise => {
        const answer = answers[key(exercise)], done = answer !== undefined;
        return <li key={key(exercise)}><p className="quiet">{practice.skills.find(skill => skill.id === exercise.skill)!.label}</p>
          <fieldset disabled={done}><legend lang="de">{exercise.context && <small>{exercise.context}</small>}{exercise.prompt}{exercise.hint && <small>{exercise.hint}</small>}</legend>
            {exercise.options.map((option, at) => <label key={option} className={done ? at === exercise.answer ? 'right' : at === answer ? 'wrong' : '' : ''} lang="de">
              <input type="radio" name={key(exercise)} checked={answer === at} onChange={() => setAnswers({...answers, [key(exercise)]: at})}/><span>{option}</span></label>)}</fieldset>
          <div role="status">{done && <p className="why"><b>{answer === exercise.answer ? words.right : fill(words.wrong, {answer: exercise.options[exercise.answer]})}</b> {exercise.note && <span lang="de">{exercise.note}. </span>}{exercise.explanation}</p>}</div></li>;
      })}</ol>
      <div className="verdict"><p role="status">{answered.length > 0 && fill(own.score, {right, total: exercises.length})}</p>
        {answered.length === exercises.length && <button type="button" className="button" onClick={() => setAnswers(Object.fromEntries(Object.entries(answers).filter(([id]) => !id.startsWith(`${level}-`))))}>{words.again}</button>}</div>
      <p className="credit">{words.source}</p>
    </div></div></section>;
}
