# ADR 0001. Native clients, a Kotlin API and a web admin panel with its own SSR

**Status: accepted.**

In a mock exam it matters how audio and drafts behave when the state of the app changes. The owner's admin panel is designed for a computer, with direct links to reports and server rendering.

- iOS uses Swift, SwiftUI, SwiftData and AVFoundation. Android uses Kotlin and Jetpack Compose. In the current Android MVP the draft is stored in SharedPreferences and sound is played with MediaPlayer. Room and Media3 remain options for later.
- The Kotlin API on Spring Boot owns the exam rules, scoring, data access and metric calculation. PostgreSQL stores the state, Flyway manages migrations.
- Node.js and Express serve HTML and web assets. React Router Data Mode loads data, Vite builds the client and server code. SSR and the browser read one analytics API through Express. Only Kotlin connects to PostgreSQL.
- Clients, server and admin panel are in one repository and share an [OpenAPI](../../contracts/openapi.yaml) contract. Each platform has its own build and check cycle. Locally, the API and the admin panel run as separate processes.
