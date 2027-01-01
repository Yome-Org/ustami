import React from 'react';
import { Link } from 'react-router';
import { fill, path, repository, stores, supportEmail, type Copy, type Language, type Page } from './site';

const pictures = import.meta.glob<string>('./screens/*.{avif,webp}', {eager: true, query: '?url', import: 'default'});
const sizes = {iphone: [660, 1434], android: [600, 1333], ipad: [1600, 1200]} as const;
export type Device = keyof typeof sizes;
export type Scene = 'home' | 'home-dark' | 'lesen' | 'sprachbausteine' | 'hoeren' | 'schreiben' | 'feedback' | 'result' | 'progress' | 'training' | 'phrases';

/** A screenshot in the language of the page, or in English where that one has not been taken. */
export function Screen({device, scene, language, alt, eager, sizes: slot}: {device: Device; scene: Scene; language: Language; alt: string; eager?: boolean; sizes?: string}) {
  const find = (format: string) => pictures[`./screens/${device}-${scene}-${language}.${format}`] ?? pictures[`./screens/${device}-${scene}-en.${format}`];
  const [width, height] = sizes[device];
  return <picture>
    <source type="image/avif" srcSet={find('avif')} sizes={slot}/>
    <img src={find('webp')} width={width} height={height} alt={alt} loading={eager ? 'eager' : 'lazy'} decoding="async" fetchPriority={eager ? 'high' : undefined}/>
  </picture>;
}

export function Phone({kind = 'iphone', className = '', children}: {kind?: 'iphone' | 'android'; className?: string; children: React.ReactNode}) {
  return <div className={`phone ${kind} ${className}`}><div className="glass">{children}<i className="camera"/></div></div>;
}
export const Tablet = ({className = '', children}: {className?: string; children: React.ReactNode}) => <div className={`tablet ${className}`}><div className="glass">{children}</div></div>;
/** The iPad app in a window on a Mac. */
export const Laptop = ({className = '', children}: {className?: string; children: React.ReactNode}) => <div className={`laptop ${className}`}>
  <div className="lid"><div className="glass"><div className="window"><span className="lights"><i/><i/><i/></span><div className="content">{children}</div></div></div></div>
  <div className="base"/>
</div>;

/** The letter of the icon. The dots are separate, so that they can move. */
export const Mark = ({className = ''}: {className?: string}) => <svg className={`mark ${className}`} viewBox="-1.42 -2.42 2.84 3.84" aria-hidden="true" focusable="false">
  <path className="cup" d="M-1-.92V0A1 1 0 0 0 1 0V-.92" fill="none" strokeWidth=".79" strokeLinecap="round"/>
  <circle className="dot" cx="-1" cy="-2" r=".395"/><circle className="dot" cx="1" cy="-2" r=".395"/>
</svg>;

/** Words between asterisks are German, for the eye and for a screen reader. */
export const Rich = ({children}: {children: string}) => <>{children.split('*').map((piece, index) => index % 2 ? <i key={index} lang="de">{piece}</i> : piece)}</>;
export const Lines = ({text}: {text: string}) => <>{text.split('\n').map((line, index) => <React.Fragment key={index}>{index > 0 && <br/>}{line}</React.Fragment>)}</>;
/** A text with the support address in place of `{email}`. */
export const WithEmail = ({text}: {text: string}) => <>{text.split('{email}').map((piece, index) => <React.Fragment key={index}>{index > 0 && <a href={`mailto:${supportEmail}`}>{supportEmail}</a>}{piece}</React.Fragment>)}</>;

const glyphs = {
  ios: 'M7 3h10a2.5 2.5 0 0 1 2.500 2.500v13A2.500 2.500 0 0 1 17 21H7a2.500 2.500 0 0 1-2.500-2.500v-13A2.500 2.500 0 0 1 7 3Zm3 2.200h4M9 17.800h6',
  android: 'M6 4.200v15.600c0 .8.900 1.300 1.600.900l12.600-7.800c.7-.4.7-1.400 0-1.800L7.600 3.300C6.900 2.900 6 3.400 6 4.200Z',
};
export function Stores({copy}: {copy: Copy}) {
  return <ul className="stores">{(['ios', 'android'] as const).map(id => {
    const href = stores[id];
    const inside = <><svg viewBox="0 0 24 24" aria-hidden="true"><path d={glyphs[id]}/></svg><span><small>{href ? copy.stores.get : copy.stores.soon}</small> <b>{copy.stores[id]}</b></span></>;
    return <li key={id}>{href ? <a href={href}>{inside}</a> : <span className="soon">{inside}</span>}</li>;
  })}</ul>;
}

export const To = ({language, page = '', ...rest}: {language: Language; page?: Page | 'privacy'} & Omit<React.ComponentProps<typeof Link>, 'to'>) => <Link to={path(page === 'privacy' ? 'en' : language, page)} viewTransition {...rest}/>;
export const Arrow = () => <svg className="arrow" viewBox="0 0 24 24" aria-hidden="true"><path d="M5 12h14m-6-6 6 6-6 6"/></svg>;
export const Outside = ({children, to = ''}: {children: React.ReactNode; to?: string}) => <a href={repository + to} rel="noopener">{children}</a>;
export { fill };

/** Options of a question where the first answer counts. Buttons, because arrow keys would already answer in a radio group. They keep the focus after the answer. */
export const Choices = ({options, right, answer, choose}: {options: string[]; right: number; answer?: number; choose: (at: number) => void}) =>
  <div className="choices" lang="de">{options.map((option, at) => <button key={option} type="button" aria-pressed={answer === at} aria-disabled={answer !== undefined}
    className={answer === undefined ? '' : at === right ? 'right' : at === answer ? 'wrong' : ''} onClick={() => answer === undefined && choose(at)}>{option}</button>)}</div>;
/** The button for another round disappears, so the focus goes back to the first question. */
export const focusChoices = (event: React.MouseEvent<HTMLElement>) => event.currentTarget.closest('.paper')?.querySelector<HTMLElement>('.choices button')?.focus();
