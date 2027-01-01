import React, { useState, type FormEvent } from 'react';
import { AdminHeader } from './components';

const guide = 'https://github.com/Yome-Org/ustami/blob/master/docs/profile-deletion-requests.md';
const number = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;
/**
 * [name] is what was entered: the address, or a number after a restore. [joined] are the numbers of guests whose history is in
 * the profile, and [version] tells whether they are still the same. A guest found by its number has no [created_at].
 */
type Profile = { name: string; id: string; created_at: string | null; joined: string[]; version: string };
type Notice = 'missing' | 'invalid' | 'not-found-out' | 'deleted' | 'gone' | 'changed' | 'not-confirmed';

/** What is sent goes in the body of the request and never into the address bar, the history or a log. */
async function post(step: 'find' | 'delete', body: object): Promise<Response | undefined> {
  const response = await fetch(`/profiles/${step}`, {
    method: 'POST', headers: {'content-type': 'application/json'}, body: JSON.stringify(body),
  }).catch(() => undefined);
  if (response?.status === 401) window.location.assign('/login');
  return response;
}

/** Deletes the profile of somebody who asked for it by email. */
export function Profiles() {
  const [entry, setEntry] = useState('');
  const [profile, setProfile] = useState<Profile>();
  const [notice, setNotice] = useState<{kind: Notice; name: string}>();
  const [busy, setBusy] = useState(false);

  const find = async (event: FormEvent) => {
    event.preventDefault();
    const name = entry.trim();
    setBusy(true);
    setProfile(undefined);
    const response = await post('find', number.test(name) ? {id: name} : {email: name});
    const found = response?.status === 200 ? await response.json().catch(() => undefined) : undefined;
    setProfile(found && {...found, name});
    setNotice(found ? undefined : {name, kind: response?.status === 404 ? 'missing' : response?.status === 400 ? 'invalid' : 'not-found-out'});
    setBusy(false);
  };

  // The number of the profile is sent and not the address, which may belong to a new profile when a deletion is repeated.
  const remove = async (event: FormEvent, target: Profile) => {
    event.preventDefault();
    setBusy(true);
    const response = await post('delete', {id: target.id, version: target.version});
    const kind = response?.status === 204 ? 'deleted' : response?.status === 404 ? 'gone' : response?.status === 409 ? 'changed' : 'not-confirmed';
    if (kind !== 'not-confirmed') setProfile(undefined);
    setNotice({kind, name: target.name});
    setBusy(false);
  };

  return <main>
    <AdminHeader/>
    <h1>Delete a profile</h1>
    <p className="muted">For people who ask by email because they no longer have the app. Confirm the address first, as the <a href={guide}>instructions</a> describe.</p>
    {/* Without JavaScript the form would put the address into the URL, so it is not a GET form. */}
    <form method="post" className="period" onSubmit={find}>
      <label>Email address or number of the profile <input required autoComplete="off" spellCheck={false} value={entry} disabled={busy}
        onChange={event => { setEntry(event.target.value); setProfile(undefined); setNotice(undefined); }}/></label>
      <button disabled={busy}>Find</button>
    </form>
    <div role="status">
      {notice?.kind === 'missing' && <p className="notice">No profile has the address or number {notice.name}. Check the spelling. The data of a guest cannot be found by email.</p>}
      {notice?.kind === 'invalid' && <p className="notice">This is neither an email address nor a profile number.</p>}
      {notice?.kind === 'not-found-out' && <p className="notice">The server did not answer. Press Find again.</p>}
      {notice?.kind === 'deleted' && <p className="notice">The profile {notice.name} is deleted. Now answer the person if you have not yet.</p>}
      {notice?.kind === 'gone' && <p className="notice">This profile of {notice.name} no longer exists, so it has already been deleted. Now answer the person if you have not yet.</p>}
      {notice?.kind === 'changed' && <p className="notice">Nothing is deleted. The history of another guest has joined the profile. Press Find and add the new number to the list of deletions.</p>}
      {notice?.kind === 'not-confirmed' && <p className="notice">The server did not confirm the deletion. Press Delete the profile again. This reaches only the profile below, even if the address has a new one by now.</p>}
    </div>
    {profile && <section className="panel deletion" aria-label="Deletion">
      <h2>{profile.name}</h2>
      <p>Profile number <strong className="number">{profile.id}</strong><br/>
        {profile.created_at ? `Created ${profile.created_at.slice(0, 16).replace('T', ' ')} UTC` : 'A guest without an address, from before the sign-in'}</p>
      {profile.joined.length > 0 && <><p>Guests whose history is part of this profile: {profile.joined.length}. Copy all their numbers.</p>
        <ul className="number">{profile.joined.map(id => <li key={id}>{id}</li>)}</ul></>}
      <p>Deleting the profile removes the address, every attempt with letters and feedback, all decks and cards, and signs out every device. This cannot be undone.</p>
      <form method="post" className="confirm" onSubmit={event => remove(event, profile)}>
        <label><input type="checkbox" required disabled={busy}/> The person confirmed the deletion of this profile number with the code from our email</label>
        <label><input type="checkbox" required disabled={busy}/> {profile.joined.length > 0 ? 'All numbers above are' : 'The number above is'} on the list of deletions with the date</label>
        <button className="danger" disabled={busy}>Delete the profile</button>
      </form>
    </section>}
  </main>;
}
