# Wayfarer frontend

Responsive React + TypeScript client for the Flight Booking and Comparison Platform.

## Run locally

1. Start the Spring Boot backend on `http://localhost:8080` and make sure its CORS policy allows the Vite development origin (`http://localhost:5173`).
2. Copy `.env.example` to `.env.local` and set `VITE_API_BASE_URL` if the API is hosted elsewhere. The default is `http://localhost:8080/api/v1`.
3. Run `npm install`, then `npm run dev`.
4. For the production bundle, run `npm run build`; preview it with `npm run preview`.

## Included screens

- Editorial homepage, destination inspiration and flight search form.
- Search results sourced from `/flights/search`, with fares, segments, layovers, seat counts, filters, sorting, pagination and up to four itinerary comparisons.
- Round trip pairing, using the backend's outbound and return result pages.
- Recommendations from `/flights/recommendations`; preset or custom weights and preferred airlines are sent to the backend. The UI displays backend scores and explanations and does not rank flights itself.
- Sign in and customer registration using `/auth/login` and `/auth/register`.
- Booking creation using server returned seat availability, actual fares and add-ons, passenger information and the backend booking price.
- Simulated payment only, with success and failure paths. No card number or CVV fields exist.
- Customer booking history, detail view and cancellation action. The backend remains responsible for ownership and cancellation eligibility.
- Role-aware account navigation. The admin labels are informational; the Phase 10 admin management interface is not included.

The API client is in `src/api.ts`. JWTs are kept in `sessionStorage` for the current browser tab and attached as Bearer tokens to requests. HTTP 401 clears the local session; 403 and other API errors are shown to the user without logging tokens or credentials.

The backend's default CORS origin is `http://localhost:5173`. Configure additional comma-separated origins with `CORS_ALLOWED_ORIGINS`; only the API methods and headers used by this client are allowed.

## Current integration limits

- The backend does not expose a dedicated itinerary detail endpoint for arbitrary fare restrictions, so the results view uses the complete search itinerary DTO.
- The backend offers no airport popularity or featured-destination endpoint. The homepage destination photography is editorial inspiration only; it contains no flight prices or availability. Search airport suggestions always come from `/airports`.
- Admin CRUD pages, refresh tokens, boarding passes and QR codes are outside the current API and are not simulated in this frontend.
- Photos and fonts are loaded from Unsplash and Google Fonts; an internet connection is needed for those assets. The app remains usable without them.
