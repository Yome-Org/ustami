import React, { useState, type FormEvent } from 'react';
import { AdminHeader } from './components';

const guide = 'https://github.com/Yome-Org/ustami/blob/master/docs/profile-deletion-requests.md';
type Outcome = 'found' | 'deleted' | 'missing' | 'invalid' | 'failed';

/** The address goes in the body of the request and never into the address bar, the history or a log. */
async function ask(step: 'find' | 'delete', email: string): Promise<Outcome> {
  const response = await fetch(`/profiles/${step}`, {
    method: 'POST', headers: {'content-type': 'application/json'}, body: JSON.stringify({email}),
  }).catch(() => undefined);
  if (response?.status === 401) window.location.assign('/login');
  if (response?.status === 204) return step === 'find' ? 'found' : 'deleted';
  return response?.status === 404 ? 'missing' : response?.status === 400 ? 'invalid' : 'failed';
}

/** Deletes the profile of somebody who asked for it by email. */
export function Profiles() {
  const [email, setEmail] = useState('');
  const [result, setResult] = useState<{email: string; outcome: Outcome}>();
  const [busy, setBusy] = useState(false);
  const run = async (event: FormEvent, step: 'find' | 'delete', address: string) => {
    event.preventDefault();
    setBusy(true);
    setResult({email: address, outcome: await ask(step, address)});
    setBusy(false);
  };
  return <main>
    <AdminHeader/>
    <h1>Delete a profile</h1>
    <p className="muted">For people who ask by email because they no longer have the app. Confirm the address first, as the <a href={guide}>instructions</a> describe.</p>
    {/* Without JavaScript the form would put the address into the URL, so it is not a GET form. */}
    <form method="post" className="period" onSubmit={event => run(event, 'find', email.trim())}>
      <label>Email address of the profile <input type="email" required autoComplete="off" value={email} disabled={busy}
        onChange={event => { setEmail(event.target.value); setResult(undefined); }}/></label>
      <button disabled={busy}>Find</button>
    </form>
    <div role="status">
      {result?.outcome === 'missing' && <p className="notice">No profile has the address {result.email}. Check the spelling. The data of a guest cannot be found by email.</p>}
      {result?.outcome === 'invalid' && <p className="notice">This is not an email address.</p>}
      {result?.outcome === 'failed' && <p className="notice">The server did not confirm the request. Press Find to see whether the profile is still there.</p>}
      {result?.outcome === 'deleted' && <p className="notice">The profile {result.email} is deleted. Now answer the person by email.</p>}
    </div>
    {result?.outcome === 'found' && <section className="panel deletion" aria-label="Deletion">
      <h2>{result.email}</h2>
      <p>This address has a profile. Deleting it removes the address, every attempt with letters and feedback, all decks and cards, and signs out every device. This cannot be undone.</p>
      <form method="post" className="confirm" onSubmit={event => run(event, 'delete', result.email)}>
        <label><input type="checkbox" required disabled={busy}/> The person answered from this address with the number from our email</label>
        <button className="danger" disabled={busy}>Delete the profile</button>
      </form>
    </section>}
  </main>;
}
