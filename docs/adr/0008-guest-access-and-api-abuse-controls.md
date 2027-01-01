# ADR 0008. Guest access, authorisation and API limits

**Status: accepted. Guest sessions and limits are implemented. Owner sign-in with MFA is needed before the public pilot.**

A learner can take the mock as a guest. An account serves to move or restore the history. When an account is linked, the server transfers the confirmed guest data. The owner and agents have separate roles and credentials.

## Access control

- Kotlin manages the life cycle of a guest session. The server issues a random token, stores a verification value and an expiry date, and supports revocation and rotation. The mobile app keeps the credentials in the platform's secure storage. For every request to an attempt, letter, photo or result the server checks the session and the owner of the object.
- The owner signs in through an identity system with MFA. The provider has not been chosen yet. The admin session is limited in time and can be revoked. Express serves SSR over HTTPS and uses a secure cookie. Browser requests that change state are checked for origin and protected against CSRF. Codex and Claude get separately revocable credentials for reading aggregates.

## Load limits

- At the entrance we limit the rate by trusted network address and route, and Kotlin also counts by guest session or account. The client address is accepted from headers only if they come from a configured proxy. Creating guest sessions, starting a mock, signing in, uploading a photo, AI calls and analytics have separate limits. Rotating a guest session does not reset the network limit or the shared budget. The network limit allows for shared networks, so that students of one class do not block each other.
- The request body, image size, duration and concurrency are limited. Repeating a paid action with the same operation identifier returns the state of the existing operation. The [shared daily budget](0009-ai-budget-and-admin-alerts.md) applies on top. The numeric route limits are in the server configuration and are refined by pilot measurements.
- We check access to other people's attempts and aggregates, session expiry and revocation, separation of roles, limits under parallel requests, upload sizes and that a draft survives a refused request. Technical analytics reports the reasons for limits as aggregates and stable codes.

## What is implemented

- The server issues a random token and stores only its hash. A session is valid for 180 days after its last use and supports rotation and revocation. Identifiers of the earlier local MVP were migrated as sessions, a token invented by the client is no longer accepted. iOS keeps the token in the Keychain, Android encrypts it with a key from the Keystore.
- Limits by address and route, a learner limit on starting attempts, a JSON size of up to 64 KB and up to 8 parallel AI calls. Photo recognition has 8 slots of its own, taken before the upload is read, so that uploads cannot fill the server memory. The defaults are set in `ustami.limits.*` and `ustami.ai.*`. The counters are in memory, so the pilot API runs as one process. The address from proxy headers is used only with `USTAMI_FORWARDED=native`.
- Packages with decks are the only large uploads, up to 200 MB. They are written to the disk and not kept in memory, up to four wait there and one at a time is worked on. One network has 30 imports and exports an hour. The sizes of the unpacked database, of every media file and of all media of a learner are limited, so that a small archive cannot fill the server. The defaults are set in `ustami.anki.*`. [ADR 0026](0026-my-phrases.md#import-and-export)
- After 10 wrong keys from one address the admin panel refuses for up to 15 minutes.
- The admin panel changes data in one place, [deleting a profile](0024-email-profiles-and-learning-history.md). Its server accepts the request only from its own pages: the session cookie is `SameSite=Strict`, the body is JSON and `Sec-Fetch-Site` has to be `same-origin`.

For now the owner signs in with a key from the environment. Learner profiles and moving the history between devices are described in [ADR 0024](0024-email-profiles-and-learning-history.md). [OWASP API Security and limiting resource consumption](https://owasp.org/API-Security/editions/2023/en/0xa4-unrestricted-resource-consumption/)
