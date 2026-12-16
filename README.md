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
The Kotlin/Ktor gateway serves HTTP GraphQL at `/graphql`, WebSocket
subscriptions on the same path, and the existing authentication routes. It
calls accounts, catalog, messaging, and recommendations over internal gRPC.
The frontend proxies image requests to the images service.

The services use a PostgreSQL/PostGIS database. The `db-init` job applies the
existing Flyway migrations before the services start. Keep the existing `pgdata`
and `images` volumes and session secret when upgrading a deployment. Messaging
reads the existing marketplace conversations, messages, and reviews from
PostGIS.

The frontend is a React and TypeScript application built with Vite and Material
UI. TanStack Query handles server state, while GraphQL queries and WebSocket
subscriptions provide data fetching and live updates.

## Run with Docker Compose
Docker Compose starts the gateway, domain services, frontend, and
PostGIS database.

```bash
docker compose up --build
```

The stack exposes the following endpoints.
- Frontend at <http://localhost:3000>
- Frontend GraphQL proxy at <http://localhost:3000/graphql>
- Gateway health endpoint at <http://localhost:8080/api/hello>

Copy `.env.example` to `.env` to configure the application. Google Maps and
Google authentication require the corresponding API credentials; the compose
defaults keep those integrations disabled for local development.
> [!NOTE]
> This should already be provided,
> just make sure that the current shell
> session exports those values.

## Populate the Platform
With `DEMO_DATA=true`, the `db-init` job populates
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
