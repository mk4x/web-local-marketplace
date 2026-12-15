# Local Marketplace
Local Marketplace is a location-aware marketplace for buying, selling, trading,
and giving away items. Listings can also be marked as wanted, allowing users to
publish what they are looking for and an optional maximum price.

## What it provides
- Browse listings with text search across titles, descriptions, tags, and seller
  names.
- Filter by listing type, category, price, and distance, with pagination and
  newest, relevance, distance, and price sorting.
- Create and edit listings with photos, condition, quantity, delivery options,
  tags, categories, and Google Maps locations.
- Manage personal listings with status filters and visual indicators for
  reserved, sold, expired, and removed listings.
- User profiles with profile pictures, contact details, locale, reputation, and
  map locations.
- Real-time conversations connected to listings, including delivery/read
  state, seen indicators, and reconnect-friendly loading states.
- Email/password and Google authentication, profile editing.

## Architecture
The backend is a Kotlin/Ktor application exposing a GraphQL API and WebSocket
subscriptions. PostgreSQL with PostGIS stores users, listings, conversations,
reviews, locations, and interaction data. Flyway manages database migrations and
jOOQ provides generated database access code.

The frontend is a React and TypeScript application built with Vite and Material
UI. TanStack Query handles server state, while GraphQL queries and WebSocket
subscriptions provide data fetching and live updates.

## Run with Docker Compose
Docker Compose starts the backend, frontend, and PostGIS database:

```bash
docker compose up --build
```

Then open:
- Frontend: <http://localhost:3000>
- Backend health endpoint: <http://localhost:8080/api/hello>

Copy `.env.example` to `.env` to configure the application. Google Maps and
Google authentication require the corresponding API credentials; the compose
defaults keep those integrations disabled for local development.
> [!NOTE]
> This should already be provided,
> just make sure that the current shell
> session exports those values.

## Populate the Platform
In Docker Compose with `DEMO_DATA=true`. On startup, the application populates
the platform with example users, listings, conversations, recommendations, and
listing images.

Demo accounts use a username made from the user's lowercase first and last name
separated by an underscore. Danish `ø` is written as `oe`; for example,
`Anna Jensen` becomes `anna_jensen`.

All demo accounts use this password:
```text
password123
```
> [!CAUTION]
> Demo passwords are created from one shared static password hash and salt for
> the seeded accounts. Real production users are hashed with a fresh random
> salt. Never use the demo credentials or demo password-handling approach for
> real users.
